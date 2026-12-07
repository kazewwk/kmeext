package io.github.kazewwk.kmeext.render

import android.graphics.Matrix
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

/** Geometry uses encoded dimensions so decoding at reduced resolution cannot change placement. */
object ImagePlacement {
    fun bounds(
        out: RectF,
        sourceWidth: Float,
        sourceHeight: Float,
        width: Float,
        height: Float,
        placement: Placement,
        scroll: Float = 0f,
        parallaxX: Float = 0f,
        parallaxY: Float = 0f,
        overscan: Float = 0f,
        videoGeometry: VideoGeometry = VideoGeometry.STANDARD,
    ) {
        if (sourceWidth <= 0 || sourceHeight <= 0 || width <= 0 || height <= 0) {
            out.setEmpty()
            return
        }
        val padding = if (placement.scale == ScaleMode.CROP) overscan else 0f
        val sx = (width + 2f * padding) / sourceWidth
        val sy = (height + 2f * padding) / sourceHeight
        val scale = when (placement.scale) {
            ScaleMode.CROP -> max(sx, sy)
            ScaleMode.FIT -> min(sx, sy)
            ScaleMode.INSIDE -> if (videoGeometry == VideoGeometry.KMEER) {
                if (sourceHeight <= width && sourceHeight <= height) 1f else min(sx, sy)
            } else min(1f, min(sx, sy))
            ScaleMode.SCROLL -> sx
            else -> 1f
        }
        val w = if (placement.scale == ScaleMode.STRETCH) width else sourceWidth * scale
        val h = if (placement.scale == ScaleMode.STRETCH) height else sourceHeight * scale
        val x = -padding + (width + 2f * padding - w) * placement.align.x + parallaxX
        val y = if (placement.scale == ScaleMode.SCROLL) {
            val start = if (placement.anchor == ScrollAnchor.TOP) 0f else 1f
            val progress = if (placement.follow) scroll.coerceIn(0f, 1f) else 0f
            val anchor = if (start == 0f) progress else 1f - progress
            val shortAnchor = placement.shortImageAnchor ?: placement.anchor
            (height - h) * if (h > height) anchor else if (shortAnchor == ScrollAnchor.BOTTOM) 1f else 0f
        } else {
            -padding + (height + 2f * padding - h) * placement.align.y + parallaxY
        }
        out.set(x, y, x + w, y + h)
    }

    fun matrix(out: Matrix, dest: RectF, bitmapWidth: Int, bitmapHeight: Int) {
        out.setScale(dest.width() / bitmapWidth, dest.height() / bitmapHeight)
        out.postTranslate(dest.left, dest.top)
    }
}
