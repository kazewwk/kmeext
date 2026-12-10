package io.github.kazewwk.kmeext.adapter.qq

import io.github.kazewwk.kmeext.adapter.qq.QqFinders.AIO
import io.github.kazewwk.kmeext.adapter.qq.QqFinders.MOBILE
import io.github.kazewwk.kmeext.adapter.qq.QqFinders.NT
import io.github.kazewwk.kmeext.engine.PageRule
import io.github.kazewwk.kmeext.engine.PageRules
import io.github.kazewwk.kmeext.engine.TransparencySpec
import io.github.kazewwk.kmeext.theme.RuleMatch

internal object QqPages {
    const val SPLASH = "$MOBILE.activity.SplashActivity"
    const val PUBLIC = "$MOBILE.activity.QPublicFragmentActivity*"
    const val TAB_HOST = "$MOBILE.widget.QQTabHost"
    const val TAB_LAYOUT = "$MOBILE.widget.QQTabLayout"
    const val TAB_FRAME = "$MOBILE.tab.TabFrameLayout"
    const val HOME_LIST = "$NT.chats.view.ClipSkinnableRecycleView"
    const val CHAT_ROOT = "com.tencent.aio.part.fitwindow.vb.FitSystemWindowVB"
    const val CHAT_LIST = "com.tencent.aio.widget.bounce.AIORefreshLayout"
    const val CHAT_EDIT = "$AIO.input.edit.AIOEditText"
    const val NOTIFICATION_LIST = "$AIO.notification.newlist.AIONotificationScrollLayout"
    const val NOTIFICATION_LIST_LEGACY = "$AIO.notification.list.AIONotificationScrollLayout"
    const val CHAT_TITLE = "$AIO.widget.AIOTitleRelativeLayout"
    const val INPUT_ICONS = "$NT.aio.shortcutbar.PanelIconLinearLayout"
    const val MORE_PANEL = "com.tencent.input.base.panelcontainer.PanelFrameLayout"
    const val HONG_BAO_REFRESH = QqFinders.HONG_BAO_REFRESH
    const val PULL_REFRESH_HEADER = "$NT.chats.view.ConversationPullRefreshHeaderView"
    const val ANIM_REFRESH_HEADER = "$NT.chats.view.AnimRefreshHeaderView"
    const val LOGIN_ROOT = "$MOBILE.widget.InputMethodRelativeLayout"
    const val LOGIN_ACCOUNT_FIELD = "$MOBILE.widget.NewStyleDropdownView"
    const val LOGIN_PASSWORD_FIELD = "$MOBILE.widget.PastablePwdEditText"
    const val LOGIN_ANIM_BUTTON = "$MOBILE.activity.registerGuideLogin.LoginAnimBtnView"
    const val DRAWER = "$MOBILE.widget.QQSettingMeFloatingViewV3"
    const val DRAWER_LEGACY = "$MOBILE.qqsettingme.BaseQQSettingMeView"
    const val DRAWER_STATUS = "$MOBILE.activity.aio.drawer.DrawerOnlineStatusView"
    const val DRAWER_FRAME = "$MOBILE.activity.recent.DrawerFrame"
    const val HOME_FRAME = "$MOBILE.activity.recent.cur.DragFrameLayout"
    const val TOP_TITLE = "$MOBILE.activity.home.view.TitleAreaHeadLayout"
    const val SECONDARY_NAV = "com.tencent.biz.qui.quisecnavbar.QUISecNavBar"

    const val HOME = "homeFrame"
    const val DRAWER_VISIBLE = "drawerVisible"
    const val STARTUP = "startupWidget"
    const val CHAT_VISIBLE = "chatVisible"
    const val GROUP_ASSISTANT = "groupAssistant"
    const val FORWARD_HISTORY = "$MOBILE.activity.MultiForwardActivity"

    val rules = PageRules(
        buildList {
            add(PageRule("login", SPLASH, "$MOBILE.login.*"))
            add(PageRule("login", SPLASH, "*LoginFragment"))
            add(PageRule("splash", SPLASH, STARTUP))
            add(PageRule("chat", SPLASH, CHAT_VISIBLE))
            add(PageRule("chat", SPLASH, "$NT.aio.SplashAIOFragment"))
            add(PageRule("chat", SPLASH, "$MOBILE.activity.ChatFragment"))
            add(PageRule("chat", SPLASH, "com.tencent.aio.main.fragment.ChatFragment"))
            add(PageRule("drawer", SPLASH, HOME, DRAWER_VISIBLE))
            add(PageRule("contacts", SPLASH, HOME, "contacts"))
            add(PageRule("discover", SPLASH, HOME, "discover"))
            add(PageRule("channel", SPLASH, HOME, "channel"))
            add(PageRule("main", SPLASH, HOME))
            add(PageRule("login", SPLASH))
            add(PageRule("settings", PUBLIC, "$MOBILE.setting.*"))
            add(PageRule("secondary", PUBLIC, GROUP_ASSISTANT))
            add(PageRule("secondary", PUBLIC, "*TroopAssistant*"))
            add(PageRule("excluded", PUBLIC, "*Scan*Fragment"))
            add(PageRule("excluded", PUBLIC, "*Gallery*Fragment"))
            add(PageRule("excluded", PUBLIC, "*Login*Fragment"))
            add(PageRule("other", PUBLIC))
            add(PageRule("secondary", FORWARD_HISTORY))
            add(PageRule("secondary", "$MOBILE.activity.*AssistantActivity"))
            add(PageRule("chat", "$MOBILE.activity.ChatActivity"))
            add(PageRule("chat", "com.tencent.aio.main.activity.ChatActivity"))
            add(PageRule("chat", "$NT.aio.activity.*ChatActivity"))
            add(PageRule("profile", "$MOBILE.profilecard.activity.FriendProfileCardActivity"))
            add(PageRule("other", "$MOBILE.activity.QQBrowserActivity"))
        },
        excluded = setOf("excluded", "com.tencent.av.ui.*", "$MOBILE.activity.*SplashLogin*",
            "$MOBILE.activity.*Login*", "$MOBILE.qrscan.*", "*CaptureActivity", "*ScannerActivity",
            "*PhotoListActivity", "*PhotoPreviewActivity", "*GalleryActivity", "*ImagePreviewActivity", "*VideoPreviewActivity",
            "*AIOGalleryActivity", "*AVActivity", "*VideoPlayerActivity", "*MiniChatActivity"),
    )

    val transparency = TransparencySpec(
        containers = mapOf(
            "main" to classes(TAB_FRAME, TAB_HOST, "androidx.viewpager2.widget.ViewPager2",
                "$MOBILE.activity.recent.DrawerFrame", "$MOBILE.activity.recent.cur.DragFrameLayout",
                QqFinders.LIST_BG, HOME_LIST, HONG_BAO_REFRESH, PULL_REFRESH_HEADER, ANIM_REFRESH_HEADER,
                QqFinders.TWO_LEVEL_HEADER, "$MOBILE.widget.CommonLoadingView") + ids("b9o", "r3d"),
            "chat" to classes("$CHAT_ROOT*", CHAT_LIST, CHAT_TITLE, MORE_PANEL,
                NOTIFICATION_LIST, NOTIFICATION_LIST_LEGACY) + ids("mko", "mxt"),
            "contacts" to classes(TAB_FRAME, TAB_HOST, "androidx.viewpager2.widget.ViewPager2",
                "$MOBILE.activity.recent.cur.DragFrameLayout", "$MOBILE.widget.CommonLoadingView") +
                ids("b8a", "b8c", "b8d", "x99", "xfk", "p40"),
            "discover" to classes(TAB_FRAME, TAB_HOST, "$MOBILE.activity.recent.cur.DragFrameLayout"),
            "channel" to classes(TAB_FRAME, TAB_HOST, "$MOBILE.activity.recent.cur.DragFrameLayout"),
            "drawer" to classes(DRAWER, DRAWER_LEGACY, "$MOBILE.settingme.QQSettingMeBackgroundView") +
                RuleMatch(srcName = "qui_common_bg_bottom_light_bg"),
            "secondary" to classes("com.tencent.aio.part.root.panel.mvx.widget.PanelContainer", SECONDARY_NAV) + ids("ckj"),
            "splash" to classes(QqFinders.SPLASH_WIDGET),
            "login" to classes(LOGIN_ROOT),
        ),
        excluded = rules.excluded.filterNot { '*' in it }.toSet(),
    )

    internal fun tab(tag: String?, pageClass: String? = null): String? {
        val value = tag?.lowercase().orEmpty()
        return when {
            value in setOf("contact", "contacts", "联系人") || pageClass?.contains("Contacts") == true -> "contacts"
            value in setOf("guild", "channel", "频道") || pageClass?.contains("GuildMainFrame") == true -> "channel"
            value in setOf("leba", "qzone", "discover", "动态", "空间", "qq空间") || pageClass?.endsWith(".Leba") == true -> "discover"
            value in setOf("conversation", "message", "messages", "消息") ||
                pageClass?.endsWith(".Conversation") == true -> "main"
            else -> null
        }
    }

    private fun classes(vararg names: String) = names.map { RuleMatch(className = it) }
    private fun ids(vararg names: String) = names.map { RuleMatch(id = it) }
}
