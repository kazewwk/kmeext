package io.github.kazewwk.velum.render

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.view.View
import kotlin.math.roundToInt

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
    val previous = avatar.visibility
    avatar.visibility = View.INVISIBLE
    return AutoCloseable { avatar.visibility = previous }
}

/** The adapter calls this from the list's local draw pass, with its content as [content]. */
class ListTopFade {
    private var height = 0f
    private val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

    fun draw(canvas: Canvas, width: Int, height: Int, fadePx: Float, content: () -> Unit) {
        val fade = fadePx.coerceIn(0f, height.toFloat())
        if (fade == 0f || width <= 0) {
            content()
            return
        }
        if (this.height != fade) {
            this.height = fade
            paint.shader = LinearGradient(0f, 0f, 0f, fade, 0xff000000.toInt(), 0, Shader.TileMode.CLAMP)
        }
        val save = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        try {
            content()
            canvas.drawRect(0f, 0f, width.toFloat(), fade, paint)
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
