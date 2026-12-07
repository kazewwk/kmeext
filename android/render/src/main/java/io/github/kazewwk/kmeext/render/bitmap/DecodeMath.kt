package io.github.kazewwk.kmeext.render.bitmap

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** How a decoded image will be fitted into its target box; decides how far it may be downsampled. */
enum class FitMode {
    /** Covers the box (crop): both decoded sides must stay at least as large as the scaled image. */
    FILL,

    /** Fits inside the box: the larger scale-down is allowed. */
    FIT,

    /** Drawn at its own size (tile, none): no downsampling beyond the pixel cap. */
    NATIVE,

    /** Match the target width, retaining aspect ratio for a scrolling image. */
    WIDTH,
}

/** Pure size arithmetic for decoding; JVM-tested. */
object DecodeMath {

    /** Width and height packed into one value (no allocation). */
    @JvmStatic
    fun pack(w: Int, h: Int): Long = (w.toLong() shl 32) or (h.toLong() and 0xFFFFFFFFL)

    @JvmStatic
    fun width(packed: Long): Int = (packed ushr 32).toInt()

    @JvmStatic
    fun height(packed: Long): Int = packed.toInt()

    /** Single-bitmap cap from THEME_FORMAT section 8: 1.5 x the screen's pixel count. */
    @JvmStatic
    fun maxPixels(screenW: Int, screenH: Int): Long = max(1L, screenW.toLong() * screenH.toLong() * 3L / 2L)

    /** LruCache budget: 1/8 of the per-app heap class. */
    @JvmStatic
    fun cacheBudgetBytes(memoryClassMb: Int): Int {
        val mb = if (memoryClassMb > 0) memoryClassMb else 64
        return (mb.toLong() * 1024L * 1024L / 8L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** The display scale (target / source) implied by [mode]; 1 when there is no target. */
    @JvmStatic
    fun displayScale(srcW: Int, srcH: Int, reqW: Int, reqH: Int, mode: FitMode): Double {
        if (srcW <= 0 || srcH <= 0 || reqW <= 0 || reqH <= 0 || mode == FitMode.NATIVE) return 1.0
        val sx = reqW.toDouble() / srcW
        val sy = reqH.toDouble() / srcH
        return when (mode) {
            FitMode.FILL -> max(sx, sy)
            FitMode.WIDTH -> sx
            else -> min(sx, sy)
        }
    }

    /**
     * Power-of-two `inSampleSize` for BitmapFactory: the largest that keeps the decoded image at least as
     * large as it will be displayed, then raised until the result fits [maxPixels].
     */
    @JvmStatic
    fun sampleSize(srcW: Int, srcH: Int, reqW: Int, reqH: Int, mode: FitMode, maxPixels: Long): Int {
        if (srcW <= 0 || srcH <= 0) return 1
        val scale = displayScale(srcW, srcH, reqW, reqH, mode)
        var s = 1
        if (scale < 1.0) {
            val limit = 1.0 / scale
            while (s < (1 shl 30) && s * 2.0 <= limit) s *= 2
        }
        if (maxPixels > 0) {
            while (s < (1 shl 30) && ceil(srcW.toDouble() / s) * ceil(srcH.toDouble() / s) > maxPixels) s *= 2
        }
        return s
    }

    /**
     * Exact decode size for ImageDecoder.setTargetSize: the display size (never upscaled), shrunk
     * proportionally to fit [maxPixels]. Returns [pack]ed width/height, each at least 1.
     */
    @JvmStatic
    fun targetSize(srcW: Int, srcH: Int, reqW: Int, reqH: Int, mode: FitMode, maxPixels: Long): Long {
        if (srcW <= 0 || srcH <= 0) return pack(1, 1)
        val scale = min(1.0, displayScale(srcW, srcH, reqW, reqH, mode))
        var w = max(1.0, ceil(srcW * scale - 1e-6))
        var h = max(1.0, ceil(srcH * scale - 1e-6))
        if (maxPixels > 0 && w * h > maxPixels) {
            val f = sqrt(maxPixels / (w * h))
            w = max(1.0, floor(w * f))
            h = max(1.0, floor(h * f))
            // An extremely thin image can hit the 1px minimum on one axis first.
            if (w * h > maxPixels) {
                if (w >= h) w = floor(maxPixels / h) else h = floor(maxPixels / w)
            }
        }
        return pack(w.toInt(), h.toInt())
    }

    /** Kmeer samples each source axis independently, before any display sizing. */
    fun kmeerBlurSize(srcW: Int, srcH: Int): Long = pack(max(1, srcW / 8), max(1, srcH / 8))

    /**
     * Factor by which a blurred background is decoded below its display size. Blurring hides the lost
     * detail, and a smaller bitmap keeps the CPU blur cheap: one step per 8 px of blur radius, up to 1/8.
     */
    @JvmStatic
    fun blurDownscale(blurPx: Float): Int = when {
        blurPx <= 0f -> 1
        blurPx < 8f -> 2
        blurPx < 24f -> 4
        else -> 8
    }
}
