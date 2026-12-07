package io.github.kazewwk.kmeext.adapter.wechat

import io.github.kazewwk.kmeext.engine.PageRule
import io.github.kazewwk.kmeext.engine.PageRules
import io.github.kazewwk.kmeext.engine.TransparencySpec
import io.github.kazewwk.kmeext.theme.RuleMatch

internal const val WECHAT = "com.tencent.mm"
internal const val LAUNCHER = "$WECHAT.ui.LauncherUI"
internal const val CHAT_ACTIVITY = "$WECHAT.ui.chatting.ChattingUI"
internal const val CHAT_FRAGMENT = "$WECHAT.ui.chatting.ChattingUIFragment"
internal const val FROSTED = "$WECHAT.ui.FrostedContentView"
internal const val MAIN_UI = "$WECHAT.ui.conversation.MainUIView"
internal const val PROFILE_UI = "$WECHAT.ui.ProfileDispatchTouchEventLayout"
internal const val CHAT_CONTENT = "$WECHAT.pluginsdk.ui.chat.ChattingContent"
internal const val CHAT_LAYOUT = "$WECHAT.pluginsdk.ui.chat.ChattingUILayout"
internal const val NESTED_BOUNCE = "$WECHAT.ui.widget.pulldown.NestedBounceView"
internal const val CONTACTS_LIST = "$WECHAT.view.recyclerview.WxRecyclerView"
internal const val BOTTOM_TAB = "$WECHAT.ui.LauncherUIBottomTabView"
internal const val CHAT_FOOTER = "$WECHAT.pluginsdk.ui.chat.ChatFooter"
internal const val CHAT_IMAGE_BG = "$WECHAT.ui.chatting.ChattingImageBGView"
internal const val BOUNCE = "$WECHAT.ui.widget.pulldown.WeUIBounceViewV2"
internal const val CONVERSATIONS = "$WECHAT.ui.conversation.ConversationListView"
internal const val CHAT_LIST = "$WECHAT.ui.chatting.view.MMChattingListView"
internal const val RECYCLER_VIEW = "androidx.recyclerview.widget.RecyclerView"
internal const val CONVERSATIONS_RECYCLER = "$WECHAT.ui.conversation.ConversationListRecyclerView"
internal const val DYNAMIC_BG = "$WECHAT.plugin.multitask.ui.bg.DynamicBgContainer"
internal const val GRADIENT_BG = "$WECHAT.dynamicbackground.view.GradientColorBackgroundView"
internal const val TASK_BOTTOM = "$WECHAT.plugin.taskbar.ui.TaskBarBottomView"
internal const val WX_PAGER = "$WECHAT.ui.mogic.WxViewPager"

internal object WechatRules {
    val tabPages = listOf("main", "contacts", "discover", "profile")

    val pages = PageRules(
        rules = listOf(
            PageRule("chat", LAUNCHER, fragment = CHAT_FRAGMENT, tab = "*"),
            PageRule("chat", LAUNCHER, fragment = CHAT_FRAGMENT),
            PageRule("chat", CHAT_ACTIVITY, includeSubclasses = true),
            PageRule("settings", "$WECHAT.plugin.setting.ui.setting_new.base.BaseSettingPrefUI", includeSubclasses = true),
            PageRule("settings", "$WECHAT.plugin.setting.ui.setting_new.base.BaseSettingUI", includeSubclasses = true),
            PageRule("settings", "$WECHAT.plugin.setting.ui.setting.SettingsUI", includeSubclasses = true),
            PageRule("moments", "$WECHAT.plugin.sns.ui.SnsTimeLineUI", includeSubclasses = true),
            PageRule("moments", "$WECHAT.plugin.sns.ui.improve.ImproveSnsTimelineUI", includeSubclasses = true),
            PageRule("splash", "$WECHAT.splash.SplashActivity", includeSubclasses = true),
            PageRule("splash", "$WECHAT.app.WeChatSplash*Activity"),
        ) + tabPages.mapIndexed { index, page -> PageRule(page, LAUNCHER, tab = index.toString()) }
            + listOf(
                PageRule("main", LAUNCHER),
                PageRule("secondary", "$WECHAT.ui.MMActivity", includeSubclasses = true),
                PageRule("secondary", "$WECHAT.ui.*UI"),
                PageRule("other", "$WECHAT.plugin.*UI"),
                PageRule("other", "$WECHAT.*Activity"),
            ),
        excluded = setOf(
            "$WECHAT.*ImageGalleryUI*", "$WECHAT.*GestureGalleryUI*", "$WECHAT.*SnsGalleryUI*",
            "$WECHAT.*ImagePreviewUI*", "$WECHAT.*MediaPreviewUI*", "$WECHAT.*VideoPlayerUI*",
            "$WECHAT.plugin.scanner.*", "$WECHAT.plugin.voip.ui.*", "$WECHAT.plugin.multitalk.ui.MultiTalkMainUI*",
            "$WECHAT.plugin.appbrand.ui.*", "$WECHAT.plugin.lite.ui.*", "$WECHAT.plugin.webview.ui.tools.*",
        ),
    )

    val transparency = TransparencySpec(
        containers = mapOf(
            "global" to listOf(RuleMatch(id = "content", depth = 0..5)),
            "main" to containers(FROSTED, WX_PAGER, BOUNCE, MAIN_UI, CONVERSATIONS, CONVERSATIONS_RECYCLER, DYNAMIC_BG, GRADIENT_BG, TASK_BOTTOM,
                "$WECHAT.ui.HomeUI\$FitSystemWindowLayoutView"),
            "contacts" to containers(FROSTED, WX_PAGER, BOUNCE, NESTED_BOUNCE),
            "discover" to containers(FROSTED, WX_PAGER, BOUNCE, NESTED_BOUNCE),
            "profile" to containers(FROSTED, WX_PAGER, BOUNCE, NESTED_BOUNCE, PROFILE_UI),
            "chat" to containers(FROSTED, WX_PAGER, BOUNCE, CHAT_LAYOUT, CHAT_CONTENT, CHAT_IMAGE_BG, CHAT_LIST),
        ),
    )

    private fun containers(vararg names: String) = names.map { RuleMatch(className = it) }
}
