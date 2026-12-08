package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import io.github.kazewwk.kmeext.engine.WindowStylers
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** In a filled author icon, keep the mark distinct from its colored disc. */
internal object WechatIconContrast {
    private data class Colors(val outer: Int, val inner: Int?)
    private val cache = WeakHashMap<Bitmap, Colors>()

    private fun tone(color: Int) =
        .2126f * Color.red(color) + .7152f * Color.green(color) + .0722f * Color.blue(color)

    private fun colors(drawable: Drawable?): Colors? {
        val bitmap = generateSequence(drawable) { current -> current.current.takeUnless { it === current } }
            .filterIsInstance<BitmapDrawable>().firstOrNull()?.bitmap ?: return null
        if (bitmap.config == Bitmap.Config.HARDWARE || bitmap.isRecycled) return null
        return cache.getOrPut(bitmap) {
            val pixels = IntArray(64)
            val example = IntArray(pixels.size)
            val step = (maxOf(bitmap.width, bitmap.height) / 64).coerceAtLeast(1)
            for (y in 0 until bitmap.height step step) for (x in 0 until bitmap.width step step) {
                val color = bitmap.getPixel(x, y)
                if (Color.alpha(color) < 224) continue
                val bin = (tone(color) / 4).roundToInt().coerceIn(pixels.indices)
                pixels[bin]++
                example[bin] = color
            }
            val base = pixels.indices.maxBy { pixels[it] }
            val mark = pixels.indices.filter { abs(it - base) >= 4 }.maxBy { pixels[it] }
            val count = pixels.sum()
            Colors(example[base], example[mark].takeIf { pixels[mark] >= maxOf(3, count / 24) })
        }.takeIf { Color.alpha(it.outer) > 0 }
    }

    fun authoredTone(drawable: Drawable?) = colors(drawable)?.outer

    fun hasAuthoredColor(drawable: Drawable): Boolean {
        fun isChromatic(color: Int): Boolean {
            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)
            return maxOf(r, g, b) - minOf(r, g, b) >= 18
        }
        val colors = colors(drawable) ?: return false
        return isChromatic(colors.outer) || colors.inner?.let(::isChromatic) == true
    }

    fun filter(drawable: Drawable, ink: Int): ColorFilter {
        val tones = colors(drawable)
        val mark = tones?.inner ?: return PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN)
        val solid = ColorUtils.setAlphaComponent(ink, 255)
        val inner = if (ColorUtils.calculateContrast(Color.WHITE, solid) >=
            ColorUtils.calculateContrast(Color.BLACK, solid)) Color.WHITE else Color.BLACK
        val start = tone(tones.outer)
        val width = tone(mark) - start
        val matrix = FloatArray(20)
        for ((row, channel) in listOf(Color::red, Color::green, Color::blue).withIndex()) {
            val delta = (channel(inner) - channel(solid)) / width
            matrix[row * 5] = .2126f * delta
            matrix[row * 5 + 1] = .7152f * delta
            matrix[row * 5 + 2] = .0722f * delta
            matrix[row * 5 + 4] = channel(solid) - start * delta
        }
        matrix[18] = 1f
        return ColorMatrixColorFilter(ColorMatrix(matrix))
    }

    fun WindowStylers.applyIcon(view: ImageView, ink: Int) {
        if (view.drawable?.let(::hasAuthoredColor) == true) return
        if (colors(view.drawable)?.inner == null) {
            chromeForeground(view, ink)
        } else {
            val original = view.colorFilter
            onVisualRestore(view, "wechatIconContrast") { (it as ImageView).colorFilter = original }
            view.colorFilter = filter(view.drawable, ink)
        }
    }
}
