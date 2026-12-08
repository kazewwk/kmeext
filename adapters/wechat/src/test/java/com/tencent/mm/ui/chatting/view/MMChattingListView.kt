package com.tencent.mm.ui.chatting.view

import android.content.Context
import android.graphics.Canvas
import android.widget.LinearLayout

class MMChattingListView(context: Context) : LinearLayout(context) {
    var drawHook: ((Canvas, Runnable) -> Unit)? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Like the real scrolling list, an offscreen row keeps its content height.
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(measuredWidth, resolveSize(measuredHeight, heightMeasureSpec))
    }

    override fun dispatchDraw(canvas: Canvas) {
        val draw = Runnable { super.dispatchDraw(canvas) }
        drawHook?.invoke(canvas, draw) ?: draw.run()
    }
}
