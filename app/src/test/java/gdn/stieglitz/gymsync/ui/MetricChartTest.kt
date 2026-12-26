package gdn.stieglitz.gymsync.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.gymsync.data.LedgerCurve
import gdn.stieglitz.gymsync.data.LedgerMetric
import gdn.stieglitz.gymsync.data.MetricKind
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class MetricChartTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun english() = Locale.setDefault(Locale.ENGLISH)

    private val power = LedgerMetric(MetricKind.POWER, "W", 150.0, 200.0, curve = LedgerCurve(600, List(60) { 100.0 } + List(60) { 200.0 }))
    private val heart = LedgerMetric(MetricKind.HEART_RATE, "bpm", 120.0, 140.0, curve = LedgerCurve(600, List(60) { 120.0 } + List(59) { null } + 140.0))

    @Test
    fun `starts with the heart rate, says it in words and switches`() {
        compose.setContent { GymSyncTheme { MetricCharts(listOf(power, heart)) } }
        compose.onNodeWithText("Heart rate").assertIsSelected()
        compose.onNodeWithTag("chart").assertContentDescriptionContains("Heart rate over 10:00, Ø 120 bpm, highest 140 bpm at 09:57, lowest 120 bpm", substring = true)
        compose.onNodeWithText("Power").performClick()
        compose.onNodeWithText("Ø 150 W · max. 200 W").assertExists()
    }

    @Test
    fun `a touch shows time and value, also in a gap`() {
        compose.setContent { GymSyncTheme { MetricCharts(listOf(heart)) } }
        compose.onNodeWithTag("chart").performTouchInput { swipeRight(endX = right - 1f) }
        compose.onNodeWithText("09:57: 140 bpm").assertExists()
        compose.onNodeWithTag("chart").performTouchInput { click(Offset(width * 0.8f, centerY)) }
        compose.onNodeWithText("no reading", substring = true).assertExists()
        compose.onNodeWithTag("chart").performTouchInput { click(Offset(width * 0.8f, centerY)) }
        compose.onNodeWithText("Ø 120 bpm · max. 140 bpm").assertExists()
    }

    @Test
    fun `nothing without a curve`() {
        compose.setContent { GymSyncTheme { MetricCharts(listOf(power.copy(curve = null))) } }
        compose.onNodeWithTag("chart").assertDoesNotExist()
    }

    @Test
    fun `axes use round numbers`() {
        assertEquals(listOf(100.0, 120.0, 140.0, 160.0, 180.0), ChartAxis.of(listOf(101.0, 161.0), fromZero = false, 1.0).ticks)
        assertEquals(listOf(0.0, 100.0, 200.0, 300.0), ChartAxis.of(listOf(90.0, 210.0), fromZero = true, 1.0).ticks)
        assertEquals(listOf(-2.0, 0.0, 2.0, 4.0), ChartAxis.of(listOf(-1.0, 4.0), fromZero = true, 1.0).ticks)
        assertEquals(listOf(120.0, 121.0), ChartAxis.of(listOf(120.0), fromZero = false, 1.0).ticks)
        assertEquals("steps below 1 would repeat labels", listOf(120.0, 121.0, 122.0), ChartAxis.of(listOf(120.0, 122.0), fromZero = false, 1.0).ticks)
        assertEquals(listOf(0L, 600L, 1200L), timeTicks(1500))
        assertEquals(listOf(0..1, 3..3), runs(listOf(1.0, 2.0, null, 3.0)))
    }
}
