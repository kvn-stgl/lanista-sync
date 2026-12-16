package gdn.stieglitz.lanistasync.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Nutzer-sichtbares Protokoll: was ging von Lanista nach Health Connect.
 * Wird bei jedem Sync aktualisiert und in der App unter "Trainings" angezeigt.
 */
@Serializable
data class Ledger(
    val days: Map<String, LedgerDay> = emptyMap(),
    val weights: Map<String, LedgerWeight> = emptyMap(),
)

@Serializable
enum class LedgerStatus { SYNCED, DELETED, PREVIEW }

@Serializable
data class LedgerDay(
    val day: String,
    val status: LedgerStatus,
    val syncedAtMs: Long,
    val exercises: List<LedgerExercise>,
    /** Health-Connect-Seite */
    val hc: LedgerSession? = null,
    /** Was nicht in ein Health-Connect-Feld passt */
    val notTransferred: List<String> = emptyList(),
    /** Geschaetzte Aktivkalorien, nur wenn in den Einstellungen eingeschaltet */
    val calories: LedgerCalories? = null,
) {
    val setCount get() = exercises.sumOf { it.sets.size }
    val volumeKg get() = exercises.sumOf { e -> e.sets.filter { it.unit == "kg" }.sumOf { (it.value ?: 0.0) * (it.count ?: 0) } }
}

@Serializable
data class LedgerExercise(
    val exerciseId: String,
    val name: String?,
    val segmentType: String?,
    val sets: List<LedgerSet>,
)

@Serializable
data class LedgerSet(
    val lanistaId: String,
    /** ISO-8601 mit Offset, Zeitpunkt in Health Connect */
    val time: String,
    val count: Int?,
    /** Wiederholungen | Sekunden | Minuten | Stunden */
    val countUnit: String,
    val value: Double?,
    /** kg | bpm | km | W | km/h */
    val unit: String,
    /** Rohwerte fuer den Entwicklermodus */
    val rawExecutionDate: String?,
    val rawLastChange: String?,
    val rawRound: Int?,
)

@Serializable
data class LedgerSession(
    val clientRecordId: String,
    val clientRecordVersion: Long,
    val exerciseType: String,
    val start: String,
    val end: String,
    val segments: List<LedgerSegment>,
    val distanceMeters: Double,
    val distanceRecordIds: List<String>,
    val notes: String?,
    val activeSeconds: Long = 0,
    val endurance: Boolean = false,
)

@Serializable
data class LedgerSegment(val type: String, val start: String, val end: String, val repetitions: Int)

/** Schaetzung: (MET - 1) x Koerpergewicht x Stunden. Keine Messung. */
@Serializable
data class LedgerCalories(
    val kcal: Double,
    val met: Double,
    val minutes: Long,
    val weight: WeightReading,
    val clientRecordId: String,
)

/** Koerpergewicht, gelesen aus Health Connect. */
@Serializable
data class WeightReading(
    val kg: Double,
    val measuredAtMs: Long,
    /** Paketname der App, die den Wert geschrieben hat */
    val source: String,
    val readAtMs: Long,
)

@Serializable
data class LedgerWeight(
    val lanistaId: String,
    val date: String,
    val kg: Double,
    val status: LedgerStatus,
    val syncedAtMs: Long,
    val clientRecordId: String,
)

/** JSON-Datei im App-Speicher, mit Flow fuer die Oberflaeche. */
class LedgerStore(context: Context) {
    private val file = File(context.filesDir, "ledger.json")
    private val mutex = Mutex()
    private val _flow = MutableStateFlow(read())
    val flow: StateFlow<Ledger> = _flow.asStateFlow()

    private fun read(): Ledger = runCatching {
        if (file.exists()) LanistaApi.json.decodeFromString<Ledger>(file.readText()) else Ledger()
    }.getOrDefault(Ledger())

    fun current(): Ledger = _flow.value

    suspend fun save(ledger: Ledger) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val tmp = File(file.parentFile, "ledger.json.tmp")
            tmp.writeText(LanistaApi.json.encodeToString(ledger))
            tmp.renameTo(file)
        }
        _flow.value = ledger
    }

    suspend fun clear() = save(Ledger())
}
