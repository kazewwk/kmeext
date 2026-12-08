package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.widget.ImageView
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlin.math.roundToInt

internal class WechatTabIcon(
    private val spec: IconSpec?,
    private val barTint: StateValue<ThemeColor>?,
    private val useNormalWhenSelected: Boolean = false,
    private val fallback: Drawable? = null,
    resolve: (IconSpec.Image) -> Drawable?,
) {
    var readableTint: Int? = null
    private data class Filter(val image: Drawable, val ink: Int, val colorFilter: ColorFilter)
    private var appliedFilter: Filter? = null

    fun requestedTint(selected: Boolean, fallback: Int?): Int? {
        val state = if (selected) VisualState.SELECTED else VisualState.NORMAL
        return (iconSpec(state) as? IconSpec.Tint)?.color?.get(state)?.argb ?: barColor(state) ?: fallback
    }

    private fun iconSpec(state: VisualState): IconSpec? =
        if (state == VisualState.SELECTED && spec is IconSpec.States && !useNormalWhenSelected) spec.values.selected
        else spec?.forState(state)

    private fun barColor(state: VisualState): Int? =
        (if (state == VisualState.SELECTED) barTint?.selected else barTint?.get(state))?.argb

    private val images = VisualState.entries.associateWith { state ->
        (iconSpec(state) as? IconSpec.Image)?.let(resolve)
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
        val contrast = readableTint.takeIf { barEnabled }
        val requested = iconSpec(state)
        val defaultArt = fallback.takeIf { requested == null || requested is IconSpec.Tint }
        val image = (images[state] ?: defaultArt)?.takeIf { iconsEnabled }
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
            val previous = image.colorFilter
            if (contrast != null) {
                val filtered = appliedFilter?.takeIf { it.image === image && it.ink == contrast }
                    ?: Filter(image, contrast, WechatIconContrast.filter(image, contrast)).also { appliedFilter = it }
                image.colorFilter = filtered.colorFilter
            }
            try { image.draw(canvas) } finally { if (contrast != null) image.colorFilter = previous }
            return null
        }
        val tint = if (iconsEnabled) (iconSpec(state) as? IconSpec.Tint)?.color?.get(state) else null
        val color = contrast ?: tint?.argb ?: barColor(state)?.takeIf { barEnabled } ?: return native()
        val filter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        val previous = brushes().map { it to it.colorFilter }
        previous.forEach { (paint, _) -> paint.colorFilter = filter }
        return try { native() } finally {
            previous.forEach { (paint, original) -> paint.colorFilter = original }
        }
    }
}
