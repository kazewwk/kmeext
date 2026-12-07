package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.view.View
import io.github.kazewwk.kmeext.engine.BubbleStyler
import io.github.kazewwk.kmeext.theme.model.Insets
import kotlin.math.roundToInt

/** The host measures the text against the drawable's authored content padding. */
internal fun BubbleStyler.placeWechatBubble(
    row: View, bubble: View, artwork: Drawable, margins: Insets?, authored: Rect?, fill: Int?,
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
    wrapWechatBubble(bubble, artwork, WechatBubbleSurface(artwork, inset, content, fill, 12f * density))
}

/** Preserve the artwork's frame and paint the message bed under the complete padded content area. */
internal class WechatBubbleSurface(
    artwork: Drawable, private val inset: Rect, private val padding: Rect,
    color: Int?, private val radius: Float,
) : DrawableWrapper(artwork) {
    private val paint = color?.let { Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = it } }
    private val patch = RectF()
    private val textBed = RectF()
    val contentPadding: Rect get() = Rect(padding)
    val visibleBounds: Rect get() = Rect(
        maxOf(bounds.left, patch.left.toInt()), maxOf(bounds.top, patch.top.toInt()),
        minOf(bounds.right, patch.right.toInt()), minOf(bounds.bottom, patch.bottom.toInt()),
    )

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        patch.set((bounds.left + inset.left).toFloat(), (bounds.top + inset.top).toFloat(),
            (bounds.right - inset.right).toFloat(), (bounds.bottom - inset.bottom).toFloat())
        drawable?.setBounds(patch.left.toInt(), patch.top.toInt(), patch.right.toInt(), patch.bottom.toInt())
        textBed.set((bounds.left + padding.left).toFloat(), (bounds.top + padding.top).toFloat(),
            (bounds.right - padding.right).toFloat(), (bounds.bottom - padding.bottom).toFloat())
    }

    override fun draw(canvas: Canvas) {
        if (patch.isEmpty) return
        paint?.let { canvas.drawRoundRect(patch, radius, radius, it) }
        super.draw(canvas)
        paint?.let { if (!textBed.isEmpty) canvas.drawRect(textBed, it) }
    }
}
