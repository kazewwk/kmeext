package io.github.kazewwk.kmeext.render

import kotlin.math.pow

/** Wallpaper veil opacity for a sample of the visible wallpaper, in the same sRGB space as Canvas. */
object WallpaperDarkening {
    private val linear = DoubleArray(256) { channel ->
        val value = channel / 255.0
        if (value <= .04045) value / 12.92 else ((value + .055) / 1.055).pow(2.4)
    }

    enum class Limits(val mean: Double, val brightestArea: Double) {
        STANDARD(30.0, 50.0),
        ADJACENT_TO_DARK_SURFACE(22.0, 40.0),
        // Dark themes keep the artwork readable: the 2026-12-09 device run at (21, single pixel 35)
        // left the wallpaper almost entirely covered.
        THEMED(30.0, 50.0),
    }

    fun requiredAlpha(
        pixels: IntArray, exposedRegion: IntArray = IntArray(0), limits: Limits = Limits.STANDARD,
        tint: Int = 0xff000000.toInt(),
    ): Int {
        if (pixels.isEmpty()) return 0
        var lo = 0
        var hi = 255
        while (lo < hi) {
            val alpha = (lo + hi) / 2
            // Apply the brightest-2% limit to the visible opening as well as the whole frame.
            val composed = measure(pixels, alpha, tint)
            if (composed.within(limits) &&
                (exposedRegion.isEmpty() || measure(exposedRegion, alpha, tint).within(limits))) hi = alpha
            else lo = alpha + 1
        }
        return lo
    }

    data class Lightness(val mean: Double, val brightestArea: Double, val brightestPixel: Double) {
        fun within(limits: Limits): Boolean {
            if (limits == Limits.THEMED) {
                return mean in 14.0..limits.mean && brightestArea <= limits.brightestArea
            }
            return mean <= limits.mean && brightestArea <= limits.brightestArea
        }
    }

    fun measure(pixels: IntArray, alpha: Int = 0, tint: Int = 0xff000000.toInt()): Lightness {
        if (pixels.isEmpty()) return Lightness(0.0, 0.0, 0.0)
        val keep = 255 - alpha
        fun channels(value: Int) = IntArray(256) { (it * keep + value * alpha + 127) / 255 }
        val red = channels(tint shr 16 and 255)
        val green = channels(tint shr 8 and 255)
        val blue = channels(tint and 255)
        val bins = IntArray(1001)
        var sum = 0.0
        var brightestPixel = 0.0
        for (color in pixels) {
            val l = lightness(color, red, green, blue)
            sum += l
            brightestPixel = maxOf(brightestPixel, l)
            // An upper-rounded histogram keeps the brightest-region limit conservative.
            bins[kotlin.math.ceil(l * 10).toInt().coerceIn(0, 1000)]++
        }
        val area = (pixels.size * .02).coerceAtLeast(1.0)
        var remaining = area
        var brightest = 0.0
        for (bin in bins.indices.reversed()) {
            val take = minOf(remaining, bins[bin].toDouble())
            brightest += take * bin / 10
            remaining -= take
            if (remaining <= 0) break
        }
        return Lightness(sum / pixels.size, brightest / area, brightestPixel)
    }

    private fun lightness(color: Int, red: IntArray, green: IntArray, blue: IntArray): Double {
        val y = .2126 * linear[red[color shr 16 and 255]] +
            .7152 * linear[green[color shr 8 and 255]] + .0722 * linear[blue[color and 255]]
        return if (y <= .008856451679) 903.296296296 * y else 116 * Math.cbrt(y) - 16
    }
}
