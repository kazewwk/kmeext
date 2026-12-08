package androidx.recyclerview.widget

import android.content.Context
import android.graphics.Canvas
import android.view.WindowInsets
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

open class RecyclerView(context: Context) : FrameLayout(context) {
    var testInsets: WindowInsets? = null
    override fun getRootWindowInsets(): WindowInsets? = testInsets ?: super.getRootWindowInsets()

    private var fixtureOffset = 0

    fun moveFixtureContent(offset: Int) {
        fixtureOffset = offset
        val stack = itemStack ?: return
        val contentHeight = (0 until stack.childCount).sumOf { index ->
            val child = stack.getChildAt(index)
            val margins = child.layoutParams as ViewGroup.MarginLayoutParams
            child.height + margins.topMargin + margins.bottomMargin
        }
        // RecyclerView scrolls all adapter items. The fixture's linear stand-in must also
        // keep the rows below the first viewport when its content is translated.
        if (contentHeight > stack.height) {
            stack.layoutParams = stack.layoutParams.apply { height = contentHeight }
        }
        stack.translationY = -offset.toFloat()
    }

    override fun computeVerticalScrollOffset(): Int = fixtureOffset
    override fun computeVerticalScrollExtent(): Int = height
    override fun computeVerticalScrollRange(): Int = height + 960

    var decorateInsetsThroughHost: ((View, Rect) -> Rect)? = null

    private val itemStack get() = getChildAt(0) as? android.widget.LinearLayout
    fun getChildAdapterPosition(child: View): Int = itemStack?.indexOfChild(child) ?: indexOfChild(child)
    var rebindFixtureItems: (() -> Unit)? = null
    private val fixtureAdapter = Adapter({ itemStack?.childCount ?: childCount }) {
        post { if (isAttachedToWindow) rebindFixtureItems?.invoke() }
    }

    fun getAdapter() = fixtureAdapter

    class Adapter(private val size: () -> Int, private val rebind: () -> Unit) {
        fun getItemCount(): Int = size()
        fun notifyDataSetChanged() = rebind()
    }

    fun getItemDecorInsetsForChild(child: View): Rect =
        decorateInsetsThroughHost?.invoke(child, Rect()) ?: Rect()

    fun invalidateItemDecorations() {
        val stack = itemStack ?: return
        for (index in 0 until stack.childCount) {
            val child = stack.getChildAt(index)
            val params = child.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            val insets = getItemDecorInsetsForChild(child)
            if (params.topMargin != insets.top || params.bottomMargin != insets.bottom) {
                params.topMargin = insets.top
                params.bottomMargin = insets.bottom
                child.layoutParams = params
            }
        }
    }

    var drawThroughHost: ((Canvas, () -> Unit) -> Unit)? = null

    override fun draw(canvas: Canvas) {
        val draw = { super.draw(canvas) }
        drawThroughHost?.invoke(canvas, draw) ?: draw()
    }
}
