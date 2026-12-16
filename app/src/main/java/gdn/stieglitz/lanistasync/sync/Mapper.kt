package gdn.stieglitz.lanistasync.sync

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.kilocalories
import androidx.health.connect.client.units.kilograms
import androidx.health.connect.client.units.meters
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerExercise
import gdn.stieglitz.lanistasync.data.LedgerSegment
import gdn.stieglitz.lanistasync.data.LedgerSession
import gdn.stieglitz.lanistasync.data.LedgerSet
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.Protocoll
import gdn.stieglitz.lanistasync.data.ValueRecord
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Ergebnis fuer einen Trainingstag. */
data class DayRecords(
    val day: String,
    val session: ExerciseSessionRecord,
    val distances: List<DistanceRecord>,
    /** Satzdauern plus Pausen bis MAX_COUNTED_REST_SECONDS: Grundlage der Kalorienschaetzung */
    val activeSeconds: Long,
    val endurance: Boolean,
    /** Uebersprungene oder gekappte Werte, fuer Protokoll und Detailansicht */
    val warnings: List<String> = emptyList(),
)

/**
 * Lanista -> Health Connect. Mapping-Regeln: docs/MAPPING.md.
 * Reine Funktionen, keine Android-Dienste: als JVM-Unit-Test pruefbar.
 */
object Mapper {
    const val DEFAULT_SET_SECONDS = 45L // ANNAHME: Lanista speichert keine Satzdauer
    private const val NOTES_MAX = 1000
    /** Health Connect lehnt DistanceRecord ueber 1000 km ab */
    const val MAX_DISTANCE_METERS = 1_000_000.0
    /** Laengere Saetze sind fast sicher Tippfehler (z. B. Stunden statt Minuten) */
    const val MAX_SET_SECONDS = 6 * 3600L

    fun sessionId(day: String) = "lanista-day-$day"
    fun distanceId(protocollId: String) = "lanista-dist-$protocollId"
    fun weightId(lanistaId: String) = "lanista-weight-$lanistaId"

    /** Zeitpunkt eines Satzes: last_change (Speicherzeit), wenn am selben Tag, sonst execution_date. */
    fun setTime(p: Protocoll, zone: ZoneId, fallbackDay: String? = null): Instant {
        val day = p.formated_date ?: fallbackDay
        val saved = p.last_change?.toLongOrNull()?.let(Instant::ofEpochMilli)
        if (saved != null && (day == null || saved.atZone(zone).toLocalDate().toString() == day)) return saved
        return executionInstant(p, zone, fallbackDay)
    }

    /**
     * execution_date: Epoch-ms. Zeitzone ungeklaert (docs/API.md, U2); gelesen als lokale
     * Wanduhrzeit (UTC-Felder in [zone] uminterpretiert). Nur Rueckfall fuer setTime.
     */
    fun executionInstant(p: Protocoll, zone: ZoneId, fallbackDay: String? = null): Instant {
        val raw = p.execution_date?.trim()
        val ms = raw?.toLongOrNull()
        if (ms != null) return Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).toLocalDateTime().atZone(zone).toInstant()
        val day = p.formated_date ?: fallbackDay ?: raw?.take(10) ?: error("Satz ${p.id} ohne Datum")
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

    fun mapDay(
        day: String,
        sets: List<Protocoll>,
        names: Map<String, String>,
        zone: ZoneId,
        version: Long,
    ): DayRecords? {
        if (sets.isEmpty()) return null
        val ordered = sets.sortedWith(compareBy({ setTime(it, zone, day) }, { it.id }))
        val warnings = mutableListOf<String>()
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
            if (prevEnd != null && start < prevEnd) start = prevEnd // keine Ueberlappung
            val dur = setDurationSeconds(p)
            if (dur == MAX_SET_SECONDS) warnings += "Satz ${p.id}: Dauer auf ${MAX_SET_SECONDS / 3600} h begrenzt (Lanista: ${p.repetitions}, Einheit ${p.training_unit})"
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
                warnings += "Satz ${p.id}: Distanz ${w} km unplausibel, nicht übertragen"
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
            title = "Lanista",
            notes = notes(ordered, names),
            segments = segments,
        )
        return DayRecords(day, session, distances, active, allEndurance, warnings)
    }

    fun calorieId(day: String) = "lanista-kcal-$day"

    /**
     * MET-Werte, bewusst konservativ (ANNAHME): das Compendium of Physical Activities nennt
     * fuer Krafttraining mit mehreren Uebungen 3,5 und fuer moderates Ausdauertraining um 6.
     * Wir nehmen jeweils weniger.
     */
    const val MET_STRENGTH = 3.0
    const val MET_ENDURANCE = 5.0
    /** Pausen zwischen Saetzen zaehlen hoechstens so lange als aktive Zeit */
    const val MAX_COUNTED_REST_SECONDS = 180L

    data class CalorieEstimate(val kcal: Double, val met: Double, val minutes: Long)

    /**
     * Aktivkalorien = (MET - 1) x kg x Stunden. Das "- 1" zieht den Ruheumsatz ab,
     * weil ActiveCaloriesBurnedRecord nur den Mehrverbrauch enthaelt.
     */
    fun estimateCalories(activeSeconds: Long, endurance: Boolean, weightKg: Double): CalorieEstimate? {
        if (activeSeconds <= 0 || weightKg !in 20.0..400.0) return null
        val met = if (endurance) MET_ENDURANCE else MET_STRENGTH
        val kcal = kotlin.math.floor((met - 1) * weightKg * activeSeconds / 3600.0) // abrunden
        if (kcal <= 0) return null
        return CalorieEstimate(kcal, met, activeSeconds / 60)
    }

    fun calorieRecord(day: String, start: Instant, end: Instant, kcal: Double, zone: ZoneId, version: Long) =
        ActiveCaloriesBurnedRecord(
            startTime = start,
            startZoneOffset = zone.rules.getOffset(start),
            endTime = end,
            endZoneOffset = zone.rules.getOffset(end),
            energy = kcal.kilocalories,
            metadata = Metadata.manualEntry(clientRecordId = calorieId(day), clientRecordVersion = version),
        )

    fun mapWeight(w: ValueRecord, zone: ZoneId, version: Long): WeightRecord? {
        val kg = w.value ?: return null
        if (kg <= 0 || kg > 1000) return null
        val date = parseDate(w.record_date) ?: return null
        val t = date.atTime(8, 0).atZone(zone).toInstant() // ANNAHME: Uhrzeit unbekannt
        return WeightRecord(
            time = t,
            zoneOffset = zone.rules.getOffset(t),
            weight = kg.kilograms,
            metadata = Metadata.manualEntry(clientRecordId = weightId(w.id), clientRecordVersion = version),
        )
    }

    fun parseDate(raw: String?): LocalDate? {
        val s = raw?.trim() ?: return null
        s.toLongOrNull()?.let { return Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate() }
        return runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
    }

    /** Last pro Satz passt in kein Health-Connect-Feld: als Text in die Notizen. */
    fun notes(ordered: List<Protocoll>, names: Map<String, String>): String {
        val num = DecimalFormat("0.##", DecimalFormatSymbols(Locale.GERMANY))
        val byExercise = LinkedHashMap<String, MutableList<Protocoll>>()
        ordered.forEach { byExercise.getOrPut(it.exercise_id ?: "?") { mutableListOf() } += it }
        val text = byExercise.entries.joinToString("\n") { (id, sets) ->
            val name = names[id] ?: "Übung $id"
            name + ": " + sets.joinToString(", ") { p ->
                val train = when (p.training_unit) {
                    1 -> "${p.repetitions} s"
                    2 -> "${p.repetitions} min"
                    3 -> "${p.repetitions} h"
                    else -> "${p.repetitions}"
                }
                val unit = when (p.intensity_unit) {
                    1 -> "bpm"; 2 -> "km"; 3 -> "W"; 4 -> "km/h"; else -> "kg"
                }
                "$train × ${num.format(p.weight ?: 0.0)} $unit"
            }
        }
        return if (text.length <= NOTES_MAX) text else text.take(NOTES_MAX - 1) + "…"
    }

    private data class SegmentRule(val keys: List<String>, val type: Int, val label: String)

    private val SEGMENT_RULES = listOf(
        SegmentRule(listOf("bankdrück", "bankdrueck", "bench press"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS, "Bankdrücken"),
        SegmentRule(listOf("kniebeug", "squat"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_SQUAT, "Kniebeuge"),
        SegmentRule(listOf("kreuzheb", "deadlift"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_DEADLIFT, "Kreuzheben"),
        SegmentRule(listOf("latzug", "lat-zug", "lat pull"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LAT_PULL_DOWN, "Latzug"),
        SegmentRule(listOf("schulterdrück", "schulterdrueck", "shoulder press"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS, "Schulterdrücken"),
        SegmentRule(listOf("beinpresse", "leg press"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_PRESS, "Beinpresse"),
        SegmentRule(listOf("beinbeuger", "leg curl"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_CURL, "Beinbeuger"),
        SegmentRule(listOf("beinstrecker", "leg extension"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_EXTENSION, "Beinstrecker"),
        SegmentRule(listOf("ausfallschr", "lunge"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_LUNGE, "Ausfallschritt"),
        SegmentRule(listOf("crunch", "bauchpresse"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_CRUNCH, "Crunch"),
        SegmentRule(listOf("plank", "unterarmstütz", "unterarmstuetz"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_PLANK, "Plank"),
        SegmentRule(listOf("rückenstreck", "rueckenstreck", "back extension"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_BACK_EXTENSION, "Rückenstrecker"),
        SegmentRule(listOf("hip thrust"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_HIP_THRUST, "Hip Thrust"),
        SegmentRule(listOf("klimmzug", "pull-up", "pull up"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_PULL_UP, "Klimmzug"),
        SegmentRule(listOf("seitheben", "lateral raise"), ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_LATERAL_RAISE, "Seitheben"),
    )

    fun segmentType(name: String?): Int {
        val n = name?.lowercase(Locale.GERMANY) ?: return ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING
        // "Rudern" ist Kraft am Kabel/Geraet, nicht ROWING_MACHINE (Ergometer): faellt auf WEIGHTLIFTING
        return SEGMENT_RULES.firstOrNull { r -> r.keys.any { it in n } }?.type
            ?: ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING
    }

    fun segmentLabel(type: Int): String =
        SEGMENT_RULES.firstOrNull { it.type == type }?.label
            ?: if (type == ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING) "Gewichtheben (allgemein)" else "Typ $type"

    fun exerciseTypeLabel(type: Int): String = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "Krafttraining"
        ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT -> "Sonstiges Training"
        else -> "Typ $type"
    }

    /** Alle Typen, die segmentType() liefern kann (fuer Tests). */
    val allSegmentTypes: List<Int> get() = SEGMENT_RULES.map { it.type } + ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING

    private val COUNT_UNITS = mapOf(0 to "Wiederholungen", 1 to "Sekunden", 2 to "Minuten", 3 to "Stunden")
    private val VALUE_UNITS = mapOf(0 to "kg", 1 to "bpm", 2 to "km", 3 to "W", 4 to "km/h")

    /** Nutzer-lesbare Beschreibung: Lanista-Seite, Health-Connect-Seite, nicht Uebertragbares. */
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
                segmentType = if (list.all { it.isEndurance == true }) null else segmentLabel(segmentType(name)),
                sets = list.map { p ->
                    LedgerSet(
                        lanistaId = p.id,
                        time = setTime(p, zone, day).atZone(zone).toOffsetDateTime().toString(),
                        count = p.repetitions,
                        countUnit = COUNT_UNITS[p.training_unit ?: 0] ?: "?",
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
            if (sets.any { (it.intensity_unit ?: 0) == 0 && (it.weight ?: 0.0) > 0 }) add("Last pro Satz (kg): steht als Text in den Notizen")
            if (sets.any { it.intensity_unit in setOf(1, 3, 4) }) add("Puls, Watt oder Tempo: nur in den Notizen")
            if (sets.any { it.muscle != null }) add("Muskelgruppe")
            if (sets.any { it.round != null }) add("Feld „round“ (vermutlich Planwert)")
            records?.warnings?.let { addAll(it) }
            if (sets.any { (it.training_unit ?: 0) == 0 }) add("Echte Satzdauer (Lanista speichert keine; ${DEFAULT_SET_SECONDS} s angenommen)")
        }
        val hc = records?.let { r ->
            val s = r.session
            LedgerSession(
                clientRecordId = s.metadata.clientRecordId ?: "",
                clientRecordVersion = s.metadata.clientRecordVersion,
                exerciseType = exerciseTypeLabel(s.exerciseType),
                start = s.startTime.atZone(zone).toOffsetDateTime().toString(),
                end = s.endTime.atZone(zone).toOffsetDateTime().toString(),
                segments = s.segments.map {
                    LedgerSegment(segmentLabel(it.segmentType), it.startTime.atZone(zone).toOffsetDateTime().toString(),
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
