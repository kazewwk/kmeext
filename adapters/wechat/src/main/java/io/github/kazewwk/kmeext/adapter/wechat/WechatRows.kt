package io.github.kazewwk.kmeext.adapter.wechat

import android.view.Gravity
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.usesKmeerWechatLayout
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.GradientStop
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.ParticlePreset
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlin.math.max
import kotlin.math.roundToInt

internal fun WindowStylers.styleWechatRow(row: View, theme: ThemeView, geometry: ThemeView) {
    val model = theme.model
    val item = model.components.listItem
    val kmeer = geometry.model.usesKmeerWechatLayout()
    val token = model.color("surface") ?: model.color("background")
        ?: ThemeColor(if (theme.dark) 0xff20252e.toInt() else 0xfff6f4f1.toInt())
    val card = geometry.model.components.listItem?.card.takeUnless { kmeer }
    val declared = (item?.card?.background ?: item?.background).takeUnless { kmeer }?.forState(VisualState.NORMAL)
    val color = (declared as? Background.Color)?.color ?: token
    val alpha = if (theme.dark) 207 else 199
    val fill = Background.Color(ThemeColor(color.argb and 0xffffff or (minOf(alpha, color.alpha) shl 24)))
    val fadeEnd = kmeer && row.endsWechatList()
    val base: Background = if (fadeEnd) Background.Gradient(angle = 180f, stops = listOf(
        GradientStop(StateValue(fill.color), 0f),
        GradientStop(StateValue(fill.color), .78f),
        GradientStop(StateValue(ThemeColor(fill.color.argb and 0xffffff)), 1f),
    )) else fill
    val pressed = item?.pressedColor?.normal ?: model.color("surfaceVariant")
    val background = if (pressed != null) Background.Stateful(StateValue(base, Background.Color(pressed))) else base

    val inset = card?.inset?.let {
        if (geometry.model.effects.particles.any { effect -> effect.preset == ParticlePreset.SAKURA }) {
            it.copy(left = max(it.left, 16f), right = max(it.right, 16f))
        } else it
    } ?: if (card != null) Insets(16f, 4f, 16f, 4f) else null
    if (kmeer && !fadeEnd) {
        val rowFill = drawable(row, background) ?: return
        val line = model.color("divider") ?: ThemeColor(if (theme.dark) 0x2affffff else 0x26000000)
        val stacked = LayerDrawable(arrayOf(rowFill, ColorDrawable(line.argb))).apply {
            isAutoMirrored = true
            setLayerGravity(1, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            setLayerHeight(1, row.resources.displayMetrics.density.roundToInt().coerceAtLeast(1))
        }
        backgroundDrawable(row, stacked)
    } else {
        background(row, background, (geometry.model.tokens.radius["card"] ?: 16f).takeIf { card != null } ?: 0f, inset)
        if (inset != null) {
            val density = row.resources.displayMetrics.density
            val start = row.paddingStart
            val end = row.paddingEnd
            val top = row.paddingTop
            val bottom = row.paddingBottom
            val relative = row.isPaddingRelative
            val left = row.paddingLeft
            val right = row.paddingRight
            onVisualRestore(row, "wechatCardContentInset") { view ->
                if (relative) view.setPaddingRelative(start, top, end, bottom)
                else view.setPadding(left, top, right, bottom)
            }
            row.setPadding(left + (inset.left * density).roundToInt(), top,
                right + (inset.right * density).roundToInt(), bottom)
        }
    }

    if (row is ViewGroup) for (index in 0 until row.childCount) {
        val child = row.getChildAt(index)
        val height = child.height.takeIf { it > 0 } ?: child.layoutParams?.height ?: 0
        val measuredRule = row.width > 0 && child.javaClass == View::class.java && child.background != null &&
            child.width >= row.width / 2 && height in 1..(2 * row.resources.displayMetrics.density).roundToInt()
        val namedRule = child.entryName() in setOf("divider", "divider_line", "list_divider", "conversation_divider")
        if (child.visibility == View.VISIBLE && !child.isClickable && (measuredRule || namedRule)) {
            onVisualRestore(child, "wechatDivider") { if (it.visibility == View.INVISIBLE) it.visibility = View.VISIBLE }
            child.visibility = View.INVISIBLE
        }
    }
}

private fun View.endsWechatList(): Boolean {
    val list = parent as? ViewGroup ?: return false
    if (list.getChildAt(list.childCount - 1) !== this || bottom >= list.height - list.paddingBottom) return false
    if (list is ListView) return list.getPositionForView(this) == list.count - 1
    // A visible gap after the last laid-out conversation row indicates the end of the list.
    return list.isHostType(CONVERSATIONS) || list.isHostType(CONVERSATIONS_RECYCLER)
}

internal fun WindowStylers.hideWechatListDivider(list: ViewGroup) {
    if (list !is ListView || list.divider == null && list.dividerHeight == 0) return
    val divider = list.divider
    val height = list.dividerHeight
    onVisualRestore(list, "wechatListDivider") {
        list.divider = divider
        list.dividerHeight = height
    }
    list.divider = null
    list.dividerHeight = 0
}
