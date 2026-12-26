package gdn.stieglitz.lanistasync.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.lanistasync.data.Appearance
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.ui.theme.LanistaSyncTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Locale

/** What TalkBack users rely on: headings to jump between, and one target per switch row. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class AccessibilityTest {
    @get:Rule
    val compose = createComposeRule()

    private var dynamicColor = false

    private fun settings() {
        Locale.setDefault(Locale.ENGLISH)
        compose.setContent {
            LanistaSyncTheme {
                SettingsContent(
                    SettingsUi(
                        services = SampleData.services,
                        windowDays = 30,
                        availability = HealthConnectGateway.Availability.AVAILABLE,
                        permissionsOk = true,
                        running = false,
                        appearance = Appearance(dynamicColor = dynamicColor),
                        debugMode = false,
                        calories = CaloriesUi(false, granted = true, weight = WeightState.Unknown, cached = null),
                        versionName = "1.0.0",
                        dynamicColorSupported = true,
                    ),
                    SettingsActions(onDynamicColor = { dynamicColor = it }),
                )
            }
        }
    }

    @Test
    fun sectionTitlesAreHeadings() {
        settings()
        compose.onNodeWithText("Appearance").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun switchRowIsOneToggleableTarget() {
        settings()
        // The title belongs to the toggleable row itself, not to a separate switch next to it
        val rows = compose.onAllNodesWithText("Wallpaper colours").fetchSemanticsNodes()
        assertEquals(1, rows.size)
        compose.onNode(hasText("Wallpaper colours") and isToggleable()).performScrollTo().assertIsOff().performClick()
        assertTrue(dynamicColor)
    }

    @Test
    fun switchRowReportsItsState() {
        dynamicColor = true
        settings()
        compose.onNode(hasText("Wallpaper colours") and isToggleable()).assertIsOn()
    }

    @Test
    fun syncStatusIsOneLiveRegion() {
        Locale.setDefault(Locale.ENGLISH)
        compose.setContent {
            CompositionLocalProvider(LocalStillIllustrations provides true) {
                LanistaSyncTheme { OverviewContent(SampleData.overview(), OverviewActions()) }
            }
        }
        // Exactly one node carries the status, announced politely when it changes
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("All in sync")))
    }
}
