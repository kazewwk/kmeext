package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Color
import android.view.View
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState

/** Estimates a flat QQ surface under a translucent material. Shared stylers own text binding. */
internal fun qqSurfaceColor(background: Background?, dark: Boolean): Int {
    val host = if (dark) 0xff202126.toInt() else 0xfff0f0f2.toInt()
    return when (val fill = background?.forState(VisualState.NORMAL)) {
        is Background.Color -> qqComposite(fill.color.argb, host)
        is Background.MaterialFill -> qqComposite(fill.material.tint.normal?.argb ?: 0, host)
        else -> host
    }
}

/** Kmeer title bars are usually a tinted NinePatch, including in the dark host. */
internal fun QqRuntime.qqTitleSurfaceColor(bar: View, background: Background?, dark: Boolean): Int {
    val fallback = qqSurfaceColor(background, dark)
    val material = background?.forState(VisualState.NORMAL)
    val fill = (material as? Background.Image)
        ?: (material as? Background.Layers)?.layers?.firstOrNull { it is Background.Image } as? Background.Image
        ?: return fallback
    val bitmap = fill.src.normal?.let { image(bar, it)?.bitmap } ?: return fallback
    return qqComposite(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2), fallback)
}

internal fun WindowStylers.qqReadableText(view: TextView, requested: StateValue<ThemeColor>?, background: Int) =
    text(view, qqReadableStates(requested, view.currentTextColor, background))

internal fun WindowStylers.qqForwardLabels(container: View, ink: StateValue<ThemeColor>?) {
    val labels = container.tree().filterIsInstance<TextView>().filter { it.text.isNotBlank() }.toList()
    (sequenceOf(container) + labels.asSequence().flatMap { it.parents().takeWhile { parent -> parent !== container } })
        .distinct().filter { it.background != null }.forEach { background(it, Background.None) }
    for (label in labels) {
        val requested = ink ?: StateValue(ThemeColor(label.currentTextColor))
        // Forward records have no row fill. Keep the halo close to the glyphs on mixed-tone artwork.
        kmeerText(label, requested, minimumRatio = 4.5, shadowOpacity = 0xcc)
    }
}

internal fun WindowStylers.qqWallpaperTextWithShadow(label: TextView, ink: StateValue<ThemeColor>?) =
    kmeerText(label, ink ?: StateValue(ThemeColor(label.currentTextColor)), minimumRatio = 4.5)

internal fun qqReadableStates(
    requested: StateValue<ThemeColor>?, original: Int, background: Int, minimum: Double = 4.5,
): StateValue<ThemeColor> {
    fun protect(color: ThemeColor?) = color?.let { ThemeColor(qqReadableColor(it.argb, background, minimum)) }
    val state = requested ?: StateValue()
    return StateValue(protect(state.normal ?: ThemeColor(original)), protect(state.pressed), protect(state.selected),
        protect(state.disabled), protect(state.focused), protect(state.windowFocused), protect(state.enabledFocused))
}

private fun qqComposite(color: Int, background: Int): Int {
    val alpha = Color.alpha(color)
    fun blend(fg: Int, bg: Int) = (fg * alpha + bg * (255 - alpha)) / 255
    return Color.rgb(blend(Color.red(color), Color.red(background)),
        blend(Color.green(color), Color.green(background)), blend(Color.blue(color), Color.blue(background)))
}

internal fun qqReadableColor(requested: Int, background: Int, minimum: Double = 4.5): Int {
    val surface = ThemeColor(background)
    val ink = ThemeColor(requested)
    val opaque = ThemeColor(requested or 0xff000000.toInt())
    return (ColorContrast.adjust(ink, surface, minimum) ?: ColorContrast.adjust(opaque, surface, minimum)
        ?: if (ColorContrast.ratio(ThemeColor.BLACK, surface) >= minimum) ThemeColor.BLACK else ThemeColor.WHITE).argb
}
