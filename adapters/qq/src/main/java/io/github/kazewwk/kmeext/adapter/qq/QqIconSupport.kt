package io.github.kazewwk.kmeext.adapter.qq

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.widget.ImageView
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

/** Back pale or translucent artwork with a theme-colored plate while retaining its source pixels. */
internal fun ImageView.qqSupportOperationArt(surface: Int, panel: Int = surface) {
    val original = drawable as? BitmapDrawable ?: return
    val patched = original.qqReadableOperationPlate(resources, panel)
    if (patched !== original) setImageDrawable(patched)
    val image = (patched as BitmapDrawable).bitmap
    if (image.config == Bitmap.Config.HARDWARE) return
    val w = image.width
    val h = image.height
    val pixels = IntArray(w * h)
    image.getPixels(pixels, 0, w, 0, 0, w, h)
    val peak = pixels.maxOf(Color::alpha)
    if (peak == 0) return
    val core = (peak * 4 / 5).coerceAtLeast(1)
    val step = maxOf(1, minOf(w, h) / 60)
    val edges = ArrayList<ThemeColor>()
    var left = w
    var top = h
    var right = 0
    var bottom = 0
    fun alpha(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) Color.alpha(pixels[y * w + x]) else 0
    for (y in 0 until h step step) for (x in 0 until w step step) {
        val pixel = pixels[y * w + x]
        if (Color.alpha(pixel) < core) continue
        left = minOf(left, x)
        right = maxOf(right, x + step)
        top = minOf(top, y)
        bottom = maxOf(bottom, y + step)
        if (alpha(x - step, y) < core || alpha(x + step, y) < core ||
            alpha(x, y - step) < core || alpha(x, y + step) < core) {
            edges += ThemeColor(pixel)
        }
    }
    if (edges.isEmpty()) return
    fun contrast(backing: ThemeColor): Double {
        val ratios = edges.map { ColorContrast.ratio(it, backing) }.sorted()
        return ratios[ratios.size / 5]
    }
    val underlay = ThemeColor(surface or Color.BLACK)
    if (contrast(underlay) >= 3.2) return
    val hue = ThemeColor(panel or Color.BLACK)
    val candidates = listOf(hue) + listOf(.18, .90, .10, .98).map { ColorContrast.lightness(hue, it) }
    val backing = candidates.firstOrNull { contrast(it) >= 3.65 } ?: candidates.maxBy(::contrast)
    if (contrast(backing) < 3.2 && w == h) {
        // An illustration can have both light and dark edges. A single plate cannot separate them all.
        val dark = ColorContrast.lightness(hue, .10)
        val light = ColorContrast.lightness(hue, .98)
        background = BitmapDrawable(resources, outlineIllustration(image, pixels, core, dark, light))
        return
    }
    if (contrast(backing) <= contrast(underlay)) return
    fun inset(distance: Int, size: Int) = (distance.toFloat() / size - .09f).coerceIn(0f, .45f)
    val plate = GradientDrawable().apply {
        setColor(backing.argb)
        cornerRadius = 12f * resources.displayMetrics.density
    }
    background = InsetDrawable(plate, inset(left, w), inset(top, h), inset(w - right, w), inset(h - bottom, h))
}

private fun outlineIllustration(
    image: Bitmap, pixels: IntArray, core: Int, dark: ThemeColor, light: ThemeColor,
): Bitmap {
    val size = image.width
    val radius = (size * .06f).toInt().coerceAtLeast(2)
    val outline = IntArray(pixels.size)
    val visited = BooleanArray(pixels.size)
    val queue = IntArray(pixels.size)
    var count = 0
    for (i in pixels.indices) {
        val pixel = pixels[i]
        if (Color.alpha(pixel) < core) continue
        val color = ThemeColor(pixel)
        val backing = if (ColorContrast.ratio(color, light) >= ColorContrast.ratio(color, dark)) light else dark
        outline[i] = backing.argb
        queue[count++] = i
        visited[i] = true
    }
    var next = 0
    for (distance in 1..radius) {
        val end = count
        val alpha = if (distance == radius) 144 else 255
        while (next < end) {
            val from = queue[next++]
            val x = from % size
            val y = from / size
            for (row in maxOf(0, y - 1)..minOf(size - 1, y + 1)) {
                for (column in maxOf(0, x - 1)..minOf(size - 1, x + 1)) {
                    val to = row * size + column
                    if (visited[to]) continue
                    visited[to] = true
                    outline[to] = (outline[from] and 0xffffff) or (alpha shl 24)
                    queue[count++] = to
                }
            }
        }
    }
    return Bitmap.createBitmap(outline, size, size, Bitmap.Config.ARGB_8888).apply { density = image.density }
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
