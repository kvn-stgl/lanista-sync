package gdn.stieglitz.lanistasync.ui

import android.animation.ValueAnimator
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.painterResource
import gdn.stieglitz.lanistasync.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.viewinterop.AndroidView

/**
 * When true, [AnimatedIllustration] draws the finished still picture instead of animating.
 * Screenshot tests set it: Robolectric does not run the drawable's animators.
 */
val LocalStillIllustrations = staticCompositionLocalOf { false }

/** The still drawable behind each animation, i.e. its finished state. */
@DrawableRes
private fun stillOf(@DrawableRes avd: Int): Int = when (avd) {
    R.drawable.avd_connect -> R.drawable.ill_connect
    R.drawable.avd_success -> R.drawable.ill_success
    R.drawable.avd_error -> R.drawable.ill_error
    R.drawable.avd_empty -> R.drawable.ill_empty
    R.drawable.avd_health -> R.drawable.ill_health
    R.drawable.avd_splash -> R.drawable.ic_launcher_foreground
    else -> avd
}

/**
 * Plays one of the generated animated vector drawables (tools/gen_anim.py), decorative.
 *
 * Uses the platform [AnimatedVectorDrawable], which honours the system animation scale: with
 * animations turned off it shows the finished picture and does not loop. [playKey] restarts a
 * one-shot animation when it changes (e.g. a new sync result).
 */
@Composable
fun AnimatedIllustration(
    @DrawableRes avd: Int,
    modifier: Modifier = Modifier,
    loop: Boolean = false,
    pauseMs: Long = 700,
    aspectRatio: Float = 3f / 2f,
    playKey: Any? = null,
) {
    if (LocalStillIllustrations.current) {
        Image(painterResource(stillOf(avd)), contentDescription = null, modifier = modifier.aspectRatio(aspectRatio))
        return
    }
    val ctx = LocalContext.current
    // LocalResources follows configuration changes (and the app's night override)
    val res = LocalResources.current
    // A fresh drawable per resource and key, so a restart begins at the first frame
    val drawable = remember(res, avd, playKey) { res.getDrawable(avd, ctx.theme)?.mutate() as? AnimatedVectorDrawable }
    val holder = remember { arrayOfNulls<View>(1) }

    AndroidView(
        factory = { c ->
            ImageView(c).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                holder[0] = this
            }
        },
        update = { view -> if (view.drawable !== drawable) view.setImageDrawable(drawable) },
        modifier = modifier.aspectRatio(aspectRatio),
    )

    DisposableEffect(drawable, loop) {
        val avdOrNull = drawable ?: return@DisposableEffect onDispose { }
        val restart = Runnable { avdOrNull.start() }
        val callback = object : Animatable2.AnimationCallback() {
            override fun onAnimationEnd(d: Drawable?) {
                // Without animations the end fires at once; do not spin in that case
                if (loop && ValueAnimator.areAnimatorsEnabled()) holder[0]?.postDelayed(restart, pauseMs)
            }
        }
        avdOrNull.registerAnimationCallback(callback)
        avdOrNull.start()
        onDispose {
            holder[0]?.removeCallbacks(restart)
            avdOrNull.unregisterAnimationCallback(callback)
            avdOrNull.stop()
        }
    }
}
