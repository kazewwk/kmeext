package com.tencent.mm.ui.widget

import android.content.Context
import android.graphics.Color
import android.view.View

class MMNeat7extView(context: Context) : View(context) {
    private var color = Color.WHITE
    fun getCurrentTextColor() = color
    fun setTextColor(color: Int) { this.color = color }
    fun renderedText(): CharSequence = "rendered sample"
}
