package gdn.stieglitz.gymsync.sync

import java.util.Locale
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import gdn.stieglitz.gymsync.data.Protocoll
import gdn.stieglitz.gymsync.data.ValueRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

internal val TITLES = Mapper.Titles(strength = "Strength", mixed = "Both", endurance = "Endurance")

class MapperTest {
    private val zone = ZoneId.of("Europe/Berlin")

    // 2026-12-15 17:30 "UTC" in execution_date = when the set dialog was opened
    private val exec = "1797355800000"
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli().toString()

    private fun set(id: String, ex: String, lastChange: String?, reps: Int = 12, kg: Double = 40.0,
                    tu: Int = 0, iu: Int = 0, endurance: Boolean = false) =
        Protocoll(id = id, execution_date = exec, last_change = lastChange, formated_date = "2026-12-15",
            weight = kg, intensity_unit = iu, repetitions = reps, round = 12, training_unit = tu,
            exercise_id = ex, isEndurance = endurance)

    @Test fun `set time uses last_change on same day`() {
        val p = set("1", "a", ms("2026-12-15T16:32:00Z"))
        assertEquals(Instant.parse("2026-12-15T16:32:00Z"), Mapper.setTime(p, zone))
    }

    @Test fun `set time falls back to execution_date as wall clock when saved later`() {
        val p = set("1", "a", ms("2026-12-20T10:00:00Z"))
        // 17:30 wall clock in Berlin (UTC+1) = 16:30Z
        assertEquals(Instant.parse("2026-12-15T16:30:00Z"), Mapper.setTime(p, zone))
    }

    @Test fun `strength day becomes one session with non overlapping segments and load in notes`() {
        val sets = listOf(
            set("1", "a", ms("2026-12-15T16:32:00Z"), kg = 60.0),
            set("2", "a", ms("2026-12-15T16:32:10Z"), kg = 62.5), // saved only 10 s later
            set("3", "b", null, kg = 20.0),
        )
        val names = mapOf("a" to "Bankdrücken Langhantel", "b" to "Rudern am Kabel")
        val r = Mapper.mapDay("2026-12-15", sets, names, zone, version = 7, titles = TITLES, locale = Locale.GERMANY)!!
        val s = r.session
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, s.exerciseType)
        assertEquals("lanista-day-2026-12-15", s.metadata.clientRecordId)
        assertEquals(7L, s.metadata.clientRecordVersion)
        assertEquals(3, s.segments.size)
        s.segments.zipWithNext().forEach { (a, b) -> assertTrue(a.endTime <= b.startTime) }
        // set 3 has no last_change, falls back to execution_date (16:30Z) and therefore comes first
        assertEquals(ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING, s.segments[0].segmentType)
        assertEquals(ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS, s.segments[1].segmentType)
        assertEquals(Instant.parse("2026-12-15T16:32:45Z"), s.segments[2].startTime) // shifted, no overlap
        assertTrue(s.segments.all { it.repetitions == 12 })
        assertTrue(s.notes!!, s.notes!!.contains("Bankdrücken Langhantel: 12 × 60 kg, 12 × 62,5 kg"))
        assertTrue(r.distances.isEmpty())
        // notes follow the device language
        val en = Mapper.mapDay("2026-12-15", sets, names, zone, version = 7, titles = TITLES, locale = Locale.US)!!.session.notes!!
        assertTrue(en, en.contains("12 × 62.5 kg"))
    }

    @Test fun `title says what kind of training it was`() {
        fun title(vararg endurance: Boolean) = Mapper.mapDay("2026-12-15",
            endurance.mapIndexed { i, e -> set("$i", "a", null, endurance = e) }, emptyMap(), zone, 1, TITLES)!!.session.title
        assertEquals("Strength", title(false, false))
        assertEquals("Both", title(false, true))
        assertEquals("Endurance", title(true, true))
    }

    @Test fun `every mapped segment type is accepted in a strength session`() {
        // Health Connect checks compatibility in the constructor and throws otherwise
        val t0 = Instant.parse("2026-12-15T16:00:00Z")
        Mapper.allSegmentTypes.forEachIndexed { i, type ->
            ExerciseSessionRecord(
                startTime = t0, startZoneOffset = null, endTime = t0.plusSeconds(60), endZoneOffset = null,
                metadata = androidx.health.connect.client.records.metadata.Metadata.manualEntry(),
                exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                segments = listOf(ExerciseSegment(t0, t0.plusSeconds(45), type, 10)),
            ).also { assertEquals("type #$i", type, it.segments.single().segmentType) }
        }
    }

    @Test fun `cardio day without segments, distance in meters, duration from minutes`() {
        val p = set("9", "c", ms("2026-12-15T06:20:00Z"), reps = 20, kg = 4.2, tu = 2, iu = 2, endurance = true)
        val r = Mapper.mapDay("2026-12-15", listOf(p), mapOf("c" to "Laufband"), zone, 1, TITLES)!!
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, r.session.exerciseType)
        assertTrue(r.session.segments.isEmpty())
        assertEquals(1200L, r.session.endTime.epochSecond - r.session.startTime.epochSecond)
        assertEquals(4200.0, r.distances.single().distance.inMeters, 0.001)
        assertEquals("lanista-dist-9", r.distances.single().metadata.clientRecordId)
    }

    @Test fun `empty day maps to null`() {
        assertNull(Mapper.mapDay("2026-12-15", emptyList(), emptyMap(), zone, 1, TITLES))
    }

    @Test fun `weight record at 08 local and plausibility check`() {
        val w = Mapper.mapWeight(ValueRecord("w1", 82.4, "2026-12-14"), zone, 3)
        assertNotNull(w)
        assertEquals(Instant.parse("2026-12-14T07:00:00Z"), w!!.time)
        assertEquals(82.4, w.weight.inKilograms, 0.0001)
        assertNull(Mapper.mapWeight(ValueRecord("w2", 0.0, "2026-12-14"), zone, 3))
        assertNull(Mapper.mapWeight(ValueRecord("w3", 80.0, null), zone, 3))
    }

    @Test fun `notes are capped`() {
        val many = (1..200).map { set("$it", "x$it", null) }
        assertTrue(Mapper.notes(many, emptyMap()).length <= 1000)
    }
}
