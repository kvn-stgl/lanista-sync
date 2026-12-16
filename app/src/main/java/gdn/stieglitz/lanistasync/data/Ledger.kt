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
 * User-visible record of what went from Lanista to Health Connect.
 * Updated on every sync and shown in the app under "Trainings".
 */
@Serializable
data class Ledger(
    val days: Map<String, LedgerDay> = emptyMap(),
    val weights: Map<String, LedgerWeight> = emptyMap(),
    /**
     * Schema version. Files without it come from 0.1 and hold German display text instead of codes;
     * the engine rewrites the sync window once when it sees an older version.
     */
    val version: Int = 1,
) {
    companion object {
        const val CURRENT_VERSION = 2
    }
}

@Serializable
enum class LedgerStatus { SYNCED, DELETED, PREVIEW }

@Serializable
data class LedgerDay(
    val day: String,
    val status: LedgerStatus,
    val syncedAtMs: Long,
    val exercises: List<LedgerExercise>,
    /** Health Connect side */
    val hc: LedgerSession? = null,
    /** What does not fit any Health Connect field, plus skipped or capped values */
    val issues: List<Issue> = emptyList(),
    /** Estimated active calories, only when enabled in settings */
    val calories: LedgerCalories? = null,
) {
    val setCount get() = exercises.sumOf { it.sets.size }
    val volumeKg get() = exercises.sumOf { e -> e.sets.filter { it.unit == "kg" }.sumOf { (it.value ?: 0.0) * (it.count ?: 0) } }
}

@Serializable
data class LedgerExercise(
    val exerciseId: String,
    val name: String?,
    /** Health Connect segment type (ExerciseSegment.EXERCISE_SEGMENT_TYPE_*), null for endurance */
    val segment: Int? = null,
    val sets: List<LedgerSet>,
)

@Serializable
data class LedgerSet(
    val lanistaId: String,
    /** ISO 8601 with offset, time as written to Health Connect */
    val time: String,
    val count: Int?,
    /** Lanista training_unit: 0 = reps, 1 = s, 2 = min, 3 = h */
    val trainingUnit: Int = 0,
    val value: Double?,
    /** kg | bpm | km | W | km/h */
    val unit: String,
    /** Raw values for developer mode */
    val rawExecutionDate: String?,
    val rawLastChange: String?,
    val rawRound: Int?,
)

@Serializable
data class LedgerSession(
    val clientRecordId: String,
    val clientRecordVersion: Long,
    /** ExerciseSessionRecord.EXERCISE_TYPE_* */
    val type: Int = 0,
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
data class LedgerSegment(
    /** ExerciseSegment.EXERCISE_SEGMENT_TYPE_* */
    val segmentType: Int = 0,
    val start: String,
    val end: String,
    val repetitions: Int,
)

/** Something the day view lists under "not representable"; the UI turns it into text. */
@Serializable
data class Issue(val kind: IssueKind, val setId: String? = null, val value: String? = null)

@Serializable
enum class IssueKind {
    /** Load per set goes into the notes as text */
    LOAD_IN_NOTES,
    /** Heart rate, watts or pace go into the notes */
    INTENSITY_IN_NOTES,
    MUSCLE_GROUP,
    ROUND_FIELD,
    /** Lanista stores no set duration, Mapper.DEFAULT_SET_SECONDS is assumed */
    DURATION_ASSUMED,
    /** [Issue.value]: the duration as entered in Lanista */
    DURATION_CAPPED,
    /** [Issue.value]: the distance in km */
    DISTANCE_IMPLAUSIBLE,
}

/** Estimate: (MET - 1) x body weight x hours. Not a measurement. */
@Serializable
data class LedgerCalories(
    val kcal: Double,
    val met: Double,
    val minutes: Long,
    val weight: WeightReading,
    val clientRecordId: String,
)

/** Body weight read from Health Connect. */
@Serializable
data class WeightReading(
    val kg: Double,
    val measuredAtMs: Long,
    /** Package name of the app that wrote the value */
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

/** JSON file in app storage, exposed as a Flow for the UI. */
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
