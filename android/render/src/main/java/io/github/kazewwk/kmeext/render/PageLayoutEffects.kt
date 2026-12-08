// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.render

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.view.View
import kotlin.math.roundToInt

/** A bound fade exposes its painted bands in view coordinates. Clearing its tag skips the mask. */
interface ListFadeGeometry {
    fun bands(view: View): List<Rect>

    /** Optional viewport clip applied by the renderer in the same coordinate space as the bands. */
    val viewportClip: Rect? get() = null

    companion object {
        const val ENGINE_TAG = 0x76656c06
        const val QQ_TAG = 0x76656c08
    }
}

/** Clips a bound header without changing its layout or any pre-existing clip. */
fun clipHeaderTop(header: View, topDp: Float): AutoCloseable {
    val original = header.clipBounds
    val crop = (topDp * header.resources.displayMetrics.density).roundToInt().coerceAtLeast(0)
    if (crop == 0) return AutoCloseable {}
    fun update() {
        val bounds = original?.let(::Rect) ?: Rect(0, 0, header.width, header.height)
        bounds.top = maxOf(bounds.top, crop).coerceAtMost(bounds.bottom)
        header.clipBounds = bounds
    }
    val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
    header.addOnLayoutChangeListener(listener)
    update()
    return AutoCloseable {
        header.removeOnLayoutChangeListener(listener)
        header.clipBounds = original
    }
}

/** Apply while this page owns the View and close before the host reuses it. */
fun hidePageAvatar(avatar: View): AutoCloseable {
    if (avatar.visibility != View.VISIBLE) return AutoCloseable {}
    avatar.visibility = View.INVISIBLE
    return AutoCloseable { if (avatar.visibility == View.INVISIBLE) avatar.visibility = View.VISIBLE }
}

/** The adapter calls this from the list's local draw pass, with its content as [content]. */
class ListTopFade {
    private var fadeTop = -1f
    private var fadeHeight = 0f
    private val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

    fun draw(
        canvas: Canvas, width: Int, height: Int, fadePx: Float, content: () -> Unit,
    ) = draw(canvas, width, height, fadePx, content, 0, 0, 0, 0)

    fun draw(
        canvas: Canvas, width: Int, height: Int, fadePx: Float, content: () -> Unit,
        left: Int, top: Int, right: Int, bottom: Int,
    ) {
        val end = (width - right).toFloat()
        val start = top.toFloat()
        val fade = fadePx.coerceIn(0f, (height - top - bottom).coerceAtLeast(0).toFloat())
        if (fade == 0f || end <= left) {
            content()
            return
        }
        if (fadeTop != start || fadeHeight != fade) {
            fadeTop = start
            fadeHeight = fade
            paint.shader = LinearGradient(0f, start, 0f, start + fade, 0xff000000.toInt(), 0, Shader.TileMode.CLAMP)
        }
        val save = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        try {
            content()
            canvas.drawRect(left.toFloat(), start, end, start + fade, paint)
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
