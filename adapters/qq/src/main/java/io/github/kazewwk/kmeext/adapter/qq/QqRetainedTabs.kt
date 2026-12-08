package io.github.kazewwk.kmeext.adapter.qq

import android.view.View
import java.util.WeakHashMap

/** The QQ strip keeps its layout and listeners while the navigation skin owns its painting. */
internal object QqRetainedTabs {
    private val bars = WeakHashMap<View, Boolean>()

    fun retain(bar: View) { bars[bar] = true }

    fun release(bar: View) { bars.remove(bar) }

    fun isRetained(bar: View): Boolean = bars[bar] == true

    fun barOf(view: View): View? = view.parents().firstOrNull(::isRetained)

    fun visibleInsideBar(view: View, bar: View): Boolean =
        view.parents().takeWhile { it !== bar }.all { it.visibility == View.VISIBLE }

    fun click(target: View): Boolean {
        if (!target.isAttachedToWindow || !target.isEnabled || !target.hasOnClickListeners()) return false
        val bar = barOf(target)
        if (bar == null) return target.isShown && target.performClick()
        if (!visibleInsideBar(target, bar)) return false
        // QQ callbacks which consult their own geometry still find the original anchor.
        val opacity = bar.alpha
        bar.alpha = 0f
        bar.visibility = View.VISIBLE
        return try {
            target.performClick()
        } finally {
            if (isRetained(bar) && bar.visibility == View.VISIBLE) bar.visibility = View.INVISIBLE
            if (bar.alpha == 0f) bar.alpha = opacity
        }
    }
}
