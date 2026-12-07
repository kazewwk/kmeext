// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.velum.adapter.qq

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
import io.github.kazewwk.velum.engine.IconTarget
import io.github.kazewwk.velum.engine.WindowStylers
import io.github.kazewwk.velum.theme.model.DrawerPanelStyle
import io.github.kazewwk.velum.theme.model.SearchBarStyle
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
    "扫一扫", "扫码", "scan" -> "scan"
    "打卡", "签到", "check in" -> "checkIn"
    "已打卡", "已签到", "checked in" -> "checkedIn"
    "帮助", "帮助与反馈", "help" -> "help"
    "我的钱包", "qq钱包", "钱包", "wallet" -> "wallet"
    "我的群聊", "群聊", "groups" -> "groups"
    "我的收藏", "收藏", "favorites" -> "favorites"
    "我的文件", "文件", "files" -> "files"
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
        clear(view, key)
        drawable ?: return
        fun layout(host: View) {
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
        val listener = View.OnLayoutChangeListener { changed, _, _, _, _, _, _, _, _ -> layout(changed) }
        owned.getOrPut(view, ::mutableMapOf)[key] = Entry(drawable, listener)
        view.addOnLayoutChangeListener(listener)
        layout(view)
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

internal fun qqFloatingTabBar(layout: io.github.kazewwk.velum.theme.model.LayoutSpec?):
    io.github.kazewwk.velum.theme.model.FloatingTabBarSpec? =
    layout?.floatingTabBar ?: when (layout?.kmeerModule) {
        "amai" -> io.github.kazewwk.velum.theme.model.FloatingTabBarSpec(60f, 35f, 35f)
        "breeze" -> io.github.kazewwk.velum.theme.model.FloatingTabBarSpec(82f, 25f, 25f, 180f)
        else -> null
    }

internal fun placeQqTabBar(view: ViewGroup, spec: io.github.kazewwk.velum.theme.model.FloatingTabBarSpec,
                           stylers: WindowStylers) {
    val params = view.layoutParams ?: return
    val parent = view.parent as? View ?: return
    val density = view.resources.displayMetrics.density
    val width = params.width
    val height = params.height
    val originalX = view.translationX
    val originalY = view.translationY
    val location = IntArray(2)
    val side = (spec.side * density).roundToInt()
    val bottom = (spec.bottom * density).roundToInt()
    fun update() {
        if (parent.width <= side * 2 || view.layoutParams !== params) return
        val safeWidth = parent.width - side * 2
        val tapTargets = (48f * density * view.childCount).roundToInt()
        val exactWidth = spec.width?.let { maxOf((it * density).roundToInt(), tapTargets).coerceAtMost(safeWidth) } ?: safeWidth
        val exactHeight = (spec.height * density).roundToInt()
        if (params.width != exactWidth || params.height != exactHeight) {
            params.width = exactWidth
            params.height = exactHeight
            view.layoutParams = params
        }
        val left = if (spec.width == null) side else parent.width - side - exactWidth
        view.translationX = (left - view.left).toFloat()
        val decor = view.rootView
        val insets = decor.rootWindowInsets
        val nav = when {
            insets == null -> 0
            android.os.Build.VERSION.SDK_INT >= 30 -> insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            else -> {
                @Suppress("DEPRECATION")
                insets.stableInsetBottom
            }
        }
        decor.getLocationInWindow(location)
        val safeBottom = location[1] + decor.height - nav
        parent.getLocationInWindow(location)
        val parentBottom = location[1] + parent.height - parent.paddingBottom
        val target = minOf(safeBottom, parentBottom) - bottom
        view.translationY = (target - location[1] - view.top - exactHeight).coerceAtMost(0).toFloat()
    }
    val observer = view.viewTreeObserver
    val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener(::update)
    observer.addOnGlobalLayoutListener(listener)
    update()
    stylers.onVisualRestore(view, "qq:floatingTabBar") {
        val current = if (observer.isAlive) observer else view.viewTreeObserver
        current.removeOnGlobalLayoutListener(listener)
        view.translationX = originalX
        view.translationY = originalY
        if (view.layoutParams === params) {
            params.width = width
            params.height = height
            view.layoutParams = params
        }
    }
}
