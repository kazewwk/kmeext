package io.github.kazewwk.kmeext.render

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper

/** The host can change the drawable state without recoloring the theme's artwork. */
open class ArtworkDrawable(artwork: Drawable) : DrawableWrapper(artwork) {
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun setTintList(tint: ColorStateList?) = Unit
}

/** The main ink of flat artwork, allowing an accent covering up to ten percent. */
fun dominantArtworkColor(pixels: IntArray): Int? {
    val peak = pixels.maxOfOrNull(Color::alpha) ?: return null
    if (peak == 0) return null
    // Some assets use a translucent ink. Sample its solid interior at the highest alpha.
    val counts = mutableMapOf<Int, Int>()
    var total = 0
    for (pixel in pixels) {
        if (Color.alpha(pixel) == peak) {
            counts[pixel] = (counts[pixel] ?: 0) + 1
            total++
        }
    }
    return counts.maxByOrNull { it.value }?.takeIf { it.value * 10L >= total * 9L }?.key
}
