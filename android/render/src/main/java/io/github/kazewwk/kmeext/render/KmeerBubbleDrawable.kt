// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.NinePatchDrawable
import io.github.kazewwk.kmeext.render.asset.AssetTier
import kotlin.math.roundToInt

internal class AuthoredBubblePatch(
    drawable: Drawable, private val sticker: Drawable?, private val body: Drawable?, val paddingLimit: Rect?,
    private val fixedWidth: Int, private val fixedHeight: Int,
) : DrawableWrapper(drawable) {
    val hasSticker: Boolean get() = sticker != null
    override fun draw(canvas: Canvas) {
        drawable?.let { drawArtwork(canvas, it, bounds) }
    }

    fun drawSticker(canvas: Canvas, destination: Rect) {
        sticker?.let { drawArtwork(canvas, it, destination) }
    }

    fun drawBody(canvas: Canvas, destination: Rect) {
        body?.let { drawArtwork(canvas, it, destination) }
    }

    /** Android compresses the two axes independently when a cap does not fit. Scale both axes together. */
    private fun drawArtwork(canvas: Canvas, artwork: Drawable, destination: Rect) {
        if (destination.isEmpty) return
        val scale = minOf(1f, destination.width().toFloat() / fixedWidth.coerceAtLeast(1),
            destination.height().toFloat() / fixedHeight.coerceAtLeast(1))
        if (scale == 1f) {
            artwork.bounds = destination
            artwork.draw(canvas)
            return
        }
        val save = canvas.save()
        try {
            canvas.translate(destination.left.toFloat(), destination.top.toFloat())
            canvas.scale(scale, scale)
            artwork.setBounds(0, 0, (destination.width() / scale).roundToInt().coerceAtLeast(fixedWidth),
                (destination.height() / scale).roundToInt().coerceAtLeast(fixedHeight))
            artwork.draw(canvas)
        } finally {
            canvas.restoreToCount(save)
        }
    }
}

/** C1917 draws the skin independently of the host's text layout. */
class KmeerBubbleDrawable(artwork: Drawable, private val density: Float, private val margin: Insets) :
    DrawableWrapper(artwork) {
    private fun dp(value: Float) = (value * density).toInt()
    private val inset = Rect(dp(margin.left) - dp(.5f), dp(margin.top) + dp(1.6f),
        dp(margin.right) - dp(.5f), dp(margin.bottom) + dp(1.6f))
    private val hostOutsets = Rect()
    private var horizontalEdges: IntRange? = null
    val paintBounds: Rect get() = drawable?.copyBounds() ?: Rect()
    val paintsOutsideView: Boolean get() = inset.left < hostOutsets.left || inset.right < hostOutsets.right ||
        inset.top < hostOutsets.top || inset.bottom < hostOutsets.bottom

    /** A split message can draw into padding that still belongs to its native shared container. */
    fun includeHostPadding(padding: Rect) {
        if (hostOutsets == padding) return
        hostOutsets.set(padding)
        onBoundsChange(bounds)
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        horizontalEdges = null
        drawable?.setBounds(bounds.left + inset.left - hostOutsets.left, bounds.top + inset.top - hostOutsets.top,
            bounds.right - inset.right + hostOutsets.right, bounds.bottom - inset.bottom + hostOutsets.bottom)
    }

    override fun onStateChange(state: IntArray): Boolean {
        horizontalEdges = null
        return super.onStateChange(state)
    }

    override fun getPadding(out: Rect): Boolean {
        out.setEmpty()
        return false
    }

    override fun getIntrinsicWidth() = -1
    override fun getIntrinsicHeight() = -1
    override fun getMinimumWidth() = 0
    override fun getMinimumHeight() = 0

    override fun draw(canvas: Canvas) {
        drawable?.takeUnless { it.bounds.isEmpty }?.draw(canvas)
    }

    private fun authoredPatch(): AuthoredBubblePatch? =
        (drawable?.current as? AuthoredBubblePatch) ?: (drawable as? AuthoredBubblePatch)

    fun bodyPaddingLimit(): Rect? = authoredPatch()?.paddingLimit?.let(::Rect)

    fun stickerPaddingLimit(): Rect? = authoredPatch()?.takeIf { it.hasSticker }?.paddingLimit?.let(::Rect)

    /** Draw only the author ornament, with the same NinePatch geometry as the installed skin. */
    fun drawStickerMask(canvas: Canvas, destination: Rect = paintBounds) {
        authoredPatch()?.drawSticker(canvas, destination)
    }

    /** Draw the author's connected body at the same scale as the skin, excluding corner art. */
    fun drawBodyMask(canvas: Canvas, destination: Rect = paintBounds) {
        authoredPatch()?.drawBody(canvas, destination)
    }

    fun drawArtworkAt(canvas: Canvas, destination: Rect) {
        val patch = drawable ?: return
        val previous = patch.copyBounds()
        try {
            patch.bounds = destination
            draw(canvas)
        } finally {
            patch.bounds = previous
        }
    }

    /** Return the first painted pixel and the exclusive right edge of the visible body. */
    fun paintedHorizontalEdges(): IntRange? {
        horizontalEdges?.let { return it }
        val patch = drawable ?: return null
        val area = patch.bounds
        if (area.isEmpty) return null
        val strip = Bitmap.createBitmap(area.width(), 1, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(strip)
            canvas.translate(-area.left.toFloat(), -area.centerY().toFloat())
            patch.draw(canvas)
            val first = (0 until strip.width).firstOrNull { Color.alpha(strip.getPixel(it, 0)) >= 128 }
            val last = (strip.width - 1 downTo 0).firstOrNull { Color.alpha(strip.getPixel(it, 0)) >= 128 }
            return if (first == null || last == null) null
            else ((area.left + first)..(area.left + last + 1)).also { horizontalEdges = it }
        } finally {
            strip.recycle()
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Translucent drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun kmeerBubbleTier(screenWidth: Int): AssetTier = when (screenWidth) {
    in 720..800 -> AssetTier.HD
    in 1440..2400 -> AssetTier.QHD
    else -> AssetTier.FHD
}

internal fun kmeerSolidBubble(density: Float, color: Int): Drawable {
    val edge = (30f * density).toInt().coerceAtLeast(1)
    // Keep the generated corner shape while leaving the native 8 dp vertical pad on the painted body.
    val border = (3f * density).toInt()
    val radius = (10f * density).toInt().coerceAtMost(edge / 2).toFloat()
    val size = edge + border * 2
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    val end = edge.toFloat()
    canvas.translate(border.toFloat(), border.toFloat())
    val path = Path().apply {
        moveTo(radius, 0f)
        lineTo(end - radius, 0f)
        quadTo(end, 0f, end, radius)
        lineTo(end, end - radius)
        quadTo(end, end, end - radius, end)
        lineTo(radius, end)
        quadTo(0f, end, 0f, end - radius)
        lineTo(0f, radius)
        quadTo(0f, 0f, radius, 0f)
        close()
    }
    canvas.drawPath(path, paint)
    // C1533 uses a central 10-pixel stretch band for a generated patch.
    val stretch = minOf(10, size)
    val start = (size - stretch) / 2
    val axis = intArrayOf(start, start + stretch)
    val chunk = NinePatchFactory.buildChunk(size, size, NinePatchGuides(axis, axis, Rect()))
    val patch = NinePatchDrawable(null, bitmap, chunk, Rect(), null)
    return AuthoredBubblePatch(patch, null, null, null, size - stretch, size - stretch)
}
