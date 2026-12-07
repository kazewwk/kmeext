package io.github.kazewwk.kmeext.render

import android.content.res.ColorStateList
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import io.github.kazewwk.kmeext.render.asset.AssetRef

// Framework state IDs used by View.getDrawableState(). These require no resource lookup.
internal const val STATE_ENABLED = 16842910
internal const val STATE_PRESSED = 16842919
internal const val STATE_SELECTED = 16842913
internal const val STATE_FOCUSED = android.R.attr.state_focused
internal const val STATE_WINDOW_FOCUSED = android.R.attr.state_window_focused

data class VisualStates<T>(
    val normal: T,
    val pressed: T? = null,
    val selected: T? = null,
    val disabled: T? = null,
    val focused: T? = null,
    val windowFocused: T? = null,
    val enabledFocused: T? = null,
)

sealed interface StateVisual {
    data class Color(val color: Int) : StateVisual
    data class Image(val asset: AssetRef) : StateVisual
}

object StateDrawableFactory {
    private val disabled = intArrayOf(-STATE_ENABLED)
    private val pressed = intArrayOf(STATE_PRESSED)
    private val selected = intArrayOf(STATE_SELECTED)
    private val enabledFocused = intArrayOf(STATE_ENABLED, STATE_FOCUSED)
    private val focused = intArrayOf(STATE_FOCUSED)
    private val windowFocused = intArrayOf(STATE_WINDOW_FOCUSED)
    private val normal = intArrayOf()

    fun colors(states: VisualStates<Int>): ColorStateList {
        val keys = ArrayList<IntArray>(7)
        val values = ArrayList<Int>(7)
        visit(states) { key, value -> keys.add(key); values.add(value) }
        return ColorStateList(keys.toTypedArray(), values.toIntArray())
    }

    /** Uses the View's original default when a theme supplies only state overrides. */
    fun textColors(states: VisualStates<Int?>, fallback: ColorStateList): ColorStateList {
        val keys = ArrayList<IntArray>(7)
        val values = ArrayList<Int>(7)
        visit(states) { key, color -> if (color != null) { keys.add(key); values.add(color) } }
        if (keys.isEmpty()) return fallback
        if (states.normal == null) {
            keys.add(normal)
            values.add(fallback.defaultColor)
        }
        return ColorStateList(keys.toTypedArray(), values.toIntArray())
    }

    fun drawables(states: VisualStates<Drawable>): StateListDrawable = StateListDrawable().also { result ->
        visit(states, result::addState)
    }

    fun visuals(states: VisualStates<StateVisual>, assets: RenderAssets): StateListDrawable? {
        fun drawable(spec: StateVisual?): Drawable? = when (spec) {
            is StateVisual.Color -> ColorDrawable(spec.color)
            is StateVisual.Image -> assets.bitmap(spec.asset)?.let { BitmapDrawable(null, it) }
            null -> null
        }
        val base = drawable(states.normal) ?: return null
        return drawables(VisualStates(base, drawable(states.pressed), drawable(states.selected), drawable(states.disabled),
            drawable(states.focused), drawable(states.windowFocused), drawable(states.enabledFocused)))
    }

    private inline fun <T> visit(states: VisualStates<T>, add: (IntArray, T) -> Unit) {
        states.disabled?.let { add(disabled, it) }
        states.pressed?.let { add(pressed, it) }
        states.selected?.let { add(selected, it) }
        states.enabledFocused?.let { add(enabledFocused, it) }
        states.focused?.let { add(focused, it) }
        states.windowFocused?.let { add(windowFocused, it) }
        add(normal, states.normal)
    }
}
