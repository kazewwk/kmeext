package io.github.kazewwk.kmeext.ui.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Color as AndroidColor
import android.graphics.Canvas as AndroidCanvas
import android.graphics.NinePatch
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.NinePatchDrawable
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.manager.api.PreviewAssets
import io.github.kazewwk.kmeext.render.ImagePlacement
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.render.Placement
import io.github.kazewwk.kmeext.render.ScaleMode
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import io.github.kazewwk.kmeext.render.bitmap.FitMode
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.Decoration
import io.github.kazewwk.kmeext.theme.model.Insets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

internal data class PreviewViewport(val scale: Float, val shortEdge: Int)
internal val LocalPreviewViewport = staticCompositionLocalOf { PreviewViewport(1f, 0) }
internal val PreviewAssetLoading = SemanticsPropertyKey<Boolean>("PreviewAssetLoading")

private class LoadedAsset<T>(val value: T?)

private fun Modifier.assetLoading(loading: Boolean): Modifier =
    if (loading) semantics { this[PreviewAssetLoading] = true } else this

private data class PreviewBitmap(
    val bitmap: Bitmap,
    val width: Int,
    val height: Int,
    val sample: Int = 1,
    val patch: NinePatchDrawable? = null,
)

internal fun previewSampleSize(source: IntSize, target: IntSize, mode: ScaleMode): Int {
    return DecodeMath.sampleSize(
        source.width, source.height, target.width, target.height, mode.decodeFit(),
        DecodeMath.maxPixels(target.width, target.height),
    )
}

private fun ScaleMode.decodeFit(): FitMode = when (this) {
    ScaleMode.SCROLL -> FitMode.WIDTH
    ScaleMode.FIT, ScaleMode.INSIDE -> FitMode.FIT
    ScaleMode.NONE, ScaleMode.TILE -> FitMode.NATIVE
    ScaleMode.CROP, ScaleMode.STRETCH -> FitMode.FILL
}

private fun PreviewAssets.decode(path: String, target: IntSize, mode: ScaleMode): PreviewBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val input = open(path) ?: return null
    input.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth < 1 || bounds.outHeight < 1) return null
    val sample = previewSampleSize(IntSize(bounds.outWidth, bounds.outHeight), target, mode)
    return open(path)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }?.let { PreviewBitmap(it, bounds.outWidth, bounds.outHeight, sample) }
}

private fun PreviewAssets.picture(
    path: String,
    target: IntSize,
    scale: ScaleMode,
    bubble: Boolean,
    insets: Insets?,
    density: Float,
): PreviewBitmap? {
    val sourcePatch = path.endsWith(".9.png", ignoreCase = true)
    val image = decode(path, target, if (sourcePatch || bubble) ScaleMode.STRETCH else scale) ?: return null
    val compiled = image.bitmap.ninePatchChunk?.let(NinePatch::isNinePatchChunk) == true
    if (!sourcePatch && !compiled && !bubble) return image

    val bitmap = if (sourcePatch && !compiled && image.sample > 1) {
        sampleSourceNinePatch(path, image) ?: return null
    } else image.bitmap
    val guideScale = density / image.sample
    val fixed = insets?.let {
        Rect((it.left * guideScale).roundToInt(), (it.top * guideScale).roundToInt(),
            (it.right * guideScale).roundToInt(), (it.bottom * guideScale).roundToInt())
    }
    val patch = NinePatchFactory.create(bitmap, uncompiled = sourcePatch, insets = fixed) ?: return null
    return image.copy(bitmap = bitmap, patch = patch)
}

private fun PreviewAssets.videoFrame(context: Context, path: String, target: IntSize, mode: ScaleMode): PreviewBitmap? {
    val input = open(path) ?: return null
    val file = input.use { stream ->
        File.createTempFile("preview-video-", null, context.cacheDir).also { temporary ->
            try {
                temporary.outputStream().use { stream.copyTo(it) }
            } catch (exception: Exception) {
                temporary.delete()
                throw exception
            }
        }
    }
    try {
        val media = MediaMetadataRetriever()
        try {
            media.setDataSource(file.path)
            val width = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            val height = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            val rotated = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) in setOf("90", "270")
            val source = if (rotated) IntSize(height, width) else IntSize(width, height)
            val size = DecodeMath.targetSize(source.width, source.height, target.width, target.height, mode.decodeFit(),
                DecodeMath.maxPixels(target.width, target.height))
            return media.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                DecodeMath.width(size), DecodeMath.height(size))?.let { PreviewBitmap(it, source.width, source.height) }
        } finally {
            media.release()
        }
    } finally {
        file.delete()
    }
}

@Composable
internal fun PreviewMedia(
    assets: PreviewAssets?,
    image: AssetRef?,
    modifier: Modifier = Modifier,
    placement: Placement = Placement(ScaleMode.FIT),
    video: AssetRef? = null,
    blur: Float = 0f,
    decoration: Decoration? = null,
    bubble: Boolean = false,
    insets: Insets? = null,
    fallback: @Composable () -> Unit = {},
) {
    val viewport = LocalPreviewViewport.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    val target = size.scaled(viewport.scale)
    val shortEdge = viewport.shortEdge.takeIf { it > 0 } ?: target.width
    val path = image?.select(shortEdge)
    val videoPath = video?.select(shortEdge)
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val shouldLoad = assets != null && target != IntSize.Zero && (path != null || videoPath != null)
    val loaded = key(assets, path, videoPath, target, placement.scale, bubble, insets, density) {
        val decoded by produceState<LoadedAsset<PreviewBitmap>?>(null) {
            if (assets != null && shouldLoad) value = LoadedAsset(withContext(Dispatchers.IO) {
                safelyReadAsset { path?.let { assets.picture(it, target, placement.scale, bubble, insets, density) } }
                    ?: safelyReadAsset { videoPath?.let { assets.videoFrame(context, it, target, placement.scale) } }
            })
        }
        decoded
    }
    val bitmap = loaded?.value
    Box(modifier.onSizeChanged { size = it }.clipToBounds().assetLoading(shouldLoad && loaded == null)) {
        if (bitmap == null) fallback()
        else {
            val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
            val bounds = remember { RectF() }
            val region = remember { RectF() }
            Canvas(Modifier.fillMaxSize().then(if (blur > 0) Modifier.blur(blur.dp) else Modifier)) {
                val imageScale = if (decoration == null) viewport.scale else 1f
                val width = bitmap.width / imageScale
                val height = bitmap.height / imageScale
                if (decoration == null) region.set(0f, 0f, this.size.width, this.size.height)
                else decorationBounds(region, decoration, density, width / height, this.size.width, this.size.height)
                if (region.isEmpty) return@Canvas
                ImagePlacement.bounds(bounds, width, height, region.width(), region.height(), placement)
                bounds.offset(region.left, region.top)
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val save = native.save()
                    native.clipRect(region)
                    val patch = bitmap.patch
                    when {
                        patch != null -> {
                            patch.setBounds(region.left.roundToInt(), region.top.roundToInt(),
                                region.right.roundToInt(), region.bottom.roundToInt())
                            patch.draw(native)
                        }
                        placement.scale == ScaleMode.TILE -> {
                            val shader = android.graphics.BitmapShader(bitmap.bitmap, android.graphics.Shader.TileMode.REPEAT,
                                android.graphics.Shader.TileMode.REPEAT)
                            shader.setLocalMatrix(android.graphics.Matrix().apply {
                                ImagePlacement.matrix(this, bounds, bitmap.bitmap.width, bitmap.bitmap.height)
                            })
                            paint.shader = shader
                            native.drawRect(region, paint)
                            paint.shader = null
                        }
                        else -> native.drawBitmap(bitmap.bitmap, null, bounds, paint)
                    }
                    native.restoreToCount(save)
                }
            }
        }
    }
}

private inline fun <T> safelyReadAsset(read: () -> T?): T? = try {
    read()
} catch (exception: Exception) {
    if (exception is kotlinx.coroutines.CancellationException) throw exception
    null
}

private fun IntSize.scaled(scale: Float): IntSize = if (this == IntSize.Zero) this else IntSize(
    (width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1),
)

@Composable
internal fun BubbleImage(
    assets: PreviewAssets?,
    image: AssetRef?,
    insets: Insets?,
    modifier: Modifier,
    fallback: @Composable () -> Unit,
) {
    PreviewMedia(assets, image, modifier, Placement(ScaleMode.STRETCH), bubble = true, insets = insets, fallback = fallback)
}

// Use the renderer's decoration box geometry. At rest fadeOnScroll has zero progress.
private fun decorationBounds(
    out: RectF,
    decoration: Decoration,
    density: Float,
    ratio: Float,
    width: Float,
    height: Float,
) {
    val inset = decoration.inset
    val left = (inset?.left?.times(density) ?: 0f).roundToInt()
    val top = (inset?.top?.times(density) ?: 0f).roundToInt()
    val availableWidth = width - left - (inset?.right?.times(density) ?: 0f).roundToInt()
    val availableHeight = height - top - (inset?.bottom?.times(density) ?: 0f).roundToInt()
    if (availableWidth <= 0 || availableHeight <= 0) {
        out.setEmpty()
        return
    }
    val boxWidth = decoration.width?.times(density) ?: decoration.height?.times(density)?.times(ratio) ?: availableWidth
    val boxHeight = decoration.height?.times(density) ?: boxWidth / ratio
    val x = left + (availableWidth - boxWidth) * (decoration.anchor.horizontal + 1) / 2f
    val y = top + (availableHeight - boxHeight) * (decoration.anchor.vertical + 1) / 2f
    out.set(x, y, x + boxWidth, y + boxHeight)
}

/** Source .9.png files carry one-pixel guides that ordinary bitmap sampling can discard. */
@Suppress("DEPRECATION")
private fun PreviewAssets.sampleSourceNinePatch(path: String, image: PreviewBitmap): Bitmap? {
    if (image.width < 3 || image.height < 3) return null
    return open(path)?.use { input ->
        val decoder = BitmapRegionDecoder.newInstance(input, false) ?: return@use null
        try {
            val interior = decoder.decodeRegion(
                Rect(1, 1, image.width - 1, image.height - 1),
                BitmapFactory.Options().apply { inSampleSize = image.sample },
            ) ?: return@use null
            val width = interior.width
            val height = interior.height
            val scaled = Bitmap.createBitmap(width + 2, height + 2, Bitmap.Config.ARGB_8888)
            AndroidCanvas(scaled).drawBitmap(interior, null, Rect(1, 1, width + 1, height + 1), null)
            interior.recycle()

            fun copyGuides(region: Rect, length: Int, horizontal: Boolean, edge: Int) {
                val guides = decoder.decodeRegion(region, BitmapFactory.Options()) ?: return
                try {
                    val originalLength = if (horizontal) guides.width else guides.height
                    for (index in 0 until originalLength) {
                        val pixel = if (horizontal) guides.getPixel(index, 0) else guides.getPixel(0, index)
                        if (pixel == AndroidColor.BLACK) {
                            val mark = (index.toLong() * length / originalLength).toInt() + 1
                            if (horizontal) scaled.setPixel(mark, edge, pixel) else scaled.setPixel(edge, mark, pixel)
                        }
                    }
                } finally {
                    guides.recycle()
                }
            }

            copyGuides(Rect(1, 0, image.width - 1, 1), width, horizontal = true, edge = 0)
            copyGuides(Rect(1, image.height - 1, image.width - 1, image.height), width, horizontal = true, edge = height + 1)
            copyGuides(Rect(0, 1, 1, image.height - 1), height, horizontal = false, edge = 0)
            copyGuides(Rect(image.width - 1, 1, image.width, image.height - 1), height, horizontal = false, edge = width + 1)
            scaled
        } finally {
            decoder.recycle()
        }
    }
}
