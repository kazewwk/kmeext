package io.github.kazewwk.kmeext.ui

import android.hardware.display.DisplayManager
import android.net.Uri
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.kazewwk.kmeext.manager.api.*
import io.github.kazewwk.kmeext.ui.library.ScanContent
import io.github.kazewwk.kmeext.ui.library.ScanState
import io.github.kazewwk.kmeext.ui.studio.KmeerExportSheet
import io.github.kazewwk.kmeext.ui.studio.StudioScreen
import io.github.kazewwk.kmeext.ui.theme.AuroraBackground
import io.github.kazewwk.kmeext.ui.theme.KmeextTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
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
abstract class KmeerManagerCapture {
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

    fun app(dark: Boolean, route: String, manager: KmeextManager = moduleManager()) {
        compose.setContent { KmeextTheme(dark = dark) { KmeextApp(manager, route, animateBackground = false) } }
    }

    fun content(dark: Boolean, manager: KmeextManager = moduleManager(), screen: @Composable () -> Unit) {
        compose.setContent {
            KmeextTheme(dark = dark) {
                CompositionLocalProvider(LocalManager provides manager, LocalSnackbar provides SnackbarHostState()) {
                    AuroraBackground(Modifier.fillMaxSize(), animate = false, content = { screen() })
                }
            }
        }
    }

    fun click(label: String) = compose.onNode(hasText(label) and hasClickAction()).performClick()

    @OptIn(ExperimentalRoborazziApi::class)
    fun capture(name: String, dark: Boolean) {
        compose.waitForIdle()
        val directory = File(System.getenv("KMEEXT_MGR_SHOTS") ?: "build/screenshots/kmeer-manager")
        directory.mkdirs()
        val file = File(directory, "$name-${if (dark) "dark" else "light"}.png")
        captureScreenRoboImage(file)
        assertEquals(1080, ImageIO.read(file).width)
    }
}

class KmeerLibraryScreenshotTest : KmeerManagerCapture() {
    @Test fun modulesLight() = modules(false)
    @Test fun modulesDark() = modules(true)
    @Test fun usedModuleLight() = module(false, true)
    @Test fun usedModuleDark() = module(true, true)
    @Test fun unusedModuleLight() = module(false, false)
    @Test fun unusedModuleDark() = module(true, false)
    @Test fun importLight() = imports(false)
    @Test fun importDark() = imports(true)
    @Test fun scanLight() = scan(false)
    @Test fun scanDark() = scan(true)

    private fun modules(dark: Boolean) {
        app(dark, TopDestination.Library.route)
        compose.onNodeWithText("花翼").assertIsDisplayed()
        capture("modules", dark)
    }

    private fun module(dark: Boolean, active: Boolean) {
        app(dark, "module/${if (active) "hana" else "usagi"}")
        compose.onNodeWithText(if (active) "正在使用" else "使用此模块").assertIsDisplayed()
        capture(if (active) "module-active" else "module-inactive", dark)
    }

    private fun imports(dark: Boolean) {
        app(dark, TopDestination.Library.route)
        click("导入")
        compose.onNodeWithText("导入 DIY 工程").assertIsDisplayed()
        capture("import", dark)
    }

    private fun scan(dark: Boolean) {
        val manager = moduleManager()
        fun row(index: Int, name: String, author: String?, cover: String?, status: KmeerScanEntry.Status): KmeerScanEntry {
            val preview = manager.themes.themes.value.firstOrNull { it.id == cover }?.cover
                ?.let(manager.themes::openImage)?.use { it.readBytes() }
            return KmeerScanEntry(Uri.parse("content://fixture/scan/$index"), name, author, 3_840_000L + index * 190_000L,
                "sha$index", preview, status)
        }
        val entries = listOf(
            row(0, "花窗微光", "青禾", KmeerModule.HANA.baseId, KmeerScanEntry.Status.READY),
            row(1, "青空小记", "散步者", KmeerModule.BREEZE.baseId, KmeerScanEntry.Status.READY),
            row(2, "樱色来信", "纸页", KmeerModule.USAGI.baseId, KmeerScanEntry.Status.INSTALLED),
            row(3, "晚茶.cmo.png", null, null, KmeerScanEntry.Status.DAMAGED),
        )
        val state = ScanState("Cmoera", entries, setOf(entries.first().uri), checked = 12)
        content(dark, manager) { ScanContent(state, {}, {}, {}, {}, {}) }
        compose.onNodeWithText("文件损坏").assertIsDisplayed()
        compose.onNodeWithText("安装 1 个").assertIsDisplayed()
        capture("scan-results", dark)
    }
}

class KmeerLabScreenshotTest : KmeerManagerCapture() {
    @Test fun topLight() = lab(false)
    @Test fun topDark() = lab(true)
    @Test fun bottomLight() = lab(false, "bottom")
    @Test fun bottomDark() = lab(true, "bottom")
    @Test fun confirmLight() = lab(false, "confirm")
    @Test fun confirmDark() = lab(true, "confirm")
    @Test fun aboutLight() = about(false)
    @Test fun aboutDark() = about(true)

    private fun lab(dark: Boolean, position: String = "top") {
        app(dark, Routes.LAB)
        if (position != "top") {
            compose.onNodeWithText("防撤回（实验）").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("修复子主题").performScrollTo().assertIsDisplayed()
            if (position == "confirm") {
                click("防撤回（实验）")
                compose.onNodeWithText("开启防撤回").assertIsDisplayed()
            }
        } else {
            compose.onNodeWithText("高斯模糊").assertIsDisplayed()
        }
        capture(if (position == "confirm") "anti-revoke-confirm" else "lab-$position", dark)
    }

    private fun about(dark: Boolean) {
        app(dark, Routes.ABOUT)
        compose.onNodeWithText("致谢 Kmeer").assertIsDisplayed()
        capture("about", dark)
    }
}

class KmeerExportScreenshotTest : KmeerManagerCapture() {
    @Test fun passedLight() = export(false, false)
    @Test fun passedDark() = export(true, false)
    @Test fun warningsLight() = export(false, true)
    @Test fun warningsDark() = export(true, true)

    private fun export(dark: Boolean, warnings: Boolean) {
        val manager = moduleManager()
        val checks = listOf(
            KmeerExportCheck("必要素材", KmeerExportCheck.Status.PASSED),
            KmeerExportCheck("资源大小", KmeerExportCheck.Status.PASSED),
            KmeerExportCheck("宿主模块", KmeerExportCheck.Status.PASSED, "花翼"),
            KmeerExportCheck("混搭资格", KmeerExportCheck.Status.PASSED),
            KmeerExportCheck("无法导出的 Kmeext 效果",
                if (warnings) KmeerExportCheck.Status.WARNING else KmeerExportCheck.Status.PASSED,
                if (warnings) "玻璃材质、粒子" else null),
        )
        val exporter = object : KmeerExporter {
            override suspend fun check(scheme: Scheme) = checks
            override suspend fun export(scheme: Scheme, target: Uri, onProgress: (Float) -> Unit) = Result.success(Unit)
        }
        content(dark, manager) {
            StudioScreen()
            KmeerExportSheet(manager.scheme.active.value, exporter) {}
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("导出 .cmo.png").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("导出 .cmo.png").assertIsDisplayed()
        capture(if (warnings) "export-warning" else "export-passed", dark)
    }
}

private fun moduleManager(): KmeextManager {
    val original = screenshotManager(KmeerModule.HANA.baseId)
    val h = original.themes.themes.value.first { it.id == KmeerModule.HANA.baseId }
    val children = listOf(
        h.copy(id = "sample.hana.paper", name = "花窗微光", author = "青禾", kind = ThemeKind.SUB, builtIn = false,
            parentId = h.id, origin = ThemeOrigin.KMEER),
        h.copy(id = "sample.hana.cloud", name = "花翼晴日", author = "云朵", kind = ThemeKind.SUB, builtIn = false,
            parentId = h.id, origin = ThemeOrigin.KMEER),
    )
    runBlocking {
        original.scheme.update { it.copy(baseId = h.id, layers = listOf(MixLayer(children.first().id))) }
    }
    return object : KmeextManager by original {
        override val themes = object : ThemeLibrary by original.themes {
            override val themes = kotlinx.coroutines.flow.MutableStateFlow(original.themes.themes.value + children)
        }
    }
}
