package io.github.kazewwk.kmeext.ui

import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import io.github.kazewwk.kmeext.ui.home.HomeScreen
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import io.github.kazewwk.kmeext.manager.api.KmeerScanEntry
import io.github.kazewwk.kmeext.manager.api.KmeerModule
import io.github.kazewwk.kmeext.ui.library.ScanContent
import io.github.kazewwk.kmeext.ui.library.ScanState
import io.github.kazewwk.kmeext.ui.settings.AboutScreen
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagerInteg3ScreenshotTest : KmeerManagerCapture() {
    @Test fun drawerIntentDestinationOpensTheSelectedThemeModule() {
        app(false, Routes.module(KmeerModule.HANA), screenshotManager())
        compose.onAllNodesWithText("花翼")[0].assertIsDisplayed()
    }

    @Test fun elderlyHomeLight() {
        content(false, screenshotManager(reportedHosts = true, elderlyQq = true)) { HomeScreen({}, {}, {}) }
        compose.onNodeWithText("透明背景已暂停").assertIsDisplayed()
        compose.onNodeWithText("QQ 处于长辈模式").assertIsDisplayed()
        val recovery = compose.onNodeWithText("关闭长辈模式即可恢复。", substring = true)
        recovery.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        recovery.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val text = layouts.single()
        assertTrue("The complete recovery instruction fits in two lines",
            text.lineCount <= 2 && (0 until text.lineCount).none(text::isLineEllipsized))
        capture("manager-home-elderly", false)
    }

    @Test fun aboutAndLicensesLight() {
        content(false) { AboutScreen {} }
        compose.onNodeWithText("帮助与关于").assertIsDisplayed()
        capture("manager-about", false)
        click("第三方许可")
        compose.onNodeWithText("第三方许可").assertIsDisplayed()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Realm Java").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Realm Java").assertIsDisplayed()
        compose.onNodeWithText("Realm Core").assertIsDisplayed()
        compose.onNodeWithText("OpenSSL").assertIsDisplayed()
        capture("manager-licenses", false)
    }

    @Test fun scanAllStatusesLight() {
        val rows = listOf(
            "花窗微光" to KmeerScanEntry.Status.READY,
            "青空小记" to KmeerScanEntry.Status.INSTALLED,
            "晚茶.cmo.png" to KmeerScanEntry.Status.DAMAGED,
            "晚霞手记" to KmeerScanEntry.Status.CONFLICT,
            "旧信箱.cmo.png" to KmeerScanEntry.Status.UNREADABLE,
            "樱色来信" to KmeerScanEntry.Status.MISSING_PARENT,
            "旅途留影.cmo.png" to KmeerScanEntry.Status.TOO_LARGE,
        ).mapIndexed { index, (name, status) ->
            KmeerScanEntry(Uri.parse("content://fixture/scan/$index"), name, null, 3_840_000L, "sha$index", null, status)
        }
        content(false) { ScanContent(ScanState("Cmoera", rows, setOf(rows.first().uri), checked = rows.size), {}, {}, {}, {}, {}) }
        for (label in listOf("已安装", "文件损坏", "版本冲突", "无法读取", "缺少依赖主题", "文件过大")) {
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        compose.onNodeWithText("取消全选").assertIsEnabled().assertIsDisplayed()
        capture("manager-scan-status", false)
    }
}
