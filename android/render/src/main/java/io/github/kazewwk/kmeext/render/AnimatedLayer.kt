package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Movie
import android.graphics.RectF
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.kazewwk.kmeext.render.bitmap.BitmapLoader
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import io.github.kazewwk.kmeext.render.bitmap.FitMode

internal interface AnimatedLayer {
    val width: Int
    val height: Int
    fun setRunning(value: Boolean)
    fun draw(canvas: Canvas, dest: RectF, elapsedMs: Long)

    companion object {
        @Suppress("DEPRECATION")
        fun open(assets: RenderAssets, path: String, targetW: Int, targetH: Int, mode: FitMode, callback: Drawable.Callback): AnimatedLayer? {
            if (Build.VERSION.SDK_INT >= 28) {
                try {
                    Api28.open(assets.loader, path, targetW, targetH, mode, callback)?.let { return it }
                } catch (e: Exception) {
                    RenderLog.w("Animated image decoder failed for $path", e)
                }
            }
            try {
                ApngLayer.open(assets.loader, path, targetW, targetH, mode, assets.animationBudgetBytes)?.let { return it }
            } catch (e: java.io.IOException) {
                RenderLog.w("Animated PNG could not be read", e)
            }
            // Movie is a GIF fallback. Avoid loading it when it would decode a large native frame.
            if (Build.VERSION.SDK_INT != 27) return null
            val size = assets.loader.bounds(path) ?: return null
            val sourceWidth = DecodeMath.width(size)
            val sourceHeight = DecodeMath.height(size)
            if (sourceWidth.toLong() * sourceHeight > assets.loader.maxPixels) return null
            val movie = assets.source.openFd(path)?.use { fd -> fd.openStream().use(Movie::decodeStream) }
                ?: assets.source.open(path)?.use(Movie::decodeStream) ?: return null
            if (movie.duration() <= 0 || movie.width() <= 0 || movie.height() <= 0) return null
            return Gif(movie, sourceWidth, sourceHeight)
        }
    }

    @RequiresApi(28)
    class Api28(private val drawable: AnimatedImageDrawable, override val width: Int, override val height: Int) : AnimatedLayer {
        override fun setRunning(value: Boolean) {
            if (value && !drawable.isRunning) drawable.start()
            if (!value && drawable.isRunning) drawable.stop()
        }

        override fun draw(canvas: Canvas, dest: RectF, elapsedMs: Long) {
            drawable.setBounds(dest.left.toInt(), dest.top.toInt(), dest.right.toInt(), dest.bottom.toInt())
            drawable.draw(canvas)
        }

        companion object {
            fun open(loader: BitmapLoader, path: String, w: Int, h: Int, mode: FitMode, callback: Drawable.Callback): AnimatedLayer? {
                val source = loader.imageSource(path) ?: return null
                var sourceWidth = 0
                var sourceHeight = 0
                val drawable = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                    sourceWidth = info.size.width
                    sourceHeight = info.size.height
                    val sized = DecodeMath.targetSize(sourceWidth, sourceHeight, w, h, mode, loader.maxPixels)
                    decoder.setTargetSize(DecodeMath.width(sized), DecodeMath.height(sized))
                } as? AnimatedImageDrawable ?: return null
                drawable.callback = callback
                drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                return Api28(drawable, sourceWidth, sourceHeight)
            }
        }
    }

    @Suppress("DEPRECATION")
    private class Gif(private val movie: Movie, override val width: Int, override val height: Int) : AnimatedLayer {
        private val bitmap = Bitmap.createBitmap(movie.width(), movie.height(), Bitmap.Config.ARGB_8888)
        private val bufferCanvas = Canvas(bitmap)
        private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        private var lastTime = -1

        override fun setRunning(value: Boolean) = Unit

        override fun draw(canvas: Canvas, dest: RectF, elapsedMs: Long) {
            val time = (elapsedMs % movie.duration()).toInt()
            if (time != lastTime) {
                bitmap.eraseColor(0)
                movie.setTime(time)
                movie.draw(bufferCanvas, 0f, 0f)
                lastTime = time
            }
            canvas.drawBitmap(bitmap, null, dest, paint)
        }
    }
}
