package io.github.kazewwk.velum.engine

import android.view.ViewGroup
import io.github.kazewwk.velum.theme.model.LayoutSpec
import java.util.WeakHashMap
import kotlin.math.roundToInt

class LayoutTuner(private val warn: (String) -> Unit = {}) {
    private data class Original(val left: Int, val top: Int, val right: Int, val bottom: Int, val clip: Boolean)
    private val applied = WeakHashMap<ViewGroup, Original>()

    fun apply(bindings: PageBindings, spec: LayoutSpec) {
        val value = clamp(spec, warn)
        val list = bindings.listContainer
        val header = bindings.headerContainer
        if (list != null) set(list, value.listInset ?: 0f,
            (value.listOffset ?: 0f) + if (header == null || header === list) value.headerHeight ?: 0f else 0f)
        if (header != null && header !== list) set(header, 0f, value.headerHeight ?: 0f)
    }

    private fun set(view: ViewGroup, inset: Float, offset: Float) {
        if (inset == 0f && offset == 0f) { restore(view); return }
        val original = applied.getOrPut(view) {
            Original(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom, view.clipToPadding)
        }
        val density = view.resources.displayMetrics.density
        val side = (inset * density).roundToInt()
        val top = ((offset * density).roundToInt() + original.top).coerceAtLeast(0)
        view.setPadding(original.left + side, top, original.right + side, original.bottom)
        view.clipToPadding = false
    }

    fun restore(view: ViewGroup) {
        val original = applied.remove(view) ?: return
        view.setPadding(original.left, original.top, original.right, original.bottom)
        view.clipToPadding = original.clip
    }

    fun restoreAll() = applied.keys.toList().forEach(::restore)

    companion object {
        fun clamp(spec: LayoutSpec, warn: (String) -> Unit = {}): LayoutSpec {
            fun bounded(name: String, value: Float?, bounds: ClosedFloatingPointRange<Float>): Float? {
                if (value == null) return null
                val result = if (value.isFinite()) value.coerceIn(bounds) else null
                if (result != value) warn("Velum layout ${name}: ${value} outside ${bounds}")
                return result
            }
            return LayoutSpec(bounded("headerHeight", spec.headerHeight, LayoutSpec.HEADER_HEIGHT),
                bounded("listInset", spec.listInset, LayoutSpec.LIST_INSET), bounded("listOffset", spec.listOffset, LayoutSpec.LIST_OFFSET))
        }
    }
}
