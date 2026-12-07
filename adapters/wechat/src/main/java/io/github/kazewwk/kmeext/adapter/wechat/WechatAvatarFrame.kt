package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.model.AvatarStyle
import io.github.kazewwk.kmeext.theme.model.Background
import kotlin.math.roundToInt

/** A Kmeer frame may have an opaque center. Keep the native image inside its original outline. */
internal class WechatAvatarFrame(
    private val image: Drawable,
    private val hole: Rect,
    private val outset: Int,
) : Drawable() {
    override fun onBoundsChange(bounds: Rect) {
        image.setBounds(bounds.left - outset, bounds.top - outset, bounds.right + outset, bounds.bottom + outset)
        hole.set(bounds)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipOutRect(hole)
        image.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) { image.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { image.colorFilter = colorFilter }
    @Deprecated("Platform drawable contract")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun WindowStylers.frameAvatar(view: ImageView, style: AvatarStyle): Boolean {
    val source = style.frame ?: run { avatar.apply(view); return true }
    val parent = view.parent as? View ?: return false
    val image = drawable(view, Background.Image(source)) ?: return false
    val density = view.resources.displayMetrics.density
    val outset = ((4f - (style.frameInset ?: 0f)).coerceIn(2f, 8f) * density).roundToInt()
    val frame = WechatAvatarFrame(image, Rect(), outset)
    fun place() = frame.setBounds(view.left, view.top, view.right, view.bottom)
    val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }
    place()
    parent.overlay.add(frame)
    view.addOnLayoutChangeListener(listener)
    onVisualRestore(view, "wechatAvatarFrame") {
        it.removeOnLayoutChangeListener(listener)
        parent.overlay.remove(frame)
    }
    return true
}
