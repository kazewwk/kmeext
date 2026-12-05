package io.github.kazewwk.velum.render

import android.content.Context
import android.graphics.Bitmap
import io.github.kazewwk.velum.render.asset.AssetRef
import io.github.kazewwk.velum.render.asset.AssetSource
import io.github.kazewwk.velum.render.bitmap.BitmapCache
import io.github.kazewwk.velum.render.bitmap.BitmapLoader
import io.github.kazewwk.velum.render.bitmap.DecodeMath
import io.github.kazewwk.velum.render.bitmap.FitMode
import io.github.kazewwk.velum.render.bitmap.StackBlur
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/** Share within a single theme generation. Create a new instance when its assets change. */
class RenderAssets(context: Context, val source: AssetSource, private val cache: BitmapCache = BitmapCache.shared(context)) {
    private val namespace = nextNamespace.incrementAndGet()
    private val metrics = context.resources.displayMetrics
    internal val shortEdge = minOf(metrics.widthPixels, metrics.heightPixels)
    internal val animationBudgetBytes = minOf(16 * 1024 * 1024, cache.maxBytes / 2)
    internal val loader = BitmapLoader.forContext(context, source)

    fun path(ref: AssetRef): String? = ref.resolve(source, shortEdge)

    fun bitmap(ref: AssetRef, width: Int = 0, height: Int = 0, mode: FitMode = FitMode.NATIVE): Bitmap? =
        path(ref)?.let { bitmap(it, width, height, mode, 0f) }

    internal fun patch(path: String): Bitmap? =
        cache.getOrPut("$namespace/patch/$path") { loader.decodePatch(path) }

    internal fun bitmap(path: String, width: Int, height: Int, mode: FitMode, blurPx: Float): Bitmap? {
        val key = BitmapCache.key("$namespace/$path", width, height, "/$mode/$blurPx")
        return cache.getOrPut(key) {
            val downsample = DecodeMath.blurDownscale(blurPx)
            val bitmap = loader.decode(path, width, height, mode, downsample, mutable = blurPx > 0f)
            if (bitmap != null && blurPx > 0f) {
                StackBlur().blur(bitmap, (blurPx / downsample).roundToInt().coerceIn(1, 64))
            }
            bitmap
        }
    }

    private companion object {
        val nextNamespace = AtomicLong()
    }
}
