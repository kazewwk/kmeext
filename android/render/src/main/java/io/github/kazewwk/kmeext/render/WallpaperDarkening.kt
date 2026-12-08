package io.github.kazewwk.kmeext.render

import kotlin.math.pow

/** Black-scrim opacity for a sample of the visible wallpaper, in the same sRGB space as Canvas. */
object WallpaperDarkening {
    private val linear = DoubleArray(256) { channel ->
        val value = channel / 255.0
        if (value <= .04045) value / 12.92 else ((value + .055) / 1.055).pow(2.4)
    }

    enum class Limits(val mean: Double, val brightestArea: Double) {
        STANDARD(30.0, 50.0),
        ADJACENT_TO_DARK_SURFACE(22.0, 40.0),
    }

    fun requiredAlpha(
        pixels: IntArray, exposedRegion: IntArray = IntArray(0), limits: Limits = Limits.STANDARD,
    ): Int {
        if (pixels.isEmpty()) return 0
        var lo = 0
        var hi = 255
        while (lo < hi) {
            val alpha = (lo + hi) / 2
            // Apply the brightest-2% limit to the visible opening as well as the whole frame.
            if (measure(pixels, alpha).within(limits) && measure(exposedRegion, alpha).within(limits)) hi = alpha
            else lo = alpha + 1
        }
        return lo
    }

    data class Lightness(val mean: Double, val brightestArea: Double) {
        fun within(limits: Limits): Boolean = mean <= limits.mean && brightestArea <= limits.brightestArea
    }

    fun measure(pixels: IntArray, alpha: Int = 0): Lightness {
        if (pixels.isEmpty()) return Lightness(0.0, 0.0)
        val keep = 255 - alpha
        val channels = IntArray(256) { (it * keep + 127) / 255 }
        val bins = IntArray(1001)
        var sum = 0.0
        for (color in pixels) {
            val l = lightness(color, channels)
            sum += l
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
        return Lightness(sum / pixels.size, brightest / area)
    }

    private fun lightness(color: Int, channels: IntArray): Double {
        val y = .2126 * linear[channels[color shr 16 and 255]] +
            .7152 * linear[channels[color shr 8 and 255]] + .0722 * linear[channels[color and 255]]
        return if (y <= .008856451679) 903.296296296 * y else 116 * Math.cbrt(y) - 16
    }
}
