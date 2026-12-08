package io.github.kazewwk.kmeext.visuallint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.icu.text.BreakIterator
import android.text.Layout
import android.view.View
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow

private val linear = DoubleArray(256) {
    val channel = it / 255.0
    if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
}

// Native software composition can round the same channel differently after a layer is restored.
internal fun pixelsVisiblyDiffer(first: Int, second: Int, tolerance: Int = 1): Boolean =
    first != second && (abs(Color.red(first) - Color.red(second)) > tolerance ||
        abs(Color.green(first) - Color.green(second)) > tolerance ||
        abs(Color.blue(first) - Color.blue(second)) > tolerance ||
        abs(Color.alpha(first) - Color.alpha(second)) > tolerance)

internal fun luminance(color: Int): Double =
    .2126 * linear[Color.red(color)] + .7152 * linear[Color.green(color)] + .0722 * linear[Color.blue(color)]

internal fun ratio(a: Int, b: Int): Double {
    val first = luminance(a)
    val second = luminance(b)
    return (maxOf(first, second) + .05) / (minOf(first, second) + .05)
}

internal fun lightness(color: Int): Double = luminance(color).let {
    if (it <= 216.0 / 24389) it * (24389.0 / 27) else 116 * Math.cbrt(it) - 16
}

internal fun chromaDistance(first: Int, second: Int): Double {
    fun ab(color: Int): Pair<Double, Double> {
        val r = linear[Color.red(color)]
        val g = linear[Color.green(color)]
        val b = linear[Color.blue(color)]
        fun lab(value: Double) = if (value > 216.0 / 24389) Math.cbrt(value) else (24389.0 / 27 * value + 16) / 116
        val y = lab(.2126729 * r + .7151522 * g + .0721750 * b)
        return 500 * (lab((.4124564 * r + .3575761 * g + .1804375 * b) / .95047) - y) to
            200 * (y - lab((.0193339 * r + .1191920 * g + .9503041 * b) / 1.08883))
    }
    val (a1, b1) = ab(first)
    val (a2, b2) = ab(second)
    return kotlin.math.hypot(a1 - a2, b1 - b2)
}

internal class Mask(val bounds: Rect, private val pixels: IntArray) {
    fun alpha(x: Int, y: Int): Int = Color.alpha(color(x, y))

    private fun color(x: Int, y: Int): Int =
        if (bounds.contains(x, y)) pixels[(y - bounds.top) * bounds.width() + x - bounds.left] else 0

    fun withoutColorGlyphs(probe: Mask, clusters: List<Rect>): Mask {
        var filtered: IntArray? = null
        for (cluster in clusters) {
            val area = Rect(cluster)
            if (!area.intersect(bounds)) continue
            val hasIntrinsicColor = (area.top until area.bottom).any { y ->
                (area.left until area.right).any { x ->
                    val pixel = color(x, y)
                    val r = Color.red(pixel)
                    val g = Color.green(pixel)
                    val b = Color.blue(pixel)
                    Color.alpha(pixel) >= 96 && pixel == probe.color(x, y) &&
                        maxOf(r, g, b) - minOf(r, g, b) >= 16
                }
            }
            if (!hasIntrinsicColor) continue
            val result = filtered ?: pixels.copyOf().also { filtered = it }
            for (y in area.top until area.bottom) for (x in area.left until area.right) {
                if (color(x, y) == probe.color(x, y)) {
                    result[(y - bounds.top) * bounds.width() + x - bounds.left] = 0
                }
            }
        }
        return filtered?.let { Mask(bounds, it) } ?: this
    }

    fun withoutOpaqueCover(covers: List<Mask>): Mask {
        var filtered: IntArray? = null
        for (cover in covers) {
            val area = Rect(bounds)
            if (!area.intersect(cover.bounds)) continue
            for (y in area.top until area.bottom) for (x in area.left until area.right) {
                if (cover.alpha(x, y) != 255 || alpha(x, y) == 0) continue
                val result = filtered ?: pixels.copyOf().also { filtered = it }
                result[(y - bounds.top) * bounds.width() + x - bounds.left] = 0
            }
        }
        return filtered?.let { Mask(bounds, it) } ?: this
    }

    fun hasChromaticStrokes(): Boolean {
        val hsv = FloatArray(3)
        var opaque = 0
        var chromatic = 0
        for (color in pixels) {
            if (Color.alpha(color) < 224) continue
            opaque++
            Color.colorToHSV(color, hsv)
            if (hsv[1] >= .18f && hsv[2] >= .12f) chromatic++
        }
        return chromatic >= maxOf(3, opaque / 20)
    }

    fun strokesOnPlate(): Mask? {
        val perimeter = mutableMapOf<Int, Int>()
        var rim = 0
        var opaque = 0
        for (y in bounds.top until bounds.bottom) for (x in bounds.left until bounds.right) {
            val pixel = color(x, y)
            if (Color.alpha(pixel) < 224) continue
            opaque++
            if (directions.any { (dx, dy) -> alpha(x + dx, y + dy) < 224 }) {
                val swatch = pixel and 0x00fcfcfc
                perimeter[swatch] = (perimeter[swatch] ?: 0) + 1
                rim++
            }
        }
        val backing = perimeter.maxByOrNull { it.value } ?: return null
        if (backing.value * 4 < rim * 3) return null
        val strokes = IntArray(pixels.size)
        var marks = 0
        for (i in pixels.indices) {
            val pixel = pixels[i]
            if (Color.alpha(pixel) >= 224 && (
                    abs(Color.red(pixel) - Color.red(backing.key)) > 4 ||
                    abs(Color.green(pixel) - Color.green(backing.key)) > 4 ||
                    abs(Color.blue(pixel) - Color.blue(backing.key)) > 4)
            ) {
                strokes[i] = pixel
                marks++
            }
        }
        return if (marks in maxOf(4, opaque / 50)..(opaque / 2)) Mask(bounds, strokes) else null
    }

    fun ink(box: Rect = bounds, minAlpha: Int = 1): Rect {
        var left = box.right
        var top = box.bottom
        var right = box.left
        var bottom = box.top
        for (y in box.top until box.bottom) for (x in box.left until box.right) {
            if (alpha(x, y) < minAlpha) continue
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x + 1)
            bottom = maxOf(bottom, y + 1)
        }
        return if (left < right && top < bottom) Rect(left, top, right, bottom) else Rect()
    }

    companion object {
        fun draw(box: Rect, block: (Canvas) -> Unit): Mask {
            if (box.isEmpty) return Mask(box, IntArray(0))
            val bitmap = Bitmap.createBitmap(box.width(), box.height(), Bitmap.Config.ARGB_8888)
            return try {
                block(Canvas(bitmap).apply { translate(-box.left.toFloat(), -box.top.toFloat()) })
                Mask(box, Pixels(bitmap).data)
            } finally {
                bitmap.recycle()
            }
        }
    }
}

internal fun TextView.displayLayout(): Layout? {
    if (!text.isNullOrEmpty() || hint.isNullOrEmpty()) return layout
    // TextView has a separate hint layout. It owns line breaks, gravity and ellipsis.
    return hintLayout.get(this) as? Layout ?: layout
}

private val hintLayout by lazy {
    TextView::class.java.getDeclaredField("mHintLayout").apply { isAccessible = true }
}

internal fun HostText.localLineBox(line: Int): Rect =
    Rect(kotlin.math.floor(layout.getLineLeft(line)).toInt() + left, layout.getLineTop(line) + top,
        kotlin.math.ceil(layout.getLineRight(line)).toInt() + left, layout.getLineBottom(line) + top)

internal fun TextView.hostText(layout: Layout): HostText =
    HostText(this, layout, compoundPaddingLeft - scrollX, layout.textTop(this) - scrollY)

private fun Layout.textTop(view: TextView): Int {
    val available = view.height - view.extendedPaddingTop - view.extendedPaddingBottom
    val slack = (available - height).coerceAtLeast(0)
    return view.extendedPaddingTop + when (view.gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK) {
        android.view.Gravity.CENTER_VERTICAL -> slack / 2
        android.view.Gravity.BOTTOM -> slack
        else -> 0
    }
}

/** Reflow the final, padded content width with Android's actual fallback line metrics. */
internal fun HostText.fallbackHeight(ellipsized: Boolean): Int {
    val widget = view as? TextView
    val width = view.width - (widget?.compoundPaddingLeft ?: view.paddingLeft) -
        (widget?.compoundPaddingRight ?: view.paddingRight)
    if (width <= 0) return layout.height
    // A horizontally scrolling editor intentionally lays out against an unbounded width.
    val lineWidth = if (widget?.isHorizontallyScrollable == true) layout.width else minOf(width, layout.width)
    if (android.os.Build.VERSION.SDK_INT >= 35 && layout.isFallbackLineSpacingEnabled && layout.width == lineWidth) {
        return layout.height
    }
    val full = android.text.StaticLayout.Builder.obtain(layout.text, 0, layout.text.length, layout.paint, lineWidth)
        .setAlignment(layout.alignment)
        .setTextDirection(widget?.textDirectionHeuristic ?: android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR)
        .setIncludePad(widget?.includeFontPadding ?: (layout.topPadding != 0 || layout.bottomPadding != 0))
        .setLineSpacing(layout.spacingAdd, layout.spacingMultiplier)
        .setBreakStrategy(widget?.breakStrategy ?: android.text.Layout.BREAK_STRATEGY_SIMPLE)
        .setHyphenationFrequency(widget?.hyphenationFrequency ?: android.text.Layout.HYPHENATION_FREQUENCY_NONE)
        .setUseLineSpacingFromFallbacks(true)
    if (ellipsized && widget?.ellipsize != null) {
        full.setEllipsize(widget.ellipsize).setEllipsizedWidth(layout.ellipsizedWidth).setMaxLines(layout.lineCount)
    }
    return maxOf(layout.height, full.build().height)
}

internal data class TextMasks(val glyph: Mask, val contrastInk: Mask, val halo: Mask?, val reach: Int)

internal fun textMask(text: HostText, g: ViewGeometry): Mask = textMasks(text, g, includeContrast = false).glyph

internal fun textMasks(text: HostText, g: ViewGeometry, includeContrast: Boolean = true): TextMasks {
    val paint = text.layout.paint
    val original = paint.color
    val radius = paint.shadowLayerRadius
    val dx = paint.shadowLayerDx
    val dy = paint.shadowLayerDy
    val shadow = paint.shadowLayerColorLong
    val alpha = Color.alpha(paint.shadowLayerColor)
    val bounds = Rect(g.visible(text.view))
    if (includeContrast && !bounds.isEmpty) {
        val visible = Rect(bounds)
        for (line in 0 until text.layout.lineCount) {
            val lineBox = g.box(text.view, text.localLineBox(line))
            if (Rect.intersects(lineBox, visible)) {
                bounds.top = minOf(bounds.top, lineBox.top)
                bounds.bottom = maxOf(bounds.bottom, lineBox.bottom)
            }
        }
    }
    fun draw() = Mask.draw(bounds) { canvas ->
        canvas.concat(g.matrix(text.view))
        canvas.translate(text.left.toFloat(), text.top.toFloat())
        text.layout.draw(canvas)
    }
    try {
        // White supplies alpha/coverage only. Both contrast samples come from the real screenshot.
        paint.color = Color.WHITE
        paint.clearShadowLayer()
        val glyph = draw()
        val emoji = if (includeContrast) text.emojiClusters(g) else emptyList()
        val contrastInk = if (emoji.isEmpty()) glyph else {
            // Native color glyphs keep their own pixels under both paints. A monochrome fallback
            // follows the paint and still participates in the contrast check.
            paint.color = Color.BLACK
            glyph.withoutColorGlyphs(draw(), emoji)
        }
        if (!includeContrast || radius <= 0f || alpha == 0) return TextMasks(glyph, contrastInk, null, 6)
        paint.color = Color.WHITE
        paint.setShadowLayer(radius, dx, dy, Color.argb(alpha, 255, 255, 255))
        val halo = draw()
        val reach = ceil(radius * 3 + maxOf(abs(dx), abs(dy))).toInt() + 6
        return TextMasks(glyph, contrastInk, halo, reach)
    } finally {
        paint.color = original
        if (radius > 0f) paint.setShadowLayer(radius, dx, dy, shadow)
    }
}

private fun HostText.emojiClusters(g: ViewGeometry): List<Rect> {
    val value = layout.text
    fun emoji(codePoint: Int): Boolean =
        codePoint > 127 && UCharacter.hasBinaryProperty(codePoint, UProperty.EMOJI) || codePoint == 0x20e3
    if (value.codePoints().noneMatch(::emoji)) return emptyList()
    val breaks = BreakIterator.getCharacterInstance().apply { setText(value.toString()) }
    val path = Path()
    val bounds = RectF()
    val matrix = g.matrix(view)
    return buildList {
        var start = breaks.first()
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            if (value.subSequence(start, end).codePoints().anyMatch(::emoji)) {
                layout.getSelectionPath(start, end, path)
                path.offset(left.toFloat(), top.toFloat())
                path.transform(matrix)
                path.computeBounds(bounds, true)
                val rect = Rect()
                bounds.roundOut(rect)
                if (!rect.isEmpty) add(rect)
            }
            start = end
            end = breaks.next()
        }
    }
}

internal fun drawableMask(view: View, drawable: Drawable, g: ViewGeometry): Mask =
    Mask.draw(g.visible(view)) { canvas ->
        canvas.concat(g.matrix(view))
        drawable.draw(canvas)
    }

internal fun drawnImageMask(view: android.widget.ImageView, g: ViewGeometry): Mask {
    val background = view.background
    val originalAlpha = background?.alpha
    return try {
        if (background != null) background.alpha = 0
        // Some host icons replace the drawable only inside onDraw.
        Mask.draw(g.visible(view)) { canvas ->
            canvas.concat(g.matrix(view))
            view.draw(canvas)
        }
    } finally {
        if (background != null && originalAlpha != null) background.alpha = originalAlpha
    }
}

internal fun localContrast(
    pixels: Pixels, mask: Mask, area: Rect, radius: Int = 6,
    difference: (Int, Int) -> Double = ::ratio,
    searchPastGap: Boolean = true, eligible: ((Int, Int) -> Boolean)? = null,
): Double? {
    val strengths = ArrayList<Double>()
    val ink = mask.ink(area)
    if (ink.isEmpty) return null
    var peakAlpha = 0
    for (y in ink.top until ink.bottom) for (x in ink.left until ink.right) {
        peakAlpha = maxOf(peakAlpha, mask.alpha(x, y))
    }
    val coreAlpha = (peakAlpha * .82f).toInt().coerceAtLeast(1)
    for (y in ink.top until ink.bottom) for (x in ink.left until ink.right) {
        if (mask.alpha(x, y) < coreAlpha) continue
        // Find uninked pixels next to the stroke, including beyond the glyph box.
        val nearby = ArrayList<Double>(4)
        for ((dx, dy) in directions) {
            for (step in 1..radius) {
                val bx = x + dx * step
                val by = y + dy * step
                if (bx !in 0 until pixels.width || by !in 0 until pixels.height) break
                if (mask.alpha(bx, by) == 0) {
                    val accepted = eligible?.invoke(bx, by) != false
                    if (accepted) nearby += difference(pixels[x, y], pixels[bx, by])
                    if (accepted || !searchPastGap) break
                }
            }
        }
        if (nearby.isNotEmpty()) strengths += nearby.sorted()[nearby.size / 2]
    }
    if (strengths.isEmpty()) return null
    strengths.sort()
    // Ignore isolated antialiasing/noise without allowing one bright pixel to pass an unreadable run.
    return strengths[strengths.size / 5]
}

internal fun contrastOnBackdrop(pixels: Pixels, backdrop: Pixels, mask: Mask, area: Rect): Double? {
    val ink = mask.ink(area)
    if (ink.isEmpty) return null
    var peak = 0
    for (y in ink.top until ink.bottom) for (x in ink.left until ink.right) peak = maxOf(peak, mask.alpha(x, y))
    val core = (peak * .82f).toInt().coerceAtLeast(1)
    val samples = ArrayList<Double>()
    for (y in ink.top until ink.bottom) for (x in ink.left until ink.right) {
        if (mask.alpha(x, y) >= core) samples += ratio(pixels[x, y], backdrop[x, y])
    }
    samples.sort()
    return samples[samples.size / 5]
}

internal fun textBackdrop(root: View, runs: Collection<HostText>): Pixels {
    val labels = runs.mapNotNull { it.view as? TextView }
    val ink = labels.associateWith { it.textColors to it.hintTextColors }
    val shadows = labels.associateWith { it.paint.shadowLayerColorLong }
    return try {
        for (label in labels) {
            label.setTextColor(Color.TRANSPARENT)
            label.setHintTextColor(Color.TRANSPARENT)
            val paint = label.paint
            if (paint.shadowLayerRadius > 0f) {
                paint.setShadowLayer(paint.shadowLayerRadius, paint.shadowLayerDx, paint.shadowLayerDy, Color.TRANSPARENT)
            }
        }
        runs.forEach { it.suppressInk?.invoke(true) }
        val bitmap = screenshot(root)
        try { Pixels(bitmap) } finally { bitmap.recycle() }
    } finally {
        runs.forEach { it.suppressInk?.invoke(false) }
        for (label in labels) {
            val (text, hint) = ink.getValue(label)
            label.setTextColor(text)
            label.setHintTextColor(hint)
            val paint = label.paint
            if (paint.shadowLayerRadius > 0f) {
                paint.setShadowLayer(paint.shadowLayerRadius, paint.shadowLayerDx, paint.shadowLayerDy, shadows.getValue(label))
            }
        }
    }
}

private val directions = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)

internal fun fullWidthStep(pixels: Pixels, y: Int): Double {
    if (y <= 0 || y >= pixels.height) return 0.0
    var weakest = Double.POSITIVE_INFINITY
    val direction = lightness(pixels[0, y]) - lightness(pixels[0, y - 1])
    for (x in 0 until pixels.width) {
        val delta = lightness(pixels[x, y]) - lightness(pixels[x, y - 1])
        if (delta * direction <= 0) return 0.0
        weakest = minOf(weakest, abs(delta))
    }
    return weakest
}

internal fun lightRegions(pixels: Pixels, images: BooleanArray): List<Pair<Rect, Double>> {
    val threshold = (101.0 / 116).pow(3)
    val marks = BooleanArray(pixels.data.size) { !images[it] && luminance(pixels.data[it]) > threshold }
    val work = IntArray(marks.size)
    val minimum = pixels.data.size * .02
    return buildList {
        for (first in marks.indices) {
            if (!marks[first]) continue
            var count = 1
            var head = 0
            work[0] = first
            marks[first] = false
            val box = Rect(first % pixels.width, first / pixels.width, first % pixels.width + 1, first / pixels.width + 1)
            fun addNeighbor(index: Int) {
                if (index !in marks.indices || !marks[index]) return
                marks[index] = false
                work[count++] = index
            }
            while (head < count) {
                val index = work[head++]
                val x = index % pixels.width
                val y = index / pixels.width
                box.union(x, y, x + 1, y + 1)
                if (x > 0) addNeighbor(index - 1)
                if (x + 1 < pixels.width) addNeighbor(index + 1)
                addNeighbor(index - pixels.width)
                addNeighbor(index + pixels.width)
            }
            if (count >= minimum) add(box to count.toDouble() / marks.size)
        }
    }
}
