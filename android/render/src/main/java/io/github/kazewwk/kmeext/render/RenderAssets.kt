package io.github.kazewwk.kmeext.render

import android.content.Context
import android.graphics.Bitmap
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.asset.AssetSource
import io.github.kazewwk.kmeext.render.asset.DensityPicker
import io.github.kazewwk.kmeext.render.bitmap.BitmapCache
import io.github.kazewwk.kmeext.render.bitmap.BitmapLoader
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import io.github.kazewwk.kmeext.render.bitmap.FitMode
import io.github.kazewwk.kmeext.render.bitmap.StackBlur
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.ConcurrentHashMap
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
        firstUsable(ref) { bitmap(it, width, height, mode, 0f) }

    internal fun paths(ref: AssetRef): List<String> =
        DensityPicker.candidates(ref, shortEdge).filter(source::exists)

    internal fun <T : Any> firstUsable(ref: AssetRef, load: (String) -> T?): T? {
        for (path in DensityPicker.candidates(ref, shortEdge)) {
            try {
                if (source.exists(path)) load(path)?.let { return it }
            } catch (e: Exception) {
                RenderLog.w("Could not load $path", e)
            }
        }
        return null
    }

    internal fun patch(path: String): Bitmap? =
        cache.getOrPut("$namespace/patch/$path") { loader.decodePatch(path) }

    private val bubbleArtwork = ConcurrentHashMap<String, BubbleArtwork>()

    internal fun bubbleArtwork(path: String, image: Bitmap, guides: NinePatchGuides): BubbleArtwork =
        bubbleArtwork.computeIfAbsent(path) { BubbleArtwork.analyze(image, guides) }

    internal fun darkPatch(path: String, image: Bitmap, guides: NinePatchGuides, color: Int): Bitmap =
        checkNotNull(cache.getOrPut("$namespace/dark-patch/$color/$path") {
            darkBubblePatch(image, guides, color, bubbleArtwork(path, image, guides))
        })

    internal fun bitmap(
        path: String, width: Int, height: Int, mode: FitMode, blurPx: Float, blurMode: BlurMode = BlurMode.DISPLAY,
    ): Bitmap? {
        if (blurMode == BlurMode.KMEER) {
            return cache.getOrPut("$namespace/kmeer-blur/$path") {
                loader.decodeKmeerBlur(path)?.also { StackBlur().blur(it, 25, clampToImage = false) }
            }
        }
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
