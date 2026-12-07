package io.github.kazewwk.kmeext.engine

import android.app.Activity
import android.graphics.Canvas
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import io.github.kazewwk.kmeext.render.DecorationSpec
import io.github.kazewwk.kmeext.render.ListTopFade
import io.github.kazewwk.kmeext.render.clipHeaderTop
import io.github.kazewwk.kmeext.render.hidePageAvatar
import io.github.kazewwk.kmeext.theme.model.FadeUnit
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import java.util.WeakHashMap
import kotlin.math.roundToInt

interface PageAvatarSource {
    fun pageAvatars(activity: Activity, page: String): List<View>
}

class LayoutTuner(private val warn: (String) -> Unit = {}) {
    private data class Original(val left: Int, val top: Int, val right: Int, val bottom: Int, val clip: Boolean)
    private val applied = WeakHashMap<ViewGroup, Original>()

    private val hiddenAvatars = mutableMapOf<View, AutoCloseable>()
    private var header: Pair<View, Float>? = null
    private var headerClip: AutoCloseable? = null
    private var fadedList: ViewGroup? = null

    fun apply(bindings: PageBindings, spec: LayoutSpec, avatars: List<View> = emptyList()) {
        val value = clamp(spec, warn)
        val list = bindings.listContainer?.takeUnless { it === bindings.headerContainer }
        applied.keys.toList().filter { it !== list }.forEach(::restorePadding)
        list?.let { set(it, value.listInset ?: 0f, value.listOffset ?: 0f) }

        val nextHeader = bindings.headerContainer?.takeUnless { it === bindings.listContainer }?.let { view ->
            value.headerClipTop?.takeIf { it > 0f }?.let { view to it }
        }
        if (header != nextHeader) {
            headerClip?.close()
            header = nextHeader
            headerClip = nextHeader?.let { (view, dp) -> clipHeaderTop(view, dp) }
        }

        val hidden = if (value.avatarVisible == false) avatars.toSet() else emptySet()
        (hiddenAvatars.keys - hidden).forEach { hiddenAvatars.remove(it)?.close() }
        hidden.forEach { avatar -> hiddenAvatars.getOrPut(avatar) { hidePageAvatar(avatar) } }

        val fade = value.listTopFade ?: 0f
        val nextList = list?.takeIf { fade > 0f }
        if (fadedList !== nextList) {
            fadedList?.setFade(null)
            fadedList = nextList
        }
        nextList?.let {
            val existing = it.getTag(LIST_FADE) as? Fade
            if (existing?.length != fade || existing.unit != value.fadeUnit) it.setFade(Fade(fade, value.fadeUnit))
        }
    }

    internal fun nativeHeaderHeight(header: View?, requestedDp: Float): Float {
        val native = header?.height?.takeIf { it > 0 } ?: return minOf(requestedDp, 56f)
        return minOf(requestedDp, native / header.resources.displayMetrics.density)
    }

    internal fun headerDecoration(view: View, heightDp: Float?, decoration: DecorationSpec): DecorationSpec? {
        if (heightDp == null || decoration.anchor.y != 0f) return decoration
        val density = view.resources.displayMetrics.density
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val status = view.rootWindowInsets?.let {
            if (Build.VERSION.SDK_INT >= 30) it.getInsets(WindowInsets.Type.statusBars()).top
            else {
                @Suppress("DEPRECATION")
                minOf(it.systemWindowInsetTop, it.stableInsetTop)
            }
        } ?: 0
        val top = (status - location[1]).coerceAtLeast(0) / density
        val height = (heightDp - decoration.insetDp.top - decoration.insetDp.bottom).coerceAtLeast(0f)
        if (height == 0f) return null
        return decoration.copy(
            heightDp = minOf(height, decoration.heightDp ?: height),
            insetDp = decoration.insetDp.copy(top = decoration.insetDp.top + top),
        )
    }

    private fun set(view: ViewGroup, inset: Float, offset: Float) {
        if (inset == 0f && offset == 0f) { restorePadding(view); return }
        val original = applied.getOrPut(view) {
            Original(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom, view.clipToPadding)
        }
        val density = view.resources.displayMetrics.density
        val side = (inset * density).roundToInt()
        val top = ((offset * density).roundToInt() + original.top).coerceAtLeast(0)
        if (view.paddingLeft != original.left + side || view.paddingTop != top ||
            view.paddingRight != original.right + side || view.paddingBottom != original.bottom
        ) view.setPadding(original.left + side, top, original.right + side, original.bottom)
        view.clipToPadding = false
    }

    fun restore(view: ViewGroup) {
        restorePadding(view)
        if (header?.first === view) clearHeader()
        if (fadedList === view) clearFade()
    }

    private fun restorePadding(view: ViewGroup) {
        val original = applied.remove(view) ?: return
        view.setPadding(original.left, original.top, original.right, original.bottom)
        view.clipToPadding = original.clip
    }

    fun restoreAll() {
        applied.keys.toList().forEach(::restorePadding)
        clearHeader()
        hiddenAvatars.values.forEach(AutoCloseable::close)
        hiddenAvatars.clear()
        clearFade()
    }

    private fun clearHeader() {
        headerClip?.close()
        headerClip = null
        header = null
    }

    private fun clearFade() {
        fadedList?.setFade(null)
        fadedList = null
    }

    private fun ViewGroup.setFade(fade: Fade?) {
        setTag(LIST_FADE, fade)
        invalidate()
    }

    private class Fade(val length: Float, val unit: FadeUnit, val renderer: ListTopFade = ListTopFade()) {
        var drawing = false
    }

    companion object {
        private const val LIST_FADE = 0x76656c06

        /** Called from a host list's dispatchDraw, while the page owns the binding. */
        fun drawListTopFade(list: ViewGroup, canvas: Canvas, content: () -> Unit) {
            val fade = list.getTag(LIST_FADE) as? Fade
            if (fade == null || fade.drawing) {
                content()
                return
            }
            fade.drawing = true
            try {
                val pixels = if (fade.unit == FadeUnit.PX) fade.length else fade.length * list.resources.displayMetrics.density
                fade.renderer.draw(canvas, list.width, list.height, pixels, content,
                    left = list.paddingLeft, top = list.paddingTop,
                    right = list.paddingRight, bottom = list.paddingBottom,
                )
            } finally {
                fade.drawing = false
            }
        }

        fun clamp(spec: LayoutSpec, warn: (String) -> Unit = {}): LayoutSpec {
            fun bounded(name: String, value: Float?, bounds: ClosedFloatingPointRange<Float>): Float? {
                if (value == null) return null
                val result = if (value.isFinite()) value.coerceIn(bounds) else null
                if (result != value) warn("Kmeext layout ${name}: ${value} outside ${bounds}")
                return result
            }
            return spec.copy(
                headerHeight = bounded("headerHeight", spec.headerHeight, LayoutSpec.HEADER_HEIGHT),
                listInset = bounded("listInset", spec.listInset, LayoutSpec.LIST_INSET),
                listOffset = bounded("listOffset", spec.listOffset, LayoutSpec.LIST_OFFSET),
                listTopFade = bounded("listTopFade", spec.listTopFade, LayoutSpec.TOP_EFFECT_HEIGHT),
                headerClipTop = bounded("headerClipTop", spec.headerClipTop, LayoutSpec.TOP_EFFECT_HEIGHT),
            )
        }
    }
}
