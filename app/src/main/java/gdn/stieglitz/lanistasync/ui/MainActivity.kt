package gdn.stieglitz.lanistasync.ui

import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import gdn.stieglitz.lanistasync.R
import android.graphics.Color
import android.animation.ValueAnimator
import android.os.Bundle
import android.view.animation.AccelerateInterpolator
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import gdn.stieglitz.lanistasync.data.ThemeMode
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.ui.theme.LanistaSyncTheme

private const val SPLASH_EXIT_MS = 300L

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Stay on the splash until the theme and the login state are known: no flash of the
        // wrong theme or of the login screen for a logged-in user
        splash.setKeepOnScreenCondition { vm.appearance.value == null || vm.loggedIn.value == null || vm.onboardingDone.value == null }
        splash.setOnExitAnimationListener { provider ->
            // Let the icon animation finish first; data usually loads within a few ms.
            // Start time is epoch ms on Android 12+, 0 below (no icon animation there).
            val start = provider.iconAnimationStartMillis
            val remaining = if (start == 0L || !ValueAnimator.areAnimatorsEnabled()) 0L
            else (start + provider.iconAnimationDurationMillis - System.currentTimeMillis()).coerceIn(0L, 1000L)
            // The icon view can be missing (splash styles without icon); then only the fade runs
            runCatching { provider.iconView }.getOrNull()?.animate()
                ?.scaleX(1.25f)?.scaleY(1.25f)?.setStartDelay(remaining)?.setDuration(SPLASH_EXIT_MS)?.start()
            provider.view.animate().alpha(0f).setStartDelay(remaining).setDuration(SPLASH_EXIT_MS)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction { provider.remove() }
                .start()
        }
        enableEdgeToEdge()
        setContent {
            val appearance = vm.appearance.collectAsStateWithLifecycle().value ?: return@setContent
            val dark = when (appearance.mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // System bar icons follow the app theme, not only the system setting
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                )
            }
            LanistaSyncTheme(mode = appearance.mode, dynamicColor = appearance.dynamicColor) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    val loggedIn = vm.loggedIn.collectAsStateWithLifecycle().value
                    val onboardingDone = vm.onboardingDone.collectAsStateWithLifecycle().value
                    val root = when {
                        loggedIn == null || onboardingDone == null -> Root.LOADING
                        !loggedIn -> Root.LOGIN
                        // Only the stored flag decides (users with data at start count as done, see MainViewModel)
                        !onboardingDone -> Root.ONBOARDING
                        else -> Root.APP
                    }
                    AnimatedContent(root, transitionSpec = Motion.screen(), label = "root") {
                        when (it) {
                            Root.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            Root.LOGIN -> LoginScreen(vm)
                            Root.ONBOARDING -> OnboardingScreen(vm)
                            Root.APP -> AppRoot(vm)
                        }
                    }
                }
            }
        }
    }
}

private enum class Root { LOADING, LOGIN, ONBOARDING, APP }

enum class Tab(@StringRes val title: Int, val icon: ImageVector) {
    OVERVIEW(R.string.tab_overview, Icons.Filled.Home),
    TRAININGS(R.string.tab_trainings, Icons.Filled.DateRange),
    SETTINGS(R.string.tab_settings, Icons.Filled.Settings),
    DEBUG(R.string.tab_debug, Icons.Filled.Build),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(vm: MainViewModel) {
    val debugMode by vm.debugMode.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.OVERVIEW) }
    LaunchedEffect(debugMode) { if (!debugMode && tab == Tab.DEBUG) tab = Tab.SETTINGS }
    val tabs = Tab.entries.filter { it != Tab.DEBUG || debugMode }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val saveableState = rememberSaveableStateHolder()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(if (tab == Tab.OVERVIEW) R.string.app_name else tab.title)) },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(stringResource(t.title)) },
                    )
                }
            }
        },
    ) { inner ->
        AnimatedContent(tab, transitionSpec = { Motion.sharedAxisX<Tab>(targetState.ordinal > initialState.ordinal)(this) }, label = "tab",
            modifier = Modifier.padding(inner)) { t ->
            // Keeps each tab's saveable state (scroll position, shown flags) across switches
            saveableState.SaveableStateProvider(t) {
                when (t) {
                    Tab.OVERVIEW -> OverviewScreen(vm, openTrainings = { tab = Tab.TRAININGS })
                    Tab.TRAININGS -> TrainingsScreen(vm)
                    Tab.SETTINGS -> SettingsScreen(vm)
                    Tab.DEBUG -> DebugScreen(vm)
                }
            }
        }
    }
}
