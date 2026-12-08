package io.github.kazewwk.kmeext.adapter.wechat

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import java.lang.reflect.Field

internal const val TASK_PANEL = "$WECHAT.plugin.taskbar.ui.TaskBarContainer"
internal const val TASK_LIST = "$WECHAT.plugin.taskbar.ui.TaskBarView"

internal class WechatPullDown(private val dynamicContainer: Class<*>?, bounceBackdrop: Field?) {
    private val bounceBackdrop = bounceBackdrop?.apply { isAccessible = true }

    fun bind(
        decor: View, stylers: WindowStylers, theme: ThemeView, tabs: () -> View?, onHome: () -> Boolean,
        safe: (() -> Unit) -> Unit, diagnose: (String) -> Unit,
    ) {
        val wall = stylers.chromeBackdrop ?: return
        val field = bounceBackdrop ?: return diagnose("bounce backing finder unavailable")
        val observer = decor.viewTreeObserver
        var panel: Panel? = null
        var reported = false
        val visibleArea = Rect()
        fun visible(view: View) = view.isShownWithin(decor) && view.alpha > 0f && view.getLocalVisibleRect(visibleArea)
        fun release() {
            panel?.close()
            panel = null
        }
        fun guarded(block: () -> Unit) = safe {
            try {
                block()
            } catch (error: Throwable) {
                release()
                throw error
            }
        }
        val layout = ViewTreeObserver.OnGlobalLayoutListener {
            guarded {
                if (!onHome()) {
                    release()
                } else {
                    val old = panel
                    if (old != null && (!visible(old.root) || !old.list.isShownWithin(old.root) ||
                            !old.bounce.isShownWithin(decor))) release()
                    if (panel == null) {
                        val roots = decor.tree().filterIsInstance<ViewGroup>()
                            .filter { it.isHostType(TASK_PANEL) && visible(it) }
                            .take(2).toList()
                        val root = roots.singleOrNull()
                        val list = root?.tree()?.filterIsInstance<ViewGroup>()
                            ?.singleOrNull { it.isHostType(TASK_LIST) && it.id == 0x7f0a0474 }
                        val owner = root?.let {
                            generateSequence(it.parent as? View) { parent -> parent.parent as? View }
                                .firstOrNull(field.declaringClass::isInstance)
                                ?: decor.tree().singleOrNull { candidate ->
                                    field.declaringClass.isInstance(candidate) &&
                                        candidate.tree().any { it.isHostType(MAIN_UI) }
                                }
                        }
                        val bounce = owner?.let { field.get(it) as? View }?.takeIf { it.isShownWithin(decor) }
                        val dynamic = root?.let { candidate ->
                            candidate.tree().any { view -> dynamicContainer?.isInstance(view) ?: view.isHostType(DYNAMIC_BG) } ||
                                candidate.javaClass.methods.firstOrNull {
                                    it.name == "getBackgroundGLSurfaceContainer" && it.parameterCount == 0
                                }?.invoke(candidate).let { view -> view is View && view.isHostType(DYNAMIC_BG) }
                        } == true
                        if (root != null && list != null && bounce != null && bounce !== root &&
                            !list.isShownWithin(bounce) && dynamic) {
                            panel = Panel(root, list, bounce, decor, wall, stylers, theme, dynamicContainer)
                        } else if (roots.isNotEmpty() && !reported) {
                            reported = true
                            diagnose("visible task panel did not match the list and rebound backing")
                        }
                    }
                    panel?.let { if (it.structureChanged()) it.bindStructure() }
                }
            }
        }
        val draw = ViewTreeObserver.OnPreDrawListener {
            guarded {
                val current = panel
                if (current != null && (!onHome() || !visible(current.root))) {
                    release()
                    if (onHome()) layout.onGlobalLayout()
                } else current?.paintReveal(tabs())
            }
            true
        }
        observer.addOnGlobalLayoutListener(layout)
        observer.addOnPreDrawListener(draw)
        stylers.onVisualRestore(decor, "wechatPullDown") {
            val current = if (observer.isAlive) observer else decor.viewTreeObserver
            current.removeOnGlobalLayoutListener(layout)
            current.removeOnPreDrawListener(draw)
            release()
        }
        layout.onGlobalLayout()
        draw.onPreDraw()
    }

    private class Panel(
        val root: ViewGroup, val list: ViewGroup, val bounce: View,
        private val decor: View, wall: View, private val stylers: WindowStylers, theme: ThemeView,
        private val dynamicContainer: Class<*>?,
    ) : AutoCloseable {
        private val palette = WechatPullDownPalette.from(theme)
        private val feather = 24f * root.resources.displayMetrics.density
        private val top = RevealSurface(root, wall, palette.surface)
        private val rebound = RevealSurface(bounce, wall, palette.surface)
        private val extension = RevealSurface(decor, wall, palette.surface)
        private val hidden = mutableSetOf<View>()
        private val cleared = mutableSetOf<View>()
        private val colors = mutableMapOf<TextView, ColorStateList>()
        private val navigation = mutableSetOf<ImageView>()
        private data class RevealState(val alpha: Float, val visibility: Int)
        private val revealedItems = mutableMapOf<View, RevealState>()
        private var groups: Map<ViewGroup, List<View>> = emptyMap()
        private val visible = Rect()
        private val reboundRect = Rect()
        private val bottomRect = Rect()
        private val extra = Rect()
        private val point = IntArray(2)
        private var extensionAttached = false
        private val artworkGetters = root.javaClass.methods.filter {
            it.parameterCount == 0 && it.name in setOf("getBackgroundGLSurfaceContainer", "getBackgroundGradientView")
        }

        fun structureChanged(): Boolean = groups.isEmpty() || groups.any { (group, children) ->
            group.childCount != children.size || children.indices.any { group.getChildAt(it) !== children[it] }
        }

        fun bindStructure() {
            restoreControls()
            val nodes = root.tree().toList()
            groups = nodes.filterIsInstance<ViewGroup>().associateWith { group ->
                List(group.childCount, group::getChildAt)
            }
            val artwork = artworkGetters.mapNotNull { method ->
                (method.invoke(root) as? View)?.takeIf { it.rootView === root.rootView && isPanelArtwork(it) }
            }
            for (view in (nodes + artwork).distinct()) {
                when {
                    isPanelArtwork(view) && view.visibility == View.VISIBLE -> {
                        hidden += view
                        view.visibility = View.INVISIBLE
                    }
                    view.id == 0x7f0a051d && view is ViewGroup && view.background != null -> {
                        cleared += view
                        stylers.background(view, Background.None)
                    }
                    view is ImageView && view.id == 0x7f0a0157 -> {
                        navigation += view
                        val previous = view.colorFilter
                        stylers.onVisualRestore(view, "wechatPullDownNavigation") { (it as ImageView).colorFilter = previous }
                        view.colorFilter = PorterDuffColorFilter(palette.text.defaultColor, PorterDuff.Mode.SRC_IN)
                    }
                    view is TextView -> {
                        colors[view] = view.textColors
                        view.setTextColor(palette.text)
                        if (view.isShownWithin(list) && generateSequence(view.parent as? View) { it.parent as? View }
                                .takeWhile { it !== list }.none(View::isClickable)
                        ) revealedItems[view] = RevealState(view.alpha, view.visibility)
                    }
                }
            }
            for (icon in list.tree().filterIsInstance<ImageView>()) {
                val cell = generateSequence(icon.parent as? ViewGroup) { it.parent as? ViewGroup }
                    .takeWhile { it !== list }.firstOrNull { group ->
                        group.isClickable && group.tree().any { it is TextView }
                    }
                if (cell != null) revealedItems.putIfAbsent(cell, RevealState(cell.alpha, cell.visibility))
            }
        }

        fun paintReveal(tabs: View?) {
            if (!boundsInWindow(root, visible)) {
                hideSurfaces()
                return
            }
            if (root.background !== top) {
                stylers.components.restore(root)
                stylers.backgroundDrawable(root, top)
            }
            val tabStart = tabs?.takeIf { boundsInWindow(it, bottomRect) }?.let { bottomRect.top } ?: visible.bottom
            val usable = (tabStart - visible.top).coerceAtLeast(1)
            val full = tabStart >= visible.bottom && visible.height() >= usable * .88f
            val reboundLimit = if (full) tabStart else minOf(tabStart, visible.bottom + feather.toInt())
            val inRebound = bounce.background != null && boundsInWindow(bounce, reboundRect) &&
                reboundRect.intersect(visible.left, visible.bottom, visible.right, reboundLimit)
            val panelEnd = if (full) tabStart else if (inRebound) reboundRect.bottom else visible.bottom
            val fadeStart = if (full) panelEnd.toFloat() else (panelEnd - feather).coerceAtLeast(visible.top.toFloat())
            top.reveal(visible, fadeStart, panelEnd)

            // The rebound view may fill the viewport, but only its exposed strip paints the sheet.
            if (inRebound) {
                if (bounce.background !== rebound) {
                    stylers.components.restore(bounce)
                    stylers.backgroundDrawable(bounce, rebound)
                }
                rebound.reveal(reboundRect, fadeStart, panelEnd)
            } else {
                if (bounce.background === rebound) stylers.components.restore(bounce)
                reboundRect.setEmpty()
            }
            val extensionTop = maxOf(visible.bottom, reboundRect.bottom)
            // WeChat's tab surface fades in over its first four dp. Cover that transparent
            // edge with the ending sheet fade so the raw wallpaper never flashes between them.
            val tabBlend = (4f * root.resources.displayMetrics.density).toInt()
            val extensionEnd = if (full && bottomRect.top == tabStart) {
                minOf(panelEnd + tabBlend, bottomRect.bottom)
            } else panelEnd
            if (full && extensionTop < extensionEnd) {
                extra.set(visible.left, extensionTop, visible.right, extensionEnd)
                decor.getLocationInWindow(point)
                extension.setBounds(extra.left - point[0], extra.top - point[1],
                    extra.right - point[0], extra.bottom - point[1])
                extension.reveal(extra, fadeStart, extensionEnd)
                if (!extensionAttached) {
                    decor.overlay.add(extension)
                    extensionAttached = true
                }
            } else clearExtension()

            for ((cell, original) in revealedItems) {
                cell.getLocationInWindow(point)
                val allowance = visible.bottom - (point[1] + cell.height)
                val progress = if (cell is TextView) {
                    if (allowance >= 0) 1f else 0f
                } else (allowance / feather).coerceIn(0f, 1f)
                val alpha = original.alpha * progress
                if (cell.alpha != alpha) cell.alpha = alpha
                val visibility = if (alpha == 0f && original.visibility == View.VISIBLE) View.INVISIBLE else original.visibility
                if (cell.visibility != visibility) cell.visibility = visibility
            }
        }

        private fun boundsInWindow(view: View, result: Rect): Boolean {
            if (!view.getLocalVisibleRect(result)) return false
            view.getLocationInWindow(point)
            result.offset(point[0], point[1])
            return !result.isEmpty
        }

        private fun isPanelArtwork(view: View): Boolean =
            (dynamicContainer?.isInstance(view) ?: view.isHostType(DYNAMIC_BG)) ||
                view.isHostType(GRADIENT_BG) || view.isHostType(TASK_BOTTOM)

        private fun clearExtension() {
            if (extensionAttached) decor.overlay.remove(extension)
            extensionAttached = false
        }

        private fun hideSurfaces() {
            clearExtension()
            stylers.components.restore(bounce)
            stylers.components.restore(root)
        }

        private fun restoreControls() {
            for ((view, color) in colors) if (view.textColors == palette.text) view.setTextColor(color)
            for ((view, state) in revealedItems) {
                view.alpha = state.alpha
                view.visibility = state.visibility
            }
            for (view in hidden) if (view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
            cleared.forEach(stylers.components::restore)
            navigation.forEach(stylers.components::restore)
            navigation.clear()
            colors.clear()
            revealedItems.clear()
            hidden.clear()
            cleared.clear()
        }

        override fun close() {
            restoreControls()
            hideSurfaces()
            groups = emptyMap()
        }
    }
}

internal data class WechatPullDownPalette(val surface: Int, val text: ColorStateList) {
    fun readableOnSurface(color: Int): Int {
        val overDark = ColorUtils.compositeColors(surface, Color.BLACK)
        val overLight = ColorUtils.compositeColors(surface, Color.WHITE)
        return if (ColorUtils.calculateContrast(color, overDark) >= 4.5 &&
            ColorUtils.calculateContrast(color, overLight) >= 4.5) color else text.defaultColor
    }

    companion object {
        fun from(theme: ThemeView): WechatPullDownPalette {
            val model = theme.model
            if (theme.dark) return WechatPullDownPalette(theme.darkPanelColor(alpha = 220),
                ColorStateList.valueOf(Color.WHITE))
            val neutral = 0xfff7f7f7.toInt()
            val themeSurface = model.color("surface")?.argb ?: model.color("background")?.argb ?: neutral
            val alpha = 199
            val standard = Color.BLACK
            val preferred = model.color("textPrimary")?.argb ?: standard
            for (step in 0..10) {
                val blend = ColorUtils.blendARGB(themeSurface, neutral, step / 10f)
                val tint = ColorUtils.setAlphaComponent(blend, alpha)
                val overDark = ColorUtils.compositeColors(tint, Color.BLACK)
                val overLight = ColorUtils.compositeColors(tint, Color.WHITE)
                fun readable(ink: Int) =
                    ColorUtils.calculateContrast(ink, overDark) >= 4.5 && ColorUtils.calculateContrast(ink, overLight) >= 4.5
                if (readable(standard)) {
                    val text = preferred.takeIf(::readable) ?: standard
                    return WechatPullDownPalette(tint, ColorStateList.valueOf(text))
                }
            }
            error("WeChat pull-down neutral surface must have a readable foreground")
        }
    }
}

/** Blend the whole painted surface at the visible boundary to avoid exposing a bright wallpaper strip. */
private class RevealSurface(
    private val target: View, private val wall: View, tint: Int,
) : ColorDrawable(tint) {
    private val windowClip = Rect()
    private val windowPosition = IntArray(2)
    private val wallPosition = IntArray(2)
    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private var start = 0f
    private var end = 0
    private var lastMaskStart = Float.NaN
    private var lastMaskEnd = Float.NaN

    fun reveal(clip: Rect, start: Float, end: Int) {
        if (windowClip == clip && this.start == start && this.end == end) return
        windowClip.set(clip)
        this.start = start
        this.end = end
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty || windowClip.isEmpty) return
        target.getLocationInWindow(windowPosition)
        wall.getLocationInWindow(wallPosition)
        val x = windowPosition[0]
        val y = windowPosition[1]
        val left = (windowClip.left - x).toFloat()
        val right = (windowClip.right - x).toFloat()
        val top = (windowClip.top - y).toFloat()
        val bottom = (windowClip.bottom - y).toFloat()
        val fadeStart = start - y
        val fadeEnd = (end - y).toFloat()
        fun surface(from: Float, to: Float, fade: Boolean) {
            if (from >= to) return
            val save = if (fade) canvas.saveLayer(left, from, right, to, null) else canvas.save()
            try {
                canvas.clipRect(left, from, right, to)
                val wallpaper = canvas.save()
                try {
                    canvas.translate((wallPosition[0] - x).toFloat(), (wallPosition[1] - y).toFloat())
                    wall.draw(canvas)
                } finally {
                    canvas.restoreToCount(wallpaper)
                }
                super.draw(canvas)
                if (fade) {
                    if (lastMaskStart != fadeStart || lastMaskEnd != fadeEnd) {
                        lastMaskStart = fadeStart
                        lastMaskEnd = fadeEnd
                        mask.shader = LinearGradient(0f, fadeStart, 0f, fadeEnd,
                            Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                    }
                    canvas.drawRect(left, from, right, to, mask)
                }
            } finally {
                canvas.restoreToCount(save)
            }
        }
        surface(top, minOf(bottom, fadeStart), false)
        if (fadeStart < fadeEnd) surface(maxOf(top, fadeStart), bottom, true)
    }
}
