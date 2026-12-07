package io.github.kazewwk.kmeext.render

import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper

/** Insets only the painted bounds. The View's padding, minimum size and touch region are independent. */
class InsetCardDrawable(content: Drawable, private val insetsPx: Rect) : DrawableWrapper(content) {
    constructor(color: Int, insetsPx: Rect) : this(ColorDrawable(color), insetsPx)

    override fun onBoundsChange(bounds: Rect) {
        val left = bounds.left + insetsPx.left
        val top = bounds.top + insetsPx.top
        drawable?.setBounds(left, top, maxOf(left, bounds.right - insetsPx.right), maxOf(top, bounds.bottom - insetsPx.bottom))
    }

    override fun getPadding(padding: Rect): Boolean { padding.setEmpty(); return false }
    override fun getMinimumWidth() = 0
    override fun getMinimumHeight() = 0
}
