package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.NinePatch
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.NinePatchDrawable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil

/** Stretch guides are alternating inclusive starts and exclusive ends in the borderless bitmap. */
data class NinePatchGuides(val xDivs: IntArray, val yDivs: IntArray, val padding: Rect)

object NinePatchFactory {
    private const val HEADER = 32

    fun create(
        bitmap: Bitmap, uncompiled: Boolean = false, insets: Rect? = null, autoNinePatch: Boolean = false,
        recolor: ((Bitmap, NinePatchGuides) -> Bitmap)? = null,
    ): NinePatchDrawable? = createPatch(bitmap, uncompiled, insets, autoNinePatch, 1f, false, recolor)

    /** Fit fixed artwork uniformly when a chrome slot is smaller than either fixed axis. */
    fun createFitted(
        bitmap: Bitmap, uncompiled: Boolean = false, insets: Rect? = null, autoNinePatch: Boolean = false,
        recolor: ((Bitmap, NinePatchGuides) -> Bitmap)? = null,
    ): Drawable? {
        var fixedWidth = 0
        var fixedHeight = 0
        var sourceWidth = 0
        var sourceHeight = 0
        val patch = createPatch(bitmap, uncompiled, insets, autoNinePatch, 1f, false, recolor) { image, guides ->
            fun fixed(size: Int, divs: IntArray) =
                size - divs.indices.step(2).sumOf { divs[it + 1] - divs[it] }
            sourceWidth = image.width
            sourceHeight = image.height
            fixedWidth = fixed(sourceWidth, guides.xDivs)
            fixedHeight = fixed(sourceHeight, guides.yDivs)
            null
        } ?: return null
        if (sourceWidth <= 0 || fixedWidth == 0 && fixedHeight == 0) return patch
        val nominalWidth = ceil(fixedWidth * patch.intrinsicWidth.toFloat() / sourceWidth)
        val nominalHeight = ceil(fixedHeight * patch.intrinsicHeight.toFloat() / sourceHeight)
        return FittedNinePatch(patch, nominalWidth, nominalHeight)
    }

    private class FittedNinePatch(
        patch: NinePatchDrawable,
        private val fixedWidth: Float,
        private val fixedHeight: Float,
    ) : DrawableWrapper(patch) {
        private var scale = 1f

        override fun onBoundsChange(bounds: Rect) {
            scale = if (bounds.isEmpty) 1f else
                minOf(1f, bounds.width() / fixedWidth, bounds.height() / fixedHeight)
            if (scale == 1f) {
                super.onBoundsChange(bounds)
            } else {
                drawable?.setBounds(0, 0, ceil(bounds.width() / scale).toInt(), ceil(bounds.height() / scale).toInt())
            }
        }

        override fun draw(canvas: Canvas) {
            if (scale == 1f) {
                super.draw(canvas)
                return
            }
            val save = canvas.save()
            try {
                canvas.clipRect(bounds)
                canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
                canvas.scale(scale, scale)
                super.draw(canvas)
            } finally {
                canvas.restoreToCount(save)
            }
        }

        // Each installation tracks its own bounds and scale.
        override fun getConstantState(): ConstantState? = null
    }

    /** Build the same artwork while keeping the bitmap's content hints out of host measurement. */
    fun createKmeer(
        bitmap: Bitmap, scale: Float = 1f, insets: Rect? = null,
        recolor: ((Bitmap, NinePatchGuides) -> Bitmap)? = null,
        inspect: ((Bitmap, NinePatchGuides) -> Rect?)? = null,
    ): NinePatchDrawable? = createPatch(bitmap, false, insets, true, scale, true, recolor, inspect)

    private fun createPatch(
        bitmap: Bitmap, uncompiled: Boolean, insets: Rect?, autoNinePatch: Boolean,
        scale: Float, hostPadding: Boolean, recolor: ((Bitmap, NinePatchGuides) -> Bitmap)?,
        inspect: ((Bitmap, NinePatchGuides) -> Rect?)? = null,
    ): NinePatchDrawable? {
        fun painted(original: Bitmap, chunk: ByteArray, guides: NinePatchGuides): NinePatchDrawable {
            val crop = inspect?.invoke(original, guides)
            val image = recolor?.invoke(original, guides) ?: original
            val colors = if (image === original) chunk else buildChunk(image.width, image.height, guides)
            return makeScaled(image, colors, guides, if (hostPadding) Rect() else guides.padding, scale, crop)
        }
        val compiled = bitmap.ninePatchChunk
        if (compiled != null && NinePatch.isNinePatchChunk(compiled)) {
            val guides = parseChunk(compiled)
            if (guides != null && validDivs(guides.xDivs, bitmap.width) && validDivs(guides.yDivs, bitmap.height) &&
                validPadding(guides.padding, bitmap.width, bitmap.height)) {
                val count = segments(guides.xDivs, bitmap.width) * segments(guides.yDivs, bitmap.height)
                if (hostPadding || compiled[3].toInt() == count) return painted(bitmap, compiled, guides)
                // Kmeer can include a redundant color cell at a stretch guide on the edge.
                if (autoNinePatch && count in 1..127) {
                    return painted(bitmap, buildChunk(bitmap.width, bitmap.height, guides), guides)
                }
            }
            // The platform may accept artwork whose metadata cannot be used for clearance.
            if (hostPadding) return make(bitmap, compiled, Rect())
            if (!autoNinePatch) return null
        }
        return try {
            val image: Bitmap
            val guides: NinePatchGuides
            val border = when {
                uncompiled || hostPadding -> readBorder(bitmap)
                autoNinePatch && hasTransparentCorners(bitmap) -> readBorder(bitmap)
                else -> null
            }
            if (border != null) {
                guides = border
                image = Bitmap.createBitmap(bitmap, 1, 1, bitmap.width - 2, bitmap.height - 2)
            } else {
                if (uncompiled && !autoNinePatch) return null
                image = bitmap
                val fixed = insets ?: return null
                guides = NinePatchGuides(intArrayOf(fixed.left, image.width - fixed.right),
                    intArrayOf(fixed.top, image.height - fixed.bottom), Rect(fixed))
            }
            painted(image, buildChunk(image.width, image.height, guides), guides)
        } catch (e: IllegalArgumentException) {
            RenderLog.w("Invalid NinePatch guides", e)
            null
        }
    }

    internal fun stickerMask(image: Bitmap, guides: NinePatchGuides, scale: Float, crop: Rect?): NinePatchDrawable =
        makeScaled(image, buildChunk(image.width, image.height, guides), guides, Rect(), scale, crop)

    private fun makeScaled(
        image: Bitmap, chunk: ByteArray, guides: NinePatchGuides, padding: Rect, scale: Float, crop: Rect?,
    ): NinePatchDrawable {
        if (crop != null) {
            val cropped = Bitmap.createBitmap(image, crop.left, crop.top, crop.width(), crop.height())
            val bounds = NinePatchGuides(guides.xDivs.map { it - crop.left }.toIntArray(),
                guides.yDivs.map { it - crop.top }.toIntArray(), Rect())
            return makeScaled(cropped, buildChunk(cropped.width, cropped.height, bounds), bounds, padding, scale, null)
        }
        if (scale == 1f) return make(image, chunk, padding)
        val width = (image.width * scale).toInt().coerceAtLeast(1)
        val height = (image.height * scale).toInt().coerceAtLeast(1)
        fun scaled(divs: IntArray, limit: Int) = divs.mapIndexed { index, value ->
            val coordinate = (value * scale).toInt()
            if (index % 2 == 1) maxOf(coordinate, (divs[index - 1] * scale).toInt() + 1).coerceAtMost(limit)
            else coordinate
        }.toIntArray()
        return try {
            val next = NinePatchGuides(scaled(guides.xDivs, width), scaled(guides.yDivs, height), padding)
            val scaledChunk = buildChunk(width, height, next)
            make(Bitmap.createScaledBitmap(image, width, height, true), scaledChunk, padding)
        } catch (_: IllegalArgumentException) {
            make(image, chunk, padding)
        }
    }

    private fun make(bitmap: Bitmap, chunk: ByteArray, padding: Rect): NinePatchDrawable =
        NinePatchDrawable(null, bitmap, chunk, padding, null)

    private fun hasTransparentCorners(bitmap: Bitmap): Boolean {
        val right = bitmap.width - 1
        val bottom = bitmap.height - 1
        return bitmap.getPixel(0, 0) ushr 24 == 0 && bitmap.getPixel(right, 0) ushr 24 == 0 &&
            bitmap.getPixel(0, bottom) ushr 24 == 0 && bitmap.getPixel(right, bottom) ushr 24 == 0
    }

    fun readBorder(bitmap: Bitmap): NinePatchGuides? {
        if (bitmap.width < 3 || bitmap.height < 3) return null
        val w = bitmap.width - 2
        val h = bitmap.height - 2
        val x = runs(w) { bitmap.getPixel(it + 1, 0) }
        val y = runs(h) { bitmap.getPixel(0, it + 1) }
        if (x.isEmpty() || y.isEmpty()) return null
        val contentX = runs(w) { bitmap.getPixel(it + 1, h + 1) }
        val contentY = runs(h) { bitmap.getPixel(w + 1, it + 1) }
        // Match aapt's default on either axis when the content tick is omitted.
        val padX = if (contentX.isEmpty()) x else contentX
        val padY = if (contentY.isEmpty()) y else contentY
        return NinePatchGuides(x, y, Rect(padX[0], padY[0], w - padX[1], h - padY[1]))
    }

    private inline fun runs(size: Int, pixel: (Int) -> Int): IntArray {
        val startsAndEnds = ArrayList<Int>()
        var black = false
        for (index in 0 until size) {
            val mark = pixel(index) == 0xff000000.toInt()
            if (mark != black) startsAndEnds.add(index)
            black = mark
        }
        if (black) startsAndEnds.add(size)
        return startsAndEnds.toIntArray()
    }

    fun buildChunk(width: Int, height: Int, guides: NinePatchGuides): ByteArray {
        val (x, y, padding) = guides
        require(validDivs(x, width) && validDivs(y, height))
        require(validPadding(padding, width, height))
        val colorCount = segments(x, width) * segments(y, height)
        require(colorCount in 1..127)
        return ByteBuffer.allocate(HEADER + 4 * (x.size + y.size + colorCount))
            .order(ByteOrder.nativeOrder()).apply {
                put(1) // Deserialized chunks from BitmapFactory are in native byte order.
                put(x.size.toByte())
                put(y.size.toByte())
                put(colorCount.toByte())
                putInt(HEADER)
                putInt(HEADER + 4 * x.size)
                putInt(padding.left)
                putInt(padding.right)
                putInt(padding.top)
                putInt(padding.bottom)
                putInt(HEADER + 4 * (x.size + y.size))
                for (value in x) putInt(value)
                for (value in y) putInt(value)
                repeat(colorCount) { putInt(1) } // Res_png_9patch::NO_COLOR
            }.array()
    }

    fun parseChunk(chunk: ByteArray): NinePatchGuides? {
        if (chunk.size < HEADER) return null
        val bytes = ByteBuffer.wrap(chunk).order(ByteOrder.nativeOrder())
        if (bytes.get().toInt() != 1) return null
        val nx = bytes.get().toInt()
        val ny = bytes.get().toInt()
        val colors = bytes.get().toInt()
        if (nx < 2 || ny < 2 || nx % 2 != 0 || ny % 2 != 0 || colors <= 0 ||
            chunk.size != HEADER + 4 * (nx + ny + colors)) return null
        bytes.position(12)
        val left = bytes.int
        val right = bytes.int
        val top = bytes.int
        val bottom = bytes.int
        bytes.position(HEADER)
        val x = IntArray(nx) { bytes.int }
        val y = IntArray(ny) { bytes.int }
        val padding = Rect(left, top, right, bottom)
        if (!validDivs(x, Int.MAX_VALUE) || !validDivs(y, Int.MAX_VALUE) ||
            !validPadding(padding, Int.MAX_VALUE, Int.MAX_VALUE)) return null
        return NinePatchGuides(x, y, padding)
    }

    private fun validDivs(divs: IntArray, length: Int): Boolean {
        if (divs.size !in 2..126 || divs.size % 2 != 0 || divs.first() < 0 || divs.last() > length) return false
        for (i in 1 until divs.size) if (divs[i] <= divs[i - 1]) return false
        return true
    }

    private fun validPadding(padding: Rect, width: Int, height: Int): Boolean =
        padding.left >= 0 && padding.right >= 0 && padding.top >= 0 && padding.bottom >= 0 &&
            padding.left.toLong() + padding.right <= width && padding.top.toLong() + padding.bottom <= height

    private fun segments(divs: IntArray, length: Int): Int =
        divs.size + 1 - (if (divs.first() == 0) 1 else 0) - (if (divs.last() == length) 1 else 0)
}
