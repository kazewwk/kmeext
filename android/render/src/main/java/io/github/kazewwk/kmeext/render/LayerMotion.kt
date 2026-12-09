package io.github.kazewwk.kmeext.render

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.AnticipateOvershootInterpolator

internal class LayerMotion(private val view: View, private val changed: () -> Unit = {}) {
    private var started = false
    private var opacity: ValueAnimator? = null
    private var rise: ValueAnimator? = null

    /** [instant] skips the entrance and re-show fades, for a page swap inside one window. */
    fun show(timing: LayerTiming, instant: Boolean = false) {
        view.visibility = View.VISIBLE
        if (started) {
            if (instant) {
                rise?.cancel()
                view.translationY = 0f
                view.scaleY = 1f
            }
            fade(1f, if (instant) 0L else timing.showMs)
            return
        }
        started = true
        if (instant || timing.enter == LayerEnter.NONE || !ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            changed()
            return
        }
        view.alpha = 0f
        val curve = if (timing.enter == LayerEnter.RISE) AnticipateOvershootInterpolator() else null
        fade(1f, timing.enterDurationMs ?: if (curve != null) 999 else timing.showMs, curve)
        if (curve != null) {
            val offset = 66f * view.resources.displayMetrics.density
            view.translationY = -offset
            view.scaleY = .96f
            rise = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = (timing.enterDurationMs ?: 888).coerceAtLeast(0)
                interpolator = curve
                addUpdateListener {
                    val fraction = it.animatedFraction
                    view.translationY = -offset * (1f - fraction)
                    view.scaleY = .96f + .04f * fraction
                    changed()
                }
                start()
            }
        }
    }

    fun hide(timing: LayerTiming) {
        rise?.cancel()
        view.translationY = 0f
        view.scaleY = 1f
        fade(0f, timing.hideMs)
    }

    private fun fade(to: Float, millis: Long, curve: TimeInterpolator? = null) {
        opacity?.cancel()
        val from = view.alpha
        if (millis <= 0 || from == to || !ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = to
            if (to == 0f) view.visibility = View.INVISIBLE
            changed()
            return
        }
        opacity = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = millis
            if (curve != null) interpolator = curve
            addUpdateListener {
                val fraction = it.animatedFraction
                view.alpha = (from + (to - from) * fraction).coerceIn(0f, 1f)
                if (fraction == 1f && to == 0f) view.visibility = View.INVISIBLE
                changed()
            }
            start()
        }
    }

    fun stop() {
        rise?.cancel()
        opacity?.cancel()
        view.translationY = 0f
        view.scaleY = 1f
    }
}
