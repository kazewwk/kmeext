package com.tencent.mm.ui

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.FrameLayout
import android.widget.ImageView

class LauncherUI : Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        setTheme(android.R.style.Theme_Material_NoActionBar)
        super.onCreate(savedInstanceState)
    }
}
class LauncherUIBottomTabView(context: Context) : FrameLayout(context)
class TabIconView(context: Context) : ImageView(context) {
    @JvmField val paint = Paint()
    var drawHook: ((Canvas, () -> Unit) -> Unit)? = null
    override fun onDraw(canvas: Canvas) {
        val original = {
            if (paint.colorFilter == null) super.onDraw(canvas) else {
                val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), paint)
                super.onDraw(canvas)
                canvas.restoreToCount(layer)
            }
        }
        drawHook?.invoke(canvas, original) ?: original()
    }
}

class FrostedContentView(context: Context) : FrameLayout(context) {
    @JvmField var bottomHeight = 100
    var bottomColor = 0
    private val paint = Paint()
    var drawHook: ((Canvas, () -> Unit) -> Unit)? = null

    override fun dispatchDraw(canvas: Canvas) {
        val original = {
            super.dispatchDraw(canvas)
            paint.color = bottomColor
            canvas.drawRect(0f, height.toFloat() - bottomHeight, width.toFloat(), height.toFloat(), paint)
        }
        drawHook?.invoke(canvas, original) ?: original()
    }
}

class ProfileDispatchTouchEventLayout(context: Context) : FrameLayout(context)
