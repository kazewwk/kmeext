// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.DrawerPanelStyle
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlin.math.roundToInt

internal fun ThemeView.qqKmeerDrawerSurface(): SurfaceStyle {
    val surface = model.surface("drawer")
    if (model.layout["drawer"]?.kmeerModule == null && model.layout["main"]?.kmeerModule == null) return surface
    val wallpaper = surface.background ?: return surface
    if (wallpaper == Background.None) return surface
    val fill = ThemeColor(if (dark) qqChromeTint(this) else Color.WHITE)
    val underlay = Background.Color(fill)
    val stack = wallpaper as? Background.Layers
    return surface.copy(background = if (stack != null) stack.copy(layers = listOf(underlay) + stack.layers)
        else Background.Layers(listOf(underlay, wallpaper)))
}

internal class QqKmeerDrawer(private val runtime: QqRuntime) {
    fun style(
        styler: WindowStylers, root: ViewGroup, scroll: ViewGroup?, menu: ViewGroup?,
        parts: QqDrawerParts, theme: ThemeView, module: String, preset: Int,
    ) {
        val skin = theme.model.components.drawerPanel ?: DrawerPanelStyle()
        val labels = root.tree().filterIsInstance<TextView>().filter { it.isShown && it.text.isNotBlank() }.toList()
        val surface = theme.model.surface("drawer").background
        val plain = if (theme.dark) qqChromeTint(theme) else Color.WHITE
        val base = if (surface == null || surface == Background.None) plain
            else runtime.qqTitleSurfaceColor(root, surface, theme.dark)
        val ink = skin.menuTextColor ?: StateValue(ThemeColor(0xff444444.toInt()))
        val local = mutableMapOf<View, Int>()

        if (surface == null || surface == Background.None) styler.backgroundDrawable(root, ColorDrawable(plain))
        if (scroll !== menu) scroll?.let { styler.backgroundDrawable(it, ColorDrawable(Color.TRANSPARENT)) }
        if (module == "hana") {
            menu?.let { body ->
                val first = parts.profile?.takeIf { it.parent === body } ?: parts.groups.firstOrNull()
                anchorHanaPanel(styler, scroll, body, first)
                val panel = hanaPanel(styler, root, scroll, first, skin.lowerPanelBackground) ?: body
                local[body] = plate(styler, panel, skin.lowerPanelBackground, theme, base, startAt = first)
            }
            styleHanaGroups(styler, root, menu, parts, labels, skin, theme, local, base)
            parts.profile?.let { profile ->
                val panelBase = menu?.let(local::get) ?: base
                local[profile] = if (preset == 1) {
                    plate(styler, profile, skin.profileCard ?: color(hanaMenuColors[0]), theme, panelBase, 30f, 30)
                } else panelBase
            }
        } else if (module == "scarlet") {
            parts.profile?.let { profile ->
                local[profile] = plate(styler, profile, skin.profileCard, theme, base)
            }
            styleFlanCheckIn(styler, root, labels, preset)
        } else {
            parts.groups.forEachIndexed { index, group ->
                val fill = skin.menuBackgrounds.getOrNull(index) ?: skin.lowerPanelBackground.takeIf { index == 2 }
                local[group] = plate(styler, group, fill, theme, menu?.let(local::get) ?: base)
            }
        }
        parts.footer?.let { footer ->
            local[footer] = plate(styler, footer, skin.bottomBar, theme, base)
            val halves = footerHalfTargets(footer)
            halves.first?.let { local[it] = plate(styler, it, skin.footerLeftBackground, theme, local.getValue(footer)) }
            halves.second?.let { local[it] = plate(styler, it, skin.footerRightBackground, theme, local.getValue(footer)) }
        }

        if (module == "scarlet") {
            val cards = menuTargets(root, labels, flanRoles).values.toSet()
            for (card in cards) {
                val backing = card.parents().drop(1).firstNotNullOfOrNull { local[it] } ?: base
                local[card] = plate(styler, card, skin.menuCardBackground, theme, backing, side = 12, vertical = 2)
            }
            // QQ also exposes entries that Kmeer does not place on any of the six cards.
            styleNativeExtras(styler, root, parts.groups, labels, cards, skin.profileCard, theme, local, base)
        }

        for (label in labels) {
            val backing = local[label] ?: label.parents().firstNotNullOfOrNull { local[it] } ?: base
            val inkForLabel = when {
                label === parts.nickname -> skin.nameTextColor ?: ink
                else -> skin.actions[label.qqDrawerRole()]?.textColor ?: ink
            }
            styler.qqReadableText(label, inkForLabel, backing)
        }
    }

    private fun hanaPanel(
        styler: WindowStylers, root: ViewGroup, scroll: ViewGroup?, first: View?, fill: Background?,
    ): View? {
        if (root !is FrameLayout || first == null || fill == null || fill == Background.None) return null
        val content = scroll?.parents()?.firstOrNull { it.parent === root } ?: return null
        val existing = (0 until root.childCount).map(root::getChildAt).filterIsInstance<QqDrawerPanelLayer>().firstOrNull()
        if (existing != null) return existing
        val panel = QqDrawerPanelLayer(root)
        root.addView(panel, root.indexOfChild(content), FrameLayout.LayoutParams(-1, -1))
        styler.onVisualRestore(root, "qq:drawer-lower-panel") { (it as ViewGroup).removeView(panel) }
        return panel
    }

    private fun styleNativeExtras(
        styler: WindowStylers, root: ViewGroup, groups: List<View>, labels: List<TextView>, cards: Set<View>,
        artwork: Background?, theme: ThemeView, local: MutableMap<View, Int>, base: Int,
    ) {
        val fill = artwork ?: color(Color.WHITE)
        for (group in groups) {
            if (cards.none { card -> card.parents().any { it === group } }) {
                local[group] = plate(styler, group, fill, theme, base, side = 12, vertical = 2)
                continue
            }
            val uncovered = labels.filter { label ->
                label.parents().any { it === group } && label.parents().none { it in cards }
            }.map { qqActionRow(it, root) }.distinct()
            for (row in uncovered) {
                if (row !== group) local[row] = plate(styler, row, fill, theme, base, side = 12, vertical = 2)
            }
        }
    }

    private fun anchorHanaPanel(styler: WindowStylers, scroll: ViewGroup?, body: ViewGroup, first: View?) {
        if (scroll !is ScrollView || body !is LinearLayout || body.orientation != LinearLayout.VERTICAL ||
            first?.parent !== body) return
        val fill = scroll.isFillViewport
        val gravity = body.gravity
        styler.onVisualRestore(body, "qq:drawer-anchor") {
            scroll.isFillViewport = fill
            (it as LinearLayout).gravity = gravity
        }
        scroll.isFillViewport = true
        body.gravity = gravity and Gravity.VERTICAL_GRAVITY_MASK.inv() or Gravity.BOTTOM
    }

    private fun styleHanaGroups(
        styler: WindowStylers, root: ViewGroup, menu: ViewGroup?, parts: QqDrawerParts, labels: List<TextView>,
        skin: DrawerPanelStyle, theme: ThemeView, local: MutableMap<View, Int>, base: Int,
    ) {
        val actions = menuTargets(root, labels.filter { label ->
            label.parents().any { it === menu } && label.parents().none { it === parts.profile }
        }, hanaRoles.keys)
        val assigned = actions.map { (role, view) -> view to hanaRoles.getValue(role) }.toMap()
        val background = menu?.let(local::get) ?: base
        fun paint(view: View, index: Int) {
            val fill = skin.menuBackgrounds.getOrNull(index) ?: color(hanaMenuColors[index])
            local[view] = plate(styler, view, fill, theme, background, 30f, side = 15, vertical = 5)
        }
        for ((nativeIndex, group) in parts.groups.withIndex()) {
            val members = assigned.filterKeys { it === group || it.parents().any { parent -> parent === group } }
            val groups = members.values.distinct()
            if (groups.size == 1) paint(group, groups.single())
            else if (groups.isEmpty() && parts.groups.size == 3) paint(group, nativeIndex)
            else members.forEach { (row, index) -> paint(row, index) }
        }
        for ((row, index) in assigned) {
            if (parts.groups.none { it === row || row.parents().any { parent -> parent === it } }) paint(row, index)
        }
    }

    private fun styleFlanCheckIn(styler: WindowStylers, root: ViewGroup, labels: List<TextView>, preset: Int) {
        val sizeDp = when (preset) {
            0 -> 30
            1 -> 40
            else -> return
        }
        val target = menuTargets(root, labels, setOf("checkIn", "checkedIn")).values.firstOrNull() ?: return
        // A verified image inside the hit target may change size without moving the target.
        val glyph = target.tree().filterIsInstance<ImageView>().firstOrNull { !it.isQqAvatarImage() && it.width > 0 } ?: return
        val layout = glyph.layoutParams ?: return
        val size = (sizeDp * glyph.resources.displayMetrics.density).roundToInt()
        if (target.height < size || target.width < size || layout.width <= 0 || layout.height <= 0 ||
            (layout.width == size && layout.height == size)) return
        val width = layout.width
        val height = layout.height
        val y = glyph.translationY
        styler.onVisualRestore(glyph, "qq:drawer-check-in") {
            it.translationY = y
            if (it.layoutParams === layout) {
                layout.width = width
                layout.height = height
                it.layoutParams = layout
            }
        }
        glyph.translationY = y + (height - size) / 2f
        layout.width = size
        layout.height = size
        glyph.layoutParams = layout
    }

    private fun plate(
        styler: WindowStylers, view: View, fill: Background?, theme: ThemeView, base: Int,
        radius: Float = 0f, side: Int = 0, vertical: Int = 0, startAt: View? = null,
    ): Int {
        if (fill == null || fill == Background.None) return base
        val dark = theme.dark
        val flat = fill.forState(VisualState.NORMAL) as? Background.Color
        val swatch = if (dark && flat != null) color(darken(flat.color.argb)) else fill
        if (side == 0 && vertical == 0 && flat != null && startAt == null) {
            styler.background(view, swatch, radius)
        } else {
            val artwork = if (flat != null) android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = radius * view.resources.displayMetrics.density
                setColor((swatch.forState(VisualState.NORMAL) as Background.Color).color.argb)
            } else styler.drawable(view, swatch) ?: return base
            if (dark && flat == null) artwork.mutate().colorFilter = LightingColorFilter(DARK_MULTIPLIER, 0)
            val density = view.resources.displayMetrics.density
            val l = (side * density).roundToInt()
            val t = (vertical * density).roundToInt()
            val placed = when {
                startAt != null -> QqDrawerPanelDrawable(artwork, startAt, view)
                l == 0 && t == 0 -> artwork
                else -> InsetDrawable(artwork, l, t, l, t)
            }
            styler.backgroundDrawable(view, placed)
        }
        val sampled = runtime.qqTitleSurfaceColor(view, swatch, dark)
        return if (dark && flat == null && sampled != qqSurfaceColor(swatch, dark)) darken(sampled) else sampled
    }

    private fun menuTargets(root: ViewGroup, labels: List<TextView>, keys: Set<String>): Map<String, View> =
        labels.mapNotNull { label ->
            val role = label.qqDrawerRole()?.takeIf { it in keys } ?: return@mapNotNull null
            val target = if (label.hasOnClickListeners()) label else qqActionRow(label, root)
            if (target.hasOnClickListeners()) role to target else null
        }.toMap()

    private fun footerHalfTargets(footer: View): Pair<View?, View?> {
        val group = footer as? ViewGroup ?: return null to null
        val entries = (0 until group.childCount).map(group::getChildAt).filter {
            it.isShown && it.width > 0 && (it.hasOnClickListeners() || it.tree().any(View::hasOnClickListeners))
        }
        if (entries.size != 2 || entries[0].right > entries[1].left && entries[1].right > entries[0].left) {
            return null to null
        }
        val ordered = entries.sortedBy(View::getLeft)
        return ordered[0] to ordered[1]
    }

    private fun color(argb: Int) = Background.Color(ThemeColor(argb))
    private fun darken(argb: Int): Int = Color.argb(Color.alpha(argb), Color.red(argb) * 82 / 255,
        Color.green(argb) * 82 / 255, Color.blue(argb) * 82 / 255)

    private companion object {
        val hanaMenuColors = intArrayOf(0xccfff1eb.toInt(), 0xccedf2fa.toInt(), 0xccffebf1.toInt())
        val hanaRoles = mapOf("account" to 0, "checkIn" to 0, "checkedIn" to 0, "scan" to 0, "settings" to 1,
            "help" to 1, "groups" to 2, "wallet" to 2, "files" to 2, "favorites" to 2)
        val flanRoles = setOf("wallet", "files", "groups", "favorites", "scan", "settings")
        val DARK_MULTIPLIER = 0xff525252.toInt()
    }
}

private class QqDrawerPanelLayer(parent: ViewGroup) : View(parent.context) {
    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        tag = "kmeext-drawer-lower-panel"
    }
}

private class QqDrawerPanelDrawable(
    private val artwork: Drawable, private val first: View, private val area: View,
) : InsetDrawable(artwork, 0) {
    private val firstLocation = IntArray(2)
    private val panelLocation = IntArray(2)

    override fun draw(canvas: Canvas) {
        first.getLocationInWindow(firstLocation)
        area.getLocationInWindow(panelLocation)
        val panelTop = (firstLocation[1] - panelLocation[1]).coerceIn(bounds.top, bounds.bottom)
        artwork.setBounds(bounds.left, panelTop, bounds.right, bounds.bottom)
        artwork.draw(canvas)
    }
}
