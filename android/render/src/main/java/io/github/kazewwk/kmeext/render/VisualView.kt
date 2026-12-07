package io.github.kazewwk.kmeext.render

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

/** Base for visual-only overlays, including overlays with TextureView children. */
open class VisualView(context: Context) : FrameLayout(context) {
    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isFocusable = false
        setWillNotDraw(false)
    }

    final override fun dispatchTouchEvent(ev: MotionEvent): Boolean = false
    final override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = false
    final override fun onTouchEvent(event: MotionEvent): Boolean = false
}
