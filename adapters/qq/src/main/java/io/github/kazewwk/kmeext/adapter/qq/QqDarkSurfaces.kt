package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Color
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import kotlin.math.pow

/** Shares the panel RGB between a solid page and veils with authored alpha. */
internal fun ThemeView.qqDarkPanelColor(alpha: Int = 255): Int {
    val token = model.color("surface")?.takeIf { it.alpha > 0 && qqLightness(it) in 10.0..18.0 }
    val fill = token ?: qqColorAtLightness(
        model.color("primary") ?: ThemeColor(0xffeeb3c7.toInt()), 14.0,
    )
    return Color.argb(alpha, fill.red, fill.green, fill.blue)
}

internal fun ThemeView.qqHomePanelColor(): Int = model.color("surface")?.argb?.or(Color.BLACK)
    ?: qqSurfaceColor(null, dark)

internal fun qqRaisedDarkCardColor(light: Int, panel: Int): Int {
    val backdrop = ThemeColor(panel)
    return qqColorAtLightness(ThemeColor(light or Color.BLACK), qqLightness(backdrop) + 7,
        backdrop, Color.alpha(light)).argb
}

private fun qqLightness(color: ThemeColor): Double {
    val y = ColorContrast.luminance(color)
    return if (y <= 216.0 / 24389) y * 24389 / 27 else 116 * y.pow(1.0 / 3) - 16
}

private fun qqColorAtLightness(
    hue: ThemeColor, target: Double, backdrop: ThemeColor? = null, alpha: Int = 255,
): ThemeColor {
    var low = 0.0
    var high = .5
    repeat(12) {
        val mid = (low + high) / 2
        val candidate = ColorContrast.withHsl(hue, .25, mid)
        val visible = if (backdrop != null && alpha < 255) {
            ColorContrast.composite(ThemeColor.argb(alpha, candidate.red, candidate.green, candidate.blue), backdrop)
        } else candidate
        if (qqLightness(visible) < target) low = mid else high = mid
    }
    return ColorContrast.withHsl(hue, .25, (low + high) / 2)
}
