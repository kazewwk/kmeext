// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlinx.serialization.json.JsonPrimitive
import java.util.Calendar
import kotlin.math.roundToInt

internal fun qqRabbitFoldWidth(widthDp: Float): Int =
    if (widthDp < 350f) 44 else 60

internal class QqHomeHeaderView(
    context: Context,
    private val runtime: QqRuntime,
    private val theme: ThemeView,
    private val fullWidth: Int,
    private val status: Int,
    private val spacer: Int,
    private val avatarDrawable: Drawable?,
    private val nickname: String,
    private val canFold: Boolean,
    private val open: (String) -> Unit,
) : FrameLayout(context), QqNavigationLayer {
    private val module = theme.model.layout["main"]?.kmeerModule
    private val density = resources.displayMetrics.density
    private val plate = if (theme.dark) qqSurfaceColor(null, true) else Color.WHITE
    private val accent = theme.model.color("accent")?.argb ?: when (module) {
        "scarlet" -> 0xffcf4551.toInt()
        "usagi", "ocha" -> if (theme.dark) 0xfff3c49c.toInt() else 0xff785643.toInt()
        "breeze" -> if (theme.dark) 0xffa8d7ea.toInt() else 0xff276b87.toInt()
        else -> if (theme.dark) 0xfff2a0b7.toInt() else 0xffa33254.toInt()
    }
    private val ink = qqReadableColor(accent, plate)
    private val badgePlate = (accent or Color.BLACK).let { color ->
        val contrastAgainstWhite = 1.05f / (Color.luminance(color) + .05f)
        if (contrastAgainstWhite in 4f..5.2f) {
            ColorContrast.composite(ThemeColor(0x38000000), ThemeColor(color)).argb
        } else color
    }
    private var bottom = 0
    private val normalBox = readableArtwork(image("homeHeader.messageBox"))
    private val unreadBox = image("homeHeader.messageBoxUnread")
    private var unreadOverlay: ImageView? = null
    private var badge: TextView? = null
    private var boxButton: View? = null
    private var renderedTotal = -1

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutDirection = LAYOUT_DIRECTION_LTR
    }

    fun build(): Int? {
        if (fullWidth < dp(if (module == "breeze") 334 else 320)) return null
        when (module) {
            "hana" -> logoHeader(120, 0, 25, 28, avatarIsFrame = false)
            "amai" -> logoHeader(80, 15, 25, 28, avatarIsFrame = false)
            "ocha" -> logoHeader(80, 0, 20, 25, avatarIsFrame = true)
            "usagi" -> if (!rabbit()) return null
            "rrine" -> if (!ling()) return null
            "scarlet" -> flan()
            "breeze" -> breeze()
            else -> return null
        }
        return bottom.takeIf { it > 0 }
    }

    fun setUnread(total: Int) {
        if (renderedTotal == total) return
        renderedTotal = total
        unreadOverlay?.visibility = if (total > 0) VISIBLE else GONE
        badge?.text = if (total >= 100) "99+" else total.toString()
        badge?.visibility = if (total > 0) VISIBLE else GONE
        boxButton?.contentDescription = if (total == 0) "消息盒子" else "消息盒子，${if (total >= 100) "99+" else total}条未读"
    }

    private fun logoHeader(row: Int, outer: Int, leading: Int, trailing: Int, avatarIsFrame: Boolean) {
        val y = status + if (module == "amai") spacer + dp(12) else 0
        var right = fullWidth - dp(outer + trailing)
        val buttonMargin = if (avatarIsFrame) 0 else 3
        val roles = if (avatarIsFrame) listOf("add", "avatar", "search", "messageBox")
            else listOf("add", "messageBox", "avatar", "search")
        for (role in roles) {
            val size = dp(if (avatarIsFrame && role == "avatar") 60 else 50)
            right -= dp(buttonMargin) + size
            place(action(role, avatarFrame = avatarIsFrame, avatarSize = if (avatarIsFrame) 50 else 40),
                right, y + (dp(row) - size) / 2, size, size)
            right -= dp(buttonMargin + if (avatarIsFrame && role == "avatar") 5 else 0)
        }
        val left = dp(outer + leading + if (avatarIsFrame) 0 else 5)
        logo(left, y + (dp(row) - dp(50)) / 2, right - left, dp(50))
    }

    private fun rabbit(): Boolean {
        val left = dp(15)
        val right = fullWidth - dp(15)
        val y = status + dp(10)
        val square = dp(60)
        val add = dp(50)
        val gap = dp(3)
        place(action("avatar", avatarFrame = true, avatarSize = 40), left, y, square, square)
        val addX = right - add - gap
        place(action("add"), addX, y + dp(5), add, add)
        val boxX = addX - gap - square
        place(action("messageBox"), boxX, y, square, square)
        val fold = if (canFold) dp(qqRabbitFoldWidth(fullWidth / density)) else 0
        val width = boxX - fold - left - square
        if (width < dp(65)) return false
        place(PressTarget(context, rabbitSearch(width, square), "搜索") { open("search") },
            left + square, y, width, square)
        return true
    }

    private fun rabbitSearch(width: Int, height: Int): View {
        val style = theme.model.components.searchBar
        val plates = listOf(style?.left, style?.center, style?.right).map { drawable(it, "search") }
        val side = dp(35).coerceAtMost(((width - dp(68)) / 2).coerceAtLeast(dp(10)))
        val center = width - 2 * side
        return FrameLayout(context).apply {
            if (plates.all { it is android.graphics.drawable.ColorDrawable }) {
                rawPlace(View(context).apply { background = rounded(plate, 24) },
                    0, dp(8), width, height - dp(16))
            } else if (plates.all { it != null }) {
                rawPlace(icon(plates[0], stretch = true), 0, 0, side, height)
                rawPlace(icon(plates[1], stretch = true), side, 0, center, height)
                rawPlace(icon(plates[2], stretch = true), width - side, 0, side, height)
            } else {
                background = rounded(plate, 24)
            }
            val backing = plateColor(style?.center, plate)
            val hint = (theme.layoutFields("main")?.get("kmeerSearchText") as? JsonPrimitive)
                ?.content?.takeIf { it.isNotBlank() } ?: "搜索一下"
            rawPlace(label(if (center < dp(61) && hint == "搜索一下") "搜索" else hint,
                16f, theme.model.color("qqHomeSearch")?.argb ?: 0xff666666.toInt(), backing),
                side, 0, center, height)
        }
    }

    private fun ling(): Boolean {
        val left = dp(15)
        val right = fullWidth - dp(15)
        val panel = dp(110)
        val column = dp(56)
        val area = right - left - panel - column
        if (area < dp(150)) return false
        val frame = dp(80)
        val x = dp(98)
        val profile = FrameLayout(context).apply {
            val art = image("homeHeader.profileCard") ?: authored("home_top_card_bg")
            background = patch(art, darkPlate = true) ?: rounded(plate, 24)
            rawPlace(action("avatar", avatarFrame = true, avatarSize = 60, foreground = true),
                dp(13), dp(15), frame, frame)
            val surface = profileColor(art)
            rawPlace(label(qqHomeGreeting(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)), 18f,
                theme.model.color("qqHomeGreeting")?.argb ?: 0xff888888.toInt(), surface, Gravity.START or Gravity.CENTER_VERTICAL),
                x, dp(23), area - x - dp(8), dp(31))
            rawPlace(label(nickname, 21f, theme.model.color("qqHomeName")?.argb ?: 0xff444444.toInt(),
                surface, Gravity.START or Gravity.CENTER_VERTICAL), x, dp(56), area - x - dp(8), dp(33))
        }
        val y = status + dp(5)
        place(profile, left, y, area, panel)
        place(action("messageBox", backed = true), right - column - panel, y, panel, panel)
        place(action("search", backed = true), right - dp(53), y + dp(2), dp(50), dp(50))
        place(action("add"), right - dp(53), y + dp(58), dp(50), dp(50))
        return true
    }

    private fun flan() {
        val side = dp(28)
        val y = status + dp(35)
        val size = dp(50)
        for ((index, role) in listOf("add", "messageBox", "search").withIndex()) {
            place(action(role), fullWidth - side - dp(3) - size - index * dp(56), y, size, size)
        }
        if (theme.model.layout["main"]?.preset == 1) {
            val rowY = dp(127) + spacer
            logo(dp(45), rowY + dp(8), fullWidth - dp(150), dp(44))
            place(action("avatar", avatarFrame = true, avatarSize = 42),
                fullWidth - dp(92), rowY + dp(8), dp(44), dp(44))
        } else {
            val rowY = dp(120) + spacer
            val width = fullWidth.toFloat()
            val sizeAvatar = (width / 4.9655f).toInt()
            logo((width / 8f).toInt(), rowY + (width / 7.2f).toInt(), (width / 2f).toInt(), (width / 10f).toInt())
            place(action("avatar", avatarFrame = true, avatarSize = (width / density / 6.5454f).roundToInt()),
                (width / 1.5157f).toInt(), rowY + (width / 19.2f).toInt(), sizeAvatar, sizeAvatar)
        }
    }

    private fun breeze() {
        val panel = FrameLayout(context).apply {
            val color = theme.model.color("qqHomeControls")?.argb
            val art = image("homeHeader.controlsCard") ?: authored("home_topmenu_bg_ccon")
            background = color?.let { rounded(it, 40) } ?: patch(art, darkPlate = true)
            rawPlace(action("search"), dp(32), dp(16), dp(50), dp(50))
            rawPlace(action("messageBox"), dp(86), dp(16), dp(50), dp(50))
        }
        place(panel, dp(15), status, dp(168), dp(82))
        place(action("avatar", avatarFrame = true, avatarSize = 60),
            fullWidth - dp(95), status + dp(1), dp(80), dp(80))
        place(action("add"), fullWidth - dp(151), status + dp(16), dp(50), dp(50))
    }

    private fun logo(x: Int, y: Int, available: Int, height: Int) {
        val art = image("titleBar.logo") ?: return
        if (available <= 0) return
        if (theme.dark && module == "scarlet") {
            art.colorFilter = PorterDuffColorFilter(0xfff3f1f6.toInt(), PorterDuff.Mode.SRC_IN)
        }
        val intrinsic = if (art.intrinsicHeight > 0) (art.intrinsicWidth.toFloat() * height / art.intrinsicHeight)
            .roundToInt().coerceAtLeast(1) else available
        place(icon(art), x, y, minOf(available, intrinsic), height)
    }

    private fun action(
        role: String, avatarFrame: Boolean = false, avatarSize: Int = 40,
        foreground: Boolean = false, backed: Boolean = false,
    ): View {
        val description = when (role) {
            "avatar" -> "头像"
            "search" -> "搜索"
            "messageBox" -> "消息盒子"
            else -> "添加"
        }
        val content = if (role == "avatar" && avatarFrame) {
            FrameLayout(context).apply {
                addView(icon(image("homeHeader.avatarFrame") ?: authored("home_head_ico_frame")), FrameLayout.LayoutParams(-1, -1))
                addView(icon(avatarDrawable ?: HeaderGlyph("avatar", ink, density)).apply {
                    background = rounded(if (avatarDrawable == null) plate else Color.TRANSPARENT, avatarSize)
                    clipToOutline = true
                    scaleType = if (avatarDrawable == null) ImageView.ScaleType.CENTER else ImageView.ScaleType.CENTER_CROP
                }, FrameLayout.LayoutParams(dp(avatarSize), dp(avatarSize), Gravity.CENTER))
                if (foreground) addView(icon(image("homeHeader.avatarForeground") ?: authored("home_head_fg")),
                    FrameLayout.LayoutParams(-1, -1))
            }
        } else {
            val art = when (role) {
                "avatar" -> readableArtwork(image("titleBar.user"))
                "search" -> if (module != "rrine") readableArtwork(image("titleBar.search")) else null
                "messageBox" -> normalBox
                else -> null
            }
            if (art != null || role == "messageBox") {
                if (role == "messageBox") {
                    FrameLayout(context).apply {
                        if (backed) {
                            val backgroundArt = image("homeHeader.messageBoxCard") ?: authored("home_msgbox_bg")
                            background = patch(backgroundArt, darkPlate = true) ?: rounded(plate, 24)
                        }
                        addView(icon(art ?: HeaderGlyph("messageBox", ink, density)).apply {
                            if (art == null && !backed) background = rounded(plate, 28)
                            if (art == null) scaleType = ImageView.ScaleType.CENTER
                        }, FrameLayout.LayoutParams(-1, -1))
                        if (unreadBox != null) {
                            unreadOverlay = icon(unreadBox).apply { visibility = GONE }
                            addView(unreadOverlay, FrameLayout.LayoutParams(-1, -1))
                        }
                        badge = label("", 11f, Color.WHITE, badgePlate).apply {
                            background = rounded(badgePlate, 9)
                            setPadding(dp(4), 0, dp(4), 0)
                            minWidth = dp(18)
                            visibility = GONE
                        }
                        addView(badge, FrameLayout.LayoutParams(-2, dp(18), Gravity.TOP or Gravity.END).apply {
                            topMargin = dp(1)
                            rightMargin = dp(1)
                        })
                    }
                } else icon(art)
            } else {
                val filled = role == "add" && module == "scarlet"
                val pigment = if (filled) qqReadableColor(Color.WHITE, accent) else ink
                icon(HeaderGlyph(role, pigment, density)).apply {
                    background = rounded(if (filled) accent else plate, 28)
                    scaleType = ImageView.ScaleType.CENTER
                }
            }
        }
        val button = PressTarget(context, content, description) { open(role) }
        if (role == "messageBox") boxButton = button
        return button
    }

    /** Tone the dominant authored ink while leaving the white face or white glyph intact. */
    private fun readableArtwork(art: Drawable?): Drawable? {
        val bitmap = (art as? BitmapDrawable)?.bitmap ?: return art
        val colors = mutableMapOf<Int, Int>()
        for (y in 0 until bitmap.height step maxOf(1, bitmap.height / 24)) {
            for (x in 0 until bitmap.width step maxOf(1, bitmap.width / 24)) {
                val color = bitmap.getPixel(x, y)
                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)
                if (Color.alpha(color) >= 230 && maxOf(r, g, b) - minOf(r, g, b) >= 22) {
                    val band = color and 0xfff8f8f8.toInt()
                    colors[band] = (colors[band] ?: 0) + 1
                }
            }
        }
        val dominant = colors.maxByOrNull { it.value }?.key ?: return art
        fun corrected(factor: Float): Int {
            fun channel(value: Int) = (255 - (255 - value) * factor).roundToInt().coerceAtLeast(0)
            return Color.rgb(channel(Color.red(dominant)), channel(Color.green(dominant)), channel(Color.blue(dominant)))
        }
        if (1.05f / (Color.luminance(dominant) + .05f) >= 3.1f) return art
        var low = 1f
        var high = 6f
        repeat(10) {
            val probe = (low + high) / 2
            if (1.05f / (Color.luminance(corrected(probe)) + .05f) >= 3.2f) high = probe else low = probe
        }
        val white = 255f * (1f - high)
        art.colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            high, 0f, 0f, 0f, white,
            0f, high, 0f, 0f, white,
            0f, 0f, high, 0f, white,
            0f, 0f, 0f, 1f, 0f,
        )))
        return art
    }

    private fun image(key: String): Drawable? =
        (theme.model.icons[key]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(this, it) }

    private fun authored(key: String): Drawable? {
        val layout = theme.model.layout["main"] ?: return null
        val candidate = theme.model.decorationsFor("main").firstOrNull {
            it.src.normal?.paths?.any { path -> path.contains(key) } == true &&
                (key != "home_top_bg_card" || layout.kmeerModule == "scarlet")
        }
        return candidate?.src?.normal?.let { runtime.image(this, it) }
    }

    private fun drawable(background: Background?, role: String): Drawable? =
        when (val normal = background?.forState(VisualState.NORMAL)) {
            is Background.Image -> normal.src.normal?.let { runtime.image(this, it) }?.apply {
                if (role == "search" && theme.dark) colorFilter = LightingColorFilter(plate, 0)
            }
            is Background.Color -> android.graphics.drawable.ColorDrawable(if (theme.dark) plate else normal.color.argb)
            else -> null
        }

    private fun patch(art: Drawable?, darkPlate: Boolean): Drawable? {
        val bitmap = (art as? BitmapDrawable)?.bitmap ?: return art
        return (io.github.kazewwk.kmeext.render.NinePatchFactory.create(bitmap, autoNinePatch = true) ?: art)?.apply {
            if (theme.dark && darkPlate) colorFilter = LightingColorFilter(plate, 0)
        }
    }

    private fun plateColor(background: Background?, default: Int): Int =
        if (theme.dark) default else when (val layer = background?.forState(VisualState.NORMAL)) {
            is Background.Color -> qqSurfaceColor(layer, false)
            is Background.Image -> profileColor(layer.src.normal?.let { runtime.image(this, it) })
            else -> default
        }

    private fun profileColor(art: Drawable?): Int {
        if (theme.dark) return plate
        val bitmap = (art as? BitmapDrawable)?.bitmap ?: return plate
        return qqSurfaceColor(Background.Color(ThemeColor(
            bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))), false)
    }

    private fun label(value: String, sp: Float, requested: Int, backdrop: Int, align: Int = Gravity.CENTER) =
        TextView(context).apply {
            text = value
            textSize = sp
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = align
            val foreground = ColorContrast.adjust(ThemeColor(requested), ThemeColor(backdrop), 5.2)
            setTextColor(foreground?.argb ?: qqReadableColor(requested, backdrop))
        }

    private fun icon(art: Drawable?, stretch: Boolean = false) = ImageView(context).apply {
        setImageDrawable(art)
        scaleType = if (stretch) ImageView.ScaleType.FIT_XY else ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun place(view: View, x: Int, y: Int, w: Int, h: Int) {
        rawPlace(view, x, y, w, h)
        bottom = maxOf(bottom, y + h)
    }

    private fun FrameLayout.rawPlace(view: View, x: Int, y: Int, w: Int, h: Int) {
        addView(view, LayoutParams(w, h, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = x
            topMargin = y
        })
    }

    private fun dp(value: Int) = (value * density).roundToInt()

    private class PressTarget(context: Context, private val artwork: View, label: String, action: () -> Unit) :
        FrameLayout(context) {
        init {
            contentDescription = label
            isFocusable = true
            addView(artwork, LayoutParams(-1, -1))
            setOnClickListener { action() }
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            if (childCount == 0) return
            val scale = if (pressed) .8f else 1f
            artwork.animate().scaleX(scale).scaleY(scale).setDuration(200).start()
        }
    }

    private class HeaderGlyph(private val role: String, color: Int, private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = density * 2f
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        override fun getIntrinsicWidth(): Int = (density * 24f).roundToInt()
        override fun getIntrinsicHeight(): Int = intrinsicWidth
        override fun draw(canvas: Canvas) {
            val x = bounds.exactCenterX()
            val y = bounds.exactCenterY()
            when (role) {
                "add" -> {
                    val d = 8f * density
                    canvas.drawLine(x - d, y, x + d, y, paint)
                    canvas.drawLine(x, y - d, x, y + d, paint)
                }
                "search" -> {
                    val d = 3f * density
                    canvas.drawCircle(x - d, y - d, 5.5f * density, paint)
                    canvas.drawLine(x + d, y + d, x + 8f * density, y + 8f * density, paint)
                }
                "messageBox" -> {
                    val dx = 8f * density
                    val dy = 6f * density
                    canvas.drawRoundRect(x - dx, y - dy, x + dx, y + dy, 2f * density, 2f * density, paint)
                    canvas.drawLine(x - dx, y - dy, x, y + density, paint)
                    canvas.drawLine(x, y + density, x + dx, y - dy, paint)
                }
                else -> {
                    canvas.drawCircle(x, y - 5f * density, 4f * density, paint)
                    canvas.drawArc(x - 8f * density, y + density, x + 8f * density, y + 13f * density,
                        195f, 150f, false, paint)
                }
            }
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated by Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}


/** The primary hourly labels from AbstractC1992.m4132. */
internal fun qqHomeGreeting(hour: Int): String = when (hour) {
    1 -> "夜深了"
    2 -> "夜猫子上线"
    3 -> "凌晨了，"
    4 -> "日出了~"
    5 -> "晨曦微露"
    6 -> "早上好，"
    7 -> "早呀，"
    8 -> "上午好，"
    9 -> "万事顺意~"
    10 -> "上午好呀"
    11 -> "午安，"
    12 -> "中午好，"
    13 -> "午后好，"
    14 -> "下午好，"
    15 -> "来杯好茶"
    16 -> "傍晚将近~"
    17 -> "傍晚好，"
    18 -> "愿你安好"
    19 -> "晚上好，"
    20 -> "华灯初上"
    21 -> "晚上好呀"
    22 -> "夜色已深"
    23 -> "星空作伴"
    else -> "午夜好，"
}
