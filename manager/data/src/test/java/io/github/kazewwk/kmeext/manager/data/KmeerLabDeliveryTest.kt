package io.github.kazewwk.kmeext.manager.data

import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.engine.ConfigSource
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.engine.ThemeRuntime
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.KmeerLabItem
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
class KmeerLabDeliveryTest : ManagerTest() {
    @Test fun qqReadsManualPublication() = runTest { roundTrip(HostApp.QQ, live = false) }

    @Test fun wechatReadsImmediateLivePublication() = runTest { roundTrip(HostApp.WECHAT, live = true) }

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
                rotation = KmeerLab.Rotation(true, 12, KmeerLab.Rotation.Scope.MODULE),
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

            val expected = saved.copy(rotation = null)
            val local = f.storage.delivery.currentFile("bundle")!!
            BundleReader.open(local.toPath()).use { bundle ->
                val wire = bundle.resolvedJson.objectAt("views")!!.objectAt(app.target().key)!!.objectAt("kmeerLab")!!
                assertEquals(expected.toHostJson(), wire)
                assertFalse("rotation" in wire)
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
            assertNull(effective.rotation)
            assertEquals(true, effective.display?.pullDownMiniApps)

            val rotationReset = lab.reset(KmeerLabItem.ROTATION_ENABLED).getOrThrow()
            assertEquals(KmeerLab.Rotation(intervalHours = 12, scope = KmeerLab.Rotation.Scope.MODULE), rotationReset.rotation)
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
                assertEquals(KmeerLab.DEFAULTS.copy(rotation = null), snapshot.kmeerLabView.resolve())
            }
        }
    }
}
