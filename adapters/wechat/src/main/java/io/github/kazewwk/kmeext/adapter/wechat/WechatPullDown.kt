package io.github.kazewwk.kmeext.adapter.wechat

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import java.lang.reflect.Field
import java.util.WeakHashMap

internal const val TASK_PANEL = "$WECHAT.plugin.taskbar.ui.TaskBarContainer"
internal const val TASK_LIST = "$WECHAT.plugin.taskbar.ui.TaskBarView"

/** The host still measures, scrolls and dispatches all gestures and item clicks. */
internal class WechatPullDown(private val dynamicContainer: Class<*>?, bounceBackdrop: Field?) {
    private val bounceBackdrop = bounceBackdrop?.apply { isAccessible = true }
    fun bind(decor: View, stylers: WindowStylers, theme: ThemeView) {
        val backdrop = stylers.chromeBackdrop ?: return
        val observer = decor.viewTreeObserver
        var panel: ViewGroup? = null
        var bounce: View? = null
        var binding: Panel? = null
        val layout = ViewTreeObserver.OnGlobalLayoutListener {
            panel = decor.tree().filterIsInstance<ViewGroup>().firstOrNull { candidate ->
                candidate.isHostType(TASK_PANEL) && candidate.tree().any { it.isHostType(TASK_LIST) }
            }
            val owner = panel
            val field = bounceBackdrop
            bounce = if (owner == null || field == null) null else {
                val parent = generateSequence(owner.parent as? View) { it.parent as? View }
                    .firstOrNull(field.declaringClass::isInstance)
                val launcher = parent ?: decor.tree().singleOrNull { view ->
                    field.declaringClass.isInstance(view) && view.tree().any { it.isHostType(MAIN_UI) }
                }
                launcher?.let { anchor ->
                    runCatching { field.get(anchor) as? View }.getOrNull()?.takeIf { it.isShownWithin(anchor) }
                }
            }
        }
        val visibleArea = Rect()
        val draw = ViewTreeObserver.OnPreDrawListener {
            val visible = panel?.takeIf {
                it.alpha > 0f && it.isShownWithin(decor) && it.getGlobalVisibleRect(visibleArea)
            }
            if (visible !== binding?.root) {
                binding?.close()
                binding = visible?.let { Panel(it, backdrop, stylers, theme, dynamicContainer) }
            }
            binding?.sync(bounce)
            true
        }
        observer.addOnGlobalLayoutListener(layout)
        observer.addOnPreDrawListener(draw)
        stylers.onVisualRestore(decor, "wechatPullDown") {
            val current = if (observer.isAlive) observer else decor.viewTreeObserver
            current.removeOnGlobalLayoutListener(layout)
            current.removeOnPreDrawListener(draw)
            binding?.close()
            binding = null
            panel = null
            bounce = null
        }
        layout.onGlobalLayout()
        draw.onPreDraw()
    }

    private class Panel(
        val root: ViewGroup,
        private val backdrop: View,
        private val stylers: WindowStylers,
        theme: ThemeView,
        private val dynamicContainer: Class<*>?,
    ) : AutoCloseable {
        private val palette = WechatPullDownPalette.from(theme)
        private val edge = 20f * root.resources.displayMetrics.density
        private val scrim = PanelScrim(root, backdrop, palette.surface, edge)
        private val covered = WeakHashMap<View, Int>()
        private val cleared = WeakHashMap<View, Boolean>()
        private var bounceFill: PanelScrim? = null
        private var bounceSlot: View? = null
        private val colors = WeakHashMap<TextView, ColorStateList>()
        private val artworkGetters = root.javaClass.methods.filter {
            it.parameterCount == 0 && it.name in setOf("getBackgroundGLSurfaceContainer", "getBackgroundGradientView")
        }

        fun sync(bounce: View?) {
            if (bounce !== bounceSlot) {
                bounceSlot?.let(stylers.components::restore)
                bounceSlot = bounce
                bounceFill = bounce?.let { PanelScrim(it, backdrop, palette.surface, edge) }
            }
            val bounceScrim = bounceFill
            if (bounce != null && bounce.background != null && bounceScrim != null && bounce.background !== bounceScrim) {
                stylers.components.restore(bounce)
                stylers.backgroundDrawable(bounce, bounceScrim)
            }
            scrim.edge = if (bounceScrim != null && bounce?.background === bounceScrim) 0f else edge
            if (root.background !== scrim) {
                stylers.components.restore(root)
                stylers.backgroundDrawable(root, scrim)
            }
            val labels = mutableSetOf<TextView>()
            val backing = artworkGetters.mapNotNullTo(mutableSetOf()) { getter ->
                val view = runCatching { getter.invoke(root) as? View }.getOrNull()
                view?.takeIf { it.rootView === root.rootView && isPanelArtwork(it) }
            }
            for (view in root.tree()) {
                when {
                    isPanelArtwork(view) -> {
                        backing += view
                    }
                    view.id == 0x7f0a051d && view is ViewGroup -> {
                        if (view.background != null) {
                            stylers.components.restore(view)
                            stylers.background(view, Background.None)
                            cleared[view] = true
                        }
                    }
                    view is TextView && view.isShownWithin(root) -> {
                        labels += view
                        val current = view.textColors
                        if (current != palette.text) {
                            colors[view] = current
                            view.setTextColor(palette.text)
                        }
                    }
                }
            }
            (colors.keys - labels).forEach(::restoreText)
            (covered.keys - backing).forEach(::restoreArtwork)
            backing.forEach { view ->
                if (view.visibility == View.VISIBLE) {
                    covered[view] = View.VISIBLE
                    view.visibility = View.INVISIBLE
                }
            }
        }

        private fun isPanelArtwork(view: View): Boolean =
            (dynamicContainer?.isInstance(view) ?: view.isHostType(DYNAMIC_BG)) ||
                view.isHostType(GRADIENT_BG) || view.isHostType(TASK_BOTTOM)

        private fun restoreText(view: TextView) {
            val original = colors.remove(view) ?: return
            if (view.textColors == palette.text) view.setTextColor(original)
        }

        private fun restoreArtwork(view: View) {
            val original = covered.remove(view) ?: return
            if (view.visibility == View.INVISIBLE) view.visibility = original
        }

        override fun close() {
            colors.keys.toList().forEach(::restoreText)
            covered.keys.toList().forEach(::restoreArtwork)
            cleared.keys.toList().forEach(stylers.components::restore)
            cleared.clear()
            bounceSlot?.let(stylers.components::restore)
            stylers.components.restore(root)
        }
    }
}

internal data class WechatPullDownPalette(val surface: Int, val text: ColorStateList) {
    companion object {
        fun from(theme: ThemeView): WechatPullDownPalette {
            val model = theme.model
            val neutral = if (theme.dark) 0xff191919.toInt() else 0xfff7f7f7.toInt()
            val themeSurface = model.color("surface")?.argb ?: model.color("background")?.argb ?: neutral
            val alpha = if (theme.dark) 179 else 199
            val standard = if (theme.dark) Color.WHITE else Color.BLACK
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

/** Draw the aligned theme behind the tint, even while live launcher rows overlap the panel. */
private class PanelScrim(
    private val target: View,
    private val backdrop: View,
    tint: Int,
    edge: Float,
) : ColorDrawable(tint) {
    private val paint = Paint()
    private val position = IntArray(2)
    private val backdropPosition = IntArray(2)
    var edge = edge
        set(value) {
            if (field == value) return
            field = value
            onBoundsChange(bounds)
            invalidateSelf()
        }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        if (bounds.isEmpty || edge == 0f) return
        val start = (bounds.bottom - edge).coerceAtLeast(bounds.top.toFloat())
        paint.shader = LinearGradient(0f, start, 0f, bounds.bottom.toFloat(), color, color and 0x00ffffff, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        if (backdrop.width > 0 && backdrop.height > 0) {
            target.getLocationInWindow(position)
            backdrop.getLocationInWindow(backdropPosition)
            val save = canvas.save()
            canvas.clipRect(bounds)
            canvas.translate((backdropPosition[0] - position[0]).toFloat(),
                (backdropPosition[1] - position[1]).toFloat())
            backdrop.draw(canvas)
            canvas.restoreToCount(save)
        }
        if (edge == 0f) super.draw(canvas) else canvas.drawRect(bounds, paint)
    }

    override fun setAlpha(alpha: Int) {
        super.setAlpha(alpha)
        onBoundsChange(bounds)
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        super.setColorFilter(colorFilter)
        paint.colorFilter = colorFilter
    }
}
