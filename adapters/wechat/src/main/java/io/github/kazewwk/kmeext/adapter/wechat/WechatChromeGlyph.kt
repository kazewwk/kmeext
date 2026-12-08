package io.github.kazewwk.kmeext.adapter.wechat

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.core.graphics.PathParser

/** Filled symbols for WeChat controls that have no equivalent artwork in the selected Kmeer theme. */
internal fun wechatChromeGlyph(key: String, size: Int): Drawable? {
    val outline = when (key) {
        "tab.message" -> "M3,3H21V18H11L6,22V18H3Z M6,7V9H18V7Z M6,12V14H15V12Z"
        "tab.contacts" -> "M5,2H21V22H5Z M1,6H4V8H1Z M1,11H4V13H1Z M1,16H4V18H1Z M10,8A3,3 0 1,0 16,8A3,3 0 1,0 10,8Z M8,18H18A5,5 0 0,0 8,18Z"
        "tab.discover" -> "M12,1A11,11 0 1,0 12,23A11,11 0 1,0 12,1Z M6,18L9,9L18,6L15,15Z"
        "tab.me" -> "M12,2A5,5 0 1,0 12,12A5,5 0 1,0 12,2Z M2,21C2,11 22,11 22,21Z"
        "titleBar.back", "secondary.left" -> "M11,2L1,12L11,22L14,19L9,14H23V10H9L14,5Z"
        "titleBar.search" -> "M10,1A9,9 0 1,0 10,19A9,9 0 1,0 10,1Z M10,5A5,5 0 1,0 10,15A5,5 0 1,0 10,5Z M17,15L23,21L21,23L15,17Z"
        "titleBar.add", "input.more" -> "M12,1A11,11 0 1,0 12,23A11,11 0 1,0 12,1Z M10,5V10H5V14H10V19H14V14H19V10H14V5Z"
        "titleBar.menu" -> "M4,9A3,3 0 1,0 4,15A3,3 0 1,0 4,9Z M12,9A3,3 0 1,0 12,15A3,3 0 1,0 12,9Z M20,9A3,3 0 1,0 20,15A3,3 0 1,0 20,9Z"
        "input.voice" -> "M9,2H15V13A3,3 0 0,1 9,13Z M4,11H7V13A5,5 0 0,0 17,13V11H20V13A8,8 0 0,1 14,21V23H10V21A8,8 0 0,1 4,13Z"
        "input.emoji" -> "M12,1A11,11 0 1,0 12,23A11,11 0 1,0 12,1Z M6,8A2,2 0 1,0 10,8A2,2 0 1,0 6,8Z M14,8A2,2 0 1,0 18,8A2,2 0 1,0 14,8Z M6,14H18A6,5 0 0,1 6,14Z"
        "contacts.newFriend", "drawer.groups" -> "M8,2A4,4 0 1,0 8,10A4,4 0 1,0 8,2Z M17,3A3,3 0 1,0 17,9A3,3 0 1,0 17,3Z M1,21C1,9 15,9 15,21Z M15,12C21,10 23,14 23,20H17Z"
        "contacts.tag" -> "M2,2H13L23,12L12,23L2,13Z M7,5A2,2 0 1,0 7,9A2,2 0 1,0 7,5Z"
        "contacts.officialAccounts", "contacts.groupNotice" -> "M3,2H20V22H3Z M7,6H16V9H7Z M7,12H16V14H7Z M7,17H13V19H7Z"
        "discover.channels", "discover.live" -> "M2,4H22V20H2Z M9,8V16L16,12Z"
        "discover.shake" -> "M9,1H15V5H9Z M7,7H17V20H7Z M2,9H5V17H2Z M19,9H22V17H19Z"
        "discover.miniPrograms", "profile.services" -> "M2,2H10V10H2Z M14,2H22V10H14Z M2,14H10V22H2Z M14,14H22V22H14Z"
        "drawer.scan", "profile.qr" -> "M1,1H10V10H1Z M4,4H7V7H4Z M14,1H23V10H14Z M17,4H20V7H17Z M1,14H10V23H1Z M4,17H7V20H4Z M13,13H17V17H13Z M19,14H23V19H19Z M14,19H18V23H14Z M20,21H23V23H20Z"
        "drawer.favorites" -> "M12,1L15,8H23L17,14L19,22L12,18L5,22L7,14L1,8H9Z"
        "drawer.settings" -> "M9,1H15L16,5L20,4L23,9L20,12L23,15L20,20L16,19L15,23H9L8,19L4,20L1,15L4,12L1,9L4,4L8,5Z M8,12A4,4 0 1,0 16,12A4,4 0 1,0 8,12Z"
        "contacts.arrow", "settings.arrow", "secondary.right" -> "M7,4L18,12L7,20V15L11,12L7,9Z"
        else -> return null
    }
    val path = PathParser.createPathFromPathData(outline).apply { fillType = android.graphics.Path.FillType.EVEN_ODD }
    return object : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var tint: ColorStateList? = null
        override fun draw(canvas: Canvas) {
            val save = canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
            val alpha = paint.alpha
            paint.color = tint?.let { it.getColorForState(state, it.defaultColor) } ?: Color.BLACK
            paint.alpha = alpha
            canvas.drawPath(path, paint)
            canvas.restoreToCount(save)
        }

        override fun getIntrinsicWidth() = size
        override fun getIntrinsicHeight() = size
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        override fun getColorFilter(): ColorFilter? = paint.colorFilter
        override fun setTintList(tint: ColorStateList?) { this.tint = tint; invalidateSelf() }
        override fun isStateful() = tint?.isStateful == true
        override fun onStateChange(state: IntArray): Boolean = isStateful.also { if (it) invalidateSelf() }
        @Deprecated("Translucent symbol")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
