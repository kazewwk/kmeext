package io.github.kazewwk.kmeext.engine

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import io.github.kazewwk.kmeext.render.DecorationSpec
import io.github.kazewwk.kmeext.render.ListFadeGeometry
import io.github.kazewwk.kmeext.render.ListTopFade
import io.github.kazewwk.kmeext.render.clipHeaderTop
import io.github.kazewwk.kmeext.render.hidePageAvatar
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.model.FadeUnit
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.ceil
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

    fun apply(bindings: PageBindings, spec: LayoutSpec, avatars: List<View> = emptyList(), includeBottomFade: Boolean = false) {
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
        val bottom = if (includeBottomFade) value.listBottomFade?.takeIf(Float::isFinite)
            ?.coerceIn(LayoutSpec.TOP_EFFECT_HEIGHT) ?: 0f else 0f
        val nextList = list?.takeUnless { bindings.ownsListFade }?.takeIf { fade > 0f || bottom > 0f }
        if (fadedList !== nextList) {
            fadedList?.setFade(null)
            fadedList = nextList
        }
        nextList?.let {
            val existing = it.getTag(LIST_FADE) as? Fade
            val bar = bindings.bottomBar.takeIf { includeBottomFade && bottom > 0f }
            if (existing?.length != fade || existing.bottom != bottom || existing.unit != value.fadeUnit ||
                existing.wechat != includeBottomFade || existing.bar !== bar)
                it.setFade(Fade(fade, bottom, value.fadeUnit, includeBottomFade, bar))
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

    private class Fade(
        val length: Float, val bottom: Float, val unit: FadeUnit, val wechat: Boolean, bar: View? = null,
    ) : ListFadeGeometry {
        private val barRef = bar?.let(::WeakReference)
        val bar: View? get() = barRef?.get()
        private val barPosition = IntArray(2)
        private val listPosition = IntArray(2)

        /** The top of a shown bar over the list, in the list's coordinates without scroll, or null. */
        private fun barTop(view: View): Int? {
            val over = bar?.takeIf { it.isShown && it.height > 0 } ?: return null
            over.getLocationInWindow(barPosition)
            view.getLocationInWindow(listPosition)
            return (barPosition[1] - listPosition[1]).takeIf { it < view.height }
        }

        /** The list's content end, in its own coordinates without scroll: its padding edge, or the top of a bar over it. */
        private fun contentEnd(view: View, barTop: Int? = barTop(view)): Int {
            val end = view.height - view.paddingBottom
            return barTop?.coerceIn(view.paddingTop, end) ?: end
        }

        private val legacy = if (wechat) null else ListTopFade()
        private val topPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
        private val bottomPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
        private var topStart = Float.NaN
        private var topLength = Float.NaN
        private var bottomEnd = Float.NaN
        private var bottomLength = Float.NaN
        var drawing = false

        override fun bands(view: View): List<Rect> {
            val scale = if (unit == FadeUnit.PX) 1f else view.resources.displayMetrics.density
            val left = view.paddingLeft
            val right = view.width - view.paddingRight
            val top = view.paddingTop
            val end = contentEnd(view)
            if (right <= left || end <= top) return emptyList()
            return buildList {
                if (length > 0f) add(Rect(left, top, right, minOf(end, top + ceil(length * scale).toInt())))
                if (wechat && bottom > 0f) {
                    val start = maxOf(top, end - ceil(bottom * scale).toInt())
                    val covered = lastOrNull()?.bottom ?: top
                    if (maxOf(start, covered) < end) add(Rect(left, maxOf(start, covered), right, end))
                }
            }
        }

        fun draw(list: ViewGroup, canvas: Canvas, content: () -> Unit) {
            val density = if (unit == FadeUnit.PX) 1f else list.resources.displayMetrics.density
            legacy?.let {
                return it.draw(canvas, list.width, list.height, length * density, content,
                    list.paddingLeft, list.paddingTop, list.paddingRight, list.paddingBottom)
            }
            val left = (list.scrollX + list.paddingLeft).toFloat()
            val right = (list.scrollX + list.width - list.paddingRight).toFloat()
            val top = (list.scrollY + list.paddingTop).toFloat()
            val barTop = barTop(list)
            val end = (list.scrollY + contentEnd(list, barTop)).toFloat()
            // Below a shown bar's top edge the list is cleared, so rows do not show through the bar.
            val clearTo = if (barTop != null) list.scrollY + list.height.toFloat() else end
            val height = (end - top).coerceAtLeast(0f)
            val topPixels = (length * density).coerceIn(0f, height)
            val bottomPixels = (bottom * density).coerceIn(0f, height)
            if (right <= left || topPixels == 0f && bottomPixels == 0f) return content()
            if (topPixels > 0f && (topStart != top || topLength != topPixels)) {
                topStart = top
                topLength = topPixels
                topPaint.shader = LinearGradient(0f, top, 0f, top + topPixels, Color.BLACK,
                    Color.TRANSPARENT, Shader.TileMode.CLAMP)
            }
            if (bottomPixels > 0f && (bottomEnd != end || bottomLength != bottomPixels)) {
                bottomEnd = end
                bottomLength = bottomPixels
                bottomPaint.shader = LinearGradient(0f, end - bottomPixels, 0f, end,
                    Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
            }
            val x = list.scrollX.toFloat()
            val y = list.scrollY.toFloat()
            val save = canvas.saveLayer(x, y, x + list.width, y + list.height, null)
            try {
                content()
                val mask = canvas.save()
                try {
                    val protected = list.getTag(LIST_PROTECTED) as? ProtectedContent
                    protected?.clipOut(list, canvas, top + topPixels, end - bottomPixels)
                    if (topPixels > 0f) canvas.drawRect(left, top, right, top + topPixels, topPaint)
                    if (bottomPixels > 0f) canvas.drawRect(left, end - bottomPixels, right, end, bottomPaint)
                } finally {
                    canvas.restoreToCount(mask)
                }
                // Protected rows keep their avatars in the fade, but nothing may show through the bar. The gradient's
                // clamped end clears everything below it.
                if (bottomPixels > 0f && clearTo > end) canvas.drawRect(left, end, right, clearTo, bottomPaint)
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }

    private class ProtectedContent(var views: () -> Sequence<View>) {
        private val position = android.graphics.Point()
        private val visible = Rect()

        fun clipOut(list: ViewGroup, canvas: Canvas, topEnd: Float, bottomStart: Float) {
            if (!list.getGlobalVisibleRect(visible, position)) return
            for (view in views()) {
                if (!view.isShown || !view.getGlobalVisibleRect(visible)) continue
                visible.offset(-position.x, -position.y)
                // Cover the resampled boundary when a host animates a row by a
                // fractional pixel. The fade itself still stays inside the viewport.
                visible.inset(-1, -1)
                if (visible.top < topEnd || visible.bottom > bottomStart) canvas.clipOutRect(visible)
            }
        }
    }

    companion object {
        private const val LIST_FADE = ListFadeGeometry.ENGINE_TAG
        private const val LIST_PROTECTED = 0x76656c07

        fun protectWechatFadeContent(list: ViewGroup, views: () -> Sequence<View>): AutoCloseable {
            val protected = (list.getTag(LIST_PROTECTED) as? ProtectedContent)?.apply { this.views = views }
                ?: ProtectedContent(views).also { list.setTag(LIST_PROTECTED, it) }
            return AutoCloseable {
                if (list.getTag(LIST_PROTECTED) === protected) list.setTag(LIST_PROTECTED, null)
            }
        }

        /** Called from a host list's dispatchDraw, while the page owns the binding. */
        fun drawListTopFade(list: ViewGroup, canvas: Canvas, content: () -> Unit) {
            val fade = list.getTag(LIST_FADE) as? Fade
            if (fade == null || fade.drawing) {
                content()
                return
            }
            fade.drawing = true
            try {
                fade.draw(list, canvas, content)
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

internal fun resolveWechatFade(spec: LayoutSpec, overrides: KmeerLab.Fade?, chat: Boolean, density: Float): LayoutSpec {
    val defaults = checkNotNull(KmeerLab.DEFAULTS.fade)
    val unitScale = if (spec.fadeUnit == FadeUnit.DP) density else 1f
    val top = if (chat) overrides?.chatTop else overrides?.homeTop
    val bottom = if (chat) overrides?.chatBottom else overrides?.homeBottom
    val defaultTop = if (chat) defaults.chatTop else defaults.homeTop
    val defaultBottom = if (chat) defaults.chatBottom else defaults.homeBottom
    return spec.copy(
        listTopFade = top?.toFloat() ?: spec.listTopFade?.times(unitScale) ?: defaultTop?.toFloat(),
        listBottomFade = bottom?.toFloat() ?: spec.listBottomFade?.times(unitScale) ?: defaultBottom?.toFloat(),
        fadeUnit = FadeUnit.PX,
    )
}
