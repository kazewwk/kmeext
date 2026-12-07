package io.github.kazewwk.velum.adapter.wechat

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.widget.ImageView
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.StateValue
import io.github.kazewwk.velum.theme.model.ThemeColor
import io.github.kazewwk.velum.theme.model.VisualState
import kotlin.math.roundToInt

internal class WechatTabIcon(
    private val spec: IconSpec?,
    private val barTint: StateValue<ThemeColor>?,
    resolve: (IconSpec.Image) -> Drawable?,
) {
    private val images = VisualState.entries.associateWith { state ->
        (spec?.forState(state) as? IconSpec.Image)?.let(resolve)
    }

    fun draw(
        icon: ImageView,
        canvas: Canvas,
        selected: Boolean,
        iconsEnabled: Boolean,
        barEnabled: Boolean,
        brushes: () -> List<Paint>,
        native: () -> Any?,
    ): Any? {
        val state = when {
            !icon.isEnabled -> VisualState.DISABLED
            icon.isPressed -> VisualState.PRESSED
            selected -> VisualState.SELECTED
            else -> VisualState.NORMAL
        }
        val image = images[state]?.takeIf { iconsEnabled }
        val width = icon.width - icon.paddingLeft - icon.paddingRight
        val height = icon.height - icon.paddingTop - icon.paddingBottom
        if (image != null && width > 0 && height > 0) {
            val sourceWidth = image.intrinsicWidth.takeIf { it > 0 } ?: width
            val sourceHeight = image.intrinsicHeight.takeIf { it > 0 } ?: height
            val scale = minOf(width.toFloat() / sourceWidth, height.toFloat() / sourceHeight)
            val drawWidth = (sourceWidth * scale).roundToInt()
            val drawHeight = (sourceHeight * scale).roundToInt()
            val left = icon.paddingLeft + (width - drawWidth) / 2
            val top = icon.paddingTop + (height - drawHeight) / 2
            image.setBounds(left, top, left + drawWidth, top + drawHeight)
            image.draw(canvas)
            return null
        }
        val tint = if (iconsEnabled) (spec?.forState(state) as? IconSpec.Tint)?.color?.get(state) else null
        val color = tint ?: barTint?.get(state)?.takeIf { barEnabled } ?: return native()
        val filter = PorterDuffColorFilter(color.argb, PorterDuff.Mode.SRC_IN)
        val previous = brushes().map { it to it.colorFilter }
        previous.forEach { (paint, _) -> paint.colorFilter = filter }
        return try { native() } finally {
            previous.forEach { (paint, original) -> paint.colorFilter = original }
        }
    }
}
