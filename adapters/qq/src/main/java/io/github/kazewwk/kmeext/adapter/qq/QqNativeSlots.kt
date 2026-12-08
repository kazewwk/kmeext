// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.IconTarget
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.DrawerPanelStyle
import io.github.kazewwk.kmeext.theme.model.SearchBarStyle
import java.util.Locale
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal data class QqSearchParts(val left: View?, val center: View?, val right: View?)

internal fun qqSearchParts(search: ViewGroup): QqSearchParts {
    fun child(getter: String) = (QqReflect.call(search, getter) as? View)?.takeIf {
        it !== search && it.parents().any { parent -> parent === search }
    }
    val center = child("getInputBg") ?: child("getInputWidget") ?: search.tree().filterIsInstance<EditText>().firstOrNull()
    val left = child("getBackView")
    val cancel = child("getCancelView")
    val clear = child("getClearView")
    val right = cancel?.takeIf(View::isShown) ?: clear ?: cancel
    return QqSearchParts(left?.takeUnless { it === center }, center, right?.takeUnless { it === center || it === left })
}

internal fun WindowStylers.searchBar(search: ViewGroup, skin: SearchBarStyle) {
    val (left, center, right) = qqSearchParts(search)
    left?.let { background(it, skin.left) }
    center?.let { background(it, skin.center) }
    right?.let { background(it, skin.right) }
}

internal fun QqRuntime.qqSearchBarPatch(search: View, skin: SearchBarStyle): Drawable? {
    // Kmeer draws end caps around a repeatable center strip. QQ can expose just one background slot.
    val pieces = listOf(skin.left, skin.center, skin.right).map { part ->
        val layer = part as? Background.Image ?: return null
        val asset = layer.src.normal ?: return null
        image(search, asset)?.bitmap?.takeUnless { it.config == Bitmap.Config.HARDWARE } ?: return null
    }
    val (left, center, right) = pieces
    val width = left.width + center.width + right.width
    val height = center.height
    if (left.height != height || right.height != height) return null
    val patch = Bitmap.createBitmap(width + 2, height + 2, Bitmap.Config.ARGB_8888).apply {
        density = center.density
    }
    val canvas = Canvas(patch)
    var x = 1
    for (piece in pieces) {
        canvas.drawBitmap(piece, null, Rect(x, 1, x + piece.width, height + 1), null)
        x += piece.width
    }
    for (column in 1..width) {
        if (column in left.width + 1..left.width + center.width) patch.setPixel(column, 0, Color.BLACK)
        patch.setPixel(column, height + 1, Color.BLACK)
    }
    patch.setPixel(0, height / 2 + 1, Color.BLACK)
    for (row in 1..height) patch.setPixel(width + 1, row, Color.BLACK)
    return NinePatchFactory.createFitted(patch, uncompiled = true)
}

internal fun qqActionRow(view: View, root: View): View =
    view.parents().takeWhile { it !== root }.firstOrNull(View::isClickable) ?: view

internal fun qqTrailingArrow(row: View, leading: View?): ImageView? {
    val images = row.tree().filterIsInstance<ImageView>().toList()
    return images.firstOrNull { it !== leading && (it.idName()?.contains("arrow", true) == true ||
        it.label() in setOf("详情", "进入", "前往", "More")) }
        ?: images.lastOrNull()?.takeIf { it !== leading && images.size == 2 }
}

internal fun View.qqDrawerRole(): String? = when (label().lowercase(Locale.ROOT)) {
    "设置", "settings" -> "settings"
    "切换账号", "切换帐号", "账号切换", "账号管理" -> "account"
    "扫一扫", "扫码", "scan" -> "scan"
    "打卡", "签到", "check in" -> "checkIn"
    "已打卡", "已签到", "checked in" -> "checkedIn"
    "帮助", "帮助与反馈", "help" -> "help"
    "我的钱包", "qq钱包", "钱包", "wallet" -> "wallet"
    "我的群聊", "群聊", "发起群聊", "创建群聊", "建群", "groups" -> "groups"
    "我的收藏", "收藏", "消息收藏", "favorites" -> "favorites"
    "我的文件", "文件", "文件管理", "files" -> "files"
    "展开", "展开菜单", "expand" -> "expand"
    "刷新", "refresh" -> "refresh"
    else -> null
}

internal fun WindowStylers.drawerDetails(root: View, parts: QqDrawerParts, spec: DrawerPanelStyle,
                                        slots: QqSlotOverlays) {
    parts.profile?.let { card ->
        if (spec.profileCardTop != null || spec.profileCardBottom != null) {
            val base = drawable(card, spec.profileCard) ?: ColorDrawable(Color.TRANSPARENT)
            val top = drawable(card, spec.profileCardTop) ?: ColorDrawable(Color.TRANSPARENT)
            val bottom = drawable(card, spec.profileCardBottom) ?: ColorDrawable(Color.TRANSPARENT)
            backgroundDrawable(card, QqProfileBackdrop(base, top, bottom))
        }
    }
    val styledRows = mutableSetOf<View>()
    for (view in root.tree()) {
        val action = view.qqDrawerRole() ?: continue
        val styled = spec.actions[action] ?: spec.actions["checkIn"].takeIf { action == "checkedIn" } ?: continue
        val row = qqActionRow(view, root)
        if (styledRows.add(row)) background(row, styled.background)
        if (view is TextView) components.customText(view, styled.textColor, view.textColors) {
            label, colors -> (label as TextView).setTextColor(colors)
        }
    }
    for (group in parts.groups.dropLast(1)) {
        slots.bind(this, group, "drawer-divider", drawable(group, spec.menuDivider), QqSlotEdge.BOTTOM)
    }
    slots.bind(this, root, "drawer-start", drawable(root, spec.foregroundStart), QqSlotEdge.START)
    slots.bind(this, root, "drawer-end", drawable(root, spec.foregroundEnd), QqSlotEdge.END)
}

private class QqProfileBackdrop(base: Drawable, top: Drawable, bottom: Drawable) :
    LayerDrawable(arrayOf(base, top, bottom)) {
    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        getDrawable(1).setBounds(bounds.left, bounds.top, bounds.right, bounds.centerY())
        getDrawable(2).setBounds(bounds.left, bounds.centerY(), bounds.right, bounds.bottom)
    }
}

internal enum class QqSlotEdge { START, END, BOTTOM, TEXT_START }

/** On the bound view only. Removing/rebuilding its window also removes each overlay. */
internal class QqSlotOverlays {
    private data class Entry(val drawable: Drawable, val listener: View.OnLayoutChangeListener)
    private val owned = WeakHashMap<View, MutableMap<String, Entry>>()

    fun bind(stylers: WindowStylers, view: View, key: String, drawable: Drawable?, edge: QqSlotEdge) {
        bind(stylers, view, key, drawable) { host, art ->
            layoutEdge(host, art, edge)
        }
    }

    private fun layoutEdge(host: View, drawable: Drawable, edge: QqSlotEdge) {
        val width = host.width
        val height = host.height
        val density = host.resources.displayMetrics.density
        val rtl = host.layoutDirection == View.LAYOUT_DIRECTION_RTL
        when (edge) {
            QqSlotEdge.START, QqSlotEdge.END -> {
                val intrinsic = if (drawable.intrinsicHeight > 0 && drawable.intrinsicWidth > 0) {
                    (height * drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight).roundToInt()
                } else width / 2
                val size = intrinsic.coerceIn(0, width)
                val left = if ((edge == QqSlotEdge.START) != rtl) 0 else width - size
                drawable.setBounds(left, 0, left + size, height)
            }
            QqSlotEdge.BOTTOM -> {
                val size = drawable.intrinsicHeight.takeIf { it > 0 } ?: density.roundToInt().coerceAtLeast(1)
                drawable.setBounds(0, (height - size).coerceAtLeast(0), width, height)
            }
            QqSlotEdge.TEXT_START -> {
                val size = (2f * density).roundToInt().coerceIn(0, width)
                val left = if (rtl) width - size else 0
                drawable.setBounds(left, 0, left + size, height)
            }
        }
    }

    fun bind(stylers: WindowStylers, view: View, key: String, drawable: Drawable?, position: (View, Drawable) -> Unit) {
        clear(view, key)
        drawable ?: return
        val listener = View.OnLayoutChangeListener { changed, _, _, _, _, _, _, _, _ -> position(changed, drawable) }
        owned.getOrPut(view, ::mutableMapOf)[key] = Entry(drawable, listener)
        view.addOnLayoutChangeListener(listener)
        position(view, drawable)
        view.overlay.add(drawable)
        stylers.onVisualRestore(view, "qq:$key") { clear(it, key) }
    }

    private fun clear(view: View, key: String) {
        val entries = owned[view] ?: return
        val entry = entries.remove(key) ?: return
        view.overlay.remove(entry.drawable)
        view.removeOnLayoutChangeListener(entry.listener)
        if (entries.isEmpty()) owned.remove(view)
    }
}

internal fun qqDrawerArrowTargets(root: ViewGroup, leading: List<IconTarget>): List<IconTarget> = buildList {
    for (label in root.tree().filterIsInstance<TextView>()) {
        val role = label.qqDrawerRole()?.takeIf { it in setOf("help", "wallet", "groups", "favorites", "files") } ?: continue
        val row = qqActionRow(label, root) as? ViewGroup ?: label.parent as? ViewGroup ?: continue
        val icon = leading.firstOrNull { it.key == "drawer.$role" && it.view.parents().any { view -> view === row } }?.view
        qqTrailingArrow(row, icon)?.icon("drawer.${role}Arrow")?.let(::add)
    }
}

internal fun qqContactRowHeight(row: View, heightDp: Float, stylers: WindowStylers) {
    val params = row.layoutParams ?: return
    val height = (heightDp * row.resources.displayMetrics.density).roundToInt()
    if (params.height == height) return
    val original = params.height
    stylers.onVisualRestore(row, "qq:contactRowHeight") {
        if (it.layoutParams === params && params.height == height) {
            params.height = original
            it.layoutParams = params
        }
    }
    params.height = height
    row.layoutParams = params
}

internal fun qqMoveTitleMenu(title: ViewGroup, right: Boolean, stylers: WindowStylers) {
    val button = title.tree().firstOrNull { view ->
        view !== title && view.isClickable && view.label().lowercase(Locale.ROOT) in
            setOf("添加", "添加好友", "更多功能", "add")
    } ?: return
    val branch = button.parents().firstOrNull { it.parent === title } ?: return
    if (branch.width <= 0 || title.width <= branch.width * 2) return
    val original = branch.translationX
    val gap = if (right) title.paddingRight else title.paddingLeft
    val anchor = if (right) title.width - gap - branch.width else gap
    val translation = (anchor - branch.left).toFloat()
    if (translation == original) return
    stylers.onVisualRestore(branch, "qq:titleMenu") {
        if (it.translationX == translation) it.translationX = original
    }
    branch.translationX = translation
}

internal fun qqContactGroupInset(row: View, inset: Float, stylers: WindowStylers) {
    val density = row.resources.displayMetrics.density
    val sides = (inset * density).roundToInt()
    val geometry = QqViewGeometry(row)
    stylers.onVisualRestore(row, "qq:contactGroupInset") { geometry.restorePadding(it) }
    geometry.padding(row, Rect(sides, row.paddingTop, sides, row.paddingBottom))
}
