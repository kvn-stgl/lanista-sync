package gdn.stieglitz.lanistasync.store

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.data.Appearance
import gdn.stieglitz.lanistasync.data.ThemeMode
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.ui.CaloriesUi
import gdn.stieglitz.lanistasync.ui.DayDetail
import gdn.stieglitz.lanistasync.ui.LocalStillIllustrations
import gdn.stieglitz.lanistasync.data.ServiceState
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.data.SourceReport
import gdn.stieglitz.lanistasync.data.SyncOutcome
import gdn.stieglitz.lanistasync.ui.OnboardingContent
import gdn.stieglitz.lanistasync.ui.OverviewActions
import gdn.stieglitz.lanistasync.ui.OverviewContent
import gdn.stieglitz.lanistasync.ui.SampleData
import gdn.stieglitz.lanistasync.ui.SettingsActions
import gdn.stieglitz.lanistasync.ui.SettingsContent
import gdn.stieglitz.lanistasync.ui.SettingsUi
import gdn.stieglitz.lanistasync.ui.TrainingsContent
import gdn.stieglitz.lanistasync.ui.WeightState
import gdn.stieglitz.lanistasync.ui.theme.Brand
import gdn.stieglitz.lanistasync.ui.theme.LanistaSyncTheme
import java.util.Locale
import java.util.TimeZone
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The graphics of the Google Play listing, rendered from the real screens with [SampleData].
 * `./gradlew recordRoborazziDebug` writes them to `src/main/play/`, where Gradle Play Publisher
 * picks them up; the verify run in CI fails when a screen changed and they are out of date.
 * `scripts/site-images.sh` turns them into the images of the website.
 *
 * Sizes follow Play's rules: icon 512 x 512, feature graphic 1024 x 500, phone screenshots
 * 1080 x 1920 (9:16). Qualifiers set the window to exactly that many pixels.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Plain Application: LanistaSyncApp would schedule WorkManager
@Config(sdk = [36], qualifiers = "w360dp-h640dp-xxhdpi", application = android.app.Application::class)
class StoreListingTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun fixedEnvironment() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        Locale.setDefault(Locale.ENGLISH)
    }

    // ---- Icon and feature graphic --------------------------------------------------------

    @Test
    @Config(qualifiers = "w512dp-h512dp-mdpi")
    fun icon() {
        compose.setContent {
            // The launcher icon on a full square; Play rounds the corners itself
            Box(Modifier.fillMaxSize().background(Brand.TealDeep)) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().scale(1.3f))
            }
        }
        LOCALES.forEach { capture("listings/$it/graphics/icon/icon.png") }
    }

    @Test
    @Config(qualifiers = "w1024dp-h500dp-mdpi")
    fun feature_graphic_de() = featureGraphic("de-DE", "Lanista und Technogym nach Health Connect", "Automatisch, nachvollziehbar, ohne Werbung.")

    @Test
    @Config(qualifiers = "w1024dp-h500dp-mdpi")
    fun feature_graphic_en() = featureGraphic("en-US", "Lanista and Technogym to Health Connect", "Automatic, transparent, no ads.")

    private fun featureGraphic(locale: String, headline: String, tagline: String) {
        compose.setContent {
            LanistaSyncTheme(mode = ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(backdrop)) {
                    Glow()
                    Row(Modifier.fillMaxSize().padding(start = 64.dp, end = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.14f))) {
                                    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().scale(1.4f))
                                }
                                Text("Gym Sync", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(headline, color = Color.White, fontSize = 38.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold)
                            Text(tagline, color = Color.White.copy(alpha = 0.8f), fontSize = 22.sp, lineHeight = 28.sp)
                        }
                        // The illustration on a light card, as in the app
                        Box(Modifier.size(420.dp, 300.dp).clip(RoundedCornerShape(40.dp)).background(Color.White.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
                            Image(painterResource(R.drawable.ill_connect), null, Modifier.size(420.dp, 280.dp))
                        }
                    }
                }
            }
        }
        capture("listings/$locale/graphics/feature-graphic/feature.png")
    }

    // ---- Phone screenshots ---------------------------------------------------------------

    @Test
    @Config(qualifiers = "+de")
    fun screenshots_de() {
        Locale.setDefault(Locale.GERMAN)
        screenshots("de-DE", CAPTIONS_DE)
    }

    @Test
    fun screenshots_en() = screenshots("en-US", CAPTIONS_EN)

    private fun screenshots(locale: String, captions: List<String>) {
        // Both services, without a duplicate: what most people with both will see
        val day = SampleData.technogym(0, strength = true)
        val lanista = SampleData.ledger.days.filterValues { it.day != day.day }
        val ledger = SampleData.ledger.copy(days = lanista + listOf(day, SampleData.technogym(3)).associateBy { it.id })
        val connected = SourceId.entries.associateWith { ServiceState.CONNECTED }
        val report = SampleData.report.copy(sources = SourceId.entries.map { SourceReport(it, SyncOutcome.SUCCESS, SampleData.report.counts) })
        val screens: List<@Composable () -> Unit> = listOf(
            { OverviewContent(SampleData.overview().copy(ledger = ledger, services = connected, report = report), OverviewActions()) },
            { TrainingsContent(ledger, debugMode = false) },
            { DayDetail(day, debugMode = false) },
            { OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = false, services = connected,
                onConnect = {}, onGrantPermissions = {}, onFinish = {}, initialPage = 3) },
            { SettingsContent(settings, SettingsActions()) },
        )
        // One setContent per test is allowed; the screens take turns in it
        var current by mutableIntStateOf(0)
        compose.setContent { key(current) { Framed(captions[current]) { screens[current]() } } }
        screens.indices.forEach { i ->
            current = i
            compose.waitForIdle()
            capture("listings/$locale/graphics/phone-screenshots/${i + 1}.png")
        }
    }

    private val settings = SettingsUi(
        services = SampleData.services.mapValues { SampleData.services.getValue(SourceId.LANISTA) },
        windowDays = 30,
        availability = HealthConnectGateway.Availability.AVAILABLE,
        permissionsOk = true,
        running = false,
        appearance = Appearance(),
        debugMode = false,
        calories = CaloriesUi(false, granted = true, weight = WeightState.Found(SampleData.weight), cached = null),
        versionName = "1.0.0",
        dynamicColorSupported = true,
    )

    // ---- Layout --------------------------------------------------------------------------

    /** A caption above a phone showing [screen] at a real phone size (360 x 640 dp). */
    @Composable
    private fun Framed(caption: String, screen: @Composable () -> Unit) {
        CompositionLocalProvider(LocalStillIllustrations provides true) {
            LanistaSyncTheme(mode = ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(backdrop)) {
                    Glow()
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(150.dp).padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                            Text(caption, color = Color.White, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        }
                        val shape = RoundedCornerShape(28.dp)
                        Box(
                            Modifier
                                .size(PHONE_WIDTH, PHONE_HEIGHT)
                                .shadow(24.dp, shape)
                                .clip(shape)
                                .background(MaterialTheme.colorScheme.surface)
                                .border(6.dp, Brand.TealDeep, shape),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            // The screen at full phone size, scaled into the frame
                            Box(
                                Modifier
                                    .wrapContentSize(Alignment.TopCenter, unbounded = true)
                                    .requiredSize(SCREEN_WIDTH, SCREEN_HEIGHT)
                                    .graphicsLayer {
                                        scaleX = SCALE
                                        scaleY = SCALE
                                        transformOrigin = TransformOrigin(0.5f, 0f)
                                        translationY = 18.dp.toPx()
                                    },
                            ) { Surface(Modifier.fillMaxSize()) { Box(Modifier.padding(top = 16.dp)) { screen() } } }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun BoxScope.Glow() {
        Box(
            Modifier.matchParentSize().background(
                Brush.radialGradient(listOf(Brand.Amber.copy(alpha = 0.22f), Color.Transparent), Offset(900f, 120f), 700f),
            ),
        )
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(path: String) {
        compose.onRoot().captureRoboImage(
            filePath = "src/main/play/$path",
            roborazziOptions = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)),
        )
    }

    private companion object {
        val backdrop = Brush.linearGradient(listOf(Brand.TealDeep, Brand.Teal), Offset.Zero, Offset(1200f, 2000f))
        val LOCALES = listOf("de-DE", "en-US")

        val SCREEN_WIDTH = 360.dp
        val SCREEN_HEIGHT = 640.dp
        const val SCALE = 0.74f
        val PHONE_WIDTH = SCREEN_WIDTH * SCALE + 12.dp
        val PHONE_HEIGHT = 640.dp - 150.dp + 40.dp

        val CAPTIONS_DE = listOf(
            "Dein Training im Blick",
            "Jedes Training in Health Connect",
            "Übungen, Sätze und Messwerte im Detail",
            "Einmal verbinden, dann läuft es von selbst",
            "Einstellungen, die man versteht",
        )
        val CAPTIONS_EN = listOf(
            "Your training at a glance",
            "Every training in Health Connect",
            "Exercises, sets and measurements in detail",
            "Connect once, then it runs by itself",
            "Settings that make sense",
        )
    }
}
