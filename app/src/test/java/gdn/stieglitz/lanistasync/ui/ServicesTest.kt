package gdn.stieglitz.lanistasync.ui

import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.lanistasync.data.ServiceState
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.sync.SourcePermissions
import gdn.stieglitz.lanistasync.technogymCulture
import gdn.stieglitz.lanistasync.ui.theme.LanistaSyncTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp", application = android.app.Application::class)
class ServicesTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun english() = Locale.setDefault(Locale.ENGLISH)

    private fun loginForm(source: SourceId) {
        compose.setContent { LanistaSyncTheme { LoginContent(source, LoginState.Idle) { _, _, _, _ -> } } }
        compose.onNodeWithText("Email").performTextInput("me@example.org")
        compose.onNodeWithText("Password").performTextInput("secret")
    }
    private val connect get() = compose.onNode(hasText("Connect") and hasClickAction())

    @Test
    fun `Technogym needs the consent to keep the password`() {
        loginForm(SourceId.TECHNOGYM)
        connect.assertIsNotEnabled()
        compose.onNode(hasText("Keep my password on this device") and isToggleable()).performClick()
        connect.assertIsEnabled()
    }

    @Test
    fun `Lanista does not ask to keep the password`() {
        loginForm(SourceId.LANISTA)
        compose.onNodeWithText("Keep my password on this device").assertDoesNotExist()
        connect.assertIsEnabled()
    }

    @Test
    fun `disconnecting keeps the data unless chosen otherwise`() {
        val calls = mutableListOf<Pair<SourceId, Boolean>>()
        compose.setContent {
            LanistaSyncTheme {
                ServiceDetail(SourceId.TECHNOGYM, ServiceUi(ServiceState.CONNECTED), ServiceActions(onDisconnect = { s, d -> calls += s to d })) {}
            }
        }
        val confirm = hasText("Disconnect") and hasClickAction() and hasAnyAncestor(isDialog())
        compose.onNode(hasText("Disconnect") and hasClickAction()).performClick()
        compose.onNode(hasText("Keep them")).assertIsSelected()
        compose.onNode(confirm).performClick()
        compose.onNode(hasText("Disconnect") and hasClickAction()).performClick()
        compose.onNode(hasText("Delete them too")).performClick()
        compose.onNode(confirm).performClick()
        assertEquals(listOf(SourceId.TECHNOGYM to false, SourceId.TECHNOGYM to true), calls)
    }

    @Test
    fun `the guide can be finished without any service and then starts no sync`() {
        val finished = mutableListOf<Boolean>()
        compose.setContent {
            LanistaSyncTheme {
                OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true,
                    SourceId.entries.associateWith { ServiceState.NOT_CONNECTED }, onConnect = {}, onGrantPermissions = {}, onFinish = { finished += it })
            }
        }
        for (label in listOf("Next", "Continue without", "Continue without", "Next", "Done")) {
            compose.onNode(hasText(label) and hasClickAction()).performClick()
            compose.waitForIdle()
        }
        assertEquals(listOf(false), finished)
    }

    @Test
    fun `a service that needs a new login opens its details, a new one the login`() {
        val logins = mutableListOf<SourceId>()
        compose.setContent {
            LanistaSyncTheme {
                SettingsContent(
                    SettingsUi(
                        mapOf(SourceId.LANISTA to ServiceUi(ServiceState.LOGIN_NEEDED), SourceId.TECHNOGYM to ServiceUi()),
                        30, HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true, running = false,
                        appearance = gdn.stieglitz.lanistasync.data.Appearance(), debugMode = false,
                        calories = CaloriesUi(false, granted = true, weight = WeightState.Unknown, cached = null), versionName = "1",
                    ),
                    SettingsActions(service = ServiceActions(onLogin = { logins += it })),
                )
            }
        }
        compose.onNodeWithText("Technogym").performClick()
        assertEquals(listOf(SourceId.TECHNOGYM), logins)
        compose.onNodeWithText("Lanista").performClick()
        compose.onNodeWithText("Log in again").performScrollTo().performClick()
        assertEquals(listOf(SourceId.TECHNOGYM, SourceId.LANISTA), logins)
    }

    @Test
    fun `every permission the app asks for is declared, and only the needed ones are asked for`() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val declared = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        val all = SourcePermissions.requested(SourceId.entries.toSet())
        assertTrue("missing in the manifest: ${all - declared}", declared.containsAll(all))
        assertEquals(setOf("WRITE_EXERCISE", "WRITE_DISTANCE", "WRITE_WEIGHT"),
            SourcePermissions.requested(setOf(SourceId.LANISTA)).map { it.substringAfterLast('.') }.toSet())
        assertTrue(SourcePermissions.requested(setOf(SourceId.TECHNOGYM)).none { "WEIGHT" in it || "READ" in it })
    }

    @Test
    fun `the guide still offers permissions when a service was connected after granting`() {
        var asked = 0
        compose.setContent {
            LanistaSyncTheme {
                OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true,
                    SourceId.entries.associateWith { ServiceState.CONNECTED }, onConnect = {}, onGrantPermissions = { asked++ },
                    onFinish = {}, initialPage = 3, permissionsMissing = true)
            }
        }
        compose.onNodeWithText("Grant permissions").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun `Technogym gets language and region without regional preferences`() {
        assertEquals("de-DE", technogymCulture(Locale.forLanguageTag("de-DE-u-fw-mon-mu-celsius")))
        assertEquals("en-US", technogymCulture(Locale.forLanguageTag("de")))
    }
}
