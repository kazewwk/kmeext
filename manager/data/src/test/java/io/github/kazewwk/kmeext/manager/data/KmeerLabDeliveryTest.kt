package io.github.kazewwk.kmeext.manager.data

import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.engine.ConfigSource
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.engine.ThemeRuntime
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.KmeerLabItem
import io.github.kazewwk.kmeext.manager.api.KmeerModule
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class KmeerLabDeliveryTest : ManagerTest() {
    @Test fun qqReadsManualPublication() = runTest { roundTrip(HostApp.QQ, live = false) }

    @Test fun wechatReadsImmediateLivePublication() = runTest { roundTrip(HostApp.WECHAT, live = true) }

    @Test fun switchingModulesPublishesTheNewThemeAndResetsOnlyThemeOverrides() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.library.initialize()
        val scheme = f.scheme
        val lab = scheme.kmeerLab
        scheme.useTheme(KmeerModule.HANA.baseId).getOrThrow()
        lab.update { themeOverrides }.getOrThrow()
        scheme.publishNow().getOrThrow()
        scheme.setLiveSync(true)
        runCurrent()
        advanceTimeBy(401)
        val before = f.service.prefs.getValue("bundleVersion") as Long
        val beforeCommits = f.service.events.count { it.startsWith("commit:bundle,") }
        val notifications = observeResets(scheme)

        scheme.useTheme(KmeerModule.USAGI.baseId).getOrThrow()
        runCurrent()

        val expected = themeOverrides.copy(blur = null, bubbleMargin = null, egg = KmeerLab.Egg(enabled = false, reverse = true))
        assertEquals(expected, lab.settings.value)
        assertEquals(expected, KmeerLab.fromJson(File(f.root, "kmeer-lab.json").readJson()))
        assertEquals(listOf(KmeerModule.USAGI.baseId), notifications)
        assertTrue(lab.pendingPublish.value)
        assertEquals(before, f.service.prefs["bundleVersion"])

        advanceTimeBy(401)
        assertTrue((f.service.prefs.getValue("bundleVersion") as Long) > before)
        assertEquals(beforeCommits + 1, f.service.events.count { it.startsWith("commit:bundle,") })
        assertFalse(lab.pendingPublish.value)
        BundleReader.open(f.storage.delivery.currentFile("bundle")!!.toPath()).use { bundle ->
            assertEquals(listOf(KmeerModule.USAGI.baseId), bundle.sources.map { it.id })
            assertEquals(expected, bundle.kmeerLab(HostApp.QQ.target()))
        }
    }

    @Test fun switchingSelectedSubThemesWithTheSameBaseResetsOverrides() = runTest {
        val f = fixture(backgroundScope)
        f.library.initialize()
        val base = KmeerModule.HANA.baseId
        val version = f.library.themes.value.single { it.id == base }.version
        val next = "test.other-child"
        for (id in listOf(CHILD_ID, next)) {
            val imported = f.library.import(archive(id = id, parent = base, parentVersion = version))
            assertTrue(imported.toString(), imported is ImportResult.Success)
        }
        val scheme = f.scheme
        val lab = scheme.kmeerLab
        scheme.useTheme(CHILD_ID).getOrThrow()
        lab.update { KmeerLab(blur = KmeerLab.Blur(home = false), egg = KmeerLab.Egg(keywords = emptyList())) }.getOrThrow()
        val notifications = observeResets(scheme)

        scheme.useTheme(next).getOrThrow()
        runCurrent()

        assertEquals(base, scheme.active.value.baseId)
        assertEquals(listOf(MixLayer(next)), scheme.active.value.layers)
        assertEquals(KmeerLab(), lab.settings.value)
        assertEquals(listOf(base), notifications)
    }

    @Test fun switchingWithoutOverridesEmitsNoResetNotification() = runTest {
        val f = fixture(backgroundScope)
        f.library.initialize()
        val scheme = f.scheme
        val notifications = observeResets(scheme)

        scheme.useTheme(KmeerModule.HANA.baseId).getOrThrow()
        runCurrent()

        assertEquals(KmeerModule.HANA.baseId, scheme.active.value.baseId)
        assertEquals(KmeerLab(), scheme.kmeerLab.settings.value)
        assertFalse(File(f.root, "kmeer-lab.json").exists())
        assertTrue(notifications.isEmpty())
    }

    @Test fun sameThemeSelectionAndStudioEditsKeepOverrides() = runTest {
        val f = fixture(backgroundScope)
        assertTrue(f.library.import(archive(id = CHILD_ID, parent = DEFAULT_THEME)) is ImportResult.Success)
        val scheme = f.scheme
        scheme.useTheme(CHILD_ID).getOrThrow()
        scheme.kmeerLab.update { themeOverrides }.getOrThrow()
        val notifications = observeResets(scheme)

        scheme.useTheme(CHILD_ID).getOrThrow()
        scheme.update { it.copy(layers = emptyList(), overrides = json(primary)) }.getOrThrow()
        runCurrent()

        assertEquals(themeOverrides, scheme.kmeerLab.settings.value)
        assertTrue(notifications.isEmpty())
    }

    @Test fun failedOverrideWriteKeepsPreviousTheme() = runTest {
        val f = fixture(backgroundScope)
        f.library.initialize()
        val scheme = f.scheme
        scheme.useTheme(KmeerModule.HANA.baseId).getOrThrow()
        scheme.kmeerLab.update { themeOverrides }.getOrThrow()
        val previous = scheme.active.value
        val file = File(f.root, "scheme.json")
        val saved = file.readText()
        val labFile = File(f.root, "kmeer-lab.json")
        assertTrue(labFile.delete() && labFile.mkdir())
        val notifications = observeResets(scheme)

        assertTrue(scheme.useTheme(KmeerModule.USAGI.baseId).isFailure)
        runCurrent()

        assertEquals(previous, scheme.active.value)
        assertEquals(saved, file.readText())
        assertEquals(themeOverrides, scheme.kmeerLab.settings.value)
        assertTrue(notifications.isEmpty())
    }

    private fun TestScope.observeResets(scheme: DefaultSchemeRepository): List<String> {
        val notifications = mutableListOf<String>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            scheme.labOverridesReset.collect { notifications += scheme.active.value.baseId }
        }
        return notifications
    }

    private val themeOverrides = KmeerLab(
        blur = KmeerLab.Blur(home = true, chat = false, side = true, other = false),
        bubbleMargin = KmeerLab.BubbleMargin(top = 0, bottom = -2, left = 4, right = 5),
        egg = KmeerLab.Egg(enabled = false, reverse = true, keywords = listOf("彩蛋")),
        fade = KmeerLab.Fade(homeTop = 64),
        topScale = 50,
        fold = KmeerLab.Fold(cutSize = 6),
        chat = KmeerLab.Chat(inputHint = "示例"),
        display = KmeerLab.Display(cameraEntry = false),
        experimental = KmeerLab.Experimental(antiRevoke = false),
    )

    private suspend fun TestScope.roundTrip(app: HostApp, live: Boolean) {
        val f = fixture(backgroundScope, legacy = false)
        f.library.initialize()
        val scheme = f.scheme
        val lab = scheme.kmeerLab
        scheme.publishNow().getOrThrow()
        val before = f.service.prefs.getValue("bundleVersion") as Long
        scheme.setLiveSync(live)

        val config = object : ConfigSource {
            override fun settings() = EngineSettings.from(f.service.preferences(), app.packageName)
            override fun openBundle(name: String): ParcelFileDescriptor {
                val received = temp.newFile().apply { writeBytes(f.service.files.getValue(name)) }
                return ParcelFileDescriptor.open(received, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            override fun openAdaptation(name: String): ParcelFileDescriptor? = null
            override fun listen(onChanged: () -> Unit): AutoCloseable? = null
        }
        val direct = Executor(Runnable::run)
        ThemeRuntime(config, app.target(), direct, direct).use { runtime ->
            runtime.loadInitial(config.settings())
            val notifications = mutableListOf<KmeerLab?>()
            runtime.subscribe { notifications += it?.kmeerLab }

            val requested = KmeerLab(
                blur = KmeerLab.Blur(chat = true),
                fade = KmeerLab.Fade(chatTop = 400),
                chat = KmeerLab.Chat(inputHint = "user-assets/prompt.txt"),
                egg = KmeerLab.Egg(keywords = listOf("a/keyword")),
                display = KmeerLab.Display(pullDownMiniApps = true),
            )
            val saved = lab.update { requested }.getOrThrow()
            assertEquals(requested.normalized(), saved)
            assertEquals(saved, KmeerLab.fromJson(File(f.root, "kmeer-lab.json").readJson()))

            if (!live) {
                assertTrue(lab.pendingPublish.value)
                assertEquals(before, f.service.prefs["bundleVersion"])
                scheme.publishNow().getOrThrow()
            }
            assertFalse(lab.pendingPublish.value)
            val published = config.settings()
            assertEquals(before + 1, published.bundleVersion)
            assertFalse("publishedKmeerLab" in f.service.prefs)

            val expected = saved
            val local = f.storage.delivery.currentFile("bundle")!!
            BundleReader.open(local.toPath()).use { bundle ->
                val wire = bundle.resolvedJson.objectAt("views")!!.objectAt(app.target().key)!!.objectAt("kmeerLab")!!
                assertEquals(expected.toJson(), wire)
            }
            runtime.reload(published)
            assertEquals(listOf(expected), notifications)
            val snapshot = requireNotNull(runtime.current)
            assertEquals(expected, snapshot.kmeerLab)
            assertEquals(expected, snapshot.kmeerLabView.overrides)
            assertEquals(100, snapshot.kmeerLabView.topScale)
            val effective = snapshot.kmeerLabView.resolve(KmeerLab(fade = KmeerLab.Fade(homeTop = 71)))
            assertEquals(KmeerLab.Fade(71, 120, 300, 120), effective.fade)
            assertEquals("user-assets/prompt.txt", effective.chat?.inputHint)
            assertEquals(true, effective.display?.pullDownMiniApps)

            assertEquals(published.bundleVersion, config.settings().bundleVersion)
            assertFalse(lab.pendingPublish.value)
            assertNull(lab.reset(KmeerLabItem.DISPLAY_PULL_DOWN_MINI_APPS).getOrThrow().display?.pullDownMiniApps)
        }
    }

    @Test fun pendingEditsSurviveRestartAndFailedDeliveryUntilAcknowledged() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        val original = f.scheme.kmeerLab
        assertTrue(original.update { it.copy(blur = KmeerLab.Blur(home = true, side = true)) }.isSuccess)
        val itemReset = original.reset(KmeerLabItem.BLUR_HOME).getOrThrow()
        assertEquals(KmeerLab.Blur(side = true), itemReset.blur)

        val delivery = Delivery(f.root, { f.service }, legacy = false)
        val scheme = DefaultSchemeRepository(context, f.root, f.library, f.userAssets, delivery, backgroundScope,
            io = StandardTestDispatcher(testScheduler))
        val lab = scheme.kmeerLab
        assertEquals(original.settings.value, lab.settings.value)
        assertTrue(lab.pendingPublish.value)

        f.service.failCommit = true
        scheme.setLiveSync(true)
        scheme.publishPendingLab()
        assertTrue(scheme.publish.value is PublishState.Failed)
        assertTrue(lab.pendingPublish.value)
        f.service.failCommit = false
        scheme.publishPendingLab()
        assertFalse(lab.pendingPublish.value)

        scheme.setLiveSync(false)
        assertEquals(KmeerLab(), lab.resetAll().getOrThrow())
        assertTrue(lab.pendingPublish.value)
        scheme.publishNow().getOrThrow()
        assertFalse(lab.pendingPublish.value)
    }

    @Test fun legacySettingsAndBundleIgnoreRetiredFields() = runTest {
        val saved = """{"blur":{"chat":true},"rotation":{"enabled":true,"intervalHours":8,"scope":"module"}}"""
        val root = temp.newFolder()
        File(root, "kmeer-lab.json").writeText(saved)
        val retiredState = File(root, "rotation.json").apply {
            writeText("""{"publishBlocked":true,"targetThemeId":"old.theme"}""")
        }
        val f = Fixture(root, context, backgroundScope, legacy = true)
        assertFalse(retiredState.exists())
        assertEquals(true, File(root, "scheme.json").readJson()?.flag("publishBlocked"))
        val expected = KmeerLab(blur = KmeerLab.Blur(chat = true))
        assertEquals(expected, f.scheme.kmeerLab.settings.value)

        val legacy = rawArchive(
            "resolved.json" to """{
                "bundleVersion":1,"generatedAt":"1970-01-01T00:00:00Z","sources":["test.theme@1.0.0"],
                "views":{"qq":{"light":{},"dark":{},"kmeerLab":$saved},
                         "wechat":{"light":{},"dark":{},"kmeerLab":$saved}}
            }""".trimIndent(),
            "rules.json" to """{"rules":[]}""",
            "index.json" to """{"assets":[]}""",
        )
        BundleReader.open(File(checkNotNull(legacy.path)).toPath()).use { bundle ->
            for (app in HostApp.entries) assertEquals(expected, bundle.kmeerLab(app.target()))
        }

        f.scheme.kmeerLab.update { it.copy(topScale = 50) }.getOrThrow()
        assertEquals(json("""{"blur":{"chat":true},"topScale":50}"""), File(root, "kmeer-lab.json").readJson())
    }

    @Test fun olderBundleResolvesDefaultsForBothHosts() {
        val legacy = rawArchive(
            "resolved.json" to """{
                "bundleVersion":1,"generatedAt":"1970-01-01T00:00:00Z","sources":["test.theme@1.0.0"],
                "views":{"qq":{"light":{},"dark":{}},"wechat":{"light":{},"dark":{}}}
            }""".trimIndent(),
            "rules.json" to """{"rules":[]}""",
            "index.json" to """{"assets":[]}""",
        )
        val config = object : ConfigSource {
            override fun settings() = EngineSettings(bundle = "legacy.kxbundle", bundleVersion = 1)
            override fun openBundle(name: String) =
                ParcelFileDescriptor.open(File(legacy.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
            override fun openAdaptation(name: String): ParcelFileDescriptor? = null
            override fun listen(onChanged: () -> Unit): AutoCloseable? = null
        }
        val direct = Executor(Runnable::run)
        for (app in HostApp.entries) {
            ThemeRuntime(config, app.target(), direct, direct).use { runtime ->
                runtime.loadInitial(config.settings())
                val snapshot = requireNotNull(runtime.current)
                assertEquals(KmeerLab(), snapshot.kmeerLab)
                assertEquals(KmeerLab.DEFAULTS, snapshot.kmeerLabView.resolve())
            }
        }
    }
}
