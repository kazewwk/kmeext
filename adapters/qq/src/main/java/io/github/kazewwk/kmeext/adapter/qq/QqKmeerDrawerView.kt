// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LightingColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.DrawerPanelStyle
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.ParticleLayer
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.VisualState

internal class QqKmeerDrawerView(
    activity: Activity,
    private val styler: WindowStylers,
    private val theme: ThemeView,
    private val module: String,
    private val preset: Int,
    private val viewportWidth: Int,
    private val targets: QqDrawerTargets,
    private val onFailure: (String) -> Unit,
) : FrameLayout(activity), QqNavigationLayer {
    private val skin = theme.model.components.drawerPanel ?: DrawerPanelStyle()
    private val statusBar = qqStatusBarHeight()
    private val dark = theme.dark
    private val ink = if (dark) 0xfff5eef4.toInt() else skin.menuTextColor?.normal?.argb ?: 0xff444444.toInt()
    private val nameInk = if (dark) ink else skin.nameTextColor?.normal?.argb
        ?: if (module in setOf("scarlet", "usagi", "rrine", "breeze")) 0xff666666.toInt() else ink
    val wallpaperHost = FrameLayout(context)
    private val controls = FrameLayout(context)
    private val heading = label("", 20f, nameInk)
    private val signature = label("", 16f, if (dark) ink else skin.signatureTextColor?.normal?.argb ?: 0x99444444.toInt())
    private val faces = mutableListOf<ImageView>()
    private var clock: ImageView? = null
    private var clockChecked: Boolean? = null
    private var more: View? = null
    private var portrait: Drawable? = null
    private var unregisterBack: (() -> Unit)? = null

    init {
        tag = "kmeext-drawer"
        isClickable = true
        isFocusableInTouchMode = true
        clipChildren = false
    }

    fun build() {
        setBackgroundColor(if (dark) qqChromeTint(theme) else Color.WHITE)
        place(wallpaperHost)
        place(controls)
        when (module) {
            "hana" -> flower()
            "scarlet" -> flan()
            "usagi" -> rabbit()
            "rrine" -> ling()
            "amai" -> sweet()
            "breeze" -> clearSky()
            "ocha" -> tea()
            else -> error("unsupported layout $module")
        }
        updateProfile()
    }

    fun updateProfile() {
        val name = targets.nickname.text
        if (!TextUtils.equals(heading.text, name)) heading.text = name
        val status = targets.sign?.label()?.takeIf(String::isNotBlank)
            ?: targets.status?.tree()?.map(View::label)?.firstOrNull(String::isNotBlank).orEmpty()
        if (!TextUtils.equals(signature.text, status)) signature.text = status
        val current = targets.portrait.drawable
        if (portrait !== current) {
            portrait = current
            faces.forEach { it.setImageDrawable(current?.let { drawable -> drawable.constantState?.newDrawable(resources) ?: QqDrawerPortrait(drawable) }) }
        }
        val checked = targets.isChecked()
        if (clockChecked != checked) {
            clockChecked = checked
            clock?.setImageDrawable(artwork(if (checked) "checkedIn" else "checkIn",
                if (checked) "top_ico_clockin" else "top_ico_clockun")
                ?: icon(CHECK_IN).drawable)
            val caption = if (checked) "已打卡" else "打卡"
            val button = clock?.parents()?.firstOrNull { it.tag == "kmeext-drawer:checkIn" }
            button?.contentDescription = caption
        }
    }

    private fun flower() {
        val insetProfile = preset == 1
        val profileHeight = if (preset == 0) 120 else 100
        val gap = if (insetProfile) 15 else 0
        val lower = FrameLayout(context).apply {
            tag = "kmeext-drawer-lower-panel"
            fill(skin.lowerPanelBackground, "bottom_bg_up")
        }
        controls.place(lower, height = 6 + profileHeight + gap + 228 + 30, gravity = Gravity.BOTTOM)
        val profile = profile(68, 62, 30, 121, 40, "footerAvatarFrame", "bottom_ico_headbg", showSignature = true)
        if (insetProfile) profile.fill(skin.profileCard, fallbackColor = FLOWER_COLORS[0], radius = 30)
        lower.place(profile, height = profileHeight, start = if (insetProfile) 30 else 0,
            end = if (insetProfile) 30 else 0, top = 6)

        val menuTop = 6 + profileHeight + gap
        val strip = LinearLayout(context)
        lower.place(strip, height = 228, start = 30, end = 30, top = menuTop)
        val left = column()
        strip.addView(left, LinearLayout.LayoutParams(0, -1, 8f).apply { marginEnd = dp(15) })
        val groups = listOf(listOf(MOD, SCAN), listOf(SETTINGS, HELP), SHORTCUTS)
        groups.forEachIndexed { index, items ->
            val group = column().apply {
                tag = "kmeext-drawer-group-$index"
                gravity = Gravity.CENTER
                fill(skin.menuBackgrounds.getOrNull(index), fallbackColor = FLOWER_COLORS[index], radius = 30)
                setPadding(0, dp(18), 0, dp(18))
            }
            if (index == 2) strip.addView(group, LinearLayout.LayoutParams(0, -1, 11f))
            else left.addView(group, LinearLayout.LayoutParams(-1, 0, 1f).apply {
                if (index == 0) bottomMargin = dp(15)
            })
            items.forEach { item -> group.addView(compact(item), LinearLayout.LayoutParams(-2, 0, 1f)) }
            if (index == 2 && overflowEntries().isNotEmpty()) {
                // Use the lower panel's trailing space so the four source shortcuts retain their bounds.
                val tail = LinearLayout(context)
                lower.place(tail, height = 40, start = 30, end = 30, top = menuTop + 218)
                tail.addView(View(context), LinearLayout.LayoutParams(0, 1, 8f).apply { marginEnd = dp(15) })
                val moreCard = FrameLayout(context).apply {
                    fill(skin.menuBackgrounds.getOrNull(2), fallbackColor = FLOWER_COLORS[2], radius = 30)
                    place(compact(MORE), width = -2, gravity = Gravity.CENTER)
                }
                tail.addView(moreCard, LinearLayout.LayoutParams(0, -1, 11f))
            }
        }
        flowerButtons()
    }

    private fun flowerButtons() {
        if (preset != 1) topButton(LAB, 46, statusBar + dp(25), 148)
        topButton(CHECK_IN, 46, statusBar + dp(25), 92)
        topButton(CLOSE, 46, statusBar + dp(25), 36)
    }

    private fun flan() {
        val profile = profile(62, 42, 25, 97, 100, "avatarFrame", "top_ico_headbg", showSignature = false,
            centerBelowStatus = true)
        profile.fill(skin.profileCard, "top_bg_card")
        controls.addView(profile, LayoutParams(-1, statusBar + dp(80)))
        // C2006 measures the user row under the status bar and the two actions inside it.
        val size = if (preset == 1) 40 else 30
        topButton(CHECK_IN, size, statusBar + dp((70 - size) / 2), 35)
        topButton(CLOSE, 32, statusBar + dp(19), 0)
        val cards = column()
        val scroll = scroll(cards)
        controls.place(scroll, topPx = statusBar + dp(80), bottom = 105)
        val items = listOf(WALLET, FILES, CREATE, FAVORITES, MOD.copy(caption = "模块管理"), SCAN.copy(caption = "扫二维码")) +
            listOf(MORE).filter { overflowEntries().isNotEmpty() }
        items.chunked(2).forEachIndexed { index, rowItems ->
            if (preset == 0 && index in setOf(0, 2)) {
                val title = label(if (index == 0) "Account" else "Auxfun", 24f)
                cards.addView(title, LinearLayout.LayoutParams(-2, -2).apply {
                    setMargins(dp(30), dp(20), 0, dp(10))
                })
            }
            val row = LinearLayout(context)
            cards.addView(row, LinearLayout.LayoutParams(-1, dp(104)).apply {
                marginStart = dp(20)
                marginEnd = dp(20)
            })
            rowItems.forEach { row.addView(flanCard(it), LinearLayout.LayoutParams(0, -1, 1f)) }
            if (rowItems.size == 1) row.addView(View(context), LinearLayout.LayoutParams(0, -1, 1f))
        }
        footer(listOf(SETTINGS, HELP), height = 66, start = 20, end = 20, bottom = 25, compact = true)
    }

    private fun rabbit() {
        val profile = profile(42, 42, 30, 92, 115, "avatarFrame", drawFrame = false, showSignature = false)
        profile.fill(skin.profileCard ?: topCard(), "top_bg_card")
        controls.place(profile, height = 100, start = 15, end = 15, topPx = statusBar + dp(15))
        topButton(CHECK_IN, 30, statusBar + dp(50), 90)
        topButton(SETTINGS.copy(slot = "top_ico_set"), 30, statusBar + dp(50), 45)
        topButton(CLOSE, 30, statusBar + dp(50), 8)

        val trio = LinearLayout(context).apply {
            tag = "kmeext-drawer-group-0"
            gravity = Gravity.CENTER_VERTICAL
            fill(skin.lowerPanelBackground, "bottom_bg_up")
            setPadding(dp(20), 0, dp(20), 0)
        }
        controls.place(trio, height = 120, start = 15, end = 15, bottom = 115, gravity = Gravity.BOTTOM)
        listOf(WALLET.copy(caption = "钱包"), FILES.copy(caption = "文件"), FAVORITES.copy(caption = "收藏")).forEach { item ->
            val cell = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(icon(item), LinearLayout.LayoutParams(dp(40), dp(40)))
                addView(label(item.caption, 16f).apply { setPadding(0, dp(5), 0, 0) }, LinearLayout.LayoutParams(-2, -2))
                action(item)
            }
            trio.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val pair = LinearLayout(context).apply { tag = "kmeext-drawer-footer" }
        controls.place(pair, height = 100, start = 15, end = 15, bottom = 15, gravity = Gravity.BOTTOM)
        pair.addView(rabbitTile(MOD.copy(caption = "模块管理"), true), LinearLayout.LayoutParams(0, -1, 1f))
        pair.addView(rabbitTile(SCAN.copy(caption = "扫一扫"), false), LinearLayout.LayoutParams(0, -1, 1f))
        val extra = LinearLayout(context).apply {
            addView(rabbitTile(MORE, false), LinearLayout.LayoutParams(0, -1, 1f))
            addView(View(context), LinearLayout.LayoutParams(0, -1, 1f))
        }
        controls.place(extra, height = 100, start = 15, end = 15, bottom = 235, gravity = Gravity.BOTTOM)
    }

    private fun rabbitTile(item: Item, left: Boolean) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        fill(if (left) skin.footerLeftBackground else skin.footerRightBackground,
            if (left) "bottom_bg_downleft" else "bottom_bg_downright")
        setPadding(dp(30), 0, 0, 0)
        addView(icon(item), LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })
        val words = column()
        words.addView(label(item.title, 16f))
        words.addView(label(item.caption, 15f).apply { setPadding(0, dp(2), 0, dp(3)) })
        addView(words, LinearLayout.LayoutParams(-2, -2))
        action(item)
    }

    private fun ling() {
        val upper = FrameLayout(context).apply {
            tag = "kmeext-drawer-illustration"
            fill(topCard(), "top_bg_card")
        }
        val lower = image(material(theme.model.surface("drawer").background.drawerLowerArt(), "main_bg_2"))
            .apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        controls.place(lower, topPx = statusBar + dp(390))
        controls.addView(upper, LayoutParams(-1, statusBar + dp(315)))

        val profile = profile(90, 70, 20, 130, 75, "avatarFrame", "top_ico_headbg",
            showSignature = false, frameOverlay = "head_fg")
        heading.textSize = 26f
        controls.place(profile, height = 90, topPx = statusBar + dp(10))
        topButton(CHECK_IN, 50, statusBar + dp(12.5f), 20)
        topButton(CLOSE, 32, statusBar + dp(64), 23)

        val cards = LinearLayout(context)
        controls.place(cards, height = 165, start = 15, end = 15, topPx = statusBar + dp(105))
        listOf(MOD.copy(caption = "模块管理", slot = "top_ico_mod"), SETTINGS.copy(caption = "功能设置", slot = "top_ico_set"))
            .forEachIndexed { index, item ->
                val card = FrameLayout(context).apply {
                    fill(skin.menuBackgrounds.getOrNull(index), "card_bg_${index + 1}")
                    place(label(item.caption, 22f), width = -2, height = -2, start = 37, top = 32)
                    place(label(if (index == 0) "璃音已启用" else "调整与帮助", 14f),
                        width = -2, height = -2, start = 38, top = 66)
                    place(icon(item), 90, 90, end = 15, bottom = 15, gravity = Gravity.END or Gravity.BOTTOM)
                    action(item)
                }
                cards.addView(card, LinearLayout.LayoutParams(0, -1, 1f))
            }
        val tray = LinearLayout(context).apply {
            tag = "kmeext-drawer-group-2"
            gravity = Gravity.CENTER_VERTICAL
            fill(skin.menuBackgrounds.getOrNull(2), "card_bg_3")
            addView(weight(11f))
            listOf(WALLET, FILES, FAVORITES).forEachIndexed { index, item ->
                if (index > 0) addView(image(material(skin.menuDivider, "more_card_line")), LinearLayout.LayoutParams(0, -1, 10f))
                addView(icon(item).apply { action(item) }, LinearLayout.LayoutParams(0, dp(90), 26f))
            }
            addView(weight(11f))
            visibility = GONE
        }
        controls.place(tray, height = 110, start = 15, end = 15, topPx = statusBar + dp(270))
        val extra = compact(MORE)
        controls.place(extra, width = -2, height = 44, end = 18, topPx = statusBar + dp(268), gravity = Gravity.TOP or Gravity.END)
        val expand = icon(EXPAND).apply {
            tag = "kmeext-drawer:expand"
            contentDescription = "展开"
            isFocusable = true
            setOnClickListener {
                val open = tray.visibility != VISIBLE
                tray.visibility = if (open) VISIBLE else GONE
                upper.layoutParams = upper.layoutParams.apply { height = statusBar + dp(if (open) 425 else 315) }
                lower.layoutParams = (lower.layoutParams as LayoutParams).apply { topMargin = statusBar + dp(if (open) 390 else 280) }
                extra.layoutParams = (extra.layoutParams as LayoutParams).apply { topMargin = statusBar + dp(if (open) 378 else 268) }
                contentDescription = if (open) "收起" else "展开"
            }
        }
        upper.place(expand, width = 180, height = 45, bottom = 5, gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
    }

    private fun sweet() {
        controls.place(FrameLayout(context).apply { fill(skin.foregroundEnd, "bar_fg_right") }, start = 126)
        controls.place(FrameLayout(context).apply { fill(skin.foregroundStart, "bar_fg_left") }, width = 126)
        val rail = column()
        controls.place(rail, width = 126)
        rail.addView(View(context), LinearLayout.LayoutParams(1, dp(60)))
        val face = avatarFrame(77, 70, "avatarFrame", "top_ico_headbg")
        rail.addView(face, LinearLayout.LayoutParams(dp(77), dp(77)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        rail.addView(View(context), LinearLayout.LayoutParams(1, dp(14)))
        rail.addView(railButton(LAB), LinearLayout.LayoutParams(-1, dp(46)))
        rail.addView(View(context), LinearLayout.LayoutParams(1, dp(12)))
        rail.addView(railButton(CHECK_IN), LinearLayout.LayoutParams(-1, dp(46)))
        rail.addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
        val entries = column().apply {
            tag = "kmeext-drawer-group-0"
            gravity = Gravity.CENTER_HORIZONTAL
            val groupings = listOf(
                listOf(MOD, SCAN),
                listOf(CREATE.copy(caption = "建群"), WALLET.copy(caption = "钱包"), FILES.copy(caption = "文件"),
                    FAVORITES.copy(caption = "收藏")),
                listOf(SETTINGS, HELP),
            )
            groupings.forEachIndexed { index, group ->
                if (index > 0) addView(View(context), LinearLayout.LayoutParams(1, dp(16)))
                group.forEach { item -> addView(compact(item, iconGap = 10, textMargins = false), LinearLayout.LayoutParams(-2, dp(44))) }
            }
        }
        rail.addView(entries, LinearLayout.LayoutParams(-1, -2))
        rail.addView(compact(MORE, iconGap = 10, textMargins = false), LinearLayout.LayoutParams(-2, dp(44)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        rail.addView(View(context), LinearLayout.LayoutParams(1, dp(22)))

        val card = FrameLayout(context).apply { tag = "kmeext-drawer-profile" }
        controls.place(card, height = 137, start = 126, end = 0)
        val content = FrameLayout(context).apply {
            fill(skin.profileCard, "name_bg")
        }
        card.place(content, start = 25, end = 25, top = 67)
        heading.textSize = 18f
        signature.textSize = 14f
        val copy = profileCopy(gap = 6, centered = true)
        content.place(copy, height = -2, start = 16, end = 16, gravity = Gravity.CENTER)
        topButton(CLOSE, 36, statusBar + dp(10), 16)
    }

    private fun railButton(item: Item) = FrameLayout(context).apply {
        val glyph = icon(item)
        if (item == CHECK_IN) bindClock(glyph)
        place(glyph, 46, 46, gravity = Gravity.CENTER)
        action(item)
    }

    private fun tea() {
        val header = FrameLayout(context).apply {
            tag = "kmeext-drawer-profile"
            fill(skin.profileCard, "bar_bg_top")
        }
        controls.addView(header, LayoutParams(-1, statusBar + dp(230)))
        header.place(avatarFrame(68, 62, "avatarFrame", "top_ico_headbg"), 68, 68, start = 35, topPx = statusBar + dp(15))
        header.place(icon(LAB).apply { action(LAB) }, 46, 46, start = 113, topPx = statusBar + dp(26))
        val check = icon(CHECK_IN).apply { action(CHECK_IN) }
        bindClock(check)
        header.place(check, 46, 46, start = 169, topPx = statusBar + dp(26))
        header.place(icon(CLOSE).apply { action(CLOSE) }, 46, 46, end = 35, topPx = statusBar + dp(26),
            gravity = Gravity.TOP or Gravity.END)
        header.place(profileCopy(gap = 12), height = -2, start = 38, end = 85, topPx = statusBar + dp(108))

        val cards = FrameLayout(context).apply { fill(skin.menuBacking, "menu_assist_bg") }
        if (preset == 0) controls.place(cards, start = -35, topPx = statusBar + dp(205), bottom = -25)
        else controls.place(cards, topPx = statusBar + dp(230))
        val groups = listOf(listOf(CREATE, MOD.copy(caption = "模块管理"), SCAN.copy(caption = "扫二维码")),
            listOf(WALLET, FILES, FAVORITES), listOf(SETTINGS, HELP))
        val placements = if (preset == 1) TEA_INSET else TEA_OFFSET
        groups.forEachIndexed { index, items ->
            val position = placements[index]
            if (position[1] == 0) return@forEachIndexed
            val card = FrameLayout(context).apply {
                tag = "kmeext-drawer-group-$index"
                fill(skin.menuBackgrounds.getOrNull(index), "bar_card_${index + 1}")
            }
            val list = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                items.forEach { item ->
                    addView(compact(item, iconGap = 8, textMargins = false), LinearLayout.LayoutParams(-2, 0, 1f))
                }
            }
            val vertical = column()
            addWeighted(vertical, list, intArrayOf(1, if (index == 2) 2 else 3, 1), horizontal = false)
            card.place(vertical)
            if (index == 2) card.place(compact(MORE, iconGap = 8, textMargins = false), width = -2, height = 44,
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            val y = column()
            addWeighted(y, card, position.copyOfRange(3, 6), horizontal = false)
            val x = LinearLayout(context)
            addWeighted(x, y, position.copyOfRange(0, 3), horizontal = true)
            cards.place(x)
        }
        if (preset == 1) {
            val extra = FrameLayout(context).apply {
                fill(skin.menuBackgrounds.getOrNull(1), "bar_card_2")
                place(compact(MORE, iconGap = 8, textMargins = false), width = -2, gravity = Gravity.CENTER)
            }
            cards.place(extra, width = 135, height = 53, gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        }
    }

    private fun addWeighted(parent: LinearLayout, content: View, weights: IntArray, horizontal: Boolean) {
        weights.forEachIndexed { index, weight ->
            if (weight > 0) parent.addView(if (index == 1) content else View(context),
                LinearLayout.LayoutParams(if (horizontal) 0 else -1, if (horizontal) -1 else 0, weight.toFloat()))
        }
    }

    private fun clearSky() {
        val insetMode = preset == 1
        val nameHeight = if (insetMode) 110 else 90
        val profile = FrameLayout(context).apply {
            tag = "kmeext-drawer-profile"
            if (insetMode) fill(skin.profileCard, fallbackColor = 0xccffffff.toInt(), radius = 30)
        }
        val left = if (insetMode) (viewportWidth / 20.5).toInt() else (viewportWidth / 14.4).toInt()
        val right = if (insetMode) left else viewportWidth / 18
        controls.addView(profile, LayoutParams(-1, dp(nameHeight)).apply {
            setMargins(left, statusBar + dp(10), right, 0)
        })
        val avatarSize = if (insetMode) 77 else 90
        profile.place(avatarFrame(avatarSize, if (insetMode) 60 else 70, "avatarFrame", "top_ico_headbg"),
            avatarSize, avatarSize, end = if (insetMode) 20 else 0, gravity = Gravity.CENTER_VERTICAL or Gravity.END)
        heading.textSize = if (insetMode) 24f else 26f
        signature.textSize = 18f
        profile.place(profileCopy(gap = if (insetMode) 6 else 8), height = -2, start = if (insetMode) 33 else 3,
            end = avatarSize + 28, gravity = Gravity.CENTER_VERTICAL)
        topButton(CLOSE, 32, statusBar + dp(2), 4)

        val body = column()
        controls.place(scroll(body), topPx = statusBar + dp(nameHeight + 10))
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        body.addView(header, LinearLayout.LayoutParams(-1, viewportWidth + viewportWidth / 9))
        val rail = column()
        val inset = (viewportWidth / 20.5).toInt()
        header.addView(rail, LinearLayout.LayoutParams((viewportWidth / 4.5).toInt(), -2).apply { leftMargin = inset })
        listOf(CHECK_IN, LAB, MOD, SCAN, SETTINGS).forEach { item ->
            val button = FrameLayout(context).apply {
                // The five default rail plates and side_bottom_bg_help share the same Kmeer asset.
                fill(skin.actions[item.role]?.background, "bottom_bg_help")
                val suffix = if (item == CHECK_IN) "clockun" else breezeSlot(item)
                val key = if (item == MOD) "modTop" else item.role
                val glyph = image(artwork(key, "top_ico_$suffix") ?: icon(item).drawable)
                if (item == CHECK_IN) bindClock(glyph)
                val size = viewportWidth / 6
                addView(glyph, LayoutParams(size, size, Gravity.CENTER))
                action(item)
            }
            rail.addView(button, LinearLayout.LayoutParams(-1, (viewportWidth / 4.8).toInt()))
        }
        val hero = FrameLayout(context).apply {
            tag = "kmeext-drawer-illustration"
            fill(skin.profileCardTop, "top_card_bg1")
        }
        header.addView(hero, LinearLayout.LayoutParams(0, -1, 1f).apply {
            setMargins(0, viewportWidth / 36, inset, viewportWidth / 36)
        })
        val caption = label(skin.illustrationCaption ?: "蓝髪ロング女の子~", 16f, skin.illustrationLabel?.textColor?.normal?.argb ?: Color.WHITE).apply {
            setPadding(dp(15), 0, dp(15), 0)
            background = material(skin.illustrationLabel?.background, fallbackColor = 0x60000000, radius = 17)
        }
        hero.place(caption, height = 34, start = 30, end = 69, bottom = 30, gravity = Gravity.BOTTOM)
        hero.place(icon(REFRESH).apply { action(REFRESH) }, 34, 34, end = 30, bottom = 30,
            gravity = Gravity.BOTTOM or Gravity.END)

        var alternate = false
        hero.setOnClickListener {
            alternate = !alternate
            hero.fill(if (alternate) skin.profileCardBottom else skin.profileCardTop,
                if (alternate) "top_card_bg2" else "top_card_bg1")
            caption.text = if (alternate) skin.alternateIllustrationCaption ?: "花间少女~"
                else skin.illustrationCaption ?: "蓝髪ロング女の子~"
        }
        val section = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            artwork("section", null)?.let { glyph ->
                addView(image(glyph), LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                    setMargins(dp(5), 0, dp(5), 0)
                })
            }
            addView(label(skin.sectionTitle ?: "其他功能", 20f,
                if (dark) ink else skin.sectionTitleColor?.normal?.argb ?: 0xff666666.toInt()))
        }
        body.addView(section, LinearLayout.LayoutParams(-2, -2).apply {
            setMargins((viewportWidth / 14.4).toInt(), dp(16), 0, dp(9))
        })
        val items = listOf(WALLET, FILES, FAVORITES.copy(caption = "收藏内容"), HELP.copy(caption = "查看帮助"),
            CREATE.copy(caption = "新建群聊"), MORE)
        for (item in items) {
            val row = FrameLayout(context).apply {
                val stem = breezeSlot(item)
                fill(skin.actions[item.role]?.background ?: skin.actions["help"]?.background, "bottom_bg_$stem",
                    fallbackColor = 0x99ffffff.toInt(), radius = 20)
                place(icon(item), 46, 46, start = 38, gravity = Gravity.CENTER_VERTICAL or Gravity.START)
                place(label(item.caption, 20f), start = 99, end = 81)
                place(image(artwork(item.role + "Arrow", "bottom_ico_${stem}r")), 48, 48, end = 28,
                    gravity = Gravity.CENTER_VERTICAL or Gravity.END)
                action(item)
            }
            body.addView(row, LinearLayout.LayoutParams(-1, dp(88)).apply {
                if (insetMode) setMargins(viewportWidth / 20, 0, viewportWidth / 20, 0)
            })
        }
        body.addView(View(context), LinearLayout.LayoutParams(1, dp(50)))
    }

    private fun breezeSlot(item: Item) = when (item.role) {
        "checkIn" -> "clock"
        "settings" -> "set"
        "groups" -> "qun"
        "wallet" -> "qb"
        "files" -> "wj"
        "favorites" -> "sc"
        "more" -> "help"
        else -> item.role
    }

    private fun flanCard(item: Item) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        fill(skin.menuCardBackground, "center_bg_menu", fallbackColor = 0xfff2e9eb.toInt(), radius = 24)
        addView(weight(6f))
        addView(icon(item), LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(weight(3f))
        val words = column()
        addView(words, LinearLayout.LayoutParams(-2, -2))
        words.addView(label(item.title, 16f), LinearLayout.LayoutParams(-2, -2))
        words.addView(View(context), LinearLayout.LayoutParams(1, dp(2)))
        words.addView(label(item.caption, 15f).apply {
            setPadding(0, dp(2), 0, dp(3))
            if (!dark) alpha = .7f
        }, LinearLayout.LayoutParams(-2, -2))
        addView(weight(7f))
        action(item)
    }

    private fun LinearLayout.weight(value: Float) = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(0, 1, value)
    }

    private fun profile(
        frameSize: Int, avatarSize: Int, inset: Int, nameStart: Int, nameEnd: Int, frameRole: String,
        frameSlot: String? = null, showSignature: Boolean, drawFrame: Boolean = true, frameOverlay: String? = null,
        centerBelowStatus: Boolean = false,
    ) = FrameLayout(context).apply {
        tag = "kmeext-drawer-profile"
        val frame = avatarFrame(frameSize, avatarSize, frameRole, frameSlot, drawFrame, frameOverlay)
        val offset = if (centerBelowStatus) statusBar / 2 else 0
        place(frame, frameSize, frameSize, start = inset, topPx = offset, gravity = Gravity.CENTER_VERTICAL or Gravity.START)
        if (showSignature) {
            place(profileCopy(gap = 12), height = -2, start = nameStart, end = nameEnd, gravity = Gravity.CENTER_VERTICAL)
        } else place(heading, height = 44, start = nameStart, end = nameEnd,
            topPx = offset, gravity = Gravity.CENTER_VERTICAL or Gravity.START)
        longClickAccount(heading.action(PROFILE))
    }

    private fun profileCopy(gap: Int, centered: Boolean = false) = column().apply {
        val width = if (centered) -2 else -1
        if (centered) gravity = Gravity.CENTER_HORIZONTAL
        addView(heading, LinearLayout.LayoutParams(width, -2))
        addView(signature, LinearLayout.LayoutParams(width, -2).apply { topMargin = dp(gap) })
        longClickAccount(heading.action(PROFILE))
        if (targets.has("signature")) signature.action(SIGNATURE)
    }

    private fun avatarFrame(
        frameSize: Int, avatarSize: Int, role: String, slot: String?, drawFrame: Boolean = true, overlay: String? = null,
    ) = FrameLayout(context).apply {
        if (drawFrame) place(image(artwork(role, slot)))
        val face = image().apply {
            tag = "kmeext-drawer-portrait"
            background = rounded(Color.TRANSPARENT, avatarSize)
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        faces.add(face)
        place(face, avatarSize.coerceAtMost(frameSize), avatarSize.coerceAtMost(frameSize), gravity = Gravity.CENTER)
        if (overlay != null) {
            val foreground = theme.model.decorations["drawer"].orEmpty()
                .firstOrNull { it.layer == ParticleLayer.FRONT }?.let { Background.Image(it.src) }
            place(image(styler.drawable(this, foreground) ?: raw(overlay)))
        }
        longClickAccount(action(PROFILE))
        tag = "kmeext-drawer-avatar"
        contentDescription = "头像"
    }

    private fun topCard() = theme.model.decorations["drawer"].orEmpty()
        .firstOrNull { it.layer != ParticleLayer.FRONT }?.let { Background.Image(it.src) }

    private fun longClickAccount(view: View): View = view.apply {
        if (targets.has("account")) setOnLongClickListener { invoke("account"); true }
    }

    private fun compact(item: Item, iconGap: Int = 11, textMargins: Boolean = true) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(icon(item), LinearLayout.LayoutParams(dp(24), dp(24)).apply {
            if (textMargins) marginStart = dp(5)
            marginEnd = dp(iconGap)
        })
        addView(label(item.caption, 16f).apply {
            if (textMargins) setPadding(dp(3), 0, dp(5), 0)
        },
            LinearLayout.LayoutParams(-2, -1))
        action(item)
    }

    private fun footer(items: List<Item>, height: Int, start: Int, end: Int, bottom: Int, compact: Boolean) {
        val row = LinearLayout(context).apply { tag = "kmeext-drawer-footer" }
        controls.place(row, height = height, start = start, end = end, bottom = bottom, gravity = Gravity.BOTTOM)
        items.forEachIndexed { index, item ->
            val button = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                fill(if (compact) skin.bottomBar else if (index == 0) skin.footerLeftBackground else skin.footerRightBackground,
                    if (compact) "bottom_bg_menu" else if (index == 0) "bottom_bg_downleft" else "bottom_bg_downright")
                addView(icon(item), LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })
                addView(label(item.caption, 18f))
                action(item)
            }
            if (compact) {
                button.setPadding(dp(28), 0, dp(28), 0)
                row.addView(button, LinearLayout.LayoutParams(-2, -1))
            } else row.addView(button, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun topButton(item: Item, size: Int, top: Int, end: Int, container: FrameLayout = controls) {
        val button = icon(item)
        if (item == CHECK_IN) bindClock(button)
        button.action(item)
        container.place(button, size, size, end = end, topPx = top, gravity = Gravity.TOP or Gravity.END)
    }

    private fun bindClock(button: ImageView) {
        clock = button
        val status = targets.status?.takeIf(View::hasOnClickListeners) ?: return
        button.setOnLongClickListener {
            if (!runCatching { status.openDrawerTarget() }.getOrDefault(false)) onFailure("status")
            true
        }
    }

    private fun Background?.drawerLowerArt(): Background? =
        (this as? Background.Layers)?.layers?.filterIsInstance<Background.Image>()?.firstOrNull { it.foreground }

    private data class Overflow(val caption: String, val open: () -> Boolean)

    private fun overflowEntries(): List<Overflow> {
        val unplaced = when (module) {
            "usagi" -> listOf(CREATE, HELP)
            "rrine" -> listOf(CREATE, SCAN, HELP)
            "ocha" -> if (preset == 1) listOf(SETTINGS, HELP) else emptyList()
            else -> emptyList()
        }
        val signatureEntry = listOf(SIGNATURE).filter {
            module in setOf("scarlet", "usagi", "rrine") && targets.has(it.role)
        }
        val shortcuts = (unplaced + signatureEntry).map { item -> Overflow(item.caption) { targets.open(item.role) } }
        return shortcuts + targets.extras.map { entry -> Overflow(entry.name, entry.target::openDrawerTarget) }
    }

    private fun showMore() {
        if (more != null) return
        val entries = overflowEntries()
        if (entries.isEmpty()) return
        val barrier = FrameLayout(context).apply {
            tag = "kmeext-drawer-more-panel"
            setBackgroundColor(0x55000000)
            setOnClickListener { dismissMore() }
        }
        val base = if (dark) 0xff342c39.toInt() else when (module) {
            "hana" -> 0xffffeef3.toInt()
            "scarlet", "amai", "usagi" -> 0xfff9ebef.toInt()
            else -> 0xfff3eef6.toInt()
        }
        val menu = column().apply {
            isClickable = true
            background = rounded(base, 26)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            val title = label("更多", 20f).apply { setPadding(dp(16), 0, 0, 0) }
            addView(title, LinearLayout.LayoutParams(-1, dp(44)))
            entries.forEach { entry ->
                val row = label(entry.caption, 16f).apply {
                    tag = "kmeext-drawer-extra:${entry.caption}"
                    setPadding(dp(16), 0, dp(16), 0)
                    isFocusable = true
                    setOnClickListener {
                        dismissMore()
                        if (!runCatching(entry.open).getOrDefault(false)) onFailure(entry.caption)
                    }
                }
                addView(row, LinearLayout.LayoutParams(-1, dp(48)))
            }
        }
        val panel = scroll(menu).apply { isClickable = true }
        barrier.place(panel, width = 290, height = minOf(360, 68 + entries.size * 48), gravity = Gravity.CENTER)
        controls.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        place(barrier)
        more = barrier
    }

    private fun dismissMore(): Boolean {
        val panel = more ?: return false
        removeView(panel)
        more = null
        controls.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
        return true
    }

    fun closeFromBack(): Boolean {
        if (!dismissMore()) invoke("close")
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= 33) {
            val dispatcher = findOnBackInvokedDispatcher() ?: return
            val callback = android.window.OnBackInvokedCallback { closeFromBack() }
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
            unregisterBack = { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
    }

    override fun onDetachedFromWindow() {
        unregisterBack?.invoke()
        unregisterBack = null
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        return event.action != KeyEvent.ACTION_UP || event.isCanceled || closeFromBack()
    }

    private fun invoke(role: String) {
        if (role == "more") showMore()
        else if (!targets.open(role)) onFailure(role)
    }

    private fun View.action(item: Item): View = apply {
        tag = "kmeext-drawer:${item.role}"
        contentDescription = item.caption
        isFocusable = true
        setOnClickListener { invoke(item.role) }
    }

    private fun icon(item: Item): ImageView = image(artwork(if (item == CLOSE) "back" else item.role, item.slot) ?: when (item) {
        CHECK_IN -> context.getDrawable(android.R.drawable.ic_menu_today)
        CLOSE -> context.getDrawable(android.R.drawable.ic_menu_revert)
        SETTINGS -> context.getDrawable(android.R.drawable.ic_menu_preferences)
        HELP -> context.getDrawable(android.R.drawable.ic_menu_help)
        SCAN -> context.getDrawable(android.R.drawable.ic_menu_camera)
        MORE -> context.getDrawable(android.R.drawable.ic_menu_more)
        else -> context.getDrawable(android.R.drawable.ic_menu_manage)
    }?.mutate()?.apply { setTint(ink) })

    private fun artwork(role: String, slot: String?): Drawable? {
        val spec = theme.model.icons["drawer.$role"]?.forState(VisualState.NORMAL)
        if (spec == IconSpec.None) return null
        return (spec as? IconSpec.Image)?.let {
            styler.drawable(this, Background.Image(StateValue(it.src)))
        } ?: slot?.let(::raw)
    }

    private fun raw(slot: String): Drawable? {
        val prefix = "/kmeext-qq-drawer/$module/side_$slot.qhd"
        javaClass.getResourceAsStream("$prefix.9.png")?.use { input ->
            val bitmap = BitmapFactory.decodeStream(input)
            if (bitmap != null) return NinePatchFactory.create(bitmap, autoNinePatch = true)
                ?: BitmapDrawable(resources, bitmap)
        }
        return sequenceOf("png", "webp").firstNotNullOfOrNull { ext ->
            javaClass.getResourceAsStream("$prefix.$ext")?.use { BitmapDrawable(resources, it) }
        }
    }

    private fun View.fill(value: Background?, slot: String? = null, fallbackColor: Int? = null, radius: Int = 0) {
        background = material(value, slot, fallbackColor, radius)
        setPadding(0, 0, 0, 0)
    }

    private fun material(
        value: Background?, slot: String? = null, fallbackColor: Int? = null, radius: Int = 0,
    ): Drawable? {
        val fill = value?.forState(VisualState.NORMAL)
        if (fill is Background.Color) return rounded(shade(fill.color.argb), radius)
        return (styler.drawable(this, value) ?: slot?.let(::raw))?.mutate()?.apply {
            if (dark) colorFilter = LightingColorFilter(DARK_MULTIPLIER, 0)
        } ?: fallbackColor?.let { rounded(shade(it), radius) }
    }

    private fun shade(color: Int) = if (!dark) color else Color.argb(Color.alpha(color),
        Color.red(color) * 82 / 255, Color.green(color) * 82 / 255, Color.blue(color) * 82 / 255)

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun image(drawable: Drawable? = null) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setImageDrawable(drawable)
    }

    private fun label(value: String, sp: Float, color: Int = ink) = TextView(context).apply {
        text = value
        textSize = sp
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun scroll(child: View) = ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(child, LayoutParams(-1, -2))
    }

    private fun dp(value: Int) = dp(value.toFloat())
    private fun dp(value: Float) = (value * resources.displayMetrics.density).toInt()

    private fun FrameLayout.place(
        view: View, width: Int = -1, height: Int = -1, start: Int = 0, top: Int = 0, end: Int = 0, bottom: Int = 0,
        gravity: Int = Gravity.TOP or Gravity.START, topPx: Int = dp(top),
    ) {
        addView(view, LayoutParams(if (width < 0) width else dp(width), if (height < 0) height else dp(height), gravity).apply {
            setMargins(dp(start), topPx, dp(end), dp(bottom))
        })
    }

    private data class Item(val role: String, val caption: String, val slot: String? = null, val title: String = "")

    private companion object {
        const val DARK_MULTIPLIER = 0xff525252.toInt()
        val TEA_OFFSET = listOf(intArrayOf(0, 8, 7, 1, 5, 7), intArrayOf(11, 15, 1, 14, 14, 8),
            intArrayOf(3, 6, 10, 10, 3, 0))
        val TEA_INSET = listOf(intArrayOf(1, 5, 6, 17, 8, 0), intArrayOf(6, 5, 1, 17, 8, 0),
            intArrayOf(1, 0, 0, 1, 0, 0))
        val FLOWER_COLORS = listOf(0xccfff1eb.toInt(), 0xccedf2fa.toInt(), 0xccffebf1.toInt())
        val CREATE = Item("groups", "发起群聊", "bottom_ico_qun", "Create")
        val WALLET = Item("wallet", "我的钱包", "bottom_ico_qb", "Wallet")
        val FILES = Item("files", "文件管理", "bottom_ico_wj", "Files")
        val FAVORITES = Item("favorites", "消息收藏", "bottom_ico_sc", "Collect")
        val MOD = Item("mod", "模块", "bottom_ico_mod", "Mod")
        val SCAN = Item("scan", "扫码", "bottom_ico_scan", "Scan")
        val SETTINGS = Item("settings", "设置", "bottom_ico_set")
        val HELP = Item("help", "帮助", "bottom_ico_help")
        val CHECK_IN = Item("checkIn", "打卡", "top_ico_clockun")
        val CLOSE = Item("close", "返回", "top_ico_back")
        val REFRESH = Item("refresh", "刷新", "top_re_ico")
        val LAB = Item("lab", "实验室", "top_ico_lab")
        val EXPAND = Item("expand", "展开", "slide_control_ico")
        val PROFILE = Item("profile", "个人资料")
        val SIGNATURE = Item("signature", "编辑签名")
        val MORE = Item("more", "更多", title = "More")
        val SHORTCUTS = listOf(CREATE, WALLET, FILES, FAVORITES)
    }
}

private class QqDrawerPortrait(private val source: Drawable) : Drawable() {
    override fun draw(canvas: Canvas) {
        val original = Rect(source.bounds)
        try {
            source.bounds = bounds
            source.draw(canvas)
        } finally {
            source.bounds = original
        }
    }

    override fun getIntrinsicWidth() = source.intrinsicWidth
    override fun getIntrinsicHeight() = source.intrinsicHeight
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
