package gdn.stieglitz.gymsync.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue

/**
 * Shared motion specs. Compose scales all durations with the system animation setting, so
 * with animations off these become instant.
 */
object Motion {
    const val SHORT = 200
    const val MEDIUM = 350
    const val LONG = 700

    /** Material "shared axis X": the new screen comes from the side of the tab that was tapped. */
    fun <S> sharedAxisX(forward: Boolean): AnimatedContentTransitionScope<S>.() -> ContentTransform = {
        val dir = if (forward) 1 else -1
        (slideInHorizontally(tween(MEDIUM, easing = FastOutSlowInEasing)) { dir * it / 6 } +
            fadeIn(tween(MEDIUM, delayMillis = 60, easing = LinearOutSlowInEasing))) togetherWith
            (slideOutHorizontally(tween(MEDIUM, easing = FastOutSlowInEasing)) { -dir * it / 6 } +
                fadeOut(tween(SHORT)))
    }

    /** Text or state that changes in place: new value slides up, old one slides out. */
    fun <S> swapUp(): AnimatedContentTransitionScope<S>.() -> ContentTransform = {
        (slideInVertically(tween(MEDIUM, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(MEDIUM))) togetherWith
            (slideOutVertically(tween(SHORT)) { -it / 2 } + fadeOut(tween(SHORT))) using
            SizeTransform(clip = false)
    }

    /** A graph that draws itself. */
    fun <T> reveal(): FiniteAnimationSpec<T> = tween(LONG, easing = FastOutSlowInEasing)

    /** Whole screens (login, app): a soft fade with a slight zoom in. */
    fun <S> screen(): AnimatedContentTransitionScope<S>.() -> ContentTransform = {
        (fadeIn(tween(LONG / 2)) + scaleIn(tween(LONG / 2, easing = FastOutSlowInEasing), initialScale = 0.96f)) togetherWith
            fadeOut(tween(SHORT))
    }
}

/**
 * Counts up from 0 to [target] the first time it is shown, then animates between values.
 * The flag is saveable; AppRoot keeps each tab's saveable state, so returning to a tab does
 * not count again.
 */
@Composable
fun animatedCount(target: Int, key: String): Int {
    var shown by rememberSaveable(key) { mutableStateOf(false) }
    val value by animateIntAsState(
        targetValue = if (shown) target else 0,
        animationSpec = tween(Motion.LONG, easing = FastOutSlowInEasing),
        label = key,
    )
    LaunchedEffect(Unit) { shown = true }
    return if (shown) value else 0
}

/** Same as [animatedCount] for decimals (tonnes, kilograms). */
@Composable
fun animatedAmount(target: Double, key: String): Double {
    var shown by rememberSaveable(key) { mutableStateOf(false) }
    val value by animateFloatAsState(
        targetValue = if (shown) target.toFloat() else 0f,
        animationSpec = tween(Motion.LONG, easing = FastOutSlowInEasing),
        label = key,
    )
    LaunchedEffect(Unit) { shown = true }
    // The float never equals the double exactly; once it has arrived, show the exact target
    return when {
        !shown -> 0.0
        value == target.toFloat() -> target
        else -> value.toDouble()
    }
}

/**
 * Scale for a card that shrinks slightly while pressed. Pass the same [interaction] to the
 * clickable and apply the value in a `graphicsLayer`, which reads it at draw time only.
 */
@Composable
fun rememberPressScale(interaction: MutableInteractionSource): State<Float> {
    val pressed by interaction.collectIsPressedAsState()
    return animateFloatAsState(if (pressed) 0.97f else 1f, spring(stiffness = 600f), label = "press")
}
