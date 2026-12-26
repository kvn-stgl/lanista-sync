package gdn.stieglitz.lanistasync.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.lanistasync.ui.theme.LanistaSyncTheme
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class OverviewTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun fixedEnvironment() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        Locale.setDefault(Locale.ENGLISH)
    }

    @Test
    fun tappingARecentDayOpensItsDetailsInsteadOfTheTrainingsTab() {
        var openedTrainings = 0
        compose.setContent {
            CompositionLocalProvider(LocalStillIllustrations provides true) {
                LanistaSyncTheme { OverviewContent(SampleData.overview(), OverviewActions(onOpenTrainings = { openedTrainings++ })) }
            }
        }
        assertEquals(0, compose.onAllNodesWithText("From Lanista").fetchSemanticsNodes().size)
        compose.onNodeWithText("Thu, Dec 17", substring = true).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("From Lanista").assertExists()
        assertEquals(0, openedTrainings)
    }
}
