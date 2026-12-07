package io.github.kazewwk.kmeext.render.bitmap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.kazewwk.kmeext.render.RenderLog
import io.github.kazewwk.kmeext.render.asset.AssetSource
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Decodes theme images at the size they will be shown.
 *
 * - API 28+: ImageDecoder with an exact target size, using a read-only mapping of the asset's
 *   byte range. A positional stream supplies the bytes when mapping is unavailable.
 * - Below 28, or when ImageDecoder fails: BitmapFactory with a power-of-two sample size over a positional
 *   stream of the range.
 *
 * Results are software ARGB_8888 bitmaps (BitmapShader, CPU blur and software canvases must all work),
 * never larger than [maxPixels]. Safe to call from any thread.
 */
class BitmapLoader(
    private val source: AssetSource,
    screenW: Int,
    screenH: Int,
) {
    val maxPixels: Long = DecodeMath.maxPixels(screenW, screenH)

    /** Size in pixels of the encoded image, or null when it cannot be read. Packed by [DecodeMath.pack]. */
    fun bounds(path: String): Long? = try { readBounds(path) } catch (e: java.io.IOException) {
        RenderLog.w("Could not read image dimensions for $path", e)
        null
    }

    private fun readBounds(path: String): Long? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val stream = openStream(path) ?: return null
        stream.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        return DecodeMath.pack(opts.outWidth, opts.outHeight)
    }

    /**
     * Decodes [path] for a [reqW] x [reqH] box. [downscale] (>= 1) shrinks further, for images that will be
     * blurred anyway. Returns null when the asset is missing or undecodable.
     */
    fun decode(
        path: String,
        reqW: Int,
        reqH: Int,
        mode: FitMode = FitMode.FILL,
        downscale: Int = 1,
        mutable: Boolean = false,
    ): Bitmap? {
        val rw = if (reqW > 0) maxOf(1, reqW / maxOf(1, downscale)) else reqW
        val rh = if (reqH > 0) maxOf(1, reqH / maxOf(1, downscale)) else reqH
        val cap = if (downscale > 1) (maxPixels / (downscale.toLong() * downscale)).coerceAtLeast(1L) else maxPixels
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                val bmp = decodeWithImageDecoder(path, rw, rh, mode, cap, mutable)
                if (bmp != null) return bmp
            } catch (t: Exception) {
                RenderLog.w("ImageDecoder failed for $path, falling back to BitmapFactory", t)
            }
        }
        return try {
            decodeWithBitmapFactory(path, rw, rh, mode, cap, mutable)
        } catch (t: Exception) {
            RenderLog.w("decode failed for $path", t)
            null
        }
    }

    internal fun decodeKmeerBlur(path: String): Bitmap? {
        val sourceSize = bounds(path) ?: return null
        val sample = DecodeMath.kmeerBlurSize(DecodeMath.width(sourceSize), DecodeMath.height(sourceSize))
        val width = DecodeMath.width(sample)
        val height = DecodeMath.height(sample)
        val template = DecodeMath.targetSize(width, height, 0, 0, FitMode.NATIVE, maxPixels)
        val targetW = DecodeMath.width(template)
        val targetH = DecodeMath.height(template)
        val bitmap = decode(path, targetW, targetH, FitMode.FIT, mutable = true) ?: return null
        if (bitmap.width == targetW && bitmap.height == targetH) return bitmap
        val exact = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        Canvas(exact).drawBitmap(bitmap, null, Rect(0, 0, targetW, targetH), Paint(Paint.FILTER_BITMAP_FLAG))
        bitmap.recycle()
        return exact
    }

    internal fun openStream(path: String): InputStream? {
        val rangeStream = source.openFd(path)?.use { fd ->
            try {
                fd.openStream()
            } catch (_: java.io.IOException) {
                null
            }
        }
        return rangeStream ?: source.open(path)
    }

    /** Preserve the exact pixel coordinates and serialized chunk of a compiled NinePatch. */
    internal fun decodePatch(path: String): Bitmap? {
        val size = bounds(path) ?: return null
        if (DecodeMath.width(size).toLong() * DecodeMath.height(size) > maxPixels) return null
        val opts = BitmapFactory.Options().apply { inScaled = false }
        return openStream(path)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    @RequiresApi(28)
    private fun decodeWithImageDecoder(path: String, reqW: Int, reqH: Int, mode: FitMode, cap: Long, mutable: Boolean): Bitmap? {
        val src = imageSource(path) ?: return null
        return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = mutable
            val packed = DecodeMath.targetSize(info.size.width, info.size.height, reqW, reqH, mode, cap)
            val tw = DecodeMath.width(packed)
            val th = DecodeMath.height(packed)
            if (tw != info.size.width || th != info.size.height) decoder.setTargetSize(tw, th)
        }
    }

    @RequiresApi(28)
    internal fun imageSource(path: String): ImageDecoder.Source? {
        source.openFd(path)?.use { fd ->
            val bytes = try {
                fd.mapReadOnly()
            } catch (_: java.io.IOException) {
                ByteBuffer.wrap(fd.readBytes())
            }
            return ImageDecoder.createSource(bytes)
        }
        val bytes = source.open(path)?.use { it.readBytes() } ?: return null
        return ImageDecoder.createSource(ByteBuffer.wrap(bytes))
    }

    private fun decodeWithBitmapFactory(path: String, reqW: Int, reqH: Int, mode: FitMode, cap: Long, mutable: Boolean): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val stream = openStream(path) ?: return null
        stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = DecodeMath.sampleSize(bounds.outWidth, bounds.outHeight, reqW, reqH, mode, cap)
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = mutable
            inScaled = false
        }
        var bmp = openStream(path)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        // Power-of-two sampling may leave the image up to 2x larger than shown; trim that so cached bytes
        // match what is displayed.
        val packed = DecodeMath.targetSize(bmp.width, bmp.height, reqW, reqH, mode, cap)
        val tw = DecodeMath.width(packed)
        val th = DecodeMath.height(packed)
        if (tw != bmp.width || th != bmp.height) {
            val scaled = Bitmap.createScaledBitmap(bmp, tw, th, true)
            if (scaled !== bmp) {
                bmp.recycle()
                bmp = if (mutable && !scaled.isMutable) {
                    scaled.copy(Bitmap.Config.ARGB_8888, true).also { scaled.recycle() } ?: return null
                } else scaled
            }
        }
        return bmp
    }

    companion object {
        fun forContext(context: Context, source: AssetSource): BitmapLoader {
            val dm = context.resources.displayMetrics
            return BitmapLoader(source, maxOf(dm.widthPixels, 1), maxOf(dm.heightPixels, 1))
        }
    }
}
