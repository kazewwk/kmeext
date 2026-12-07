package androidx.viewpager.widget

import android.content.Context
import android.graphics.Canvas
import android.widget.FrameLayout

open class ViewPager(context: Context) : FrameLayout(context) {
    var drawThroughHost: ((Canvas, () -> Unit) -> Unit)? = null

    override fun draw(canvas: Canvas) {
        val draw = { super.draw(canvas) }
        drawThroughHost?.invoke(canvas, draw) ?: draw()
    }
}
