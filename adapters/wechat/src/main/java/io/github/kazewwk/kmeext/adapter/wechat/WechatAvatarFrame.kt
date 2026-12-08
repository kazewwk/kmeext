package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.model.AvatarStyle
import io.github.kazewwk.kmeext.theme.model.Background
import java.util.WeakHashMap
import kotlin.math.roundToInt

private val acceptedFrames = WeakHashMap<Bitmap, Boolean>()

/** Older imports may have mapped Kmeer's home toolbar portrait to the avatar-frame slot. */
internal fun isCompleteWechatAvatarFrame(image: Bitmap): Boolean = acceptedFrames.getOrPut(image) {
    val left = image.width * 3 / 10
    val right = image.width * 7 / 10
    val top = image.height * 3 / 10
    val bottom = image.height * 7 / 10
    fun painted(xs: IntRange, ys: IntRange) = ys.any { y -> xs.any { x -> image.getPixel(x, y) ushr 24 > 32 } }
    image.width >= 8 && image.height >= 8 &&
        (top until bottom).all { y -> (left until right).all { x -> image.getPixel(x, y) ushr 24 == 0 } } &&
        listOf(painted(left until right, 0 until top), painted(left until right, bottom until image.height),
            painted(0 until left, top until bottom), painted(right until image.width, top until bottom)).count { it } >= 3
}

private class WechatAvatarFrame(
    private val image: Drawable,
    private val avatar: ImageView,
    private val parent: View,
) : Drawable() {
    private val clip = Rect()
    override fun onBoundsChange(bounds: Rect) { image.bounds = bounds }

    override fun draw(canvas: Canvas) {
        // A parent overlay escapes the portrait's outline but must fit the entire row viewport.
        if (avatar.visibility == View.VISIBLE && parent.getLocalVisibleRect(clip) && clip.contains(bounds)) {
            image.draw(canvas)
        }
    }

    override fun setAlpha(alpha: Int) { image.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { image.colorFilter = colorFilter }
    @Deprecated("Platform drawable contract")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun WindowStylers.frameAvatar(view: ImageView, style: AvatarStyle): Boolean {
    val source = style.frame ?: run { avatar.apply(view); return true }
    val parent = view.parent as? View ?: return false
    val image = drawable(view, Background.Image(source)) as? BitmapDrawable ?: return false
    if (!isCompleteWechatAvatarFrame(image.bitmap)) return false
    val inset = ((style.frameInset ?: 0f) * view.resources.displayMetrics.density).roundToInt()
    val frame = WechatAvatarFrame(image, view, parent)
    fun place() = frame.setBounds(view.left + inset, view.top + inset, view.right - inset, view.bottom - inset)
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
