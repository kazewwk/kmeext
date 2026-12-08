package io.github.kazewwk.kmeext.engine

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import io.github.kazewwk.kmeext.render.BackgroundColorSample
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.render.GlassDrawable
import io.github.kazewwk.kmeext.render.RenderLog
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import kotlin.math.ceil

internal class TextContrast(private val wallpaper: () -> BackgroundLayerView?) {
    private val sample = BackgroundColorSample()
    var themeSurface: ThemeColor? = null
    private val targetPosition = IntArray(2)
    private val sourcePosition = IntArray(2)

    fun colors(
        view: View, requested: StateValue<ThemeColor>, original: ColorStateList?, hint: Boolean = false,
        minimumRatio: Double? = null, sourceColor: ThemeColor? = null, wallpaperOnly: Boolean = false,
        pendingGlass: (View) -> Drawable? = { null },
    ): ColorStateList? {
        val background = background(view, hint, pendingGlass, wallpaperOnly)
        val minimum = minimumRatio ?: minimum(view)
        if (sourceColor != null && ColorContrast.ratio(sourceColor, background) >= minimum) return original
        fun readable(color: ThemeColor): ThemeColor? = protect(color, background, minimum) ?: if (wallpaperOnly) {
            val dark = ColorContrast.lightness(color, 0.0)
            val light = ColorContrast.lightness(color, 1.0)
            if (ColorContrast.ratio(dark, background) >= ColorContrast.ratio(light, background)) dark else light
        } else null
        fun adjust(color: ThemeColor?, vararg state: Int): ThemeColor? = color?.let {
            readable(it) ?: original?.getColorForState(state, original.defaultColor)?.let(::ThemeColor)
        }
        val normal = requested.normal?.let(::readable)
        if (normal == null && !requested.hasVariants) return original
        val transformed = StateValue(
            normal,
            adjust(requested.pressed, android.R.attr.state_enabled, android.R.attr.state_pressed),
            adjust(requested.selected, android.R.attr.state_enabled, android.R.attr.state_selected),
            adjust(requested.disabled),
            adjust(requested.focused, android.R.attr.state_focused),
            adjust(requested.windowFocused, android.R.attr.state_enabled, android.R.attr.state_window_focused),
            adjust(requested.enabledFocused, android.R.attr.state_enabled, android.R.attr.state_focused),
        )
        return transformed.colorList(original)
    }

    fun color(view: View, requested: Int, original: Int, pendingGlass: (View) -> Drawable? = { null }): Int =
        protect(ThemeColor(requested), background(view, false, pendingGlass), minimum(view))?.argb ?: original

    private fun background(view: View, hint: Boolean, pendingGlass: (View) -> Drawable?, wallpaperOnly: Boolean = false): ThemeColor {
        view.getLocationInWindow(targetPosition)
        val area = textArea(view, hint).also { it.offset(targetPosition[0].toFloat(), targetPosition[1].toFloat()) }
        var gathered = ThemeColor.TRANSPARENT
        // The host window background sits behind the wallpaper itself.
        var current: View? = view.takeUnless { wallpaperOnly }
        while (current != null) {
            val drawable = pendingGlass(current) ?: current.background
            if (drawable != null) {
                val source = current
                val color = solid(source, drawable) ?: run {
                    source.getLocationInWindow(sourcePosition)
                    val region = RectF(area).also { it.offset(-sourcePosition[0].toFloat(), -sourcePosition[1].toFloat()) }
                    val bounds = drawable.bounds.takeUnless(Rect::isEmpty) ?: Rect(0, 0, source.width, source.height)
                    val pixel = runCatching { sample.drawable(drawable, bounds, region) }.getOrNull()
                    pixel?.let(::ThemeColor)
                }
                if (color != null) gathered = ColorContrast.composite(gathered, color)
                if (gathered.alpha == 255) return gathered
            }
            current = current.parent as? View
        }
        wallpaper()?.let { scene ->
            scene.getLocationInWindow(sourcePosition)
            val region = RectF(area).also { it.offset(-sourcePosition[0].toFloat(), -sourcePosition[1].toFloat()) }
            runCatching { sample.scene(scene, region) }.getOrNull()?.let {
                gathered = ColorContrast.composite(gathered, ThemeColor(it))
            }
        }
        val attr = TypedValue()
        val dark = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val fallback = if (view.context.theme.resolveAttribute(android.R.attr.colorBackground, attr, true) &&
            attr.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT && attr.data ushr 24 == 255
        ) ThemeColor(attr.data) else if (dark) ThemeColor(0xff121212.toInt()) else ThemeColor.WHITE
        return ColorContrast.composite(gathered, ColorContrast.composite(themeSurface ?: fallback, fallback))
    }

    private fun solid(view: View, source: Drawable): ThemeColor? {
        if (source is GlassDrawable) return ThemeColor(source.contrastTint())
        val drawable = source.current.takeUnless { it === source } ?: source
        if (drawable is DrawableWrapper) return null
        val tint = view.backgroundTintList?.let { it.getColorForState(view.drawableState, it.defaultColor) }
        val color = when (drawable) {
            is ColorDrawable -> drawable.color
            is GradientDrawable -> drawable.color?.let { it.getColorForState(view.drawableState, it.defaultColor) }
                ?.let { (it and 0xffffff) or (((it ushr 24) * drawable.alpha / 255) shl 24) }
            else -> null
        } ?: return null
        if (drawable.colorFilter != null) return null
        return ThemeColor(tint ?: color)
    }

    private fun textArea(view: View, hint: Boolean): RectF {
        if (view !is TextView) return RectF(0f, 0f, view.width.toFloat().coerceAtLeast(1f), view.height.toFloat().coerceAtLeast(1f))
        val content = if (hint && view.text.isNullOrEmpty()) view.hint else view.text
        val layout = view.layout?.takeIf { !view.text.isNullOrEmpty() }
        val available = (view.width - view.compoundPaddingLeft - view.compoundPaddingRight).toFloat()
        val size = layout?.let { lines -> (0 until lines.lineCount).maxOfOrNull(lines::getLineWidth) }
            ?: view.paint.measureText(content?.toString().orEmpty())
        val width = ceil(size).coerceAtMost(available.coerceAtLeast(1f)).coerceAtLeast(1f)
        val gravity = Gravity.getAbsoluteGravity(view.gravity, view.layoutDirection) and Gravity.HORIZONTAL_GRAVITY_MASK
        val offset = when (gravity) {
            Gravity.RIGHT -> (available - width).coerceAtLeast(0f)
            Gravity.CENTER_HORIZONTAL -> ((available - width) / 2).coerceAtLeast(0f)
            else -> 0f
        }
        val x = view.compoundPaddingLeft + offset
        val height = (layout?.height?.toFloat() ?: view.textSize).coerceAtLeast(1f)
        val availableHeight = view.height - view.compoundPaddingTop - view.compoundPaddingBottom
        val slack = (availableHeight - height).coerceAtLeast(0f)
        val y = view.compoundPaddingTop + when (view.gravity and Gravity.VERTICAL_GRAVITY_MASK) {
            Gravity.BOTTOM -> slack
            Gravity.CENTER_VERTICAL -> slack / 2
            else -> 0f
        }
        return RectF(x - view.scrollX, y - view.scrollY, x + width - view.scrollX, y + height - view.scrollY)
    }

    private fun minimum(view: View): Double {
        if (view !is TextView) return 4.5
        val metrics = view.resources.displayMetrics
        val sp = if (Build.VERSION.SDK_INT >= 34) TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, view.textSize, metrics)
        else view.textSize / metrics.scaledDensity
        val bold = view.paint.isFakeBoldText || view.typeface?.isBold == true
        return if (sp >= 18f || (bold && sp >= 14f)) 3.0 else 4.5
    }

    private fun protect(foreground: ThemeColor, background: ThemeColor, minimum: Double): ThemeColor? {
        val adjusted = ColorContrast.adjust(foreground, background, minimum)
        if (adjusted != foreground) {
            val combination = Combination(foreground, background, minimum)
            val first = synchronized(logged) { logged.putIfAbsent(combination, Unit) == null }
            if (first) RenderLog.i("Text contrast: $foreground on $background at ${minimum}:1 → ${adjusted ?: "host color"}")
        }
        return adjusted
    }

    private data class Combination(val foreground: ThemeColor, val background: ThemeColor, val minimum: Double)

    private companion object {
        val logged = object : LinkedHashMap<Combination, Unit>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Combination, Unit>) = size > 512
        }
    }
}
