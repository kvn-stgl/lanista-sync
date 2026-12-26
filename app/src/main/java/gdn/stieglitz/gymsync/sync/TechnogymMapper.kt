package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.kilocalories
import androidx.health.connect.client.units.kilometersPerHour
import androidx.health.connect.client.units.meters
import androidx.health.connect.client.units.watts
import gdn.stieglitz.gymsync.data.Issue
import gdn.stieglitz.gymsync.data.IssueKind
import gdn.stieglitz.gymsync.data.LedgerCurve
import gdn.stieglitz.gymsync.data.LedgerDay
import gdn.stieglitz.gymsync.data.LedgerExercise
import gdn.stieglitz.gymsync.data.LedgerMetric
import gdn.stieglitz.gymsync.data.LedgerSegment
import gdn.stieglitz.gymsync.data.LedgerSession
import gdn.stieglitz.gymsync.data.LedgerSet
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.MetricKind
import gdn.stieglitz.gymsync.data.TechnogymCardioLog
import gdn.stieglitz.gymsync.data.TechnogymCardioLog.Reading
import gdn.stieglitz.gymsync.data.TechnogymExercise
import gdn.stieglitz.gymsync.data.TechnogymWorkout
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Technogym -> Health Connect. Mapping rules: docs/MAPPING.md. Pure functions, like [Mapper].
 *
 * A visit becomes one or more sessions in a row: each cardio machine its own, because Health Connect
 * knows the type (treadmill, stair climber, ...) only per session, and strength exercises that
 * follow each other together.
 */
object TechnogymMapper {
    fun sessionId(key: String, block: Int) = "technogym-session-$key-$block"

    fun analyticsId(e: TechnogymExercise): String? =
        listOf(e.analyticsId, e.performedPhysicalActivity?.analyticsId).firstOrNull { !it.isNullOrBlank() }

    /** Kind of cardio machine: decides the exercise type and what "cadence" means. */
    enum class Machine(val type: Int, val cadenceUnit: String, vararg val keys: String) {
        BIKE(ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY, "rpm", "bike", "cycle", "recline"),
        ROWER(ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE, "spm", "row"),
        // Before the treadmill: "step" and "climb" are more specific than "run"
        CLIMBER(ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE, "spm", "climb", "stair", "step"),
        ELLIPTICAL(ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL, "spm", "synchro", "vario", "cross", "elliptic"),
        TREADMILL(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL, "spm", "run", "treadmill", "walk"),
        OTHER(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, "1/min"),
    }

    /** The equipment type is the most reliable name, then the machine, then the exercise. */
    fun machine(e: TechnogymExercise): Machine =
        listOfNotNull(e.equipmentType, e.equipmentName, e.physicalActivityName).firstNotNullOfOrNull { name ->
            val n = name.lowercase(Locale.ROOT)
            Machine.entries.firstOrNull { m -> m.keys.any { it in n } }
        } ?: Machine.OTHER

    /** Exercise names are ambiguous ("Press" is a shoulder and a chest press), equipment types are not. */
    fun segmentType(e: TechnogymExercise): Int {
        val t = e.equipmentType?.lowercase(Locale.ROOT).orEmpty()
        return when {
            "shoulderpress" in t -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS
            "legpress" in t -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_PRESS
            "legcurl" in t -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_CURL
            "legextension" in t -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_EXTENSION
            "verticaltraction" in t -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_LAT_PULL_DOWN
            "abdominal" in t -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_CRUNCH
            "lowerback" in t -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_BACK_EXTENSION
            else -> Mapper.segmentType(e.physicalActivityName)
        }
    }

    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX", Locale.ROOT)

    private fun time(s: String): OffsetDateTime = try {
        OffsetDateTime.parse(s, TIME)
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException("Unreadable time", e)
    }

    /** A performed exercise with its place in time. */
    private class Done(
        val e: TechnogymExercise,
        val start: Instant,
        val end: Instant,
        /** When the machine started, on which the seconds of its log are based; [start] can be later */
        val machineStart: Instant,
        val log: TechnogymCardioLog?,
    ) {
        val performed = checkNotNull(e.performedPhysicalActivity)
        val properties = performed.data?.data.orEmpty()
        /** What the machine recorded, even if part of it overlaps the exercise before */
        val seconds = maxOf(1, Duration.between(machineStart, end).seconds)
        fun at(r: Reading): Instant = machineStart.plusMillis((r.t * 1000).toLong())
        fun value(name: String) = properties.firstOrNull { it.physicalProperty == name }?.number
    }

    fun map(
        item: OverviewItem,
        workout: TechnogymWorkout,
        logs: Map<String, TechnogymCardioLog>,
        zone: ZoneId,
        now: Long,
        /** Number format of the session notes */
        locale: Locale = Locale.getDefault(),
    ): MappedWorkout? {
        val done = timeline(workout, logs)
        if (done.isEmpty()) return null
        val blocks = mutableListOf<MutableList<Done>>()
        for (d in done) {
            if (!d.e.isCardio && blocks.lastOrNull()?.last()?.e?.isCardio == false) blocks.last() += d else blocks += mutableListOf(d)
        }
        val mapped = blocks.mapIndexed { i, b -> Block(item.key, i + 1, b, workout, zone, now, locale) }
        val warnings = mapped.flatMap { it.warnings }.distinct()
        val issues = buildList {
            if (done.any { d -> sets(d).any { it.kg != null } }) add(Issue(IssueKind.LOAD_IN_NOTES))
            if (mapped.any { it.valuesOnlyInNotes }) add(Issue(IssueKind.MACHINE_VALUES_IN_NOTES))
            addAll(warnings)
            if (done.any { sets(it).isNotEmpty() }) add(Issue(IssueKind.DURATION_ASSUMED))
        }
        val records = DayRecords(
            day = item.day,
            session = mapped.first().session,
            distances = mapped.mapNotNull { it.distance },
            activeSeconds = 0, // no calorie estimate, the machines report their own
            endurance = done.all { it.e.isCardio },
            warnings = warnings,
            extras = mapped.drop(1).map { it.session } + mapped.flatMap { it.extras },
        )
        val sessions = mapped.map { it.ledgerSession(zone) }
        val entry = LedgerDay(item.day, LedgerStatus.SYNCED, now, mapped.flatMap { it.ledgerExercises(zone) }, sessions.first(), issues,
            moreSessions = sessions.drop(1))
        return MappedWorkout(records, entry)
    }

    /**
     * Technogym gives the end of every exercise and the duration on cardio machines. Everything else
     * starts when the exercise before it ended. Exercises never overlap and last at least a second.
     */
    private fun timeline(workout: TechnogymWorkout, logs: Map<String, TechnogymCardioLog>): List<Done> {
        var previous = time(workout.startedOn).toInstant()
        return workout.physicalActivities
            .mapNotNull { e ->
                val p = e.performedPhysicalActivity ?: return@mapNotNull null
                // Without an ID it was only planned. A performed one without a time is an answer we do not understand
                if (p.doneOn == null) { require(p.id == null) { "Performed exercise without a time" }; return@mapNotNull null }
                e to time(p.doneOn).toInstant()
            }
            .sortedBy { it.second }
            .map { (e, doneOn) ->
                val seconds = e.performedPhysicalActivity?.data?.data?.firstOrNull { it.physicalProperty == "Duration" }?.number
                    ?.takeIf { e.isCardio && it > 0 }?.roundToLong()
                val machineStart = seconds?.let { doneOn.minusSeconds(it) } ?: previous
                val start = maxOf(previous, machineStart)
                val end = maxOf(doneOn, start.plusSeconds(1))
                previous = end
                Done(e, start, end, machineStart, analyticsId(e)?.let(logs::get))
            }
    }

    private class SetData(val reps: Int?, val kg: Double?, val rest: Long)

    private fun sets(d: Done): List<SetData> = if (d.e.isCardio) emptyList() else d.performed.data?.steps.orEmpty().map { step ->
        fun of(vararg names: String) = names.firstNotNullOfOrNull { n -> step.data.firstOrNull { it.physicalProperty == n }?.number }
        SetData(of("IsoReps", "Reps")?.toInt()?.coerceAtLeast(0), of("IsoWeight", "Weight"), of("RestTime")?.toLong()?.coerceIn(0, 3600) ?: 0)
    }

    /**
     * Times of the sets, counted back from the end of the exercise: [Mapper.DEFAULT_SET_SECONDS]
     * per set (ASSUMPTION) plus the recorded rests in between, squeezed if that does not fit.
     */
    private fun setTimes(d: Done, sets: List<SetData>): List<Pair<Instant, Instant>> {
        val spans = sets.flatMapIndexed { i, s -> if (i < sets.lastIndex) listOf(Mapper.DEFAULT_SET_SECONDS, s.rest) else listOf(Mapper.DEFAULT_SET_SECONDS) }
        val available = Duration.between(d.start, d.end).toMillis()
        val scale = minOf(1.0, available / (spans.sum() * 1000.0))
        var t = d.end.minusMillis((spans.sum() * 1000 * scale).toLong())
        val edges = spans.map { s -> val from = t; t = t.plusMillis((s * 1000 * scale).toLong()); from to t }
        return edges.filterIndexed { i, _ -> i % 2 == 0 }
    }

    /** One value of a machine, however it is called: channels of the log and names in the summary. */
    private class Metric(val kind: MetricKind, vararg val channels: String)

    /**
     * Known names. Speed, Power, Rpm, Grade, Level, HDistance, VDistance and the Running ones were seen
     * by other projects; the rest is a guess for machines nobody described yet (ASSUMPTION).
     */
    private val METRICS = listOf(
        Metric(MetricKind.POWER, "Power", "RunningPower"),
        Metric(MetricKind.HEART_RATE, "Hr"),
        Metric(MetricKind.CADENCE, "Spm", "StepsPerMinute", "StepCadence", "RunningCadence", "Cadence", "StrokeRate", "Rpm"),
        Metric(MetricKind.SPEED, "Speed"),
        Metric(MetricKind.GRADE, "Grade", "Incline"),
        Metric(MetricKind.LEVEL, "Level", "Resistance"),
    )
    private val TOTALS = mapOf("VDistance" to MetricKind.ASCENT, "Floors" to MetricKind.FLOORS, "Calories" to MetricKind.ENERGY, "Move" to MetricKind.MOVES)
    /** Shown elsewhere or without meaning for the user */
    private val IGNORED = setOf("Duration", "HDistance", "Distance", "ExecutionMode", "ExerciseCompliance", "TotalIsoWeight")
    /** Channels where 0 is a setting, not a machine standing still */
    private val ZERO_COUNTS = setOf(MetricKind.GRADE, MetricKind.LEVEL)

    private fun series(d: Done, kind: MetricKind): List<Reading> {
        val log = d.log ?: return emptyList()
        if (kind == MetricKind.HEART_RATE) return log.heartRate().ifEmpty { log.series("Hr") }.filter { it.t < d.seconds }
        return METRICS.first { it.kind == kind }.channels.firstNotNullOfOrNull { c -> log.series(c).ifEmpty { null } }.orEmpty().filter { it.t < d.seconds }
    }

    /** What is plausible, in Health Connect and as a curve. Other values count as not measured. */
    private val RANGES = mapOf(MetricKind.HEART_RATE to 1.0..300.0, MetricKind.POWER to 0.0..3000.0, MetricKind.CADENCE to 0.0..400.0, MetricKind.SPEED to 0.0..150.0)

    private fun curve(d: Done, kind: MetricKind, readings: List<Reading>): LedgerCurve? {
        // Only the heart rate list knows lost contacts, not the channel used in its place
        val lost = d.log?.takeIf { kind == MetricKind.HEART_RATE && it.heartRate().isNotEmpty() }?.heartRateLost().orEmpty()
        return curve(readings, d.seconds, RANGES[kind], lost)
    }

    /**
     * The speed channel in the unit of the summary. Its own unit is not documented, so it must agree
     * with the average shown, as it is or from km/h to miles, or else with distance and duration.
     * Empty if it does not: a graph with a wrong unit is worse than none.
     */
    private fun speedAsShown(d: Done, readings: List<Reading>, shownAvg: Double?, unit: String): List<Reading> {
        val raw = listOfNotNull(average(readings, d.seconds, zeroCounts = true), average(readings, d.seconds, zeroCounts = false))
        fun fits(expected: Double, factor: Double, tolerance: Double) = raw.any { abs(it * factor - expected) <= tolerance * expected }
        if (shownAvg != null) {
            val factor = listOf(1.0, MILES_PER_KM).firstOrNull { fits(shownAvg, it, 0.15) } ?: return emptyList()
            return readings.map { it.copy(value = it.value * factor) }
        }
        val meters = d.value("HDistance") ?: return emptyList()
        return if (unit == "km/h" && fits(meters / d.seconds * 3.6, 1.0, 0.3)) readings else emptyList()
    }

    /**
     * Time-weighted averages of up to [CURVE_POINTS] equal parts. The highest reading replaces the
     * average of its part, so the peak of the graph is the maximum. null if there is no course to show.
     */
    internal fun curve(readings: List<Reading>, seconds: Long, range: ClosedFloatingPointRange<Double>?, lost: List<Double>): LedgerCurve? {
        fun plausible(r: Reading) = range == null || r.value in range
        val known = readings.filter { plausible(it) && it.t < seconds }
        if (known.size < 2 || seconds < 2) return null
        val n = minOf(CURVE_POINTS.toLong(), seconds).toInt()
        val width = seconds.toDouble() / n
        val sums = DoubleArray(n)
        val times = DoubleArray(n)
        // A reading ends with the next one, also with an implausible one or a lost contact
        val ends = (readings.map { it.t } + lost + seconds.toDouble()).sorted()
        var e = 0
        for (r in known) {
            while (ends[e] <= r.t) e++
            val end = minOf(ends[e], seconds.toDouble())
            for (i in (r.t / width).toInt().coerceAtMost(n - 1)..(end / width).toInt().coerceAtMost(n - 1)) {
                val held = minOf(end, (i + 1) * width) - maxOf(r.t, i * width)
                if (held > 0) { sums[i] += r.value * held; times[i] += held }
            }
        }
        val values = MutableList(n) { i -> if (times[i] > 0) sums[i] / times[i] else null }
        val peak = known.maxBy { it.value }
        values[(peak.t / width).toInt().coerceAtMost(n - 1)] = peak.value
        return LedgerCurve(seconds, values.map { v -> v?.let { (it * 10).roundToLong() / 10.0 } })
    }

    /** Time-weighted, because a reading holds until the next one. */
    internal fun average(readings: List<Reading>, seconds: Long, zeroCounts: Boolean): Double? {
        var sum = 0.0
        var time = 0.0
        readings.forEachIndexed { i, r ->
            val held = (readings.getOrNull(i + 1)?.t ?: maxOf(seconds.toDouble(), r.t + 1)) - r.t
            if (zeroCounts || r.value != 0.0) { sum += r.value * held; time += held }
        }
        return if (time > 0) sum / time else null
    }

    private fun metrics(d: Done): List<LedgerMetric> {
        val machine = machine(d.e)
        val summary = d.properties.associateBy { it.physicalProperty }
        val logSummary = d.log?.data.orEmpty().associateBy { it.property }
        val used = mutableSetOf<String>()
        fun shown(name: String): Pair<Double, String?>? = (summary[name]?.let { p -> p.shown?.let { it to p.unit } }
            ?: logSummary[name]?.let { p -> p.number?.let { it to p.unit } })?.also { used += name }

        val known = METRICS.mapNotNull { m ->
            val readings = series(d, m.kind)
            val avg = m.channels.firstNotNullOfOrNull { shown("Avg$it") ?: shown("Average$it") ?: shown(it) }
            val max = m.channels.firstNotNullOfOrNull { shown("Max$it") }
            // What is implausible for the curve must not decide the average or the maximum either
            val plausible = readings.filter { r -> RANGES[m.kind]?.let { r.value in it } != false }
            val avgValue = avg?.first ?: average(plausible, d.seconds, m.kind in ZERO_COUNTS)
            val maxValue = max?.first ?: plausible.maxOfOrNull { it.value }
            if (avgValue == null && maxValue == null) return@mapNotNull null
            val unit = when (m.kind) {
                MetricKind.POWER -> "W"
                MetricKind.HEART_RATE -> "bpm"
                MetricKind.CADENCE -> machine.cadenceUnit
                MetricKind.SPEED -> avg?.second ?: max?.second ?: "km/h"
                MetricKind.GRADE -> "%"
                else -> ""
            }
            LedgerMetric(m.kind, unit, avgValue, maxValue,
                curve = (if (m.kind == MetricKind.SPEED) speedAsShown(d, plausible, avg?.first, unit) else readings).let { curve(d, m.kind, it) })
        }
        val totals = TOTALS.mapNotNull { (name, kind) ->
            val fromLog = d.log?.series(name)?.lastOrNull()?.value
            // Base unit (metres) for the ascent, whatever the console shows
            val v = (if (kind == MetricKind.ASCENT) summary[name]?.number ?: fromLog else shown(name)?.first ?: fromLog) ?: return@mapNotNull null
            used += name
            if (v <= 0) null else LedgerMetric(kind, if (kind == MetricKind.ASCENT) "m" else "", total = v)
        }
        // Whatever else the machine says is kept under its own name, so new machines can be supported
        val handled = used + IGNORED + METRICS.flatMap { it.channels.asList() } + TOTALS.keys
        val others = (d.properties.map { Triple(it.physicalProperty, it.shown, it.unit) } + d.log?.data.orEmpty().map { Triple(it.property, it.number, it.unit) })
            .filter { it.first !in handled && it.second != null }.distinctBy { it.first }
            .map { (name, v, unit) -> LedgerMetric(MetricKind.OTHER, unit.orEmpty(), avg = v, name = name) }
        val otherChannels = d.log?.channels.orEmpty().filter { it !in handled && it !in others.map(LedgerMetric::name) }.mapNotNull { c ->
            val readings = checkNotNull(d.log).series(c).ifEmpty { null } ?: return@mapNotNull null
            LedgerMetric(MetricKind.OTHER, avg = average(readings, d.seconds, zeroCounts = true), max = readings.maxOf { it.value }, name = c)
        }
        return known + totals + others + otherChannels
    }

    /** One session with everything that belongs to it. */
    private class Block(key: String, n: Int, val done: List<Done>, workout: TechnogymWorkout, zone: ZoneId, private val now: Long, locale: Locale) {
        private val cardio = done.singleOrNull()?.takeIf { it.e.isCardio }
        private val machine = cardio?.let { machine(it.e) }
        private val start = done.first().start
        private val end = done.last().end
        private val startOffset = zone.rules.getOffset(start)
        private val endOffset = zone.rules.getOffset(end)
        private val number = DecimalFormat("0.#", DecimalFormatSymbols(locale))
        private val metrics = done.map { if (it.e.isCardio) metrics(it) else emptyList() }
        private val setTimes = done.map { d -> sets(d).let { it to setTimes(d, it) } }
        private val recordIds = { type: String -> "technogym-$type-$key-$n" }
        val warnings = mutableListOf<Issue>()

        private fun meta(id: String): Metadata =
            if (done.all { it.performed.manuallyDone }) Metadata.manualEntry(clientRecordId = id, clientRecordVersion = now)
            else Metadata.autoRecorded(Device(Device.TYPE_UNKNOWN, "Technogym", done.first().e.equipmentName), id, now)

        val session = ExerciseSessionRecord(
            startTime = start, startZoneOffset = startOffset,
            endTime = end, endZoneOffset = endOffset,
            metadata = meta(sessionId(key, n)),
            exerciseType = machine?.type ?: ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            title = cardio?.let { it.e.physicalActivityName ?: it.e.equipmentName } ?: workout.displayName ?: workout.name ?: "Technogym",
            notes = done.zip(metrics).joinToString("\n") { (d, m) -> notes(d, m) }.let { if (it.length <= NOTES_MAX) it else it.take(NOTES_MAX - 1) + "…" }
                .ifEmpty { null },
            segments = done.zip(setTimes).flatMap { (d, s) ->
                s.first.zip(s.second).filter { (_, t) -> t.first < t.second }
                    .map { (set, t) -> ExerciseSegment(t.first, t.second, segmentType(d.e), set.reps ?: 0) }
            },
        )

        private val meters = cardio?.value("HDistance")?.takeIf { it > 0 }
        val distance = meters?.let {
            if (it > Mapper.MAX_DISTANCE_METERS) {
                warnings += Issue(IssueKind.DISTANCE_IMPLAUSIBLE, cardio?.performed?.id, (it / 1000).toString())
                null
            } else DistanceRecord(start, startOffset, end, endOffset, it.meters, meta(recordIds("dist")))
        }

        val extras: List<Record> = buildList {
            val kcal = done.mapNotNull { it.value("Calories") }.sum()
            if (kcal > 0 && kcal <= MAX_KCAL) add(ActiveCaloriesBurnedRecord(start, startOffset, end, endOffset, kcal.kilocalories, meta(recordIds("kcal"))))
            if (cardio == null) return@buildList

            fun at(r: Reading): Instant = cardio.at(r)
            fun readings(kind: MetricKind) =
                series(cardio, kind).filter { it.value in RANGES.getValue(kind) && at(it) >= start && at(it) < end }

            readings(MetricKind.HEART_RATE).ifEmpty { null }?.let { r ->
                add(HeartRateRecord(start, startOffset, end, endOffset, r.map { HeartRateRecord.Sample(at(it), it.value.roundToLong()) }, meta(recordIds("hr"))))
            }
            readings(MetricKind.POWER).ifEmpty { null }?.let { r ->
                add(PowerRecord(start, startOffset, end, endOffset, r.map { PowerRecord.Sample(at(it), it.value.watts) }, meta(recordIds("power"))))
            }
            readings(MetricKind.CADENCE).ifEmpty { null }?.let { r ->
                when (machine) {
                    Machine.BIKE -> add(CyclingPedalingCadenceRecord(start, startOffset, end, endOffset,
                        r.map { CyclingPedalingCadenceRecord.Sample(at(it), it.value) }, meta(recordIds("rpm"))))
                    Machine.TREADMILL, Machine.CLIMBER, Machine.ELLIPTICAL -> if (stepsNotTurns(cardio)) add(StepsCadenceRecord(start, startOffset, end, endOffset,
                        r.map { StepsCadenceRecord.Sample(at(it), it.value) }, meta(recordIds("spm"))))
                    else -> Unit // strokes of a rower: no Health Connect type
                }
            }
            readings(MetricKind.SPEED).ifEmpty { null }?.let { r ->
                if (speedFits(r, cardio.seconds)) add(SpeedRecord(start, startOffset, end, endOffset,
                    r.map { SpeedRecord.Sample(at(it), it.value.kilometersPerHour) }, meta(recordIds("speed"))))
                else warnings += Issue(IssueKind.SPEED_IMPLAUSIBLE, cardio.performed.id)
            }
            metrics.single().firstOrNull { it.kind == MetricKind.ASCENT }?.total?.takeIf { it <= MAX_ASCENT }?.let {
                add(ElevationGainedRecord(start, startOffset, end, endOffset, it.meters, meta(recordIds("ascent"))))
            }
            metrics.single().firstOrNull { it.kind == MetricKind.FLOORS }?.total?.takeIf { it <= MAX_FLOORS }?.let {
                add(FloorsClimbedRecord(start, startOffset, end, endOffset, it, meta(recordIds("floors"))))
            }
        }

        /** Turns of an elliptical ("Rpm") are not steps */
        private fun stepsNotTurns(d: Done) = checkNotNull(d.log).let { log ->
            METRICS.first { it.kind == MetricKind.CADENCE }.channels.first { log.series(it).isNotEmpty() } != "Rpm"
        }

        /** The unit of the speed channel is not documented: it must be km/h if it agrees with distance and duration. */
        private fun speedFits(r: List<Reading>, seconds: Long): Boolean {
            val expected = (meters ?: return false) / seconds * 3.6
            val actual = average(r, seconds, zeroCounts = true) ?: return false
            return abs(actual - expected) <= 0.3 * expected
        }

        val valuesOnlyInNotes = metrics.flatten().any { it.kind in setOf(MetricKind.GRADE, MetricKind.LEVEL) }

        private fun notes(d: Done, metrics: List<LedgerMetric>): String {
            val name = d.e.physicalActivityName ?: d.e.equipmentName ?: "?"
            val values = if (d.e.isCardio) metrics.mapNotNull(::metricText)
            else sets(d).map { s -> "${s.reps ?: "?"} × ${s.kg?.let(number::format) ?: "?"} kg" }
            return if (values.isEmpty()) name else "$name: " + values.joinToString(", ")
        }

        /** Only symbols, because notes are stored and cannot follow a change of the language. */
        private fun metricText(m: LedgerMetric): String? {
            val unit = if (m.unit.isEmpty()) "" else " ${m.unit}"
            val avg = m.avg?.let { "Ø ${number.format(it)}$unit" }
            val max = m.max?.let { "max. ${number.format(it)}$unit" }
            return when (m.kind) {
                MetricKind.ASCENT -> "↑ ${number.format(m.total)} m"
                MetricKind.LEVEL -> "Level " + listOfNotNull(avg, max).joinToString(" / ")
                MetricKind.GRADE, MetricKind.POWER, MetricKind.HEART_RATE, MetricKind.CADENCE, MetricKind.SPEED -> listOfNotNull(avg, max).joinToString(" / ")
                else -> null
            }
        }

        fun ledgerSession(zone: ZoneId) = LedgerSession(
            clientRecordId = checkNotNull(session.metadata.clientRecordId),
            clientRecordVersion = session.metadata.clientRecordVersion,
            type = session.exerciseType,
            start = iso(start, zone),
            end = iso(end, zone),
            segments = session.segments.map { LedgerSegment(it.segmentType, iso(it.startTime, zone), iso(it.endTime, zone), it.repetitions) },
            distanceMeters = distance?.distance?.inMeters ?: 0.0,
            distanceRecordIds = listOfNotNull(distance?.metadata?.clientRecordId),
            notes = session.notes,
            endurance = cardio != null,
        )

        fun ledgerExercises(zone: ZoneId): List<LedgerExercise> = done.indices.map { i ->
            val d = done[i]
            val id = d.performed.id ?: "$i"
            val (sets, times) = setTimes[i]
            LedgerExercise(
                exerciseId = id,
                name = d.e.physicalActivityName ?: d.e.equipmentName,
                segment = if (d.e.isCardio) null else segmentType(d.e),
                sets = if (d.e.isCardio) listOf(
                    LedgerSet(id, iso(d.start, zone), (d.seconds / 60.0).roundToLong().toInt(), 2, d.value("HDistance")?.div(1000), "km", null, null, null),
                ) else sets.mapIndexed { n, s -> LedgerSet("$id-${n + 1}", iso(times[n].first, zone), s.reps, 0, s.kg, "kg", null, null, null) },
                metrics = metrics[i],
            )
        }
    }

    private fun iso(t: Instant, zone: ZoneId) = t.atZone(zone).toOffsetDateTime().toString()

    /** Enough for the width of a phone, and little in the ledger */
    private const val CURVE_POINTS = 120
    private const val MILES_PER_KM = 0.621371
    private const val NOTES_MAX = 1000
    private const val MAX_KCAL = 10_000.0
    private const val MAX_ASCENT = 10_000.0
    private const val MAX_FLOORS = 3_000.0
}
