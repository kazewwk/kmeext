package io.github.kazewwk.kmeext.theme.model

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** WCAG contrast on opaque surfaces, with alpha compositing and hue-preserving HSL lightness. */
object ColorContrast {
    private val linear = DoubleArray(256) {
        val value = it / 255.0
        if (value <= .04045) value / 12.92 else ((value + .055) / 1.055).pow(2.4)
    }

    fun luminance(color: ThemeColor): Double =
        .2126 * linear[color.red] + .7152 * linear[color.green] + .0722 * linear[color.blue]

    fun composite(top: ThemeColor, bottom: ThemeColor): ThemeColor {
        if (top.alpha == 255) return top
        if (top.alpha == 0) return bottom
        val front = top.alpha / 255.0
        val back = (1 - front) * bottom.alpha / 255.0
        val alpha = front + back
        fun channel(a: Int, b: Int) = ((a * front + b * back) / alpha).roundToInt()
        return ThemeColor.argb((alpha * 255).roundToInt(),
            channel(top.red, bottom.red), channel(top.green, bottom.green), channel(top.blue, bottom.blue))
    }

    fun ratio(foreground: ThemeColor, background: ThemeColor): Double {
        val a = luminance(composite(foreground, background))
        val b = luminance(background)
        return (maxOf(a, b) + .05) / (minOf(a, b) + .05)
    }

    fun adjust(foreground: ThemeColor, background: ThemeColor, minimum: Double): ThemeColor? {
        if (ratio(foreground, background) >= minimum) return foreground
        val hsl = hsl(foreground)
        fun toward(endpoint: Double): Pair<Double, ThemeColor>? {
            if (ratio(atLightness(foreground, hsl, endpoint), background) < minimum) return null
            var tooClose = hsl.lightness
            var passing = endpoint
            repeat(14) {
                val candidate = (tooClose + passing) / 2
                if (ratio(atLightness(foreground, hsl, candidate), background) >= minimum) passing = candidate
                else tooClose = candidate
            }
            return abs(passing - hsl.lightness) to atLightness(foreground, hsl, passing)
        }
        return listOfNotNull(toward(0.0), toward(1.0)).minByOrNull { it.first }?.second
    }

    fun lightness(color: ThemeColor, value: Double): ThemeColor = atLightness(color, hsl(color), value)

    fun withHsl(color: ThemeColor, saturation: Double, lightness: Double): ThemeColor =
        atLightness(color, hsl(color).copy(saturation = saturation), lightness)

    private data class Hsl(val hue: Double, val saturation: Double, val lightness: Double)

    private fun hsl(color: ThemeColor): Hsl {
        val r = color.red / 255.0
        val g = color.green / 255.0
        val b = color.blue / 255.0
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val difference = max - min
        val lightness = (max + min) / 2
        if (difference == 0.0) return Hsl(0.0, 0.0, lightness)
        val sector = when (max) {
            r -> (g - b) / difference
            g -> (b - r) / difference + 2
            else -> (r - g) / difference + 4
        }
        return Hsl((sector + 6) % 6, difference / (1 - abs(2 * lightness - 1)), lightness)
    }

    private fun atLightness(color: ThemeColor, hsl: Hsl, lightness: Double): ThemeColor {
        val chroma = (1 - abs(2 * lightness - 1)) * hsl.saturation
        val offset = lightness - chroma / 2
        fun channel(shift: Int): Int {
            val sector = (shift + hsl.hue) % 6
            val value = (offset + chroma * maxOf(0.0, minOf(sector, 4 - sector, 1.0))).coerceIn(0.0, 1.0)
            return (value * 255).roundToInt()
        }
        return ThemeColor.argb(color.alpha, channel(2), channel(0), channel(4))
    }
}
