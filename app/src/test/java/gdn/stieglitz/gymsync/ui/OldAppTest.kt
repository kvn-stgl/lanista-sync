package gdn.stieglitz.gymsync.ui

import android.content.pm.PackageInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.sync.HealthConnectGateway
import gdn.stieglitz.gymsync.sync.OLD_PACKAGE
import gdn.stieglitz.gymsync.sync.oldAppInstalled
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Locale

/** The warning while Lanista Sync, the app before its rename, is still installed. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class OldAppTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `finds the old app, which the manifest makes visible`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        assertFalse(oldAppInstalled(app))
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = OLD_PACKAGE })
        assertTrue(oldAppInstalled(app))
        // Robolectric does not hide packages as Android does, so look at the declaration itself
        assertTrue(java.io.File("src/main/AndroidManifest.xml").readText().substringAfter("<queries>").contains(OLD_PACKAGE))
    }

    @Test
    fun `the overview offers no sync next to the old app`() {
        Locale.setDefault(Locale.ENGLISH)
        compose.setContent {
            CompositionLocalProvider(LocalStillIllustrations provides true) {
                GymSyncTheme { OverviewContent(SampleData.overview().copy(oldApp = true), OverviewActions()) }
            }
        }
        compose.onNodeWithText("Lanista Sync is still installed").assertExists()
        compose.onNodeWithText("Sync now").assertDoesNotExist()
    }

    @Test
    fun `the guide does not start the first sync next to the old app`() {
        Locale.setDefault(Locale.ENGLISH)
        val finished = mutableListOf<Boolean>()
        compose.setContent {
            CompositionLocalProvider(LocalStillIllustrations provides true) {
                GymSyncTheme {
                    OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true,
                        services = SourceId.entries.associateWith { ServiceState.CONNECTED },
                        onConnect = {}, onGrantPermissions = {}, onFinish = { finished += it }, initialPage = 4, oldApp = true)
                }
            }
        }
        compose.onNodeWithText("Lanista Sync is still installed").assertExists()
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf(false), finished)
    }
}
