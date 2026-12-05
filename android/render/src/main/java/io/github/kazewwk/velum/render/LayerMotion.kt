package io.github.kazewwk.velum.render

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.OvershootInterpolator

internal class LayerMotion(private val view: View, private val changed: () -> Unit = {}) {
    private var started = false
    private var opacity: ValueAnimator? = null
    private var rise: ValueAnimator? = null

    fun show(timing: LayerTiming) {
        view.visibility = View.VISIBLE
        if (started) {
            fade(1f, timing.showMs)
            return
        }
        started = true
        if (timing.enter == LayerEnter.NONE) {
            view.alpha = 1f
            changed()
            return
        }
        view.alpha = 0f
        fade(1f, timing.enterDurationMs ?: if (timing.enter == LayerEnter.RISE) 999 else timing.showMs)
        if (timing.enter == LayerEnter.RISE) {
            val offset = 66f * view.resources.displayMetrics.density
            view.translationY = -offset
            view.scaleY = .96f
            rise = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = (timing.enterDurationMs ?: 888).coerceAtLeast(0)
                interpolator = OvershootInterpolator()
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

    private fun fade(to: Float, millis: Long) {
        opacity?.cancel()
        val from = view.alpha
        if (millis <= 0 || from == to) {
            view.alpha = to
            if (to == 0f) view.visibility = View.INVISIBLE
            changed()
            return
        }
        opacity = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = millis
            addUpdateListener {
                val fraction = it.animatedFraction
                view.alpha = from + (to - from) * fraction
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
