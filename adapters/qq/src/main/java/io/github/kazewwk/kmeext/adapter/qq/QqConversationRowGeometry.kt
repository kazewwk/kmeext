// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class QqConversationRowGeometry {
    private class Layout(view: View, val params: ViewGroup.LayoutParams) {
        val width = params.width
        val height = params.height
        val margins = (params as? ViewGroup.MarginLayoutParams)?.let {
            intArrayOf(if (it.isMarginRelative) it.marginStart else it.leftMargin, it.topMargin,
                if (it.isMarginRelative) it.marginEnd else it.rightMargin, it.bottomMargin, if (it.isMarginRelative) 1 else 0)
        }
        val gravity = (params as? FrameLayout.LayoutParams)?.gravity
        val rules = (params as? RelativeLayout.LayoutParams)?.rules?.clone()
        val outline = view.outlineProvider
        val clip = view.clipToOutline
        val visibility = view.visibility
        var hidesView = false
        val padding = intArrayOf(view.paddingStart, view.paddingTop, view.paddingEnd, view.paddingBottom)
        var setsPadding = false
        val textSize = (view as? TextView)?.textSize
        val textGravity = (view as? TextView)?.gravity
        var setsTextGravity = false
    }

    private val originals = WeakHashMap<View, Layout>()

    fun apply(
        row: View, card: View, module: String, avatar: ImageView?, title: TextView?, content: TextView?, time: TextView?,
        rowInset: Int = 0,
    ) {
        if (rowInset != 0) remember(row)?.let { state ->
            updatePadding(row, state, rowInset, state.padding[1], rowInset, state.padding[3])
        }
        val rowHeight = row.dp(80)
        change(row) { params ->
            val changed = params.height != rowHeight
            params.height = rowHeight
            changed
        }
        if (avatar != null) {
            val slot = avatar.parents().firstOrNull { it.javaClass.simpleName.endsWith("RecentAvatarViewWrapper") } ?: avatar
            // The fill binding can arrive after the first attach callback. Use the
            // content lane in both passes so the swipe root never receives a second inset.
            val contentLane = (card as? ViewGroup)?.takeIf { it !== row && slot.parents().any { parent -> parent === it } }
                ?: slot.parent as? ViewGroup
            if (rowInset == 0 && contentLane != null && contentLane !== row) {
                val inset = row.dp(if (module == "breeze") 15 else 18)
                val state = remember(contentLane)
                if (state != null && (contentLane.paddingStart != inset || contentLane.paddingEnd != inset)) {
                    state.setsPadding = true
                    contentLane.setPaddingRelative(inset, contentLane.paddingTop, inset, contentLane.paddingBottom)
                }
            }
            val edge = avatar.dp(52)
            change(slot) { params ->
                var changed = params.width != edge || params.height != edge
                params.width = edge
                params.height = edge
                if (params is ViewGroup.MarginLayoutParams) {
                    changed = changed || params.marginStart != slot.dp(20) || params.marginEnd != slot.dp(10)
                    params.marginStart = slot.dp(20)
                    params.marginEnd = slot.dp(10)
                }
                if (params is FrameLayout.LayoutParams) {
                    val align = Gravity.START or Gravity.CENTER_VERTICAL
                    changed = changed || params.gravity != align || params.topMargin != 0 || params.bottomMargin != 0
                    params.gravity = align
                    params.topMargin = 0
                    params.bottomMargin = 0
                }
                if (params is RelativeLayout.LayoutParams) {
                    changed = changed || params.getRule(RelativeLayout.CENTER_VERTICAL) == 0
                    params.addRule(RelativeLayout.CENTER_VERTICAL)
                    params.removeRule(RelativeLayout.ALIGN_PARENT_TOP)
                    params.removeRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                }
                changed
            }
            change(avatar) { params ->
                val changed = params.width != edge || params.height != edge
                params.width = edge
                params.height = edge
                changed
            }
            avatar.outlineProvider = circle
            avatar.clipToOutline = true
        }
        text(title, qqHomeTitleSp(module), 12, avatar)
        text(content, 15f, 40, avatar)
        text(time, qqHomeTimeSp(module), 12, avatar, trailing = true)
        if (time != null && time.parent === avatar?.parent) alignClock(time, module)
    }

    private fun text(label: TextView?, sp: Float, top: Int, avatar: ImageView?, trailing: Boolean = false) {
        label ?: return
        change(label) { params ->
            // The inline lanes of simple row layouts share the avatar's parent.
            if (params !is FrameLayout.LayoutParams || label.parent !== avatar?.parent) return@change false
            val left = if (trailing) params.marginStart else label.dp(82)
            val inset = label.dp(top)
            val height = label.dp(28)
            val end = if (trailing) label.dp(15) else params.marginEnd
            val changed = params.topMargin != inset || params.height != height ||
                params.marginStart != left || params.marginEnd != end
            params.marginStart = left
            params.marginEnd = end
            params.topMargin = inset
            params.height = height
            changed
        }
        val px = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp,
            label.resources.displayMetrics)
        if (label.textSize != px) label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px)
    }

    private fun alignClock(view: TextView, module: String) {
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
        val original = remember(view) ?: return
        val flan = module == "scarlet"
        change(view) {
            val gravity = Gravity.TOP or Gravity.END
            val end = view.dp(if (flan) 14 else 15)
            val width = ViewGroup.LayoutParams.WRAP_CONTENT
            val changed = params.gravity != gravity || params.marginEnd != end || params.width != width
            params.gravity = gravity
            params.marginEnd = end
            params.width = width
            changed
        }
        val gravity = if (flan) Gravity.CENTER else Gravity.BOTTOM or Gravity.END
        if (view.gravity != gravity) {
            original.setsTextGravity = true
            view.gravity = gravity
        }
        if (!flan) updatePadding(view, original, view.dp(5), 0, view.dp(5), view.dp(4))
    }

    fun prependIcon(view: View, width: Int) {
        val original = remember(view) ?: return
        updatePadding(view, original, original.padding[0] + width, original.padding[1],
            original.padding[2], original.padding[3])
    }

    fun timeCapsule(view: TextView, marker: Int) {
        val original = remember(view) ?: return
        updatePadding(view, original, view.dp(12) + marker, view.dp(2), view.dp(12), view.dp(2))
        change(view) { params ->
            if (params.width == ViewGroup.LayoutParams.WRAP_CONTENT) return@change false
            params.width = ViewGroup.LayoutParams.WRAP_CONTENT
            true
        }
    }

    private fun updatePadding(view: View, original: Layout, start: Int, top: Int, end: Int, bottom: Int) {
        if (view.paddingStart == start && view.paddingTop == top && view.paddingEnd == end && view.paddingBottom == bottom) return
        original.setsPadding = true
        view.setPaddingRelative(start, top, end, bottom)
    }

    fun wasVisible(view: View): Boolean = originals[view]?.visibility == View.VISIBLE

    fun hide(tag: View) {
        remember(tag)?.hidesView = true
        tag.visibility = View.GONE
    }

    fun reserveSummary(summary: View, end: Int) = change(summary) { params ->
        if (params !is ViewGroup.MarginLayoutParams || !summary.isShown || params.width > 0) return@change false
        val margin = maxOf(params.marginEnd, end)
        if (params.marginEnd == margin) return@change false
        params.marginEnd = margin
        true
    }

    fun moveTrailingBadge(badge: View, clockEnd: Int): Int {
        val params = badge.layoutParams as? ViewGroup.MarginLayoutParams ?: return clockEnd
        change(badge) {
            val end = maxOf(params.marginEnd, clockEnd)
            if (params.marginEnd == end) return@change false
            params.marginEnd = end
            true
        }
        val badgeWidth = params.width.takeIf { it > 0 } ?: badge.measuredWidth
        return params.marginEnd + badgeWidth
    }

    private fun remember(view: View): Layout? {
        val params = view.layoutParams ?: return null
        return originals[view]?.takeIf { it.params === params }
            ?: Layout(view, params).also { originals[view] = it }
    }

    private fun change(view: View, block: (ViewGroup.LayoutParams) -> Boolean) {
        val state = remember(view) ?: return
        if (block(state.params)) view.layoutParams = state.params
    }

    fun restore(view: View) {
        val original = originals.remove(view) ?: return
        val params = view.layoutParams
        if (params === original.params) {
            params.width = original.width
            params.height = original.height
            if (params is ViewGroup.MarginLayoutParams) original.margins?.let { margins ->
                params.setMargins(margins[0], margins[1], margins[2], margins[3])
                params.marginStart = if (margins[4] == 1) margins[0] else Int.MIN_VALUE
                params.marginEnd = if (margins[4] == 1) margins[2] else Int.MIN_VALUE
            }
            if (params is FrameLayout.LayoutParams && original.gravity != null) params.gravity = original.gravity
            if (params is RelativeLayout.LayoutParams) original.rules?.forEachIndexed { rule, value -> params.addRule(rule, value) }
            view.layoutParams = params
        }
        if (view.outlineProvider === circle) {
            view.outlineProvider = original.outline
            view.clipToOutline = original.clip
        }
        if (original.hidesView && view.visibility == View.GONE) view.visibility = original.visibility
        if (original.setsPadding) {
            val padding = original.padding
            view.setPaddingRelative(padding[0], padding[1], padding[2], padding[3])
        }
        if (view is TextView) {
            if (original.setsTextGravity && original.textGravity != null) view.gravity = original.textGravity
            if (original.textSize != null && view.textSize != original.textSize) {
                view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, original.textSize)
            }
        }
    }

    fun restore(activity: Activity) = originals.keys.toList().filter { it.context.activity() === activity }.forEach(::restore)

    private companion object {
        val circle = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(0, 0, view.width, view.height)
            }
        }
    }
}

internal fun View.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

internal fun qqHomeTitleSp(module: String?) = if (module == "rrine") 17.5f else 17f

internal fun qqHomeTimeSp(module: String?) = when (module) {
    "scarlet" -> 11f
    "breeze" -> 15f
    else -> 13f
}
