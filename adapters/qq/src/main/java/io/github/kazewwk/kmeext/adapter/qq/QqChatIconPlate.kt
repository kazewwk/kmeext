package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.Color
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Adjust a flat authored button plate independently of its white glyph. */
internal object QqChatIconPlate {
    private val corrected = WeakHashMap<Bitmap, MutableMap<Double, Bitmap?>>()

    fun corrected(source: Bitmap, minimum: Double = 5.2): Bitmap? {
        val variants = corrected.getOrPut(source, ::mutableMapOf)
        if (variants.containsKey(minimum)) return variants[minimum]
        return adjust(source, minimum).also { variants[minimum] = it }
    }

    private fun adjust(source: Bitmap, minimum: Double): Bitmap? {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val edgeColors = mutableMapOf<Int, Int>()
        var edge = 0
        var opaque = 0
        var white = 0
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            val pixel = pixels[i]
            if (Color.alpha(pixel) < 248) continue
            opaque++
            if (pixel == Color.WHITE) white++
            if (x == 0 || x == width - 1 || y == 0 || y == height - 1 ||
                Color.alpha(pixels[i - 1]) < 248 || Color.alpha(pixels[i + 1]) < 248 ||
                Color.alpha(pixels[i - width]) < 248 || Color.alpha(pixels[i + width]) < 248
            ) {
                edge++
                edgeColors[pixel] = (edgeColors[pixel] ?: 0) + 1
            }
        }
        val plate = edgeColors.maxByOrNull { it.value } ?: return null
        if (plate.value * 4 < edge * 3 || white !in maxOf(4, opaque / 32)..(opaque / 2)) return null
        val old = ThemeColor(plate.key)
        val next = ColorContrast.adjust(old, ThemeColor.WHITE, minimum)?.takeUnless { it == old } ?: return null
        val component = minOf(old.red, old.green, old.blue)
        if (component >= 248) return null
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val alpha = Color.alpha(pixel)
            if (alpha == 0 || (pixel or -0x1000000) == Color.WHITE) continue
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            val cover = ((255 - minOf(red, green, blue)) / (255f - component)).coerceIn(0f, 1f)
            fun blend(under: Int) = (255 - (255 - under) * cover).roundToInt()
            if (abs(red - blend(old.red)) <= 3 && abs(green - blend(old.green)) <= 3 &&
                abs(blue - blend(old.blue)) <= 3
            ) {
                pixels[i] = Color.argb(alpha, blend(next.red), blend(next.green), blend(next.blue))
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).apply { density = source.density }
    }
}
