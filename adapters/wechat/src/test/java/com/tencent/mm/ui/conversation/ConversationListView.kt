package com.tencent.mm.ui.conversation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.FrameLayout

class ConversationListView(context: Context) : FrameLayout(context) {
    @JvmField val surfacePaint = Paint()
    var drawHook: ((Canvas, () -> Unit) -> Unit)? = null

    init { setWillNotDraw(false) }

    override fun onDraw(canvas: Canvas) {
        val original = { canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), surfacePaint) }
        drawHook?.invoke(canvas, original) ?: original()
    }
}

class MainUIView(context: Context) : FrameLayout(context)
