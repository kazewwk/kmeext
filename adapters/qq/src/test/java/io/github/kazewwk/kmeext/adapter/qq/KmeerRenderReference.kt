// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.render.InsetCardDrawable
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.render.NinePatchGuides
import io.github.kazewwk.kmeext.render.bitmap.StackBlur
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ResolvedTheme
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Alignment
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.ScaleMode
import io.github.kazewwk.kmeext.theme.model.ScrollAnchor
import io.github.kazewwk.kmeext.theme.model.VisualState
import android.text.TextUtils
import kotlin.math.roundToInt

/**
 * Independent, static assembly from NTHomeBG, HomeMarginTop, NTHomeView, NTHomeCutListView,
 * FadingEdgeLayout, ChatBG, MessageListItem and NTDiyBubble. The original resource inventory
 * supplies Kmeer art when configured. Converted slots remain available for fallback artwork.
 */
internal class KmeerRenderReference(
    private val theme: ResolvedTheme,
    private val view: ThemeView,
    private val page: QqRenderFixture,
    private val original: KmeerReferenceAssets.Source?,
    private val preferences: Map<String, String> = emptyMap(),
    private val lab: KmeerLab = KmeerLab(),
    private val trimmedBubbleSides: Set<Boolean> = emptySet(),
) {
    private val model = view.model
    private val density = page.activity.resources.displayMetrics.density
    private val width = dp(411)
    private val statusBar = page.activity.resources.run {
        val statusBarHeight = getIdentifier("status_bar_height", "dimen", "android")
        if (statusBarHeight == 0) 0 else getDimensionPixelSize(statusBarHeight)
    }

    private fun dp(value: Int) = (value * density).toInt()

    private fun setting(key: String) = preferences[key] ?: original?.setting(key)

    private fun homeGeometry() = KmeerHomeReferenceGeometry(
        model.layout["main"]?.kmeerModule.orEmpty(),
        setting("home_layout_mode")?.toIntOrNull() ?: model.layout["main"]?.preset ?: 0,
        width, statusBar, density, ::setting,
    )

    private fun QqRenderFixture.nativeHome() = tab.parent as View

    private fun ink(key: String, default: Int) = setting(key)?.let(::parseColor) ?: default

    private fun label(text: String, sp: Float, ink: Int) = TextView(page.activity).apply {
        this.text = text
        textSize = sp
        setTextColor(ink)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun card(slot: String, name: String? = null) = FrameLayout(page.activity).apply {
        tag = name
        background = rawDrawable(slot)
        // Background nine-patches can report intrinsic padding. The reference positions
        // descendants using Kmeer's explicit margins.
        setPadding(0, 0, 0, 0)
    }

    private fun art(slot: String, fallback: String? = null, label: String? = null, stretch: Boolean = false) =
        ImageView(page.activity).apply {
            setImageDrawable(original?.image(slot)?.let { BitmapDrawable(resources, it) }
                ?: fallback?.let { icon(it, VisualState.NORMAL) })
            scaleType = if (stretch) ImageView.ScaleType.FIT_XY else ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = !stretch
            contentDescription = label
        }

    private fun FrameLayout.place(
        view: View, w: Int = -1, h: Int = -1, start: Int = 0, top: Int = 0, end: Int = 0, bottom: Int = 0,
        gravity: Int = Gravity.TOP or Gravity.START,
    ) = addView(view, FrameLayout.LayoutParams(w, h, gravity).apply {
        setMargins(start, top, end, bottom)
    })

    fun assemble(screen: String) {
        // Kmeer detaches its own layers when QQ selects the channel tab.
        if (screen == "channel") return
        val key = when {
            screen.startsWith("home") -> "main"
            screen.startsWith("chat") || screen == "group-todo" -> "chat"
            screen in setOf("assistant", "forward") -> "other"
            screen == "login" -> "splash"
            else -> screen
        }
        when (key) {
            "main" -> home(screen == "home-scroll")
            "chat" -> chat()
            "splash" -> {
                page.root.tree().filterIsInstance<ViewGroup>().filter { it !== page.root }.forEach { it.background = null }
                val logo = page.root.tree().filterIsInstance<ImageView>().firstOrNull {
                    it.contentDescription in setOf("QQ标志", "QQ")
                }
                val button = page.root.tree().filterIsInstance<android.widget.Button>().firstOrNull()
                (rawDrawable("splash_logo_ico") ?: bitmap(model.surface("splash").logo?.normal)?.let {
                    BitmapDrawable(page.activity.resources, it)
                })?.let { logo?.setImageDrawable(it) }
                (rawDrawable("splash_login_ico") ?: bitmap(model.surface("splash").loginButton?.normal)?.let {
                    BitmapDrawable(page.activity.resources, it)
                })?.let { artwork ->
                    button?.apply {
                        background = QqGlyphDrawable(artwork, glyphSize = 1)
                        setTextColor(Color.TRANSPARENT)
                    }
                }
            }
            "other" -> if (screen == "assistant") groupAssistant() else forwardHistory()
            "drawer" -> drawer()
            "settings" -> settings()
            "contacts" -> contacts()
            else -> page.root.tree().filterIsInstance<ViewGroup>().forEach { group ->
                if (group !== page.root && group !== page.tab) group.background = null
            }
        }
        if (screen != "drawer" && page.tab.parent != null) homeBottom(screen == "home-menu")
        if (screen == "group-todo") {
            page.root.tree().firstOrNull(View::isQqNotificationList)?.let { todo ->
                todo.background = rawDrawable("chat_card_bg") ?: page.rounded(page.paper, 14)
            }
        }
        val surface = model.surface(key)
        val regular = surface.background ?: model.surface("main").background.takeIf { key in setOf("contacts", "discover") }
        val secret = surface.special.firstOrNull()?.background
        val entered = page.editor?.text?.toString().orEmpty()
        val keys = lab.egg?.keywords.orEmpty().flatMap { it.split('/') }.filter(String::isNotEmpty)
            .ifEmpty { original?.setting("chat_sp_bg_key").orEmpty().split('/').filter(String::isNotEmpty) }
            .ifEmpty { KmeerLab.DEFAULT_EGG_KEYWORDS }
        val egg = key == "chat" && lab.egg?.enabled != false && keys.any { entered.contains(it) }
        val useSecret = key == "chat" && secret != null && ((lab.egg?.reverse == true) xor egg)
        val backdrop = if (useSecret) secret else regular
        val keyPrefix = when (key) {
            "main", "contacts" -> "home"
            "chat" -> "chat"
            "drawer" -> "side"
            "other", "settings" -> "other"
            "splash" -> "splash"
            else -> null
        }
        val slot = when {
            key == "splash" -> "splash_main_bg"
            useSecret -> "chat_main_bg_sp"
            else -> keyPrefix?.let { "${it}_main_bg_1" }
        }
        val login = if (screen == "login") {
            val raw = original?.image("other_main_bg_1")
            val other = model.surface("other").background
            val image = (other as? Background.Layers)?.layers?.filterIsInstance<Background.Image>()?.firstOrNull()
                ?: other as? Background.Image
            (raw ?: bitmap(image?.src?.normal))?.let { scroll(it, true) }
        } else null
        val media = if (slot != null && !hasVideo(backdrop)) rawWall(slot, backdrop) else null
        val child = if (key == "chat" && lab.display?.chatBackground == false) {
            View(page.activity).apply { setBackgroundColor(Color.WHITE) }
        } else login ?: media ?: wall(backdrop)
        if (child != null) page.root.addView(child, 0, FrameLayout.LayoutParams(-1, -1))
        if (key in setOf("main", "contacts") && model.layout["main"]?.kmeerModule == "ocha") {
            original?.image("home_main_bg_2")?.let { second ->
                page.root.addView(scroll(second, bottom = false), if (child == null) 0 else 1,
                    FrameLayout.LayoutParams(-1, -1))
            }
        }
        if (key == "chat") chatCards()
    }

    /** Open-state reconstruction of the paint changes in MiniAppRefreshPart.Ya (overlay row 38). */
    fun assembleOpenMiniApps() {
        val panel = checkNotNull(page.panel)
        panel.parents().forEach { it.background = null }
        page.root.setBackgroundColor(Color.WHITE)
        panel.tree().filterIsInstance<ViewGroup>().forEach { it.background = null }
        page.list?.parents()?.firstOrNull { it.isType(QqPages.HONG_BAO_REFRESH) }?.background = null
        page.list?.visibility = View.INVISIBLE
        val background = model.surface("main").background
        (rawWall("home_main_bg_1", background) ?: wall(background))?.let {
            page.root.addView(it, 0, FrameLayout.LayoutParams(-1, -1))
        }
        page.title?.parents()?.firstOrNull { it.isType(QqPages.TOP_TITLE) }?.visibility = View.INVISIBLE
        homeBottom(expanded = false)
    }

    private fun home(scrolled: Boolean) {
        val geometry = homeGeometry()
        val module = geometry.module
        page.nativeHome().visibility = View.GONE
        page.root.setBackgroundColor(Color.WHITE)

        // The row backgrounds sit above a separate page card (NTHomeBG).
        geometry.topCardTop?.let { top ->
            page.root.place(card("home_top_bg_card", "kmeer-top-card"), top = top)
        }
        geometry.pageCardTop?.let { top ->
            val height = if (module == "rrine") {
                if (geometry.folded) geometry.viewportTop + geometry.foldedHeight - dp(2) + dp(46) else -1
            } else -1
            val card = card("home_card_bg", "kmeer-page-card")
            page.root.place(card, h = height, top = top,
                start = geometry.pageCardInset, end = geometry.pageCardInset,
                bottom = if (module == "rrine" && height < 0) geometry.viewportBottom - dp(46) else geometry.pageCardInset)
            if (module == "rrine") card.place(art("home_bottom_ico_listopen", label = "折叠"),
                dp(100), dp(30), bottom = dp(16), gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        }
        geometry.pageForegroundTop?.let { top ->
            page.root.place(card("home_card_fg", "kmeer-page-foreground"), top = top,
                start = geometry.pageCardInset, end = geometry.pageCardInset, bottom = geometry.pageCardInset)
        }

        val viewport = FadeViewport(page, geometry.fadeTop, geometry.fadeBottom).apply {
            tag = "kmeer-list-viewport"
        }
        val stack = LinearLayout(page.activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, geometry.firstItemTop, 0, geometry.lastItemBottom)
        }
        page.rows.forEach { row ->
            (row.row.parent as ViewGroup).removeView(row.row)
            styleHomeRow(row, module)
            stack.addView(row.row, LinearLayout.LayoutParams(-1, dp(80)))
        }
        // The item decorations belong to the scrolling content. Measuring it at the
        // viewport height would cut off the last visible row before the fade starts.
        val rowsHeight = geometry.firstItemTop + page.rows.size * dp(80) + geometry.lastItemBottom
        viewport.place(stack, h = rowsHeight)
        if (scrolled) stack.translationY = -dp(160).toFloat()
        val fold = if (geometry.folded) geometry.foldedHeight - geometry.controlStrip else -1
        page.root.place(viewport, h = fold, start = geometry.viewportInset, end = geometry.viewportInset,
            top = geometry.viewportTop + geometry.controlStrip, bottom = if (fold < 0) geometry.viewportBottom else 0)
        if (module == "ocha") page.root.place(
            art(if (geometry.folded) "home_top_ico_listopen" else "home_top_ico_listclose", label = "折叠"),
            w = -2, h = dp(40), top = geometry.viewportTop, end = geometry.viewportInset + dp(15),
            gravity = Gravity.TOP or Gravity.END,
        )
        homeHeader(geometry)
    }

    private fun styleHomeRow(row: QqRenderFixture.HomeRow, module: String) {
        val fill = row.fill as FrameLayout
        val labels = fill.tree().filterIsInstance<TextView>().toList()
        val summary = labels[1].text.toString()
        val time = labels[2].text.toString()
        val unread = labels.firstOrNull { it.contentDescription in setOf("未读数", "免打扰") }
        val item = model.components.listItem
        fill.removeAllViews()
        fill.background = null
        if (module !in setOf("hana", "scarlet", "amai")) {
            val background = if (row.pinned) rawDrawable("home_item_bg_top") ?: drawable(item?.pinnedBackground)
                else rawDrawable("home_item_bg_untop") ?: drawable(item?.card?.background ?: item?.background)
            val inset = if (module == "breeze") dp(15) else dp(18)
            fill.place(View(page.activity).apply { this.background = background }, start = inset, end = inset)
        }
        fill.setPadding(0, 0, 0, 0)
        val outer = if (module == "breeze") dp(15) else dp(18)
        val avatarStart = outer + dp(20)
        val textStart = avatarStart + dp(52) + dp(10)
        row.avatar.foreground = null
        fill.place(row.avatar, dp(52), dp(52), start = avatarStart, gravity = Gravity.CENTER_VERTICAL or Gravity.START)
        val titleInk = ink("home_item_title_textcolor", 0xff444444.toInt())
        val summaryInk = ink("home_item_content_textcolor", 0xff888888.toInt())
        val timeInk = ink("home_item_time_textcolor", if (module == "scarlet") 0xff444444.toInt() else 0xff888888.toInt())
        row.name.apply {
            textSize = if (module == "rrine") 17.5f else 17f
            setTextColor(titleInk)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        val headline = LinearLayout(page.activity).apply { gravity = Gravity.CENTER_VERTICAL }
        fill.place(headline, h = dp(28), start = textStart, top = dp(12), end = outer)
        headline.addView(row.name, LinearLayout.LayoutParams(0, -1, 1f))
        val flan = module == "scarlet"
        if (flan && row.pinned) {
            headline.addView(art("home_item_ico_top", fallback = "list.pinned"), LinearLayout.LayoutParams(dp(20), dp(20)))
        }
        val clock = label(time, if (flan) 11f else if (module == "breeze") 15f else 13f, timeInk).apply {
            if (flan) {
                fun capsule(color: Int) = page.rounded(color, 12).apply {
                    setStroke(dp(5), Color.TRANSPARENT)
                }
                background = setting("home_item_time_bg")?.let(::parseColor)?.let(::capsule)
                    ?: rawDrawable("home_item_time_bg") ?: capsule(0xfff0f0f0.toInt())
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(2), dp(12), dp(2))
            } else {
                gravity = Gravity.BOTTOM
                setPadding(dp(5), 0, dp(5), dp(4))
            }
        }
        if (module !in setOf("breeze", "rrine")) {
            headline.addView(clock, LinearLayout.LayoutParams(-2, -1).apply {
                if (flan) leftMargin = dp(4)
                rightMargin = dp(if (flan) 14 else 15)
            })
        }
        if (module == "rrine") {
            val strip = LinearLayout(page.activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = rawDrawable("home_item_time_bg") ?: drawable(item?.timeBackground)
                setPadding(0, 0, 0, 0)
            }
            for ((index, part) in time.split(':').withIndex()) {
                if (index == 1) strip.addView(View(page.activity).apply {
                    background = rawDrawable("home_item_time_cutline") ?: drawable(item?.timeDivider)
                }, LinearLayout.LayoutParams(-1, dp(3)))
                strip.addView(label(part, 13f, timeInk).apply { gravity = Gravity.CENTER },
                    LinearLayout.LayoutParams(-2, dp(23)).apply {
                        val margin = (4.5f * density).toInt()
                        if (index == 0) topMargin = margin else bottomMargin = margin
                    })
            }
            fill.place(strip, dp(30), dp(58), end = outer + dp(24), gravity = Gravity.END or Gravity.CENTER_VERTICAL)
        }

        val subtitle = LinearLayout(page.activity).apply { gravity = Gravity.CENTER_VERTICAL }
        if (module == "breeze") {
            val pigment = ink("home_item_time_textcolor", 0xff666666.toInt())
            subtitle.addView(label(time, 15f, pigment).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-2, -1).apply { rightMargin = dp(2) })
            subtitle.addView(View(page.activity).apply { background = page.rounded(pigment, 7) },
                LinearLayout.LayoutParams(dp(14), dp(14)))
        }
        subtitle.addView(label(summary, 15f, summaryInk), LinearLayout.LayoutParams(0, -1, 1f).apply {
            rightMargin = dp(5)
        })
        if (module in setOf("hana", "usagi", "ocha", "amai") && row.pinned) {
            val explicit = setting("home_item_topico_bg")?.let(::parseColor)
            val pinned = TextView(page.activity).apply {
                text = setting("home_item_topico_text")?.takeIf(String::isNotBlank)
                    ?: if (module == "ocha") "UP" else "TOP"
                textSize = 10f
                setTextColor(ink("home_item_topico_textcolor", Color.WHITE))
                gravity = Gravity.CENTER
                background = explicit?.let { page.rounded(it, 16) }
                    ?: rawDrawable("home_item_topico_bg") ?: page.rounded(0xffffc3b2.toInt(), 9)
                setPadding(dp(9), dp(2), dp(9), dp(2))
            }
            subtitle.addView(pinned, LinearLayout.LayoutParams(-2, dp(28) - 2 * dp(4)).apply {
                setMargins(dp(2), dp(4), dp(2), dp(4))
            })
        }
        unread?.let { nativeBadge ->
            val muted = nativeBadge.contentDescription == "免打扰"
            val slot = if (muted) "home_item_tipsbg_ql" else "home_item_tipsbg_sl"
            val textSlot = if (muted) "home_item_tipstextcolor_ql" else "home_item_tipstextcolor_sl"
            val badge = label(nativeBadge.text.toString(), 11f, ink(textSlot, Color.WHITE)).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                background = page.rounded(ink(slot, if (muted) 0xffadc9ff.toInt() else 0xfff69090.toInt()), 9)
            }
            subtitle.addView(badge, LinearLayout.LayoutParams(dp(33), dp(20)).apply { leftMargin = dp(2) })
        }
        fill.place(subtitle, h = dp(28), start = textStart, top = dp(40), end = outer + dp(15))
        if (module == "rrine") {
            val mark = rawDrawable(if (row.pinned) "home_item_ico_top" else "home_item_ico_untop")
                ?: icon(if (row.pinned) "list.pinned" else "list.unpinned", VisualState.NORMAL)
            mark?.setBounds(0, 0, dp(14), dp(14))
            row.name.setCompoundDrawablesRelative(mark, null, null, null)
            row.name.compoundDrawablePadding = 0
        }
        row.row.tag = "kmeer-conversation-row"
    }

    private fun homeHeader(geometry: KmeerHomeReferenceGeometry) {
        val module = geometry.module
        val header = FrameLayout(page.activity).apply { tag = "kmeer-home-header" }
        val avatar = (page.title?.parent as? View)?.tree()?.filterIsInstance<ImageView>()
            ?.firstOrNull { it.contentDescription?.startsWith("头像") == true }
        fun View.action(role: String) = apply { tag = "kmeer-head-$role" }
        fun search() = art("home_top_ico_search", fallback = "titleBar.search", label = "搜索").action("search")
        fun avatarControl(size: Int, foreground: String? = null) =
            avatarFrame(avatar, size, foreground).action("avatar")
        when (module) {
            "scarlet" -> {
                val actions = LinearLayout(page.activity).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    setPadding(dp(25), 0, dp(28), 0)
                }
                page.root.place(actions, h = dp(120), top = geometry.statusBar)
                for (action in listOf(search(), messageBox())) {
                    actions.addView(action, LinearLayout.LayoutParams(dp(50), dp(50)).apply {
                        setMargins(dp(3), dp(3), dp(3), dp(3))
                    })
                }
                val large = geometry.preset != 1
                page.root.place(header, h = if (large) (width / 2.5f).toInt() else dp(60),
                    top = geometry.flanHeaderTop)
                if (large) {
                    header.place(art("home_top_bg_card", stretch = true).apply { tag = "kmeer-flan-header-card" })
                    header.place(art("home_top_ico_logo", fallback = "titleBar.logo").action("logo"), w = -2, h = width / 10, start = width / 8,
                        top = (width / 7.2f).toInt())
                    val size = (width / 4.9655f).toInt()
                    header.place(avatarControl((width / 6.5454f).toInt()), size, size,
                        start = (width / 1.5157f).toInt(), top = (width / 19.2f).toInt())
                } else {
                    header.place(art("home_top_ico_logo", fallback = "titleBar.logo").action("logo"), w = -2, h = dp(44), start = dp(45),
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL)
                    header.place(avatarControl(dp(42)), dp(44), dp(44), end = dp(48),
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL)
                }
            }
            "usagi" -> {
                page.root.place(header, h = dp(80), start = dp(15), end = dp(15), top = geometry.statusBar)
                val line = LinearLayout(page.activity).apply { gravity = Gravity.CENTER_VERTICAL }
                header.place(line)
                line.addView(avatarControl(dp(40)), LinearLayout.LayoutParams(dp(60), dp(60)))
                val search = LinearLayout(page.activity).apply { tag = "kmeer-rabbit-search" }
                line.addView(search, LinearLayout.LayoutParams(0, dp(60), 1f))
                search.addView(art("home_search_bg_left", stretch = true), LinearLayout.LayoutParams(dp(35), -1))
                val center = FrameLayout(page.activity)
                search.addView(center, LinearLayout.LayoutParams(0, -1, 1f))
                center.place(art("home_search_bg_center", stretch = true))
                center.place(label(setting("home_search_text")?.takeIf(String::isNotBlank) ?: "搜索一下",
                    16f, ink("home_search_textcolor", 0xff666666.toInt())).apply { gravity = Gravity.CENTER })
                search.addView(art("home_search_bg_right", stretch = true), LinearLayout.LayoutParams(dp(35), -1))
                line.addView(art("home_menubtn_ico", fallback = "homeHeader.fold", label = "折叠").apply { tag = "kmeer-rabbit-fold" },
                    LinearLayout.LayoutParams(dp(60), dp(60)))
                line.addView(messageBox(), LinearLayout.LayoutParams(dp(60), dp(60)))
            }
            "rrine" -> {
                page.root.place(header, h = dp(120), start = dp(15), end = dp(15), top = geometry.statusBar)
                val line = LinearLayout(page.activity).apply { gravity = Gravity.CENTER_VERTICAL }
                header.place(line)
                val profile = card("home_top_card_bg")
                line.addView(profile, LinearLayout.LayoutParams(0, dp(110), 1f))
                profile.place(avatarControl(dp(60), foreground = "home_head_fg"), dp(80), dp(80),
                    start = dp(13), gravity = Gravity.CENTER_VERTICAL or Gravity.START)
                profile.place(label(qqHomeGreeting(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)),
                    18f, ink("home_time_greet_text_color", 0xff888888.toInt())), h = dp(28), start = dp(98), top = dp(26))
                profile.place(label("南星", 21f, ink("home_name_text_color", 0xff444444.toInt())), h = dp(32), start = dp(98), top = dp(54))
                line.addView(messageBox().apply { background = rawDrawable("home_msgbox_bg") },
                    LinearLayout.LayoutParams(dp(110), dp(110)))
            }
            "ocha" -> {
                page.root.place(header, h = dp(80), start = dp(20), end = dp(25), top = geometry.statusBar)
                val line = LinearLayout(page.activity).apply { gravity = Gravity.CENTER_VERTICAL }
                header.place(line)
                line.addView(art("home_top_ico_logo", fallback = "titleBar.logo").action("logo"), LinearLayout.LayoutParams(-2, dp(50)))
                line.addView(View(page.activity), LinearLayout.LayoutParams(0, 1, 1f))
                line.addView(messageBox(), LinearLayout.LayoutParams(dp(50), dp(50)))
                line.addView(search(), LinearLayout.LayoutParams(dp(50), dp(50)))
                line.addView(View(page.activity), LinearLayout.LayoutParams(dp(5), 1))
                line.addView(avatarControl(dp(50)), LinearLayout.LayoutParams(dp(60), dp(60)))
            }
            "breeze" -> {
                page.root.place(header, h = dp(82), top = geometry.statusBar, start = dp(15), end = dp(15))
                val buttons = card("home_topmenu_bg_ccon")
                setting("home_topmenu_bg_ccon")?.let(::parseColor)?.let { buttons.background = page.rounded(it, 40) }
                header.place(buttons, w = dp(168), h = dp(82))
                buttons.place(search(), dp(50), dp(50), start = dp(32),
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START)
                buttons.place(messageBox(), dp(50), dp(50), end = dp(32), gravity = Gravity.CENTER_VERTICAL or Gravity.END)
                header.place(avatarControl(dp(60)), dp(80), dp(80), gravity = Gravity.CENTER_VERTICAL or Gravity.END)
                if (geometry.spacer >= dp(100)) {
                    val banner = LinearLayout(page.activity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        background = setting("ccon_home_top_textbg")?.let(::parseColor)?.let { page.rounded(it, 33) }
                            ?: rawDrawable("ccon_home_top_textbg") ?: page.rounded(0xccff6666.toInt(), 33)
                        setPadding(dp(30), 0, dp(30), 0)
                    }
                    page.root.place(banner, w = -2, h = dp(66), end = dp(10),
                        top = geometry.statusBar + geometry.spacer + dp(4), gravity = Gravity.TOP or Gravity.END)
                    banner.addView(label(setting("ccon_home_top_text").orEmpty(), 16f,
                        ink("ccon_home_top_textcolor", Color.WHITE)), LinearLayout.LayoutParams(-2, -1))
                    if (original?.image("ccon_home_top_textico") != null) {
                        banner.addView(art("ccon_home_top_textico"), LinearLayout.LayoutParams(dp(30), dp(30)).apply {
                            leftMargin = dp(8)
                        })
                    }
                }
            }
            else -> {
                val hana = module == "hana"
                val line = LinearLayout(page.activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(25), 0, dp(28), 0)
                }
                val side = if (hana) 0 else dp(15)
                val top = geometry.statusBar + if (hana) 0 else geometry.spacer + dp(12)
                page.root.place(header, h = dp(if (hana) 120 else 80), top = top, start = side, end = side)
                header.place(line)
                val logo = art("home_top_ico_logo", fallback = "titleBar.logo")
                logo.action(if (hana) "logo" else "avatar")
                line.addView(logo, LinearLayout.LayoutParams(-2, dp(50)).apply {
                    setMargins(dp(5), dp(5), dp(5), dp(5))
                })
                line.addView(View(page.activity), LinearLayout.LayoutParams(0, 1, 1f))
                val actions = if (hana) listOf(search(),
                    art("home_top_ico_user", fallback = "titleBar.user", label = "个人资料").action("avatar"), messageBox())
                    else listOf(search(), messageBox())
                actions.forEach { action ->
                    line.addView(action, LinearLayout.LayoutParams(dp(50), dp(50)).apply {
                        setMargins(dp(3), dp(3), dp(3), dp(3))
                    })
                }
            }
        }
    }

    private fun messageBox(): View = FrameLayout(page.activity).apply {
        contentDescription = "消息盒子"
        tag = "kmeer-head-messageBox"
        place(art("home_msgbox_ico", fallback = "homeHeader.messageBox"))
        val unread = page.tabButtons.firstOrNull()?.contentDescription?.toString().orEmpty()
        if (Regex("[1-9][0-9]*条未读").containsMatchIn(unread)) {
            place(art("home_msgbox_ico_unmsg", fallback = "homeHeader.messageBoxUnread"))
        }
    }

    private fun avatarFrame(avatar: ImageView?, size: Int, foreground: String? = null): FrameLayout =
        FrameLayout(page.activity).apply {
            place(art("home_head_ico_frame", fallback = "homeHeader.avatarFrame"))
            place(ImageView(page.activity).apply {
                setImageDrawable(avatar?.drawable?.constantState?.newDrawable() ?: avatar?.drawable)
            }, size, size, gravity = Gravity.CENTER)
            foreground?.let { place(art(it, fallback = "homeHeader.avatarForeground")) }
        }

    // QQTabLayout is 0×0; the settled Kmeer menu is drawn independently of the host's bar.
    private fun homeBottom(expanded: Boolean) {
        val module = model.layout["main"]?.kmeerModule ?: return
        page.tab.visibility = View.GONE
        (page.tab.parent as? FrameLayout)?.let { host ->
            for (index in 0 until host.childCount) {
                val child = host.getChildAt(index)
                if (child !== page.tab) {
                    if (child is com.tencent.qui.quiblurview.QQBlurViewWrapper) child.visibility = View.GONE
                    else (child.layoutParams as? FrameLayout.LayoutParams)?.let {
                        it.bottomMargin = 0
                        child.layoutParams = it
                    }
                }
            }
        }
        val navigation = FrameLayout(page.activity).apply { tag = "kmeer-bottom-nav" }
        page.root.place(navigation)
        val entries = listOf("xx" to "消息", "lxr" to "联系人", "kj" to "空间")
        val endBottom = Gravity.END or Gravity.BOTTOM
        when (module) {
            "scarlet" -> {
                if (expanded) flanMenu(navigation, entries)
                navigation.place(art("home_popmenu_ico_open", "tab.expand", "展开底栏"),
                    dp(80), dp(80), bottom = dp(30), gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            }
            "hana", "ocha", "rrine" -> {
                val ling = module == "rrine"
                val size = dp(if (ling) 80 else 76)
                val end = dp(if (module == "ocha") 25 else 40)
                if (expanded) {
                    val settled = if (ling) listOf(entries[0], "search" to "搜索", entries[2]) else entries
                    settled.forEachIndexed { index, (slot, label) ->
                        val side = if (ling && index != 1) size else 0
                        val lift = if (ling) (if (index == 2) 0 else size) else dp(236 - index * 76)
                        val action = tabArt(slot, label).apply { setPadding(dp(4), dp(4), dp(4), dp(4)) }
                        navigation.place(action, size, size, end = end + side, bottom = dp(40) + lift,
                            gravity = endBottom)
                    }
                }
                navigation.place(art("home_tab_ico_open", "tab.expand", "展开底栏"), size, size, end = end,
                    bottom = dp(40), gravity = endBottom)
            }
            else -> {
                val breeze = module == "breeze"
                val sweet = module == "amai"
                val row = LinearLayout(page.activity).apply {
                    gravity = Gravity.CENTER
                    background = when {
                        sweet -> setting("home_tab_bg_sweet")?.let(::parseColor)?.let { page.rounded(it, 30) }
                            ?: rawDrawable("home_tab_bg_sweet") ?: page.rounded(0xeffff5f6.toInt(), 30)
                        breeze -> rawDrawable("home_tab_bg_ccon")
                        else -> rawDrawable("home_tab_bg")
                    } ?: drawable(model.components.tabBar?.background)
                    val padding = dp(if (breeze) 30 else 25)
                    setPadding(padding, 0, padding, 0)
                }
                val side = dp(if (sweet) 35 else if (breeze) 25 else 15)
                row.tag = "kmeer-rail"
                navigation.place(row, w = if (breeze) dp(180) else -1,
                    h = dp(if (sweet) 60 else if (breeze) 82 else 80), start = side, end = side,
                    bottom = dp(if (sweet) 35 else if (breeze) 25 else 20), gravity = endBottom)
                val buttons = if (breeze) {
                    val onContacts = page.tab.currentTabTag == "contacts"
                    listOf(entries[if (onContacts) 0 else 1], entries[2])
                } else entries
                for ((slot, label) in buttons) {
                    val cell = FrameLayout(page.activity)
                    row.addView(cell, if (breeze) LinearLayout.LayoutParams(dp(60), -1)
                        else LinearLayout.LayoutParams(0, -1, 1f))
                    val size = dp(if (breeze) 60 else 50)
                    cell.place(tabArt(slot, label), size, size, gravity = Gravity.CENTER)
                }
            }
        }
    }

    private fun tabArt(slot: String, caption: String): View {
        val key = when (slot) { "xx" -> "message"; "lxr" -> "contacts"; "kj" -> "discover"; else -> "search" }
        return art("home_tab_ico_$slot", "tab.$key", caption)
    }

    private fun flanMenu(navigation: FrameLayout, entries: List<Pair<String, String>>) {
        navigation.place(card("home_pop_menu_bg", "kmeer-flan-menu").apply {
            if (setting("home_pop_menu_bg")?.let(::parseColor) != null || background == null) {
                setBackgroundColor(ink("home_pop_menu_bg", 0xeeffffff.toInt()))
            }
        })
        val rows = LinearLayout(page.activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        navigation.place(rows)
        rows.addView(View(page.activity), LinearLayout.LayoutParams(1, 0, 1f))
        fun menuRow(height: Int, cellWidth: Int, cellHeight: Int, items: List<Pair<String, String>>) {
            val row = LinearLayout(page.activity).apply { gravity = Gravity.TOP }
            rows.addView(row, LinearLayout.LayoutParams(-1, dp(height)))
            for ((slot, caption) in items) {
                row.addView(View(page.activity), LinearLayout.LayoutParams(0, 1, 1f))
                val cell = LinearLayout(page.activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    contentDescription = caption
                    translationY = dp(45).toFloat()
                }
                row.addView(cell, LinearLayout.LayoutParams(dp(cellWidth), dp(cellHeight)))
                val key = when (slot) {
                    "scan" -> "popup.scan"
                    "mod" -> "tab.flanModule"
                    "set" -> "tab.flanSettings"
                    "xx" -> "tab.flanMessage"
                    "lxr" -> "tab.flanContacts"
                    else -> "tab.flanDiscover"
                }
                cell.addView(art("home_popmenu_ico_$slot", key).apply {
                    if (drawable == null) setImageDrawable(qqFlanBaseIcon(resources, slot))
                }, LinearLayout.LayoutParams(dp(50), dp(50)))
                cell.addView(label(caption, 12f, ink("home_pop_menu_textcolor", 0xff666666.toInt())).apply {
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(dp(50), dp(30)))
            }
            row.addView(View(page.activity), LinearLayout.LayoutParams(0, 1, 1f))
        }
        menuRow(120, 60, 90, listOf("scan" to "扫码", "mod" to "模块", "set" to "设置"))
        menuRow(280, 50, 80, entries)
    }

    private fun contacts() {
        val geometry = homeGeometry()
        page.nativeHome().visibility = View.GONE
        page.root.setBackgroundColor(Color.WHITE)
        page.root.place(label("联系人", 22f, 0xff444444.toInt()), h = dp(50), start = dp(18))
        page.root.place(label("+", 24f, 0xff444444.toInt()).apply { gravity = Gravity.CENTER },
            w = dp(48), h = dp(48), end = dp(12), gravity = Gravity.TOP or Gravity.END)
        val start = geometry.statusBar + dp(50) + when (geometry.module) {
            "hana" -> dp(40)
            "amai" -> dp(55)
            "rrine" -> dp(70)
            "scarlet" -> if (geometry.preset == 1) dp(118) else dp(30) + (width / 2.5f).toInt()
            else -> dp(30)
        }
        val stack = LinearLayout(page.activity).apply {
            tag = "kmeer-contacts-list"
            orientation = LinearLayout.VERTICAL
        }
        page.root.place(stack, top = start + if (geometry.module == "ocha") dp(15) else 0)
        val topInk = ink("lxr_top_item_textcolor", 0xff666666.toInt())
        for ((slot, caption) in listOf("newfriend" to "好友请求", "hidelxr" to "群通知")) {
            val topCard = card("lxr_top_bg_item").apply { tag = "kmeer-contacts-top-card" }
            stack.addView(topCard, LinearLayout.LayoutParams(-1, dp(70)).apply {
                setMargins(dp(15), 0, dp(15), 0)
            })
            topCard.place(art("lxr_top_ico_$slot"), dp(40), dp(40), start = dp(20),
                gravity = Gravity.CENTER_VERTICAL or Gravity.START)
            topCard.place(label(caption, 16f, topInk), start = dp(60), end = dp(65))
            topCard.place(art("lxr_top_ico_right"), dp(40), dp(40), end = dp(20),
                gravity = Gravity.CENTER_VERTICAL or Gravity.END)
        }
        stack.addView(View(page.activity), LinearLayout.LayoutParams(1, dp(15)))
        val pane = FrameLayout(page.activity).apply { tag = "kmeer-contacts-viewport" }
        stack.addView(pane, LinearLayout.LayoutParams(-1, -1).apply { bottomMargin = dp(50) })
        val entries = LinearLayout(page.activity).apply { orientation = LinearLayout.VERTICAL }
        // The 50dp wrapper provides space without an initialized fading mask.
        pane.place(entries, h = -2)

        val rowSlot = when (geometry.module) {
            "rrine" -> "home_item_bg_top"
            "usagi", "ocha", "breeze" -> "home_item_bg_untop"
            else -> null
        }
        val rowInk = ink("lxr_item_textcolor", 0xff444444.toInt())
        val rows = page.contactRows.filter { item ->
            if (page.contactGroups) item.kind == QqContactRowKind.GROUP || item.kind == QqContactRowKind.INACTIVE ||
                item.name.text.toString() == "我的群聊"
            else item.kind == QqContactRowKind.FRIEND || item.name.text.toString() == "我的好友"
        }
        for (item in rows) {
            val row = FrameLayout(page.activity).apply { tag = "kmeer-contact-row" }
            val text = item.name.text.toString()
            when (item.kind) {
                QqContactRowKind.HEADING -> {
                    row.tag = "kmeer-contact-group"
                    entries.addView(row, LinearLayout.LayoutParams(-1, dp(54)))
                    row.place(label(text, 16f, rowInk), start = dp(20 + 32), end = dp(20))
                }
                QqContactRowKind.INACTIVE -> {
                    entries.addView(row, LinearLayout.LayoutParams(-1, dp(56)))
                    row.place(label(text, 17f, 0xfff57882.toInt()).apply { gravity = Gravity.CENTER })
                }
                else -> {
                    entries.addView(row, LinearLayout.LayoutParams(-1, dp(80)))
                    if (rowSlot != null) row.place(card(rowSlot, "kmeer-contact-card"), start = dp(30), end = dp(30))
                    item.avatar?.let { avatar ->
                        (avatar.parent as? ViewGroup)?.removeView(avatar)
                        if (item.kind == QqContactRowKind.FRIEND) {
                            row.place(avatar, dp(40), dp(40), start = dp(15 + 36), top = (20.5f * density).roundToInt())
                        } else {
                            row.place(avatar, dp(40), dp(40), start = dp(15 + 32),
                                gravity = Gravity.START or Gravity.CENTER_VERTICAL)
                        }
                    }
                    if (item.kind == QqContactRowKind.FRIEND) {
                        row.place(label(text, 16f, rowInk), h = dp(24), start = dp(15 + 88), end = dp(30), top = dp(27))
                    } else row.place(label(text, 16f, rowInk), start = dp(15 + 32 + 40 + 12), end = dp(30))
                }
            }
        }
    }

    // C1943 hides the native secondary title and offsets the scrolling history by -50dp.
    private fun forwardHistory() {
        page.root.tree().filterIsInstance<ViewGroup>().filter { it !== page.root }.forEach { it.background = null }
        page.root.tree().firstOrNull { it.isType(QqPages.SECONDARY_NAV) }?.visibility = View.GONE
        page.list?.let { list ->
            val params = list.layoutParams as FrameLayout.LayoutParams
            params.topMargin -= dp(50)
            list.layoutParams = params
            list.setPadding(dp(15), 0, 0, 0)
            list.isVerticalScrollBarEnabled = false
        }
    }

    private fun groupAssistant() {
        val list = page.list ?: return
        page.root.getChildAt(0).visibility = View.GONE
        page.root.setBackgroundColor(Color.WHITE)
        val header = FrameLayout(page.activity).apply { tag = "kmeer-assistant-header" }
        page.root.place(header, h = dp(110))
        val actions = FrameLayout(page.activity)
        header.place(actions, h = dp(100) + statusBar, top = statusBar, start = dp(15), end = dp(15))
        actions.place(art("qzs_top_ico_left", label = "返回"), dp(60), dp(60),
            gravity = Gravity.CENTER_VERTICAL or Gravity.START)
        actions.place(label("群助手", 22f, 0xff666666.toInt()), start = dp(60), end = dp(65))
        actions.place(art("qzs_top_ico_right", label = "折叠"), dp(60), dp(60),
            gravity = Gravity.CENTER_VERTICAL or Gravity.END)
        list.background = null
        list.isVerticalScrollBarEnabled = false
        val geometry = homeGeometry()
        val originalStack = list.getChildAt(0) as LinearLayout
        val rows = (0 until originalStack.childCount).map(originalStack::getChildAt)
        val inset = dp(if (geometry.module == "breeze") 15 else 18)
        rows.forEach { row ->
            val fill = rawDrawable("qzs_item_bg") ?: drawable(model.components.secondary?.itemBackground)
            row.background = fill?.let { InsetCardDrawable(it, Rect(inset, 0, inset, 0)) }
            row.setPadding(inset, 0, inset, 0)
            row.layoutParams = row.layoutParams.apply { height = dp(80) }
            val avatar = (row as ViewGroup).tree().filterIsInstance<ImageView>().firstOrNull()
            if (avatar != null) avatar.layoutParams = FrameLayout.LayoutParams(dp(52), dp(52),
                Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(20) }
            row.tree().filterIsInstance<TextView>().take(2).forEachIndexed { index, text ->
                text.layoutParams = FrameLayout.LayoutParams(-1, dp(28)).apply {
                    marginStart = dp(82)
                    topMargin = dp(if (index == 0) 12 else 40)
                }
                text.textSize = if (index == 0) if (geometry.module == "rrine") 17.5f else 17f else 15f
                if (index == 1 && text.text.toString() == "已收进群助手") text.visibility = View.GONE
            }
        }
        page.root.removeView(list)
        val fade = FadeViewport(page, geometry.fadeTop, geometry.fadeBottom)
        page.root.place(fade, h = if (setting("q_fold") in setOf("false", "0")) -1 else geometry.cutSize * dp(80),
            top = dp(110))
        fade.place(list)
    }

    private fun drawer() {
        val module = model.layout["drawer"]?.kmeerModule ?: homeGeometry().module
        val native = page.root.tree().firstOrNull { it.isType(QqPages.DRAWER) } ?: return
        val representativeAvatar = native.tree().filterIsInstance<ImageView>()
            .firstOrNull { it.contentDescription == "头像" }?.drawable
        page.nativeHome().visibility = View.GONE
        native.visibility = View.GONE
        page.root.setBackgroundColor(Color.WHITE)
        val panel = FrameLayout(page.activity).apply { tag = "kmeer-drawer" }
        page.root.place(panel)

        if (module == "usagi") {
            rabbitDrawer(panel, representativeAvatar)
            return
        }
        if (module == "rrine") {
            lingDrawer(panel, representativeAvatar)
            return
        }
        if (module == "amai") {
            sweetDrawer(panel, representativeAvatar)
            return
        }
        if (module == "ocha") {
            teaDrawer(panel, representativeAvatar, setting("side_layout_mode")?.toIntOrNull()
                ?: model.layout["drawer"]?.preset ?: 0)
            return
        }
        if (module == "breeze") {
            clearSkyDrawer(panel, representativeAvatar, setting("side_layout_mode")?.toIntOrNull()
                ?: model.layout["drawer"]?.preset ?: 0)
            return
        }
        val flower = module == "hana"
        val flan = module == "scarlet"
        val drawerMode = setting("side_layout_mode")?.toIntOrNull() ?: model.layout["drawer"]?.preset ?: 0
        val insetProfile = flower && drawerMode == 1
        val profile = card(if (insetProfile) "side_menu_bg_top" else if (flower) "" else "side_top_bg_card",
            "kmeer-drawer-profile")
        if (insetProfile && (setting("side_menu_bg_top")?.let(::parseColor) != null || profile.background == null)) {
            profile.background = page.rounded(ink("side_menu_bg_top", 0xccfff1eb.toInt()), 30)
        }
        val inset = if (insetProfile) dp(30) else 0
        val profileHeight = if (flan) statusBar + dp(80) else dp(if (flower && drawerMode == 0) 120 else 100)
        val profileGap = if (insetProfile) dp(15) else 0
        val profileTop = statusBar + dp(10)
        val profilePanel = if (flower) card("side_bottom_bg_up").also {
            panel.place(it, h = dp(6) + profileHeight + profileGap + dp(228) + dp(30), gravity = Gravity.BOTTOM)
        } else panel
        val panelTop = if (flower) dp(6) else if (flan) 0 else profileTop
        profilePanel.place(profile, h = profileHeight, start = inset, end = inset, top = panelTop)
        val frameSize = dp(if (flower) 68 else if (flan) 62 else 80)
        val avatarSize = dp(if (flower) 62 else if (flan) 42 else 60)
        val frame = FrameLayout(page.activity).apply {
            place(art(if (flower) "side_bottom_ico_headbg" else "side_top_ico_headbg"))
            place(ImageView(page.activity).apply { setImageDrawable(representativeAvatar) },
                avatarSize, avatarSize, gravity = Gravity.CENTER)
        }
        profile.place(frame, frameSize, frameSize, start = dp(if (flower) 30 else 25),
            top = if (flan) statusBar / 2 else 0, gravity = Gravity.CENTER_VERTICAL or Gravity.START)
        val nickname = label("南星", 20f, ink("side_name_text_color", 0xff444444.toInt()))
        if (flan) profile.place(nickname, h = dp(44), start = dp(97), end = dp(100),
            top = statusBar / 2, gravity = Gravity.CENTER_VERTICAL or Gravity.START)
        else {
            val copy = LinearLayout(page.activity).apply { orientation = LinearLayout.VERTICAL }
            copy.addView(nickname, LinearLayout.LayoutParams(-1, -2))
            copy.addView(label("在线 · 周末在路上", 16f, ink("side_sign_text_color", 0x99444444.toInt())),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            profile.place(copy, h = -2, start = dp(if (flower) 121 else 97), end = dp(40),
                gravity = Gravity.CENTER_VERTICAL)
        }
        val actionsTop = statusBar + if (flower) dp(25) else 0
        val clockDp = if (!flan) 46 else if (drawerMode == 1) 40 else 30
        val clock = art("side_top_ico_clockun", label = "打卡").apply { tag = "kmeer-drawer:checkIn" }
        panel.place(clock, dp(clockDp), dp(clockDp), top = if (flan) statusBar + dp((70 - clockDp) / 2) else actionsTop,
            end = dp(if (flan) 35 else 92), gravity = Gravity.TOP or Gravity.END)
        if (!flan) panel.place(art("side_top_ico_back", label = "返回").apply { tag = "kmeer-drawer:close" },
            dp(46), dp(46), top = actionsTop, end = dp(36), gravity = Gravity.TOP or Gravity.END)
        if (flower && drawerMode != 1) panel.place(art("side_top_ico_lab", label = "实验室").apply {
            tag = "kmeer-drawer:lab"
        }, dp(46), dp(46), top = actionsTop, end = dp(148), gravity = Gravity.TOP or Gravity.END)

        val shortcuts = listOf("qun" to "发起群聊", "qb" to "我的钱包", "wj" to "文件管理", "sc" to "消息收藏")
        val actions = LinearLayout(page.activity).apply { orientation = LinearLayout.VERTICAL }
        profilePanel.place(actions, top = panelTop + profileHeight + if (flower) profileGap else if (flan) 0 else dp(15))
        when {
            flower -> {
                val strip = LinearLayout(page.activity).apply { setPadding(dp(30), 0, dp(30), 0) }
                actions.addView(strip, LinearLayout.LayoutParams(-1, dp(228)))
                val left = LinearLayout(page.activity).apply { orientation = LinearLayout.VERTICAL }
                strip.addView(left, LinearLayout.LayoutParams(0, -1, 8f).apply { rightMargin = dp(15) })
                val groups = listOf(listOf("mod" to "模块", "scan" to "扫码"),
                    listOf("set" to "设置", "help" to "帮助"), shortcuts)
                val palette = listOf(0xccfff1eb.toInt(), 0xccedf2fa.toInt(), 0xccffebf1.toInt())
                groups.forEachIndexed { index, entries ->
                    val slot = "side_menu_bg_$index"
                    val target = if (index == 2) strip else left
                    val group = LinearLayout(page.activity).apply {
                        tag = "kmeer-drawer-group-$index"
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(0, dp(18), 0, dp(18))
                        background = setting(slot)?.let(::parseColor)?.let { page.rounded(it, 30) }
                            ?: rawDrawable(slot) ?: page.rounded(palette[index], 30)
                    }
                    target.addView(group, if (index == 2) LinearLayout.LayoutParams(0, -1, 11f)
                        else LinearLayout.LayoutParams(-1, 0, 1f).apply {
                            if (index == 0) bottomMargin = dp(15)
                        })
                    entries.forEach { (slot, caption) ->
                        group.addView(drawerAction(slot, caption, compact = true).apply {
                            tag = "kmeer-drawer:${drawerRole(slot)}"
                        }, LinearLayout.LayoutParams(-2, 0, 1f))
                    }
                }
            }
            flan -> {
                flanDrawerCards(actions, drawerMode)
                val footer = LinearLayout(page.activity).apply { tag = "kmeer-drawer-footer" }
                panel.place(footer, h = dp(66), start = dp(20), end = dp(20), bottom = dp(25), gravity = Gravity.BOTTOM)
                listOf("set" to "设置", "help" to "帮助").forEach { (slot, title) ->
                    val item = LinearLayout(page.activity).apply {
                        tag = "kmeer-drawer:${drawerRole(slot)}"
                        gravity = Gravity.CENTER_VERTICAL
                        background = rawDrawable("side_bottom_bg_menu")
                        setPadding(dp(28), 0, dp(28), 0)
                        addView(art("side_bottom_ico_$slot"), LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                            rightMargin = dp(10)
                        })
                        addView(label(title, 18f, ink("side_menu_text_color", 0xff444444.toInt())))
                    }
                    footer.addView(item, LinearLayout.LayoutParams(-2, -1))
                }
            }
            else -> (listOf("scan" to "扫码") + shortcuts).forEach { (slot, caption) ->
                actions.addView(drawerAction(slot, caption, compact = false),
                    LinearLayout.LayoutParams(-1, dp(72)))
            }
        }
    }

    private fun rabbitDrawer(panel: FrameLayout, avatar: Drawable?) {
        val text = ink("side_menu_text_color", 0xff444444.toInt())
        val header = card("side_top_bg_card", "kmeer-drawer-profile")
        panel.place(header, h = dp(100), start = dp(15), end = dp(15), top = statusBar + dp(15))
        header.place(ImageView(page.activity).apply {
            setImageDrawable(avatar)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }, dp(42), dp(42), start = dp(30), gravity = Gravity.START or Gravity.CENTER_VERTICAL)
        header.place(label("南星", 20f, ink("side_name_text_color", 0xff666666.toInt())),
            h = dp(44), start = dp(92), end = dp(115), gravity = Gravity.CENTER_VERTICAL)
        panel.place(art("side_top_ico_clockun").apply { tag = "kmeer-drawer:checkIn" }, dp(30), dp(30),
            end = dp(90), top = statusBar + dp(50), gravity = Gravity.TOP or Gravity.END)
        panel.place(art("side_top_ico_set").apply { tag = "kmeer-drawer:settings" }, dp(30), dp(30),
            end = dp(45), top = statusBar + dp(50), gravity = Gravity.TOP or Gravity.END)
        val trio = LinearLayout(page.activity).apply {
            tag = "kmeer-drawer-group-0"
            gravity = Gravity.CENTER_VERTICAL
            background = rawDrawable("side_bottom_bg_up")
            setPadding(dp(20), 0, dp(20), 0)
        }
        panel.place(trio, h = dp(120), start = dp(15), end = dp(15), bottom = dp(115), gravity = Gravity.BOTTOM)
        listOf("qb" to "钱包", "wj" to "文件", "sc" to "收藏").forEach { (slot, caption) ->
            val icon = LinearLayout(page.activity).apply {
                tag = "kmeer-drawer:${drawerRole(slot)}"
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(art("side_bottom_ico_$slot"), LinearLayout.LayoutParams(dp(40), dp(40)))
                addView(label(caption, 16f, text).apply { setPadding(0, dp(5), 0, 0) }, LinearLayout.LayoutParams(-2, -2))
            }
            trio.addView(icon, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val footer = LinearLayout(page.activity).apply { tag = "kmeer-drawer-footer" }
        panel.place(footer, h = dp(100), start = dp(15), end = dp(15), bottom = dp(15), gravity = Gravity.BOTTOM)
        listOf(Triple("mod", "Mod", "模块管理"), Triple("scan", "Scan", "扫一扫")).forEachIndexed { index, (slot, title, caption) ->
            val tile = LinearLayout(page.activity).apply {
                tag = "kmeer-drawer:${drawerRole(slot)}"
                gravity = Gravity.CENTER_VERTICAL
                background = rawDrawable(if (index == 0) "side_bottom_bg_downleft" else "side_bottom_bg_downright")
                setPadding(dp(30), 0, 0, 0)
                addView(art("side_bottom_ico_$slot"), LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(10) })
                val copy = LinearLayout(page.activity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(title, 16f, text))
                    addView(label(caption, 15f, text).apply { setPadding(0, dp(2), 0, dp(3)) })
                }
                addView(copy)
            }
            footer.addView(tile, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun lingDrawer(panel: FrameLayout, avatar: Drawable?) {
        val lowerImage = art("side_main_bg_2").apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        panel.place(lowerImage, top = statusBar + dp(390))
        val upper = card("side_top_bg_card", "kmeer-drawer-illustration")
        panel.place(upper, h = statusBar + dp(315))
        upper.place(art("side_slide_control_ico").apply { tag = "kmeer-drawer:expand" },
            dp(180), dp(45), bottom = dp(5), gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        val profile = FrameLayout(page.activity).apply { tag = "kmeer-drawer-profile" }
        panel.place(profile, h = dp(90), top = statusBar + dp(10))
        val head = FrameLayout(page.activity)
        head.place(art("side_top_ico_headbg"))
        head.place(ImageView(page.activity).apply { setImageDrawable(avatar) }, dp(70), dp(70), gravity = Gravity.CENTER)
        head.place(art("side_head_fg"))
        profile.place(head, dp(90), dp(90), start = dp(20), gravity = Gravity.START or Gravity.CENTER_VERTICAL)
        profile.place(label("南星", 26f, ink("side_name_text_color", 0xff666666.toInt())), h = dp(44), start = dp(130),
            end = dp(75), gravity = Gravity.CENTER_VERTICAL)
        panel.place(art("side_top_ico_clockun").apply { tag = "kmeer-drawer:checkIn" }, dp(50), dp(50),
            top = statusBar + (12.5f * density).toInt(), end = dp(20), gravity = Gravity.TOP or Gravity.END)
        val row = LinearLayout(page.activity)
        panel.place(row, h = dp(165), start = dp(15), end = dp(15), top = statusBar + dp(105))
        listOf(Triple("mod", "模块管理", "璃音已启用"), Triple("set", "功能设置", "调整与帮助"))
            .forEachIndexed { index, (slot, title, caption) ->
                val tile = card("side_card_bg_${index + 1}", "kmeer-drawer:${drawerRole(slot)}")
                tile.place(label(title, 22f, ink("side_menu_text_color", 0xff444444.toInt())), w = -2, h = -2,
                    start = dp(37), top = dp(32))
                if (caption.isNotEmpty()) tile.place(label(caption, 14f, ink("side_menu_text_color", 0xff444444.toInt())),
                    w = -2, h = -2, start = dp(38), top = dp(66))
                tile.place(art("side_top_ico_$slot"), dp(90), dp(90), end = dp(15), bottom = dp(15),
                    gravity = Gravity.END or Gravity.BOTTOM)
                row.addView(tile, LinearLayout.LayoutParams(0, -1, 1f))
            }
    }

    private fun sweetDrawer(panel: FrameLayout, avatar: Drawable?) {
        panel.place(card("side_bar_fg_right"), start = dp(126))
        panel.place(card("side_bar_fg_left"), w = dp(126))
        val rail = LinearLayout(page.activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        panel.place(rail, w = dp(126))
        rail.addView(View(page.activity), LinearLayout.LayoutParams(1, dp(60)))
        val head = FrameLayout(page.activity)
        head.place(art("side_top_ico_headbg", "drawer.avatarFrame"))
        head.place(ImageView(page.activity).apply { setImageDrawable(avatar) }, dp(70), dp(70), gravity = Gravity.CENTER)
        rail.addView(head, LinearLayout.LayoutParams(dp(77), dp(77)))
        rail.addView(View(page.activity), LinearLayout.LayoutParams(1, dp(14)))
        rail.addView(FrameLayout(page.activity).apply {
            tag = "kmeer-drawer:lab"
            place(art("side_top_ico_lab"), dp(46), dp(46), gravity = Gravity.CENTER)
        }, LinearLayout.LayoutParams(-1, dp(46)))
        rail.addView(View(page.activity), LinearLayout.LayoutParams(1, dp(12)))
        rail.addView(FrameLayout(page.activity).apply {
            tag = "kmeer-drawer:checkIn"
            place(art("side_top_ico_clockun"), dp(46), dp(46), gravity = Gravity.CENTER)
        }, LinearLayout.LayoutParams(-1, dp(46)))
        rail.addView(View(page.activity), LinearLayout.LayoutParams(1, 0, 1f))
        val sections = LinearLayout(page.activity).apply {
            tag = "kmeer-drawer-group-0"
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        rail.addView(sections, LinearLayout.LayoutParams(-1, -2))
        listOf(listOf("mod" to "模块", "scan" to "扫码"),
            listOf("qun" to "建群", "qb" to "钱包", "wj" to "文件", "sc" to "收藏"),
            listOf("set" to "设置", "help" to "帮助")).forEachIndexed { index, entries ->
            if (index > 0) sections.addView(View(page.activity), LinearLayout.LayoutParams(1, dp(16)))
            entries.forEach { (slot, caption) ->
                sections.addView(sideListItem(slot, caption, 10), LinearLayout.LayoutParams(-2, dp(44)))
            }
        }
        rail.addView(View(page.activity), LinearLayout.LayoutParams(1, dp(66)))
        val header = FrameLayout(page.activity).apply { tag = "kmeer-drawer-profile" }
        panel.place(header, h = dp(137), start = dp(126))
        val paper = card("side_name_bg")
        header.place(paper, start = dp(25), end = dp(25), top = dp(67))
        val copy = LinearLayout(page.activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(label("南星", 18f, ink("side_name_text_color", 0xff444444.toInt())), LinearLayout.LayoutParams(-2, -2))
            addView(label("在线 · 周末在路上", 14f, ink("side_sign_text_color", 0x99444444.toInt())),
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
        }
        paper.place(copy, h = -2, start = dp(16), end = dp(16), gravity = Gravity.CENTER)
    }

    private fun sideListItem(slot: String, caption: String, gap: Int) = LinearLayout(page.activity).apply {
        tag = "kmeer-drawer:${drawerRole(slot)}"
        gravity = Gravity.CENTER_VERTICAL
        addView(art("side_bottom_ico_$slot"), LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(gap) })
        addView(label(caption, 16f, ink("side_menu_text_color", 0xff444444.toInt())), LinearLayout.LayoutParams(-2, -2))
    }

    private fun teaDrawer(panel: FrameLayout, avatar: Drawable?, mode: Int) {
        val header = card("side_bar_bg_top", "kmeer-drawer-profile")
        panel.place(header, h = statusBar + dp(230))
        val face = FrameLayout(page.activity)
        face.place(art("side_top_ico_headbg"))
        face.place(ImageView(page.activity).apply { setImageDrawable(avatar) }, dp(62), dp(62), gravity = Gravity.CENTER)
        header.place(face, dp(68), dp(68), start = dp(35), top = statusBar + dp(15))
        header.place(art("side_top_ico_lab").apply { tag = "kmeer-drawer:lab" }, dp(46), dp(46),
            start = dp(113), top = statusBar + dp(26))
        header.place(art("side_top_ico_clockun").apply { tag = "kmeer-drawer:checkIn" }, dp(46), dp(46),
            start = dp(169), top = statusBar + dp(26))
        header.place(art("side_top_ico_back").apply { tag = "kmeer-drawer:close" }, dp(46), dp(46),
            end = dp(35), top = statusBar + dp(26), gravity = Gravity.TOP or Gravity.END)
        val copy = LinearLayout(page.activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("南星", 20f, ink("side_name_text_color", 0xff444444.toInt())))
            addView(label("在线 · 周末在路上", 16f, ink("side_sign_text_color", 0x99444444.toInt())),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        header.place(copy, h = -2, start = dp(38), end = dp(85), top = statusBar + dp(108))
        val grid = FrameLayout(page.activity)
        if (mode == 0) panel.place(grid, start = -dp(35), top = statusBar + dp(205), bottom = -dp(25))
        else panel.place(grid, top = statusBar + dp(230))
        val menu = listOf(listOf("qun" to "发起群聊", "mod" to "模块管理", "scan" to "扫二维码"),
            listOf("qb" to "我的钱包", "wj" to "文件管理", "sc" to "消息收藏"),
            listOf("set" to "设置", "help" to "帮助"))
        val boxes = if (mode == 1) listOf(listOf(1, 5, 6, 17, 8, 0), listOf(6, 5, 1, 17, 8, 0), listOf(1, 0, 0, 1, 0, 0))
            else listOf(listOf(0, 8, 7, 1, 5, 7), listOf(11, 15, 1, 14, 14, 8), listOf(3, 6, 10, 10, 3, 0))
        for ((index, items) in menu.withIndex()) {
            if (boxes[index][1] == 0) continue
            val tile = card("side_bar_card_${index + 1}", "kmeer-drawer-group-$index")
            val rows = LinearLayout(page.activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            for ((slot, caption) in items) rows.addView(sideListItem(slot, caption, 8), LinearLayout.LayoutParams(-2, 0, 1f))
            tile.place(referenceWeighted(rows, false, listOf(1, if (index == 2) 2 else 3, 1)))
            val box = boxes[index]
            grid.place(referenceWeighted(referenceWeighted(tile, false, box.drop(3)), true, box.take(3)))
        }
    }

    private fun referenceWeighted(child: View, horizontal: Boolean, weights: List<Int>) =
        LinearLayout(page.activity).apply {
            orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            weights.forEachIndexed { index, weight ->
                if (weight > 0) addView(if (index == 1) child else View(page.activity),
                    LinearLayout.LayoutParams(if (horizontal) 0 else -1, if (horizontal) -1 else 0, weight.toFloat()))
            }
        }

    private fun clearSkyDrawer(panel: FrameLayout, avatar: Drawable?, mode: Int) {
        val boxed = mode == 1
        val profileHeight = if (boxed) 110 else 90
        val head = card(if (boxed) "side_menu_bg_top" else "", "kmeer-drawer-profile")
        val margin = (width / 20.5).toInt()
        if (boxed && head.background == null) head.background = page.rounded(0xccffffff.toInt(), 30)
        panel.place(head, h = dp(profileHeight), start = if (boxed) margin else (width / 14.4).toInt(),
            end = if (boxed) margin else width / 18, top = statusBar + dp(10))
        val frame = FrameLayout(page.activity)
        frame.place(art("side_top_ico_headbg"))
        val avatarSize = if (boxed) 60 else 70
        frame.place(ImageView(page.activity).apply { setImageDrawable(avatar) }, dp(avatarSize), dp(avatarSize),
            gravity = Gravity.CENTER)
        val plateSize = if (boxed) 77 else 90
        head.place(frame, dp(plateSize), dp(plateSize), end = dp(if (boxed) 20 else 0),
            gravity = Gravity.CENTER_VERTICAL or Gravity.END)
        val name = LinearLayout(page.activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("南星", if (boxed) 24f else 26f, ink("side_name_text_color", 0xff444444.toInt())))
            addView(label("在线 · 周末在路上", 18f, ink("side_sign_text_color", 0x99444444.toInt())),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (boxed) 6 else 8) })
        }
        head.place(name, h = -2, start = dp(if (boxed) 33 else 3), end = dp(plateSize + 28), gravity = Gravity.CENTER_VERTICAL)
        val content = LinearLayout(page.activity).apply { orientation = LinearLayout.VERTICAL }
        panel.place(android.widget.ScrollView(page.activity).apply {
            isVerticalScrollBarEnabled = false
            addView(content, FrameLayout.LayoutParams(-1, -2))
        }, top = statusBar + dp(profileHeight + 10))
        val header = LinearLayout(page.activity).apply { gravity = Gravity.CENTER_VERTICAL }
        content.addView(header, LinearLayout.LayoutParams(-1, width + width / 9))
        val rail = LinearLayout(page.activity).apply { orientation = LinearLayout.VERTICAL }
        header.addView(rail, LinearLayout.LayoutParams((width / 4.5).toInt(), -2).apply { leftMargin = margin })
        listOf("clock", "lab", "mod", "scan", "set").forEach { slot ->
            val holder = card("side_top_bg_$slot", "kmeer-drawer:${if (slot == "clock") "checkIn" else drawerRole(slot)}")
            holder.place(art("side_top_ico_${if (slot == "clock") "clockun" else slot}"), width / 6, width / 6,
                gravity = Gravity.CENTER)
            rail.addView(holder, LinearLayout.LayoutParams(-1, (width / 4.8).toInt()))
        }
        val right = FrameLayout(page.activity)
        header.addView(right, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = margin })
        val hero = card("side_top_card_bg1", "kmeer-drawer-illustration")
        right.place(hero, top = width / 36, bottom = width / 36)
        val caption = label(setting("side_top_card_text1") ?: "蓝髪ロング女の子~", 16f, Color.WHITE).apply {
            background = page.rounded(0x60000000, 17)
            setPadding(dp(15), 0, dp(15), 0)
        }
        hero.place(caption, h = dp(34), start = dp(30), end = dp(69), bottom = dp(30), gravity = Gravity.BOTTOM)
        hero.place(art("side_top_re_ico").apply { tag = "kmeer-drawer:refresh" }, dp(34), dp(34),
            end = dp(30), bottom = dp(30), gravity = Gravity.BOTTOM or Gravity.END)
        content.addView(label(setting("side_more_menu_text") ?: "其他功能", 20f, ink("side_menu_text_color", 0xff444444.toInt())),
            LinearLayout.LayoutParams(-2, -2).apply { setMargins((width / 14.4).toInt(), dp(16), 0, dp(9)) })
        listOf("qb" to "我的钱包", "wj" to "文件管理", "sc" to "收藏内容", "help" to "查看帮助", "qun" to "新建群聊")
            .forEach { (slot, captionText) ->
                val row = drawerAction(slot, captionText, compact = false).apply { tag = "kmeer-drawer:${drawerRole(slot)}" }
                content.addView(row, LinearLayout.LayoutParams(-1, dp(88)).apply {
                    if (boxed) setMargins(width / 20, 0, width / 20, 0)
                })
            }
    }

    private fun settings() {
        val portrait = page.root.tree().filterIsInstance<ImageView>().firstOrNull {
            it.contentDescription == "头像"
        }?.drawable
        page.root.removeAllViews()
        page.root.setBackgroundColor(Color.WHITE)
        val header = FrameLayout(page.activity)
        page.root.place(header, h = dp(80), start = dp(15), end = dp(15), top = statusBar)
        header.place(art("setting_top_ico_left", label = "返回"), dp(30), dp(30), start = dp(15), top = dp(12))
        header.place(label("设置", 20f, 0xff666666.toInt()), h = dp(40), start = dp(47), end = dp(80), top = dp(7))
        header.place(label("KMEER SETTING", 16f, 0xff666666.toInt()), h = dp(28), start = dp(17), end = dp(80), top = dp(47))
        val plate = FrameLayout(page.activity).apply {
            tag = "kmeer-settings-avatar"
            place(art("setting_top_ico_headbg"))
            place(ImageView(page.activity).apply { setImageDrawable(portrait) }, dp(50), dp(50), gravity = Gravity.CENTER)
        }
        header.place(plate, dp(70), dp(70), gravity = Gravity.CENTER_VERTICAL or Gravity.END)
    }

    private fun flanDrawerCards(actions: LinearLayout, drawerMode: Int) {
        val items = listOf(
            Triple("qb", "Wallet", "我的钱包"), Triple("wj", "Files", "文件管理"),
            Triple("qun", "Create", "发起群聊"), Triple("sc", "Collect", "消息收藏"),
            Triple("mod", "Mod", "模块管理"), Triple("scan", "Scan", "扫二维码"),
        )
        val color = ink("side_menu_text_color", 0xff444444.toInt())
        items.chunked(2).forEachIndexed { index, entries ->
            if (drawerMode == 0 && index != 1) {
                actions.addView(label(if (index == 0) "Account" else "Auxfun", 24f, color),
                    LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(30), dp(20), 0, dp(10)) })
            }
            val row = LinearLayout(page.activity)
            actions.addView(row, LinearLayout.LayoutParams(-1, dp(104)).apply { setMargins(dp(20), 0, dp(20), 0) })
            entries.forEach { (slot, title, caption) ->
                val card = LinearLayout(page.activity).apply {
                    tag = "kmeer-flan-drawer-card"
                    gravity = Gravity.CENTER_VERTICAL
                    background = rawDrawable("side_center_bg_menu")
                    setPadding(0, 0, 0, 0)
                }
                row.addView(card, LinearLayout.LayoutParams(0, -1, 1f))
                card.addView(View(page.activity), LinearLayout.LayoutParams(0, 1, 6f))
                card.addView(art("side_bottom_ico_$slot"), LinearLayout.LayoutParams(dp(44), dp(44)))
                card.addView(View(page.activity), LinearLayout.LayoutParams(0, 1, 3f))
                val text = LinearLayout(page.activity).apply { orientation = LinearLayout.VERTICAL }
                card.addView(text, LinearLayout.LayoutParams(-2, -2))
                text.addView(label(title, 16f, color), LinearLayout.LayoutParams(-2, -2))
                text.addView(View(page.activity), LinearLayout.LayoutParams(1, dp(2)))
                text.addView(label(caption, 15f, color).apply {
                    setPadding(0, dp(2), 0, dp(3))
                    alpha = 0.7f
                },
                    LinearLayout.LayoutParams(-2, -2))
                card.addView(View(page.activity), LinearLayout.LayoutParams(0, 1, 7f))
                card.contentDescription = "kmeer-drawer:${drawerRole(slot)}"
            }
        }
    }

    private fun drawerRole(slot: String) = when (slot) {
        "qun" -> "groups"
        "qb" -> "wallet"
        "wj" -> "files"
        "sc" -> "favorites"
        "set" -> "settings"
        else -> slot
    }

    private fun drawerAction(slot: String, caption: String, compact: Boolean): FrameLayout =
        FrameLayout(page.activity).apply {
            val textColor = ink("side_menu_text_color", 0xff444444.toInt())
            if (compact) {
                val line = LinearLayout(page.activity).apply { gravity = Gravity.CENTER_VERTICAL }
                place(line)
                line.addView(art("side_bottom_ico_$slot"),
                    LinearLayout.LayoutParams(dp(24), dp(24)).apply { setMargins(dp(5), 0, dp(11), 0) })
                line.addView(label(caption, 16f, textColor).apply { setPadding(dp(3), 0, dp(5), 0) },
                    LinearLayout.LayoutParams(-2, -1))
            } else {
                background = rawDrawable("side_bottom_bg_$slot")
                place(art("side_bottom_ico_$slot"), dp(46), dp(46), start = dp(38),
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START)
                place(label(caption, 20f, textColor), start = dp(99), end = dp(81))
                place(art("side_bottom_ico_${slot}r"), dp(48), dp(48), end = dp(28),
                    gravity = Gravity.CENTER_VERTICAL or Gravity.END)
            }
        }

    private fun parseColor(value: String) = runCatching { android.graphics.Color.parseColor(value) }.getOrNull()

    private fun chat() {
        page.chatRoot?.tree()?.filterIsInstance<ViewGroup>()?.filter {
            it === page.chatRoot || it.javaClass.name == "androidx.recyclerview.widget.RecyclerView"
        }?.forEach { it.background = null }
        val module = model.layout["chat"]?.kmeerModule ?: model.layout["main"]?.kmeerModule
        val titleGroup = page.title?.parent as? ViewGroup
        titleGroup?.background = when (module) {
            "usagi", "scarlet", "rrine" -> rawDrawable("chat_titlebar_bg")
            "breeze" -> rawDrawable("chat_title0_bg")
            else -> null
        }
        titleGroup?.tree()?.filterIsInstance<ImageView>()?.forEach { control ->
            val key = when (control.contentDescription) {
                "返回" -> "chat_titlebar_ico_back"
                "聊天设置" -> "chat_titlebar_ico_menu"
                else -> return@forEach
            }
            rawDrawable(key)?.let { control.setImageDrawable(it) }
        }
        page.title?.setTextColor(original?.setting("chat_title_text_color")?.let(::parseColor) ?: 0xff666666.toInt())
        page.todo?.let { todo ->
            val edges = when (module) {
                "hana" -> listOf(15, 15)
                "amai" -> listOf(15, 80)
                "ocha" -> listOf(20, 10)
                "scarlet" -> listOf(15, 18)
                "breeze" -> listOf(20, 15)
                "rrine" -> listOf(10, 85)
                else -> listOf(15, 12)
            }
            todo.setPadding(page.dp(edges[0]), page.dp(edges[1]), page.dp(edges[0]), 0)
        }
        val input = model.components.inputBar
        page.composer?.background = drawable(input?.background)
        val editor = page.editor
        if (editor != null) {
            val default = when (module) {
                "scarlet", "rrine" -> 0
                "breeze" -> 0xfff4f4f4.toInt()
                "ocha" -> 0xefffffff.toInt()
                else -> 0xeffff1ed.toInt()
            }
            val field = original?.setting("chat_edit_bg")?.let(::parseColor)
                ?.let { drawable(Background.Color(io.github.kazewwk.kmeext.theme.model.ThemeColor(it)), 20f) }
                ?: rawDrawable("chat_edit_bg") ?: if (original == null) {
                    drawable(model.components.inputField?.background ?: input?.fieldBackground, 20f)
                } else null
            val editBackground = field ?: drawable(Background.Color(io.github.kazewwk.kmeext.theme.model.ThemeColor(default)), 20f)
            if (editBackground != null && module in setOf("hana", "amai")) {
                page.composer?.apply {
                    background = InsetDrawable(editBackground, page.dp(16), page.dp(7), page.dp(16), page.dp(6))
                    setPadding(0, 0, 0, 0)
                }
                editor.background = null
            } else {
                editor.background = editBackground
            }
            val side = page.dp(if (module == "rrine") 12 else 16)
            editor.setPadding(side, page.dp(6), side, page.dp(6))
            editor.setTextColor(original?.setting("chat_edit_text_color")?.let(::parseColor) ?: 0xff444444.toInt())
            editor.setHintTextColor(original?.setting("chat_edit_hint_text_color")?.let(::parseColor) ?: 0x88444444.toInt())
            original?.setting("chat_edit_hint_text")?.let { editor.hint = it }
        }
        page.shortcuts?.background = rawDrawable("chat_input_ico_menu_bg")
            ?: drawable(input?.buttonsBackground ?: input?.background)
        val key = listOf("voice" to "menuyy", "album" to "menuxc", "camera" to "menuxj",
            "redPacket" to "menuhb", "emoji" to "menubq", "more" to "menugd")
        page.shortcuts?.tree()?.filterIsInstance<ImageView>()?.zip(key.asSequence())?.forEach { (image, slot) ->
            (rawDrawable("chat_input_ico_${slot.second}") ?: icon("input.${slot.first}", VisualState.NORMAL))?.let {
                image.setImageDrawable(it)
                image.scaleType = ImageView.ScaleType.FIT_CENTER
            }
        }
        page.send?.let { send ->
            (rawDrawable(if (send.isEnabled) "chat_input_ico_send" else "chat_input_ico_sendun")
                ?: icon("input.send", if (send.isEnabled) VisualState.NORMAL else VisualState.DISABLED))?.let {
                send.background = QqGlyphDrawable(it, 0, square = model.layout["main"]?.kmeerModule == "hana")
                send.setTextColor(android.graphics.Color.TRANSPARENT)
            }
        }
        val pair = original?.let { it.hasSampleBubble("bubble") && it.hasSampleBubble("bubble_my") } == true
        val scale = when (page.activity.resources.displayMetrics.widthPixels) {
            in 720..800 -> .5f
            in 1440..2400 -> 1f
            else -> .75f
        }
        val autoPatch = original?.setting("auto_9_patch")?.let { it.isNotEmpty() && it != "0" } == true
        for (row in page.messages) {
            if (if (row.self) lab.chat?.hideSelfAvatar == true else lab.chat?.hidePeerAvatar == true) {
                row.avatarSlot?.apply {
                    alpha = 0f
                    visibility = View.GONE
                }
            }
            if (row.member || !row.nativeSkin) continue
            val spec = if (row.self) model.components.bubble?.self else model.components.bubble?.peer
            val keyName = if (row.self) "bubble_my" else "bubble"
            val color = original?.setting(keyName)?.takeIf { pair }?.let { runCatching { Color.parseColor(it) }.getOrNull() }
            val image = if (autoPatch) original?.image(keyName, preferred = "qhd", baseOnly = !pair)
                else original?.image(keyName, baseOnly = !pair)
            val artwork = if (color != null) referenceSolid(color)
                else image?.let {
                    NinePatchFactory.createKmeer(it, if (autoPatch) scale else 1f, inspect = { bitmap, guides ->
                        if (row.self in trimmedBubbleSides) imageEnvelope(bitmap, guides) else null
                    })
                }
                    ?: referenceSolid(if (module == "ocha") 0xefffffff.toInt() else 0xe6ffebeb.toInt())
            val margin = lab.bubbleMargin
            fun edge(labValue: Int?, edge: String) = (labValue ?: original?.setting("bubble_margin_$edge")
                ?.toIntOrNull()?.takeIf { it in -5..5 } ?: 3).coerceIn(-5, 5)
            val bounds = Rect(edge(margin?.left, "left"), edge(margin?.top, "top"),
                edge(margin?.right, "right"), edge(margin?.bottom, "bottom"))
            val bubble = row.bubble
            val horizontal = if (row.self) bubble.paddingLeft else bubble.paddingRight
            val top = bubble.paddingTop
            val bottom = bubble.paddingBottom
            bubble.background = ReferenceBubble(artwork, bounds)
            bubble.setPadding(horizontal, top, horizontal, bottom)
            val fallback = when (module) {
                "scarlet" -> Color.WHITE
                "breeze", "rrine" -> 0xe6444444.toInt()
                else -> 0xe6666666.toInt()
            }
            row.text.setTextColor(spec?.textColor?.normal?.argb ?: fallback)
        }
        page.chatViewport?.let { list ->
            val scale = (lab.topScale ?: KmeerLab.DEFAULT_TOP_SCALE) / 100f
            val status = if (android.os.Build.VERSION.SDK_INT >= 30) {
                page.activity.window.decorView.rootWindowInsets
                    ?.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars())?.top ?: 0
            } else 0
            val configured = original?.setting("chat_top_height")?.toIntOrNull()
            val target = when (module) {
                "hana" -> page.dp(70 + ((configured ?: 160) * scale).toInt()) + status
                "amai" -> page.dp(((configured ?: 190) * scale).toInt()) + status
                "breeze" -> page.dp(61 + ((configured ?: 0) * scale).toInt()) + status
                "rrine" -> page.dp(((configured ?: 140) * scale).toInt()) + status
                "usagi" -> page.dp(70) + status
                "ocha" -> page.dp(60) + status
                "scarlet" -> page.dp(53) + status
                else -> 0
            }
            val contentY = IntArray(2).also(page.activity.findViewById<View>(android.R.id.content)::getLocationInWindow)[1]
            val decorY = IntArray(2).also(page.activity.window.decorView::getLocationInWindow)[1]
            val nativeNoticeEdge = page.todo?.let { todo ->
                page.dp(60 + 23) + todo.paddingTop + todo.paddingBottom + contentY - decorY
            } ?: 0
            val gap = (maxOf(target, nativeNoticeEdge) - page.dp(60) - (contentY - decorY)).coerceAtLeast(0)
            list.setPadding(list.paddingLeft, list.paddingTop + page.dp(20) + gap,
                list.paddingRight, list.paddingBottom + page.dp(10))
            list.clipToPadding = false
            (list as? androidx.recyclerview.widget.RecyclerView)?.let { viewport ->
                val top = lab.fade?.chatTop ?: original?.setting("fad_chat_top")?.toIntOrNull() ?: 160
                val bottom = lab.fade?.chatBottom ?: original?.setting("fad_chat_bottom")?.toIntOrNull() ?: 120
                viewport.drawThroughHost = { canvas, draw -> drawChatFade(canvas, viewport, top, bottom, draw) }
            }
        }
        page.systemTip?.let { label ->
            val ink = original?.setting("nick_text_color")?.let {
                runCatching { Color.parseColor(it) }.getOrNull()
            } ?: 0xe6666666.toInt()
            label.setTextColor(ink)
            val params = label.layoutParams as? ViewGroup.MarginLayoutParams
            if (params != null) {
                params.leftMargin += page.dp(20)
                params.rightMargin += page.dp(20)
                label.layoutParams = params
            }
        }
        page.editor?.let { editor ->
            editor.hint = lab.chat?.inputHint?.takeIf(String::isNotEmpty)
                ?: original?.setting("chat_edit_hint_text") ?: "请输入消息内容…"
            editor.setTextColor(original?.setting("chat_edit_text_color")?.let {
                runCatching { Color.parseColor(it) }.getOrNull()
            } ?: 0xff444444.toInt())
            editor.setHintTextColor(original?.setting("chat_edit_hint_text_color")?.let {
                runCatching { Color.parseColor(it) }.getOrNull()
            } ?: 0x88444444.toInt())
            editor.highlightColor = 0x66f57882
            if (editor.text.toString().startsWith('@')) {
                val accent = original?.setting("chat_edit_at_text_color")?.let { runCatching { Color.parseColor(it) }.getOrNull() }
                    ?: kmeerMentionAccent(0xff1561af.toInt())
                editor.text?.setSpan(android.text.style.ForegroundColorSpan(accent), 0, editor.text.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        if (lab.display?.cameraEntry == false) page.shortcuts?.tree()?.firstOrNull {
            it.contentDescription == "拍摄"
        }?.let { (it.parent as? View)?.visibility = View.INVISIBLE }
    }

    private fun drawChatFade(canvas: Canvas, viewport: View, top: Int, bottom: Int, draw: () -> Unit) {
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        if (width <= 0f || height <= 0f) {
            draw()
            return
        }
        val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        val layer = canvas.saveLayer(0f, 0f, width, height, null)
        draw()
        if (top > 0) {
            mask.shader = LinearGradient(0f, 0f, 0f, top.toFloat(), Color.TRANSPARENT, Color.WHITE, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width, height, mask)
        }
        if (bottom > 0) {
            mask.shader = LinearGradient(0f, height - bottom, 0f, height, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width, height, mask)
        }
        canvas.restoreToCount(layer)
    }

    private fun imageEnvelope(image: Bitmap, guides: NinePatchGuides): Rect? {
        val visible = Rect(guides.xDivs.first(), guides.yDivs.first(), guides.xDivs.last(), guides.yDivs.last())
        for (y in 0 until image.height) for (x in 0 until image.width) {
            if (Color.alpha(image.getPixel(x, y)) > 0) visible.union(x, y, x + 1, y + 1)
        }
        return visible.takeUnless { it == Rect(0, 0, image.width, image.height) }
    }

    private fun referenceSolid(color: Int): Drawable {
        val size = (30f * density).toInt()
        val padding = (7f * density).toInt()
        val radius = (10f * density).toInt().toFloat()
        val edge = size + padding * 2
        val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(padding.toFloat(), padding.toFloat())
        val last = size.toFloat()
        val path = android.graphics.Path().apply {
            moveTo(radius, 0f)
            lineTo(last - radius, 0f)
            quadTo(last, 0f, last, radius)
            lineTo(last, last - radius)
            quadTo(last, last, last - radius, last)
            lineTo(radius, last)
            quadTo(0f, last, 0f, last - radius)
            lineTo(0f, radius)
            quadTo(0f, 0f, radius, 0f)
            close()
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        val start = (edge - 10) / 2
        val divisions = intArrayOf(start, start + 10)
        val chunk = NinePatchFactory.buildChunk(edge, edge, NinePatchGuides(divisions, divisions, Rect()))
        return android.graphics.drawable.NinePatchDrawable(null, bitmap, chunk, Rect(), null)
    }

    private inner class ReferenceBubble(private val art: Drawable, private val margins: Rect) : Drawable() {
        override fun draw(canvas: Canvas) {
            fun dp(value: Float) = (value * density).toInt()
            art.setBounds(bounds.left + dp(margins.left.toFloat()) - dp(.5f),
                bounds.top + dp(margins.top.toFloat()) + dp(1.6f),
                bounds.right - dp(margins.right.toFloat()) + dp(.5f),
                bounds.bottom - dp(margins.bottom.toFloat()) - dp(1.6f))
            art.draw(canvas)
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Translucent drawable")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun chatCards() {
        val module = model.layout["chat"]?.kmeerModule ?: model.layout["main"]?.kmeerModule
        val keys = if (module == "ocha") listOf("chat_card_bg", "chat_main_fg_1") else listOf("chat_card_bg", "chat_card_fg")
        for ((index, name) in keys.withIndex()) {
            val art = rawDrawable(name) ?: continue
            val top = if (index == 1 && module in setOf("amai", "rrine")) 66 else 0
            val horizontal = when (module) { "amai" -> 5; "ocha" -> 17; "breeze" -> 7; else -> 0 }
            val bottom = when (module) { "amai" -> 5; "ocha" -> 60; "breeze" -> 70; else -> 0 }
            val config = FrameLayout.LayoutParams(-1, -1).apply {
                setMargins(page.dp(horizontal), page.dp(top), page.dp(horizontal), page.dp(bottom))
            }
            val view = if (name == "chat_main_fg_1") ImageView(page.activity).apply {
                setImageDrawable(art)
                scaleType = ImageView.ScaleType.CENTER_CROP
            } else View(page.activity).apply { background = art }
            page.root.addView(view, minOf(index + 1, page.root.childCount), config)
        }
    }

    private fun hasVideo(background: Background?): Boolean =
        background is Background.Video || background is Background.Layers && background.layers.any(::hasVideo)

    private fun rawWall(key: String, backup: Background?): View? {
        val layer = (backup as? Background.Layers)?.layers?.filterIsInstance<Background.Image>()?.firstOrNull()
            ?: backup as? Background.Image
        val home = key == "home_main_bg_1"
        val qzs = key == "other_main_bg_1"
        val image = original?.image(key) ?: layer?.src?.normal?.takeIf { home || qzs }?.let(::bitmap) ?: return null
        val chatBlur = key.startsWith("chat_") && (lab.blur?.chat ?: (original?.setting("blur_bg_chat") == "1"))
        val otherBlur = qzs && setting("blur_bg_other") in setOf("true", "1")
        val bitmap = if (chatBlur || otherBlur) {
            Bitmap.createScaledBitmap(image, maxOf(1, image.width / 8), maxOf(1, image.height / 8), true)
                .copy(Bitmap.Config.ARGB_8888, true).also { blurred ->
                    if (chatBlur) StackBlur().blurKmeer(blurred) else StackBlur().blur(blurred, 25)
                }
        } else image
        val module = model.layout["main"]?.kmeerModule
        val side = key == "side_main_bg_1"
        val defaultMode = when {
            home -> if (module in setOf("usagi", "ocha", "rrine")) 0 else 1
            side -> if (module in setOf("hana", "usagi", "amai")) 1 else 0
            else -> null
        }
        val mode = setting("$key.mode")?.toIntOrNull() ?: defaultMode
        val artwork = when (mode) {
            0 -> scroll(bitmap, true)
            4 -> scroll(bitmap, home || side)
            1 -> scroll(bitmap, false)
            3 -> image(bitmap, ScaleMode.STRETCH, Alignment.CENTER)
            null -> if (layer?.scale == ScaleMode.SCROLL) scroll(bitmap, layer.anchor == ScrollAnchor.BOTTOM)
                else image(bitmap, layer?.scale ?: ScaleMode.CROP, layer?.align ?: Alignment.CENTER)
            else -> image(bitmap, ScaleMode.CROP, Alignment.CENTER)
        }
        return artwork.apply {
            if (home) {
                tag = "kmeer-home-wallpaper"
                setBackgroundColor(Color.WHITE)
            }
        }
    }

    private fun rawDrawable(key: String) = original?.image(key)?.let(::bitmapDrawable)

    private fun bitmapDrawable(bitmap: Bitmap): Drawable = NinePatchFactory.create(bitmap, autoNinePatch = true)
        ?: BitmapDrawable(page.activity.resources, bitmap)

    private fun bitmap(asset: AssetRef?): Bitmap? {
        val path = asset?.select(width) ?: return null
        val bytes = theme.asset(path)?.read() ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    fun bundledIcon(key: String): Bitmap? = (icon(key, VisualState.NORMAL) as? BitmapDrawable)?.bitmap

    private fun icon(key: String, state: VisualState): Drawable? =
        (model.icons[key]?.forState(state) as? IconSpec.Image)?.src?.let(::bitmap)
            ?.let { BitmapDrawable(page.activity.resources, it) }

    private fun drawable(value: Background?, radius: Float = 0f): Drawable? =
        when (val normal = value?.forState(VisualState.NORMAL)) {
            is Background.Color -> GradientDrawable().apply {
                setColor(normal.color.argb)
                cornerRadius = radius * density
            }
            is Background.MaterialFill -> ColorDrawable(normal.material.tint.normal?.argb ?: 0)
            is Background.Image -> bitmap(normal.src.normal)?.let {
                NinePatchFactory.create(it, autoNinePatch = true) ?: BitmapDrawable(page.activity.resources, it)
            }
            is Background.Layers -> LayerDrawable(normal.layers.mapNotNull { drawable(it, radius) }.toTypedArray())
            else -> null
        }

    private fun wall(background: Background?): View? = when (val spec = background?.forState(VisualState.NORMAL)) {
        is Background.Layers -> FrameLayout(page.activity).apply {
            spec.layers.mapNotNull(::wall).forEach { addView(it, FrameLayout.LayoutParams(-1, -1)) }
        }
        is Background.Image -> bitmap(spec.src.normal)?.let { image ->
            if (spec.scale == ScaleMode.SCROLL) scroll(image, spec.anchor == ScrollAnchor.BOTTOM)
            else image(image, spec.scale, spec.align)
        }
        is Background.Video -> bitmap(spec.poster?.normal)?.let { image(it, spec.scale, spec.align) }
        is Background.Color -> View(page.activity).apply { setBackgroundColor(spec.color.argb) }
        else -> null
    }

    private fun scroll(bitmap: Bitmap, bottom: Boolean): View = FrameLayout(page.activity).apply {
        val height = (this@KmeerRenderReference.width.toFloat() * bitmap.height / bitmap.width).toInt()
        clipChildren = true
        addView(image(bitmap, ScaleMode.STRETCH, Alignment.CENTER),
            FrameLayout.LayoutParams(-1, height, if (bottom) Gravity.BOTTOM else Gravity.TOP))
    }

    private fun image(bitmap: Bitmap, scale: ScaleMode, align: Alignment) = ImageView(page.activity).apply {
        scaleType = when {
            scale == ScaleMode.STRETCH -> ImageView.ScaleType.FIT_XY
            scale == ScaleMode.FIT -> when (align) {
                Alignment.TOP, Alignment.TOP_LEFT -> ImageView.ScaleType.FIT_START
                Alignment.BOTTOM, Alignment.BOTTOM_RIGHT -> ImageView.ScaleType.FIT_END
                else -> ImageView.ScaleType.FIT_CENTER
            }
            else -> ImageView.ScaleType.CENTER_CROP
        }
        setImageBitmap(bitmap)
    }

    private class FadeViewport(fixture: QqRenderFixture, private val fadeTopPx: Float, private val fadeBottomPx: Float)
        : FrameLayout(fixture.activity) {
        private val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }

        override fun dispatchDraw(canvas: Canvas) {
            val top = fadeTopPx.coerceIn(0f, height.toFloat())
            val bottom = fadeBottomPx.coerceIn(0f, height.toFloat())
            if (width == 0 || height == 0 || top == 0f && bottom == 0f) {
                super.dispatchDraw(canvas)
                return
            }
            val edge = height - bottom
            val save = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            try {
                super.dispatchDraw(canvas)
                if (top > 0f) retain(canvas, 0f, top, Color.TRANSPARENT, Color.BLACK)
                if (bottom > 0f) retain(canvas, edge, height.toFloat(), Color.BLACK, Color.TRANSPARENT)
            } finally {
                canvas.restoreToCount(save)
            }
        }

        private fun retain(canvas: Canvas, start: Float, end: Float, from: Int, to: Int) {
            mask.shader = LinearGradient(0f, start, 0f, end, from, to, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, start, width.toFloat(), end, mask)
        }
    }
}
