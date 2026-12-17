package gdn.stieglitz.lanistasync.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import gdn.stieglitz.lanistasync.data.ThemeMode
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.ui.theme.LanistaSyncTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import java.util.TimeZone

/**
 * Screenshots of the screens with [SampleData], in light and dark.
 *
 *   ./gradlew recordRoborazziDebug   # update the reference images in src/test/screenshots
 *   ./gradlew verifyRoborazziDebug   # compare (CI)
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Plain Application: LanistaSyncApp would schedule WorkManager, which screenshots do not need
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun fixedEnvironment() {
        // Dates and "12 minutes ago" must not depend on the machine running the test
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        Locale.setDefault(Locale.ENGLISH)
    }

    private fun shot(name: String, mode: ThemeMode = ThemeMode.LIGHT, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalStillIllustrations provides true) {
                LanistaSyncTheme(mode = mode) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() }
                }
            }
        }
        compose.waitForIdle()
        // References are recorded on macOS and verified on Linux in CI; anti-aliasing differs a
        // little between the two, so a change below 1 % of the pixels is not a failure.
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/$name.png",
            roborazziOptions = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)),
        )
    }

    private fun overview(running: Boolean = false, ready: Boolean = true) = SampleData.overview(running, ready)

    @Test
    fun overviewLight() = shot("overview_light") { OverviewContent(overview(), OverviewActions()) }

    @Test
    fun overviewDark() = shot("overview_dark", ThemeMode.DARK) { OverviewContent(overview(), OverviewActions()) }

    @Test
    fun overviewSetup() = shot("overview_setup") {
        OverviewContent(overview(ready = false).copy(report = null, ledger = gdn.stieglitz.lanistasync.data.Ledger()), OverviewActions())
    }

    @Test
    @Config(qualifiers = "+de")
    fun overviewGerman() {
        Locale.setDefault(Locale.GERMAN)
        shot("overview_de") { OverviewContent(overview(), OverviewActions()) }
    }

    @Test
    fun login() = shot("login") { LoginContent(LoginState.Idle) { _, _, _ -> } }

    @Test
    fun loginDark() = shot("login_dark", ThemeMode.DARK) { LoginContent(LoginState.Idle) { _, _, _ -> } }

    private fun onboarding(page: Int, granted: Boolean = false) = @Composable {
        OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, granted, {}, {}, initialPage = page)
    }

    @Test
    fun onboardingWelcome() = shot("onboarding_1", content = onboarding(0))

    @Test
    fun onboardingHealthConnect() = shot("onboarding_2", content = onboarding(1))

    @Test
    fun onboardingReady() = shot("onboarding_3", ThemeMode.DARK, content = onboarding(2, granted = true))

    private fun settings(debug: Boolean = false, calories: Boolean = false) = SettingsUi(
        windowDays = 30,
        availability = HealthConnectGateway.Availability.AVAILABLE,
        permissionsOk = true,
        running = false,
        appearance = gdn.stieglitz.lanistasync.data.Appearance(),
        debugMode = debug,
        calories = CaloriesUi(calories, granted = true, weight = WeightState.Found(SampleData.weight), cached = null),
        versionName = "1.0.0",
        dynamicColorSupported = true,
    )

    @Test
    fun settingsLight() = shot("settings") { SettingsContent(settings(), SettingsActions()) }

    @Test
    @Config(qualifiers = "+h1500dp") // tall enough for the whole list, down to the developer section
    fun settingsDark() = shot("settings_dark", ThemeMode.DARK) { SettingsContent(settings(debug = true), SettingsActions()) }

    @Test
    @Config(qualifiers = "+de")
    fun settingsGerman() {
        Locale.setDefault(Locale.GERMAN)
        shot("settings_de") { SettingsContent(settings(calories = true), SettingsActions()) }
    }

    @Test
    fun trainings() = shot("trainings") {
        TrainingsContent(SampleData.ledger, PreviewState.None, debugMode = false, onRunPreview = {}, onClearPreview = {})
    }

    @Test
    fun trainingsEmpty() = shot("trainings_empty", ThemeMode.DARK) {
        TrainingsContent(gdn.stieglitz.lanistasync.data.Ledger(), PreviewState.None, debugMode = false, onRunPreview = {}, onClearPreview = {})
    }
}
