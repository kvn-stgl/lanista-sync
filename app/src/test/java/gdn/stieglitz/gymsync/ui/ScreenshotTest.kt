package gdn.stieglitz.gymsync.ui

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
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.DuplicateChoice
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.ThemeMode
import gdn.stieglitz.gymsync.sync.HealthConnectGateway
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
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
// Plain Application: GymSyncApp would schedule WorkManager, which screenshots do not need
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
                GymSyncTheme(mode = mode) {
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
        OverviewContent(overview(ready = false).copy(report = null, ledger = gdn.stieglitz.gymsync.data.Ledger()), OverviewActions())
    }

    @Test
    @Config(qualifiers = "+de")
    fun overviewGerman() {
        Locale.setDefault(Locale.GERMAN)
        shot("overview_de") { OverviewContent(overview(), OverviewActions()) }
    }

    @Test
    fun login() = shot("login") { LoginContent(SourceId.LANISTA, LoginState.Idle) { _, _, _, _ -> } }

    @Test
    fun loginTechnogym() = shot("login_technogym", ThemeMode.DARK) { LoginContent(SourceId.TECHNOGYM, LoginState.Error(AuthExpiredException("x"))) { _, _, _, _ -> } }

    private fun onboarding(page: Int, granted: Boolean = false, vararg connected: SourceId) = @Composable {
        OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, granted,
            SourceId.entries.associateWith { if (it in connected) ServiceState.CONNECTED else ServiceState.NOT_CONNECTED },
            onConnect = {}, onGrantPermissions = {}, onFinish = {}, initialPage = page)
    }

    @Test
    fun onboardingWelcome() = shot("onboarding_1", content = onboarding(0))

    @Test
    fun onboardingHealthConnect() = shot("onboarding_4", content = onboarding(3, false, SourceId.TECHNOGYM))

    @Test
    fun onboardingReady() = shot("onboarding_5", ThemeMode.DARK, content = onboarding(4, true, *SourceId.entries.toTypedArray()))

    @Test
    fun onboardingServiceConnected() = shot("onboarding_2", content = onboarding(1, false, SourceId.LANISTA))

    @Test
    @Config(qualifiers = "+de")
    fun onboardingServiceOpen() = shot("onboarding_3", content = onboarding(2))

    @Test
    fun onboardingNothingConnected() = shot("onboarding_5_none", content = onboarding(4))

    @Test
    fun overviewNoService() = shot("overview_no_service") {
        OverviewContent(overview().copy(report = null, ledger = gdn.stieglitz.gymsync.data.Ledger(),
            services = SourceId.entries.associateWith { ServiceState.NOT_CONNECTED }), OverviewActions())
    }

    @Test
    fun overviewLoginNeeded() = shot("overview_login_needed") {
        OverviewContent(overview().copy(services = mapOf(SourceId.LANISTA to ServiceState.CONNECTED, SourceId.TECHNOGYM to ServiceState.LOGIN_NEEDED)), OverviewActions())
    }

    @Test
    fun serviceDetail() = shot("service_detail") {
        ServiceDetail(SourceId.TECHNOGYM, ServiceUi(ServiceState.CONNECTED, SourceReport(SourceId.TECHNOGYM, SyncOutcome.SUCCESS, SampleData.report.counts),
            SampleData.report.finishedAtEpochMs, permissionsMissing = true), ServiceActions()) {}
    }

    private fun settings(debug: Boolean = false, calories: Boolean = false) = SettingsUi(
        services = SampleData.services,
        windowDays = 30,
        availability = HealthConnectGateway.Availability.AVAILABLE,
        permissionsOk = true,
        running = false,
        appearance = gdn.stieglitz.gymsync.data.Appearance(),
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
        TrainingsContent(SampleData.ledger, debugMode = false)
    }

    /** A Lanista training that is also in Technogym */
    private val lanista = SampleData.day(2, LedgerStatus.DUPLICATE)
    private val duplicate = DuplicateUi(lanista.id, SourceId.TECHNOGYM, SourceId.LANISTA, DuplicateChoice.PREFERRED)

    @Test
    fun dayDuplicate() = shot("day_duplicate") { DayDetail(lanista, debugMode = false, duplicate) }

    @Test
    @Config(qualifiers = "+de")
    fun dayDuplicateDisconnected() = shot("day_duplicate_de_dark", ThemeMode.DARK) { DayDetail(lanista, debugMode = false, duplicate.copy(otherAvailable = false)) }

    @Test
    fun trainingsEmpty() = shot("trainings_empty", ThemeMode.DARK) {
        TrainingsContent(gdn.stieglitz.gymsync.data.Ledger(), debugMode = false)
    }

    @Test
    fun trainingsBothServices() = shot("trainings_both") { TrainingsContent(SampleData.bothLedger, debugMode = false) }

    @Test
    @Config(qualifiers = "+de")
    fun trainingsEndurance() {
        Locale.setDefault(Locale.GERMAN)
        shot("trainings_endurance_de_dark", ThemeMode.DARK) { TrainingsContent(SampleData.bothLedger, debugMode = false, initialFilter = WorkoutKind.ENDURANCE) }
    }

    @Test
    fun dayTechnogym() = shot("day_technogym") { DayDetail(SampleData.technogym(0, strength = true), debugMode = false) }

    @Test
    @Config(qualifiers = "+de-h1300dp") // tall enough for the opened Health Connect part
    fun dayTechnogymStored() {
        Locale.setDefault(Locale.GERMAN)
        shot("day_technogym_stored_de_dark", ThemeMode.DARK) { DayDetail(SampleData.technogym(0, strength = true), debugMode = false, showStored = true) }
    }

    @Test
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    fun preview() = shot("preview") {
        // On the background of the sheet it is shown in
        Surface(color = androidx.compose.material3.BottomSheetDefaults.ContainerColor) { PreviewContent(PreviewState.Ready(gdn.stieglitz.gymsync.data.Ledger(
            listOf(SampleData.technogym(0, true, LedgerStatus.PREVIEW), SampleData.day(2, LedgerStatus.PREVIEW)).associateBy { it.id }, SampleData.ledger.weights), 7), debugMode = false, onRun = {}, onClear = {}) }
    }

    @Test
    fun overviewBothServices() = shot("overview_both") {
        val counts = SampleData.report.counts
        OverviewContent(overview().copy(
            ledger = SampleData.bothLedger, services = SourceId.entries.associateWith { ServiceState.CONNECTED },
            report = SampleData.report.copy(ok = false, outcome = SyncOutcome.NETWORK_ERROR, sources = listOf(
                SourceReport(SourceId.LANISTA, SyncOutcome.SUCCESS, counts?.copy(daysDeleted = 1, daysSkipped = 2)),
                SourceReport(SourceId.TECHNOGYM, SyncOutcome.NETWORK_ERROR, detail = "timeout"))),
        ), OverviewActions())
    }

    @Test
    @Config(qualifiers = "+de")
    fun overviewOldApp() {
        Locale.setDefault(Locale.GERMAN)
        shot("overview_old_app_de") { OverviewContent(overview().copy(oldApp = true), OverviewActions()) }
    }

    @Test
    fun onboardingOldApp() = shot("onboarding_5_old_app", ThemeMode.DARK) {
        OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true,
            services = SourceId.entries.associateWith { ServiceState.CONNECTED },
            onConnect = {}, onGrantPermissions = {}, onFinish = {}, initialPage = 4, oldApp = true)
    }
}
