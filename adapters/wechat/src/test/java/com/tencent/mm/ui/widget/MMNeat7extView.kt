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
    var wrap = false
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 16 * resources.displayMetrics.scaledDensity }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (wrap) {
            val layout = layoutForWidth(measuredWidth)
            val required = paddingTop + layout.height + paddingBottom
            setMeasuredDimension(measuredWidth, resolveSize(required, heightMeasureSpec))
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val text = layoutForLint()
        canvas.save()
        canvas.translate(text.left.toFloat(), text.top.toFloat())
        text.layout.draw(canvas)
        canvas.restore()
    }

    fun layoutForLint(): HostText {
        val layout = layoutForWidth(width)
        return HostText(this, layout, paddingLeft, if (wrap) paddingTop else (height - layout.height) / 2)
    }

    private fun layoutForWidth(width: Int): Layout {
        paint.color = color
        val available = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        val lineWidth = if (wrap) available else maxOf(available, ceil(Layout.getDesiredWidth(sampleText, paint)).toInt())
        return StaticLayout.Builder.obtain(sampleText, 0, sampleText.length, paint, lineWidth)
            .setIncludePad(false).build()
    }

    fun setTypeface(face: Typeface) {
        paint.typeface = face
        requestLayout()
        invalidate()
    }

    fun getCurrentTextColor() = color
    fun setTextColor(color: Int) { this.color = color; invalidate() }
    fun renderedText(): CharSequence = sampleText
}
