// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.NinePatchDrawable
import io.github.kazewwk.kmeext.render.asset.AssetTier

/** C1917 draws the skin independently of the host's text layout. */
class KmeerBubbleDrawable(private val artwork: Drawable, private val density: Float, private val margin: Insets) : Drawable() {
    override fun onBoundsChange(bounds: Rect) {
        fun dp(value: Float) = (value * density).toInt()
        val x = dp(.5f)
        val y = dp(1.6f)
        artwork.setBounds(bounds.left + dp(margin.left) - x, bounds.top + dp(margin.top) + y,
            bounds.right - dp(margin.right) + x, bounds.bottom - dp(margin.bottom) - y)
    }

    override fun draw(canvas: Canvas) {
        if (!artwork.bounds.isEmpty) artwork.draw(canvas)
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

internal fun kmeerSolidBubble(density: Float, color: Int): NinePatchDrawable {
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
    val chunk = NinePatchFactory.buildChunk(size, size, NinePatchGuides(axis, axis, Rect()))
    return NinePatchDrawable(null, bitmap, chunk, Rect(), null)
}
