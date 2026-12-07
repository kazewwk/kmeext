package com.tencent.qui.quiblurview

import android.content.Context
import android.widget.FrameLayout

class QQBlurViewWrapper(context: Context) : FrameLayout(context) {
    var enabled = true
        private set

    fun setEnableBlur(value: Boolean) {
        enabled = value
    }
}
