package io.github.kazewwk.kmeext.adapter.wechat

import org.junit.Assert.*
import org.junit.Test

class WechatRulesTest {
    private val pages = WechatRules.pages

    @Test fun launcherDefaultsToMain() = assertEquals("main", pages.match(LAUNCHER))
    @Test fun pagerZeroIsMain() = assertEquals("main", pages.match(LAUNCHER, tab = "0"))
    @Test fun pagerOneIsContacts() = assertEquals("contacts", pages.match(LAUNCHER, tab = "1"))
    @Test fun pagerTwoIsDiscover() = assertEquals("discover", pages.match(LAUNCHER, tab = "2"))
    @Test fun pagerThreeIsProfile() = assertEquals("profile", pages.match(LAUNCHER, tab = "3"))
    @Test fun invalidTabFallsBackToMain() = assertEquals("main", pages.match(LAUNCHER, tab = "4"))
    @Test fun embeddedChatWinsOverTab() = assertEquals("chat", pages.match(LAUNCHER, CHAT_FRAGMENT, "3"))
    @Test fun embeddedChatWithoutTab() = assertEquals("chat", pages.match(LAUNCHER, CHAT_FRAGMENT))
    @Test fun directChatActivity() = assertEquals("chat", pages.match(CHAT_ACTIVITY))
    @Test fun chatSubclassInDifferentPackage() = assertEquals("chat", pages.match(listOf("$WECHAT.special.Foo", CHAT_ACTIVITY)))
    @Test fun chatWithSimilarNameIsNotMatchedAsChat() =
        assertEquals("secondary", pages.match("$WECHAT.ui.chatting.variants.NoChattingUI"))
    @Test fun originalMomentsActivity() = assertEquals("moments", pages.match("$WECHAT.plugin.sns.ui.SnsTimeLineUI"))
    @Test fun improvedMomentsActivity() =
        assertEquals("moments", pages.match("$WECHAT.plugin.sns.ui.improve.ImproveSnsTimelineUI"))
    @Test fun settingsPage() = assertEquals("settings", pages.match("$WECHAT.plugin.setting.ui.setting.SettingsUI"))
    @Test fun settingsSubclass() = assertEquals("settings", pages.match(listOf(
        "$WECHAT.plugin.Example", "$WECHAT.plugin.setting.ui.setting_new.base.BaseSettingPrefUI",
    )))
    @Test fun splashActivity() = assertEquals("splash", pages.match("$WECHAT.app.WeChatSplashActivity"))
    @Test fun splashFallback() = assertEquals("splash", pages.match("$WECHAT.app.WeChatSplashFallbackActivity"))
    @Test fun recognizedSecondary() = assertEquals("secondary", pages.match("$WECHAT.ui.SomeDetailUI"))
    @Test fun recognizedOther() = assertEquals("other", pages.match("$WECHAT.plugin.SomeDetailUI"))
    @Test fun unknownPageUsesEngineFallback() = assertNull(pages.match("partner.example.Page"))
    @Test fun galleryIsExcluded() = assertTrue(pages.excludes("$WECHAT.ui.chatting.gallery.ImageGalleryUI", "secondary"))
    @Test fun scannerIsExcluded() = assertTrue(pages.excludes("$WECHAT.plugin.scanner.ui.BaseScanUI", "other"))
    @Test fun videoCallIsExcluded() = assertTrue(pages.excludes("$WECHAT.plugin.voip.ui.VideoActivity", "other"))
    @Test fun miniProgramIsExcluded() = assertTrue(pages.excludes("$WECHAT.plugin.appbrand.ui.AppBrandUI1", "other"))
    @Test fun miniProgramChatStillUsesChatStyle() = assertFalse(pages.excludes("$WECHAT.ui.chatting.variants.AppBrandChattingUI", "chat"))
    @Test fun onlyMainProcessIsSelected() {
        val adapter = WechatAdapter()
        assertTrue(adapter.wantsProcess(WECHAT))
        assertFalse(adapter.wantsProcess("$WECHAT:push"))
        assertFalse(adapter.wantsProcess("$WECHAT:appbrand0"))
        assertFalse(adapter.wantsProcess("com.tencent.mobileqq"))
    }
}
