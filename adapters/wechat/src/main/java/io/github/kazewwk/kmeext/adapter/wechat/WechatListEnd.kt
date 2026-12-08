package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.core.graphics.ColorUtils
import io.github.kazewwk.kmeext.engine.InstalledVisualBackground
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.render.wallpaperTailRow
import io.github.kazewwk.kmeext.theme.ThemeView
import kotlin.math.roundToInt

internal fun WindowStylers.bindWechatListEnd(
    host: View, list: ViewGroup, theme: ThemeView, geometry: ThemeView, groupSurface: Int? = null,
) {
    val fade = WechatListEnd(host, list, theme, geometry, groupSurface,
        groupSurface?.let { drawable(host, wechatSecondaryListUnderlay(host, it)) })
    backgroundDrawable(host, fade)
    val observer = list.viewTreeObserver
    observer.addOnPreDrawListener(fade)
    onVisualRestore(host, "wechatListEnd") {
        (if (observer.isAlive) observer else list.viewTreeObserver).removeOnPreDrawListener(fade)
    }
}

internal fun View.continuesIntoWechatWallpaper(): Boolean =
    ((parent as? View)?.background as? WechatListEnd)?.containsTail(this) == true

/** A background continuation of the last themed row, inside the existing list viewport. */
private class WechatListEnd(
    private val host: View,
    private val list: ViewGroup,
    private val theme: ThemeView,
    private val geometry: ThemeView,
    private val groupSurface: Int?,
    private val fallback: Drawable?,
) : Drawable(), ViewTreeObserver.OnPreDrawListener {
    private val paint = Paint()
    private val origin = IntArray(2)
    private val position = IntArray(2)
    private val density = host.resources.displayMetrics.density
    private var opacity = 255
    private var edge: Edge? = null
    private var gradient: LinearGradient? = null

    private data class Edge(
        val row: View, val left: Int, val right: Int, val top: Int, val viewportBottom: Int, val color: Int,
    )

    fun containsTail(row: View): Boolean = edge?.row === row

    override fun onPreDraw(): Boolean {
        val next = findEdge()
        if (edge == next) return true
        val previousRow = edge?.row
        if (previousRow !== next?.row) {
            previousRow?.invalidate()
            next?.row?.invalidate()
        }
        edge = next
        gradient = next?.let {
            LinearGradient(0f, it.top.toFloat(), 0f, it.top + 24f * density,
                it.color, it.color and 0x00ffffff, Shader.TileMode.CLAMP)
        }
        invalidateSelf()
        return true
    }

    private fun findEdge(): Edge? {
        val row = list.wallpaperTailRow()?.takeIf(InstalledVisualBackground::isInstalled) ?: return null
        val surface = wechatRowSurface(row, theme, geometry, secondary = groupSurface != null)
        val inset = surface.inset
        host.getLocationInWindow(origin)
        list.getLocationInWindow(position)
        val viewportBottom = minOf(host.height, position[1] - origin[1] + list.height - list.paddingBottom)
        row.getLocationInWindow(position)
        val x = position[0] - origin[0]
        val left = x + ((inset?.left ?: 0f) * density).roundToInt()
        val right = x + row.width - ((inset?.right ?: 0f) * density).roundToInt()
        val top = position[1] - origin[1] + row.height - ((inset?.bottom ?: 0f) * density).roundToInt()
        if (left >= right || top !in 0 until viewportBottom) return null
        val color = groupSurface?.let { ColorUtils.compositeColors(surface.color.argb, it) } ?: surface.color.argb
        return Edge(row, left, right, top, viewportBottom, color)
    }

    override fun draw(canvas: Canvas) {
        val current = edge
        if (current == null) {
            fallback?.draw(canvas)
            return
        }
        groupSurface?.let { color ->
            paint.shader = null
            paint.color = color
            paint.alpha = Color.alpha(color) * opacity / 255
            canvas.drawRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), current.top.toFloat(), paint)
        }
        paint.shader = gradient
        paint.alpha = opacity
        canvas.drawRect(current.left.toFloat(), current.top.toFloat(), current.right.toFloat(),
            minOf(current.viewportBottom.toFloat(), current.top + 24f * density), paint)
    }

    override fun onBoundsChange(bounds: Rect) { fallback?.bounds = bounds }

    override fun setAlpha(alpha: Int) {
        opacity = alpha
        fallback?.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        fallback?.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Translucent list background")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
