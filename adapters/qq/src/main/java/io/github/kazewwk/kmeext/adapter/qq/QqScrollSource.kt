package io.github.kazewwk.kmeext.adapter.qq

import android.view.View
import android.view.ViewTreeObserver
import android.widget.AbsListView
import android.widget.ScrollView
import io.github.kazewwk.kmeext.engine.ScrollSource

/** The selected wallpaper anchor describes the initial frame, including chats that open at the bottom. */
internal data class QqScrollSource(private val view: View, private val canStartAtBottom: Boolean) : ScrollSource {
    override fun subscribe(listener: (Float) -> Unit): AutoCloseable {
        val range = metric("computeVerticalScrollRange")
        val extent = metric("computeVerticalScrollExtent")
        val offset = metric("computeVerticalScrollOffset")
        val progress = QqScrollProgress(canStartAtBottom)
        var last = 0f
        var drawn = false
        fun position() {
            if (!drawn) return
            val top = when (view) {
                is ScrollView -> {
                    val child = view.getChildAt(0)
                    physicalProgress(view.scrollY, (child?.height ?: 0) - view.height + view.paddingTop + view.paddingBottom)
                }
                is AbsListView -> {
                    val count = view.count - view.childCount
                    physicalProgress(view.firstVisiblePosition, count)
                }
                else -> physicalProgress(offset?.invoke(view) as? Int ?: 0,
                    (range?.invoke(view) as? Int ?: 0) - (extent?.invoke(view) as? Int ?: 0))
            }
            val result = progress.fromTop(top)
            if (last != result) {
                last = result
                listener(result)
            }
        }
        val scroll = ViewTreeObserver.OnScrollChangedListener(::position)
        val layout = ViewTreeObserver.OnGlobalLayoutListener(::position)
        val firstFrame = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                view.viewTreeObserver.removeOnPreDrawListener(this)
                drawn = true
                position()
                return true
            }
        }
        val observer = view.viewTreeObserver
        observer.addOnScrollChangedListener(scroll)
        observer.addOnGlobalLayoutListener(layout)
        observer.addOnPreDrawListener(firstFrame)
        listener(0f)
        return AutoCloseable {
            val current = if (observer.isAlive) observer else view.viewTreeObserver
            current.removeOnScrollChangedListener(scroll)
            current.removeOnGlobalLayoutListener(layout)
            current.removeOnPreDrawListener(firstFrame)
        }
    }

    private fun metric(name: String) = QqReflect.methods(view.javaClass, name).firstOrNull { it.parameterCount == 0 }

    private fun physicalProgress(offset: Int, span: Int): Float? =
        if (span <= 0) null else (offset.toFloat() / span).coerceIn(0f, 1f)
}

internal class QqScrollProgress(private val canStartAtBottom: Boolean) {
    private var fromBottom: Boolean? = null

    fun fromTop(top: Float?): Float {
        if (top == null) return 0f
        if (fromBottom == null) fromBottom = canStartAtBottom && top >= .99f
        return if (fromBottom == true) 1f - top else top
    }
}
