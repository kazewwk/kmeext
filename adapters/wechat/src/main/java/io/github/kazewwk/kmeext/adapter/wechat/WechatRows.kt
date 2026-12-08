package io.github.kazewwk.kmeext.adapter.wechat

import android.view.Gravity
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.engine.usesKmeerWechatLayout
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.GradientKind
import io.github.kazewwk.kmeext.theme.model.GradientStop
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.ParticlePreset
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlin.math.max
import kotlin.math.roundToInt

internal data class WechatRowSurface(val color: ThemeColor, val inset: Insets?)

internal fun wechatRowSurface(row: View, theme: ThemeView, geometry: ThemeView, secondary: Boolean): WechatRowSurface {
    val model = theme.model
    val item = model.components.listItem
    val kmeer = geometry.model.usesKmeerWechatLayout()
    val token = if (theme.dark) ThemeColor(theme.darkPanelColor(geometry))
        else model.color("surface") ?: model.color("background") ?: ThemeColor(0xfff6f4f1.toInt())
    val card = geometry.model.components.listItem?.card.takeUnless { kmeer }
    val declared = (item?.card?.background ?: item?.background).takeUnless { kmeer }?.forState(VisualState.NORMAL)
    val base = if (theme.dark) token else (declared as? Background.Color)?.color ?: token
    val accent = model.color("primary") ?: model.color("iconSelected")
        ?: (item?.tag?.background?.forState(VisualState.NORMAL) as? Background.Color)?.color
    val color = if (!theme.dark && accent != null && (kmeer || secondary)) {
        ThemeColor(ColorUtils.blendARGB(base.argb, accent.argb, .055f))
    } else base
    val parent = row.parent as? View
    val quietConversation = kmeer && parent != null &&
        (parent.isHostType(CONVERSATIONS) || parent.isHostType(CONVERSATIONS_RECYCLER))
    val alpha = when {
        secondary -> if (theme.dark) 204 else 202
        quietConversation -> if (theme.dark) 240 else 242
        else -> minOf(if (theme.dark) 207 else 199, color.alpha)
    }
    val inset = card?.inset?.let {
        if (geometry.model.effects.particles.any { effect -> effect.preset == ParticlePreset.SAKURA }) {
            it.copy(left = max(it.left, 16f), right = max(it.right, 16f))
        } else it
    } ?: if (card != null) Insets(16f, 4f, 16f, 4f) else null
    return WechatRowSurface(ThemeColor(color.argb and 0xffffff or (alpha shl 24)), inset.takeUnless { secondary })
}

internal fun WindowStylers.styleWechatRow(row: View, theme: ThemeView, geometry: ThemeView, secondary: Boolean = false): Int? {
    val kmeer = geometry.model.usesKmeerWechatLayout()
    val model = theme.model
    val item = model.components.listItem
    val (color, inset) = wechatRowSurface(row, theme, geometry, secondary)
    val fill = Background.Color(color)
    val pressed = item?.pressedColor?.normal ?: model.color("surfaceVariant")
    val background = if (pressed != null) Background.Stateful(StateValue(fill, Background.Color(pressed))) else fill

    if (secondary) {
        val density = row.resources.displayMetrics.density
        val radius = (row.background as? GradientDrawable)?.cornerRadius?.div(density) ?: 0f
        background(row, background, radius)
        return fill.color.argb
    }

    if (kmeer) {
        val rowFill = drawable(row, background) ?: return null
        val line = model.color("divider") ?: ThemeColor(if (theme.dark) 0x2affffff else 0x26000000)
        val divider = if (theme.dark) {
            object : ColorDrawable(line.argb) {
                override fun draw(canvas: Canvas) {
                    if (!row.continuesIntoWechatWallpaper()) super.draw(canvas)
                }
            }
        } else ColorDrawable(line.argb)
        val stacked = LayerDrawable(arrayOf(rowFill, divider)).apply {
            isAutoMirrored = true
            setLayerGravity(1, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            setLayerHeight(1, row.resources.displayMetrics.density.roundToInt().coerceAtLeast(1))
        }
        backgroundDrawable(row, stacked)
    } else {
        background(row, background, (geometry.model.tokens.radius["card"] ?: 16f).takeIf { inset != null } ?: 0f, inset)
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
    return fill.color.argb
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

/** Fade the group-gap underlay into the tab surface at the bottom of the viewport. */
internal fun wechatSecondaryListUnderlay(view: View, color: Int): Background {
    if (view.height <= 0) return Background.Color(ThemeColor(color))
    val edge = (14f * view.resources.displayMetrics.density / view.height).coerceAtMost(.25f)
    val ink = StateValue(ThemeColor(color))
    return Background.Gradient(GradientKind.LINEAR, 180f, listOf(
        GradientStop(ink, 0f),
        GradientStop(ink, 1f - edge),
        GradientStop(StateValue(ThemeColor(color and 0xffffff)), 1f),
    ))
}
