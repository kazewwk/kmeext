package io.github.kazewwk.kmeext.engine

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import io.github.kazewwk.kmeext.render.PressScaleHelper
import io.github.kazewwk.kmeext.render.RippleFactory
import io.github.kazewwk.kmeext.render.TouchEffectLayer
import io.github.kazewwk.kmeext.theme.model.BurstTrigger
import io.github.kazewwk.kmeext.theme.model.TouchEffects as TouchSpec
import kotlin.math.abs

class TouchEffects internal constructor(
    private val root: View,
    private val layer: TouchEffectLayer?,
    private val spec: TouchSpec,
    private val mapper: SpecMapper,
    private val swipe: (Int) -> Unit,
) : AutoCloseable {
    private val bounds = android.graphics.Rect()
    private val origin = IntArray(2)
    private var press: PressScaleHelper? = null
    private var pressedView: View? = null
    private var ripple: android.graphics.drawable.Drawable? = null
    private var x = 0f
    private var y = 0f
    private var down = false
    private var moved = false

    fun dispatch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                reset()
                down = true
                moved = false
                x = event.rawX
                y = event.rawY
                val target = findClickable(root, x.toInt(), y.toInt()) ?: return
                pressedView = target
                spec.press?.let { press = PressScaleHelper(target, mapper.press(it)).also { helper -> helper.setPressed(true) } }
                spec.ripple?.colorList()?.let { colors ->
                    ripple = RippleFactory.create(colors).also {
                        it.setBounds(0, 0, target.width, target.height)
                        target.getLocationOnScreen(origin)
                        it.setHotspot(x - origin[0], y - origin[1])
                        target.overlay.add(it)
                        it.state = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (far(event)) { moved = true; releasePress() }
            }
            MotionEvent.ACTION_UP -> {
                if (!down) return
                val dx = event.rawX - x
                val dy = event.rawY - y
                if (abs(dx) > 5 * ViewConfiguration.get(root.context).scaledTouchSlop && abs(dx) > abs(dy)) {
                    swipe(if (dx > 0) -1 else 1)
                } else if (!moved && !far(event)) {
                    val duration = event.eventTime - event.downTime
                    val trigger = if (duration >= ViewConfiguration.getLongPressTimeout()) BurstTrigger.LONGPRESS else BurstTrigger.TAP
                    burst(trigger, event.rawX, event.rawY)
                }
                down = false
                releasePress()
            }
            MotionEvent.ACTION_CANCEL -> { down = false; releasePress() }
        }
    }

    fun burst(trigger: BurstTrigger, screenX: Float, screenY: Float) {
        if (spec.burst?.trigger != trigger || layer == null) return
        layer.getLocationOnScreen(origin)
        layer.burst(screenX - origin[0], screenY - origin[1])
    }

    private fun far(event: MotionEvent): Boolean {
        val slop = ViewConfiguration.get(root.context).scaledTouchSlop
        return abs(event.rawX - x) > slop || abs(event.rawY - y) > slop
    }

    private fun findClickable(view: View, x: Int, y: Int): View? {
        if (view is EngineLayer || !view.isShown) return null
        if (!view.getLocalVisibleRect(bounds)) return null
        view.getLocationOnScreen(origin)
        if (!bounds.contains(x - origin[0], y - origin[1])) return null
        if (view is ViewGroup) {
            for (i in view.childCount - 1 downTo 0) {
                findClickable(view.getChildAt(i), x, y)?.let { return it }
            }
        }
        return view.takeIf { it.isEnabled && (it.isClickable || it.isLongClickable) }
    }

    private fun releasePress() {
        val helper = press
        val target = pressedView
        val drawable = ripple
        helper?.setPressed(false)
        drawable?.state = intArrayOf(android.R.attr.state_enabled)
        if (target != null) target.postDelayed({ drawable?.let(target.overlay::remove) },
            (spec.press?.duration ?: 120).toLong().coerceAtLeast(120))
    }

    private fun reset() {
        press?.close()
        ripple?.let { pressedView?.overlay?.remove(it) }
        press = null
        ripple = null
        pressedView = null
    }

    override fun close() { reset(); layer?.clear() }
}
