package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.text.TextUtils
import io.github.kazewwk.kmeext.visuallint.PressureContent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.tencent.mobileqq.aio.notification.newlist.AIONotificationScrollLayout
import com.tencent.aio.part.fitwindow.vb.FitSystemWindowVB
import com.tencent.aio.widget.bounce.AIORefreshLayout
import com.tencent.mobileqq.activity.contacts.base.HeaderScrollView
import com.tencent.mobileqq.activity.contacts.base.tabs.ContactsViewPager
import com.tencent.mobileqq.activity.home.view.TitleAreaHeadLayout
import com.tencent.mobileqq.activity.recent.cur.DragFrameLayout
import com.tencent.mobileqq.aio.input.AIOInputSendBtn
import com.tencent.mobileqq.aio.input.edit.AIOEditText
import com.tencent.mobileqq.aio.widget.AIOTitleRelativeLayout
import com.tencent.mobileqq.aio.widget.CommonTextView
import com.tencent.mobileqq.guild.mainframe.centerpanel.GuildMainFrameLayout
import com.tencent.mobileqq.widget.QQSettingMeFloatingViewV3
import com.tencent.mobileqq.widget.QQTabLayout
import com.tencent.mobileqq.widget.search.QUISearchBar
import com.tencent.qqnt.aio.shortcutbar.PanelIconLinearLayout
import com.tencent.qqnt.aio.widget.AIOMsgTextView
import com.tencent.qqnt.chats.view.ClipSkinnableRecycleView
import com.tencent.qqnt.chats.view.QQChatListTwoLevelHeader
import com.tencent.qqnt.widget.SwipeMenuLayout
import com.tencent.qui.quiblurview.QQBlurViewWrapper
import kotlin.math.roundToInt

/**
 * Original QQ 17090 approximation. ek2 supplies the pager/bar siblings and 54dp bar, cnx the
 * list inside the refresh branch, cn9 the contacts pager, and dt5 the channel background root.
 * a71 supplies the chat title labels, 8v the input row and the 60×36dp send button. The composer
 * and shortcut strip are siblings (also visible in ez). Content, cards and glyphs are synthetic.
 */
internal class QqRenderFixture(val activity: Activity, val dark: Boolean, val stress: Boolean = false) {
    val paper = tint("#FFFFFF", "#202126")
    val secondary = tint("#F0F0F2", "#17181C")
    val ink = tint("#202124", "#F1F2F5")
    val muted = tint("#535862", "#BCC1CF")
    val accent = tint("#1561AF", "#8FC7FF")
    val root = FrameLayout(activity).apply { setBackgroundColor(secondary) }
    val tab = QQTabLayout(activity)
    val tabButtons = mutableListOf<View>()
    var lastClickedTab: String? = null
    val rows = mutableListOf<HomeRow>()
    val messages = mutableListOf<MessageRow>()
    var list: ViewGroup? = null
    var panel: FrameLayout? = null
    var title: TextView? = null
    var shortcuts: PanelIconLinearLayout? = null
    var lastClickedShortcut: String? = null
    var lastClickedChatAction: String? = null
    var composer: ViewGroup? = null
    var editor: AIOEditText? = null
    var send: AIOInputSendBtn? = null
    var chatRoot: ViewGroup? = null

    data class HomeRow(val row: ViewGroup, val fill: View, val avatar: ImageView, val name: TextView,
                       val pinned: Boolean, val divider: View)
    data class MessageRow(val row: ViewGroup, val bubble: ViewGroup, val text: TextView, val self: Boolean,
        val member: Boolean, val nativeSkin: Boolean = true, val avatarSlot: View? = null, val photo: Boolean = false)
    var chatViewport: ViewGroup? = null
    var systemTip: TextView? = null
    var todo: AIONotificationScrollLayout? = null
    var todoOpened = false

    fun home(screen: String) {
        val drag = DragFrameLayout(activity)
        root.put(drag)
        val page = FrameLayout(activity)
        drag.put(page, bottom = 54)
        val tabBacking = QQBlurViewWrapper(activity).apply { setBackgroundColor(secondary) }
        drag.put(tabBacking, height = 54, gravity = Gravity.BOTTOM)
        tab.setBackgroundColor(paper)
        drag.put(tab, height = 54, gravity = Gravity.BOTTOM)
        val tabs = listOf("conversation" to "消息", "频道" to "频道", "contacts" to "联系人", "leba" to "动态")
        val columns = LinearLayout(activity)
        tab.put(columns)
        val selected = when (screen) {
            "contacts" -> "contacts"
            "channel" -> "频道"
            "discover" -> "leba"
            else -> "conversation"
        }
        tab.currentTabTag = selected
        tabs.forEachIndexed { index, (key, label) ->
            val item = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isSelected = key == selected
                setOnClickListener {
                    lastClickedTab = key
                    tab.currentTabTag = key
                }
            }
            item.addView(glyph(label, index, if (item.isSelected) accent else muted), LinearLayout.LayoutParams(dp(22), dp(22)))
            item.addView(text(label, 11f, if (item.isSelected) accent else muted), LinearLayout.LayoutParams(-2, dp(17)))
            columns.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
            tabButtons += item
        }
        when (screen) {
            "contacts" -> contacts(page)
            "channel" -> channel(page)
            "discover" -> discover(page)
            else -> conversations(page, screen)
        }
        if (screen == "drawer") drawer(root)
    }

    private fun conversations(page: FrameLayout, screen: String) {
        val area = TitleAreaHeadLayout(activity).apply { setBackgroundColor(paper) }
        val heading = text("消息", 22f).apply { gravity = Gravity.CENTER }
        title = heading
        page.put(area, height = 60)
        area.put(avatar(0), 38, 38, start = 15, top = 11)
        area.put(heading, height = 60)
        area.put(glyph("添加", 5, ink), 24, 24, gravity = Gravity.END, end = 17, top = 18)

        val body = ClipSkinnableRecycleView(activity).apply { setBackgroundColor(paper) }
        list = body
        page.put(body, top = 60)
        val stack = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        body.put(stack)
        val search = QUISearchBar(activity).apply { setOnClickListener {} }
        search.put(text("⌕  搜索", 14f, muted).apply {
            gravity = Gravity.CENTER
            background = rounded(secondary, 11)
        }, height = 32, start = 16, end = 16, top = 7)
        stack.addView(search, LinearLayout.LayoutParams(-1, dp(46)))
        val names = listOf("静物摄影", "沐雨", "山岚", "城市漫步", "小满", "纸飞机", "晚风", "天文社", "读书会")
        for ((index, name) in names.withIndex()) {
            val row = SwipeMenuLayout(activity)
            val fill = FrameLayout(activity).apply {
                setBackgroundColor(when (index) {
                    0, 1 -> tint("#F2F5FA", "#292C37")
                    4, 5, 6 -> tint("#FCF6D1", "#333128")
                    2, 3 -> tint("#F0F4FF", "#252837")
                    else -> paper
                })
            }
            row.put(fill)
            val avatar = avatar(index)
            val label = text(if (stress && index < 2) listOf(PressureContent.nickname, PressureContent.shortName)[index] else name, 16f)
            if (stress) label.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            fill.put(avatar, 46, 46, start = 16, top = 13)
            fill.put(label, height = 25, start = 74, end = 90, top = 12)
            fill.put(text(if (stress && index == 2) PressureContent.mention else
                listOf("周末的计划发给你了", "明天见！", "照片已整理")[index % 3], 13f, muted),
                height = 24, start = 74, end = 48, top = 37)
            fill.put(text("09:${42 - index}", 11f, muted), 53, 22, gravity = Gravity.END, top = 12)
            if (index < 2) fill.put(text("置顶", 10f, accent), 32, 19, gravity = Gravity.END, top = 37, end = 12)
            if (stress && index in setOf(2, 3, 5)) {
                val mutedRow = index == 3
                val status = when (index) {
                    2 -> PressureContent.unread
                    3 -> PressureContent.muted
                    else -> "8"
                }
                val statusLabel = text(status, 11f, if (mutedRow) ink else Color.WHITE).apply {
                    gravity = Gravity.CENTER
                    contentDescription = if (mutedRow) "muted" else "unread"
                    if (!mutedRow) background = rounded(0xffb9233b.toInt(), 9)
                }
                fill.put(statusLabel, if (mutedRow) 52 else 32, 20, gravity = Gravity.END, top = 36, end = 12)
            }
            if (index == 4) fill.put(text("会员", 10f, tint("#855116", "#F8CA81")), 32, 19, gravity = Gravity.END, top = 37, end = 12)
            val divider = View(activity).apply { setBackgroundColor(tint("#ECEEF1", "#3F4149")) }
            fill.put(divider, height = 1, gravity = Gravity.BOTTOM, start = 74)
            stack.addView(row, LinearLayout.LayoutParams(-1, dp(72)))
            rows += HomeRow(row, fill, avatar, label, index < 2, divider)
        }

        val header = QQChatListTwoLevelHeader(activity)
        panel = header
        val panelHeight = when (screen) {
            "home-refresh" -> 110
            "home-half" -> 314
            "home-open" -> 752
            else -> 0
        }
        if (panelHeight == 0) header.visibility = View.INVISIBLE
        val backdrop = FrameLayout(activity).apply { setBackgroundColor(paper) }
        header.put(backdrop)
        val panelContent = FrameLayout(activity).apply { setBackgroundColor(paper) }
        backdrop.put(panelContent)
        panelContent.put(text(if (screen == "home-refresh") "正在刷新…" else "小程序", 22f), height = 48, start = 20, top = 30)
        panelContent.put(text("最近使用", 14f, muted), height = 32, start = 20, top = 94)
        val apps = LinearLayout(activity)
        panelContent.put(apps, height = 94, start = 20, end = 20, top = 131)
        listOf("天气", "阅读", "旅行", "日历").forEachIndexed { i, name ->
            val item = LinearLayout(activity).apply { gravity = Gravity.CENTER; orientation = LinearLayout.VERTICAL }
            item.addView(avatar(i + 2), LinearLayout.LayoutParams(dp(40), dp(40)))
            item.addView(text(name, 13f), LinearLayout.LayoutParams(-2, dp(24)))
            apps.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        panelContent.put(text("下滑查看全部", 13f, muted).apply { gravity = Gravity.CENTER }, height = 40, top = 239)
        if (screen == "home-refresh") {
            for (i in 1 until panelContent.childCount) panelContent.getChildAt(i).visibility = View.GONE
        }
        page.put(header, height = panelHeight)
        if (panelHeight > 0) {
            body.translationY = dp(panelHeight - 50).toFloat()
            area.translationY = dp(panelHeight - 50).toFloat()
        }
    }

    private fun contacts(page: FrameLayout) {
        val header = HeaderScrollView(activity).apply { setBackgroundColor(paper) }
        page.put(header)
        header.put(text("联系人", 22f), height = 60, start = 18)
        header.put(text("新朋友      群通知", 16f), height = 50, top = 60, start = 18)
        val pager = ContactsViewPager(activity).apply { setBackgroundColor(paper) }
        val recycler = RecyclerView(activity)
        list = recycler
        pager.put(recycler)
        header.put(pager, top = 118)
        recycler.put(text("好友      群聊      分组", 16f), height = 56, start = 18)
        repeat(7) { index ->
            recycler.put(avatar(index), 42, 42, top = 64 + 62 * index, start = 18)
            recycler.put(text(if (stress && index == 0) PressureContent.nickname else
                listOf("春山", "松果", "柏舟", "雾岛", "白露", "银杏", "飞鸟")[index], 16f),
                height = 62, top = 54 + 62 * index, start = 76)
        }
    }

    private fun channel(page: FrameLayout) {
        val channel = GuildMainFrameLayout(activity).apply { setBackgroundColor(secondary) }
        page.put(channel)
        channel.put(text("频道", 22f).also { title = it }, height = 60, start = 18)
        val rail = FrameLayout(activity).apply { setBackgroundColor(paper) }
        channel.put(rail, 76, top = 64)
        val feed = FrameLayout(activity).apply { setBackgroundColor(paper) }
        channel.put(feed, top = 64, start = 82, end = 8)
        feed.put(text("城市漫步", 19f), height = 60, start = 17)
        listOf("广场", "风景摄影", "周末路线", "新成员介绍", "闲聊", "活动日历").forEachIndexed { i, name ->
            rail.put(avatar(i), 40, 40, top = 12 + i * 63, start = 18)
            feed.put(text("#  $name", 16f), height = 47, top = 56 + i * 47, start = 17)
        }
    }

    private fun discover(page: FrameLayout) {
        page.setBackgroundColor(paper)
        page.put(text("动态", 22f), height = 60, start = 18)
        listOf("好友动态", "小游戏", "看点", "运动", "小世界").forEachIndexed { index, name ->
            page.put(avatar(index), 38, 38, start = 20, top = 88 + index * 60)
            page.put(text(name, 16f), height = 60, start = 76, top = 76 + index * 60)
        }
    }

    private fun drawer(parent: FrameLayout) {
        val drawer = QQSettingMeFloatingViewV3(activity).apply { setBackgroundColor(paper) }
        parent.put(drawer, width = 334)
        val scrolling = ScrollView(activity).apply { setBackgroundColor(paper) }
        drawer.put(scrolling)
        val body = FrameLayout(activity).apply { setBackgroundColor(paper) }
        scrolling.addView(body, FrameLayout.LayoutParams(-1, dp(756)))
        body.put(avatar(0), 72, 72, start = 24, top = 36)
        body.put(text("南星", 23f), height = 47, start = 24, top = 114)
        body.put(text("在线 · 周末在路上", 13f, muted), height = 25, start = 24, top = 159)
        listOf("我的会员", "收藏", "相册", "文件", "设置").forEachIndexed { i, item ->
            body.put(glyph(item, i, muted), 24, 24, start = 24, top = 216 + 60 * i)
            body.put(text(item, 16f), height = 54, start = 66, top = 201 + 60 * i)
        }
    }

    fun chat(enabled: Boolean, fidelity: Boolean = false, stickerMatrix: Boolean = false, fullMatrix: Boolean = false,
             voiceArtwork: android.graphics.Bitmap? = null) {
        val inner = FitSystemWindowVB(activity).apply { setBackgroundColor(secondary) }
        root.put(inner)
        chatRoot = inner
        val body = AIORefreshLayout(activity)
        // The native list lays out behind the composer. Bottom padding keeps messages out of it.
        inner.put(body, top = 60, bottom = 24)
        val messagesViewport = RecyclerView(activity).apply {
            setBackgroundColor(secondary)
            setPadding(0, 0, 0, dp(100))
            clipToPadding = false
        }
        chatViewport = messagesViewport
        body.put(messagesViewport)
        val canvas = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        messagesViewport.put(canvas, height = if (stress) 1800 else -2)
        val tip = text("今天 09:36 · 对方撤回了一条消息", 12f, if (fidelity) ink else muted).apply {
            gravity = Gravity.CENTER
        }
        systemTip = tip
        canvas.addView(tip, LinearLayout.LayoutParams(-1, dp(if (fidelity) 35 else 44)))
        if (stress) {
            canvas.addView(text(PressureContent.system, 12f, muted).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, dp(28)))
            message(canvas, PressureContent.emoji, 168, true, role = "emoji")
            message(canvas, "引用回复", 228, false, role = "quote", detail = PressureContent.quote)
            message(canvas, PressureContent.file, 235, true, role = "file")
            message(canvas, "图片", 170, false, role = "image")
            message(canvas, "▮ ▰ ▮ ▰ ▯   8″", 154, false, voice = true)
            message(canvas, PressureContent.mention, 187, false, role = "mention")
            message(canvas, PressureContent.longMessage, 263, true, role = "long")
        }
        if (fidelity) {
            fidelityMessage(canvas, "嗯", 57, false)
            if (stickerMatrix) {
                fidelityMessage(canvas, "好", 57, true)
                fidelityMessage(canvas, "我快到啦。", 150, false)
            }
            if (voiceArtwork != null) fidelityMessage(canvas, "😊🎉", 85, false)
            fidelityMessage(canvas, "周六早上九点在展馆入口见。带上车票和身份证，我们从东门一起进去。", 238, true)
            fidelityMessage(canvas, "收到，我先排队。", 178, false, quote = "今天的计划")
            fidelityMessage(canvas, "文件 · 行程计划.pdf", 199, true, skin = false)
            fidelityMessage(canvas, "图片 · 展馆地图", 187, false, skin = false, image = true, showMap = fullMatrix)
            fidelityMessage(canvas, if (voiceArtwork != null) "8″" else "8″ 语音", 110, true, voice = true,
                voiceArtwork = voiceArtwork)
        } else {
            tip.text = "今天 09:36"
            message(canvas, "周末的路线定好了吗？", 208, false)
            message(canvas, "下午如果下雨，​我们就去展馆。", 246, false)
            message(canvas, "好，我把车票发给你。", 197, true)
            message(canvas, "▮ ▰ ▮ ▰ ▯   8″", 154, false, voice = true)
            message(canvas, "到啦！入口在左边。", 208, false, member = true)
            message(canvas, "看到了，马上来。", 176, true)
        }
        if (fullMatrix) {
            todo = AIONotificationScrollLayout(activity).also { group ->
                group.put(text("群待办 · 展馆签到", 12f, ink).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setOnClickListener { todoOpened = true }
                }, height = 23)
                inner.put(group, top = 60, height = -2)
            }
        }
        val header = AIOTitleRelativeLayout(activity).apply { setBackgroundColor(paper) }
        inner.put(header, height = 60)
        val name = CommonTextView(activity).apply { setTextColor(ink); text = if (stress) PressureContent.nickname else "沐雨"; textSize = 18f; gravity = Gravity.CENTER
            if (stress) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(50), 0, dp(50), 0) } }
        title = name
        header.put(name, height = 54)
        header.put(glyph("返回", 6, ink).apply {
            setOnClickListener { lastClickedChatAction = "返回" }
        }, 23, 23, start = 16, top = 17)
        header.put(glyph("聊天设置", 7, ink).apply {
            setOnClickListener { lastClickedChatAction = "聊天设置" }
        }, 23, 23, end = 17, top = 17, gravity = Gravity.END)
        val input = FrameLayout(activity).apply { setBackgroundColor(paper) }
        composer = input
        val editor = AIOEditText(activity).apply {
            background = rounded(secondary, 16)
            setPadding(dp(13), 0, dp(12), 0)
            setTextColor(ink)
            setHintTextColor(muted)
            hint = "输入消息"
            textSize = 15f
            if (enabled) setText("明天见")
        }
        this.editor = editor
        input.put(editor, height = 36, start = 16, end = 88, top = 7)
        val send = AIOInputSendBtn(activity).apply {
            text = "发送"
            isEnabled = enabled
            background = rounded(if (enabled) accent else secondary, 10)
            setTextColor(if (enabled) paper else muted)
            gravity = Gravity.CENTER
            minHeight = 0
            setPadding(0, 0, 0, 0)
        }
        this.send = send
        input.put(send, 60, 36, end = 16, top = 7, gravity = Gravity.END)
        inner.put(input, height = 49, bottom = 50, gravity = Gravity.BOTTOM)
        val strip = PanelIconLinearLayout(activity).apply { setBackgroundColor(paper) }
        shortcuts = strip
        inner.put(strip, height = 50, gravity = Gravity.BOTTOM)
        val tools = LinearLayout(activity)
        strip.put(tools)
        listOf("语音", "图片", "拍摄", "红包", "表情", "更多").forEachIndexed { index, label ->
            val cell = FrameLayout(activity).apply { setOnClickListener { lastClickedShortcut = label } }
            cell.put(glyph(label, index, muted), 25, 25, gravity = Gravity.CENTER)
            tools.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun fidelityMessage(parent: LinearLayout, body: String, width: Int, self: Boolean,
        quote: String? = null, skin: Boolean = true, image: Boolean = false, voice: Boolean = false, showMap: Boolean = false,
        voiceArtwork: android.graphics.Bitmap? = null) {
        val row = FrameLayout(activity)
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(dp(12), 0, dp(12), 0)
        }
        row.put(line, width = -2, height = -2, gravity = if (self) Gravity.END else Gravity.START)
        val frame = FrameLayout(activity)
        val avatar = FixtureAvatarContainer(activity)
        avatar.put(avatar(if (self) 3 else 1))
        frame.put(avatar, 36, 36)
        val avatarLayout = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
            topMargin = dp(3)
            if (self) leftMargin = dp(11) else rightMargin = dp(11)
        }
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        if (!self) line.addView(frame, avatarLayout)
        line.addView(column, LinearLayout.LayoutParams(-2, -2))
        if (self) line.addView(frame, avatarLayout)
        if (!self) column.addView(AIONickTextView(activity).apply {
            text = if (width < 70) "沐雨" else "沐雨 · 周末出游"
            textSize = 11f
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = dp(width)
            setTextColor(ink)
        }, LinearLayout.LayoutParams(-2, dp(17)))
        val bubble = BubbleLayoutCompatPress(activity).apply {
            background = rounded(if (self) tint("#CFE6FF", "#234569") else paper, 12)
            setPadding(dp(if (self) 16 else 12), dp(13), dp(if (self) 12 else 16), dp(13))
        }
        column.addView(bubble, LinearLayout.LayoutParams(-2, -2))
        val inside = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        bubble.put(inside, width = -2, height = -2)
        if (quote != null) inside.addView(AIOReplyTextView(activity).apply {
            text = quote
            textSize = 12f
            setTextColor(ink)
        }, LinearLayout.LayoutParams(-2, dp(21)))
        if (image) inside.addView(if (showMap) mapPreview(width - 32) else glyph("展馆地图预览", 6, accent),
            LinearLayout.LayoutParams(dp(width - 32), dp(49)))
        val label = AIOMsgTextView(activity).apply {
            text = body
            textSize = 15f
            maxWidth = dp(width - 32)
            setTextColor(ink)
            if (voice) contentDescription = "语音 8 秒"
            if (voiceArtwork != null) {
                val play = android.graphics.drawable.BitmapDrawable(resources, voiceArtwork).apply {
                    setBounds(0, 0, dp(24), dp(24))
                    setTint(ink)
                }
                setCompoundDrawablesRelative(play, null, null, null)
                compoundDrawablePadding = dp(8)
            }
        }
        inside.addView(label, LinearLayout.LayoutParams(-2, -2))
        messages += MessageRow(row, bubble, label, self, member = false, nativeSkin = skin, avatarSlot = frame, photo = image)
    }

    private fun mapPreview(width: Int): ImageView {
        val bitmap = android.graphics.Bitmap.createBitmap(dp(width), dp(49), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val x = bitmap.width.toFloat()
        val y = bitmap.height.toFloat()
        canvas.drawColor(0xffedf0e6.toInt())
        paint.color = 0xffd0dfd3.toInt()
        canvas.drawRect(x * .05f, y * .1f, x * .34f, y * .88f, paint)
        paint.color = 0xffe1d2af.toInt()
        canvas.drawRect(x * .49f, y * .08f, x * .89f, y * .47f, paint)
        canvas.drawRect(x * .58f, y * .63f, x * .95f, y * .94f, paint)
        paint.color = 0xff90705f.toInt()
        paint.strokeWidth = dp(2).toFloat()
        canvas.drawLine(x * .14f, y * .76f, x * .42f, y * .76f, paint)
        canvas.drawLine(x * .42f, y * .76f, x * .42f, y * .28f, paint)
        canvas.drawLine(x * .42f, y * .28f, x * .68f, y * .28f, paint)
        canvas.drawCircle(x * .68f, y * .28f, dp(3).toFloat(), paint)
        return ImageView(activity).apply {
            contentDescription = "展馆地图预览"
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmap)
        }
    }

    private fun message(parent: LinearLayout, body: String, width: Int, self: Boolean,
                        voice: Boolean = false, member: Boolean = false, role: String = if (voice) "voice" else "text",
                        detail: String? = if (role == "file") "PDF · 128 KB" else null) {
        val row = FrameLayout(activity).apply { minimumHeight = dp(64) }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) })
        row.put(avatar(if (self) 3 else 1), 36, 36, top = 8,
            start = if (self) 0 else 14, end = if (self) 14 else 0,
            gravity = if (self) Gravity.END else Gravity.START)
        if (!self) row.put(AIONickTextView(activity).apply {
            text = "沐雨"
            textSize = 11f
            setTextColor(muted)
        }, width = 100, height = 18, start = 65)
        val bubble = BubbleLayoutCompatPress(activity).apply {
            background = rounded(if (self) tint("#CFE6FF", "#234569") else paper, 13)
            minimumHeight = dp(49)
            if (!member) setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        val label = AIOMsgTextView(activity).apply {
            text = body
            textSize = 15f
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(ink)
        }
        if (detail == null) {
            bubble.put(label, height = -2, gravity = Gravity.CENTER_VERTICAL)
        } else {
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label, LinearLayout.LayoutParams(-1, -2))
                addView(text(detail, 12f, muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            }
            bubble.put(card, height = -2)
        }
        if (voice) label.contentDescription = "语音 8 秒"
        if (role != "text") label.contentDescription = role
        if (role == "image") {
            label.visibility = View.GONE
            bubble.put(avatar(4), height = 84)
        }
        if (member) {
            label.setPadding(dp(9), 0, dp(9), 0)
            val skin = VipBubbleSkinView(activity).apply {
                background = rounded(tint("#BCE7D5", "#315B56"), 18, tint("#408E7A", "#88D7C6"))
            }
            bubble.addView(skin, 0, FrameLayout.LayoutParams(-1, -1).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            })
        }
        // The native member skin is a fixed artwork layer. Its match-parent child
        // must not become the height of a wrap-content synthetic row.
        row.put(bubble, width, if (member) 49 else -2, top = if (self) 7 else 19,
            start = if (self) 0 else 62, end = if (self) 62 else 0,
            gravity = if (self) Gravity.END else Gravity.START)
        messages += MessageRow(row, bubble, label, self, member)
    }

    private fun text(value: String, size: Float, color: Int = ink) = TextView(activity).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(color)
    }

    private fun avatar(index: Int) = FixtureAvatarImageView(activity).apply {
        setImageDrawable(FixtureGlyph(index, ink, true))
        contentDescription = "头像"
    }

    private fun glyph(label: String, index: Int, color: Int) = ImageView(activity).apply {
        setImageDrawable(FixtureGlyph(index, color, false))
        contentDescription = label
        if (label in setOf("返回", "聊天设置", "添加", "表情", "更多")) setOnClickListener {}
    }

    fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(2), stroke)
    }

    private fun tint(light: String, dark: String) = Color.parseColor(if (this.dark) dark else light)
    fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).roundToInt()

    fun FrameLayout.put(view: View, width: Int = -1, height: Int = -1, start: Int = 0,
                        top: Int = 0, end: Int = 0, bottom: Int = 0,
                        gravity: Int = Gravity.TOP or Gravity.START) {
        addView(view, FrameLayout.LayoutParams(if (width < 0) width else dp(width),
            if (height < 0) height else dp(height), gravity).apply {
            setMargins(dp(start), dp(top), dp(end), dp(bottom))
        })
    }

    class FixtureAvatarImageView(activity: Activity) : ImageView(activity)
    class FixtureAvatarContainer(activity: Activity) : FrameLayout(activity)
    class AIOReplyTextView(activity: Activity) : TextView(activity)
    class BubbleLayoutCompatPress(activity: Activity) : FrameLayout(activity)
    class VipBubbleSkinView(activity: Activity) : View(activity)
    class AIONickTextView(activity: Activity) : TextView(activity)

    private class FixtureGlyph(private val index: Int, private val color: Int, private val avatar: Boolean) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
            if (avatar) {
                val colors = intArrayOf(0xFFA3C7DA.toInt(), 0xFFCABBEB.toInt(), 0xFFB7DCC6.toInt(),
                    0xFFE9BB9F.toInt(), 0xFFF2DA99.toInt(), 0xFFBCD1EE.toInt())
                paint.color = colors[index % colors.size]
                canvas.drawCircle(12f, 12f, 12f, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(12f, 10f, 4f, paint)
                canvas.drawArc(RectF(4f, 12f, 20f, 24f), 180f, 180f, true, paint)
            } else {
                paint.color = color
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.65f
                paint.strokeCap = Paint.Cap.ROUND
                when (index) {
                    0 -> {
                        canvas.drawRoundRect(9f, 3f, 15f, 15f, 3f, 3f, paint)
                        canvas.drawArc(5f, 7f, 19f, 20f, 0f, 180f, false, paint)
                        canvas.drawLine(12f, 20f, 12f, 23f, paint)
                    }
                    1, 2 -> {
                        canvas.drawRoundRect(3f, 4f, 21f, 20f, 2f, 2f, paint)
                        if (index == 2) canvas.drawCircle(12f, 12f, 4f, paint)
                        else {
                            canvas.drawCircle(15f, 9f, 1.5f, paint)
                            canvas.drawLine(4f, 17f, 10f, 11f, paint)
                            canvas.drawLine(10f, 11f, 17f, 19f, paint)
                        }
                    }
                    3 -> {
                        canvas.drawRoundRect(5f, 3f, 19f, 21f, 2f, 2f, paint)
                        canvas.drawArc(5f, 6f, 19f, 14f, 0f, 180f, false, paint)
                    }
                    4, 5 -> {
                        canvas.drawCircle(12f, 12f, 9f, paint)
                        if (index == 4) {
                            canvas.drawArc(7f, 9f, 17f, 17f, 0f, 180f, false, paint)
                            canvas.drawPoint(9f, 9f, paint)
                            canvas.drawPoint(15f, 9f, paint)
                        } else {
                            canvas.drawLine(7f, 12f, 17f, 12f, paint)
                            canvas.drawLine(12f, 7f, 12f, 17f, paint)
                        }
                    }
                    6 -> {
                        canvas.drawLine(15f, 4f, 7f, 12f, paint)
                        canvas.drawLine(7f, 12f, 15f, 20f, paint)
                    }
                    else -> for (y in listOf(5f, 12f, 19f)) canvas.drawCircle(12f, y, 1f, paint)
                }
                paint.style = Paint.Style.FILL
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
