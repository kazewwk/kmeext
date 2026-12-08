package androidx.recyclerview.widget

import android.content.Context
import android.graphics.Canvas
import android.view.WindowInsets
import android.widget.FrameLayout

class RecyclerView(context: Context) : FrameLayout(context) {
    var testInsets: WindowInsets? = null
    override fun getRootWindowInsets(): WindowInsets? = testInsets ?: super.getRootWindowInsets()

    var drawing: ((Canvas, () -> Unit) -> Unit)? = null

    override fun draw(canvas: Canvas) {
        val callback = drawing
        if (callback == null) super.draw(canvas) else callback(canvas) { super.draw(canvas) }
    }
}
