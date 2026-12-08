package io.github.kazewwk.kmeext.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.ceil

/** Uses the native glyphs and fixed-corner art drawn at the current row size. */
internal class KmeerStickerLayout(private val styles: VisualStyles) {
    private data class Padding(val original: Rect, val added: Rect = Rect(), var measured: Rect? = null)
    private val padding = WeakHashMap<View, Padding>()
    private val ornament = PixelBuffer()
    private val glyph = PixelBuffer()
    private val artwork = PixelBuffer()
    private val backdrop = PixelBuffer()
    private val origin = IntArray(2)
    private val position = IntArray(2)

    fun avoid(bubble: View, labels: List<View>, owner: View, keepInkOverArtwork: Boolean): Boolean {
        val skin = bubble.background as? KmeerBubbleDrawable ?: return false
        val limit = skin.stickerPaddingLimit() ?: return false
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
        if (pad.measured == area) return false
        pad.measured = area
        bubble.getLocationInWindow(origin)
        val text = labels.filter { it.isShown && it.width > 0 && it.height > 0 }.flatMap { label ->
            label.getLocationInWindow(position)
            glyphBounds(label).onEach { it.offset(position[0] - origin[0], position[1] - origin[1]) }
        }
        val maxTop = (limit.top - pad.added.top).coerceAtLeast(0)
        val maxBottom = (limit.bottom - pad.added.bottom).coerceAtLeast(0)
        val maxLeft = (limit.left - pad.added.left).coerceAtLeast(0)
        val maxRight = (limit.right - pad.added.right).coerceAtLeast(0)
        val canGrow = (bubble.layoutParams?.height ?: -2) < 0
        val density = bubble.resources.displayMetrics.density
        val room = visibleBodyInsets(skin, area, text, ceil(10 * density).toInt(), ceil(7 * density).toInt())
        val left = room.left.coerceAtMost(maxLeft)
        val right = room.right.coerceAtMost(maxRight)
        val minTop = room.top.coerceAtMost(maxTop)
        val minBottom = room.bottom.coerceAtMost(maxBottom)
        var top = minTop
        var bottom = minBottom
        var needsBodyClearance = false
        val initial = ornament.read(area.width(), area.height()) { canvas ->
            canvas.translate(-area.left.toFloat(), -area.top.toFloat())
            skin.drawStickerMask(canvas, area)
        }
        val horizontal = if (maxLeft > 0 || maxRight > 0) horizontalClearance(text, area, initial) else 0 to 0
        // A short NinePatch expands its compressed fixed corners along with the padding.
        // Measure that growth here before asking the host for a single new layout pass.
        while (top < maxTop || bottom < maxBottom) {
            val grown = Rect(area)
            if (canGrow) grown.bottom += top + bottom
            val art = ornament.read(grown.width(), grown.height()) { canvas ->
                canvas.translate(-grown.left.toFloat(), -grown.top.toFloat())
                skin.drawStickerMask(canvas, grown)
            }
            val extra = clearance(text, grown, art, top)
            val cover = if (keepInkOverArtwork) {
                val pixels = artwork.read(grown.width(), grown.height()) { canvas ->
                    canvas.translate(-grown.left.toFloat(), -grown.top.toFloat())
                    skin.drawArtworkAt(canvas, grown)
                }
                bodyClearance(text, grown, pixels, top)
            } else 0 to 0
            if (cover.first > 0 || cover.second > 0) needsBodyClearance = true
            val nextTop = minOf(maxTop, top + maxOf(extra.first, cover.first))
            val nextBottom = minOf(maxBottom, bottom + maxOf(extra.second, cover.second))
            if (nextTop == top && nextBottom == bottom) break
            top = nextTop
            bottom = nextBottom
        }
        val horizontalCost = maxOf(0, horizontal.first - left) + maxOf(0, horizontal.second - right)
        val verticalCost = top - minTop + bottom - minBottom
        val fitsHorizontally = horizontal != (0 to 0) && horizontal.first <= maxLeft && horizontal.second <= maxRight
        val useHorizontal = fitsHorizontally && !needsBodyClearance && (verticalCost == 0 || horizontalCost < verticalCost)
        val extraLeft = if (useHorizontal) maxOf(left, horizontal.first) else left
        val extraRight = if (useHorizontal) maxOf(right, horizontal.second) else right
        val extraTop = if (useHorizontal) minTop else top
        val extraBottom = if (useHorizontal) minBottom else bottom
        if (extraLeft + extraTop + extraRight + extraBottom == 0) return false
        pad.added.left += extraLeft
        pad.added.top += extraTop
        pad.added.right += extraRight
        pad.added.bottom += extraBottom
        pad.measured = null
        owner.setPadding(pad.original.left + pad.added.left, pad.original.top + pad.added.top,
            pad.original.right + pad.added.right, pad.original.bottom + pad.added.bottom)
        return true
    }

    private fun visibleBodyInsets(
        skin: KmeerBubbleDrawable, area: Rect, ink: List<Rect>, horizontal: Int, vertical: Int,
    ): Rect {
        val glyphs = Rect()
        ink.forEach(glyphs::union)
        if (glyphs.isEmpty) return Rect()
        val width = area.width()
        val height = area.height()
        val pixels = artwork.read(width, height) { canvas ->
            canvas.translate(-area.left.toFloat(), -area.top.toFloat())
            skin.drawBodyMask(canvas, area)
        }
        val body = Rect()
        for (index in 0 until width * height) {
            if (Color.alpha(pixels[index]) < 128) continue
            val x = area.left + index % width
            val y = area.top + index / width
            body.union(x, y, x + 1, y + 1)
        }
        if (body.isEmpty) return Rect()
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

    private fun bodyClearance(text: List<Rect>, area: Rect, pixels: IntArray, shift: Int): Pair<Int, Int> {
        val width = area.width()
        val height = area.height()
        var top = 0
        var bottom = 0
        for (line in text) {
            val from = (line.left - area.left).coerceAtLeast(0)
            val to = (line.right - area.left).coerceAtMost(width)
            val first = line.top + shift - area.top
            val last = line.bottom + shift - area.top - 1
            for (x in from until to) {
                val center = height / 2
                if (Color.alpha(pixels[center * width + x]) == 0) continue
                if (first < center && (first < 0 || Color.alpha(pixels[first * width + x]) == 0)) {
                    val edge = (maxOf(first, 0)..center).first { Color.alpha(pixels[it * width + x]) > 0 }
                    top = maxOf(top, edge - first)
                }
                if (last > center && (last >= height || Color.alpha(pixels[last * width + x]) == 0)) {
                    val edge = (minOf(last, height - 1) downTo center).first { Color.alpha(pixels[it * width + x]) > 0 }
                    bottom = maxOf(bottom, last - edge)
                }
            }
        }
        return top to bottom
    }

    private fun horizontalClearance(text: List<Rect>, area: Rect, art: IntArray): Pair<Int, Int> {
        var left = 0
        var right = 0
        for (line in text) {
            val x = (line.left - area.left).coerceAtLeast(0) until (line.right - area.left).coerceAtMost(area.width())
            val y = (line.top - area.top).coerceAtLeast(0) until (line.bottom - area.top).coerceAtMost(area.height())
            for (row in y) {
                val offset = row * area.width()
                for (column in x) {
                    val pixel = art[offset + column]
                    if (Color.alpha(pixel) < 96) continue
                    if (Color.green(pixel) >= 192) left = maxOf(left, area.left + column + 1 - line.left)
                    if (Color.green(pixel) <= 64) right = maxOf(right, line.right - area.left - column)
                }
            }
        }
        return left to right
    }

    private fun glyphBounds(view: View): List<Rect> {
        val textView = view as? TextView
        // A native voice control draws its waveform as a TextView compound drawable.
        val layout = textView?.takeUnless { it.compoundDrawables.any { icon -> icon != null } }?.layout
        val width = view.width
        val height = view.height
        val hostPainter = if (layout == null) HostGlyphPainter.forView(view) else null
        var inkOnly = layout != null
        val ink = glyph.read(width, height) { canvas ->
            if (layout == null) {
                inkOnly = hostPainter?.paint(view, canvas) == true
                if (!inkOnly) view.draw(canvas)
            } else {
                val prior = layout.paint.color
                try {
                    layout.paint.color = Color.WHITE
                    canvas.translate((textView.compoundPaddingLeft - view.scrollX).toFloat(),
                        (textView.totalPaddingTop - view.scrollY).toFloat())
                    layout.draw(canvas)
                } finally {
                    layout.paint.color = prior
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

/** Draw the custom text widget's ink on transparency without including its parent or bubble skin. */
internal class HostGlyphPainter private constructor(private val draw: java.lang.reflect.Method) {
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
                        .getOrNull()?.let(::HostGlyphPainter)
                }
        }
    }
}
