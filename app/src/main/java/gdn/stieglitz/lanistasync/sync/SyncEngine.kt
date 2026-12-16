package gdn.stieglitz.lanistasync.sync

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import gdn.stieglitz.lanistasync.data.AuthExpiredException
import gdn.stieglitz.lanistasync.data.DebugCategory
import gdn.stieglitz.lanistasync.data.DebugSink
import gdn.stieglitz.lanistasync.data.LanistaApi
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerCalories
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.LedgerWeight
import gdn.stieglitz.lanistasync.data.NoDebug
import gdn.stieglitz.lanistasync.data.SyncCounts
import gdn.stieglitz.lanistasync.data.SyncState
import gdn.stieglitz.lanistasync.data.TimelineItem
import gdn.stieglitz.lanistasync.data.WeightReading
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** What the engine needs to store and read; replaced by a fake in tests. */
interface SyncStorage {
    suspend fun token(): String?
    suspend fun clearToken()
    suspend fun syncState(): SyncState
    suspend fun saveSyncState(state: SyncState)
    suspend fun exerciseNames(): Map<String, String>
    suspend fun saveExerciseNames(names: Map<String, String>)
    suspend fun ledger(): Ledger
    suspend fun saveLedger(ledger: Ledger)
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

class NotLoggedInException : Exception("Not logged in to Lanista")

/**
 * One sync run for the last [windowDays] days.
 *
 * Changes are detected from the daily overview (sets, volume, cardio per day), so only
 * changed days need a details request. Records are upserted
 * (clientRecordId + clientRecordVersion = time of the run, so always higher).
 * With dryRun everything is read and mapped, but nothing is written or stored.
 */
class SyncEngine(
    private val api: LanistaApi,
    private val storage: SyncStorage,
    private val health: HealthWriter,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val clock: Clock = Clock.systemUTC(),
    private val language: String = Locale.getDefault().language.uppercase(Locale.ROOT).ifBlank { "DE" },
    private val debug: DebugSink = NoDebug,
) {
    private var requests = 0

    suspend fun run(
        windowDays: Int,
        force: Boolean = false,
        dryRun: Boolean = false,
        calories: CalorieMode = CalorieMode.Off,
    ): SyncResult = lock.withLock { runLocked(windowDays, force, dryRun, calories) }

    /**
     * Deletes every record this app wrote according to its state, then clears state and ledger.
     * Replaces the old plain state reset, which left orphaned records behind.
     */
    suspend fun purge(): Int = lock.withLock {
        val state = storage.syncState()
        val sessions = state.days.keys.map(Mapper::sessionId)
        val distances = state.distanceIds.values.flatten()
        val weights = state.weights.keys.map(Mapper::weightId)
        val kcal = state.calories.keys.map(Mapper::calorieId)
        if (sessions.isNotEmpty()) health.delete(ExerciseSessionRecord::class, sessions)
        if (distances.isNotEmpty()) health.delete(DistanceRecord::class, distances)
        if (weights.isNotEmpty()) health.delete(WeightRecord::class, weights)
        val keepKcal = kcal.isNotEmpty() && !health.canWrite(ActiveCaloriesBurnedRecord::class)
        if (kcal.isNotEmpty() && !keepKcal) health.delete(ActiveCaloriesBurnedRecord::class, kcal)
        storage.saveSyncState(if (keepKcal) SyncState(calories = state.calories) else SyncState())
        storage.saveLedger(Ledger())
        val n = sessions.size + distances.size + weights.size + if (keepKcal) 0 else kcal.size
        debug.log(DebugCategory.HEALTH, "Reset: deleted $n own records" +
            if (keepKcal) ", kept ${kcal.size} calorie records (no write permission)" else "")
        n
    }

    private suspend fun runLocked(
        windowDays: Int,
        force: Boolean,
        dryRun: Boolean,
        calories: CalorieMode,
    ): SyncResult {
        val token = storage.token() ?: throw NotLoggedInException()
        requests = 0
        debug.log(DebugCategory.ENGINE, "Start: window $windowDays days, force=$force, dryRun=$dryRun, zone=$zone, calories=$calories")
        try {
            return runWithToken(token, windowDays, force || dryRun, dryRun, calories).also {
                debug.log(DebugCategory.ENGINE, "End: ${it.summary()}, $requests requests")
            }
        } catch (e: AuthExpiredException) {
            debug.log(DebugCategory.AUTH, "Token expired or invalid, logged out", e.message, error = true)
            if (!dryRun) storage.clearToken()
            throw e
        } catch (e: Exception) {
            debug.log(DebugCategory.ENGINE, "Aborted: ${e.javaClass.simpleName}", e.stackTraceToString().take(3000), error = true)
            throw e
        }
    }

    private suspend fun runWithToken(
        token: String,
        windowDays: Int,
        forceRequested: Boolean,
        dryRun: Boolean,
        calories: CalorieMode,
    ): SyncResult {
        val today = LocalDate.now(clock.withZone(zone))
        val start = today.minusDays((windowDays - 1).toLong())
        val now = clock.millis()
        val version = now
        val state = storage.syncState()
        val oldLedger = storage.ledger()
        // A ledger from 0.1 holds German display text: rewrite the window once so it gets codes
        val upgrade = !dryRun && oldLedger.version < Ledger.CURRENT_VERSION && oldLedger.days.isNotEmpty()
        if (upgrade) debug.log(DebugCategory.ENGINE, "Ledger version ${oldLedger.version} < ${Ledger.CURRENT_VERSION}: rewriting the window")
        val force = forceRequested || upgrade
        val names = storage.exerciseNames().toMutableMap()

        // 1. Daily overview in the window (sorted descending, verified live)
        val items = timelineInWindow(token, start, today)
        val trainingDays = items.filter { (it.sets ?: 0) > 0 || (it.cardio ?: 0) > 0 || (it.cardioSeconds ?: 0) > 0 }
            .associateBy { it.day }
        debug.log(DebugCategory.ENGINE, "${trainingDays.size} training days in window $start to $today",
            trainingDays.values.joinToString("\n") { "${it.day}: ${signature(it)}" })

        val upserts = mutableListOf<Record>()
        val newDays = state.days.toMutableMap()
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

        /** Remove a day's calorie record; without write permission it stays in the state for later. */
        fun dropCalories(day: String, reason: String): Boolean {
            if (day !in newCalories) return false
            if (!canWriteKcal) {
                debug.log(DebugCategory.ENGINE, "$day: calorie record should go ($reason), no write permission, kept for now", error = true)
                return false
            }
            deleteCalories += Mapper.calorieId(day)
            newCalories.remove(day)
            return true
        }

        /** Estimates, appends the record to [upserts] and returns the ledger entry; null = nothing to do. */
        fun calorieFor(day: String, start: Instant, end: Instant, activeSeconds: Long, endurance: Boolean, force: Boolean): LedgerCalories? {
            val w = weight ?: return null
            if (!dryRun && !canWriteKcal) return null
            val est = Mapper.estimateCalories(activeSeconds, endurance, w.kg) ?: return null
            val sig = "${w.kg}|$activeSeconds|${est.met}"
            val entry = LedgerCalories(est.kcal, est.met, est.minutes, w, Mapper.calorieId(day))
            if (!force && state.calories[day] == sig) return entry
            debug.log(DebugCategory.ENGINE, "$day: calories ${est.kcal} kcal = (${est.met} - 1) x ${w.kg} kg x ${est.minutes} min active")
            if (!dryRun) {
                upserts += Mapper.calorieRecord(day, start, end, est.kcal, zone, version)
                newCalories[day] = sig
            }
            return entry
        }
        var written = 0
        var unchanged = 0
        var skipped = 0

        // 2. Changed or new days
        for ((day, item) in trainingDays) {
            val sig = signature(item)
            if (!force && state.days[day] == sig) {
                unchanged++
                val old = ledgerDays[day]
                val hc = old?.hc
                if (weight != null && hc != null && hc.activeSeconds > 0) {
                    val c = calorieFor(day, OffsetDateTime.parse(hc.start).toInstant(), OffsetDateTime.parse(hc.end).toInstant(),
                        hc.activeSeconds, hc.endurance, force = false)
                    if (c != null && c != old.calories) ledgerDays[day] = old.copy(calories = c)
                }
                continue
            }
            debug.log(DebugCategory.ENGINE, "$day: ${if (state.days[day] == null) "new" else "changed"} (old=${state.days[day]}, new=$sig)")
            val sets = api.dayDetails(token, day).also { requests++ }
            sets.mapNotNull { it.exercise_id }.distinct().filter { it !in names }.forEach { id ->
                api.exercise(token, id, language).also { requests++ }?.name?.let { names[id] = it }
            }
            // One broken day must not block all others: skip it and leave its state untouched
            val mapped = try {
                Mapper.mapDay(day, sets, names, zone, version)
            } catch (e: IllegalArgumentException) {
                skipped++; debug.log(DebugCategory.ENGINE, "$day: skipped, data cannot be mapped", e.message, error = true); continue
            } catch (e: IllegalStateException) {
                skipped++; debug.log(DebugCategory.ENGINE, "$day: skipped, data cannot be mapped", e.message, error = true); continue
            }
            mapped?.warnings?.forEach { debug.log(DebugCategory.ENGINE, "$day: $it", error = true) }
            val oldDist = state.distanceIds[day].orEmpty()
            if (mapped == null) {
                debug.log(DebugCategory.ENGINE, "$day: overview reports training, details are empty")
                if (day in state.days) deleteSessions += Mapper.sessionId(day)
                dropCalories(day, "day empty")
                deleteDistances += oldDist
                newDays.remove(day); newDistances.remove(day)
                ledgerDays[day]?.let { ledgerDays[day] = it.copy(status = LedgerStatus.DELETED, syncedAtMs = now) }
                continue
            }
            val status = if (dryRun) LedgerStatus.PREVIEW else LedgerStatus.SYNCED
            val kcal = calorieFor(day, mapped.session.startTime, mapped.session.endTime, mapped.activeSeconds, mapped.endurance, force = true)
            // Day changed but no new estimate possible: the old record has the old time range, so drop it
            // (only on a real change; on a forced run without changes the old record is still correct)
            if (kcal == null && calories is CalorieMode.On && !dryRun && state.days[day] != sig) {
                dropCalories(day, "day changed, no new estimate")
            }
            val described = Mapper.describeDay(day, sets, names, zone, mapped, status, now).copy(calories = kcal)
            if (dryRun) { previewDays[day] = described; written++; continue }
            upserts += mapped.session
            upserts += mapped.distances
            val distIds = mapped.distances.map { it.metadata.clientRecordId!! }
            deleteDistances += oldDist - distIds.toSet()
            newDays[day] = sig
            if (distIds.isEmpty()) newDistances.remove(day) else newDistances[day] = distIds
            ledgerDays[day] = described
            written++
        }

        // 3. Days in the window that no longer exist in Lanista
        var deletedDays = 0
        for (day in state.days.keys) {
            val d = LocalDate.parse(day)
            if (d < start || d > today || day in trainingDays) continue
            debug.log(DebugCategory.ENGINE, "$day: no longer in Lanista, deleting")
            deleteSessions += Mapper.sessionId(day)
            dropCalories(day, "day deleted in Lanista")
            deleteDistances += state.distanceIds[day].orEmpty()
            newDays.remove(day); newDistances.remove(day)
            ledgerDays[day]?.let { ledgerDays[day] = it.copy(status = LedgerStatus.DELETED, syncedAtMs = now) }
            deletedDays++
        }

        // 3b. Calorie estimate switched off: remove all own calorie records
        if (calories is CalorieMode.Off && newCalories.isNotEmpty()) {
            debug.log(DebugCategory.ENGINE, "Calorie estimate off: deleting ${newCalories.size} calorie records")
            for (d in newCalories.keys.toList()) {
                if (dropCalories(d, "estimate switched off")) ledgerDays[d]?.let { ledgerDays[d] = it.copy(calories = null) }
            }
        }

        // 4. Body weight
        val weights = api.weights(token).also { requests++ }
        val newWeights = state.weights.toMutableMap()
        val ledgerWeights = oldLedger.weights.toMutableMap()
        val previewWeights = mutableMapOf<String, LedgerWeight>()
        val deleteWeights = mutableListOf<String>()
        var weightsWritten = 0
        val seen = mutableSetOf<String>()
        for (w in weights) {
            val date = Mapper.parseDate(w.record_date) ?: continue
            if (date < start || date > today) continue
            seen += w.id
            val sig = "$date|${w.value}"
            if (!force && state.weights[w.id] == sig) continue
            val rec = Mapper.mapWeight(w, zone, version) ?: continue
            val entry = LedgerWeight(w.id, date.toString(), w.value ?: 0.0,
                if (dryRun) LedgerStatus.PREVIEW else LedgerStatus.SYNCED, now, Mapper.weightId(w.id))
            if (dryRun) { previewWeights[w.id] = entry; weightsWritten++; continue }
            upserts += rec; newWeights[w.id] = sig; ledgerWeights[w.id] = entry; weightsWritten++
        }
        for ((id, sig) in state.weights) {
            val date = LocalDate.parse(sig.substringBefore("|"))
            if (date < start || date > today || id in seen) continue
            deleteWeights += Mapper.weightId(id)
            newWeights.remove(id)
            ledgerWeights[id]?.let { ledgerWeights[id] = it.copy(status = LedgerStatus.DELETED, syncedAtMs = now) }
        }

        storage.saveExerciseNames(names)
        if (dryRun) {
            debug.log(DebugCategory.ENGINE, "Preview: ${previewDays.size} days, ${previewWeights.size} weight values, nothing written")
            return SyncResult(written, 0, weightsWritten, 0, unchanged, requests, Ledger(previewDays, previewWeights), skipped)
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
        val allDeletes = deleteSessions + deleteDistances + deleteWeights + deleteCalories
        if (allDeletes.isNotEmpty()) debug.log(DebugCategory.HEALTH, "deleteRecords: ${allDeletes.size} Records", allDeletes.joinToString("\n"))
        storage.saveSyncState(SyncState(newDays, newDistances, newWeights, newCalories))
        storage.saveLedger(Ledger(ledgerDays, ledgerWeights, Ledger.CURRENT_VERSION))

        return SyncResult(written, deletedDays, weightsWritten, deleteWeights.size, unchanged, requests, daysSkipped = skipped)
    }

    private suspend fun timelineInWindow(token: String, start: LocalDate, end: LocalDate): List<TimelineItem> {
        val out = mutableListOf<TimelineItem>()
        var cursor: String? = null
        repeat(MAX_PAGES) {
            val page = api.timeline(token, PAGE_SIZE, cursor).also { requests++ }
            val days = page.items.mapNotNull { item -> Mapper.parseDate(item.day)?.let { it to item } }
            days.filter { (d, _) -> d in start..end }.forEach { out += it.second }
            if (!page.hasMore || page.nextCursor == null) return out
            if (days.isEmpty() || days.minOf { it.first } < start) return out
            cursor = page.nextCursor
        }
        return out
    }

    private fun signature(i: TimelineItem) = "${i.sets}|${i.weight}|${i.cardio}|${i.cardioSeconds}|${i.workouts}"

    companion object {
        /** Process-wide: the periodic run, the "now" run and the preview must never overlap */
        private val lock = Mutex()
        private const val PAGE_SIZE = 21
        private const val MAX_PAGES = 60
    }
}
