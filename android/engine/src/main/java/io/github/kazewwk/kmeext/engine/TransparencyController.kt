package io.github.kazewwk.kmeext.engine

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import io.github.kazewwk.kmeext.theme.RuleMatch
import java.util.WeakHashMap

data class TransparencySpec(
    val containers: Map<String, List<RuleMatch>> = emptyMap(),
    val excluded: Set<String> = emptySet(),
)

class TransparencyController(private val spec: TransparencySpec, private val sourceName: (View) -> String?) {
    enum class Mode { OFF, BACKGROUND, OVERLAY, SURFACE }
    private val records = WeakHashMap<View, Drawable?>()

    fun mode(page: PageTracker.Page, transparent: Boolean, policy: TransparencyPolicy): Mode = when {
        page.excluded || page.key in spec.excluded || policy == TransparencyPolicy.DISABLE -> Mode.OFF
        !page.recognized -> Mode.OVERLAY
        transparent -> Mode.BACKGROUND
        else -> Mode.SURFACE
    }

    internal val lockedCount: Int get() = records.size

    fun apply(root: View, page: String, explicit: List<View> = emptyList()) {
        val selectors = spec.containers["global"].orEmpty() + spec.containers[page.takeUnless { it == "global" }].orEmpty()
        val selected = explicit.toHashSet()
        val present = hashSetOf<View>()
        visitViews(root) { view, depth ->
            if (view in selected || selectors.any { RuleEngine.matches(it, view, depth, sourceName) }) {
                present += view
                if (!records.containsKey(view)) {
                    records[view] = view.background
                    view.setTag(LOCK_TAG, lock)
                    setVisualBackground(view, null)
                }
            }
        }
        records.keys.toList().filterNot { it in present }.forEach(::restore)
    }

    fun restoreAll() = records.keys.toList().forEach(::restore)

    private fun restore(view: View) {
        view.setTag(LOCK_TAG, null)
        setVisualBackground(view, records.remove(view))
    }

    companion object {
        // Avoid colliding with the resource IDs used for keyed tags in the host package.
        private const val LOCK_TAG = 0x76656c01
        private val lock = Any()
        private val moduleWrite = ThreadLocal<Boolean>()

        fun isLocked(view: View): Boolean = view.getTag(LOCK_TAG) === lock

        internal fun install(safe: SafeHook) {
            val methods = mapOf("setBackground" to Drawable::class.java, "setBackgroundDrawable" to Drawable::class.java,
                "setBackgroundColor" to Int::class.javaPrimitiveType!!, "setBackgroundResource" to Int::class.javaPrimitiveType!!)
            for ((name, type) in methods) {
                safe.install(View::class.java.getMethod(name, type), Feature.TRANSPARENCY,
                    HookCallbacks(before = { call ->
                        val view = call.receiver as View
                        if (moduleWrite.get() != true && isLocked(view)) call.returnEarly(null)
                    }))
            }
        }

        internal fun setVisualBackground(view: View, drawable: Drawable?) {
            val previous = moduleWrite.get()
            moduleWrite.set(true)
            val left = view.paddingLeft
            val top = view.paddingTop
            val right = view.paddingRight
            val bottom = view.paddingBottom
            val relative = view.isPaddingRelative
            val start = view.paddingStart
            val end = view.paddingEnd
            try {
                view.background = drawable
                if (left != view.paddingLeft || top != view.paddingTop || right != view.paddingRight || bottom != view.paddingBottom) {
                    if (relative) view.setPaddingRelative(start, top, end, bottom) else view.setPadding(left, top, right, bottom)
                }
            } finally {
                if (previous == null) moduleWrite.remove() else moduleWrite.set(previous)
            }
        }
    }
}

internal fun visitViews(root: View, visit: (View, Int) -> Unit) {
    val pending = ArrayDeque<Pair<View, Int>>()
    pending.add(root to 0)
    while (pending.isNotEmpty()) {
        val (view, depth) = pending.removeLast()
        if (view is EngineLayer) continue
        visit(view, depth)
        if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) pending.add(view.getChildAt(i) to depth + 1)
    }
}

internal interface EngineLayer
