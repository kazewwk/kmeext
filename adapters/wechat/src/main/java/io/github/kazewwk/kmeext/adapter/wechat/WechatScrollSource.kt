package io.github.kazewwk.kmeext.adapter.wechat

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.AbsListView
import io.github.kazewwk.kmeext.engine.ScrollSource
import java.lang.ref.WeakReference

internal class WechatScrollSource(list: ViewGroup) : ScrollSource {
    private val target = WeakReference(list)
    private val recyclerMetrics = if (list is AbsListView) emptyList() else listOf(
        "computeVerticalScrollOffset", "computeVerticalScrollExtent", "computeVerticalScrollRange",
    ).map { list.javaClass.getMethod(it) }

    private var fromBottom: Boolean? = null

    override fun subscribe(listener: (Float) -> Unit): AutoCloseable {
        val list = target.get() ?: return AutoCloseable {}
        var last = -1f
        fun emit() {
            val topProgress = if (list is AbsListView) listProgress(list) else recyclerProgress(list)
            val value = if (topProgress == null) 0f else {
                if (fromBottom == null) fromBottom = when (list) {
                    is AbsListView -> when (topProgress) {
                        0f -> false
                        1f -> true
                        else -> list.isStackFromBottom
                    }
                    else -> topProgress == 1f
                }
                if (fromBottom == true) 1f - topProgress else topProgress
            }
            if (value != last) {
                last = value
                listener(value)
            }
        }
        val observer = list.viewTreeObserver
        val scroll = ViewTreeObserver.OnScrollChangedListener(::emit)
        val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> emit() }
        val firstDraw = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                list.viewTreeObserver.removeOnPreDrawListener(this)
                emit()
                return true
            }
        }
        observer.addOnScrollChangedListener(scroll)
        observer.addOnPreDrawListener(firstDraw)
        list.addOnLayoutChangeListener(layout)
        emit()
        return AutoCloseable {
            val current = if (observer.isAlive) observer else list.viewTreeObserver
            current.removeOnScrollChangedListener(scroll)
            current.removeOnPreDrawListener(firstDraw)
            list.removeOnLayoutChangeListener(layout)
        }
    }

    private fun recyclerProgress(list: ViewGroup): Float? {
        val (offset, extent, range) = recyclerMetrics.map { it.invoke(list) as Int }
        return progress(offset.toFloat(), (range - extent).toFloat())
    }

    private fun listProgress(list: AbsListView): Float? {
        val first = list.getChildAt(0) ?: return null
        val last = list.getChildAt(list.childCount - 1) ?: return null
        val firstFraction = (list.paddingTop - first.top) / first.height.coerceAtLeast(1).toFloat()
        val lastFraction = (last.bottom - list.height + list.paddingBottom) / last.height.coerceAtLeast(1).toFloat()
        val before = (list.firstVisiblePosition + firstFraction).coerceAtLeast(0f)
        val after = (list.count - list.lastVisiblePosition - 1 + lastFraction).coerceAtLeast(0f)
        return progress(before, before + after)
    }

    private fun progress(offset: Float, span: Float): Float? =
        if (span > 0f) (offset / span).coerceIn(0f, 1f) else null
}
