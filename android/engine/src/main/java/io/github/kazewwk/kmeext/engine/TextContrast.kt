package io.github.kazewwk.kmeext.engine

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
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

data class PaintedBubbleInk(val colors: ColorStateList, val readable: Boolean)

internal class TextContrast(
    private val wallpaper: () -> BackgroundLayerView?,
    private val paintedBackdrop: () -> View? = { null },
) {
    private val sample = BackgroundColorSample()
    var themeSurface: ThemeColor? = null
    private val targetPosition = IntArray(2)
    private val sourcePosition = IntArray(2)

    fun colors(
        view: View, requested: StateValue<ThemeColor>, original: ColorStateList?, hint: Boolean = false,
        minimumRatio: Double? = null, sourceColor: ThemeColor? = null, wallpaperOnly: Boolean = false,
        pendingGlass: (View) -> Drawable? = { null },
    ): ColorStateList? {
        val background = background(view, hint, wallpaperOnly = wallpaperOnly, pendingGlass = pendingGlass)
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

    class RowShade(val row: View, val color: ThemeColor, val update: (RectF?, ThemeColor?) -> Unit)

    fun texturedColors(
        view: TextView, requested: StateValue<ThemeColor>, original: ColorStateList?, hint: Boolean, onBubble: Boolean,
        minimumRatio: Double?, pendingGlass: (View) -> Drawable?, shade: RowShade?, shadow: (ThemeColor?) -> Unit,
    ): ColorStateList? {
        val area = textArea(view, hint)
        val range = textPixelRange(view, area, pendingGlass, shade?.row)
        if (range == null) {
            shade?.update?.invoke(null, null)
            return colors(view, requested, original, hint, minimumRatio, pendingGlass = pendingGlass)
        }
        val darkest = ThemeColor(range.darkest)
        val brightest = ThemeColor(range.brightest)
        val limit = minimumRatio ?: minimum(view)
        val preferred = requested.normal ?: ThemeColor(original?.defaultColor ?: view.currentTextColor)
        val coverage = if (onBubble) .88 else .82
        val matching = kmeerInkForRange(preferred, darkest, brightest, limit, coverage)
        val normal = when {
            matching != null -> matching
            onBubble -> if (range.meanLuminance >= .179) ThemeColor.BLACK else ThemeColor.WHITE
            else -> {
                val low = ThemeColor(range.low)
                val high = ThemeColor(range.high)
                kmeerInkForRange(preferred, low, high, limit, coverage) ?: if (
                    ColorContrast.ratio(ThemeColor.BLACK, low) >= ColorContrast.ratio(ThemeColor.WHITE, high)
                ) ThemeColor.BLACK else ThemeColor.WHITE
            }
        }
        val fill = shade?.color?.takeIf { matching == null }?.let { tint ->
            val halo = ThemeColor(0x33000000 or (normal.argb.inv() and 0x00ffffff))
            val haloLow = ColorContrast.composite(halo, ThemeColor(range.low))
            val haloHigh = ColorContrast.composite(halo, ThemeColor(range.high))
            if (kmeerInkForRange(normal, haloLow, haloHigh, limit, coverage) == normal) null
            else darkRowShade(tint, brightest, limit, coverage)
        }
        shade?.update?.invoke(area, fill)
        shadow(normal.takeIf { matching == null && fill == null })
        val low = fill?.let { ColorContrast.composite(it, darkest) } ?: darkest
        val high = fill?.let { ColorContrast.composite(it, brightest) } ?: brightest
        val ink = if (fill == null) normal else kmeerInkForRange(preferred, low, high, limit, coverage) ?: ThemeColor.WHITE
        fun guard(color: ThemeColor?) = color?.let { kmeerInkForRange(it, low, high, limit, coverage) ?: ink }
        return StateValue(ink, guard(requested.pressed), guard(requested.selected), guard(requested.disabled),
            guard(requested.focused), guard(requested.windowFocused), guard(requested.enabledFocused)).colorList(original)
    }

    /** Kmeer paint bounds can cross the label, so choose ink using the composed pixel range. */
    fun bubbleColors(
        view: View, requested: StateValue<ThemeColor>, original: ColorStateList, siblingSkin: View? = null,
    ): PaintedBubbleInk? {
        if (view.width <= 0 || view.height <= 0) return null
        val position = IntArray(2).also(view::getLocationInWindow)
        val text = view as? TextView
        val layout = text?.layout
        val x = position[0] + (text?.compoundPaddingLeft ?: view.paddingLeft) - view.scrollX
        val y = position[1] + (text?.totalPaddingTop ?: view.paddingTop) - view.scrollY
        val lines = 0 until (layout?.lineCount ?: 0)
        val area = if (layout != null && !lines.isEmpty()) {
            RectF(x + lines.minOf(layout::getLineLeft), y.toFloat(),
                x + lines.maxOf(layout::getLineRight), (y + layout.height).toFloat())
        } else RectF(x.toFloat(), y.toFloat(), (position[0] + view.width - view.paddingRight).toFloat(),
            (position[1] + view.height - view.paddingBottom).toFloat())
        fun drawAt(canvas: Canvas, host: View, draw: (Canvas) -> Unit) {
            host.getLocationInWindow(sourcePosition)
            val saved = canvas.save()
            try {
                canvas.translate(sourcePosition[0].toFloat(), sourcePosition[1].toFloat())
                draw(canvas)
            } finally {
                canvas.restoreToCount(saved)
            }
        }
        fun drawBackground(canvas: Canvas, host: View) {
            val art = host.background ?: return
            drawAt(canvas, host) {
                if (art.bounds.isEmpty) art.setBounds(0, 0, host.width, host.height)
                art.draw(it)
            }
        }
        val hostPainter = if (layout == null) HostGlyphPainter.forView(view) else null
        val mask: ((Canvas) -> Unit)? = layout?.let { measured ->
            { canvas ->
                val saved = canvas.save()
                val previous = measured.paint.color
                try {
                    measured.paint.color = Color.WHITE
                    canvas.translate(x.toFloat(), y.toFloat())
                    measured.draw(canvas)
                } finally {
                    measured.paint.color = previous
                    canvas.restoreToCount(saved)
                }
            }
        } ?: { canvas ->
            drawAt(canvas, view) {
                if (hostPainter != null) hostPainter.paintOpaque(view, it) else view.draw(it)
            }
        }
        val withoutInk: ((Canvas) -> Unit)? = if (layout == null && hostPainter == null && view.background != null) {
            { canvas -> drawBackground(canvas, view) }
        } else null
        val backdrop = paintedBackdrop()?.takeIf { it.isShown && it.width > 0 && it.height > 0 }
        val scene = wallpaper()?.takeIf { it.isShown && it.width > 0 && it.height > 0 }
        val sceneHost = scene?.parent as? View
        val anchor = (backdrop ?: sceneHost)?.parent as? View
        val layers = generateSequence(view) { it.parent as? View }.toList().asReversed()
        val fallback = if (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES) Color.BLACK else Color.WHITE
        val range = sample.composedRange(area, { canvas ->
            canvas.drawColor(fallback)
            for (host in layers) {
                if (host === view && siblingSkin != null) drawBackground(canvas, siblingSkin)
                drawBackground(canvas, host)
                if (host === anchor) {
                    if (backdrop != null) drawAt(canvas, backdrop, backdrop::draw)
                    else if (scene != null) {
                        sceneHost?.let { drawBackground(canvas, it) }
                        drawAt(canvas, scene, scene::drawForContrast)
                    }
                }
            }
        }, mask, withoutInk) ?: return null
        val low = ThemeColor(range.first)
        val high = ThemeColor(range.second)
        fun ratio(color: ThemeColor): Double {
            val painted = ThemeColor.argb((color.alpha * .9).toInt(), color.red, color.green, color.blue)
            val light = ColorContrast.luminance(painted)
            return when {
                light <= ColorContrast.luminance(low) -> ColorContrast.ratio(painted, low)
                light >= ColorContrast.luminance(high) -> ColorContrast.ratio(painted, high)
                else -> 1.0
            }
        }
        fun protect(value: ThemeColor?): ThemeColor? = value?.let { preferred ->
            val minimum = 5.3
            if (ratio(preferred) >= minimum) return@let preferred
            val opaque = ThemeColor(preferred.argb or 0xff000000.toInt())
            val candidates = listOfNotNull(opaque, ColorContrast.adjust(opaque, low, minimum),
                ColorContrast.adjust(opaque, high, minimum), ThemeColor.BLACK, ThemeColor.WHITE)
            candidates.firstOrNull { ratio(it) >= minimum }
                ?: preferred.takeIf { ratio(it) >= 4.5 } ?: candidates.maxByOrNull(::ratio)
        }
        val normal = protect(requested.normal ?: ThemeColor(original.defaultColor)) ?: return null
        val colors = StateValue(normal, protect(requested.pressed), protect(requested.selected),
            protect(requested.disabled), protect(requested.focused), protect(requested.windowFocused),
            protect(requested.enabledFocused)).colorList(original) ?: return null
        return PaintedBubbleInk(colors, ratio(normal) >= 4.5)
    }

    private fun darkRowShade(tint: ThemeColor, brightest: ThemeColor, minimum: Double, coverage: Double): ThemeColor {
        val white = ThemeColor.argb((coverage * 255).toInt(), 255, 255, 255)
        fun withOpacity(alpha: Int) = ThemeColor.argb(alpha, tint.red, tint.green, tint.blue)
        var low = 0
        var high = 255
        while (low < high) {
            val middle = (low + high) / 2
            val background = ColorContrast.composite(withOpacity(middle), brightest)
            if (ColorContrast.ratio(white, background) >= minimum + .5) high = middle else low = middle + 1
        }
        return withOpacity(high)
    }

    private fun textPixelRange(
        view: TextView, label: RectF, pendingGlass: (View) -> Drawable?, shadeRow: View?,
    ): BackgroundColorSample.PaintedRange? {
        if (view.width <= 0 || view.height <= 0) return null
        val point = IntArray(2).also(view::getLocationInWindow)
        val area = RectF(label).apply { offset(point[0].toFloat(), point[1].toFloat()) }
        val painted = paintedBackdrop()?.takeIf { it.isShown && it.width > 0 && it.height > 0 } ?: return null
        val chain = generateSequence<View>(view) { it.parent as? View }.toList().asReversed()
        val underlayParent = painted.parent as? View
        val layout = view.layout?.takeIf { !view.text.isNullOrEmpty() }
        val drawInk: ((Canvas) -> Unit)? = layout?.let { lines ->
            { canvas ->
                val saved = canvas.save()
                val ink = lines.paint.color
                try {
                    lines.paint.color = Color.WHITE
                    if (shadeRow != null) lines.paint.clearShadowLayer()
                    canvas.translate((point[0] + view.compoundPaddingLeft - view.scrollX).toFloat(),
                        (point[1] + view.totalPaddingTop - view.scrollY).toFloat())
                    lines.draw(canvas)
                } finally {
                    lines.paint.color = ink
                    if (shadeRow != null && view.shadowRadius > 0f) {
                        lines.paint.setShadowLayer(view.shadowRadius, view.shadowDx, view.shadowDy, view.shadowColor)
                    }
                    canvas.restoreToCount(saved)
                }
            }
        }
        fun drawAt(canvas: Canvas, host: View, draw: (Canvas) -> Unit) {
            val location = IntArray(2).also(host::getLocationInWindow)
            val saved = canvas.save()
            canvas.translate(location[0].toFloat(), location[1].toFloat())
            canvas.clipRect(0, 0, host.width, host.height)
            draw(canvas)
            canvas.restoreToCount(saved)
        }
        return sample.paintedRange(area, { canvas ->
            canvas.drawColor(fallback(view).argb)
            if (underlayParent !in chain) drawAt(canvas, painted, painted::draw)
            for (host in chain) {
                val background = pendingGlass(host) ?: host.background
                val fill = if (host === shadeRow && background is KmeerRowShade) background.drawable else background
                if (fill != null && host.width > 0 && host.height > 0) {
                    val previous = fill.copyBounds()
                    fill.setBounds(0, 0, host.width, host.height)
                    try {
                        drawAt(canvas, host, fill::draw)
                    } finally {
                        fill.bounds = previous
                    }
                }
                if (host === underlayParent) drawAt(canvas, painted, painted::draw)
            }
        }, drawInk)
    }

    fun color(view: View, requested: Int, original: Int, pendingGlass: (View) -> Drawable? = { null }): Int =
        protect(ThemeColor(requested), background(view, false, pendingGlass = pendingGlass), minimum(view))?.argb ?: original

    fun paintedColor(view: View, excluding: View? = null): ThemeColor = background(view, false, excluding) { null }

    private fun background(
        view: View, hint: Boolean, excluding: View? = null, wallpaperOnly: Boolean = false, pendingGlass: (View) -> Drawable?,
    ): ThemeColor {
        view.getLocationInWindow(targetPosition)
        val area = textArea(view, hint).also { it.offset(targetPosition[0].toFloat(), targetPosition[1].toFloat()) }
        val painted = paintedBackdrop()?.takeIf { it.width > 0 && it.height > 0 }
        val paintParent = painted?.parent as? View
        fun underlay(layer: View, paintHost: Boolean): ThemeColor? {
            layer.getLocationInWindow(sourcePosition)
            val region = RectF(area).also { it.offset(-sourcePosition[0].toFloat(), -sourcePosition[1].toFloat()) }
            return runCatching {
                if (paintHost) sample.view(layer, region)
                else (layer as? BackgroundLayerView)?.let { sample.scene(it, region) }
            }.getOrNull()?.let(::ThemeColor)
        }
        var gathered = ThemeColor.TRANSPARENT
        var sampled = false
        var current: View? = view.takeUnless { wallpaperOnly }
        while (current != null) {
            // The painted layer is a child of this parent and lies above the parent's own fill.
            if (painted != null && current === paintParent) {
                sampled = true
                underlay(painted, true)?.let { gathered = ColorContrast.composite(gathered, it) }
                if (gathered.alpha == 255) return gathered
            }
            val drawable = if (current === excluding) null else pendingGlass(current) ?: current.background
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
        if (!sampled) {
            (painted ?: wallpaper())?.let { layer ->
                underlay(layer, painted != null)?.let { gathered = ColorContrast.composite(gathered, it) }
            }
        }
        return ColorContrast.composite(gathered, fallback(view))
    }

    private fun fallback(view: View): ThemeColor {
        val attr = TypedValue()
        val dark = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val fallback = if (view.context.theme.resolveAttribute(android.R.attr.colorBackground, attr, true) &&
            attr.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT && attr.data ushr 24 == 255
        ) ThemeColor(attr.data) else if (dark) ThemeColor(0xff121212.toInt()) else ThemeColor.WHITE
        return ColorContrast.composite(themeSurface ?: fallback, fallback)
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


private fun kmeerInkForRange(
    ink: ThemeColor, darkest: ThemeColor, brightest: ThemeColor, minimum: Double, coverage: Double,
): ThemeColor? {
    fun passes(candidate: ThemeColor, limit: Double): Boolean {
        val coreInk = ThemeColor.argb((candidate.alpha * coverage).toInt(), candidate.red, candidate.green, candidate.blue)
        val luminance = ColorContrast.luminance(coreInk)
        return (luminance < ColorContrast.luminance(darkest) && ColorContrast.ratio(coreInk, darkest) >= limit) ||
            (luminance > ColorContrast.luminance(brightest) && ColorContrast.ratio(coreInk, brightest) >= limit)
    }
    if (passes(ink, minimum)) return ink
    // Keep alpha where possible. Fully opaque ink of the same hue is the next step for faint hints.
    val opaque = ThemeColor(ink.argb or 0xff000000.toInt())
    val tolerance = minimum + if (coverage >= .88) .15 else .30
    fun nearest(candidate: ThemeColor): ThemeColor? {
        val lightness = (minOf(candidate.red, candidate.green, candidate.blue) +
            maxOf(candidate.red, candidate.green, candidate.blue)) / 510.0
        fun toward(endpoint: Double): Pair<Double, ThemeColor>? {
            if (!passes(ColorContrast.lightness(candidate, endpoint), tolerance)) return null
            var failing = lightness
            var passing = endpoint
            repeat(14) {
                val middle = (failing + passing) / 2
                if (passes(ColorContrast.lightness(candidate, middle), tolerance)) passing = middle else failing = middle
            }
            return kotlin.math.abs(lightness - passing) to ColorContrast.lightness(candidate, passing)
        }
        return listOfNotNull(toward(0.0), toward(1.0)).minByOrNull { it.first }?.second
    }
    return nearest(ink) ?: if (ink.alpha < 255) nearest(opaque) else null
}
