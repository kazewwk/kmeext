package io.github.kazewwk.kmeext.adapter.qq

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class QqPageRulesTest(
    private val activity: String,
    private val fragment: String?,
    private val tab: String?,
    private val page: String?,
    private val excluded: Boolean,
) {
    @Test fun resolvesPageAndExclusion() {
        val rules = QqPages.rules
        assertEquals(page, rules.match(activity, fragment, tab))
        assertEquals(excluded, rules.excludes(activity, page))
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}, {1}, {2} → {3}")
        fun cases(): List<Array<Any?>> = listOf(
            arrayOf(QqPages.SPLASH, null, null, "login", false),
            arrayOf(QqPages.SPLASH, QqPages.STARTUP, null, "splash", false),
            arrayOf(QqPages.SPLASH, QqPages.HOME, null, "main", false),
            arrayOf(QqPages.SPLASH, QqPages.HOME, "main", "main", false),
            arrayOf(QqPages.SPLASH, QqPages.HOME, "contacts", "contacts", false),
            arrayOf(QqPages.SPLASH, QqPages.HOME, "discover", "discover", false),
            arrayOf(QqPages.SPLASH, QqPages.HOME, "channel", "channel", false),
            arrayOf(QqPages.SPLASH, QqPages.HOME, QqPages.DRAWER_VISIBLE, "drawer", false),
            arrayOf(QqPages.SPLASH, QqPages.CHAT_VISIBLE, QqPages.DRAWER_VISIBLE, "chat", false),
            arrayOf(QqPages.SPLASH, "com.tencent.mobileqq.login.fragment.AccountLoginFragment", "main", "login", false),
            arrayOf(QqPages.SPLASH, "com.tencent.mobileqq.login.relogin.fragment.ReLoginFragment", null, "login", false),
            arrayOf(QqPages.SPLASH, "com.tencent.qqnt.aio.SplashAIOFragment", null, "chat", false),
            arrayOf(QqPages.SPLASH, "com.tencent.mobileqq.activity.ChatFragment", null, "chat", false),
            arrayOf(QqPages.SPLASH, "com.tencent.aio.main.fragment.ChatFragment", null, "chat", false),
            arrayOf("com.tencent.aio.main.activity.ChatActivity", null, null, "chat", false),
            arrayOf("com.tencent.mobileqq.activity.ChatActivity", null, null, "chat", false),
            arrayOf("com.tencent.mobileqq.activity.MultiForwardActivity", null, null, "secondary", false),
            arrayOf("com.tencent.mobileqq.activity.QPublicFragmentActivity", "com.tencent.mobileqq.setting.main.MainSettingFragment", null, "settings", false),
            arrayOf("com.tencent.mobileqq.activity.QPublicFragmentActivity", QqPages.GROUP_ASSISTANT, null, "secondary", false),
            arrayOf("com.tencent.mobileqq.activity.QPublicFragmentActivity", "com.tencent.mobileqq.qrscan.ScanFragment", null, "excluded", true),
            arrayOf("com.tencent.mobileqq.activity.QPublicFragmentActivity", "com.tencent.mobileqq.other.OtherFragment", null, "other", false),
            arrayOf("com.tencent.mobileqq.profilecard.activity.FriendProfileCardActivity", null, null, "profile", false),
            arrayOf("com.tencent.mobileqq.activity.PhotoPreviewActivity", null, null, null, true),
            arrayOf("com.tencent.av.ui.VChatActivity", null, null, null, true),
            arrayOf("com.tencent.mobileqq.qrscan.QRScanActivity", null, null, null, true),
            arrayOf("com.tencent.mobileqq.activity.MinimalActivity", null, null, null, false),
        )
    }
}
