package com.tencent.mobileqq.springhb.widget

import android.content.Context
import android.view.MotionEvent
import android.widget.FrameLayout

class HongBaoSmartRefreshLayout(context: Context) : FrameLayout(context) {
    var releasePull: (() -> Unit)? = null
    private var start = 0f
    private var pulled = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val release = releasePull ?: return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                start = event.y
                pulled = false
            }
            MotionEvent.ACTION_MOVE -> pulled = event.y - start > 115 * resources.displayMetrics.density
            MotionEvent.ACTION_UP -> if (pulled) release()
        }
        return true
    }
}
