package gdn.stieglitz.lanistasync.ui.theme

import android.content.res.Configuration
import android.os.Build
import android.view.ContextThemeWrapper
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import gdn.stieglitz.lanistasync.data.ThemeMode

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/** Spacing scale (4 dp grid). Use these instead of ad hoc values. */
@Immutable
data class Spacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    /** Horizontal padding of a screen */
    val screen: Dp = 20.dp,
)

val LocalSpacing = staticCompositionLocalOf { Spacing() }

/** Shortcut: `MaterialTheme.spacing.lg` */
val MaterialTheme.spacing: Spacing
    @Composable get() = LocalSpacing.current

/**
 * App theme. By default the own brand palette; with [dynamicColor] on Android 12 and later
 * the colours of the wallpaper.
 */
@Composable
fun LanistaSyncTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val ctx = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkColors
        else -> LightColors
    }
    NightResources(dark) {
        CompositionLocalProvider(LocalSpacing provides Spacing()) {
            MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
        }
    }
}

/**
 * When the app theme differs from the system setting, resources from `-night` folders (the
 * night variants of the illustrations) must follow the app theme. This provides a context,
 * configuration and resources with the matching night bit.
 */
@Composable
private fun NightResources(dark: Boolean, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val config = LocalConfiguration.current
    val systemDark = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    if (dark == systemDark) {
        content()
        return
    }
    val overridden = remember(config, dark) {
        Configuration(config).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
    }
    val wrapped = remember(ctx, overridden) {
        ContextThemeWrapper(ctx, 0).apply { applyOverrideConfiguration(overridden) }
    }
    CompositionLocalProvider(
        LocalContext provides wrapped,
        LocalConfiguration provides overridden,
        LocalResources provides wrapped.resources,
        content = content,
    )
}
