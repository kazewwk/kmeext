package com.tencent.mm.ui

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.FrameLayout
import android.widget.ImageView

class LauncherUI : Activity()
class LauncherUIBottomTabView(context: Context) : FrameLayout(context)
class TabIconView(context: Context) : ImageView(context) {
    @JvmField val paint = Paint()
    override fun onDraw(canvas: Canvas) = super.onDraw(canvas)
}

class FrostedContentView(context: Context) : FrameLayout(context) {
    @JvmField var bottomHeight = 100
    override fun dispatchDraw(canvas: Canvas) = super.dispatchDraw(canvas)
}
