package gdn.stieglitz.gymsync.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.gymsync.data.Ledger
import gdn.stieglitz.gymsync.data.LedgerExercise
import gdn.stieglitz.gymsync.data.LedgerSet
import gdn.stieglitz.gymsync.data.MetricKind
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.SyncCounts
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Locale

/** Figures of a workout, and what the trainings list and the details show. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class WorkoutsTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun english() = Locale.setDefault(Locale.ENGLISH)

    private fun set(count: Int?, unit: Int, value: Double?, valueUnit: String) =
        LedgerSet("s", "2026-12-17T18:00+01:00", count, unit, value, valueUnit, null, null, null)

    @Test
    fun `strength and endurance are counted apart`() {
        val visit = SampleData.technogym(0, strength = true)
        assertEquals(setOf(WorkoutKind.STRENGTH, WorkoutKind.ENDURANCE), visit.kinds)
        assertEquals(Figures(exercises = 1, sets = 3, volumeKg = 3 * 12 * 90.0, enduranceSeconds = 25 * 60, distanceMeters = 1800.0), visit.figures)
        assertEquals(287.0, visit.measuredKcal, 0.0)
        // From the first session to the last
        assertEquals("17:10" to "17:48", visit.timeRange!!.let { (a, b) -> a.substring(11, 16) to b.substring(11, 16) })
        val sum = visit.figures + SampleData.day(2).figures
        assertEquals(12, sum.sets)
        assertEquals(25, sum.enduranceMinutes)
    }

    @Test
    fun `endurance durations of Lanista count in seconds, minutes and hours`() {
        val exercise = LedgerExercise("e", "Laufband", sets = listOf(set(90, 1, 9.0, "km/h"), set(10, 2, 140.0, "bpm"), set(1, 3, 10.0, "km"), set(null, 2, null, "km")))
        val figures = SampleData.day(0).copy(exercises = listOf(exercise)).figures
        assertEquals(90L + 600 + 3600, figures.enduranceSeconds)
        assertEquals(0, figures.sets)
    }

    @Test
    fun `endurance without units stays endurance and adds nothing to the volume`() {
        // What the mapper writes if Lanista leaves the units empty
        val noUnits = SampleData.day(0).copy(exercises = listOf(
            LedgerExercise("a", "Laufband", sets = listOf(set(30, 0, 8.0, "kg"))),
            LedgerExercise("b", "Rad", sets = listOf(set(30, 2, 8.0, "kg")))))
        assertEquals(setOf(WorkoutKind.ENDURANCE), noUnits.kinds)
        assertEquals(Figures(enduranceSeconds = 30 * 60), noUnits.figures)
    }

    @Test
    fun `timed strength sets and entries from the first version are no endurance`() {
        val day = SampleData.day(0)
        assertFalse(day.isEndurance(LedgerExercise("p", "Plank", segment = 41, sets = listOf(set(60, 1, 0.0, "kg")))))
        val old = day.copy(hc = day.hc!!.let { hc -> hc.copy(segments = hc.segments.map { it.copy(segmentType = 0) }) })
        assertFalse(old.isEndurance(LedgerExercise("b", "Bankdrücken", segment = null, sets = listOf(set(10, 0, 60.0, "kg")))))
    }

    @Test
    fun `repetitions of an endurance exercise are not called a duration`() {
        val day = SampleData.day(0).copy(exercises = listOf(LedgerExercise("a", "Laufband", sets = listOf(set(1, 0, 5.0, "km")))))
        compose.setContent { GymSyncTheme { DayDetail(day, debugMode = false) } }
        compose.onNodeWithText("Repetitions", substring = true).assertExists()
        compose.onNodeWithText("Duration", substring = true).assertDoesNotExist()
    }

    @Test
    fun `the line of a service says what was deleted and skipped`() {
        compose.setContent {
            GymSyncTheme { androidx.compose.material3.Text(sourceReportText(SourceReport(SourceId.LANISTA, SyncOutcome.SUCCESS, SyncCounts(0, 1, 14, 0, 0, 2)))) }
        }
        compose.onNodeWithText("0 trainings written, 1 deleted, 14 unchanged, 2 days skipped (see debug log)").assertExists()
    }

    @Test
    fun `averages are rounded to what people read`() {
        assertEquals("142", metricNumber(MetricKind.POWER, 142.4287))
        assertEquals("9.4", metricNumber(MetricKind.LEVEL, 9.4321))
    }

    private fun trainings(ledger: Ledger) = compose.setContent {
        CompositionLocalProvider(LocalStillIllustrations provides true) { GymSyncTheme { TrainingsContent(ledger, debugMode = false) } }
    }

    @Test
    fun `the filter leaves the other kind out`() {
        trainings(SampleData.bothLedger)
        compose.onNodeWithText("All").assertIsSelected()
        compose.onNodeWithText("Tue, Dec 15").assertIsDisplayed()
        compose.onNodeWithText("Endurance").performClick()
        compose.onNodeWithText("Stair climber").assertIsDisplayed()
        compose.onNodeWithText("Strength and endurance").assertIsDisplayed()
        compose.onNodeWithText("Tue, Dec 15").assertDoesNotExist()
    }

    @Test
    fun `without endurance there is no filter`() {
        trainings(SampleData.ledger)
        compose.onNodeWithText("Endurance").assertDoesNotExist()
    }

    @Test
    fun `details show what the machine measured, and every session once opened`() {
        compose.setContent { GymSyncTheme { DayDetail(SampleData.technogym(0, strength = true), debugMode = false) } }
        // Once to choose the graph, once with its numbers
        compose.onAllNodesWithText("Heart rate").assertCountEquals(2)
        compose.onNodeWithText("138 bpm").assertExists()
        compose.onNodeWithText("Not representable in Health Connect").assertDoesNotExist()
        compose.onNodeWithText("As stored in Health Connect").performScrollTo().performClick()
        compose.onNodeWithText("Stair climber,", substring = true).assertExists()
        compose.onNodeWithText("Strength training,", substring = true).assertExists()
        compose.onNodeWithText("Not representable in Health Connect").assertExists()
    }
}
