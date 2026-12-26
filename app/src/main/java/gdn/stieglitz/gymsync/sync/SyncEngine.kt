package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.DebugCategory
import gdn.stieglitz.gymsync.data.DebugSink
import gdn.stieglitz.gymsync.data.DuplicateChoice
import gdn.stieglitz.gymsync.data.Duplicates
import gdn.stieglitz.gymsync.data.Ledger
import gdn.stieglitz.gymsync.data.LedgerCalories
import gdn.stieglitz.gymsync.data.LedgerDay
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.LedgerWeight
import gdn.stieglitz.gymsync.data.NoDebug
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.SyncCounts
import gdn.stieglitz.gymsync.data.SyncState
import gdn.stieglitz.gymsync.data.WeightReading
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass

/** What the engine and the sources need to store and read; replaced by a fake in tests. */
interface SyncStorage {
    suspend fun token(source: SourceId): String?
    suspend fun clearToken(source: SourceId)
    suspend fun syncState(source: SourceId): SyncState
    suspend fun saveSyncState(source: SourceId, state: SyncState)
    suspend fun exerciseNames(source: SourceId): Map<String, String>
    suspend fun saveExerciseNames(source: SourceId, names: Map<String, String>)
    /** One ledger for all sources */
    suspend fun ledger(): Ledger
    suspend fun saveLedger(ledger: Ledger)
    /** What to do with trainings that two sources have, see [Duplicates] */
    suspend fun duplicateChoices(): Map<String, DuplicateChoice>
}

/** How a run went for one source: exactly one of [result] and [error] is set. */
data class SourceRun(val source: SourceId, val result: SyncResult? = null, val error: Exception? = null)

/** Result of a run over all logged-in sources (at least one). */
data class RunResult(val sources: List<SourceRun>) {
    /** The first error, if any source failed */
    val error: Exception? get() = sources.firstNotNullOfOrNull { it.error }

    /** Sum over the sources that succeeded, null if none did */
    val total: SyncResult? get() = sources.mapNotNull { it.result }.reduceOrNull(SyncResult::plus)
}

data class SyncResult(
    val daysWritten: Int,
    val daysDeleted: Int,
    val weightsWritten: Int,
    val weightsDeleted: Int,
    val daysUnchanged: Int,
    val requests: Int = 0,
    /** dryRun only: what would be written */
    val preview: Ledger? = null,
    /** Days whose data could not be mapped; everything else was still transferred */
    val daysSkipped: Int = 0,
) {
    operator fun plus(o: SyncResult) = SyncResult(
        daysWritten = daysWritten + o.daysWritten,
        daysDeleted = daysDeleted + o.daysDeleted,
        weightsWritten = weightsWritten + o.weightsWritten,
        weightsDeleted = weightsDeleted + o.weightsDeleted,
        daysUnchanged = daysUnchanged + o.daysUnchanged,
        requests = requests + o.requests,
        preview = if (preview == null) o.preview else Ledger(preview.days + o.preview?.days.orEmpty(), preview.weights + o.preview?.weights.orEmpty()),
        daysSkipped = daysSkipped + o.daysSkipped,
    )

    fun counts() = SyncCounts(daysWritten, daysDeleted, daysUnchanged, weightsWritten, weightsDeleted, daysSkipped)

    /** For the debug log; the UI builds its own localized text from [counts]. */
    fun summary() = "days written=$daysWritten deleted=$daysDeleted unchanged=$daysUnchanged skipped=$daysSkipped, " +
        "weights written=$weightsWritten deleted=$weightsDeleted"
}

/** Calorie estimate: off, or on with the weight from Health Connect (null = none found). */
sealed interface CalorieMode {
    data object Off : CalorieMode
    data class On(val weight: WeightReading?) : CalorieMode
}

/** Not everything could be deleted for lack of write permission, so nothing was. */
class DeleteNotAllowedException(types: List<String>) : Exception("No write permission for ${types.joinToString()}")

class NotLoggedInException : Exception("Not logged in to any source")

/**
 * One sync run for the last days, over all [sources] the user is logged in to.
 *
 * The sources run one after the other and independently: each has its own state, and an error in
 * one does not stop the others. Changes are detected from the overview of the source, so only
 * changed workouts need a details request. Records are upserted
 * (clientRecordId + clientRecordVersion = time of the run, so always higher).
 * With dryRun everything is read and mapped, but nothing is written or stored.
 */
class SyncEngine(
    private val sources: List<TrainingSource>,
    private val storage: SyncStorage,
    private val health: HealthWriter,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val clock: Clock = Clock.systemUTC(),
    private val debug: DebugSink = NoDebug,
) {
    /** Errors of a source end up in the result; throws [NotLoggedInException] if there is no source to read from. */
    suspend fun run(
        windowDays: Int,
        force: Boolean = false,
        dryRun: Boolean = false,
        calories: CalorieMode = CalorieMode.Off,
        /** Limits [force] to these sources; null = all */
        forceOnly: Set<SourceId>? = null,
    ): RunResult = lock.withLock {
        // Preferred sources first, so the others already see which of their workouts are duplicates
        val ordered = sources.sortedByDescending { it.id.rank }
        val released = ordered.associateWith { released(it) }
        val runs = ordered.mapNotNull {
            runSource(it, windowDays, dryRun || (force && (forceOnly == null || it.id in forceOnly)), dryRun, calories)
        }.map { run ->
            // What a later source did can release a workout that was still held when this one ran
            val source = sources.first { it.id == run.source }
            if (dryRun || run.result == null || (released(source) - released.getValue(source)).isEmpty()) return@map run
            val again = runSource(source, windowDays, force = false, dryRun = false, calories) ?: return@map run
            if (again.result == null) again
            else run.copy(result = run.result + again.result.copy(daysUnchanged = 0))
        }.sortedBy { run -> sources.indexOfFirst { it.id == run.source } }
        if (runs.isEmpty()) throw NotLoggedInException()
        if (dryRun) return@withLock RunResult(markDuplicates(runs))
        holdDuplicates()
        RunResult(runs)
    }

    /** The preview shows what would not be written because another source has it. */
    private suspend fun markDuplicates(runs: List<SourceRun>): List<SourceRun> {
        val held = Duplicates.held(RunResult(runs).total?.preview?.days.orEmpty(), storage.duplicateChoices())
        return runs.map { run ->
            val preview = run.result?.preview ?: return@map run
            run.copy(result = run.result.copy(preview = preview.copy(days = preview.days.mapValues { (id, d) -> if (id in held) d.asDuplicate() else d })))
        }
    }

    private fun LedgerDay.asDuplicate() = copy(status = LedgerStatus.DUPLICATE, calories = null)

    /** Workouts that were held back as duplicates and have to be written now: their counterpart is gone, or the user chose so. */
    private suspend fun released(source: TrainingSource): Set<String> {
        val held = storage.syncState(source.id).held.keys
        if (held.isEmpty()) return emptySet()
        val days = storage.ledger().days
        val choices = storage.duplicateChoices()
        return held.filter { key -> days[source.id.ledgerKey(key)]?.let { Duplicates.isHeld(it, days, choices) } != true }.toSet()
    }

    /**
     * Takes workouts out of Health Connect that turned out to be duplicates after they were written:
     * the other source came later, or the user chose differently. Works on stored data only, so also
     * for sources that could not be read this time. The way back is in [released] and [sync].
     *
     * If it is stopped anywhere in between, the marker makes the next run look at the workout again.
     */
    private suspend fun holdDuplicates() {
        val held = Duplicates.held(storage.ledger().days, storage.duplicateChoices())
        for (source in sources) try {
            val state = storage.syncState(source.id)
            val keys = state.days.keys.filter { source.id.ledgerKey(it) in held }
            if (keys.isEmpty()) continue
            debug.log(DebugCategory.ENGINE, "${source.id}: ${keys.size} workouts are duplicates, removing them", keys.joinToString("\n"))
            storage.saveSyncState(source.id, state.copy(days = state.days + keys.associateWith { DELETING }))
            health.delete(ExerciseSessionRecord::class, keys.map(source::sessionId))
            keys.flatMap { state.distanceIds[it].orEmpty() }.let { if (it.isNotEmpty()) health.delete(DistanceRecord::class, it) }
            // As everywhere: without write permission these stay, and stay in the state
            val kcal = if (health.canWrite(ActiveCaloriesBurnedRecord::class)) keys.filter { it in state.calories } else emptyList()
            if (kcal.isNotEmpty()) health.delete(ActiveCaloriesBurnedRecord::class, kcal.map(source::calorieId))
            val (gone, stuck) = keys.flatMap { state.extras[it].orEmpty() }.partition { health.canWrite(ExtraRecords.type(it)) }
            deleteExtras(gone)
            val ids = keys.map(source.id::ledgerKey).toSet()
            val ledger = storage.ledger()
            storage.saveLedger(ledger.copy(days = ledger.days.mapValues { (id, d) -> if (id in ids) d.asDuplicate() else d }))
            storage.saveSyncState(source.id, state.copy(
                days = state.days - keys,
                held = state.held + keys.associateWith(state.days::getValue),
                distanceIds = state.distanceIds - keys,
                calories = state.calories - kcal,
                extras = state.extras.mapValues { (key, refs) -> if (key in keys) refs.filter { it in stuck } else refs }.filterValues { it.isNotEmpty() },
                leftOut = state.leftOut - keys,
            ))
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            // Nothing is lost, the training is there twice until the next run
            debug.log(DebugCategory.HEALTH, "${source.id}: removing duplicates failed: ${e.javaClass.simpleName}", e.message, error = true)
        }
    }

    /**
     * Deletes every record this app wrote according to its state, then clears state and ledger.
     * With [only] just for that source. Works without a login. Replaces the old plain state reset, which left orphaned records behind.
     *
     * Calorie and machine records without write permission are kept and stay in the state. With
     * [complete] that is an error instead ([DeleteNotAllowedException]), raised before anything is deleted.
     */
    suspend fun purge(only: SourceId? = null, complete: Boolean = false): Int = lock.withLock {
        sources.filter { only == null || it.id == only }.sumOf { purgeSource(it, complete) }
    }

    /** Deletes the calorie estimates of every source, also of those the user is not logged in to. */
    suspend fun purgeCalories() = lock.withLock {
        if (!health.canWrite(ActiveCaloriesBurnedRecord::class)) return@withLock // the next sync that may tries again
        for (source in sources) {
            val state = storage.syncState(source.id)
            if (state.calories.isEmpty()) continue
            health.delete(ActiveCaloriesBurnedRecord::class, state.calories.keys.map(source::calorieId))
            storage.saveSyncState(source.id, state.copy(calories = emptyMap()))
            val ledger = storage.ledger()
            storage.saveLedger(ledger.copy(days = ledger.days.mapValues { (_, d) -> if (d.source == source.id) d.copy(calories = null) else d }))
            debug.log(DebugCategory.HEALTH, "${source.id}: calorie estimate off, deleted ${state.calories.size} calorie records")
        }
    }

    private suspend fun purgeSource(source: TrainingSource, complete: Boolean): Int {
        val state = storage.syncState(source.id)
        if (complete) {
            val types = buildSet {
                if (state.days.isNotEmpty()) add(ExerciseSessionRecord::class)
                if (state.distanceIds.isNotEmpty()) add(DistanceRecord::class)
                if (state.weights.isNotEmpty()) add(WeightRecord::class)
                if (state.calories.isNotEmpty()) add(ActiveCaloriesBurnedRecord::class)
                state.extras.values.flatten().forEach { add(ExtraRecords.type(it)) }
            }
            val denied = types.filterNot { health.canWrite(it) }
            if (denied.isNotEmpty()) throw DeleteNotAllowedException(denied.map { it.simpleName.orEmpty() })
        }
        // If deleting stops halfway, these no longer match, so the next sync writes everything again
        storage.saveSyncState(source.id, state.copy(days = state.days.mapValues { DELETING },
            weights = state.weights.mapValues { (_, sig) -> sig.substringBefore("|") + "|" + DELETING }))
        val sessions = state.days.keys.map(source::sessionId)
        val distances = state.distanceIds.values.flatten()
        val weights = state.weights.keys.map(source::weightId)
        val kcal = state.calories.keys.map(source::calorieId)
        if (sessions.isNotEmpty()) health.delete(ExerciseSessionRecord::class, sessions)
        if (distances.isNotEmpty()) health.delete(DistanceRecord::class, distances)
        if (weights.isNotEmpty()) health.delete(WeightRecord::class, weights)
        val keepKcal = kcal.isNotEmpty() && !health.canWrite(ActiveCaloriesBurnedRecord::class)
        if (kcal.isNotEmpty() && !keepKcal) health.delete(ActiveCaloriesBurnedRecord::class, kcal)
        val (extras, keptExtras) = state.extras.mapValues { (_, refs) -> refs.partition { health.canWrite(ExtraRecords.type(it)) } }
            .let { split -> split.values.flatMap { it.first } to split.mapValues { it.value.second }.filterValues { it.isNotEmpty() } }
        deleteExtras(extras)
        val keptCalories = if (keepKcal) state.calories else emptyMap()
        storage.saveSyncState(source.id, SyncState(calories = keptCalories, extras = keptExtras,
            dates = state.dates.filterKeys { it in keptCalories || it in keptExtras }))
        val rest = storage.ledger().without(source.id)
        storage.saveLedger(if (rest.days.isEmpty() && rest.weights.isEmpty()) Ledger() else rest)
        val n = sessions.size + distances.size + weights.size + extras.size + if (keepKcal) 0 else kcal.size
        debug.log(DebugCategory.HEALTH, "${source.id}: reset, deleted $n own records" +
            if (keepKcal || keptExtras.isNotEmpty()) ", kept ${keptCalories.size + keptExtras.values.sumOf { it.size }} (no write permission)" else "")
        return n
    }

    private suspend fun deleteExtras(refs: List<String>) = refs.groupBy(ExtraRecords::type, ExtraRecords::id)
        .forEach { (type, ids) -> health.delete(type, ids) }

    /** null if the user is not logged in to this source. */
    private suspend fun runSource(
        source: TrainingSource,
        windowDays: Int,
        force: Boolean,
        dryRun: Boolean,
        calories: CalorieMode,
    ): SourceRun? = try {
        source.connect()?.let { session ->
            debug.log(DebugCategory.ENGINE, "${source.id}: start, window $windowDays days, force=$force, dryRun=$dryRun, zone=$zone, calories=$calories")
            val today = LocalDate.now(clock.withZone(zone))
            val start = today.minusDays((windowDays - 1).toLong())
            // Released duplicates are written again however old they are, other days before the window are left alone
            val released = if (dryRun) emptySet() else released(source)
            val state = storage.syncState(source.id)
            val from = released.minOfOrNull { LocalDate.parse(state.dayOf(it)) }?.let { minOf(it, start) } ?: start
            val overview = session.overview(from, today).let { all ->
                if (from == start) all else all.copy(items = all.items.filter { it.key in released || LocalDate.parse(it.day) >= start })
            }
            // In batches: WorkManager stops a run after ten minutes, and what is written by then must count
            val done = mutableSetOf<String>()
            var batch = sync(source, session, overview, start, today, force, dryRun, calories, released, done)
            var result = batch.result
            while (batch.more) {
                batch = sync(source, session, overview, start, today, force, dryRun, calories, released, done)
                result += batch.result
            }
            result = result.copy(requests = session.requests)
            debug.log(DebugCategory.ENGINE, "${source.id}: end, ${result.summary()}, ${session.requests} requests")
            SourceRun(source.id, result)
        }
    } catch (e: AuthExpiredException) {
        debug.log(DebugCategory.AUTH, "${source.id}: login expired or invalid, logged out", e.message, error = true)
        if (!dryRun) source.logout()
        SourceRun(source.id, error = e)
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive() // worker stopped: end the whole run, not just this source
        debug.log(DebugCategory.ENGINE, "${source.id}: aborted, ${e.javaClass.simpleName}", e.stackTraceToString().take(3000), error = true)
        SourceRun(source.id, error = e)
    }

    /** [more]: there are changed workouts left for another batch */
    private class Batch(val result: SyncResult, val more: Boolean)

    /** Writes at most [BATCH] workouts, newest first, and remembers them in [done]. The last batch also handles the body weight. */
    private suspend fun sync(
        source: TrainingSource,
        session: SourceSession,
        overview: SourceOverview,
        start: LocalDate,
        today: LocalDate,
        forceRequested: Boolean,
        dryRun: Boolean,
        calories: CalorieMode,
        released: Set<String>,
        done: MutableSet<String>,
    ): Batch {
        val now = clock.millis()
        val state = storage.syncState(source.id)
        val oldLedger = storage.ledger()
        /** Where a workout or weight of this source sits in the shared ledger */
        fun inLedger(key: String) = source.id.ledgerKey(key)
        // A ledger from 0.1 holds German display text: rewrite the window once so it gets codes
        val outdated = oldLedger.outdatedSources()
        val upgrade = !dryRun && source.id in outdated
        if (upgrade) debug.log(DebugCategory.ENGINE, "Ledger entries from an older version: rewriting the window")
        val force = forceRequested || upgrade

        // 1. Overview of the window
        val workouts = overview.items.associateBy { it.key }
        if (done.isEmpty()) debug.log(DebugCategory.ENGINE, "${workouts.size} workouts in window $start to $today" +
            if (overview.coveredFrom > start) ", incomplete before ${overview.coveredFrom}" else "",
            workouts.values.joinToString("\n") { "${it.key}: ${it.signature}" })

        val upserts = mutableListOf<Record>()
        val newDays = state.days.toMutableMap()
        val newDates = state.dates.toMutableMap()
        val newHeld = state.held.toMutableMap()
        val choices = storage.duplicateChoices()
        val newDistances = state.distanceIds.toMutableMap()
        val ledgerDays = oldLedger.days.toMutableMap()
        val previewDays = mutableMapOf<String, LedgerDay>()
        val deleteSessions = mutableListOf<String>()
        val deleteDistances = mutableListOf<String>()
        val deleteCalories = mutableListOf<String>()
        val newCalories = state.calories.toMutableMap()
        val weight = (calories as? CalorieMode.On)?.weight
        if (calories is CalorieMode.On && weight == null) {
            debug.log(DebugCategory.ENGINE, "Calories: no body weight in Health Connect, no estimate, existing records stay")
        }
        // Without write permission every delete would throw a SecurityException and abort the whole run
        val canWriteKcal = (calories is CalorieMode.On || state.calories.isNotEmpty()) &&
            health.canWrite(ActiveCaloriesBurnedRecord::class)

        /** Remove a workout's calorie record; without write permission it stays in the state for later. */
        fun dropCalories(key: String, reason: String): Boolean {
            if (key !in newCalories) return false
            if (!canWriteKcal) {
                debug.log(DebugCategory.ENGINE, "$key: calorie record should go ($reason), no write permission, kept for now", error = true)
                return false
            }
            deleteCalories += source.calorieId(key)
            newCalories.remove(key)
            return true
        }

        /** Estimates, appends the record to [upserts] and returns the ledger entry; null = nothing to do. */
        fun calorieFor(key: String, start: Instant, end: Instant, activeSeconds: Long, endurance: Boolean, force: Boolean): LedgerCalories? {
            val w = weight ?: return null
            if (!dryRun && !canWriteKcal) return null
            val est = Mapper.estimateCalories(activeSeconds, endurance, w.kg) ?: return null
            val sig = "${w.kg}|$activeSeconds|${est.met}"
            val entry = LedgerCalories(est.kcal, est.met, est.minutes, w, source.calorieId(key))
            if (!force && state.calories[key] == sig) return entry
            debug.log(DebugCategory.ENGINE, "$key: calories ${est.kcal} kcal = (${est.met} - 1) x ${w.kg} kg x ${est.minutes} min active")
            if (!dryRun) {
                upserts += Mapper.calorieRecord(source.calorieId(key), start, end, est.kcal, zone, now)
                newCalories[key] = sig
            }
            return entry
        }
        // Heart rate, power and so on are optional: without permission they are left out, not an error
        val newExtras = state.extras.toMutableMap()
        val newLeftOut = state.leftOut.toMutableMap()
        val deleteExtras = mutableListOf<String>()
        val writable = mutableMapOf<KClass<out Record>, Boolean>()
        suspend fun canWrite(type: KClass<out Record>) = writable.getOrPut(type) { health.canWrite(type) }

        /** Deletes the workout's extra records except [keep]; those without write permission stay in the state for later. */
        suspend fun replaceExtras(key: String, keep: List<String> = emptyList()) {
            val (gone, stuck) = (state.extras[key].orEmpty() - keep.toSet()).partition { canWrite(ExtraRecords.type(it)) }
            deleteExtras += gone
            if ((keep + stuck).isEmpty()) newExtras.remove(key) else newExtras[key] = keep + stuck
        }
        if (!dryRun) state.extras.keys.filter { it !in state.days && it !in workouts }.forEach { replaceExtras(it) }

        var written = 0
        var unchanged = 0
        var skipped = 0

        var fetched = 0
        var more = false

        // 2. Changed or new workouts
        for ((key, item) in workouts.entries.sortedByDescending { it.value.day }) {
            if (key in done) continue
            val sig = item.signature
            // Types that were not allowed last time but are now: fetch again to add them
            val nowAllowed = state.leftOut[key].orEmpty().any { canWrite(ExtraRecords.types.getValue(it)) }
            // Still a duplicate of what another source has written: nothing to do
            if (!force && state.held[key] == sig && ledgerDays[inLedger(key)]?.let { Duplicates.isHeld(it, ledgerDays, choices) } == true) {
                unchanged++
                // Left behind if the permission to delete them was missing
                dropCalories(key, "duplicate")
                replaceExtras(key)
                continue
            }
            if (!force && !nowAllowed && state.days[key] == sig) {
                unchanged++
                val old = ledgerDays[inLedger(key)]
                val hc = old?.hc
                if (weight != null && hc != null && hc.activeSeconds > 0) {
                    val c = calorieFor(key, OffsetDateTime.parse(hc.start).toInstant(), OffsetDateTime.parse(hc.end).toInstant(),
                        hc.activeSeconds, hc.endurance, force = false)
                    if (c != null && c != old.calories) ledgerDays[inLedger(key)] = old.copy(calories = c)
                }
                continue
            }
            if (!dryRun && fetched == BATCH) { more = true; break }
            fetched++
            done += key
            debug.log(DebugCategory.ENGINE, "$key: ${if (state.days[key] == null) "new" else "changed"} (old=${state.days[key]}, new=$sig)")
            /** An upgrade forces only this run, so what it could not do must look changed on the next one */
            fun retryAfterUpgrade() {
                if (!upgrade) return
                if (key in newDays) newDays[key] = "$sig (incomplete)"
                if (key in newHeld) newHeld[key] = "$sig (incomplete)"
            }
            val raw = session.fetch(item)
            // One broken workout must not block all others: skip it and leave its state untouched
            val mapped = try {
                raw.map(zone, now)
            } catch (e: IllegalArgumentException) {
                retryAfterUpgrade()
                skipped++; debug.log(DebugCategory.ENGINE, "$key: skipped, data cannot be mapped", e.message, error = true); continue
            } catch (e: IllegalStateException) {
                retryAfterUpgrade()
                skipped++; debug.log(DebugCategory.ENGINE, "$key: skipped, data cannot be mapped", e.message, error = true); continue
            }
            if (upgrade && mapped?.partial == true && key in state.days) {
                // What is there is more than what would replace it
                retryAfterUpgrade()
                skipped++; debug.log(DebugCategory.ENGINE, "$key: not rewritten yet, part of the data could not be read", error = true); continue
            }
            val records = mapped?.records
            records?.warnings?.forEach { debug.log(DebugCategory.ENGINE, "$key: $it", error = true) }
            val oldDist = state.distanceIds[key].orEmpty()
            if (records == null) {
                debug.log(DebugCategory.ENGINE, "$key: overview reports training, details are empty")
                if (key in state.days) deleteSessions += source.sessionId(key)
                dropCalories(key, "workout empty")
                replaceExtras(key)
                deleteDistances += oldDist
                newDays.remove(key); newDistances.remove(key); newHeld.remove(key)
                ledgerDays[inLedger(key)]?.let { ledgerDays[inLedger(key)] = it.copy(status = LedgerStatus.DELETED, syncedAtMs = now) }
                continue
            }
            // A new duplicate is not written in the first place; one already written is removed after the run (holdDuplicates)
            val asIs = mapped.entry.copy(status = LedgerStatus.SYNCED, syncedAtMs = now, source = source.id, key = key.takeIf { it != item.day })
            if (!dryRun && key !in state.days && Duplicates.isHeld(asIs, ledgerDays, choices)) {
                debug.log(DebugCategory.ENGINE, "$key: duplicate of another service, not written")
                dropCalories(key, "duplicate")
                replaceExtras(key)
                newHeld[key] = if (mapped.incomplete) "$sig (incomplete)" else sig
                if (key != item.day) newDates[key] = item.day
                ledgerDays[inLedger(key)] = asIs.asDuplicate()
                continue
            }
            val kcal = calorieFor(key, records.session.startTime, records.session.endTime, records.activeSeconds, records.endurance, force = true)
            // Workout changed but no new estimate possible: the old record has the old time range, so drop it
            // (only on a real change; on a forced run without changes the old record is still correct)
            if (kcal == null && calories is CalorieMode.On && !dryRun && state.days[key] != sig) {
                dropCalories(key, "workout changed, no new estimate")
            }
            val entry = asIs.copy(status = if (dryRun) LedgerStatus.PREVIEW else LedgerStatus.SYNCED, calories = kcal)
            if (dryRun) { previewDays[inLedger(key)] = entry; written++; continue }
            upserts += records.session
            upserts += records.distances
            val (extras, notAllowed) = records.extras.partition { canWrite(it::class) }
            upserts += extras
            // An incomplete workout does not say which of the earlier records are obsolete
            val earlier = if (mapped.incomplete) state.extras[key].orEmpty() else emptyList()
            replaceExtras(key, keep = (extras.map(ExtraRecords::ref) + earlier).distinct())
            if (notAllowed.isEmpty()) newLeftOut.remove(key) else newLeftOut[key] = notAllowed.map(ExtraRecords::name).toSet()
            val distIds = records.distances.map { it.metadata.clientRecordId!! }
            deleteDistances += oldDist - distIds.toSet()
            newDays[key] = if (mapped.incomplete) "$sig (incomplete)" else sig // differs, so the next run fetches it again
            newHeld.remove(key)
            if (key != item.day) newDates[key] = item.day
            if (distIds.isEmpty()) newDistances.remove(key) else newDistances[key] = distIds
            ledgerDays[inLedger(key)] = entry
            written++
        }

        // 3. Workouts in the window that no longer exist in the source, as far back as it could tell
        val deleteFrom = maxOf(start, overview.coveredFrom)
        var deletedDays = 0
        for (key in state.days.keys) {
            val d = LocalDate.parse(state.dayOf(key))
            if (d < deleteFrom || d > today || key in workouts) continue
            debug.log(DebugCategory.ENGINE, "$key: no longer in ${source.id}, deleting")
            deleteSessions += source.sessionId(key)
            dropCalories(key, "deleted in ${source.id}")
            replaceExtras(key)
            deleteDistances += state.distanceIds[key].orEmpty()
            newDays.remove(key); newDistances.remove(key)
            ledgerDays[inLedger(key)]?.let { ledgerDays[inLedger(key)] = it.copy(status = LedgerStatus.DELETED, syncedAtMs = now) }
            deletedDays++
        }

        for (key in state.held.keys) {
            val d = LocalDate.parse(state.dayOf(key))
            // Also before the window, if it was released and therefore asked for
            val covered = d >= deleteFrom || (key in released && d >= overview.coveredFrom)
            if (!covered || d > today || key in workouts) continue
            newHeld.remove(key); ledgerDays.remove(inLedger(key)) // was not in Health Connect
        }

        // 3b. Calorie estimate switched off: remove all own calorie records
        if (calories is CalorieMode.Off && newCalories.isNotEmpty()) {
            debug.log(DebugCategory.ENGINE, "Calorie estimate off: deleting ${newCalories.size} calorie records")
            for (d in newCalories.keys.toList()) {
                if (dropCalories(d, "estimate switched off")) ledgerDays[inLedger(d)]?.let { ledgerDays[inLedger(d)] = it.copy(calories = null) }
            }
        }

        // 4. Body weight
        // Without permission the weight is left out and the trainings are still written; the state stays as it is
        val withWeights = !more && (dryRun || health.canWrite(WeightRecord::class))
        val weights = if (withWeights) session.weights() else emptyList()
        val newWeights = state.weights.toMutableMap()
        val ledgerWeights = oldLedger.weights.toMutableMap()
        val previewWeights = mutableMapOf<String, LedgerWeight>()
        val deleteWeights = mutableListOf<String>()
        var weightsWritten = 0
        val seen = mutableSetOf<String>()
        for (w in weights) {
            val date = w.date
            if (date < start || date > today) continue
            seen += w.id
            val sig = "$date|${w.kg}"
            if (!force && state.weights[w.id] == sig) continue
            val rec = Mapper.weightRecord(source.weightId(w.id), date, w.kg, zone, now) ?: continue
            val entry = LedgerWeight(w.id, date.toString(), w.kg ?: 0.0,
                if (dryRun) LedgerStatus.PREVIEW else LedgerStatus.SYNCED, now, source.weightId(w.id), source.id)
            if (dryRun) { previewWeights[inLedger(w.id)] = entry; weightsWritten++; continue }
            upserts += rec; newWeights[w.id] = sig; ledgerWeights[inLedger(w.id)] = entry; weightsWritten++
        }
        if (withWeights) for ((id, sig) in state.weights) {
            val date = LocalDate.parse(sig.substringBefore("|"))
            if (date < start || date > today || id in seen) continue
            deleteWeights += source.weightId(id)
            newWeights.remove(id)
            ledgerWeights[inLedger(id)]?.let { ledgerWeights[inLedger(id)] = it.copy(status = LedgerStatus.DELETED, syncedAtMs = now) }
        }

        if (dryRun) {
            debug.log(DebugCategory.ENGINE, "Preview: ${previewDays.size} workouts, ${previewWeights.size} weight values, nothing written")
            return Batch(SyncResult(written, 0, weightsWritten, 0, unchanged, preview = Ledger(previewDays, previewWeights), daysSkipped = skipped), more = false)
        }

        // 5. Write, then persist the state
        if (upserts.isNotEmpty()) {
            health.upsert(upserts)
            debug.log(DebugCategory.HEALTH, "insertRecords: ${upserts.size} Records",
                upserts.joinToString("\n") { "${it::class.simpleName} ${it.metadata.clientRecordId} v${it.metadata.clientRecordVersion}" })
        }
        if (deleteSessions.isNotEmpty()) health.delete(ExerciseSessionRecord::class, deleteSessions)
        if (deleteDistances.isNotEmpty()) health.delete(DistanceRecord::class, deleteDistances)
        if (deleteWeights.isNotEmpty()) health.delete(WeightRecord::class, deleteWeights)
        if (deleteCalories.isNotEmpty()) health.delete(ActiveCaloriesBurnedRecord::class, deleteCalories)
        deleteExtras(deleteExtras)
        val allDeletes = deleteSessions + deleteDistances + deleteWeights + deleteCalories + deleteExtras
        if (allDeletes.isNotEmpty()) debug.log(DebugCategory.HEALTH, "deleteRecords: ${allDeletes.size} Records", allDeletes.joinToString("\n"))
        // A date is needed as long as the workout or a record of it (kept without write permission) is remembered
        val dates = newDates.filterKeys { it in newDays || it in newCalories || it in newExtras || it in newHeld }
        storage.saveSyncState(source.id, SyncState(newDays, newDistances, newWeights, newCalories, dates, newExtras, newLeftOut.filterKeys { it in newDays }, newHeld))
        // Another source may still have to rewrite its old entries
        storage.saveLedger(Ledger(ledgerDays, ledgerWeights, Ledger.CURRENT_VERSION, if (more) outdated else outdated - source.id))

        // The last batch goes through all workouts, so only that one counts the unchanged
        return Batch(SyncResult(written, deletedDays, weightsWritten, deleteWeights.size, if (more) 0 else unchanged, daysSkipped = skipped), more)
    }

    companion object {
        /** Process-wide: the periodic run, the "now" run and the preview must never overlap */
        private val lock = Mutex()

        /** Workouts per batch. One can take a handful of requests with a pause before each. */
        const val BATCH = 20

        /** In place of a fingerprint while records are being deleted; matches none */
        private const val DELETING = "deleting"
    }
}
