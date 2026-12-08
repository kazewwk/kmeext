package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Canvas
import android.text.TextUtils
import io.github.kazewwk.kmeext.visuallint.PressureContent
import com.tencent.mm.ui.widget.pulldown.WeUIBounceViewV2
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import androidx.core.view.WindowCompat
import org.robolectric.util.ReflectionHelpers
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.ActionBarContainer
import androidx.appcompat.widget.Toolbar
import com.tencent.mm.pluginsdk.ui.chat.ChatFooter
import com.tencent.mm.pluginsdk.ui.chat.ChattingContent
import com.tencent.mm.ui.FrostedContentView
import com.tencent.mm.ui.LauncherUI
import com.tencent.mm.ui.LauncherUIBottomTabView
import com.tencent.mm.ui.ProfileDispatchTouchEventLayout
import com.tencent.mm.ui.TabIconView
import com.tencent.mm.ui.chatting.ChattingImageBGView
import com.tencent.mm.ui.chatting.view.MMChattingListView
import com.tencent.mm.ui.conversation.ConversationListView
import com.tencent.mm.ui.conversation.MainUIView
import com.tencent.mm.ui.mogic.WxViewPager
import com.tencent.mm.ui.widget.MMNeat7extView
import com.tencent.mm.ui.widget.AvatarImageView
import com.tencent.mm.ui.widget.pulldown.NestedBounceView

/**
 * Synthetic content in the 3220 layout. See WECHAT-3220.md for the APK facts and approximations.
 */
internal class Wechat3220Scene(private val activity: LauncherUI, val page: String, val dark: Boolean,
    val stress: Boolean = false, val pull: String? = null) {
    val chrome = color(if (dark) 0x111111 else 0xededed)
    val panel = color(if (dark) 0x191919 else 0xffffff)
    val ink = color(if (dark) 0xdedede else 0x191919)
    val secondary = color(if (dark) 0xa7a7a7 else 0x626262)
    val systemBottom = 24
    val statusHeight = 24
    val titleHeight = 56
    val tabHeight = 56
    val title = Toolbar(activity)
    val tabs = LauncherUIBottomTabView(activity)
    val pager = WxViewPager(activity)
    val pagerAdapter = PagerAdapter(pager)
    val frosted = FrostedContentView(activity)
    val messages = mutableListOf<Pair<View, Boolean>>()
    val messageLabels = mutableListOf<MMNeat7extView>()
    val avatars = mutableListOf<ImageView>()
    val root = FrameLayout(activity)
    var timestamp: TextView? = null
    var titleLabel: TextView? = null
    var fileSize: TextView? = null
    var tabClicked: Int? = null
    var backClicked = false
    val conversationRows = mutableListOf<ViewGroup>()
    val menuRows = mutableListOf<ViewGroup>()
    var viewport: View? = null
    var pullPanel: View? = null
    var footerView: ViewGroup? = null
    private var conversationList: ConversationListView? = null

    class PagerAdapter(private val pager: WxViewPager) {
        fun selected(@Suppress("UNUSED_PARAMETER") index: Int) = Unit
    }

    init {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        activity.window.setBackgroundDrawableResource(android.R.color.transparent)
        activity.setContentView(root)
        root.setBackgroundColor(chrome)
        frosted.id = 0x7f0a48f9
        root.addView(frosted, sized())
        frosted.addView(pager, sized())
        if (page == "chat") chat() else launcher()
        val action = ActionBarContainer(activity).apply {
            setBackgroundColor(chrome)
            addView(title, sized())
            // The launcher keeps an ActionBar container for the profile transition.
            if (page == "profile") setBackgroundColor(Color.TRANSPARENT)
        }
        frosted.addView(action, sized(height = titleHeight, top = statusHeight))
        val status = label("9:41", 13f, ink).apply {
            setPadding(dp(24), 0, 0, 0)
        }
        frosted.addView(status, sized(height = statusHeight))
        @Suppress("DEPRECATION")
        activity.window.navigationBarColor = chrome
        val gestures = object : FrameLayout(activity) {
            override fun onDraw(canvas: Canvas) {
                @Suppress("DEPRECATION")
                canvas.drawColor(activity.window.navigationBarColor)
                super.onDraw(canvas)
            }
        }.apply {
            setWillNotDraw(false)
            addView(View(activity).apply { background = fill(secondary, 2f) },
                sized(108, 4, Gravity.CENTER))
        }
        root.addView(gestures, sized(height = systemBottom, gravity = Gravity.BOTTOM))
    }

    fun dispatchGestureInset(decor: View) {
        val loader = decor.javaClass.classLoader
        val stateType = Class.forName("android.view.InsetsState", false, loader)
        val state = stateType.getConstructor().newInstance()
        stateType.getMethod("setDisplayFrame", Rect::class.java)
            .invoke(state, Rect(0, 0, decor.width, decor.height))
        val source = stateType.getMethod("getOrCreateSource", Int::class.java, Int::class.java)
            .invoke(state, 1, WindowInsets.Type.navigationBars())
        source.javaClass.getMethod("setFrame", Int::class.java, Int::class.java, Int::class.java, Int::class.java)
            .invoke(source, 0, decor.height - dp(systemBottom), decor.width, decor.height)
        source.javaClass.getMethod("setVisible", Boolean::class.java).invoke(source, true)
        val viewRoot = ReflectionHelpers.callInstanceMethod<Any?>(decor, "getViewRootImpl") ?: return
        val controller = ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "getInsetsController")
        controller.javaClass.getMethod("onStateChanged", stateType).invoke(controller, state)
    }

    fun connect(window: WechatWindowFixture) {
        frosted.drawHook = { canvas, draw -> window.drawFrosted(frosted, canvas, draw) }
        conversationList?.let { list ->
            list.drawHook = { canvas, draw -> window.drawList(list, canvas, draw) }
        }
        tabs.tree().filterIsInstance<TabIconView>().forEach { icon ->
            icon.drawHook = { canvas, draw -> window.drawTab(icon, canvas, draw) }
        }
        if (page == "chat") {
            window.showChat()
            messages.forEach { (row, self) -> window.bind(row, self) }
        } else window.tab(pagerAdapter, WechatRules.tabPages.indexOf(page))
    }

    fun rebindListRows() {
        for (row in conversationRows + menuRows) {
            val parent = row.parent as ViewGroup
            val position = parent.indexOfChild(row)
            val params = row.layoutParams
            parent.removeViewAt(position)
            parent.addView(row, position, params)
        }
    }

    fun applyPressureFont(face: android.graphics.Typeface) {
        root.tree().filterIsInstance<TextView>().forEach { it.setTypeface(face, it.typeface?.style ?: 0) }
        messageLabels.forEach { it.setTypeface(face) }
    }

    private fun launcher() {
        val names = listOf("WeChat", "Contacts", "Discover", "Me")
        val active = WechatRules.tabPages.indexOf(page)
        if (page != "profile") {
            titleLabel = label(names[active], 18f, ink).apply { gravity = Gravity.CENTER }
            title.addView(titleLabel, sized())
            title.addView(icon("Search", "search", ink), sized(42, -1, Gravity.END, right = 48))
            title.addView(icon("Add", "add", ink), sized(46, -1, Gravity.END))
        }
        val pageView = when (page) {
            "main" -> home()
            "contacts" -> menu(listOf("New friends", "Group chats", "Tags", "Official accounts", "Ari", "Devin", "Linden", "Mira", "Robin"))
            "discover" -> menu(listOf("Moments", "Channels", "Live", "Scan", "Shake", "Search", "Mini programs"))
            "profile" -> profile()
            else -> error(page)
        }
        pager.addView(pageView, sized(top = if (page == "profile") statusHeight else statusHeight + titleHeight,
            bottom = systemBottom + tabHeight))
        viewport = conversationList ?: pageView
        if (pull != null) {
            val height = when (pull) { "half" -> 306; "open" -> 672; else -> 56 }
            val panel = WeUIBounceViewV2(activity).apply {
                setBackgroundColor(chrome)
                addView(label("Mini Programs", 18f, ink), sized(height = 48, left = 20, right = 20))
                if (pull != "start") addView(label("最近使用 · Weather · Maps · Notes", 15f, ink),
                    sized(height = 72, left = 20, right = 20, top = 52))
            }
            pullPanel = panel
            pager.addView(panel, sized(height = height, top = statusHeight + titleHeight))
            pageView.translationY = dp(height).toFloat()
        }
        val tabNative = color(if (dark) 0x1e1e1e else 0xf7f7f7)
        tabs.setBackgroundColor(tabNative)
        val strip = LinearLayout(activity).apply { setBackgroundColor(tabNative) }
        tabs.addView(strip, sized())
        for ((index, name) in names.withIndex()) {
            val tint = if (index == active) color(0x07c160) else ink
            val item = FrameLayout(activity).apply {
                tag = index
                isSelected = index == active
                setOnClickListener { tabClicked = index }
            }
            val glyph = TabIconView(activity).apply {
                setImageDrawable(Glyph(listOf("chat", "person", "compass", "me")[index], tint))
            }
            item.addView(glyph, sized(28, 28, Gravity.TOP or Gravity.CENTER_HORIZONTAL, top = 5))
            item.addView(label(name, 11f, tint).apply { gravity = Gravity.CENTER }, sized(-1, 17,
                Gravity.BOTTOM, bottom = 4))
            strip.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        frosted.bottomHeight = dp(tabHeight + systemBottom)
        frosted.bottomColor = color(if (dark) 0x232323 else 0xf6f6f6)
        root.addView(tabs, sized(height = tabHeight, gravity = Gravity.BOTTOM, bottom = systemBottom))
    }

    private fun home(): View {
        val main = MainUIView(activity).apply { id = 0x7f0a4664 }
        val list = ConversationListView(activity).also { conversationList = it; it.id = 0x7f0a4647 }
        list.surfacePaint.color = Color.TRANSPARENT
        list.setBackgroundColor(panel)
        main.addView(list, sized())
        val names = listOf("Mira", "Studio", "Robin", "Weekend walk", "Linden", "Ari", "Devin", "Sam", "Yuki")
        val snippets = listOf("The sketches are ready", "I uploaded the new files", "See you tomorrow",
            "Try the north entrance", "Thanks for the photo", "I saved a seat for you",
            "That works for me", "The parcel arrived", "One more question")
        for ((index, name) in names.withIndex()) {
            val row = FrameLayout(activity).apply { setBackgroundColor(panel) }
            row.addView(avatar(index, 48), sized(48, 48, Gravity.CENTER_VERTICAL, left = 14))
            row.addView(label(if (stress && index < 2) listOf(PressureContent.nickname, PressureContent.shortName)[index] else name, 16f, ink)
                .apply { if (stress) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END } },
                sized(-1, 24, top = 9, left = 76, right = 82))
            row.addView(label(if (stress && index == 2) PressureContent.mention else snippets[index], 13f, secondary), sized(-1, 22, top = 35, left = 76, right = 62))
            row.addView(label("10:${14 + index}", 11f, secondary).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL },
                sized(48, 20, Gravity.TOP or Gravity.END, top = 10, right = 14))
            row.addView(View(activity).apply { setBackgroundColor(if (dark) color(0x272727) else color(0xeeeeee)) },
                sized(-1, 1, Gravity.BOTTOM, left = 76))
            if (stress && index < 4) {
                val status = listOf(PressureContent.pinned, PressureContent.unread, PressureContent.muted, "8")[index]
                val role = listOf("pinned", "unread", "muted", "unread")[index]
                val unread = role == "unread"
                row.addView(label(status, 10f, if (unread) Color.WHITE else ink).apply {
                    gravity = Gravity.CENTER
                    contentDescription = role
                    if (unread) background = fill(color(0xb9233b), 9f)
                }, sized(if (unread) 32 else 52, 19, Gravity.END, top = 38, right = 14))
            }
            list.addView(row, sized(height = 67, top = index * 67))
            conversationRows += row
        }
        return main
    }

    private fun menu(names: List<String>) = NestedBounceView(activity).apply {
        setBackgroundColor(chrome)
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for ((index, name) in names.withIndex()) {
            rows.addView(menuRow(name, index), LinearLayout.LayoutParams(-1, dp(56)).apply {
                if (index in setOf(1, 4, 7)) topMargin = dp(8)
            })
        }
        addView(rows, sized())
    }

    private fun menuRow(name: String, index: Int) = FrameLayout(activity).apply {
        menuRows += this
        setBackgroundColor(panel)
        addView(icon(name, listOf("compass", "chat", "person")[index % 3], color(0x549b92)),
            sized(30, 30, Gravity.CENTER_VERTICAL, left = 16))
        addView(label(if (stress && index == 0) PressureContent.nickname else name, 16f, ink).apply {
            if (stress && index == 0) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        }, sized(-1, -1, left = 58, right = 36))
        addView(icon(name, "next", secondary), sized(28, 28, Gravity.END or Gravity.CENTER_VERTICAL, right = 12))
    }

    private fun profile() = ProfileDispatchTouchEventLayout(activity).apply {
        setBackgroundColor(chrome)
        val card = FrameLayout(activity).apply {
            setBackgroundColor(panel)
            addView(avatar(0, 64), sized(64, 64, left = 22, top = 30))
            addView(label("Mira Chen", 23f, ink), sized(-1, 33, left = 104, top = 31))
            addView(label("WeChat ID: mira_demo", 14f, secondary), sized(-1, 25, left = 104, top = 67))
            addView(icon("My QR code", "qr", secondary), sized(30, 30, Gravity.END, right = 42, top = 64))
            addView(icon("Profile details", "next", secondary), sized(26, 30, Gravity.END, right = 12, top = 64))
        }
        val preferences = LinearLayout(activity).apply {
            id = android.R.id.list
            orientation = LinearLayout.VERTICAL
            addView(card, LinearLayout.LayoutParams(-1, dp(128)))
            for ((index, entry) in listOf("Services", "Favorites", "Moments", "Stickers", "Settings").withIndex()) {
                addView(menuRow(entry, index), LinearLayout.LayoutParams(-1, dp(56)).apply {
                    if (index == 0 || index == 1 || index == 4) topMargin = dp(8)
                })
            }
        }
        addView(preferences, sized())
    }

    private fun chat() {
        titleLabel = label(if (stress) PressureContent.nickname else "Mira Chen", 18f, ink).apply {
            gravity = Gravity.CENTER
            if (stress) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(52), 0, dp(52), 0) }
        }
        title.addView(titleLabel, sized())
        title.addView(icon("Back", "back", ink).apply { setOnClickListener { backClicked = true } }, sized(48, -1))
        title.addView(icon("Chat info", "more", ink), sized(48, -1, Gravity.END))
        val chat = ChattingContent(activity).apply { id = 0x7f0a0f7a; setBackgroundColor(chrome) }
        pager.addView(chat, sized(top = statusHeight + titleHeight, bottom = systemBottom))
        val backdrop = ChattingImageBGView(activity).apply {
            id = 0x7f0a0f6d
            setImageDrawable(android.graphics.drawable.ColorDrawable(chrome))
        }
        chat.addView(backdrop, sized())
        val log = MMChattingListView(activity).apply {
            id = 0x7f0a0fc8
            orientation = LinearLayout.VERTICAL
        }
        viewport = log
        chat.addView(log, sized(bottom = 56))
        val rows = if (stress) object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                // The chat viewport clips rows but does not cap the adapter's row measurements.
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            log.addView(this, LinearLayout.LayoutParams(-1, -2))
        } else log
        fun time(text: String) = label(text, 12f, secondary).apply {
            id = 0x7f0a0fee
            gravity = Gravity.CENTER
            rows.addView(this, LinearLayout.LayoutParams(-1, dp(36)))
        }
        timestamp = time("Monday 9:40")
        if (stress) {
            time(PressureContent.system)
            chatRow(rows, true, PressureContent.emoji, 170, role = "emoji")
            chatRow(rows, false, "引用回复", 225, reply = PressureContent.quote, role = "quote")
            chatRow(rows, true, PressureContent.file, 218, file = true, role = "file")
            chatRow(rows, false, "图片", 170, role = "image")
            chatRow(rows, true, "▮ ▰ ▮ ▰ ▯   8″", 156, role = "voice")
            chatRow(rows, false, PressureContent.mention, 200, role = "mention")
            chatRow(rows, true, PressureContent.longMessage, 264, role = "long")
        }
        chatRow(rows, false, "Did you see the new sketches?", 246)
        chatRow(rows, false, "Here is the revised version.", 226, continued = true)
        chatRow(rows, true, "Yes, the new colors work.", 224)
        time("9:43")
        chatRow(rows, false, "Let's use this one.", 174, reply = "Mira: Here is the revised version.")
        chatRow(rows, true, "Layout notes.pdf", 203, file = true)
        chatRow(rows, false, "Thanks! See you at the studio.", 255)
        val footer = ChatFooter(activity).apply {
            setBackgroundColor(color(if (dark) 0x1e1e1e else 0xf7f7f7))
        }
        footerView = footer
        footer.addView(icon("Voice", "voice", ink), sized(44, -1))
        footer.addView(EditText(activity).apply {
            textSize = 15f
            setTextColor(ink)
            setHintTextColor(secondary)
            hint = "Message"
            background = fill(if (dark) color(0x232323) else Color.WHITE, 6f)
            setPadding(dp(10), 0, dp(10), 0)
            isSingleLine = true
            showSoftInputOnFocus = false
            if (stress) setText(PressureContent.mention)
        }, sized(-1, 40, Gravity.CENTER_VERTICAL, left = 44, right = 92))
        footer.addView(icon("Emoji", "emoji", ink), sized(44, -1, Gravity.END, right = 44))
        footer.addView(if (stress) icon("Send", "send", ink) else icon("More", "plus", ink), sized(44, -1, Gravity.END))
        chat.addView(footer, sized(height = 56, gravity = Gravity.BOTTOM))
    }

    private fun chatRow(list: LinearLayout, self: Boolean, text: String, width: Int,
                        continued: Boolean = false, reply: String? = null, file: Boolean = false,
                        role: String = if (reply != null) "quote" else if (file) "file" else "text") {
        val row = FrameLayout(activity)
        val side = if (self) Gravity.END else Gravity.START
        val height = when {
            role == "long" || stress && file -> -2
            role == "image" -> 100
            reply != null -> 87
            file -> 76
            else -> 43
        }
        if (!continued) row.addView(avatar(if (self) 2 else 0, 40),
            sized(40, 40, side, top = 1, left = if (self) 0 else 12, right = if (self) 12 else 0))
        val bubbleColor = if (self) color(if (dark) 0x2e7529 else 0x95ec69) else color(if (dark) 0x292929 else 0xffffff)
        val bubble = if (file) LinearLayout(activity).apply {
            id = 0x7f0a1677
            orientation = LinearLayout.VERTICAL
            addView(label(text, 16f, ink).apply {
                id = 0x7f0a69bd
                if (stress) isSingleLine = false
            }, LinearLayout.LayoutParams(-1, if (stress) -2 else dp(31)))
            fileSize = label("128 KB", 12f, secondary).apply { id = 0x7f0a65da }
            addView(fileSize, LinearLayout.LayoutParams(-1, dp(24)))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        } else FrameLayout(activity).apply {
            val body = MMNeat7extView(activity).apply {
                id = 0x7f0a168b
                sampleText = text
                wrap = role == "long"
                setTextColor(if (self && !dark) color(0x192216) else ink)
            }
            messageLabels += body
            if (role == "image") addView(avatar(4, 60), sized(60, 60, Gravity.CENTER))
            else addView(body, sized(height = if (role == "long") -2 else 40))
            if (reply != null) addView(label(reply, 12f, secondary).apply {
                id = 0x7f0a12c4
                isSingleLine = false
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                background = fill(if (dark) color(0x343944) else color(0xe7ebf1), 6f)
                setPadding(dp(8), 0, dp(8), 0)
            }, sized(height = 39, gravity = Gravity.BOTTOM))
            setPadding(dp(12), dp(2), dp(12), dp(2))
        }
        bubble.contentDescription = role
        bubble.background = fill(bubbleColor, 5f)
        row.addView(bubble, sized(width, height, side, left = if (self) 0 else 62, right = if (self) 62 else 0))
        row.tag = BubbleHolder(bubble)
        val gap = dp(if (continued) 5 else 13)
        list.addView(row, LinearLayout.LayoutParams(-1, if (height < 0) -2 else dp(height) + gap).apply {
            if (height < 0) bottomMargin = gap
        })
        messages += row to self
    }

    class BubbleHolder(private val bubble: View) { fun getMainContainerView(): View = bubble }

    private fun label(text: String, sp: Float, color: Int) = TextView(activity).apply {
        this.text = text
        textSize = sp
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
    }

    private fun avatar(index: Int, size: Int) = AvatarImageView(activity).apply {
        id = if (page == "chat") 0x7f0a1728 else 0x7f0a0001
        contentDescription = "Avatar"
        val colors = listOf(0x816db2, 0x337f92, 0xa55f5b, 0x528478, 0xb17134)
        background = fill(color(colors[index % colors.size]), size / 7f)
        setImageDrawable(Glyph(if (index % 2 == 0) "person" else "compass", color(0xf7f1eb)))
        scaleType = ImageView.ScaleType.FIT_CENTER
        val padding = dp(size / 5)
        setPadding(padding, padding, padding, padding)
        avatars += this
    }

    private fun icon(description: String, symbol: String, tint: Int) = ImageView(activity).apply {
        contentDescription = description
        if (description in setOf("Back", "Search", "Add", "More", "Emoji", "Voice", "Chat info", "Send")) setOnClickListener {}
        setImageDrawable(Glyph(symbol, tint))
        scaleType = ImageView.ScaleType.CENTER
    }

    private fun fill(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius * activity.resources.displayMetrics.density
    }

    fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
    private fun px(value: Int) = if (value < 0) value else dp(value)
    private fun sized(width: Int = -1, height: Int = -1, gravity: Int = Gravity.TOP or Gravity.START,
                      top: Int = 0, bottom: Int = 0, left: Int = 0, right: Int = 0) =
        FrameLayout.LayoutParams(px(width), px(height), gravity).apply {
            setMargins(dp(left), dp(top), dp(right), dp(bottom))
        }

    private fun color(rgb: Int) = 0xff000000.toInt() or rgb

    private inner class Glyph(private val symbol: String, color: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 1.65f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun getIntrinsicWidth() = dp(24)
        override fun getIntrinsicHeight() = dp(24)
        override fun draw(canvas: Canvas) {
            canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
            fun line(x: Int, y: Int, u: Int, v: Int) =
                canvas.drawLine(x.toFloat(), y.toFloat(), u.toFloat(), v.toFloat(), paint)
            when (symbol) {
                "back" -> { line(14, 5, 7, 12); line(7, 12, 14, 19) }
                "next" -> { line(9, 7, 14, 12); line(14, 12, 9, 17) }
                "search" -> { canvas.drawCircle(10f, 10f, 6f, paint); line(15, 15, 21, 21) }
                "add", "plus" -> { if (symbol == "plus") canvas.drawCircle(12f, 12f, 10f, paint)
                    line(7, 12, 17, 12); line(12, 7, 12, 17) }
                "send" -> { line(3, 10, 21, 4); line(21, 4, 15, 21); line(15, 21, 12, 13); line(12, 13, 3, 10) }
                "more" -> for (x in listOf(5f, 12f, 19f)) canvas.drawCircle(x, 12f, .8f, paint)
                "chat" -> { canvas.drawRoundRect(3f, 4f, 21f, 17f, 5f, 5f, paint); line(8, 17, 7, 21); line(7, 21, 12, 17) }
                "compass" -> { canvas.drawCircle(12f, 12f, 9f, paint); line(8, 16, 16, 8) }
                "voice" -> { canvas.drawCircle(12f, 12f, 10f, paint); canvas.drawArc(5f, 6f, 16f, 18f, -60f, 120f, false, paint)
                    canvas.drawArc(8f, 3f, 20f, 21f, -60f, 120f, false, paint) }
                "emoji" -> { canvas.drawCircle(12f, 12f, 10f, paint); canvas.drawCircle(8.5f, 9f, .65f, paint)
                    canvas.drawCircle(15.5f, 9f, .65f, paint); canvas.drawArc(7f, 9f, 17f, 17f, 15f, 150f, false, paint) }
                "qr" -> { for ((x, y) in listOf(4f to 4f, 14f to 4f, 4f to 14f, 14f to 14f)) {
                    canvas.drawRect(x, y, x + 5f, y + 5f, paint)
                } }
                else -> { canvas.drawCircle(12f, 7.5f, 3.7f, paint)
                    canvas.drawRoundRect(4f, 14f, 20f, 21f, 3f, 3f, paint) }
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Platform drawable contract")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
