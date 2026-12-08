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
import com.tencent.mobileqq.aio.notification.newlist.AIONotificationScrollLayout as ChatNotificationScrollLayout
import com.tencent.biz.qui.quipagetabbar.QUIPageTabBar
import com.tencent.aio.part.fitwindow.vb.FitSystemWindowVB
import com.tencent.aio.widget.bounce.AIORefreshLayout
import com.tencent.mobileqq.activity.aio.drawer.DrawerOnlineStatusView
import com.tencent.mobileqq.activity.home.chats.biz.MiniAppRefreshPart
import com.tencent.mobileqq.activity.contacts.base.HeaderScrollView
import com.tencent.mobileqq.activity.contacts.base.tabs.ContactsViewPager
import com.tencent.mobileqq.activity.home.view.TitleAreaHeadLayout
import com.tencent.mobileqq.activity.recent.cur.DragFrameLayout
import com.tencent.mobileqq.aio.input.AIOInputSendBtn
import com.tencent.mobileqq.aio.input.edit.AIOEditText
import com.tencent.mobileqq.aio.widget.AIOTitleRelativeLayout
import com.tencent.mobileqq.aio.widget.CommonTextView
import com.tencent.mobileqq.guild.mainframe.centerpanel.GuildMainFrameLayout
import com.tencent.biz.qui.quisecnavbar.QUISecNavBar
import com.tencent.mobileqq.aio.notification.list.AIONotificationScrollLayout
import com.tencent.mobileqq.splashad.SplashWidget
import com.tencent.mobileqq.springhb.widget.HongBaoSmartRefreshLayout
import com.tencent.mobileqq.widget.InputMethodRelativeLayout
import com.tencent.mobileqq.widget.NewStyleDropdownView
import com.tencent.mobileqq.widget.PastablePwdEditText
import com.tencent.mobileqq.widget.QQSettingMeFloatingViewV3
import com.tencent.mobileqq.widget.QQTabLayout
import com.tencent.mobileqq.widget.search.QUISearchBar
import com.tencent.qqnt.aio.shortcutbar.PanelIconLinearLayout
import com.tencent.qqnt.aio.widget.AIOMsgTextView
import com.tencent.qqnt.chats.view.ClipSkinnableRecycleView
import com.tencent.qqnt.chats.view.ConversationPullRefreshHeaderView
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
    var lastClickedHostControl: String? = null
    var nativeHomeAdd: View? = null
    val rows = mutableListOf<HomeRow>()
    val messages = mutableListOf<MessageRow>()
    var list: ViewGroup? = null
    var panel: FrameLayout? = null
    var miniApps: MiniAppRefreshPart? = null
    var miniAppsRefresh: HongBaoSmartRefreshLayout? = null
    var closeMiniApps: (() -> Unit)? = null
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
    val systemTips = mutableListOf<TextView>()
    val systemTip: TextView? get() = systemTips.firstOrNull()
    var todo: ChatNotificationScrollLayout? = null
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
            if (key == "conversation") item.contentDescription = "消息，5条未读"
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

    private class FixtureUnreadBadge(context: android.content.Context) : TextView(context)

    private fun conversations(page: FrameLayout, screen: String) {
        val area = TitleAreaHeadLayout(activity).apply { setBackgroundColor(paper) }
        val heading = text("消息", 22f).apply { gravity = Gravity.CENTER }
        title = heading
        page.put(area, height = 60)
        area.put(avatar(0).apply {
            contentDescription = "头像，南星"
        }, 38, 38, start = 15, top = 11)
        area.put(View(activity).apply {
            contentDescription = "账户及设置"
            setOnClickListener { lastClickedHostControl = "QQ侧栏" }
        }, 54, 60)
        area.put(heading, height = 60)
        val add = glyph("快捷入口", 5, ink).apply {
            setOnClickListener {
                check(isShown && width > 0 && height > 0 && getGlobalVisibleRect(android.graphics.Rect()))
                lastClickedHostControl = "QQ加号菜单"
            }
        }
        nativeHomeAdd = add
        area.put(add, 24, 24, gravity = Gravity.END, end = 17, top = 18)
        if (screen == "home-header-native") {
            area.put(glyph("消息盒子", 3, ink).apply {
                setOnClickListener { lastClickedHostControl = "QQ消息盒子" }
            }, 24, 24, gravity = Gravity.END, end = 52, top = 18)
        }

        val body = ClipSkinnableRecycleView(activity).apply { setBackgroundColor(paper) }
        list = body
        val refresh = HongBaoSmartRefreshLayout(activity).apply { setBackgroundColor(paper) }
        page.put(refresh, top = 60)
        refresh.put(body, top = if (screen == "home-pull") 77 else 0)
        val stack = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        body.put(stack)
        val search = QUISearchBar(activity).apply { setOnClickListener { lastClickedHostControl = "搜索" } }
        search.put(text("⌕  搜索", 14f, muted).apply {
            gravity = Gravity.CENTER
            background = rounded(secondary, 11)
        }, height = 32, start = 16, end = 16, top = 7)
        stack.addView(search, LinearLayout.LayoutParams(-1, dp(46)))
        val names = listOf("静物摄影", "沐雨", "山岚", "城市漫步", "小满", "纸飞机", "晚风", "天文社", "读书会")
        for ((index, name) in names.withIndex()) {
            val row = SwipeMenuLayout(activity).apply { setOnClickListener { lastClickedHostControl = name } }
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
            if (index == 4) fill.put(text("会员", 10f, tint("#855116", "#F8CA81")).apply {
                contentDescription = "增值身份"
            }, 32, 19, gravity = Gravity.END, top = 37, end = 12)
            if (screen == "home-n5" && index in 0..1) {
                val unread = FixtureUnreadBadge(activity).apply {
                    text = if (index == 0) "12" else "3"
                    textSize = 11f
                    contentDescription = if (index == 0) "未读数" else "免打扰"
                    setSingleLine()
                    gravity = Gravity.CENTER
                    setTextColor(ink)
                }
                fill.put(unread, 33, 20, gravity = Gravity.END, top = 43, end = 15)
            }
            val divider = View(activity).apply { setBackgroundColor(tint("#ECEEF1", "#3F4149")) }
            fill.put(divider, height = 1, gravity = Gravity.BOTTOM, start = 74)
            stack.addView(row, LinearLayout.LayoutParams(-1, dp(72)))
            rows += HomeRow(row, fill, avatar, label, index < 2, divider)
        }

        if (screen in setOf("home-pull", "home-n8")) {
            val pulling = ConversationPullRefreshHeaderView(activity).apply {
                setBackgroundColor(paper)
                if (screen == "home-n8") visibility = View.INVISIBLE
            }
            refresh.put(pulling, height = 74)
            pulling.put(glyph("刷新", 3, muted), 24, 24, top = 6, gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            pulling.put(text("松开刷新", 13f, muted).apply { gravity = Gravity.CENTER }, height = 36, top = 33)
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
            val item = LinearLayout(activity).apply {
                gravity = Gravity.CENTER
                orientation = LinearLayout.VERTICAL
                background = rounded(paper, 4)
                setOnClickListener { lastClickedHostControl = name }
            }
            item.addView(avatar(i + 2), LinearLayout.LayoutParams(dp(40), dp(40)))
            item.addView(text(name, 13f), LinearLayout.LayoutParams(-2, dp(24)))
            apps.addView(item, LinearLayout.LayoutParams(0, -1, 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            })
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
        if (screen == "home-n8") {
            miniAppsRefresh = refresh
            fun showPanel(open: Boolean) {
                val offset = if (open) dp(702).toFloat() else 0f
                header.layoutParams = header.layoutParams.apply { height = if (open) dp(752) else 0 }
                header.visibility = if (open) View.VISIBLE else View.INVISIBLE
                body.translationY = offset
                area.translationY = offset
            }
            closeMiniApps = { showPanel(false) }
            miniApps = MiniAppRefreshPart(activity, ::showPanel).also { refresh.releasePull = it::releasePull }
        }
    }

    data class ContactRow(val kind: QqContactRowKind, val view: ViewGroup, val name: TextView, val avatar: ImageView? = null)

    val contactRows = mutableListOf<ContactRow>()
    var contactGroups = false
        private set
    private var friendList: View? = null
    private var groupList: View? = null
    var contactTabs: QUIPageTabBar? = null
        private set

    fun showContactGroups(groups: Boolean) {
        contactGroups = groups
        friendList?.visibility = if (groups) View.GONE else View.VISIBLE
        groupList?.visibility = if (groups) View.VISIBLE else View.GONE
        contactTabs?.currentPosition = if (groups) 1 else 0
    }

    private fun contacts(page: FrameLayout) {
        title = text("联系人", 22f)
        page.put(checkNotNull(title), width = -2, height = 50, start = 18)
        val add = text("+", 24f).apply {
            gravity = Gravity.CENTER
            contentDescription = "添加好友"
            setOnClickListener { lastClickedHostControl = "添加好友" }
        }
        page.put(add, 48, 48, end = 12, gravity = Gravity.TOP or Gravity.END)
        val header = HeaderScrollView(activity).apply { setBackgroundColor(paper) }
        page.put(header, top = 50)
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        header.put(column)

        val nativeHeader = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        column.addView(nativeHeader, LinearLayout.LayoutParams(-1, -2))
        for (label in listOf("新朋友", "群通知")) {
            val action = FrameLayout(activity).apply { setOnClickListener { lastClickedHostControl = label } }
            action.put(text(label, 16f), start = 16)
            nativeHeader.addView(action, LinearLayout.LayoutParams(-1, dp(56)))
        }
        val tabContainer = FrameLayout(activity).apply { setBackgroundColor(secondary) }
        column.addView(tabContainer, LinearLayout.LayoutParams(-1, -2))
        val tabs = QUIPageTabBar(activity)
        contactTabs = tabs
        tabContainer.put(tabs, height = 56)
        listOf("分组", "群聊").forEachIndexed { index, label ->
            val tab = text(label, 16f).apply {
                contentDescription = label
                gravity = Gravity.CENTER
                setOnClickListener {
                    showContactGroups(index == 1)
                    lastClickedHostControl = label
                }
            }
            tabs.tabRow.addView(tab, LinearLayout.LayoutParams(-2, -1).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
            })
        }

        val pager = ContactsViewPager(activity).apply { setBackgroundColor(paper) }
        column.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))
        fun list(kind: QqContactRowKind, names: List<String>): View {
            val viewport = RecyclerView(activity)
            val stack = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            viewport.put(stack)
            val heading = FrameLayout(activity).apply { setBackgroundColor(secondary) }
            val headingLabel = text(if (kind == QqContactRowKind.FRIEND) "我的好友" else "我的群聊", 16f)
            heading.put(headingLabel, start = 32)
            stack.addView(heading, LinearLayout.LayoutParams(-1, dp(54)))
            contactRows += ContactRow(QqContactRowKind.HEADING, heading, headingLabel)
            names.forEachIndexed { index, name ->
                val row = FrameLayout(activity).apply {
                    setBackgroundColor(paper)
                    setOnClickListener { lastClickedHostControl = name }
                }
                val head = avatar(index)
                val label = text(name, 16f)
                if (kind == QqContactRowKind.FRIEND) {
                    row.put(head, 40, 40, start = 16)
                    (head.layoutParams as FrameLayout.LayoutParams).topMargin = (10.5f * activity.resources.displayMetrics.density).roundToInt()
                    row.put(label, height = 24, start = 68, top = 17)
                } else {
                    row.put(head, 40, 40, start = 16, gravity = Gravity.START or Gravity.CENTER_VERTICAL)
                    row.put(label, height = 26, start = 84, gravity = Gravity.START or Gravity.CENTER_VERTICAL)
                }
                stack.addView(row, LinearLayout.LayoutParams(-1, dp(60)))
                contactRows += ContactRow(kind, row, label, head)
            }
            if (kind == QqContactRowKind.GROUP) {
                val footer = FrameLayout(activity).apply {
                    setBackgroundColor(secondary)
                    setOnClickListener { lastClickedHostControl = "展示最近不活跃的群" }
                }
                val caption = text("展示最近不活跃的群", 17f)
                footer.put(caption, width = -2, height = 56, start = 32)
                stack.addView(footer, LinearLayout.LayoutParams(-1, dp(56)))
                contactRows += ContactRow(QqContactRowKind.INACTIVE, footer, caption)
            }
            pager.put(viewport)
            return viewport
        }

        friendList = list(QqContactRowKind.FRIEND, listOf("春山", "松果", "柏舟", "雾岛"))
        groupList = list(QqContactRowKind.GROUP, listOf("城市漫步", "天文社", "读书会"))
        showContactGroups(false)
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
        parent.put(drawer)
        fun launch(label: String) {
            lastClickedHostControl = label
            activity.startActivity(android.content.Intent("qq.fixture.drawer.$label").setPackage(activity.packageName))
        }
        val scrolling = ScrollView(activity).apply { setBackgroundColor(paper) }
        drawer.put(scrolling, bottom = 70)
        val body = LinearLayout(activity).apply {
            tag = "native-drawer-body"
            orientation = LinearLayout.VERTICAL
        }
        scrolling.addView(body, FrameLayout.LayoutParams(-1, -2))
        val profile = FrameLayout(activity).apply { tag = "native-drawer-profile" }
        body.addView(profile, LinearLayout.LayoutParams(-1, dp(226)))
        profile.put(avatar(0).apply {
            setOnClickListener { launch("个人资料") }
        }, 72, 72, start = 23, top = 32)
        profile.put(text("南星", 23f), height = 45, start = 24, top = 104)
        profile.put(text("个人资料", 14f).apply {
            setOnClickListener { launch("个人资料") }
        }, width = 92, height = 40, gravity = Gravity.TOP or Gravity.END, top = 37, end = 18)
        val status = DrawerOnlineStatusView(activity)
        status.put(text("在线 · 周末在路上", 13f, muted), height = 25)
        profile.put(status, height = 25, start = 24, top = 146)
        profile.put(text("编辑签名", 14f, muted).apply {
            setOnClickListener { launch("编辑签名") }
        }, width = 105, height = 36, start = 24, top = 180)
        profile.put(glyph("返回", 6, ink).apply {
            setOnClickListener { lastClickedHostControl = "返回"; drawer.visibility = View.INVISIBLE }
        }, width = 38, height = 32, end = 18, gravity = Gravity.TOP or Gravity.END)
        val sections = listOf(listOf("切换账号", "打卡", "扫一扫"), listOf("个性装扮", "我的会员"),
            listOf("发起群聊", "群聊", "QQ钱包", "文件", "收藏"))
        sections.forEachIndexed { index, section ->
            val group = LinearLayout(activity).apply {
                tag = "native-drawer-group-$index"
                orientation = LinearLayout.VERTICAL
            }
            body.addView(group, LinearLayout.LayoutParams(-1, -2))
            section.forEachIndexed { i, item ->
                val action = FrameLayout(activity).apply { setOnClickListener { launch(item) } }
                action.put(glyph(item, i, muted), 24, 24, start = 24, top = 12)
                action.put(text(item, 16f), height = 49, start = 66)
                group.addView(action, LinearLayout.LayoutParams(-1, dp(49)))
            }
        }
        val footer = LinearLayout(activity).apply { tag = "native-drawer-footer" }
        drawer.put(footer, height = 70, gravity = Gravity.BOTTOM)
        listOf("设置", "帮助").forEach { item ->
            val cell = FrameLayout(activity).apply { setOnClickListener { launch(item) } }
            cell.put(text(item, 16f).apply { gravity = Gravity.CENTER })
            footer.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    fun settings() {
        root.setBackgroundColor(paper)
        val header = FrameLayout(activity)
        root.put(header, height = 104, top = 24, start = 15, end = 15)
        header.put(glyph("返回", 6, ink).apply {
            setOnClickListener { lastClickedHostControl = "返回" }
        }, width = 42, height = 50, top = 20)
        header.put(text("设置", 20f), height = 50, start = 48, top = 20, end = 85)
        header.put(avatar(0).apply {
            setOnClickListener { lastClickedHostControl = "头像" }
        }, width = 56, height = 56, end = 10, top = 12, gravity = Gravity.TOP or Gravity.END)
    }

    fun login() {
        val form = InputMethodRelativeLayout(activity).apply { setBackgroundColor(paper) }
        root.put(form)
        val logo = glyph("QQ标志", 0, accent)
        form.put(logo, 144, 76, top = 119, gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        val account = NewStyleDropdownView(activity).apply { setBackgroundColor(secondary) }
        account.put(android.widget.EditText(activity).apply { hint = "QQ 号 / 手机号"; setSingleLine() })
        form.put(account, height = 56, start = 48, end = 48, top = 288)
        form.put(PastablePwdEditText(activity).apply {
            hint = "密码"
            setSingleLine()
            setTextColor(ink)
            setHintTextColor(muted)
            setPadding(dp(14), 0, dp(14), 0)
            setBackgroundColor(secondary)
        }, height = 56, start = 48, end = 48, top = 356)
        form.put(android.widget.Button(activity).apply {
            text = "登录"
            setOnClickListener { lastClickedHostControl = "登录" }
        }, height = 55, start = 90, end = 90, top = 451)
    }

    fun startup() {
        val splash = SplashWidget(activity).apply { setBackgroundColor(paper) }
        root.put(splash)
        splash.put(glyph("QQ", 0, accent), 88, 88, top = 210, gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP)
    }

    fun secondary(assistant: Boolean) {
        val heading = if (assistant) "群助手" else "转发的聊天记录"
        val bar = QUISecNavBar(activity).apply { setBackgroundColor(paper) }
        root.put(bar, height = 64)
        bar.put(text(heading, 21f).apply { gravity = Gravity.CENTER }, height = 64)
        bar.put(glyph("返回", 6, ink).apply {
            setOnClickListener { lastClickedHostControl = "返回" }
        }, 40, 48, start = 9, top = 8)
        val history = RecyclerView(activity).apply {
            setBackgroundColor(paper)
            isVerticalScrollBarEnabled = true
        }
        list = history
        root.put(history, top = 64)
        val items = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        history.put(items, height = -2)
        repeat(10) { i ->
            val row = SwipeMenuLayout(activity)
            row.put(avatar(i), 39, 39, start = 21, top = 16)
            row.put(text(if (assistant) listOf("静物摄影", "城市漫步", "读书会")[i % 3]
                else listOf("沐雨", "南星", "山岚")[i % 3], 17f), height = 35, start = 76, top = 7)
            row.put(text(if (assistant) "已收进群助手" else "明天下午在展馆入口见。", 13f, muted),
                height = 30, start = 76, top = 38)
            items.addView(row, LinearLayout.LayoutParams(-1, dp(75)))
        }
    }

    fun groupTodo() {
        chat(false)
        val timeline = chatRoot as FrameLayout
        val todo = AIONotificationScrollLayout(activity).apply { setBackgroundColor(paper) }
        timeline.put(todo, height = 194, start = 12, end = 12, top = 98)
        val body = FrameLayout(activity)
        todo.addView(body, FrameLayout.LayoutParams(-1, -1))
        body.put(text("群待办", 20f), height = 50, start = 20, top = 9)
        body.put(text("周六摄影活动报名", 17f), height = 52, start = 20, top = 62)
        body.put(text("周五 18:00 截止", 14f, muted), height = 42, start = 20, top = 115)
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
        // The real RecyclerView measures message children without a height cap in its scroll axis.
        val rows = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            }
        }
        val canvas = rows.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        messagesViewport.put(canvas, height = -2)
        val tip = text("今天 09:36 · 对方撤回了一条消息", 12f, if (fidelity) ink else muted).apply {
            gravity = Gravity.CENTER
        }
        systemTips += tip
        canvas.addView(tip, LinearLayout.LayoutParams(-1, dp(if (fidelity) 35 else 44)))
        if (stress) {
            val pressureTip = text(PressureContent.system, 12f, muted).apply { gravity = Gravity.CENTER }
            systemTips += pressureTip
            canvas.addView(pressureTip, LinearLayout.LayoutParams(-1, dp(28)))
            message(canvas, PressureContent.emoji, 168, true, role = "emoji")
            message(canvas, "引用回复", 228, false, role = "quote", detail = PressureContent.quote)
            message(canvas, PressureContent.file, 235, true, role = "file")
            message(canvas, "图片", 170, false, role = "image")
            message(canvas, "8″", 154, false, voice = true, voiceArtwork = voiceArtwork)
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
            message(canvas, "8″", 154, false, voice = true, voiceArtwork = voiceArtwork)
            message(canvas, "到啦！入口在左边。", 208, false, member = true)
            message(canvas, "看到了，马上来。", 176, true)
        }
        if (fullMatrix) {
            todo = ChatNotificationScrollLayout(activity).also { group ->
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

    private fun mapPreview(width: Int, height: Int = 49): ImageView {
        val bitmap = android.graphics.Bitmap.createBitmap(dp(width), dp(height), android.graphics.Bitmap.Config.ARGB_8888)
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
                        detail: String? = if (role == "file") "PDF · 128 KB" else null,
                        voiceArtwork: android.graphics.Bitmap? = null) {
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
                val description = if (role == "quote") AIOReplyTextView(activity).apply {
                    text = detail
                    textSize = 12f
                    setTextColor(muted)
                } else text(detail, 12f, muted)
                addView(description, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            }
            bubble.put(card, height = -2)
        }
        if (voice) {
            label.contentDescription = "语音 8 秒"
            voiceArtwork?.let {
                val play = android.graphics.drawable.BitmapDrawable(activity.resources, it).apply {
                    setBounds(0, 0, dp(24), dp(24))
                    setTint(ink)
                }
                label.setCompoundDrawablesRelative(play, null, null, null)
                label.compoundDrawablePadding = dp(8)
            }
        }
        if (role != "text") label.contentDescription = role
        if (role == "image") {
            label.visibility = View.GONE
            bubble.put(mapPreview(width - 18, 84), height = 84)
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
        val photo = role == "image"
        messages += MessageRow(row, bubble, label, self, member, nativeSkin = !photo && role != "file", photo = photo)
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
