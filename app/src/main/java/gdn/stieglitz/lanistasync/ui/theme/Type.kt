package gdn.stieglitz.lanistasync.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import gdn.stieglitz.lanistasync.R

/** Manrope as a variable font (SIL OFL 1.1, see assets/licenses), one instance per weight in use. */
private fun manrope(weight: FontWeight) = Font(
    R.font.manrope,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val Manrope = FontFamily(
    manrope(FontWeight.Normal),
    manrope(FontWeight.Medium),
    manrope(FontWeight.SemiBold),
    manrope(FontWeight.Bold),
    manrope(FontWeight.ExtraBold),
)

private val base = Typography()

private fun TextStyle.brand(weight: FontWeight, tracking: Float? = null) =
    copy(fontFamily = Manrope, fontWeight = weight, letterSpacing = tracking?.em ?: letterSpacing)

/** Headlines bold and slightly tight, body text regular. */
val AppTypography = Typography(
    displayLarge = base.displayLarge.brand(FontWeight.ExtraBold, -0.02f),
    displayMedium = base.displayMedium.brand(FontWeight.ExtraBold, -0.02f),
    displaySmall = base.displaySmall.brand(FontWeight.Bold, -0.015f),
    headlineLarge = base.headlineLarge.brand(FontWeight.Bold, -0.01f),
    headlineMedium = base.headlineMedium.brand(FontWeight.Bold, -0.01f),
    headlineSmall = base.headlineSmall.brand(FontWeight.Bold),
    titleLarge = base.titleLarge.brand(FontWeight.Bold),
    titleMedium = base.titleMedium.brand(FontWeight.SemiBold),
    titleSmall = base.titleSmall.brand(FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.brand(FontWeight.Normal),
    bodyMedium = base.bodyMedium.brand(FontWeight.Normal),
    bodySmall = base.bodySmall.brand(FontWeight.Normal),
    labelLarge = base.labelLarge.brand(FontWeight.SemiBold),
    labelMedium = base.labelMedium.brand(FontWeight.SemiBold),
    labelSmall = base.labelSmall.brand(FontWeight.SemiBold),
)
