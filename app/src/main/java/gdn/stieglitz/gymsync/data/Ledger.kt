package gdn.stieglitz.gymsync.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File

/**
 * User-visible record of what went from the training sources to Health Connect.
 * Updated on every sync and shown in the app under "Trainings".
 */
@Serializable
data class Ledger(
    /** By [LedgerDay.id]; the same day can appear once per workout and source */
    val days: Map<String, LedgerDay> = emptyMap(),
    /** By [LedgerWeight.ledgerId] */
    val weights: Map<String, LedgerWeight> = emptyMap(),
    /**
     * Schema version. Files without it come from 0.1 and hold German display text instead of codes;
     * the engine rewrites the sync window once when it sees an older version.
     */
    val version: Int = 1,
    /** Sources whose entries still have an older shape, because they have not been synced since the update */
    val outdated: Set<SourceId> = emptySet(),
) {
    /** As [outdated], also for a file written before the current version. */
    fun outdatedSources(): Set<SourceId> {
        val present = days.values.map { it.source }.toSet()
        return when {
            version < 2 -> present
            // Version 3 added the curves, which only Technogym has
            version < 3 -> outdated + (present intersect setOf(SourceId.TECHNOGYM))
            else -> outdated
        }
    }

    /** Everything except the entries of one source. */
    fun without(source: SourceId): Ledger =
        copy(days = days.filterValues { it.source != source }, weights = weights.filterValues { it.source != source },
            version = CURRENT_VERSION, outdated = outdatedSources() - source)

    companion object {
        const val CURRENT_VERSION = 3
    }
}

@Serializable
enum class LedgerStatus {
    SYNCED,
    DELETED,
    PREVIEW,
    /** Another service has the same training, so this one is not in Health Connect (see [Duplicates]) */
    DUPLICATE,
}

/** One transferred workout. For Lanista this is a whole training day, hence the name. */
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
    /** Further sessions, if the source's workout became more than one (each cardio machine is its own session) */
    val moreSessions: List<LedgerSession> = emptyList(),
    val source: SourceId = SourceId.LANISTA,
    /** Key of the workout within its source; null if that is the day (always so for Lanista) */
    val key: String? = null,
) {
    /** Key in [Ledger.days] */
    val id get() = source.ledgerKey(key ?: day)

    /** Orders workouts by day, then by start time */
    val sortKey get() = day + (hc?.start ?: "")
}

@Serializable
data class LedgerExercise(
    val exerciseId: String,
    val name: String?,
    /** Health Connect segment type (ExerciseSegment.EXERCISE_SEGMENT_TYPE_*), null for endurance */
    val segment: Int? = null,
    val sets: List<LedgerSet>,
    /** What a cardio machine measured */
    val metrics: List<LedgerMetric> = emptyList(),
) {
    val volumeKg get() = sets.filter { it.unit == "kg" }.sumOf { (it.value ?: 0.0) * (it.count ?: 0) }
}

/** Summary of one measured value over an exercise. */
@Serializable
data class LedgerMetric(
    val kind: MetricKind,
    /** As the source names it, e.g. W, bpm, rpm, spm, % */
    val unit: String = "",
    val avg: Double? = null,
    val max: Double? = null,
    /** For values that add up, such as ascent */
    val total: Double? = null,
    /** Name in the source, only for [MetricKind.OTHER] */
    val name: String? = null,
    /** null if the machine only gave a summary */
    val curve: LedgerCurve? = null,
)

/** How a value went over an exercise, reduced to what a graph can show. */
@Serializable
data class LedgerCurve(
    val seconds: Long,
    /** Averages of equally long parts of the exercise; null where nothing was measured */
    val values: List<Double?>,
)

/** Stored by name: never rename an entry. */
@Serializable
enum class MetricKind { POWER, HEART_RATE, CADENCE, SPEED, GRADE, LEVEL, ASCENT, FLOORS, ENERGY, MOVES, OTHER }

@Serializable
data class LedgerSet(
    /** ID of the set in its source */
    @SerialName("lanistaId") val id: String,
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
    /** Incline, level and the like have no Health Connect type and go into the notes */
    MACHINE_VALUES_IN_NOTES,
    /** Speed does not match distance and duration, so its unit is in doubt; not transferred */
    SPEED_IMPLAUSIBLE,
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
    /** ID of the value in its source */
    @SerialName("lanistaId") val id: String,
    val date: String,
    val kg: Double,
    val status: LedgerStatus,
    val syncedAtMs: Long,
    val clientRecordId: String,
    val source: SourceId = SourceId.LANISTA,
) {
    /** Key in [Ledger.weights] */
    val ledgerId get() = source.ledgerKey(id)
}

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
