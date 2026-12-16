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

/** Was die Engine speichern/lesen muss; im Test durch eine Attrappe ersetzbar. */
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
    /** Nur bei dryRun: was geschrieben wuerde */
    val preview: Ledger? = null,
    /** Tage, deren Daten sich nicht abbilden liessen; der Rest wurde trotzdem uebertragen */
    val daysSkipped: Int = 0,
) {
    fun summary() = buildString {
        append("$daysWritten Trainingstage geschrieben")
        if (daysDeleted > 0) append(", $daysDeleted gelöscht")
        if (daysUnchanged > 0) append(", $daysUnchanged unverändert")
        if (weightsWritten + weightsDeleted > 0) append(", Gewicht: $weightsWritten neu/geändert, $weightsDeleted gelöscht")
        if (daysSkipped > 0) append(", $daysSkipped Tage übersprungen (siehe Debug-Protokoll)")
    }
}

/** Kalorienschaetzung: aus, oder an mit dem Gewicht aus Health Connect (null = keins gefunden). */
sealed interface CalorieMode {
    data object Off : CalorieMode
    data class On(val weight: WeightReading?) : CalorieMode
}

class NotLoggedInException : Exception("Nicht bei Lanista angemeldet")

/**
 * Ein Sync-Lauf fuer die letzten [windowDays] Tage.
 *
 * Aenderungserkennung ueber die Tagesuebersicht (Saetze, Volumen, Cardio pro Tag): nur
 * geaenderte Tage brauchen eine Detailabfrage. Geschrieben wird per Upsert
 * (clientRecordId + clientRecordVersion = Zeitpunkt des Laufs, also immer hoeher).
 * Mit dryRun wird alles gelesen und abgebildet, aber nichts geschrieben oder gespeichert.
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
     * Entfernt alle Records, die diese App laut Zustand geschrieben hat, und leert Zustand und Ledger.
     * Ersetzt das blosse Zuruecksetzen des Zustands, das Records verwaist zurueckliess.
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
        debug.log(DebugCategory.HEALTH, "Zurückgesetzt: $n eigene Records gelöscht" +
            if (keepKcal) ", ${kcal.size} Kalorien-Records behalten (Schreibrecht fehlt)" else "")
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
        debug.log(DebugCategory.ENGINE, "Start: Fenster $windowDays Tage, force=$force, dryRun=$dryRun, Zone=$zone, Kalorien=$calories")
        try {
            return runWithToken(token, windowDays, force || dryRun, dryRun, calories).also {
                debug.log(DebugCategory.ENGINE, "Ende: ${it.summary()}, $requests Requests")
            }
        } catch (e: AuthExpiredException) {
            debug.log(DebugCategory.AUTH, "Token abgelaufen oder ungültig, abgemeldet", e.message, error = true)
            if (!dryRun) storage.clearToken()
            throw e
        } catch (e: Exception) {
            debug.log(DebugCategory.ENGINE, "Abbruch: ${e.javaClass.simpleName}", e.stackTraceToString().take(3000), error = true)
            throw e
        }
    }

    private suspend fun runWithToken(
        token: String,
        windowDays: Int,
        force: Boolean,
        dryRun: Boolean,
        calories: CalorieMode,
    ): SyncResult {
        val today = LocalDate.now(clock.withZone(zone))
        val start = today.minusDays((windowDays - 1).toLong())
        val now = clock.millis()
        val version = now
        val state = storage.syncState()
        val oldLedger = storage.ledger()
        val names = storage.exerciseNames().toMutableMap()

        // 1. Tagesuebersicht im Fenster (absteigend sortiert, live belegt)
        val items = timelineInWindow(token, start, today)
        val trainingDays = items.filter { (it.sets ?: 0) > 0 || (it.cardio ?: 0) > 0 || (it.cardioSeconds ?: 0) > 0 }
            .associateBy { it.day }
        debug.log(DebugCategory.ENGINE, "${trainingDays.size} Trainingstage im Fenster $start bis $today",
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
            debug.log(DebugCategory.ENGINE, "Kalorien: kein Körpergewicht in Health Connect, keine Schätzung, bestehende bleiben")
        }
        // Ohne Schreibrecht wuerde jedes Loeschen eine SecurityException werfen und den ganzen Lauf abbrechen
        val canWriteKcal = (calories is CalorieMode.On || state.calories.isNotEmpty()) &&
            health.canWrite(ActiveCaloriesBurnedRecord::class)

        /** Kalorien-Record eines Tages entfernen; ohne Schreibrecht bleibt er im Zustand fuer spaeter. */
        fun dropCalories(day: String, reason: String): Boolean {
            if (day !in newCalories) return false
            if (!canWriteKcal) {
                debug.log(DebugCategory.ENGINE, "$day: Kalorien-Record müsste weg ($reason), Schreibrecht fehlt, bleibt vorerst", error = true)
                return false
            }
            deleteCalories += Mapper.calorieId(day)
            newCalories.remove(day)
            return true
        }

        /** Schaetzt, haengt Record an [upserts] und liefert den Ledger-Eintrag; null = nichts zu tun. */
        fun calorieFor(day: String, start: Instant, end: Instant, activeSeconds: Long, endurance: Boolean, force: Boolean): LedgerCalories? {
            val w = weight ?: return null
            if (!dryRun && !canWriteKcal) return null
            val est = Mapper.estimateCalories(activeSeconds, endurance, w.kg) ?: return null
            val sig = "${w.kg}|$activeSeconds|${est.met}"
            val entry = LedgerCalories(est.kcal, est.met, est.minutes, w, Mapper.calorieId(day))
            if (!force && state.calories[day] == sig) return entry
            debug.log(DebugCategory.ENGINE, "$day: Kalorien ${est.kcal} kcal = (${est.met} - 1) x ${w.kg} kg x ${est.minutes} min aktiv")
            if (!dryRun) {
                upserts += Mapper.calorieRecord(day, start, end, est.kcal, zone, version)
                newCalories[day] = sig
            }
            return entry
        }
        var written = 0
        var unchanged = 0
        var skipped = 0

        // 2. Geaenderte oder neue Tage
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
            debug.log(DebugCategory.ENGINE, "$day: ${if (state.days[day] == null) "neu" else "geändert"} (alt=${state.days[day]}, neu=$sig)")
            val sets = api.dayDetails(token, day).also { requests++ }
            sets.mapNotNull { it.exercise_id }.distinct().filter { it !in names }.forEach { id ->
                api.exercise(token, id, language).also { requests++ }?.name?.let { names[id] = it }
            }
            // Ein kaputter Tag darf nicht alle anderen blockieren: ueberspringen, Zustand des Tages unveraendert lassen
            val mapped = try {
                Mapper.mapDay(day, sets, names, zone, version)
            } catch (e: IllegalArgumentException) {
                skipped++; debug.log(DebugCategory.ENGINE, "$day: übersprungen, Daten nicht abbildbar", e.message, error = true); continue
            } catch (e: IllegalStateException) {
                skipped++; debug.log(DebugCategory.ENGINE, "$day: übersprungen, Daten nicht abbildbar", e.message, error = true); continue
            }
            mapped?.warnings?.forEach { debug.log(DebugCategory.ENGINE, "$day: $it", error = true) }
            val oldDist = state.distanceIds[day].orEmpty()
            if (mapped == null) {
                debug.log(DebugCategory.ENGINE, "$day: Übersicht meldet Training, Details sind leer")
                if (day in state.days) deleteSessions += Mapper.sessionId(day)
                dropCalories(day, "Tag leer")
                deleteDistances += oldDist
                newDays.remove(day); newDistances.remove(day)
                ledgerDays[day]?.let { ledgerDays[day] = it.copy(status = LedgerStatus.DELETED, syncedAtMs = now) }
                continue
            }
            val status = if (dryRun) LedgerStatus.PREVIEW else LedgerStatus.SYNCED
            val kcal = calorieFor(day, mapped.session.startTime, mapped.session.endTime, mapped.activeSeconds, mapped.endurance, force = true)
            // Tag geaendert, aber keine neue Schaetzung moeglich: alter Record haette den alten Zeitraum, also weg damit
            // (nur bei echter Aenderung; beim erzwungenen Lauf ohne Aenderung stimmt der alte Record noch)
            if (kcal == null && calories is CalorieMode.On && !dryRun && state.days[day] != sig) {
                dropCalories(day, "Tag geändert, keine neue Schätzung")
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

        // 3. Tage im Fenster, die es in Lanista nicht mehr gibt
        var deletedDays = 0
        for (day in state.days.keys) {
            val d = LocalDate.parse(day)
            if (d < start || d > today || day in trainingDays) continue
            debug.log(DebugCategory.ENGINE, "$day: in Lanista nicht mehr vorhanden, wird gelöscht")
            deleteSessions += Mapper.sessionId(day)
            dropCalories(day, "Tag in Lanista gelöscht")
            deleteDistances += state.distanceIds[day].orEmpty()
            newDays.remove(day); newDistances.remove(day)
            ledgerDays[day]?.let { ledgerDays[day] = it.copy(status = LedgerStatus.DELETED, syncedAtMs = now) }
            deletedDays++
        }

        // 3b. Kalorien ausgeschaltet: alle eigenen Kalorien-Records entfernen
        if (calories is CalorieMode.Off && newCalories.isNotEmpty()) {
            debug.log(DebugCategory.ENGINE, "Kalorienschätzung aus: ${newCalories.size} Kalorien-Records werden gelöscht")
            for (d in newCalories.keys.toList()) {
                if (dropCalories(d, "Schätzung ausgeschaltet")) ledgerDays[d]?.let { ledgerDays[d] = it.copy(calories = null) }
            }
        }

        // 4. Koerpergewicht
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
            debug.log(DebugCategory.ENGINE, "Vorschau: ${previewDays.size} Tage, ${previewWeights.size} Gewichtswerte, nichts geschrieben")
            return SyncResult(written, 0, weightsWritten, 0, unchanged, requests, Ledger(previewDays, previewWeights), skipped)
        }

        // 5. Schreiben, dann Zustand sichern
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
        storage.saveLedger(Ledger(ledgerDays, ledgerWeights))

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
        /** Prozessweit: periodischer Lauf, "Jetzt"-Lauf und Vorschau duerfen sich nicht ueberschneiden */
        private val lock = Mutex()
        private const val PAGE_SIZE = 21
        private const val MAX_PAGES = 60
    }
}
