package com.tencent.mm.ui.widget

import android.content.Context
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import io.github.kazewwk.kmeext.visuallint.HostText
import kotlin.math.ceil

class MMNeat7extView(context: Context) : View(context) {
    private var color = Color.WHITE
    var sampleText = "rendered sample"
    var hideInk = false
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 16 * resources.displayMetrics.scaledDensity }
    var lines: StaticLayout? = null
        private set

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val ideal = ceil(paint.measureText(sampleText)).toInt() + paddingLeft + paddingRight
        val width = resolveSize(ideal, widthMeasureSpec)
        val content = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        lines = StaticLayout.Builder.obtain(sampleText, 0, sampleText.length, paint, content)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(true)
            // W5 supplies a partial theme font, so glyphs may have taller fallback metrics.
            .setUseLineSpacingFromFallbacks(true)
            .build()
        setMeasuredDimension(width, resolveSize(checkNotNull(lines).height + paddingTop + paddingBottom, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (hideInk) return
        paint.color = color
        val save = canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        lines?.draw(canvas)
        canvas.restoreToCount(save)
    }

    fun layoutForLint(): HostText? = lines?.let { layout ->
        paint.color = color
        HostText(this, layout, paddingLeft, paddingTop) { hideInk = it }
    }

    fun setPressureTypeface(typeface: Typeface) {
        paint.typeface = typeface
        requestLayout()
    }

    fun getCurrentTextColor() = color
    fun setTextColor(color: Int) { this.color = color; invalidate() }
    fun renderedText(): CharSequence = sampleText
}
