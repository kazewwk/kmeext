package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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
    var muteIllustration = false
    private val secondaryArt = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(.18f) })
    private data class Filter(val image: Drawable, val ink: Int, val colorFilter: ColorFilter)
    private var appliedFilter: Filter? = null
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)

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
            val illustration = contrast != null && WechatIconContrast.isIllustrated(image)
            val inset = if (illustration) (3.5f * icon.resources.displayMetrics.density).roundToInt()
                .coerceAtMost((minOf(drawWidth, drawHeight) - 1).coerceAtLeast(0) / 3) else 0
            if (inset > 0 && contrast != null) {
                plate.color = contrast
                canvas.drawOval(left.toFloat(), top.toFloat(), (left + drawWidth).toFloat(),
                    (top + drawHeight).toFloat(), plate)
            }
            image.setBounds(left + inset, top + inset, left + drawWidth - inset, top + drawHeight - inset)
            val previous = image.colorFilter
            if (illustration && muteIllustration) image.colorFilter = secondaryArt
            if (contrast != null && !illustration) {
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
