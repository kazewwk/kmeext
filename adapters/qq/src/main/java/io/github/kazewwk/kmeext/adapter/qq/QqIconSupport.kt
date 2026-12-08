package io.github.kazewwk.kmeext.adapter.qq

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import kotlin.math.abs

/** Tune a flat action plate independently of the author's artwork painted on it. */
internal fun Drawable.qqReadableOperationPlate(resources: Resources, themeSurface: Int): Drawable {
    val source = (this as? BitmapDrawable)?.bitmap ?: return this
    if (source.config == Bitmap.Config.HARDWARE) return this
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val palette = mutableMapOf<Int, Int>()
    var opaque = 0
    for (color in pixels) {
        if (Color.alpha(color) < 245) continue
        opaque++
        val key = color and 0xfffcfcfc.toInt()
        palette[key] = (palette[key] ?: 0) + 1
    }
    val plate = palette.maxByOrNull { it.value } ?: return this
    if (plate.value < opaque / 2) return this
    fun nearPlate(color: Int) = abs(Color.red(color) - Color.red(plate.key)) <= 8 &&
        abs(Color.green(color) - Color.green(plate.key)) <= 8 &&
        abs(Color.blue(color) - Color.blue(plate.key)) <= 8
    val mark = palette.entries.filterNot { nearPlate(it.key) }.maxByOrNull { it.value } ?: return this
    val surface = ThemeColor(plate.key)
    if (mark.value < opaque / 50 || ColorContrast.ratio(ThemeColor(mark.key), surface) >= 3.0) return this
    val neutral = maxOf(surface.red, surface.green, surface.blue) -
        minOf(surface.red, surface.green, surface.blue) < 12
    val preferred = if (neutral) ColorContrast.withHsl(ThemeColor(themeSurface), .24, .55) else surface
    val backing = qqReadableColor(preferred.argb, mark.key, 3.6)
    for (i in pixels.indices) {
        val color = pixels[i]
        if (Color.alpha(color) > 0 && nearPlate(color)) {
            pixels[i] = (color and 0xff000000.toInt()) or (backing and 0xffffff)
        }
    }
    val composed = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    composed.density = source.density
    return BitmapDrawable(resources, composed)
}
