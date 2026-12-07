package io.github.kazewwk.kmeext.engine

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import io.github.kazewwk.kmeext.theme.model.SpecialKeywordEdit
import io.github.kazewwk.kmeext.theme.model.KeywordEditMode
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.ThemeJson
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeRuntimeTest {
    @get:Rule val temp = TemporaryFolder()
    private val files = linkedMapOf<String, File>()
    private val config = object : TestConfig() {
        override fun openBundle(name: String): ParcelFileDescriptor? =
            files[name]?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
    }
    private val direct = Executor(Runnable::run)
    private lateinit var initial: EngineSettings
    private lateinit var next: EngineSettings
    private lateinit var qqOnly: EngineSettings

    @Before fun bundles() {
        val themes = generateSequence(File(".").canonicalFile) { it.parentFile }.map { it.resolve("themes") }.first(File::isDirectory)
        ThemeSource.open(themes.resolve("kmeext.base.glass").toPath()).use { baseSource ->
            ThemeSource.open(themes.resolve("kmeext.sub.sakura").toPath()).use { sakuraSource ->
                val base = LoadedTheme.load(baseSource)
                val sakura = LoadedTheme.load(sakuraSource)
                val resolver = ThemeResolver(InMemoryThemeRepository(listOf(base, sakura)))
                initial = bundle("b-101.kxbundle", 101, resolver, base)
                next = bundle("b-102.kxbundle", 102, resolver, sakura)
                qqOnly = bundle("b-103.kxbundle", 103, resolver, base, HostTarget.QQ)
            }
        }
    }

    @Test fun retryReadsNewPointerBeforeOpeningOldFile() {
        val opened = mutableListOf<String>()
        var selected = initial
        val source = object : TestConfig() {
            override fun settings() = selected
            override fun openBundle(name: String): ParcelFileDescriptor? {
                opened += name
                if (name == initial.bundle) throw FileNotFoundException(name)
                return config.openBundle(name)
            }
        }
        ThemeRuntime(source, HostTarget.QQ, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            selected = next
            runtime.reload(initial)
            assertEquals(listOf(initial.bundle, next.bundle), opened)
            assertEquals(102L, runtime.current?.version)
        }
    }

    @Test fun missingHostViewRemovesOldThemeAndIsHandledOnlyOnce() {
        val opened = mutableListOf<String>()
        val logs = mutableListOf<String>()
        val source = object : TestConfig() {
            override fun openBundle(name: String): ParcelFileDescriptor? {
                opened += name
                return config.openBundle(name)
            }
        }
        ThemeRuntime(source, HostTarget.WECHAT, direct, direct) { message, _ -> logs += message }.use { runtime ->
            runtime.loadInitial(initial)
            assertEquals(101L, runtime.current?.version)
            repeat(3) { runtime.reload(qqOnly) }
            assertNull(runtime.current)
            assertEquals(listOf(initial.bundle, qqOnly.bundle), opened)
            assertEquals(1, logs.count { "has no wechat view" in it })
            runtime.reload(next)
            assertEquals(102L, runtime.current?.version)
        }
    }

    @Test fun missingOldFileIsDiscardedIfPublishHappensDuringTheOpen() {
        var selected = initial
        val opened = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val source = object : TestConfig() {
            override fun settings() = selected
            override fun openBundle(name: String): ParcelFileDescriptor? {
                opened += name
                if (name == initial.bundle) {
                    selected = next
                    throw FileNotFoundException(name)
                }
                return config.openBundle(name)
            }
        }
        ThemeRuntime(source, HostTarget.WECHAT, direct, direct) { _, error -> error?.let(errors::add) }.use { runtime ->
            runtime.loadInitial(initial)
            assertEquals(102L, runtime.current?.version)
            assertEquals(listOf(initial.bundle, next.bundle), opened)
            assertTrue(errors.isEmpty())
        }
    }

    @Test fun cleanupRemovesActiveThemeAndCancelsReadyButUnpublishedReload() {
        val main = TestQueue()
        ThemeRuntime(config, HostTarget.QQ, direct, main).use { runtime ->
            runtime.loadInitial(initial)
            runtime.reload(next)
            runtime.clear()
            main.run()
            assertNull(runtime.current)
            runtime.reload(next)
            main.run()
            assertEquals(102L, runtime.current?.version)
        }
    }

    @Test fun aMissingRemoteFileIsNotReopenedUntilItExistsOrPointerChanges() {
        var opens = 0
        var exists = false
        val source = object : TestConfig() {
            override fun settings() = initial
            override fun bundleExists(name: String) = exists
            override fun openBundle(name: String): ParcelFileDescriptor? {
                opens++
                if (!exists) throw FileNotFoundException(name)
                return config.openBundle(name)
            }
        }
        ThemeRuntime(source, HostTarget.QQ, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            repeat(3) { runtime.reload(initial) }
            assertEquals(1, opens)
            assertNull(runtime.current)
            exists = true
            runtime.reload(initial)
            assertEquals(2, opens)
            assertEquals(101L, runtime.current?.version)
        }
    }

    @Test fun loadsTypedLightAndDarkViewsFromExampleBundle() {
        ThemeRuntime(config, HostTarget.QQ, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            val snapshot = runtime.current!!
            assertEquals(101L, snapshot.version)
            assertNotNull(snapshot.light.model.surface("main").background)
            assertNotEquals(snapshot.light.model.tokens.colors, snapshot.dark.model.tokens.colors)
            assertTrue(snapshot.light.rules.isNotEmpty())
        }
    }

    @Test fun assetsExposeOriginalStoredOffsetsAndBytes() {
        ThemeRuntime(config, HostTarget.QQ, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            BundleReader.open(files.getValue(initial.bundle!!).toPath()).use { reader ->
                val (path, asset) = reader.assets.entries.first()
                val source = runtime.current!!.assets
                source.openFd(path)!!.use {
                    assertEquals(asset.offset, it.offset)
                    assertEquals(asset.length, it.length)
                    assertArrayEquals(reader.readAsset(path), it.readBytes())
                }
                assertArrayEquals(reader.readAsset(path), source.open(path)!!.use { it.readBytes() })
            }
        }
    }

    @Test fun reloadPublishesOnMainAndRetiresTheOldGeneration() {
        val main = TestQueue()
        ThemeRuntime(config, HostTarget.QQ, direct, main).use { runtime ->
            runtime.loadInitial(initial)
            val first = runtime.current!!
            val seen = mutableListOf<Long?>()
            runtime.subscribe { snapshot -> assertEquals(snapshot, runtime.current); seen += snapshot?.version }
            runtime.reload(next)
            assertSame(first, runtime.current)
            main.run()
            assertEquals(102L, runtime.current!!.version)
            assertEquals(listOf(102L), seen)
            val firstAsset = BundleReader.open(files.getValue(initial.bundle!!).toPath()).use { it.assets.keys.first() }
            assertFalse(first.assets.exists(firstAsset))
        }
    }

    @Test fun oldDuplicateFdRemainsReadableAcrossReload() {
        ThemeRuntime(config, HostTarget.WECHAT, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            BundleReader.open(files.getValue(initial.bundle!!).toPath()).use { reader ->
                val first = reader.assets.keys.first()
                runtime.current!!.assets.openFd(first)!!.use { fd ->
                    runtime.reload(next)
                    assertArrayEquals(reader.readAsset(first), fd.readBytes())
                }
            }
        }
    }

    @Test fun wrongShaKeepsLastGoodSnapshotAndSkipsNotification() {
        val changes = mutableListOf<Long?>()
        ThemeRuntime(config, HostTarget.QQ, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            runtime.subscribe { changes += it?.version }
            runtime.reload(next.copy(bundleSha256 = "0".repeat(64)))
            assertEquals(101L, runtime.current!!.version)
            assertTrue(changes.isEmpty())
        }
    }

    @Test fun mismatchedMetadataVersionRejectsGeneration() {
        ThemeRuntime(config, HostTarget.QQ, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            runtime.reload(next.copy(bundleVersion = 103))
            assertEquals(101L, runtime.current!!.version)
        }
    }

    @Test fun emptyPointerClearsTheme() {
        ThemeRuntime(config, HostTarget.QQ, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            runtime.reload(EngineSettings())
            assertNull(runtime.current)
        }
    }

    @Test fun staleQueuedPublishCannotOverrideNewerSelection() {
        val main = TestQueue()
        ThemeRuntime(config, HostTarget.QQ, direct, main).use { runtime ->
            runtime.loadInitial(initial)
            runtime.reload(next)
            runtime.reload(initial)
            main.run()
            assertEquals(101L, runtime.current!!.version)
        }
    }

    @Test fun duplicateNotificationsDoNotRestartPendingReload() {
        val worker = TestQueue()
        val main = TestQueue()
        ThemeRuntime(config, HostTarget.QQ, worker, main).use { runtime ->
            runtime.loadInitial(initial)
            runtime.reload(next)
            worker.run()
            runtime.reload(next)
            main.run()
            assertEquals(102L, runtime.current!!.version)
        }
    }

    @Test @Config(sdk = [27])
    fun windowKeepsBackAndTouchTransparentFrontAroundReplacementContent() {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val adapter = NoopAdapter("com.tencent.mobileqq")
        val gate = FeatureGate()
        val media = MediaScheduler({ 0 }, object : MediaScheduler.AudioFocus {
            override val callActive = false
            override fun request() = false
            override fun abandon() {}
        })
        val page = PageTracker.Page("global", false, true, false, null)
        activity.setContentView(android.widget.FrameLayout(activity))
        val root = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        ThemeRuntime(config, HostTarget.QQ, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            HostRenderGovernor(activity).use { governor ->
                WindowDecorator(activity, adapter, gate, SafeHook(TestBackend(), gate), governor, FontController(activity),
                    media, {}, main, { null }, {}).use { window ->
                    window.update(runtime.current, page)
                    assertEquals(3, root.childCount)
                    assertTrue(root.getChildAt(0) is OverlayLayer)
                    val overlay = root.getChildAt(2) as OverlayLayer
                    assertEquals(WindowDecorator.MAX_OVERLAY_ALPHA, overlay.getChildAt(0).alpha)
                    val event = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 0f, 0f, 0)
                    assertFalse(overlay.dispatchTouchEvent(event))
                    event.recycle()
                    val replacement = android.widget.FrameLayout(activity)
                    activity.setContentView(replacement)
                    window.update(runtime.current, page)
                    assertEquals(3, root.childCount)
                    assertSame(replacement, root.getChildAt(1))
                    window.update(runtime.current, page.copy(excluded = true))
                    assertEquals(1, root.childCount)
                    assertSame(replacement, root.getChildAt(0))
                }
            }
        }
    }

    @Test fun overlayChildGetsBoundsWhenAddedAfterParentLayout() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val overlay = OverlayLayer(context)
        val width = android.view.View.MeasureSpec.makeMeasureSpec(1280, android.view.View.MeasureSpec.EXACTLY)
        val height = android.view.View.MeasureSpec.makeMeasureSpec(2526, android.view.View.MeasureSpec.EXACTLY)
        overlay.measure(width, height)
        overlay.layout(0, 0, 1280, 2526)
        val layer = android.widget.FrameLayout(context)
        val nested = android.view.View(context)
        layer.addView(nested, -1, -1)
        overlay.addView(layer, -1, -1)
        for (view in listOf(layer, nested)) {
            assertEquals(1280, view.measuredWidth)
            assertEquals(2526, view.measuredHeight)
            assertEquals(1280, view.width)
            assertEquals(2526, view.height)
        }
    }

    @Test fun repeatedForcedUpdatesKeepTheSceneAndCoalesceRestyling() {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activity.setContentView(android.widget.FrameLayout(activity))
        val gate = FeatureGate()
        val backend = TestBackend()
        var styles = 0
        var dark = false
        val adapter = object : HostAdapter {
            override val packageName = "com.tencent.mm"
            override fun isDark(activity: android.app.Activity) = dark
            override fun stylePage(activity: android.app.Activity, page: String, stylers: WindowStylers, features: FeatureGate) {
                styles++
            }
        }
        val media = MediaScheduler({ 0 }, object : MediaScheduler.AudioFocus {
            override val callActive = false
            override fun request() = false
            override fun abandon() {}
        })
        val page = PageTracker.Page("main", true, true, false, null)
        ThemeRuntime(config, HostTarget.WECHAT, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            HostRenderGovernor(activity).use { governor ->
                WindowDecorator(activity, adapter, gate, SafeHook(backend, gate), governor, FontController(activity),
                    media, {}, main, { null }, {}).use { window ->
                    window.update(runtime.current, page)
                    val scene = window.wallpaper()
                    assertNotNull(scene)
                    window.update(runtime.current, page, force = true)
                    window.update(runtime.current, page, force = true)
                    assertEquals(1, styles)
                    org.robolectric.Shadows.shadowOf(main.looper).idleFor(java.time.Duration.ofMillis(50))
                    assertEquals(2, styles)
                    assertSame(scene, window.wallpaper())

                    dark = true
                    window.update(runtime.current, page)
                    assertSame(runtime.current!!.dark, window.themeView())
                }
            }
        }
    }

    @Test fun specialRuleOverlayAndSwapHonorKeywordEditsAndRestoreTheBase() {
        val main = Handler(Looper.getMainLooper())
        val activity = org.robolectric.Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(FrameLayout(activity))
        val gate = FeatureGate()
        val adapter = object : HostAdapter, SpecialKeywordSource {
            override val packageName = "com.tencent.mm"
            override fun keywordEdits(activity: Activity, conversation: String) =
                mapOf(0 to SpecialKeywordEdit(listOf("custom"), KeywordEditMode.OVERRIDE))
        }
        val media = MediaScheduler({ 0 }, object : MediaScheduler.AudioFocus {
            override val callActive = false
            override fun request() = false
            override fun abandon() {}
        })
        val json = ThemeJson.parseObject("""{"surfaces":{"chat":{"background":"#aabbcc","special":[
            {"keywords":["default"],"background":"#dd1122","display":"overlay"},
            {"keywords":["swap"],"background":"#1122dd","display":"swap"}
        ]}}}""".toByteArray(), "test-theme.json")
        val page = PageTracker.Page("chat", true, true, false, "wechat:first")
        fun advance() = org.robolectric.Shadows.shadowOf(main.looper).idleFor(java.time.Duration.ofSeconds(1))
        ThemeRuntime(config, HostTarget.WECHAT, direct, direct).use { runtime ->
            runtime.loadInitial(initial)
            val original = runtime.current!!
            val view = original.light.copy(json = json, model = ThemeModel.parse(json))
            val snapshot = ThemeRuntime.Snapshot(original.version, view, view, original.files)
            HostRenderGovernor(activity).use { governor ->
                WindowDecorator(activity, adapter, gate, SafeHook(TestBackend(), gate), governor, FontController(activity),
                    media, {}, main, { null }, {}).use { window ->
                    window.update(snapshot, page)
                    val base = window.wallpaper()!!
                    assertFalse(window.message("default", received = true))
                    assertTrue(window.message("custom", received = true))
                    assertNotSame(base, window.wallpaper())
                    advance()
                    assertEquals(1f, base.alpha, 0f)
                    assertTrue(window.message("swap", received = true))
                    advance()
                    assertEquals(0f, base.alpha, 0f)
                    window.update(snapshot, page.copy(conversation = "wechat:second"))
                    advance()
                    assertSame(base, window.wallpaper())
                    assertEquals(1f, base.alpha, 0f)
                }
            }
        }
    }

    private fun bundle(
        name: String, version: Long, resolver: ThemeResolver, theme: LoadedTheme, app: HostTarget? = null,
    ): EngineSettings {
        val file = File(temp.root, name)
        BundleWriter.write(resolver.resolve(theme), file.toPath(), app = app, bundleVersion = version)
        files[name] = file
        val sha = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
        return EngineSettings(name, sha, version)
    }

    private class TestQueue : Executor {
        private val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.addLast(command) }
        fun run() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }
}
