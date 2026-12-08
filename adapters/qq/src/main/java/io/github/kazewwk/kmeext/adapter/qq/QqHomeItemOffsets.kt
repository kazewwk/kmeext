// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import java.util.WeakHashMap

/** Apply C1971's first/last offsets to the RecyclerView's own decoration insets. */
internal class QqHomeItemOffsets(private val runtime: QqRuntime) {
    private data class Ends(val first: Int, val last: Int)
    private data class Insets(val result: Rect, val original: Rect, val applied: Rect)
    private val lists = WeakHashMap<ViewGroup, Ends>()
    private val collapsedSearch = WeakHashMap<ViewGroup, Int>()
    private val children = WeakHashMap<View, Insets>()

    fun install() {
        val method = runtime.named("androidx.recyclerview.widget.RecyclerView", "getItemDecorInsetsForChild", View::class.java)
            ?: return
        runtime.hook(method, Feature.LAYOUT, HookCallbacks(after = { call, value ->
            val list = call.receiver as? ViewGroup
            val child = call.args.firstOrNull() as? View
            val bounds = value as? Rect
            val ends = list?.let(lists::get)
            if (child != null && bounds != null && ends != null) {
                val prior = children[child]
                if (prior?.result === bounds && bounds == prior.applied) bounds.set(prior.original)
                val position = QqReflect.call(list, "getChildAdapterPosition", child) as? Int
                val adapter = QqReflect.call(list, "getAdapter")
                val count = QqReflect.call(adapter, "getItemCount") as? Int ?: 0
                val first = if (collapsedSearch[list] == 0) 1 else 0
                if (position != null && position in 0 until count && (position == first || position == count - 1)) {
                    val original = Rect(bounds)
                    if (position == first) bounds.top += ends.first
                    if (position == count - 1) bounds.bottom += ends.last
                    children[child] = Insets(bounds, original, Rect(bounds))
                } else children.remove(child)
            }
            value
        }))
    }

    fun apply(list: ViewGroup, first: Int, last: Int) {
        val ends = Ends(first, last)
        if (lists.put(list, ends) != ends) QqReflect.call(list, "invalidateItemDecorations")
    }

    fun searchChanged(list: ViewGroup, search: View?) {
        val position = search?.parents()?.takeWhile { it !== list }?.firstNotNullOfOrNull { node ->
            (QqReflect.call(list, "getChildAdapterPosition", node) as? Int)?.takeIf { it >= 0 }
        }
        val previous = if (position == null) collapsedSearch.remove(list) else collapsedSearch.put(list, position)
        if (previous != position && lists.containsKey(list)) QqReflect.call(list, "invalidateItemDecorations")
    }

    fun keep(activity: Activity, list: ViewGroup?) {
        lists.keys.toList().filter { it !== list && it.context.activity() === activity }.forEach { old ->
            lists.remove(old)
            collapsedSearch.remove(old)
            children.keys.toList().filter { it.parent === old }.forEach { child ->
                val previous = children.remove(child) ?: return@forEach
                if (previous.result == previous.applied) previous.result.set(previous.original)
            }
            QqReflect.call(old, "invalidateItemDecorations")
        }
    }
}
