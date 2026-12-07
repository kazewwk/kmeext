package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.view.View
import io.github.kazewwk.kmeext.engine.BubbleStyler
import io.github.kazewwk.kmeext.theme.model.Insets
import kotlin.math.roundToInt

/** The host measures the text against the drawable's authored content padding. */
internal fun BubbleStyler.placeWechatBubble(
    row: View, bubble: View, artwork: Drawable, margins: Insets?, authored: Rect?,
) {
    if (margins == null && authored == null) return
    val density = bubble.resources.displayMetrics.density
    val inset = Rect(
        ((margins?.left ?: 0f) * density).roundToInt(), ((margins?.top ?: 0f) * density).roundToInt(),
        ((margins?.right ?: 0f) * density).roundToInt(), ((margins?.bottom ?: 0f) * density).roundToInt(),
    )
    val original = Rect(bubble.paddingLeft, bubble.paddingTop, bubble.paddingRight, bubble.paddingBottom)
    val authoredPadding = authored ?: Rect()
    // Negative visual margins can paint beyond the view. The clipped view edge still needs the
    // authored padding. Positive visual margins add to the content inset, even in a narrow row.
    val content = Rect(
        maxOf(original.left, authoredPadding.left + inset.left.coerceAtLeast(0)),
        maxOf(original.top, authoredPadding.top + inset.top.coerceAtLeast(0)),
        maxOf(original.right, authoredPadding.right + inset.right.coerceAtLeast(0)),
        maxOf(original.bottom, authoredPadding.bottom + inset.bottom.coerceAtLeast(0)),
    )
    val relative = bubble.isPaddingRelative
    val start = bubble.paddingStart
    val end = bubble.paddingEnd
    val extraHeight = content.top + content.bottom - original.top - original.bottom
    val fixedSlots = generateSequence(bubble) { if (it === row) null else it.parent as? View }
        .mapNotNull { view ->
            view.layoutParams?.let { params -> if (params.height > 0) Triple(view, params, params.height) else null }
        }.toList()
    restoreWechatBubbleGeometry(bubble) {
        if (relative) bubble.setPaddingRelative(start, original.top, end, original.bottom)
        else bubble.setPadding(original.left, original.top, original.right, original.bottom)
        for ((view, params, height) in fixedSlots) {
            if (view.layoutParams === params && params.height == height + extraHeight) {
                params.height = height
                view.requestLayout()
            }
        }
    }
    for ((view, params, height) in fixedSlots) {
        if (extraHeight != 0) {
            params.height = height + extraHeight
            view.requestLayout()
        }
    }
    bubble.setPadding(content.left, content.top, content.right, content.bottom)
    wrapWechatBubble(bubble, artwork, WechatBubbleSurface(artwork, inset, content))
}

/** Place a single authored drawable. Content padding participates only in host measurement. */
internal class WechatBubbleSurface(
    artwork: Drawable, private val inset: Rect, private val padding: Rect,
) : DrawableWrapper(artwork) {
    private var horizontalEdges: IntRange? = null
    val contentPadding: Rect get() = Rect(padding)
    val visibleBounds: Rect get() = Rect(
        bounds.left + inset.left.coerceAtLeast(0), bounds.top + inset.top.coerceAtLeast(0),
        bounds.right - inset.right.coerceAtLeast(0), bounds.bottom - inset.bottom.coerceAtLeast(0),
    )

    /** The original patch may include transparent pixels outside the painted capsule. */
    fun paintedHorizontalEdges(): IntRange? {
        horizontalEdges?.let { return it }
        val region = visibleBounds
        val original = drawable ?: return null
        if (region.isEmpty) return null
        val strip = Bitmap.createBitmap(region.width(), 1, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(strip)
            canvas.translate(-region.left.toFloat(), -region.centerY().toFloat())
            original.draw(canvas)
            val first = (0 until strip.width).firstOrNull { strip.getPixel(it, 0) ushr 24 >= 128 }
            val last = (strip.width - 1 downTo 0).firstOrNull { strip.getPixel(it, 0) ushr 24 >= 128 }
            if (first == null || last == null) null
            else ((region.left + first)..(region.left + last + 1)).also { horizontalEdges = it }
        } finally {
            strip.recycle()
        }
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        horizontalEdges = null
        drawable?.setBounds(bounds.left + inset.left, bounds.top + inset.top,
            bounds.right - inset.right, bounds.bottom - inset.bottom)
    }
}
