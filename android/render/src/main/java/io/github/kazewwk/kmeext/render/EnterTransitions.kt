package io.github.kazewwk.kmeext.render

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import androidx.annotation.RequiresApi

enum class TransitionKind { NONE, FADE, SLIDE, ZOOM, BLUR_REVEAL }
enum class TransitionCurve { EMPHASIZED, STANDARD, LINEAR }

data class TransitionSpec(
    val enter: TransitionKind = TransitionKind.FADE,
    val durationMs: Long = 280,
    val interpolator: TransitionCurve = TransitionCurve.EMPHASIZED,
)

object EnterTransitions {
    /** Returns an animator that restores baseline properties on either completion or cancellation. */
    fun play(view: View, spec: TransitionSpec): Animator? {
        if (spec.enter == TransitionKind.NONE || spec.durationMs <= 0) return null
        val alpha = view.alpha
        val x = view.scaleX
        val y = view.scaleY
        val translation = view.translationY
        val offset = 24f * view.resources.displayMetrics.density
        val blur = if (spec.enter == TransitionKind.BLUR_REVEAL && Build.VERSION.SDK_INT >= 31 && view.isHardwareAccelerated)
            Blur(view, 18f * view.resources.displayMetrics.density) else null
        view.alpha = 0f
        return ValueAnimator.ofFloat(0f, 1f).apply {
            duration = spec.durationMs
            interpolator = curve(spec.interpolator)
            addUpdateListener {
                val f = it.animatedFraction
                view.alpha = alpha * f
                when (spec.enter) {
                    TransitionKind.SLIDE -> view.translationY = translation + offset * (1f - f)
                    TransitionKind.ZOOM -> {
                        view.scaleX = x * (.92f + .08f * f)
                        view.scaleY = y * (.92f + .08f * f)
                    }
                    TransitionKind.BLUR_REVEAL -> blur?.show(f)
                    else -> Unit
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.alpha = alpha
                    if (spec.enter == TransitionKind.SLIDE) view.translationY = translation
                    if (spec.enter == TransitionKind.ZOOM) {
                        view.scaleX = x
                        view.scaleY = y
                    }
                    blur?.show(1f)
                }
            })
            start()
        }
    }

    private fun curve(choice: TransitionCurve): Interpolator = when (choice) {
        TransitionCurve.EMPHASIZED -> PathInterpolator(.2f, 0f, 0f, 1f)
        TransitionCurve.STANDARD -> PathInterpolator(.4f, 0f, .2f, 1f)
        TransitionCurve.LINEAR -> LinearInterpolator()
    }

    @RequiresApi(31)
    private class Blur(private val view: View, radius: Float) {
        private val effects = Array(16) {
            val step = radius * (1f - it / 16f)
            RenderEffect.createBlurEffect(step, step, Shader.TileMode.CLAMP)
        }
        private var current = -1
        fun show(fraction: Float) {
            val step = (fraction * effects.size).toInt().coerceIn(0, effects.size)
            if (current == step) return
            current = step
            view.setRenderEffect(effects.getOrNull(step))
        }
    }
}
