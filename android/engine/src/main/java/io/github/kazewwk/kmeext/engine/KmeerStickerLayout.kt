package io.github.kazewwk.kmeext.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import io.github.kazewwk.kmeext.render.KmeerBubbleEdges
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.ceil

/** Uses the native glyphs and fixed-corner art drawn at the current row size. */
internal class KmeerStickerLayout(private val styles: VisualStyles) {
    private data class Padding(
        val original: Rect, val added: Rect = Rect(), var measured: Rect? = null,
        var remaining: Rect? = null,
        var availableInkWidth: Int? = null, val lastGrowth: Rect = Rect(), var lastArea: Rect? = null,
    )
    private val padding = WeakHashMap<View, Padding>()
    private val ornament = PixelBuffer()
    private val glyph = PixelBuffer()
    private val edges = KmeerBubbleEdges()
    private val backdrop = PixelBuffer()
    private val origin = IntArray(2)
    private val position = IntArray(2)

    fun avoid(bubble: View, labels: List<View>, owner: View, remeasureInk: Boolean): Boolean {
        val skin = bubble.background as? KmeerBubbleDrawable ?: return false
        if (bubble.width <= 0 || bubble.height <= 0 || bubble.isLayoutRequested) return false
        if (skin.bounds.width() != bubble.width || skin.bounds.height() != bubble.height) {
            skin.setBounds(0, 0, bubble.width, bubble.height)
        }
        val area = skin.paintBounds.takeUnless(Rect::isEmpty) ?: return false
        val pad = padding.getOrPut(owner) {
            val original = Rect(owner.paddingLeft, owner.paddingTop, owner.paddingRight, owner.paddingBottom)
            val relative = if (owner.isPaddingRelative) owner.paddingStart to owner.paddingEnd else null
            styles.remember(owner, "kmeerStickerPadding") {
                padding.remove(it)
                if (relative == null) it.setPadding(original.left, original.top, original.right, original.bottom)
                else it.setPaddingRelative(relative.first, original.top, relative.second, original.bottom)
            }
            Padding(original)
        }
        if (!remeasureInk && pad.measured == area) return false
        pad.measured = area
        val text = textBounds(bubble, labels)
        val density = bubble.resources.displayMetrics.density
        // A reflow can place antialiased ink one pixel inward or outward after padding changes.
        val horizontalAllowance = if (skin.hasAuthoredBodyMask) 2 else 1
        val verticalAllowance = if (skin.hasAuthoredBodyMask) 6 else 1
        val room = visibleBodyInsets(skin, text,
            ceil(10 * density).toInt() + horizontalAllowance, ceil(7 * density).toInt() + verticalAllowance)
        val last = pad.remaining
        pad.remaining = room
        val previous = pad.lastArea
        pad.lastArea = area
        val inkWidth = labels.sumOf { (it.width - it.paddingLeft - it.paddingRight).coerceAtLeast(0) }
        val previousInkWidth = pad.availableInkWidth
        pad.availableInkWidth = inkWidth
        // A fixed-width host bubble can still reflow text as the inner width shrinks.
        val horizontalProgress = (previous != null && area.width() > previous.width()) ||
            (previousInkWidth != null && inkWidth in 1 until previousInkWidth)
        val heightened = previous != null && area.height() > previous.height()
        // Newly stretched cap pixels may round one pixel differently after remeasurement.
        // Stop retrying a stalled edge only when the host could not grow along that axis.
        fun attainable(needed: Int, prior: Int?, growth: Int, sizeChanged: Boolean): Int =
            if (!sizeChanged && growth > 0 && prior != null && needed >= prior) 0 else needed
        val left = attainable(room.left, last?.left, pad.lastGrowth.left, horizontalProgress)
        val right = attainable(room.right, last?.right, pad.lastGrowth.right, horizontalProgress)
        var top = attainable(room.top, last?.top, pad.lastGrowth.top, heightened)
        var bottom = attainable(room.bottom, last?.bottom, pad.lastGrowth.bottom, heightened)
        val stickerLimit = skin.stickerPaddingLimit()
        if (stickerLimit != null) {
            val maxTop = (stickerLimit.top - pad.added.top).coerceAtLeast(0)
            val maxBottom = (stickerLimit.bottom - pad.added.bottom).coerceAtLeast(0)
            val canGrowVertically = (bubble.layoutParams?.height ?: -2) < 0
            val canGrowHorizontally = (bubble.layoutParams?.width ?: -2) < 0
            val shifted = text.map { Rect(it).apply { offset(left, 0) } }
            // Keep the larger demand on each edge. Project cap growth before requesting layout.
            while (top < maxTop || bottom < maxBottom) {
                val grown = Rect(area)
                if (canGrowVertically) grown.bottom += top + bottom
                if (canGrowHorizontally) grown.right += left + right
                val art = ornament.read(grown.width(), grown.height()) { canvas ->
                    canvas.translate(-grown.left.toFloat(), -grown.top.toFloat())
                    skin.drawStickerMask(canvas, grown)
                }
                val extra = clearance(shifted, grown, art, top)
                val nextTop = maxOf(top, minOf(maxTop, top + extra.first))
                val nextBottom = maxOf(bottom, minOf(maxBottom, bottom + extra.second))
                if (nextTop == top && nextBottom == bottom) break
                top = nextTop
                bottom = nextBottom
            }
        }
        if (left + top + right + bottom == 0) return false
        pad.lastGrowth.set(left, top, right, bottom)
        pad.added.left += left
        pad.added.top += top
        pad.added.right += right
        pad.added.bottom += bottom
        pad.measured = null
        owner.setPadding(pad.original.left + pad.added.left, pad.original.top + pad.added.top,
            pad.original.right + pad.added.right, pad.original.bottom + pad.added.bottom)
        return true
    }

    fun limitExtremeInsets(bubble: View, labels: List<View>) {
        val skin = bubble.background as? KmeerBubbleDrawable ?: return
        if (!skin.needsInsetLimit || bubble.width <= 0 || bubble.height <= 0) return
        skin.setBounds(0, 0, bubble.width, bubble.height)
        val text = textBounds(bubble, labels)
        if (text.isEmpty()) return
        val padding = ceil(2 * bubble.resources.displayMetrics.density).toInt()
        val allowed = skin.extremeInsetLimit
        val relief = Rect()
        skin.relieveExtremeInsets(relief)

        // The colored footprint can move nonlinearly when Android compresses a
        // short NinePatch. Recheck its actual alpha after relieving an edge.
        while (true) {
            val bounds = skin.paintBounds.takeUnless(Rect::isEmpty) ?: return
            val alpha = ornament.read(bounds.width(), bounds.height()) { canvas ->
                canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                skin.draw(canvas)
            }
            val overflow = edgeOverflow(text, bounds, alpha, padding)
            val next = Rect(minOf(allowed.left, relief.left + overflow.left),
                minOf(allowed.top, relief.top + overflow.top),
                minOf(allowed.right, relief.right + overflow.right),
                minOf(allowed.bottom, relief.bottom + overflow.bottom))
            if (next == relief) return
            relief.set(next)
            skin.relieveExtremeInsets(relief)
        }
    }

    private fun textBounds(bubble: View, labels: List<View>): List<Rect> {
        bubble.getLocationInWindow(origin)
        return labels.filter { it.isShown && it.alpha > 0f && it.width > 0 && it.height > 0 }.flatMap { label ->
            label.getLocationInWindow(position)
            glyphBounds(label).onEach { it.offset(position[0] - origin[0], position[1] - origin[1]) }
        }
    }

    private fun edgeOverflow(text: List<Rect>, area: Rect, art: IntArray, padding: Int): Rect {
        val width = area.width()
        val height = area.height()
        val left = IntArray(height) { width }
        val right = IntArray(height)
        val top = IntArray(width) { height }
        val bottom = IntArray(width)
        for (y in 0 until height) for (x in 0 until width) {
            if (Color.alpha(art[y * width + x]) < 128) continue
            left[y] = minOf(left[y], x)
            right[y] = x + 1
            top[x] = minOf(top[x], y)
            bottom[x] = y + 1
        }
        val beyond = Rect()
        for (line in text) {
            val x1 = line.left - area.left
            val x2 = line.right - area.left
            val y1 = line.top - area.top
            val y2 = line.bottom - area.top
            beyond.left = maxOf(beyond.left, padding - x1)
            beyond.top = maxOf(beyond.top, padding - y1)
            beyond.right = maxOf(beyond.right, x2 + padding - width)
            beyond.bottom = maxOf(beyond.bottom, y2 + padding - height)
            for (y in y1.coerceIn(0, height) until y2.coerceIn(0, height)) {
                if (right[y] == 0) continue
                beyond.left = maxOf(beyond.left, left[y] + padding - x1)
                beyond.right = maxOf(beyond.right, x2 + padding - right[y])
            }
            for (x in x1.coerceIn(0, width) until x2.coerceIn(0, width)) {
                if (bottom[x] == 0) continue
                beyond.top = maxOf(beyond.top, top[x] + padding - y1)
                beyond.bottom = maxOf(beyond.bottom, y2 + padding - bottom[x])
            }
        }
        return beyond
    }

    private fun visibleBodyInsets(
        skin: KmeerBubbleDrawable, ink: List<Rect>, horizontal: Int, vertical: Int,
    ): Rect {
        val glyphs = Rect()
        ink.forEach(glyphs::union)
        val body = edges.measure(skin, glyphs, useOriginalArtwork = true) ?: return Rect()
        return Rect((horizontal + body.left - glyphs.left).coerceAtLeast(0),
            (vertical + body.top - glyphs.top).coerceAtLeast(0),
            (horizontal + glyphs.right - body.right).coerceAtLeast(0),
            (vertical + glyphs.bottom - body.bottom).coerceAtLeast(0))
    }

    private fun clearance(text: List<Rect>, area: Rect, art: IntArray, shift: Int): Pair<Int, Int> {
        var top = 0
        var bottom = 0
        for (line in text) {
            val x1 = (line.left - area.left).coerceIn(0, area.width())
            val x2 = (line.right - area.left).coerceIn(x1, area.width())
            val y1 = line.top + shift - area.top
            val y2 = line.bottom + shift - area.top
            val start = y1.coerceIn(0, area.height())
            val end = y2.coerceIn(start, area.height())
            if (x1 == x2 || start == end) continue
            fun hasInk(row: Int, upper: Boolean) = (x1 until x2).any { col ->
                val pixel = art[row * area.width() + col]
                Color.alpha(pixel) >= 96 && (if (upper) Color.red(pixel) else Color.blue(pixel)) >= 128
            }
            if ((start until end).any { hasInk(it, upper = true) }) {
                val edge = (area.height() - 1 downTo start).first { hasInk(it, upper = true) } + 1
                top = maxOf(top, edge - y1)
            }
            if ((start until end).any { hasInk(it, upper = false) }) {
                val edge = (0 until end).first { hasInk(it, upper = false) }
                bottom = maxOf(bottom, y2 - edge)
            }
        }
        return top to bottom
    }

    private fun glyphBounds(view: View): List<Rect> {
        val textView = view as? TextView
        // The native play control can also be installed as a compound drawable.
        val layout = textView?.takeUnless { it.compoundDrawables.any { icon -> icon != null } }?.layout
        val width = view.width
        val height = view.height
        val hostPainter = if (layout == null && view !is TextView) HostGlyphPainter.forView(view) else null
        var inkOnly = layout != null
        val ink = glyph.read(width, height) { canvas ->
            if (layout == null) {
                inkOnly = hostPainter?.paintOpaque(view, canvas) == true
                if (!inkOnly) view.draw(canvas)
            } else {
                val prior = android.graphics.Paint(layout.paint)
                try {
                    layout.paint.color = Color.WHITE
                    layout.paint.clearShadowLayer()
                    canvas.translate((textView.compoundPaddingLeft - view.scrollX).toFloat(),
                        (textView.totalPaddingTop - view.scrollY).toFloat())
                    layout.draw(canvas)
                } finally {
                    layout.paint.set(prior)
                }
            }
        }
        val fill = if (!inkOnly) view.background?.let { drawable -> backdrop.read(width, height, drawable::draw) }
            else null
        val regions = ArrayList<Rect>()
        var line: Rect? = null
        for (y in 0 until height) {
            var start = width
            var end = 0
            for (x in 0 until width) {
                val i = y * width + x
                if (if (fill == null) Color.alpha(ink[i]) >= 96 else differs(ink[i], fill[i])) {
                    start = minOf(start, x)
                    end = x + 1
                }
            }
            if (start == width) {
                line = null
            } else if (line == null) {
                line = Rect(start, y, end, y + 1).also { regions += it }
            } else line.union(start, y, end, y + 1)
        }
        return regions
    }

    private fun differs(a: Int, b: Int): Boolean = maxOf(abs(Color.alpha(a) - Color.alpha(b)),
        abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b))) > 24

    private class PixelBuffer {
        private var bitmap: Bitmap? = null
        private var pixels = IntArray(0)
        fun read(width: Int, height: Int, draw: (Canvas) -> Unit): IntArray {
            val image = bitmap?.takeIf { it.width >= width && it.height >= height }
                ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap = it }
            image.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(image)
            canvas.clipRect(0, 0, width, height)
            draw(canvas)
            if (pixels.size < width * height) pixels = IntArray(width * height)
            image.getPixels(pixels, 0, width, 0, 0, width, height)
            return pixels
        }
    }
}

internal class HostGlyphPainter private constructor(
    private val draw: java.lang.reflect.Method,
    private val getColor: java.lang.reflect.Method?,
    private val setColor: java.lang.reflect.Method?,
    private val getColors: java.lang.reflect.Method?,
    private val setColors: java.lang.reflect.Method?,
) {
    fun paintOpaque(view: View, canvas: Canvas): Boolean {
        val setter = setColor ?: return paint(view, canvas)
        return runCatching {
            val original = getColor?.invoke(view) as? Int ?: return paint(view, canvas)
            val colors = if (setColors != null) getColors?.invoke(view) else null
            setter.invoke(view, Color.WHITE)
            try {
                paint(view, canvas)
            } finally {
                if (colors != null) setColors?.invoke(view, colors) else setter.invoke(view, original)
            }
        }.getOrDefault(false)
    }

    fun paint(view: View, canvas: Canvas): Boolean {
        val save = canvas.save()
        try {
            canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
            return runCatching { draw.invoke(view, canvas) }.isSuccess
        } finally {
            canvas.restoreToCount(save)
        }
    }

    companion object {
        private val methods = mutableMapOf<Class<*>, HostGlyphPainter?>()

        fun forView(view: View): HostGlyphPainter? = methods.getOrPut(view.javaClass) {
            generateSequence(view.javaClass as Class<*>) { it.superclass }.takeWhile { it != View::class.java }
                .firstNotNullOfOrNull { type ->
                    runCatching { type.getDeclaredMethod("onDraw", Canvas::class.java).apply { isAccessible = true } }
                        .getOrNull()?.let { draw ->
                            fun method(name: String, vararg parameters: Class<*>) =
                                runCatching { view.javaClass.getMethod(name, *parameters) }.getOrNull()
                            HostGlyphPainter(draw, method("getCurrentTextColor"),
                                method("setTextColor", Int::class.javaPrimitiveType!!),
                                method("getTextColors"), method("setTextColor", android.content.res.ColorStateList::class.java))
                        }
                }
        }
    }
}
