package io.github.kazewwk.kmeext.engine

import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor

/** The same RGB is used for solid paint, elevated panels and wallpaper veils. */
fun ThemeView.darkPanelColor(light: ThemeView? = null, alpha: Int = 255): Int {
    val own = model.color("surface") ?: model.color("background")
    val lightModel = light?.model ?: model
    val hue = (listOf(own?.takeIf { surfaceLightness(it) < 30 },
        lightModel.color("surface"), lightModel.color("background"), lightModel.color("primary"), model.color("primary")))
        .filterNotNull().firstOrNull(::hasHue) ?: ThemeColor(0xffba839f.toInt())
    val panel = surfaceAtLightness(hue, 15.0)
    return ThemeColor.argb(alpha, panel.red, panel.green, panel.blue).argb
}

/** Keep details on a fading wallpaper inside the same dark range before its veil settles. */
internal fun darkArtworkCeiling(panel: Int) = surfaceAtLightness(ThemeColor(panel), 29.0).argb

fun raisedDarkPanelColor(artwork: Int, panel: Int): Int {
    val base = ThemeColor(panel)
    val source = ThemeColor(artwork)
    val hue = source.takeIf(::hasHue) ?: base
    return surfaceAtLightness(hue, surfaceLightness(base) + 7, source.alpha, base).argb
}

private fun hasHue(color: ThemeColor) = color.alpha != 0 &&
    maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue) >= 3

private fun surfaceLightness(color: ThemeColor): Double {
    val y = ColorContrast.luminance(color)
    return if (y <= 216.0 / 24389) y * 24389 / 27 else 116 * Math.cbrt(y) - 16
}

private fun surfaceAtLightness(
    hue: ThemeColor, target: Double, alpha: Int = 255, backing: ThemeColor? = null,
): ThemeColor {
    fun candidate(value: Double): ThemeColor {
        val color = ColorContrast.withHsl(hue, .24, value)
        return ThemeColor.argb(alpha, color.red, color.green, color.blue)
    }
    var low = 0.0
    var high = .5
    repeat(12) {
        val middle = (low + high) / 2
        val paint = candidate(middle)
        val visible = if (backing != null) ColorContrast.composite(paint, backing) else paint
        if (surfaceLightness(visible) < target) low = middle else high = middle
    }
    return candidate((low + high) / 2)
}
