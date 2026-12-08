package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.pow

/** Measures the first continuous painted boundary around the message's ink. */
class KmeerBubbleEdges {
    private var buffer: Bitmap? = null
    private var pixels = IntArray(0)

    /** Coordinates are relative to the owner of the bubble drawable. */
    fun measure(skin: KmeerBubbleDrawable, glyphs: Rect, useOriginalArtwork: Boolean = false): Rect? {
        val area = skin.paintBounds
        if (area.isEmpty || glyphs.isEmpty) return null
        val width = area.width()
        val height = area.height()
        val bitmap = buffer?.takeIf { it.width >= width && it.height >= height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                buffer?.recycle()
                buffer = it
            }
        if (pixels.size < width * height) pixels = IntArray(width * height)
        fun capture(draw: (Canvas) -> Unit) {
            bitmap.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bitmap)
            canvas.clipRect(0, 0, width, height)
            canvas.translate(-area.left.toFloat(), -area.top.toFloat())
            draw(canvas)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        }

        capture { skin.drawBodyMask(it, area) }
        val body = Rect()
        for (i in 0 until width * height) {
            if (Color.alpha(pixels[i]) >= 128) {
                val x = i % width
                val y = i / width
                body.union(x, y, x + 1, y + 1)
            }
        }
        if (body.isEmpty) return null
        if (skin.hasAuthoredBodyMask) {
            // Drawing artwork alone samples the fill without letters, emoji, or wallpaper.
            capture { canvas ->
                if (useOriginalArtwork) skin.drawClearanceArtwork(canvas, area) else skin.draw(canvas)
            }
            val local = Rect(glyphs).apply { offset(-area.left, -area.top) }
            innerEdges(body, local, pixels, width)
        }
        body.offset(area.left, area.top)
        return body
    }

    internal companion object {
        private const val ALPHA_STEP = 90 // ceil(0.35 × 255)
        private const val DELTA_E_SQUARED = 25 * 25
        private val linear = DoubleArray(256) { i ->
            val value = i / 255.0
            if (value <= .04045) value / 12.92 else ((value + .055) / 1.055).pow(2.4)
        }

        /** Find the first line supported by at least three fifths of the glyph edge. */
        internal fun innerEdges(body: Rect, glyphs: Rect, pixels: IntArray, stride: Int) {
            val center = pixels[body.centerY() * stride + body.centerX()]
            if (Color.alpha(center) < 128) return
            val fill = lab(center)
            val different = HashMap<Int, Boolean>()
            fun contrasts(color: Int): Boolean = different.getOrPut(color and 0xffffff) {
                val value = lab(color)
                val dl = fill[0] - value[0]
                val da = fill[1] - value[1]
                val db = fill[2] - value[2]
                dl * dl + da * da + db * db >= DELTA_E_SQUARED
            }

            fun scan(horizontal: Boolean, step: Int): Int? {
                val from = if (horizontal) body.left else body.top
                val until = if (horizontal) body.right else body.bottom
                val middle = (from + until) / 2
                val outer = if (step < 0) from else until - 1
                val low = if (horizontal) glyphs.top else glyphs.left
                val high = if (horizontal) glyphs.bottom else glyphs.right
                val start = maxOf(low, if (horizontal) body.top else body.left)
                val end = minOf(high, if (horizontal) body.bottom else body.right)
                if (start >= end) return null
                var at = middle + step
                while (at != outer && at in from until until) {
                    var support = 0
                    for (ray in start until end) {
                        fun pixel(coordinate: Int) =
                            pixels[if (horizontal) ray * stride + coordinate else coordinate * stride + ray]
                        val color = pixel(at)
                        val alpha = Color.alpha(color)
                        if (alpha >= 128 && (contrasts(color) ||
                                abs(alpha - Color.alpha(pixel(at - step))) >= ALPHA_STEP)) {
                            support++
                        } else if (alpha < 128 && Color.alpha(pixel(at - step)) - alpha >= ALPHA_STEP) {
                            // A transparent inset counts only if this ray meets painted artwork again.
                            var outside = at + step
                            while (outside != outer && Color.alpha(pixel(outside)) < 128) outside += step
                            if (Color.alpha(pixel(outside)) >= 128) support++
                        }
                    }
                    if (support * 5 >= (end - start) * 3) {
                        // Exclude the border's first painted pixel from the readable interior.
                        return if (step < 0) at + 1 else at
                    }
                    at += step
                }
                return null
            }

            val left = scan(horizontal = true, step = -1)
            val top = scan(horizontal = false, step = -1)
            val right = scan(horizontal = true, step = 1)
            val bottom = scan(horizontal = false, step = 1)
            body.set(left ?: body.left, top ?: body.top, right ?: body.right, bottom ?: body.bottom)
        }

        private fun lab(color: Int): DoubleArray {
            val r = linear[Color.red(color)]
            val g = linear[Color.green(color)]
            val b = linear[Color.blue(color)]
            fun transform(value: Double) = if (value > .008856451679) Math.cbrt(value)
                else (903.2962963 * value + 16) / 116
            val x = transform((.4124564 * r + .3575761 * g + .1804375 * b) / .95047)
            val y = transform(.2126729 * r + .7151522 * g + .0721750 * b)
            val z = transform((.0193339 * r + .1191920 * g + .9503041 * b) / 1.08883)
            return doubleArrayOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
        }
    }
}
