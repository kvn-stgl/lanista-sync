package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.kilocalories
import androidx.health.connect.client.units.kilograms
import androidx.health.connect.client.units.meters
import gdn.stieglitz.gymsync.data.Issue
import gdn.stieglitz.gymsync.data.IssueKind
import gdn.stieglitz.gymsync.data.LedgerDay
import gdn.stieglitz.gymsync.data.LedgerExercise
import gdn.stieglitz.gymsync.data.LedgerSegment
import gdn.stieglitz.gymsync.data.LedgerSession
import gdn.stieglitz.gymsync.data.LedgerSet
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.Protocoll
import gdn.stieglitz.gymsync.data.ValueRecord
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Result for one training day. */
data class DayRecords(
    val day: String,
    val session: ExerciseSessionRecord,
    val distances: List<DistanceRecord>,
    /** Set durations plus rests up to MAX_COUNTED_REST_SECONDS: basis of the calorie estimate */
    val activeSeconds: Long,
    val endurance: Boolean,
    /** Skipped or capped values, for the log and the day detail view */
    val warnings: List<Issue> = emptyList(),
    /** Anything else, see [ExtraRecords]. Types the user did not allow are left out when writing */
    val extras: List<Record> = emptyList(),
)

/**
 * Lanista -> Health Connect. Mapping rules: docs/MAPPING.md.
 * Pure functions without Android services, so they run as JVM unit tests.
 */
object Mapper {
    const val DEFAULT_SET_SECONDS = 45L // ASSUMPTION: Lanista stores no set duration
    private const val NOTES_MAX = 1000
    /** Health Connect rejects a DistanceRecord above 1000 km */
    const val MAX_DISTANCE_METERS = 1_000_000.0
    /** Longer sets are almost certainly typos (e.g. hours instead of minutes) */
    const val MAX_SET_SECONDS = 6 * 3600L

    fun sessionId(day: String) = "lanista-day-$day"
    fun distanceId(protocollId: String) = "lanista-dist-$protocollId"
    fun weightId(lanistaId: String) = "lanista-weight-$lanistaId"

    /** Time of a set: last_change (time of saving) if on the same day, else execution_date. */
    fun setTime(p: Protocoll, zone: ZoneId, fallbackDay: String? = null): Instant {
        val day = p.formated_date ?: fallbackDay
        val saved = p.last_change?.toLongOrNull()?.let(Instant::ofEpochMilli)
        if (saved != null && (day == null || saved.atZone(zone).toLocalDate().toString() == day)) return saved
        return executionInstant(p, zone, fallbackDay)
    }

    /**
     * execution_date: epoch ms. Time zone unresolved (docs/API.md, U2); read as local wall-clock
     * time (UTC fields reinterpreted in [zone]). Only a fallback for setTime.
     */
    fun executionInstant(p: Protocoll, zone: ZoneId, fallbackDay: String? = null): Instant {
        val raw = p.execution_date?.trim()
        val ms = raw?.toLongOrNull()
        if (ms != null) return Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).toLocalDateTime().atZone(zone).toInstant()
        val day = p.formated_date ?: fallbackDay ?: raw?.take(10) ?: error("Set ${p.id} has no date")
        return LocalDate.parse(day).atTime(LocalTime.NOON).atZone(zone).toInstant()
    }

    fun setDurationSeconds(p: Protocoll): Long {
        val v = (p.repetitions ?: 0).toLong()
        return when (p.training_unit) {
            1 -> v
            2 -> v * 60
            3 -> v * 3600
            else -> DEFAULT_SET_SECONDS
        }.coerceIn(1, MAX_SET_SECONDS)
    }

    /** What a training is called in Health Connect. Passed in, because this file knows no resources. */
    data class Titles(val strength: String, val mixed: String, val endurance: String)

    fun mapDay(
        day: String,
        sets: List<Protocoll>,
        names: Map<String, String>,
        zone: ZoneId,
        version: Long,
        titles: Titles,
        /** Number format of the session notes */
        locale: Locale = Locale.getDefault(),
    ): DayRecords? {
        if (sets.isEmpty()) return null
        val ordered = sets.sortedWith(compareBy({ setTime(it, zone, day) }, { it.id }))
        val warnings = mutableListOf<Issue>()
        val allEndurance = ordered.all { it.isEndurance == true }
        val sessionType = if (allEndurance) ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        else ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING

        val segments = mutableListOf<ExerciseSegment>()
        val distances = mutableListOf<DistanceRecord>()
        var prevEnd: Instant? = null
        var first: Instant? = null
        var active = 0L
        for (p in ordered) {
            var start = setTime(p, zone, day)
            if (prevEnd != null && start < prevEnd) start = prevEnd // no overlap
            val dur = setDurationSeconds(p)
            if (dur == MAX_SET_SECONDS) warnings += Issue(IssueKind.DURATION_CAPPED, p.id, "${p.repetitions} ${TRAINING_UNIT_SYMBOLS[p.training_unit] ?: "?"}")
            active += dur + (prevEnd?.let { Duration.between(it, start).seconds.coerceIn(0, MAX_COUNTED_REST_SECONDS) } ?: 0)
            val end = start.plus(Duration.ofSeconds(dur))
            prevEnd = end
            if (first == null) first = start
            val offStart = zone.rules.getOffset(start)
            val offEnd = zone.rules.getOffset(end)

            if (!allEndurance && p.isEndurance != true) {
                segments += ExerciseSegment(
                    startTime = start,
                    endTime = end,
                    segmentType = segmentType(p.exercise_id?.let(names::get)),
                    repetitions = if ((p.training_unit ?: 0) == 0) (p.repetitions ?: 0).coerceAtLeast(0) else 0,
                )
            }
            val w = p.weight ?: 0.0
            if (p.intensity_unit == 2 && w * 1000 > MAX_DISTANCE_METERS) {
                warnings += Issue(IssueKind.DISTANCE_IMPLAUSIBLE, p.id, w.toString())
            } else if (p.intensity_unit == 2 && w > 0) {
                distances += DistanceRecord(
                    startTime = start, startZoneOffset = offStart,
                    endTime = end, endZoneOffset = offEnd,
                    distance = (w * 1000).meters,
                    metadata = Metadata.manualEntry(clientRecordId = distanceId(p.id), clientRecordVersion = version),
                )
            }
        }
        val start = first!!
        val end = prevEnd!!
        val session = ExerciseSessionRecord(
            startTime = start,
            startZoneOffset = zone.rules.getOffset(start),
            endTime = end,
            endZoneOffset = zone.rules.getOffset(end),
            metadata = Metadata.manualEntry(clientRecordId = sessionId(day), clientRecordVersion = version),
            exerciseType = sessionType,
            title = when {
                allEndurance -> titles.endurance
                ordered.any { it.isEndurance == true } -> titles.mixed
                else -> titles.strength
            },
            notes = notes(ordered, names, locale),
            segments = segments,
        )
        return DayRecords(day, session, distances, active, allEndurance, warnings)
    }

    fun calorieId(day: String) = "lanista-kcal-$day"

    /**
     * MET values, deliberately conservative (ASSUMPTION): the Compendium of Physical Activities lists
     * 3.5 for resistance training with multiple exercises and about 6 for moderate aerobic exercise.
     * We use less in both cases.
     */
    const val MET_STRENGTH = 3.0
    const val MET_ENDURANCE = 5.0
    /** Rests between sets count as active time for at most this long */
    const val MAX_COUNTED_REST_SECONDS = 180L

    data class CalorieEstimate(val kcal: Double, val met: Double, val minutes: Long)

    /**
     * Active calories = (MET - 1) x kg x hours. The "- 1" subtracts the resting metabolic rate
     * because ActiveCaloriesBurnedRecord only holds energy above rest.
     */
    fun estimateCalories(activeSeconds: Long, endurance: Boolean, weightKg: Double): CalorieEstimate? {
        if (activeSeconds <= 0 || weightKg !in 20.0..400.0) return null
        val met = if (endurance) MET_ENDURANCE else MET_STRENGTH
        val kcal = kotlin.math.floor((met - 1) * weightKg * activeSeconds / 3600.0) // round down
        if (kcal <= 0) return null
        return CalorieEstimate(kcal, met, activeSeconds / 60)
    }

    fun calorieRecord(clientRecordId: String, start: Instant, end: Instant, kcal: Double, zone: ZoneId, version: Long) =
        ActiveCaloriesBurnedRecord(
            startTime = start,
            startZoneOffset = zone.rules.getOffset(start),
            endTime = end,
            endZoneOffset = zone.rules.getOffset(end),
            energy = kcal.kilocalories,
            metadata = Metadata.manualEntry(clientRecordId = clientRecordId, clientRecordVersion = version),
        )

    fun mapWeight(w: ValueRecord, zone: ZoneId, version: Long): WeightRecord? {
        val date = parseDate(w.record_date) ?: return null
        return weightRecord(weightId(w.id), date, w.value, zone, version)
    }

    /** null for a missing or implausible value. */
    fun weightRecord(clientRecordId: String, date: LocalDate, kg: Double?, zone: ZoneId, version: Long): WeightRecord? {
        if (kg == null || kg <= 0 || kg > 1000) return null
        val t = date.atTime(8, 0).atZone(zone).toInstant() // ASSUMPTION: time of day unknown
        return WeightRecord(
            time = t,
            zoneOffset = zone.rules.getOffset(t),
            weight = kg.kilograms,
            metadata = Metadata.manualEntry(clientRecordId = clientRecordId, clientRecordVersion = version),
        )
    }

    fun parseDate(raw: String?): LocalDate? {
        val s = raw?.trim() ?: return null
        s.toLongOrNull()?.let { return Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate() }
        return runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
    }

    /** Load per set fits no Health Connect field: write it into the notes as text. */
    fun notes(ordered: List<Protocoll>, names: Map<String, String>, locale: Locale = Locale.getDefault()): String {
        val num = DecimalFormat("0.##", DecimalFormatSymbols(locale))
        val byExercise = LinkedHashMap<String, MutableList<Protocoll>>()
        ordered.forEach { byExercise.getOrPut(it.exercise_id ?: "?") { mutableListOf() } += it }
        val text = byExercise.entries.joinToString("\n") { (id, sets) ->
            val name = names[id] ?: "#$id"
            name + ": " + sets.joinToString(", ") { p ->
                val train = TRAINING_UNIT_SYMBOLS[p.training_unit]?.let { "${p.repetitions} $it" } ?: "${p.repetitions}"
                val unit = when (p.intensity_unit) {
                    1 -> "bpm"; 2 -> "km"; 3 -> "W"; 4 -> "km/h"; else -> "kg"
                }
                "$train × ${num.format(p.weight ?: 0.0)} $unit"
            }
        }
        return if (text.length <= NOTES_MAX) text else text.take(NOTES_MAX - 1) + "…"
    }

    /** Symbols for training_unit 1 to 3; 0 (repetitions) has none */
    private val TRAINING_UNIT_SYMBOLS = mapOf(1 to "s", 2 to "min", 3 to "h")

    private data class SegmentRule(val keys: List<String>, val type: Int)

    private val SEGMENT_RULES = listOf(
        SegmentRule(listOf("bankdrück", "bankdrueck", "bench press"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS),
        SegmentRule(listOf("kniebeug", "squat"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_SQUAT),
        SegmentRule(listOf("kreuzheb", "deadlift"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_DEADLIFT),
        SegmentRule(listOf("latzug", "lat-zug", "lat pull"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LAT_PULL_DOWN),
        SegmentRule(listOf("schulterdrück", "schulterdrueck", "shoulder press"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS),
        SegmentRule(listOf("beinpresse", "leg press"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_PRESS),
        SegmentRule(listOf("beinbeuger", "leg curl"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_CURL),
        SegmentRule(listOf("beinstrecker", "leg extension"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_EXTENSION),
        SegmentRule(listOf("ausfallschr", "lunge"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LUNGE),
        SegmentRule(listOf("crunch", "bauchpresse"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_CRUNCH),
        SegmentRule(listOf("plank", "unterarmstütz", "unterarmstuetz"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_PLANK),
        SegmentRule(listOf("rückenstreck", "rueckenstreck", "back extension"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_BACK_EXTENSION),
        SegmentRule(listOf("hip thrust"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_HIP_THRUST),
        SegmentRule(listOf("klimmzug", "pull-up", "pull up"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_PULL_UP),
        SegmentRule(listOf("seitheben", "lateral raise"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_LATERAL_RAISE),
    )

    fun segmentType(name: String?): Int {
        val n = name?.lowercase(Locale.GERMANY) ?: return ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING
        // "Rudern" (rows) is cable/machine strength work, not ROWING_MACHINE (an ergometer): falls back to WEIGHTLIFTING
        return SEGMENT_RULES.firstOrNull { r -> r.keys.any { it in n } }?.type
            ?: ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING
    }

    /** All types segmentType() can return (for tests). */
    val allSegmentTypes: List<Int> get() = SEGMENT_RULES.map { it.type } + ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING

    private val VALUE_UNITS = mapOf(0 to "kg", 1 to "bpm", 2 to "km", 3 to "W", 4 to "km/h")

    /** User-readable description: Lanista side, Health Connect side, what cannot be transferred. */
    fun describeDay(
        day: String,
        sets: List<Protocoll>,
        names: Map<String, String>,
        zone: ZoneId,
        records: DayRecords?,
        status: LedgerStatus,
        nowMs: Long,
    ): LedgerDay {
        val ordered = sets.sortedWith(compareBy({ setTime(it, zone, day) }, { it.id }))
        val groups = LinkedHashMap<String, MutableList<Protocoll>>()
        ordered.forEach { groups.getOrPut(it.exercise_id ?: "?") { mutableListOf() } += it }
        val exercises = groups.map { (id, list) ->
            val name = names[id]
            LedgerExercise(
                exerciseId = id,
                name = name,
                segment = if (list.all { it.isEndurance == true }) null else segmentType(name),
                sets = list.map { p ->
                    LedgerSet(
                        id = p.id,
                        time = setTime(p, zone, day).atZone(zone).toOffsetDateTime().toString(),
                        count = p.repetitions,
                        trainingUnit = p.training_unit ?: 0,
                        value = p.weight,
                        unit = VALUE_UNITS[p.intensity_unit ?: 0] ?: "?",
                        rawExecutionDate = p.execution_date,
                        rawLastChange = p.last_change,
                        rawRound = p.round,
                    )
                },
            )
        }
        val missing = buildList {
            if (sets.any { (it.intensity_unit ?: 0) == 0 && (it.weight ?: 0.0) > 0 }) add(Issue(IssueKind.LOAD_IN_NOTES))
            if (sets.any { it.intensity_unit in setOf(1, 3, 4) }) add(Issue(IssueKind.INTENSITY_IN_NOTES))
            if (sets.any { it.muscle != null }) add(Issue(IssueKind.MUSCLE_GROUP))
            if (sets.any { it.round != null }) add(Issue(IssueKind.ROUND_FIELD))
            records?.warnings?.let { addAll(it) }
            if (sets.any { (it.training_unit ?: 0) == 0 }) add(Issue(IssueKind.DURATION_ASSUMED))
        }
        val hc = records?.let { r ->
            val s = r.session
            LedgerSession(
                clientRecordId = s.metadata.clientRecordId ?: "",
                clientRecordVersion = s.metadata.clientRecordVersion,
                type = s.exerciseType,
                start = s.startTime.atZone(zone).toOffsetDateTime().toString(),
                end = s.endTime.atZone(zone).toOffsetDateTime().toString(),
                segments = s.segments.map {
                    LedgerSegment(it.segmentType, it.startTime.atZone(zone).toOffsetDateTime().toString(),
                        it.endTime.atZone(zone).toOffsetDateTime().toString(), it.repetitions)
                },
                distanceMeters = r.distances.sumOf { it.distance.inMeters },
                distanceRecordIds = r.distances.mapNotNull { it.metadata.clientRecordId },
                notes = s.notes,
                activeSeconds = r.activeSeconds,
                endurance = r.endurance,
            )
        }
        return LedgerDay(day, status, nowMs, exercises, hc, missing)
    }
}
