package io.github.kazewwk.velum.ui

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.kazewwk.velum.manager.api.VelumManager
import io.github.kazewwk.velum.ui.preview.PreviewAssetLoading
import io.github.kazewwk.velum.ui.studio.StudioCategory
import io.github.kazewwk.velum.ui.studio.StudioScreen
import io.github.kazewwk.velum.ui.theme.AuroraBackground
import io.github.kazewwk.velum.ui.theme.VelumTheme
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
    @Test fun conversionReportLight() = conversionReport(false)
    @Test fun conversionReportDark() = conversionReport(true)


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

    private fun conversionReport(dark: Boolean) {
        content(dark) { VelumApp(screenshotManager(KMEER_FIXTURE), startDestination = Routes.themeDetail(KMEER_FIXTURE), animateBackground = false) }
        waitForText("真正未映射")
        compose.onAllNodesWithText("查看原因")[0].performScrollTo().performClick()
        compose.onNodeWithText("查看原因").performScrollTo().performClick()
        compose.onNodeWithText("主题和底包均缺少对应的素材文件").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("使用底包").assertIsDisplayed()
        shoot("theme-detail-conversion", dark, "after")
    }

    @Test fun studioGlassLight() = glass(false)
    @Test fun studioGlassDark() = glass(true)
    @Test fun studioSakuraLight() = previews(SAKURA, "sakura", false)
    @Test fun studioSakuraDark() = previews(SAKURA, "sakura", true)
    @Test fun studioKmeerLight() = previews(KMEER_FIXTURE, "kmeer", false)
    @Test fun studioKmeerDark() = previews(KMEER_FIXTURE, "kmeer", true)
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

    private fun studio(manager: VelumManager, category: StudioCategory, dark: Boolean) {
        content(dark) {
            CompositionLocalProvider(LocalManager provides manager, LocalSnackbar provides SnackbarHostState()) {
                AuroraBackground(Modifier.fillMaxSize(), animate = false) { StudioScreen(category) }
            }
        }
        if (dark) compose.onNodeWithContentDescription("切换深浅色").performClick()
    }

    private fun app(start: String, dark: Boolean) = content(dark) {
        VelumApp(screenshotManager(), startDestination = start, animateBackground = false)
    }

    private fun content(dark: Boolean, screen: @Composable () -> Unit) {
        compose.setContent { VelumTheme(dark = dark, content = screen) }
    }

    private fun click(label: String) = compose.onNode(hasText(label) and hasClickAction()).performClick()

    private fun clickTab(label: String) = compose.onNode(
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab),
    ).performClick()

    private fun waitForText(label: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shoot(name: String, dark: Boolean, phase: String? = null) {
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.onAllNodes(SemanticsMatcher.expectValue(PreviewAssetLoading, true), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }
        compose.waitForIdle()
        assertEquals(420, compose.activity.resources.displayMetrics.densityDpi)
        val file = File("build/screenshots/$name-${if (dark) "dark" else "light"}.png")
        captureScreenRoboImage(file)
        if (phase != null) System.getenv("VELUM_STYLE_SHOTS")?.let { directory ->
            file.copyTo(File(directory, "$name-${if (dark) "dark" else "light"}-$phase.png"), overwrite = true)
        }
        val image = ImageIO.read(file)
        assertEquals(1080, image.width)
        assertEquals(2400, image.height)
    }
}
