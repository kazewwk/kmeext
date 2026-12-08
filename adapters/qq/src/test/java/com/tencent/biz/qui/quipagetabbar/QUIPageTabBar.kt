package com.tencent.biz.qui.quipagetabbar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

class QUIPageTabBar(context: Context) : HorizontalScrollView(context) {
    val tabRow = LinearLayout(context)
    var currentPosition = 0
        set(position) {
            field = position
            for (index in 0 until tabRow.childCount) {
                val label = tabRow.getChildAt(index) as TextView
                label.setTextColor(if (index == position) 0xff17243e.toInt() else 0xff394762.toInt())
                label.typeface = if (index == position) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            invalidate()
        }

    private val divider = Paint().apply { color = 0xff667da5.toInt() }

    init {
        addView(tabRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, height - 3f, width.toFloat(), height.toFloat(), divider)
    }
}
