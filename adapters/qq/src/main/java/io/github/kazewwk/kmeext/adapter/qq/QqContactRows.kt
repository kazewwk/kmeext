// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Color
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState

internal enum class QqContactRowKind { HEADING, FRIEND, GROUP, INACTIVE }

internal fun View.qqInactiveGroupRow(): Boolean =
    idName() == "jzn" || tree().any { it.label() == "展示最近不活跃的群" }

internal fun ThemeView.qqContactCard(module: String?): Background? {
    val item = model.components.listItem ?: return null
    return when (module) {
        "usagi", "ocha", "breeze" -> item.card?.background ?: item.background
        "rrine" -> item.pinnedBackground
        else -> null
    }
}

internal fun QqRuntime.styleKmeerContactRow(
    row: View, kind: QqContactRowKind, theme: ThemeView, colors: QqRowColors, styler: WindowStylers,
) {
    val module = theme.model.layout["main"]?.kmeerModule ?: return
    val heading = kind == QqContactRowKind.HEADING
    val inactive = kind == QqContactRowKind.INACTIVE
    val entry = !heading && !inactive
    val card = theme.qqContactCard(module).takeIf { entry }
    // cmv/h93 pad the row by 15/30dp. LxrItem gives its own artwork another 15dp on the left.
    val inset = Insets(30f, 0f, 30f, 0f)
    val light = assets()?.snapshot?.light?.qqContactCard(module)?.forState(VisualState.NORMAL) as? Background.Image
    val tinted = if (theme.dark && entry && light != null) {
        val pigment = (card?.forState(VisualState.NORMAL) as? Background.Color)?.color
            ?: theme.model.color("surface") ?: ThemeColor(0xff2b2528.toInt())
        styler.qqTintedShape(row, light, pigment.argb)?.let { drawable ->
            io.github.kazewwk.kmeext.render.InsetCardDrawable(drawable, Rect(row.dp(30), 0, row.dp(30), 0))
        }
    } else null
    if (tinted != null) styler.backgroundDrawable(row, tinted)
    else styler.background(row, card ?: Background.None, insets = inset.takeIf { card != null })

    if (ctx.features.allows(io.github.kazewwk.kmeext.engine.Feature.LAYOUT)) {
        when (kind) {
            QqContactRowKind.HEADING -> qqContactGroupInset(row, 20f, styler)
            QqContactRowKind.INACTIVE -> row.tree().filterIsInstance<TextView>()
                .firstOrNull { it.label() == "展示最近不活跃的群" }?.let { centerInactiveLabel(it, styler) }
            else -> {
                qqContactRowHeight(row, 80f, styler)
                if (kind == QqContactRowKind.FRIEND && row.minimumHeight != row.dp(80)) {
                    val nativeMinHeight = row.minimumHeight
                    styler.onVisualRestore(row, "qq:contactMinHeight") {
                        if (it.minimumHeight == it.dp(80)) it.minimumHeight = nativeMinHeight
                    }
                    row.minimumHeight = row.dp(80)
                }
                contactPadding(row, 15, 30, styler)
                if (row is ViewGroup) {
                    if (kind == QqContactRowKind.FRIEND) moveFriendContents(row, styler)
                    else moveGroupAvatar(row, styler)
                }
            }
        }
    }

    val surface = if (theme.dark) {
        qqSurfaceColor(theme.model.color("surface")?.let { Background.Color(it) }, true)
    } else qqTitleSurfaceColor(row, card, false)
    val defaultInk = if (theme.dark) 0xfff3f1f6.toInt() else 0xff444444.toInt()
    val itemInk = theme.model.components.contacts?.itemTextColor ?: StateValue(ThemeColor(defaultInk))
    for (view in row.tree()) {
        val inactiveLabel = inactive && view.label() == "展示最近不活跃的群"
        val ink = if (inactiveLabel) {
            // Keep the source pink hue where it clears the text contrast target.
            val requested = 0xfff57882.toInt()
            val readable = if (theme.dark) 0xffffebf1.toInt()
                else if (qqReadableColor(requested, surface) == requested) requested else 0xff83253d.toInt()
            StateValue(ThemeColor(readable))
        } else itemInk
        when {
            view is TextView && inactiveLabel -> {
                val plate = ThemeColor(qqChromeTint(theme) or Color.BLACK)
                styler.background(view, Background.Color(plate), 14f)
                styler.qqReadableText(view, ink, plate.argb)
            }
            view is TextView -> styler.qqReadableText(view, ink, surface)
            view.isType(QqFinders.SINGLE_LINE) -> {
                val current = QqReflect.call(view, "getTextColor") as? android.content.res.ColorStateList ?: continue
                colors.override(view, -1, current, qqReadableStates(ink, current.defaultColor, surface)
                    .stateColors(current.defaultColor))
            }
        }
    }
}

private fun contactPadding(row: View, start: Int, end: Int, styler: WindowStylers) {
    val geometry = QqViewGeometry(row)
    styler.onVisualRestore(row, "qq:contactPadding") { geometry.restorePadding(it) }
    val rtl = row.layoutDirection == View.LAYOUT_DIRECTION_RTL
    geometry.padding(row, Rect(row.dp(if (rtl) end else start), row.paddingTop,
        row.dp(if (rtl) start else end), row.paddingBottom))
}

private fun moveFriendContents(row: ViewGroup, styler: WindowStylers) {
    for (i in 0 until row.childCount) {
        val child = row.getChildAt(i)
        val params = child.layoutParams as? FrameLayout.LayoutParams ?: continue
        val vertical = params.gravity and Gravity.VERTICAL_GRAVITY_MASK
        if (vertical == Gravity.CENTER_VERTICAL || vertical == Gravity.BOTTOM) continue
        val gravity = Gravity.getAbsoluteGravity(params.gravity, row.layoutDirection) and Gravity.HORIZONTAL_GRAVITY_MASK
        val start = params.leftMargin
        val top = params.topMargin
        val left = if (gravity == Gravity.RIGHT || gravity == Gravity.CENTER_HORIZONTAL) start else start + row.dp(20)
        val titleLane = child.idName() == "f99"
        val down = if (titleLane) top else top + row.dp(10)
        val padding = child.paddingTop
        styler.onVisualRestore(child, "qq:contactFriendMargins") {
            if (it.layoutParams === params) {
                params.leftMargin = start
                params.topMargin = top
                it.layoutParams = params
            }
            if (titleLane) it.setPadding(it.paddingLeft, padding, it.paddingRight, it.paddingBottom)
        }
        params.leftMargin = left
        params.topMargin = down
        if (titleLane) child.setPadding(child.paddingLeft, padding + row.dp(10), child.paddingRight, child.paddingBottom)
        child.layoutParams = params
    }
}

private fun moveGroupAvatar(row: ViewGroup, styler: WindowStylers) {
    val avatar = row.tree().firstOrNull { it.idName() == "d_n" }
        ?: row.tree().firstOrNull(View::isQqAvatarImage)?.parents()?.firstOrNull { it.parent === row }
        ?: return
    val params = avatar.layoutParams as? ViewGroup.MarginLayoutParams ?: return
    val left = params.leftMargin
    val originalGravity = (params as? FrameLayout.LayoutParams)?.gravity
    val originalRules = (params as? RelativeLayout.LayoutParams)?.rules?.clone()
    styler.onVisualRestore(avatar, "qq:contactGroupAvatar") {
        if (it.layoutParams === params) {
            params.leftMargin = left
            if (params is FrameLayout.LayoutParams && originalGravity != null) params.gravity = originalGravity
            if (params is RelativeLayout.LayoutParams) originalRules?.forEachIndexed { rule, value -> params.addRule(rule, value) }
            it.layoutParams = params
        }
    }
    params.leftMargin = row.dp(32)
    if (params is FrameLayout.LayoutParams) params.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
    if (params is RelativeLayout.LayoutParams) params.addRule(RelativeLayout.CENTER_VERTICAL)
    avatar.layoutParams = params
}

private fun centerInactiveLabel(label: TextView, styler: WindowStylers) {
    val params = label.layoutParams ?: return
    val height = params.height
    val gravity = label.gravity
    val geometry = QqViewGeometry(label)
    val originalGravity = (params as? FrameLayout.LayoutParams)?.gravity
    val originalRules = (params as? RelativeLayout.LayoutParams)?.rules?.clone()
    val left = (params as? ViewGroup.MarginLayoutParams)?.leftMargin
    styler.onVisualRestore(label, "qq:contactCenterInactive") {
        (it as TextView).gravity = gravity
        geometry.restorePadding(it)
        if (it.layoutParams === params) {
            params.height = height
            if (params is FrameLayout.LayoutParams && originalGravity != null) params.gravity = originalGravity
            if (params is RelativeLayout.LayoutParams) originalRules?.forEachIndexed { rule, value -> params.addRule(rule, value) }
            if (left != null && params is ViewGroup.MarginLayoutParams) params.leftMargin = left
            it.layoutParams = params
        }
    }
    label.gravity = Gravity.CENTER
    val extra = label.dp(6)
    val vertical = label.dp(3)
    geometry.padding(label, Rect(label.paddingLeft + extra, label.paddingTop + vertical,
        label.paddingRight + extra, label.paddingBottom + vertical))
    params.height = ViewGroup.LayoutParams.WRAP_CONTENT
    if (params is FrameLayout.LayoutParams) {
        params.gravity = Gravity.CENTER
        params.leftMargin = 0
    }
    if (params is RelativeLayout.LayoutParams) {
        params.removeRule(RelativeLayout.ALIGN_PARENT_LEFT)
        params.addRule(RelativeLayout.CENTER_IN_PARENT)
    }
    label.layoutParams = params
}
