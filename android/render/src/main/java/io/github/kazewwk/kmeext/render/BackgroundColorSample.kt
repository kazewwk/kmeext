package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import java.util.WeakHashMap
import kotlin.math.pow
import kotlin.math.roundToInt

/** Samples only the area behind a label, using the drawable's own stretch and NinePatch geometry. */
class BackgroundColorSample {
    private data class SampleKey(val bounds: Rect, val region: RectF, val alpha: Int, val state: Int, val revision: Long = 0)
    private val drawableColors = WeakHashMap<Drawable, LinkedHashMap<SampleKey, Int>>()
    private val sceneColors = WeakHashMap<BackgroundLayerView, LinkedHashMap<SampleKey, Int>>()
    private val tile by lazy { Bitmap.createBitmap(16, 8, Bitmap.Config.ARGB_8888) }
    private val canvas by lazy { Canvas(tile) }
    private val pixels = IntArray(16 * 8)

    fun drawable(drawable: Drawable, bounds: Rect, region: RectF): Int? {
        if (region.isEmpty || bounds.isEmpty) return null
        val key = SampleKey(Rect(bounds), RectF(region), drawable.alpha, drawable.state.contentHashCode())
        return cached(drawableColors.getOrPut(drawable, ::linkedMapOf), key) {
            val original = drawable.copyBounds()
            try {
                if (original.isEmpty) drawable.bounds = bounds
                sample(region, drawable::draw)
            } finally {
                if (original.isEmpty) drawable.bounds = original
            }
        }
    }

    private val inkTile by lazy { Bitmap.createBitmap(128, 64, Bitmap.Config.ARGB_8888) }
    private val skinTile by lazy { Bitmap.createBitmap(128, 64, Bitmap.Config.ARGB_8888) }
    private val inkPixels = IntArray(128 * 64)
    private val skinPixels = IntArray(128 * 64)

    /** Bounds luminance under the actual glyphs, including translucent artwork over wallpaper. */
    fun drawableRange(
        drawable: Drawable, bounds: Rect, region: RectF, backdrop: Int, drawInk: (Canvas) -> Unit,
    ): Pair<Int, Int>? {
        if (region.isEmpty || bounds.isEmpty) return null
        fun capture(target: Bitmap, output: IntArray, draw: (Canvas) -> Unit) {
            target.eraseColor(Color.TRANSPARENT)
            val targetCanvas = Canvas(target)
            targetCanvas.scale(target.width / region.width(), target.height / region.height())
            targetCanvas.translate(-region.left, -region.top)
            draw(targetCanvas)
            target.getPixels(output, 0, target.width, 0, 0, target.width, target.height)
        }
        val original = drawable.copyBounds()
        try {
            if (original.isEmpty) drawable.bounds = bounds
            capture(inkTile, inkPixels, drawInk)
            capture(skinTile, skinPixels, drawable::draw)
            fun composite(color: Int, background: Int): Int {
                val alpha = Color.alpha(color)
                fun channel(value: Int, behind: Int) = (value * alpha + behind * (255 - alpha) + 127) / 255
                return Color.rgb(channel(Color.red(color), Color.red(background)),
                    channel(Color.green(color), Color.green(background)), channel(Color.blue(color), Color.blue(background)))
            }
            var darkest = Color.WHITE
            var darkLuminance = 1f
            var brightest = Color.BLACK
            var lightLuminance = 0f
            var found = false
            for (i in inkPixels.indices) {
                if (Color.alpha(inkPixels[i]) < 96) continue
                found = true
                val pixel = composite(skinPixels[i], backdrop)
                val luminance = Color.luminance(pixel)
                if (luminance < darkLuminance) {
                    darkLuminance = luminance
                    darkest = pixel
                }
                if (luminance > lightLuminance) {
                    lightLuminance = luminance
                    brightest = pixel
                }
            }
            return if (found) darkest to brightest else null
        } finally {
            if (original.isEmpty) drawable.bounds = original
        }
    }

    fun view(view: View, region: RectF): Int? =
        if (region.isEmpty || view.width <= 0 || view.height <= 0) null else sample(region, view::draw)

    fun scene(scene: BackgroundLayerView, region: RectF): Int? {
        if (scene.width == 0 || scene.height == 0 || scene.alpha == 0f || region.isEmpty) return null
        val key = SampleKey(Rect(0, 0, scene.width, scene.height), RectF(region), 255, 0, scene.revision)
        return cached(sceneColors.getOrPut(scene, ::linkedMapOf), key) { sample(region, scene::drawForContrast) }
    }

    private inline fun cached(cache: LinkedHashMap<SampleKey, Int>, key: SampleKey, read: () -> Int): Int =
        cache[key] ?: read().also {
            if (cache.size >= 48) cache.remove(cache.keys.first())
            cache[key] = it
        }

    private fun rasterize(region: RectF, draw: (Canvas) -> Unit) {
        tile.eraseColor(Color.TRANSPARENT)
        val saved = canvas.save()
        try {
            canvas.scale(tile.width / region.width(), tile.height / region.height())
            canvas.translate(-region.left, -region.top)
            draw(canvas)
        } finally {
            canvas.restoreToCount(saved)
        }
        tile.getPixels(pixels, 0, tile.width, 0, 0, tile.width, tile.height)
    }

    private fun sample(region: RectF, draw: (Canvas) -> Unit): Int {
        rasterize(region, draw)
        var alpha = 0
        var red = 0.0
        var green = 0.0
        var blue = 0.0
        for (color in pixels) {
            val a = Color.alpha(color)
            alpha += a
            red += a * linear[Color.red(color)]
            green += a * linear[Color.green(color)]
            blue += a * linear[Color.blue(color)]
        }
        if (alpha == 0) return Color.TRANSPARENT
        fun srgb(sum: Double): Int {
            val value = sum / alpha
            val channel = if (value <= .0031308) 12.92 * value else 1.055 * value.pow(1 / 2.4) - .055
            return (channel * 255).roundToInt().coerceIn(0, 255)
        }
        return Color.argb((alpha.toFloat() / pixels.size).roundToInt(), srgb(red), srgb(green), srgb(blue))
    }

    private companion object {
        val linear = DoubleArray(256) {
            val value = it / 255.0
            if (value <= .04045) value / 12.92 else ((value + .055) / 1.055).pow(2.4)
        }
    }
}
