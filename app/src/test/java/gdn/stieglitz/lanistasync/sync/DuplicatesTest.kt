package gdn.stieglitz.lanistasync.sync

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import gdn.stieglitz.lanistasync.data.DuplicateChoice
import gdn.stieglitz.lanistasync.data.Duplicates
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerExercise
import gdn.stieglitz.lanistasync.data.LedgerSegment
import gdn.stieglitz.lanistasync.data.LedgerSession
import gdn.stieglitz.lanistasync.data.LedgerSet
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.ui.duplicateUi
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lanista sets on 2026-12-15 are saved at 18:52 and 18:54 (Berlin); see [FakeLanista]. */
class DuplicatesTest {
    private val lanista = FakeLanista()
    private val other = FakeSource().apply { workouts.clear() }
    private val storage = FakeStorage()
    private val health = FakeHealth()
    private val engine = SyncEngine(listOf(LanistaSource(gdn.stieglitz.lanistasync.data.LanistaApi(lanista.client, pauseMillis = 0), storage, "DE"), other),
        storage, health, ZoneId.of("Europe/Berlin"), Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneId.of("UTC")))
    private val day = "2026-12-15"
    private val same = Instant.ofEpochMilli(1797355920000).minusSeconds(1800)

    /** What is in Health Connect after all writes and deletions, as the fakes saw them in order */
    private fun inHealthConnect(): Set<String> {
        val sessions = health.log.fold(emptySet<String>()) { all, (id, added) -> if (added) all + id else all - id }
        return sessions.filter { day in it || "fake" in it }.toSet()
    }
    private fun status(id: String) = storage.ledger.days.getValue(id).status

    // ---- Engine -----------------------------------------------------------------------------

    @Test fun `a training in both services is written once, from Technogym`() = runTest {
        other.workouts["t"] = same
        engine.run(30)
        assertEquals(setOf("fake-session-t"), inHealthConnect())
        assertTrue("not even written and deleted", health.deleted.isEmpty())
        assertEquals(LedgerStatus.DUPLICATE, status(day))
        assertEquals(LedgerStatus.SYNCED, status("2026-12-10"))
        assertFalse(day in storage.state.days)

        // Nothing changes on the next run, and no details are requested again
        lanista.calls.clear(); health.log.clear()
        assertEquals(0, engine.run(30).total!!.daysWritten)
        assertTrue(health.log.isEmpty())
        assertTrue(lanista.calls.none { it.first == "ProtocollDayDetails" })
        // A forced run neither
        engine.run(30, force = true)
        assertFalse("lanista-day-$day" in inHealthConnect())
    }

    @Test fun `a duplicate that shows up later replaces what was written`() = runTest {
        engine.run(30, calories = CalorieMode.On(gdn.stieglitz.lanistasync.data.WeightReading(80.0, 0, "x", 0)))
        assertEquals(setOf("lanista-day-$day"), inHealthConnect())
        other.workouts["t"] = same
        engine.run(30, calories = CalorieMode.On(gdn.stieglitz.lanistasync.data.WeightReading(80.0, 0, "x", 0)))
        assertEquals(setOf("fake-session-t"), inHealthConnect())
        assertTrue("lanista-kcal-$day" in health.deleted.map { it.second })
        assertFalse(day in storage.state.calories)
        assertNull(storage.ledger.days.getValue(day).calories)
    }

    @Test fun `the training comes back when the other service no longer has it`() = runTest {
        other.workouts["t"] = same
        engine.run(30)
        other.workouts.clear()
        engine.run(30)
        assertEquals(setOf("lanista-day-$day"), inHealthConnect())
        assertEquals(LedgerStatus.SYNCED, status(day))
        assertTrue(storage.state.held.isEmpty())
    }

    @Test fun `it also comes back when the other service is disconnected and deleted`() = runTest {
        other.workouts["t"] = same
        engine.run(30)
        engine.purge(SourceId.TECHNOGYM, complete = true)
        other.loggedIn = false
        engine.run(30)
        assertEquals(setOf("lanista-day-$day"), inHealthConnect())
    }

    @Test fun `an unreachable service changes nothing`() = runTest {
        other.workouts["t"] = same
        engine.run(30)
        other.error = IOException("offline")
        engine.run(30)
        assertEquals(setOf("fake-session-t"), inHealthConnect())
    }

    @Test fun `every choice can be made and taken back`() = runTest {
        other.workouts["t"] = same
        engine.run(30)
        for ((choice, expected) in listOf(
            DuplicateChoice.OTHER to setOf("lanista-day-$day"),
            DuplicateChoice.PREFERRED to setOf("fake-session-t"),
            DuplicateChoice.BOTH to setOf("fake-session-t", "lanista-day-$day"),
            DuplicateChoice.OTHER to setOf("lanista-day-$day"),
            DuplicateChoice.BOTH to setOf("fake-session-t", "lanista-day-$day"),
            DuplicateChoice.PREFERRED to setOf("fake-session-t"),
        )) {
            storage.choices[day] = choice
            engine.run(30)
            assertEquals("$choice", expected, inHealthConnect())
            // Stable from then on
            health.log.clear().also { health.log += expected.map { it to true } }
            engine.run(30)
            assertEquals("$choice again", expected, inHealthConnect())
            assertEquals(expected.size, health.log.size)
        }
    }

    @Test fun `choosing Lanista removes nothing while Lanista cannot be read`() = runTest {
        other.workouts["t"] = same
        engine.run(30)
        storage.choices[day] = DuplicateChoice.OTHER
        lanista.authExpired = true
        engine.run(30)
        assertEquals(setOf("fake-session-t"), inHealthConnect())
    }

    @Test fun `a duplicate deleted at the source disappears from the list`() = runTest {
        other.workouts["t"] = same
        engine.run(30)
        lanista.days.remove(day)
        engine.run(30)
        assertNull(storage.ledger.days[day])
        assertTrue(storage.state.held.isEmpty())
        assertEquals(setOf("fake-session-t"), inHealthConnect())
    }

    @Test fun `the preview marks duplicates`() = runTest {
        other.workouts["t"] = same
        val days = engine.run(30, dryRun = true).total!!.preview!!.days
        assertEquals(LedgerStatus.DUPLICATE, days.getValue(day).status)
        assertEquals(LedgerStatus.PREVIEW, days.getValue("TECHNOGYM/t").status)
        assertTrue(health.log.isEmpty())
    }

    @Test fun `a removal that was stopped halfway is repaired`() = runTest {
        engine.run(30)
        other.workouts["t"] = same
        // Stops when the state and when the ledger would be saved after deleting
        for (stopAt in 1..3) {
            storage.choices[day] = DuplicateChoice.BOTH
            engine.run(30)
            storage.choices.clear()
            storage.stopAtDuplicateSave = stopAt
            runCatching { engine.run(30) }
            storage.stopAtDuplicateSave = 0
            storage.choices[day] = DuplicateChoice.BOTH
            engine.run(30)
            assertEquals("stopped at $stopAt", setOf("fake-session-t", "lanista-day-$day"), inHealthConnect())
            assertEquals(LedgerStatus.SYNCED, status(day))
        }
    }

    @Test fun `calories left behind for lack of permission go once it is back`() = runTest {
        val calories = CalorieMode.On(gdn.stieglitz.lanistasync.data.WeightReading(80.0, 0, "x", 0))
        engine.run(30, calories = calories)
        other.workouts["t"] = same
        health.denied += ActiveCaloriesBurnedRecord::class
        engine.run(30, calories = calories)
        assertEquals(setOf("fake-session-t"), inHealthConnect())
        assertTrue(day in storage.state.calories)
        health.denied.clear()
        engine.run(30, calories = calories)
        assertTrue("lanista-kcal-$day" in health.deleted.map { it.second })
        assertFalse(day in storage.state.calories)
    }

    @Test fun `the Technogym workout returns in the same run in which Lanista loses the chosen day`() = runTest {
        other.workouts["t"] = same
        storage.choices[day] = DuplicateChoice.OTHER
        engine.run(30)
        assertEquals(setOf("lanista-day-$day"), inHealthConnect())
        lanista.days.remove(day)
        assertNull(engine.run(30).error)
        assertEquals(setOf("fake-session-t"), inHealthConnect())
    }

    @Test fun `a released training is written again even before the sync period, other old days are not`() = runTest {
        other.workouts["t"] = same
        engine.run(5) // 2026-12-10 is before the period
        engine.purge(SourceId.TECHNOGYM, complete = true)
        other.loggedIn = false
        engine.run(1)
        assertEquals(setOf("lanista-day-$day"), inHealthConnect())
        assertFalse("2026-12-10" in storage.state.days)
        // Deleted at the source in the meantime: forgotten instead of asked for forever
        other.loggedIn = true
        engine.run(5)
        assertEquals(LedgerStatus.DUPLICATE, status(day))
        lanista.days.remove(day)
        storage.choices[day] = DuplicateChoice.BOTH
        engine.run(1)
        assertTrue(storage.state.held.isEmpty())
    }

    // ---- Rule -------------------------------------------------------------------------------

    private fun at(time: String) = "2026-12-15T$time:00+01:00"
    private fun lanistaDay(vararg times: String, endurance: Boolean = false) = LedgerDay(day, LedgerStatus.SYNCED, 0, listOf(
        LedgerExercise("1", null, if (endurance) null else 1, times.map { LedgerSet(it, at(it), 10, 0, 1.0, "kg", null, null, null) })))
    private fun session(start: String, end: String, endurance: Boolean = false, sets: Int = if (endurance) 0 else 3) =
        LedgerSession("x", 0, ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, at(start), at(end), List(sets) { LedgerSegment(1, at(start), at(start), 10) }, 0.0, emptyList(), null, endurance = endurance)
    private fun technogym(vararg sessions: LedgerSession) =
        LedgerDay(day, LedgerStatus.SYNCED, 0, emptyList(), sessions.first(), moreSessions = sessions.drop(1), source = SourceId.TECHNOGYM, key = "t")
    private fun held(vararg days: LedgerDay) = Duplicates.held(days.associateBy { it.id }, emptyMap())

    @Test fun `another visit on the same day is no duplicate`() =
        assertTrue(held(lanistaDay("18:00", "18:10"), technogym(session("07:00", "08:00"))).isEmpty())

    @Test fun `cardio at Technogym and dumbbells in Lanista belong together but are no duplicate`() =
        assertTrue(held(lanistaDay("18:25", "18:30"), technogym(session("18:00", "18:20", endurance = true))).isEmpty())

    @Test fun `the strength part of a visit after the cardio machine counts`() =
        assertEquals(setOf(day), held(lanistaDay("18:25", "18:30"),
            technogym(session("18:00", "18:20", endurance = true), session("18:20", "19:00"))))

    @Test fun `most sets decide on a day with two visits`() {
        val morning = technogym(session("07:00", "08:00"))
        assertEquals(setOf(day), held(lanistaDay("07:10", "07:20", "18:00"), morning))
        assertTrue(held(lanistaDay("07:10", "18:00", "18:10"), morning).isEmpty())
        assertTrue("half is not most", held(lanistaDay("07:10", "18:00"), morning).isEmpty())
    }

    @Test fun `a single machine between many dumbbell sets is no duplicate`() {
        val dumbbells = lanistaDay(*Array(15) { "18:%02d".format(2 * it) })
        assertTrue(held(dumbbells, technogym(session("18:10", "18:20", sets = 2))).isEmpty())
        assertEquals(setOf(day), held(dumbbells, technogym(session("18:00", "18:30", sets = 14))))
    }

    @Test fun `Lanista only does not remove a second visit that Lanista barely has`() {
        val evening = lanistaDay("07:30", *Array(10) { "18:%02d".format(2 * it) })
        val visits = listOf(evening, technogym(session("07:00", "08:00", sets = 20)),
            technogym(session("18:00", "18:30", sets = 10)).copy(key = "evening"))
        assertEquals(setOf("TECHNOGYM/evening"), Duplicates.held(visits.associateBy { it.id }, mapOf(day to DuplicateChoice.OTHER)))
        // With one visit the choice counts even if Lanista has only a few of its sets
        val few = listOf(lanistaDay("07:10", "07:20"), visits[1])
        assertEquals(setOf("TECHNOGYM/t"), Duplicates.held(few.associateBy { it.id }, mapOf(day to DuplicateChoice.OTHER)))
    }

    @Test fun `both entries of a pair offer the choice, as far as the services can bring the training`() {
        val a = lanistaDay("18:25")
        val b = technogym(session("18:00", "19:00"))
        val ledger = Ledger(listOf(a.copy(status = LedgerStatus.DUPLICATE), b).associateBy { it.id })
        for (entry in ledger.days.values) {
            val ui = duplicateUi(entry, ledger, mapOf(day to DuplicateChoice.BOTH), SourceId.entries.toSet())!!
            assertEquals(day, ui.id)
            assertEquals(SourceId.TECHNOGYM to SourceId.LANISTA, ui.preferred to ui.other)
            assertEquals(DuplicateChoice.BOTH, ui.choice)
            assertTrue(ui.preferredAvailable && ui.otherAvailable)
            val alone = duplicateUi(entry, ledger, emptyMap(), emptySet())!!
            assertTrue("already in Health Connect", alone.preferredAvailable)
            assertFalse(alone.otherAvailable)
        }
        assertNull(duplicateUi(a, Ledger(mapOf(a.id to a)), emptyMap(), emptySet()))
    }
}
