package gdn.stieglitz.lanistasync.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerExercise
import gdn.stieglitz.lanistasync.data.LedgerSet
import gdn.stieglitz.lanistasync.data.MetricKind
import gdn.stieglitz.lanistasync.ui.theme.LanistaSyncTheme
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
    fun `timed strength sets and entries from the first version are no endurance`() {
        assertFalse(LedgerExercise("p", "Plank", segment = 41, sets = listOf(set(60, 1, 0.0, "kg"))).isEndurance)
        assertFalse(LedgerExercise("b", "Bankdrücken", segment = null, sets = listOf(set(10, 0, 60.0, "kg"))).isEndurance)
    }

    @Test
    fun `averages are rounded to what people read`() {
        assertEquals("142", metricNumber(MetricKind.POWER, 142.4287))
        assertEquals("9.4", metricNumber(MetricKind.LEVEL, 9.4321))
    }

    private fun trainings(ledger: Ledger) = compose.setContent {
        CompositionLocalProvider(LocalStillIllustrations provides true) { LanistaSyncTheme { TrainingsContent(ledger, debugMode = false) } }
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
        compose.setContent { LanistaSyncTheme { DayDetail(SampleData.technogym(0, strength = true), debugMode = false) } }
        compose.onNodeWithText("Heart rate", substring = true).assertExists()
        compose.onNodeWithText("138 bpm", substring = true).assertExists()
        compose.onNodeWithText("Not representable in Health Connect").assertDoesNotExist()
        compose.onNodeWithText("As stored in Health Connect").performScrollTo().performClick()
        compose.onNodeWithText("Stair climber,", substring = true).assertExists()
        compose.onNodeWithText("Strength training,", substring = true).assertExists()
        compose.onNodeWithText("Not representable in Health Connect").assertExists()
    }
}
