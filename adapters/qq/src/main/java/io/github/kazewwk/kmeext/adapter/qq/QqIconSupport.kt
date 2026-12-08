package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.widget.ImageView
import io.github.kazewwk.kmeext.render.ArtworkDrawable
import io.github.kazewwk.kmeext.render.dominantArtworkColor
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import kotlin.math.abs

/** Re-ink a shared monochrome group together, leaving its accent pixels and alpha intact. */
internal fun qqApplyMonochromeIconInk(views: List<ImageView>, ink: Int, surface: Int) {
    val icons = views.map { view ->
        val art = (view.drawable as? ArtworkDrawable)?.drawable as? BitmapDrawable ?: return
        val bitmap = art.bitmap
        if (bitmap.config == Bitmap.Config.HARDWARE) return
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val color = dominantArtworkColor(pixels) ?: return
        Triple(art, pixels, color)
    }
    val pigments = icons.map { (_, _, color) -> color and 0xffffff }.distinct()
    // A coordinated set can use different author colors for different destinations.
    if (pigments.size != 1 || icons.all { (_, _, color) ->
            ColorContrast.ratio(ThemeColor(color), ThemeColor(surface)) >= 3.0
        }) return
    val readable = qqReadableColor(ink, surface, 3.0)
    for ((index, icon) in icons.withIndex()) {
        val (art, pixels, color) = icon
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val alpha = Color.alpha(pixel)
            if (alpha == 0) continue
            // The premultiplied representation can round the shades along an antialiased edge.
            val tolerance = if (alpha == 255) 0 else (128 + alpha - 1) / alpha
            if (abs(Color.red(pixel) - Color.red(color)) <= tolerance &&
                abs(Color.green(pixel) - Color.green(color)) <= tolerance &&
                abs(Color.blue(pixel) - Color.blue(color)) <= tolerance) {
                pixels[i] = (pixel and Color.BLACK) or (readable and 0xffffff)
            }
        }
        val bitmap = Bitmap.createBitmap(pixels, art.bitmap.width, art.bitmap.height, Bitmap.Config.ARGB_8888)
        bitmap.density = art.bitmap.density
        val view = views[index]
        view.setImageDrawable(ArtworkDrawable(BitmapDrawable(view.resources, bitmap)))
    }
}

internal fun Bitmap.hasVisiblePixels(): Boolean {
    if (!hasAlpha() || config == Bitmap.Config.HARDWARE) return true
    val row = IntArray(width)
    for (y in 0 until height) {
        getPixels(row, 0, width, 0, y, width, 1)
        if (row.any { Color.alpha(it) > 0 }) return true
    }
    return false
}
