package com.tencent.mm.ui.widget

import android.content.Context
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

class MMNeat7extView(context: Context) : View(context) {
    private var color = Color.WHITE
    var sampleText = "rendered sample"
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 16 * resources.displayMetrics.scaledDensity }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.color = color
        canvas.drawText(sampleText, paddingLeft.toFloat(), height / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    }

    fun getCurrentTextColor() = color
    fun setTextColor(color: Int) { this.color = color; invalidate() }
    fun renderedText(): CharSequence = sampleText
}
