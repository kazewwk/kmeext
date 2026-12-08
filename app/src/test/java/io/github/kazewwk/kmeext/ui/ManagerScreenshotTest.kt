package io.github.kazewwk.kmeext.ui

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.LogEntry
import io.github.kazewwk.kmeext.manager.api.LogRepository
import io.github.kazewwk.kmeext.manager.api.PageDiagnostic
import io.github.kazewwk.kmeext.manager.api.KmeextManager
import kotlinx.coroutines.flow.flowOf
import io.github.kazewwk.kmeext.ui.preview.PreviewAssetLoading
import io.github.kazewwk.kmeext.ui.studio.StudioCategory
import io.github.kazewwk.kmeext.ui.studio.StudioScreen
import io.github.kazewwk.kmeext.ui.theme.AuroraBackground
import io.github.kazewwk.kmeext.ui.theme.KmeextTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.ExternalResource
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h915dp-420dpi")
class ManagerScreenshotTest {
    @get:Rule(order = 0)
    val displayRule = object : ExternalResource() {
        override fun before() {
            val display = RuntimeEnvironment.getApplication().getSystemService(DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY)
            shadowOf(display).apply {
                setRealWidth(1080)
                setRealHeight(2400)
                setWidth(1080)
                setHeight(2400)
            }
        }
    }

    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun studioDarkModeLight() = darkMode(false)
    @Test fun studioDarkModeDark() = darkMode(true)
    @Test fun studioColorsTopLight() = studioColorsTop(false)
    @Test fun studioColorsTopDark() = studioColorsTop(true)
    @Test fun conversionReportLight() = conversionReport(false)
    @Test fun conversionReportDark() = conversionReport(true)
    @Test fun conversionReportExpandedLight() = conversionReport(dark = false, expanded = true)
    @Test fun conversionReportExpandedDark() = conversionReport(dark = true, expanded = true)
    @Test fun themeDetailScrolledLight() = themeDetailScrolled(false)
    @Test fun themeDetailScrolledDark() = themeDetailScrolled(true)

    private fun darkMode(dark: Boolean) {
        studio(screenshotManager(), StudioCategory.COLORS, dark)
        val anchor = "深色模式"
        waitForText(anchor)
        compose.onNodeWithText(anchor).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("自动暗化").assertIsDisplayed()
        compose.onNodeWithText("与浅色相同").assertIsDisplayed()
        compose.onNodeWithText("只用背景图").assertIsDisplayed()
        shoot("studio-dark-mode", dark, "after")
    }

    private fun studioColorsTop(dark: Boolean) {
        studio(screenshotManager(), StudioCategory.COLORS, dark)
        waitForText("深色模式")
        compose.onNodeWithText("配色").assertIsDisplayed()
        compose.onNodeWithText("深色模式").assertIsDisplayed()
        compose.onNodeWithText("宿主切到深色时，背景加一层暗化，卡片和文字换成深色配色。").assertIsDisplayed()
        compose.onNodeWithText("标准颜色").assertIsDisplayed()
        shoot("studio-colors-dark-mode", dark)
    }

    private fun openConversionReport(dark: Boolean) {
        content(dark) {
            KmeextApp(
                screenshotManager(KMEER_FIXTURE),
                startDestination = Routes.themeDetail(KMEER_FIXTURE),
                animateBackground = false,
            )
        }
        waitForText("转换报告")
    }

    private fun conversionReport(dark: Boolean, expanded: Boolean = false) {
        openConversionReport(dark)
        val showReasons = "查看 1 项原因"
        compose.onAllNodesWithText(showReasons).assertCountEquals(2)
        if (expanded) {
            compose.onAllNodesWithText(showReasons)[0].performScrollTo().performClick()
            compose.onNodeWithText(showReasons).performScrollTo().performClick()
        }
        compose.onNodeWithText("信息").performScrollTo()
        compose.onNodeWithText("转换报告").assertIsDisplayed()
        compose.onNodeWithText("使用底包").assertIsDisplayed()
        compose.onNodeWithText("忽略").assertIsDisplayed()
        compose.onNodeWithText("未映射").assertIsDisplayed()
        if (expanded) {
            compose.onNodeWithText("列表复用同一行底，置顶状态使用标记").assertIsDisplayed()
            compose.onNodeWithText("主题和底包均缺少对应的素材文件").assertIsDisplayed()
        }
        shoot(if (expanded) "theme-detail-conversion-expanded" else "theme-detail-conversion", dark, "after")
    }

    private fun themeDetailScrolled(dark: Boolean) {
        openConversionReport(dark)
        // Bring the whole conversion card into view and scroll the cover away.
        compose.onNodeWithText("适用").performScrollTo()
        compose.onNodeWithText("转换报告").assertIsDisplayed()
        compose.onNodeWithText("未映射").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
        shoot("theme-detail-scrolled", dark)
    }

    @Test fun studioGlassLight() = glass(false)
    @Test fun studioGlassDark() = glass(true)
    @Test fun studioSakuraLight() = previews(SAKURA, "sakura", false)
    @Test fun studioSakuraDark() = previews(SAKURA, "sakura", true)
    @Test fun studioKmeerLight() = previews(KMEER_FIXTURE, "kmeer", false)
    @Test fun studioKmeerDark() = previews(KMEER_FIXTURE, "kmeer", true)
    @Test fun reportedHomeLight() = reportedHome(false)
    @Test fun reportedHomeDark() = reportedHome(true)
    @Test fun reportedLogsLight() = reportedLogs(false)
    @Test fun reportedLogsDark() = reportedLogs(true)
    @Test fun editedBubbleLight() = editedBubble(false)
    @Test fun editedBubbleDark() = editedBubble(true)
    @Test fun importSuccessLight() = importSuccess(false)
    @Test fun importSuccessDark() = importSuccess(true)
    @Test fun importFailureLight() = importFailure(false)
    @Test fun importFailureDark() = importFailure(true)
    @Test fun baseBuiltInLight() = detail(SAKURA, "built-in", "已内置", false)
    @Test fun baseBuiltInDark() = detail(SAKURA, "built-in", "已内置", true)
    @Test fun baseMissingLight() = detail(MISSING_BASE_THEME, "missing", "缺失", false)
    @Test fun baseMissingDark() = detail(MISSING_BASE_THEME, "missing", "缺失", true)
    @Test fun baseGroupLight() = baseGroup(false)
    @Test fun baseGroupDark() = baseGroup(true)
    @Test fun baseGroupExpandedLight() = baseGroup(dark = false, expanded = true)
    @Test fun baseGroupExpandedDark() = baseGroup(dark = true, expanded = true)


    private fun reportedHome(dark: Boolean) {
        content(dark) { KmeextApp(screenshotManager(reportedHosts = true), animateBackground = false) }
        compose.onNodeWithText("查看日志").assertIsDisplayed()
        compose.onNodeWithText("86/86").assertIsDisplayed()
        compose.onNodeWithText("37/39").assertIsDisplayed()
        shoot("home-sakura", dark)
        click("查看日志")
        waitForText("日志")
    }

    private fun reportedLogs(dark: Boolean) {
        val fake = screenshotManager()
        val manager = object : KmeextManager by fake {
            override val logs = object : LogRepository by fake.logs {
                override val diagnostics = flowOf(mapOf(HostApp.QQ to PageDiagnostic(
                    "chat", if (dark) PageDiagnostic.SnapshotView.DARK else PageDiagnostic.SnapshotView.LIGHT,
                    listOf(
                        PageDiagnostic.Layer("overlay", true, 1080, 2200),
                        PageDiagnostic.Layer("background", true, 1080, 2200),
                        PageDiagnostic.Layer("wallpaper", false, 0, 0),
                        PageDiagnostic.Layer("particles", true, 1080, 2200),
                        PageDiagnostic.Layer("decorations", false, 0, 0),
                        PageDiagnostic.Layer("touch", false, 0, 0),
                    ),
                    listOf("QQ 跳过输入栏样式：无法验证控件边界。"),
                    foreground = false,
                )))
                override suspend fun recent(app: HostApp?, limit: Int) = listOf(
                    LogEntry(1_764_900_000_000, HostApp.QQ, LogEntry.Level.WARN, "Kmeext",
                        "QQ 跳过输入栏样式：无法验证控件边界。"),
                    LogEntry(1_764_899_999_000, HostApp.WECHAT, LogEntry.Level.INFO, "Adapter",
                        "微信 8.0.80 · 已定位 37/39 项"),
                ).filter { app == null || it.app == app }.take(limit)
            }
        }
        content(dark) { KmeextApp(manager, startDestination = Routes.LOGS, animateBackground = false) }
        waitForText("当前页面诊断")
        waitForText("微信 8.0.80 · 已定位 37/39 项")
        shoot("logs-sakura", dark)
    }

    private fun editedBubble(dark: Boolean) {
        val manager = screenshotManager(editBubble = true)
        studio(manager, StudioCategory.BUBBLE, dark)
        waitForText("周末去看展吗？我买了两张票")
        compose.onNodeWithText("#F2C1D0").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("#30A46C")
        click("确定")
        compose.waitUntil(10_000) {
            manager.scheme.active.value.overrides.toString().contains("30A46C", ignoreCase = true)
        }
        waitForText("#30A46C")
        compose.onNodeWithText("我的").performScrollTo()
        val screenshot = shoot("studio-bubble-sakura", dark)
        val previewPixels = (0 until screenshot.width).sumOf { x ->
            (180 until 1150).count { y -> screenshot.getRGB(x, y) == 0xFF30A46C.toInt() }
        }
        assertTrue("The edited fill must appear in the phone preview", previewPixels > 400)
    }

    private fun importSuccess(dark: Boolean) {
        lateinit var colors: ColorScheme
        content(dark) {
            colors = MaterialTheme.colorScheme
            KmeextApp(screenshotManager(importSucceeds = true), startDestination = TopDestination.Library.route,
                animateBackground = false)
        }
        launchImport("file:///test/coast.zip")
        val message = "已导入“海岸微光”"
        waitForText(message)
        val image = shoot("import-success-fixture", dark)
        val bounds = compose.onNodeWithText(message).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        val width = bounds.width.toInt()
        val pixels = image.getRGB(bounds.left.toInt(), bounds.top.toInt(), width, bounds.height.toInt(), null, 0, width)
        val surface = colors.surfaceContainerHigh
        val ink = colors.onSurface
        assertTrue("Snackbar must render on the dialog surface", pixels.count { it == surface.toArgb() } > 100)
        assertTrue("Snackbar must render text in the dialog foreground", pixels.count { it == ink.toArgb() } > 100)
        val lighter = maxOf(surface.luminance(), ink.luminance())
        val darker = minOf(surface.luminance(), ink.luminance())
        val contrast = (lighter + 0.05) / (darker + 0.05)
        assertTrue("Snackbar text contrast was $contrast", contrast >= 4.5)
    }

    private fun launchImport(uri: String) {
        click("导入")
        click("导入主题文件")
        compose.runOnUiThread {
            val activity = shadowOf(compose.activity)
            val request = checkNotNull(activity.nextStartedActivityForResult)
            activity.receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(Uri.parse(uri)))
        }
    }

    private fun glass(dark: Boolean) {
        studio(screenshotManager(), StudioCategory.MATERIAL, dark)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("使用玻璃的部位").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("卡片").performScrollTo()
        compose.onNodeWithText("输入栏").assertIsOn().assertIsDisplayed()
        shoot("studio-glass-targets", dark)
    }

    private fun previews(theme: String, name: String, dark: Boolean) {
        studio(screenshotManager(theme), StudioCategory.BACKGROUND, dark)
        fun image(host: String, page: String, label: String, visibleText: String) {
            clickTab(label)
            waitForText(visibleText)
            shoot("studio-preview-$name-$host-$page", dark)
        }
        image("qq", "main", "消息", "设计小组")
        image("qq", "chat", "聊天", "周末去看展吗？我买了两张票")
        clickTab("微信")
        image("wechat", "main", "消息", "微信 (3)")
        image("wechat", "chat", "聊天", "周末去看展吗？我买了两张票")
    }

    private fun importFailure(dark: Boolean) {
        app(TopDestination.Library.route, dark)
        click("导入")
        click("导入主题文件")
        compose.runOnUiThread {
            val activity = shadowOf(compose.activity)
            val request = checkNotNull(activity.nextStartedActivityForResult)
            activity.receiveResult(request.intent, Activity.RESULT_OK,
                Intent().setData(Uri.parse("file:///test/broken.zip")))
        }
        waitForText("读取 ZIP 目录失败")
        shoot("import-failure-collapsed", dark)
        click("展开错误详情")
        compose.onNodeWithText(DIRECTORY_DETAIL).assertIsDisplayed()
        shoot("import-failure-expanded", dark)
        click("复制错误信息")
        compose.runOnUiThread {
            val clipboard = compose.activity.getSystemService(ClipboardManager::class.java)
            assertTrue(clipboard.primaryClip?.getItemAt(0)?.text.toString().endsWith(DIRECTORY_DETAIL))
        }
        click("收起错误详情")
        compose.onNodeWithText(DIRECTORY_DETAIL).assertDoesNotExist()
    }

    private fun detail(id: String, name: String, state: String, dark: Boolean) {
        app(Routes.themeDetail(id), dark)
        waitForText(state)
        shoot("theme-detail-base-$name", dark)
        if (id == MISSING_BASE_THEME) {
            compose.onNode(hasText("导入 Kmeer 适配包") and hasClickAction())
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            compose.waitUntil(10_000) { shadowOf(compose.activity).peekNextStartedActivityForResult() != null }
            compose.runOnUiThread {
                val request = checkNotNull(shadowOf(compose.activity).nextStartedActivityForResult)
                assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.action)
                assertTrue("application/zip" in request.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES).orEmpty())
            }
        }
    }

    private fun baseGroup(dark: Boolean, expanded: Boolean = false) {
        app(TopDestination.Library.route, dark)
        click("我的主题")
        compose.onNodeWithText("花翼").assertDoesNotExist()
        compose.onAllNodesWithTag("kmeer-base-cover", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("棱镜玻璃").assertIsDisplayed()
        val group = compose.onNode(hasText("Kmeer 兼容底包 · 7") and hasClickAction())
        if (expanded) {
            group.performClick()
            val modules = listOf("兔子", "花翼", "甜物语", "涩味清茶", "芙兰", "青空", "璃音")
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("kmeer-base-cover", useUnmergedTree = true).fetchSemanticsNodes().size == modules.size
            }
            for (module in modules) {
                compose.onNodeWithText(module).assertIsDisplayed()
            }
        } else {
            group.assertIsDisplayed()
        }
        shoot(if (expanded) "library-base-group-expanded" else "library-base-group", dark)
    }

    private fun studio(manager: KmeextManager, category: StudioCategory, dark: Boolean) {
        content(dark) {
            CompositionLocalProvider(LocalManager provides manager, LocalSnackbar provides SnackbarHostState()) {
                AuroraBackground(Modifier.fillMaxSize(), animate = false) { StudioScreen(category) }
            }
        }
        if (dark) compose.onNodeWithContentDescription("切换深浅色").performClick()
    }

    private fun app(start: String, dark: Boolean) = content(dark) {
        KmeextApp(screenshotManager(), startDestination = start, animateBackground = false)
    }

    private fun content(dark: Boolean, screen: @Composable () -> Unit) {
        compose.setContent { KmeextTheme(dark = dark, content = screen) }
    }

    private fun click(label: String) = compose.onNode(hasText(label) and hasClickAction()).performClick()

    private fun clickTab(label: String) = compose.onNode(
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab),
    ).performClick()

    private fun waitForText(label: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shoot(name: String, dark: Boolean, phase: String? = null): BufferedImage {
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.onAllNodes(SemanticsMatcher.expectValue(PreviewAssetLoading, true), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }
        compose.waitForIdle()
        assertEquals(420, compose.activity.resources.displayMetrics.densityDpi)
        val file = File("build/screenshots/$name-${if (dark) "dark" else "light"}.png")
        captureScreenRoboImage(file)
        if (phase != null) System.getenv("KMEEXT_STYLE_SHOTS")?.let { directory ->
            file.copyTo(File(directory, "$name-${if (dark) "dark" else "light"}-$phase.png"), overwrite = true)
        }
        val image = ImageIO.read(file)
        assertEquals(1080, image.width)
        assertEquals(2400, image.height)
        return image
    }
}
