package io.github.kazewwk.kmeext.ui

import android.hardware.display.DisplayManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import org.robolectric.shadows.ShadowContentResolver
import android.net.Uri
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.*
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.ui.library.KmeerScanScreen
import io.github.kazewwk.kmeext.ui.library.ScanModel
import io.github.kazewwk.kmeext.ui.library.ScanContent
import io.github.kazewwk.kmeext.ui.library.ScanState
import io.github.kazewwk.kmeext.ui.studio.KmeerExportSheet
import io.github.kazewwk.kmeext.ui.studio.StudioScreen
import io.github.kazewwk.kmeext.ui.theme.AuroraBackground
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.KmeextTheme
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    fun capture(name: String, dark: Boolean) =
        captureFile("$name-${if (dark) "dark" else "light"}.png")

    @OptIn(ExperimentalRoborazziApi::class)
    fun captureFile(filename: String) {
        compose.waitForIdle()
        val directory = File(System.getenv("KMEEXT_MGR_SHOTS") ?: "build/screenshots/kmeer-manager")
        directory.mkdirs()
        val file = File(directory, filename)
        captureScreenRoboImage(file)
        assertEquals(1080, ImageIO.read(file).width)
    }
}

class KmeerLibraryScreenshotTest : KmeerManagerCapture() {
    @Test fun modulesLight() = modules(false)
    @Test fun modulesDark() = modules(true)
    @Test fun usedModuleLight() = module(false, true)
    @Test fun usedModuleDark() = module(true, true)
    @Test fun themeDetailLight() = themeDetail(false)
    @Test fun themeDetailDark() = themeDetail(true)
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
        val manager = moduleManager(extraChildren = if (active) 4 else 0)
        app(dark, "module/${if (active) "hana" else "usagi"}", manager)
        if (active) {
            compose.onNodeWithText("正在使用").assertIsDisplayed().assertHasNoClickAction()
            compose.onNode(hasText("使用此模块") and hasClickAction()).assertDoesNotExist()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("K").fetchSemanticsNodes().isEmpty() }
            capture("module-active", dark)

            val distance = with(Density(compose.activity.resources.displayMetrics.density)) { 400.dp.toPx() }
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy))
                .performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> assertTrue(scroll(0f, distance)) }
            compose.onNodeWithText("Kmeer 兼容底包 ·", substring = true).assertIsNotDisplayed()
            compose.onNodeWithContentDescription("返回").assertIsDisplayed()
            capture("module-active-scrolled", dark)
        } else {
            compose.onNode(hasText("使用此模块") and hasClickAction()).assertIsDisplayed().assertIsEnabled()
        }
    }

    private fun themeDetail(dark: Boolean) {
        val fixture = screenshotManager(KMEER_FIXTURE)
        val manager = object : KmeextManager by fixture {
            override val themes = object : ThemeLibrary by fixture.themes {
                override suspend fun details(id: String) = fixture.themes.details(id)?.let { details ->
                    details.copy(summary = details.summary.copy(cover = ImageRef.ThemeAsset(id, "assets/coast.png")))
                }
            }
        }
        app(dark, Routes.themeDetail(KMEER_FIXTURE), manager)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("海岸微光").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("海岸微光").onFirst().assertIsDisplayed()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("海").fetchSemanticsNodes().isEmpty() }
        capture("theme-detail", dark)

        compose.onNodeWithText("适用").performScrollTo().assertIsDisplayed()
        val scrollRange = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(scrollRange.value() > 0f)
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
        capture("theme-detail-scrolled", dark)
    }

    private fun imports(dark: Boolean) {
        app(dark, TopDestination.Library.route)
        click("导入")
        compose.onNodeWithText("导入 DIY 工程").assertIsDisplayed()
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
            row(0, "花窗微光", "青禾", KmeerModule.HANA.baseId, KmeerScanEntry.Status.READY).copy(
                alternatives = listOf(Uri.parse("content://fixture/scan/copy")),
            ),
            row(1, "青空小记", "散步者", KmeerModule.BREEZE.baseId, KmeerScanEntry.Status.READY),
            row(2, "樱色来信", "纸页", KmeerModule.USAGI.baseId, KmeerScanEntry.Status.INSTALLED),
            row(3, "晚茶.cmo.png", null, null, KmeerScanEntry.Status.DAMAGED),
            row(4, "晚霞手记", "散步者", KmeerModule.OCHA.baseId, KmeerScanEntry.Status.CONFLICT),
            row(5, "旧信箱.cmo.png", null, null, KmeerScanEntry.Status.UNREADABLE),
        )
        val state = ScanState("Cmoera", entries, setOf(entries.first().uri), checked = 12)
        content(dark, manager) { ScanContent(state, {}, {}, {}, {}, {}) }
        compose.onNodeWithText("已安装").assertIsDisplayed()
        compose.onNodeWithText("文件损坏").assertIsDisplayed()
        compose.onNodeWithText("版本冲突").assertIsDisplayed()
        compose.onNodeWithText("无法读取").assertIsDisplayed()
        compose.onNodeWithText("另有 1 个相同文件", substring = true).assertIsDisplayed()
        compose.onNode(hasText(entries[0].name) and hasClickAction()).assertIsEnabled().assertIsOn()
        compose.onNode(hasText(entries[1].name) and hasClickAction()).assertIsEnabled().assertIsOff()
        for (entry in entries.drop(2)) {
            compose.onNode(hasText(entry.name) and hasClickAction()).assertDoesNotExist()
        }
        compose.onNodeWithText("安装 1 个").assertIsDisplayed()
        capture("scan-results", dark)
    }
    @Test
    fun groupsDuplicatesAndKeepsOldAccessUntilReplacementCanBeEnumerated() {
        val provider = ScanTreeFixture()
        ShadowContentResolver.registerProviderInternal("scan-fixtures", provider)
        val context = RuntimeEnvironment.getApplication()
        val good = DocumentsContract.buildTreeDocumentUri("scan-fixtures", "good")
        val bad = DocumentsContract.buildTreeDocumentUri("scan-fixtures", "bad")
        val prefs = context.getSharedPreferences("kmeer-scan", Context.MODE_PRIVATE)
        prefs.edit().putString("directory", good.toString()).commit()
        val original = moduleManager()
        val library = object : ThemeLibrary by original.themes {
            override suspend fun inspectKmeer(source: Uri, name: String, size: Long) =
                KmeerScanEntry(source, name, null, size, "same-content", null, KmeerScanEntry.Status.READY)
        }
        val model = ScanModel()
        content(false, original) { }
        compose.runOnIdle { model.scan(context, library, good, persist = false) }
        compose.waitUntil(10_000) { model.ui.value.checked == 2 && !model.ui.value.scanning }
        assertEquals(1, model.ui.value.entries.size)
        assertEquals(1, model.ui.value.entries.single().alternatives.size)
        compose.runOnIdle { model.scan(context, library, bad, persist = true) }
        compose.waitUntil(10_000) { model.ui.value.folderUnavailable }
        assertEquals(good.toString(), prefs.getString("directory", null))
        assertEquals(1, model.ui.value.entries.size)
        provider.revokeGood = true
        compose.runOnIdle { model.scan(context, library, good, persist = false) }
        compose.waitUntil(10_000) { model.ui.value.folderUnavailable && model.ui.value.folder == null }
        assertNull(prefs.getString("directory", null))
    }

    @Test
    fun confirmingStopWaitsForCommittedFileBeforeReturning() {
        val original = moduleManager()
        val first = Uri.parse("content://fixture/first")
        val second = Uri.parse("content://fixture/second")
        val selected = setOf(first, second)
        val entries = selected.map { KmeerScanEntry(it, it.lastPathSegment!!, null, 0, null, null, KmeerScanEntry.Status.READY) }
        val model = ScanModel(ScanState("Cmoera", entries, selected))
        val finishCommit = CompletableDeferred<Unit>()
        val attempted = mutableListOf<Uri>()
        var didReturn = false
        val manager = object : KmeextManager by original {
            override val themes = object : ThemeLibrary by original.themes {
                override suspend fun installScanned(entry: KmeerScanEntry, shouldStop: () -> Boolean,
                    onProgress: (Float) -> Unit): ImportResult {
                    attempted += entry.uri
                    finishCommit.await()
                    org.junit.Assert.assertTrue(shouldStop())
                    return ImportResult.Success(themes.value.first(), null, emptyList())
                }
            }
        }
        content(false, manager) { KmeerScanScreen(model) { didReturn = true } }
        click("安装 2 个")
        compose.onNodeWithContentDescription("返回").performClick()
        click("停止并返回")
        compose.onNodeWithText("正在停止…").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle {
            org.junit.Assert.assertFalse(didReturn)
            finishCommit.complete(Unit)
        }
        compose.waitUntil { didReturn }
        assertEquals(listOf(first), attempted)
        assertEquals("已安装 1 个主题", model.ui.value.message)
    }

}

private class ScanTreeFixture : ContentProvider() {
    @Volatile var revokeGood = false

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
        if (uri.pathSegments.getOrNull(1) != "good" || revokeGood) throw SecurityException("Folder unavailable")
        val columns = projection.orEmpty()
        val cursor = MatrixCursor(columns.toList().toTypedArray())
        if (uri.lastPathSegment == "children") {
            for (name in listOf("one.cmo.png", "two.cmo.png")) {
                cursor.addRow(columns.map { column ->
                    when (column) {
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID, OpenableColumns.DISPLAY_NAME -> name
                        OpenableColumns.SIZE -> 512L
                        else -> "image/png"
                    }
                })
            }
        } else {
            cursor.addRow(columns.map { "Cmoera" })
        }
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun getType(uri: Uri): String? = null
}


class KmeerLabScreenshotTest : KmeerManagerCapture() {
    @Test fun topLight() = top(false)
    @Test fun topDark() = top(true)
    @Test fun scrolledLight() = scrolled(false)
    @Test fun scrolledDark() = scrolled(true)
    @Test fun marginsLight() = margins(false)
    @Test fun marginsDark() = margins(true)
    @Test fun confirmLight() = confirm(false)
    @Test fun confirmDark() = confirm(true)
    @Test fun aboutLight() = about(false)
    @Test fun aboutDark() = about(true)

    @Test
    fun resetClearsFadeOverride() {
        val manager = labManager(KmeerLab(fade = KmeerLab.Fade(homeTop = 96)))
        app(false, Routes.LAB, manager)
        compose.onNodeWithContentDescription("恢复默认").assertIsDisplayed().performClick()
        compose.runOnIdle { assertNull(manager.kmeerLab.settings.value.fade?.homeTop) }
        compose.onNodeWithContentDescription("恢复默认").assertDoesNotExist()
    }

    private fun top(dark: Boolean) {
        val manager = labManager(KmeerLab(
            blur = KmeerLab.Blur(home = true),
            fade = KmeerLab.Fade(homeTop = 96),
        ))
        app(dark, Routes.LAB, manager)
        compose.onNodeWithText("高斯模糊").assertIsDisplayed()
        compose.onNodeWithText("96 px").assertIsDisplayed()
        val resets = compose.onAllNodesWithContentDescription("恢复默认", useUnmergedTree = true)
        resets.assertCountEquals(2)
        resets[0].assertIsDisplayed()
        resets[1].assertIsDisplayed()
        capture("lab-top", dark)
    }

    private fun scrolled(dark: Boolean) {
        val manager = labManager(KmeerLab(
            egg = KmeerLab.Egg(keywords = listOf("小星星", "晚安", "云朵")),
        ))
        app(dark, Routes.LAB, manager)
        compose.onNodeWithText("修复子主题").performScrollTo()
        for (group in listOf("彩蛋", "显示", "实验", "维护")) {
            compose.onNodeWithText(group).assertIsDisplayed()
        }
        compose.onNodeWithText("启用聊天彩蛋").assertIsDisplayed()
        compose.onNodeWithText("修复子主题").assertIsDisplayed()
        capture("lab-scrolled", dark)
    }

    private fun margins(dark: Boolean) {
        val manager = labManager(KmeerLab(bubbleMargin = KmeerLab.BubbleMargin(top = 4)))
        app(dark, Routes.LAB, manager)
        compose.onNodeWithText("数值越大，气泡背景向内收得越多").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("气泡边距").assertIsDisplayed()
        compose.onNodeWithText("4 dp").assertIsDisplayed()
        capture("lab-margins", dark)
        compose.onNodeWithContentDescription("增加上边距").performClick()
        compose.runOnIdle { assertEquals(5, manager.kmeerLab.settings.value.bubbleMargin?.top) }
    }

    private fun confirm(dark: Boolean) {
        app(dark, Routes.LAB)
        compose.onNodeWithText("防撤回（实验）").performScrollTo().assertIsDisplayed()
        click("防撤回（实验）")
        compose.onNodeWithText("开启防撤回").assertIsDisplayed()
    }

    private fun labManager(lab: KmeerLab) = moduleManager().also { manager ->
        runBlocking { manager.kmeerLab.update { lab }.getOrThrow() }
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
            KmeerExportCheck("必要素材", KmeerExportCheck.Status.PASSED, "已找到方案引用的素材"),
            KmeerExportCheck("资源大小", KmeerExportCheck.Status.PASSED, "素材源文件合计低于 Kmeer 上限"),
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
        val warning = compose.onNodeWithText("留意")
        if (warnings) {
            warning.assertIsDisplayed()
            capture("export-sheet", dark)
        } else {
            warning.assertDoesNotExist()
        }
    }
}

class KmeerLauncherScreenshotTest : KmeerManagerCapture() {
    @Test
    fun launcherIcon() {
        content(false) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(Space.m),
                verticalArrangement = Arrangement.spacedBy(Space.xl, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Kmeext", style = MaterialTheme.typography.headlineSmall)
                IconSizes("圆形", CircleShape)
                IconSizes("圆角方形", RoundedCornerShape(25))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Text("单色", style = MaterialTheme.typography.titleMedium)
                    IconLayers(72.dp, CircleShape, monochrome = true)
                }
            }
        }
        compose.onNodeWithText("单色").assertIsDisplayed()
        captureFile("launcher-icon.png")
    }
}

@Composable
private fun IconSizes(title: String, shape: Shape) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            for (size in listOf(48, 72, 108)) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(108.dp), contentAlignment = Alignment.Center) {
                        IconLayers(size.dp, shape)
                    }
                    Text("$size dp", Modifier.padding(top = Space.xs), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun IconLayers(size: Dp, shape: Shape, monochrome: Boolean = false) {
    Box(Modifier.size(size).clip(shape), contentAlignment = Alignment.Center) {
        val layer = Modifier.requiredSize(size * 1.5f)
        if (monochrome) {
            Box(Modifier.matchParentSize().background(Kmeext.colors.accentSoft))
            Image(painterResource(R.drawable.ic_launcher_monochrome), null, layer,
                colorFilter = ColorFilter.tint(Kmeext.colors.accent))
        } else {
            Image(painterResource(R.drawable.ic_launcher_background), null, layer)
            Image(painterResource(R.drawable.ic_launcher_foreground), null, layer)
        }
    }
}

private fun moduleManager(extraChildren: Int = 0): KmeextManager {
    val original = screenshotManager(KmeerModule.HANA.baseId)
    val h = original.themes.themes.value.first { it.id == KmeerModule.HANA.baseId }
    val children = listOf(
        h.copy(id = "sample.hana.paper", name = "花窗微光", author = "青禾", kind = ThemeKind.SUB, builtIn = false,
            parentId = h.id, origin = ThemeOrigin.KMEER),
        h.copy(id = "sample.hana.cloud", name = "花翼晴日", author = "云朵", kind = ThemeKind.SUB, builtIn = false,
            parentId = h.id, origin = ThemeOrigin.KMEER),
        h.copy(id = "sample.hana.sky", name = "秋日来信", author = "青禾", kind = ThemeKind.SUB, builtIn = false,
            parentId = h.id, origin = ThemeOrigin.KMEER),
    ) + List(extraChildren) { index ->
        h.copy(id = "sample.hana.extra.${index + 1}", name = "花翼主题 ${index + 1}", author = "青禾",
            kind = ThemeKind.SUB, builtIn = false, parentId = h.id, origin = ThemeOrigin.KMEER)
    }
    runBlocking {
        original.scheme.update { it.copy(baseId = h.id, layers = listOf(MixLayer(children.first().id))) }
    }
    return object : KmeextManager by original {
        override val themes = object : ThemeLibrary by original.themes {
            override val themes = kotlinx.coroutines.flow.MutableStateFlow(original.themes.themes.value + children)
        }
    }
}
