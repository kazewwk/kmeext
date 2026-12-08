package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView

internal fun WindowStylers.styleWechatNotice(label: TextView, theme: ThemeView) {
    val palette = WechatPullDownPalette.from(theme)
    backgroundDrawable(label, WechatNoticeCapsule(label, palette.surface))
    chromeForeground(label, palette.text.defaultColor)
}

private class WechatNoticeCapsule(private val label: TextView, color: Int) : Drawable() {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    override fun draw(canvas: Canvas) {
        val density = label.resources.displayMetrics.density
        val layout = label.layout
        val textWidth = layout?.let { line -> (0 until line.lineCount).maxOfOrNull(line::getLineWidth) }
            ?: label.paint.measureText(label.text.toString())
        val width = (textWidth + 16 * density).coerceAtMost(bounds.width().toFloat())
        val height = ((layout?.height?.toFloat() ?: label.textSize) + 4 * density).coerceAtMost(bounds.height().toFloat())
        val cx = bounds.exactCenterX()
        val y = (bounds.top + label.totalPaddingTop - 2 * density)
            .coerceIn(bounds.top.toFloat(), bounds.bottom - height)
        canvas.drawRoundRect(cx - width / 2, y, cx + width / 2, y + height,
            8 * density, 8 * density, brush)
    }
    override fun setAlpha(alpha: Int) { brush.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { brush.colorFilter = colorFilter }
    @Deprecated("Platform drawable contract")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
