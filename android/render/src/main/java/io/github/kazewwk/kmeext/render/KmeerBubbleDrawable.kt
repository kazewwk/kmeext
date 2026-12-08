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

internal class AuthoredBubblePatch(
    drawable: Drawable, val sticker: Drawable?, val body: Drawable?, val paddingLimit: Rect?,
    val originalArtwork: Drawable? = null,
) : DrawableWrapper(drawable)

/** C1917 draws the skin independently of the host's text layout. */
class KmeerBubbleDrawable(artwork: Drawable, private val density: Float, private val margin: Insets) :
    DrawableWrapper(artwork) {
    private fun dp(value: Float) = (value * density).toInt()
    private val inset = Rect(dp(margin.left) - dp(.5f), dp(margin.top) + dp(1.6f),
        dp(margin.right) - dp(.5f), dp(margin.bottom) + dp(1.6f))
    private val hostOutsets = Rect()
    private val insetRelief = Rect()
    val extremeInsetLimit: Rect get() = Rect(reliefLimit(margin.left), reliefLimit(margin.top),
        reliefLimit(margin.right), reliefLimit(margin.bottom))
    val needsInsetLimit: Boolean get() = margin.left > 3f || margin.top > 3f || margin.right > 3f || margin.bottom > 3f

    private fun reliefLimit(margin: Float) = if (margin > 3f) dp(margin) else 0

    /** Release only the inward part of an extreme request, after the native text has laid out. */
    fun relieveExtremeInsets(relief: Rect) {
        val limit = extremeInsetLimit
        val bounded = Rect(relief.left.coerceIn(0, limit.left), relief.top.coerceIn(0, limit.top),
            relief.right.coerceIn(0, limit.right), relief.bottom.coerceIn(0, limit.bottom))
        if (insetRelief == bounded) return
        insetRelief.set(bounded)
        onBoundsChange(bounds)
        invalidateSelf()
    }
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
        drawable?.setBounds(bounds.left + inset.left - hostOutsets.left - insetRelief.left,
            bounds.top + inset.top - hostOutsets.top - insetRelief.top,
            bounds.right - inset.right + hostOutsets.right + insetRelief.right,
            bounds.bottom - inset.bottom + hostOutsets.bottom + insetRelief.bottom)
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

    val hasAuthoredBodyMask: Boolean get() = authoredPatch()?.body != null

    fun bodyPaddingLimit(): Rect? = authoredPatch()?.paddingLimit?.let(::Rect)

    fun stickerPaddingLimit(): Rect? = authoredPatch()?.takeIf { it.sticker != null }?.paddingLimit?.let(::Rect)

    /** Draw only the author ornament, with the same NinePatch geometry as the installed skin. */
    fun drawStickerMask(canvas: Canvas, destination: Rect = paintBounds) {
        authoredPatch()?.sticker?.let { drawMask(canvas, it, destination) }
    }

    /** Draw the visible body, excluding corner art. */
    fun drawBodyMask(canvas: Canvas, destination: Rect = paintBounds) {
        val mask = authoredPatch()?.body ?: drawable ?: return
        drawMask(canvas, mask, destination)
    }

    internal fun drawClearanceArtwork(canvas: Canvas, destination: Rect) {
        val original = authoredPatch()?.originalArtwork
        if (original != null) drawMask(canvas, original, destination) else draw(canvas)
    }

    private fun drawMask(canvas: Canvas, artwork: Drawable, destination: Rect) {
        if (destination.isEmpty) return
        val previous = artwork.copyBounds()
        try {
            artwork.bounds = destination
            artwork.draw(canvas)
        } finally {
            artwork.bounds = previous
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
    val border = (7f * density).toInt()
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
    // Generated art has no author content markers. Its own transparent border caps added clearance.
    val padding = Rect(border, border, border, border)
    val chunk = NinePatchFactory.buildChunk(size, size, NinePatchGuides(axis, axis, padding))
    val patch = NinePatchDrawable(null, bitmap, chunk, Rect(), null)
    return AuthoredBubblePatch(patch, sticker = null, body = null, paddingLimit = padding)
}
