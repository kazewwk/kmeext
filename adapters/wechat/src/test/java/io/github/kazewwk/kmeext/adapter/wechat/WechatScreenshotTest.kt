package io.github.kazewwk.kmeext.adapter.wechat

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import com.tencent.mm.ui.LauncherUI
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.kmeer.KmeerConverter
import io.github.kazewwk.kmeext.render.RenderThreads
import io.github.kazewwk.kmeext.engine.TransparencyController
import io.github.kazewwk.kmeext.engine.BarStyler
import java.util.concurrent.TimeUnit
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.visuallint.Finding
import io.github.kazewwk.kmeext.visuallint.Frame
import io.github.kazewwk.kmeext.visuallint.SceneKey
import io.github.kazewwk.kmeext.visuallint.VisualLint
import io.github.kazewwk.kmeext.visuallint.VisualNinePatchShadow
import io.github.kazewwk.kmeext.visuallint.VisualReport
import io.github.kazewwk.kmeext.visuallint.VisualScene
import io.github.kazewwk.kmeext.visuallint.withPressureFont
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

internal object TestBundleSettings {
    @JvmStatic fun settings(name: String?) = EngineSettings(bundle = name, verbose = true)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", shadows = [VisualNinePatchShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WechatScreenshotTest {
    @get:Rule val temporary = TemporaryFolder()
    internal val project get() = Path.of(System.getProperty("kmeext.root"))
    private val themes get() = project.resolve("themes")
    private val samples get() = System.getenv("KMEEXT_KMEER_SAMPLES") ?: System.getenv("VELUM_KMEER_SAMPLES")
    private val convertedSamples get() = System.getProperty("kmeext.wechat.samplesConverted")?.let(Path::of)
    private val output get() = Files.createDirectories(project.resolve(".collab/shots/wx"))
    private fun phase(): String {
        ShadowChoreographer.setPaused(true)
        val phase = System.getenv("KMEEXT_WECHAT_SHOT_PHASE")
        assumeNotNull(phase)
        return requireNotNull(phase).also { require(it in setOf("before", "after", "after-r2", "after-r3", "after-r4")) }
    }

    @Test fun sakura() = render("sakura", "kmeext.sub.sakura")
    @Test fun prism() = render(
        if (System.getenv("KMEEXT_WECHAT_SHOT_PHASE") == "after-r4") "glass" else "prism", "kmeext.base.glass",
    )
    @Test fun rrine() = render("rrine", "kmeer.compat.rrine")
    @Test fun miku() {
        phase()
        val samples = samples
        assumeNotNull(samples)
        System.getenv("KMEEXT_WECHAT_MIKU_THEME")?.let { prepared ->
            val path = Path.of(prepared)
            val theme = LoadedTheme.load(path)
            try {
                render("miku", theme.id, path)
            } finally {
                theme.source.close()
            }
            return
        }
        convertedSamples?.resolve("hana")?.let { folder ->
            val paths = Files.list(folder).use { stream -> stream.filter(Files::isDirectory).toList() }
            val path = paths.single { candidate ->
                val source = LoadedTheme.load(candidate)
                try { "无漂浮" in source.manifest.name.get() } finally { source.source.close() }
            }
            render("miku", path.fileName.toString(), path)
            return
        }
        val converted = temporary.root.toPath().resolve("miku")
        val reports = KmeerConverter().convertArchive(Path.of(samples, "初音未来1.0（花翼）.zip"), converted, themes)
        val report = reports.entries.single { "[无漂浮]" in it.key }.value
        render("miku", report.themeId, converted.resolve(report.themeId))
    }

    @Test fun floatingLiveAndCold() {
        val phase = phase()
        val normal = bundle("kmeext.sub.sakura", "normal")
        val floating = bundle("kmeext.sub.sakura", "floating", floating = true)
        for (dark in listOf(false, true)) for (cold in listOf(false, true)) {
            scene("main", dark) { scene, window, decor ->
                window.publish(if (cold) floating else normal)
                frame(decor)
                if (!cold) window.publish(floating)
                val action = if (cold) "floatingcold" else "floatinglive"
                val shot = snapshot(decor, "main-sakura-$action-${mode(dark)}-$phase", scene.visualScene(decor))
                val taps = mutableListOf<Finding>()
                if (phase.startsWith("after")) {
                    assertTrue(BarStyler.ownsTabBackground(scene.tabs))
                    val location = IntArray(2)
                    scene.tabs.getLocationInWindow(location)
                    assertTrue(location[1] + scene.tabs.height < decor.height - scene.dp(scene.systemBottom))
                    val items = WechatViews { null }.tabItems(scene.tabs).sortedBy { it.index }
                    assertEquals(4, items.size)
                    for (item in items) {
                        tap(decor, item.container)
                        if (item.index != scene.tabClicked) taps += VisualLint.rejectedTap(decor, item.container,
                            "native tab ${item.index} did not receive its center tap (last tab ${scene.tabClicked})")
                    }
                }
                VisualReport(project.toFile()).write(SceneKey("wechat", "main", "sakura", dark, action), shot, taps)
            }
        }
    }

    private fun render(name: String, id: String, directory: Path = themes.resolve(id)) {
        val phase = phase()
        val bundle = bundle(id, name, directory)
        for (dark in listOf(false, true)) for (page in WechatRules.tabPages + "chat") {
            if (phase == "after-r4" && (!dark || !(page == "main" && name in setOf("sakura", "glass") ||
                        page == "profile" && name == "sakura"))
            ) continue
            scene(page, dark) { scene, window, decor ->
                val oldTitleTop = windowTop(scene.title)
                val oldTitleHeight = scene.title.height
                val back = scene.title.tree().firstOrNull { it.contentDescription == "Back" }
                val nativeBack = back?.let { receivesBackTap(decor, scene, it) } == true
                window.publish(bundle)
                assertEquals(page, window.page().key)
                assertEquals(HostTarget.WECHAT, window.selected().app)
                assertEquals(dark, window.selected().dark)
                val checkChrome = phase == "after-r3" &&
                    (name == "miku" && (page == "main" || page == "chat" && dark) ||
                        name == "rrine" && page == "main" && dark)
                if (page == "chat" && name == "sakura") {
                    // Scroll past the file bubble so the centered glow is visible in the capture.
                    scene.root.findViewById<View>(0x7f0a0fc8).scrollBy(0, scene.dp(120))
                }
                val shot = snapshot(decor, "$page-$name-${mode(dark)}-$phase", scene.visualScene(decor))
                val taps = mutableListOf<Finding>()
                if (phase.startsWith("after")) {
                    assertEquals(oldTitleTop, windowTop(scene.title))
                    assertEquals(oldTitleHeight, scene.title.height)
                    assertTrue(TransparencyController.isLocked(scene.root))
                    if (page == "profile") assertNull(scene.title.background)
                    if (phase in setOf("after-r2", "after-r3", "after-r4")) {
                        @Suppress("DEPRECATION")
                        val windowChrome = (scene.root.context as android.app.Activity).window
                        @Suppress("DEPRECATION")
                        assertEquals(0, windowChrome.navigationBarColor)
                        @Suppress("DEPRECATION")
                        assertEquals(0, windowChrome.statusBarColor)
                        if (page == "profile") {
                            val list = scene.root.findViewById<ViewGroup>(android.R.id.list)
                            for (i in 0 until list.childCount) assertTrue(
                                io.github.kazewwk.kmeext.engine.InstalledVisualBackground.isInstalled(list.getChildAt(i)))
                        }
                        if (page == "chat") {
                            val quote = scene.root.findViewById<android.widget.TextView>(0x7f0a12c4)
                            assertTrue(quote.layout.lineCount <= 2)
                            assertEquals(0, quote.layout.getEllipsisCount(quote.layout.lineCount - 1))
                            if (name == "miku") assertTrue(io.github.kazewwk.kmeext.engine.InstalledVisualBackground.isInstalled(
                                (quote.parent as View).findViewById<View>(0x7f0a168b)))
                        }
                    }
                    if (back != null && nativeBack && !receivesBackTap(decor, scene, back)) {
                        taps += VisualLint.rejectedTap(decor, back, "native Back did not receive its center tap after styling")
                    }
                }
                VisualReport(project.toFile(), directory.parent != themes).write(
                    SceneKey("wechat", page, name, dark, "bench"), shot, taps,
                )
                if (page == "chat" && name == "miku") {
                    scene.root.tree().filterIsInstance<EditText>().first().setText("miku")
                    val egg = snapshot(decor, "chat-miku-egg-${mode(dark)}-$phase", scene.visualScene(decor))
                    VisualReport(project.toFile(), localSample = true).write(
                        SceneKey("wechat", page, name, dark, "egg"), egg,
                    )
                }
                if (checkChrome) {
                    val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                    try {
                        decor.draw(Canvas(bitmap))
                        WechatChromeRenderCheck.verify(scene, decor, bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
                val diagnostics = output.resolve("$page-$name-${mode(dark)}-$phase.txt")
                Files.write(diagnostics, window.diagnostics())
            }
        }
    }

    @After fun summarizeVisualLint() {
        VisualReport(project.toFile()).updateSummary()
        VisualReport(project.toFile(), localSample = true).updateSummary()
    }

    @Test fun visualLintBuiltIns() {
        phase()
        val installed = Files.list(themes).use { stream -> stream.filter(Files::isDirectory).sorted().toList() }
        for (path in installed) {
            val id = path.fileName.toString()
            matrix(id.substringAfterLast('.'), id, path, local = false)
        }
    }

    @Test fun visualLintLocalSamples() {
        phase()
        val samples = samples
        assumeNotNull(samples)
        convertedSamples?.let { folder ->
            for ((module, family) in listOf("hana" to "miku", "scarlet" to "marisa")) {
                val variants = Files.list(folder.resolve(module)).use { stream ->
                    stream.filter(Files::isDirectory).sorted().toList()
                }
                for ((index, path) in variants.withIndex()) {
                    matrix("$family-${index + 1}", path.fileName.toString(), path, local = true)
                }
            }
            return
        }
        for ((archive, family) in listOf("初音未来1.0（花翼）.zip" to "miku", "魔理沙1.0（芙兰）.zip" to "marisa")) {
            val converted = temporary.root.toPath().resolve(family)
            val reports = KmeerConverter().convertArchive(Path.of(samples, archive), converted, themes)
            for ((index, entry) in reports.entries.sortedBy { it.key }.withIndex()) {
                val id = entry.value.themeId
                matrix("$family-${index + 1}", id, converted.resolve(id), local = true)
            }
        }
    }

    internal fun bundle(id: String, name: String, directory: Path = themes.resolve(id), floating: Boolean = false,
                       pressure: Boolean = false): java.io.File {
        val installed = Files.list(themes).use { stream -> stream.filter(Files::isDirectory).map(LoadedTheme::load).toList() }
        val extra = if (directory.parent != themes) LoadedTheme.load(directory) else null
        val sources = installed + listOfNotNull(extra)
        try {
            val repository = InMemoryThemeRepository(sources)
            if (pressure) repository.add(checkNotNull(repository.find(id)).withPressureFont())
            if (floating) {
                val selected = repository.find(id)!!
                val json = selected.theme
                val apps = json["apps"]?.jsonObject.orEmpty()
                val wechat = apps["wechat"]?.jsonObject.orEmpty()
                val components = wechat["components"]?.jsonObject.orEmpty()
                val tab = components["tabBar"]?.jsonObject.orEmpty()
                val updated = JsonObject(tab + ("style" to JsonPrimitive("floating")))
                repository.add(LoadedTheme(selected.manifest, JsonObject(json + ("apps" to JsonObject(apps +
                    ("wechat" to JsonObject(wechat + ("components" to JsonObject(components + ("tabBar" to updated)))))))),
                    selected.rulesJson, selected.source))
            }
            val file = temporary.root.toPath().resolve("$name.kxbundle")
            BundleWriter.write(ThemeResolver(repository).resolve(id), file, HostTarget.WECHAT,
                generatedAt = Instant.EPOCH, bundleVersion = if (floating) 2 else 1)
            return file.toFile()
        } finally {
            sources.forEach { it.source.close() }
        }
    }

    internal fun scene(page: String, dark: Boolean, stress: Boolean = false, pull: String? = null,
                       stillFrames: Boolean = false, block: (Wechat3220Scene, WechatWindowFixture, ViewGroup) -> Unit) {
        RuntimeEnvironment.setQualifiers("+${if (dark) "night" else "notnight"}")
        Robolectric.buildActivity(LauncherUI::class.java).setup().use { controller ->
            val activity = controller.get()
            assertEquals(dark, activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES)
            val scene = Wechat3220Scene(activity, page, dark, stress, pull)
            val decor = activity.window.decorView as ViewGroup
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(34))
            frame(decor)
            scene.dispatchGestureInset(decor)
            WechatWindowFixture(activity, temporary.root, stillFrames).use { window ->
                scene.connect(window)
                block(scene, window, decor)
            }
        }
    }

    private fun windowTop(view: View): Int = IntArray(2).also(view::getLocationInWindow)[1]

    internal fun receivesBackTap(decor: ViewGroup, scene: Wechat3220Scene, back: View): Boolean {
        scene.backClicked = false
        tap(decor, back)
        return scene.backClicked
    }

    private fun tap(decor: ViewGroup, target: View) {
        val point = IntArray(2)
        val origin = IntArray(2)
        target.getLocationInWindow(point)
        decor.getLocationInWindow(origin)
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, now, action, point[0] - origin[0] + target.width / 2f,
                point[1] - origin[1] + target.height / 2f, 0)
            try {
                decor.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun frame(decor: ViewGroup) {
        val density = decor.resources.displayMetrics.density
        fun measure(dp: Int) = View.MeasureSpec.makeMeasureSpec((density * dp).toInt(), View.MeasureSpec.EXACTLY)
        decor.measure(measure(411), measure(891))
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        decor.viewTreeObserver.dispatchOnGlobalLayout()
        decor.viewTreeObserver.dispatchOnPreDraw()
    }

    internal fun snapshot(decor: ViewGroup, name: String?, scene: VisualScene,
                         native: Map<String, io.github.kazewwk.kmeext.visuallint.NativeControl> = emptyMap()): Frame {
        frame(decor)
        repeat(3) {
            // Image surfaces and particle sprites decode on the renderer's single FIFO worker.
            RenderThreads.io.submit {}.get(60, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
            frame(decor)
        }
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        try {
            decor.draw(Canvas(bitmap))
            if (name != null) WechatScreenshotPng.write(bitmap, output.resolve("$name.png"))
            return VisualLint(scene, bitmap, native).inspect()
        } finally {
            bitmap.recycle()
        }
    }

    private fun mode(dark: Boolean) = if (dark) "dark" else "light"
}
