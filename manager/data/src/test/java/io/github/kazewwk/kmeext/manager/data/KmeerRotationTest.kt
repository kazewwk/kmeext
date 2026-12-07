package io.github.kazewwk.kmeext.manager.data

import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class KmeerRotationTest : ManagerTest() {
    private val scope = KmeerLab.Rotation.Scope.MODULE
    private val home = "kmeer.compat.hana"
    private val targets = (1..3).map { "rotation.child$it" }

    private suspend fun TestScope.prepare(): Fixture {
        val f = fixture(backgroundScope, legacy = false)
        for (id in targets) {
            check(f.library.import(archive(id = id, parent = home, parentVersion = "*")) is io.github.kazewwk.kmeext.manager.api.ImportResult.Success)
        }
        f.scheme.useTheme(home).getOrThrow()
        runCurrent()
        return f
    }

    private suspend fun DefaultSchemeRepository.rotation(enabled: Boolean, hours: Int = 1) {
        kmeerLab.update { it.copy(rotation = KmeerLab.Rotation(enabled, hours, scope)) }.getOrThrow()
    }

    @Test fun repeatedRotationAndDeliveryRetryPreserveStudioAndRestoreItsBundle() = runTest {
        val f = prepare()
        check(f.library.import(archive(id = "rotation.mix", parent = "kmeer.compat.usagi", parentVersion = "*"))
            is io.github.kazewwk.kmeext.manager.api.ImportResult.Success)
        runCurrent()
        f.scheme.update {
            it.copy(layers = listOf(MixLayer("rotation.mix")),
                overrides = json("""{"tokens":{"color":{"primary":"#abc123"}}}"""),
                perConversation = mapOf("qq:42" to json("""{"background":"#456789"}""")))
        }.getOrThrow()
        val before = f.scheme.active.value
        f.scheme.setLiveSync(true)
        runCurrent()
        advanceTimeBy(401)
        runCurrent()
        f.scheme.rotation(true)
        f.scheme.kmeerLab.update { it.copy(blur = KmeerLab.Blur(chat = true)) }.getOrThrow()

        f.service.failWrite = true
        assertTrue(f.scheme.rotateTheme().isFailure)
        val selected = f.root.resolve("rotation.json").readJson()!!.text("targetThemeId")
        assertTrue(selected in targets)
        assertTrue(f.library.delete(checkNotNull(selected)).isFailure)
        assertFalse(f.root.resolve("rotation.json").readJson()!!.flag("published")!!)
        f.service.failWrite = false
        f.scheme.rotateTheme(retry = true).getOrThrow()
        assertEquals(selected, f.root.resolve("rotation.json").readJson()!!.text("targetThemeId"))
        withBundle(f) { bundle ->
            assertTrue(bundle.sources.any { it.id == selected })
            assertFalse(bundle.sources.any { it.id == "rotation.mix" })
            assertFalse(bundle.view(HostTarget.QQ).json.toString().contains("abc123", true))
            assertFalse(bundle.view(HostTarget.QQ).json.toString().contains("qq:42"))
            assertEquals(true, bundle.kmeerLab(HostTarget.QQ).blur?.chat)
        }
        f.scheme.rotateTheme().getOrThrow()
        assertNotEquals(selected, f.root.resolve("rotation.json").readJson()!!.text("targetThemeId"))
        assertEquals(before, f.scheme.active.value)
        f.scheme.rotation(false)
        assertEquals(before, f.scheme.active.value)
        withBundle(f) { bundle ->
            assertTrue(bundle.sources.any { it.id == "rotation.mix" })
            assertTrue(bundle.view(HostTarget.QQ).json.toString().contains("abc123", true))
            assertTrue(bundle.view(HostTarget.QQ).json.toString().contains("qq:42"))
        }
    }

    @Test fun cleanupWinsAgainstInFlightRotationAndLaterWorkerRetry() = runTest {
        val f = prepare()
        f.scheme.publishNow().getOrThrow()
        val repo = DefaultSchemeRepository(context, f.root, f.library, f.userAssets, f.storage.delivery,
            backgroundScope, Dispatchers.IO)
        repo.rotation(true)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        f.service.beforeListFiles = {
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS))
        }
        val worker = async(Dispatchers.Default) { repo.rotateTheme() }
        try {
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            val cleanup = async(start = CoroutineStart.UNDISPATCHED) { repo.cleanupHosts() }
            release.countDown()
            worker.await()
            cleanup.await().getOrThrow()
        } finally {
            release.countDown()
            f.service.beforeListFiles = null
        }
        assertEquals(false, repo.kmeerLab.settings.value.rotation?.enabled)
        assertNull(f.root.resolve("rotation.json").readJson()?.text("targetThemeId"))
        assertNull(f.storage.delivery.currentFile("bundle"))
        assertNull(f.service.prefs["bundle"])
        repo.rotateTheme(retry = true).getOrThrow()
        repo.publishPendingLab()
        assertNull(f.storage.delivery.currentFile("bundle"))
        assertNull(f.service.prefs["bundle"])
        repo.publishNow().getOrThrow()
        assertNotNull(f.storage.delivery.currentFile("bundle"))
        assertNotNull(f.service.prefs["bundle"])
    }

    @Test fun retriesAbandonASelectionAfterManualThemeChangeAndRespectEligibility() = runTest {
        val f = prepare()
        f.scheme.publishNow().getOrThrow()
        val before = f.storage.delivery.currentFile("bundle")
        f.scheme.rotation(true)
        f.service.failWrite = true
        assertTrue(f.scheme.rotateTheme().isFailure)
        f.scheme.useTheme(targets.first()).getOrThrow()
        f.service.failWrite = false
        f.scheme.rotateTheme(retry = true).getOrThrow()
        assertEquals(before, f.storage.delivery.currentFile("bundle"))
        assertNull(f.root.resolve("rotation.json").readJson()?.text("targetThemeId"))

        f.scheme.useTheme(home).getOrThrow()
        val other = "rotation.qq.only"
        f.library.import(archive(id = other, parent = home, parentVersion = "*", targets = """["qq"]"""))
        runCurrent()
        assertEquals(targets.toSet(), f.scheme.rotationStatus.value.candidates[scope])
        f.library.delete(targets.first()).getOrThrow()
        runCurrent()
        assertEquals(2, f.scheme.rotationStatus.value.candidates[scope]?.size)
        f.scheme.rotateTheme().getOrThrow()
        assertEquals(before, f.storage.delivery.currentFile("bundle"))
    }

    @Test fun manualSyncOffKeepsLabAndUserRestorePendingWithoutExtraPublications() = runTest {
        val f = prepare()
        f.scheme.publishNow().getOrThrow()
        val original = f.scheme.active.value
        val before = f.service.events.count { it.startsWith("write:") }
        f.scheme.kmeerLab.update { it.copy(blur = KmeerLab.Blur(chat = true)) }.getOrThrow()
        f.scheme.rotation(true, hours = 1)
        f.scheme.rotation(true, hours = 8)
        assertTrue(f.scheme.kmeerLab.pendingPublish.value)
        assertEquals(before, f.service.events.count { it.startsWith("write:") })
        f.scheme.rotateTheme().getOrThrow()
        f.scheme.rotation(false)
        assertEquals(original, f.scheme.active.value)
        assertEquals(PublishState.Pending, f.scheme.publish.value)
        assertEquals(before + 1, f.service.events.count { it.startsWith("write:") })
        f.scheme.publishNow().getOrThrow()
        assertEquals(before + 2, f.service.events.count { it.startsWith("write:") })
    }

    @Test fun liveSyncPublishesHostChangesButRotationFieldsOnlyReschedule() = runTest {
        val f = prepare()
        f.scheme.setLiveSync(true)
        runCurrent()
        advanceTimeBy(401)
        runCurrent()
        val initial = f.service.events.count { it.startsWith("write:") }
        f.scheme.rotation(true)
        f.scheme.rotation(true, hours = 8)
        assertEquals(initial, f.service.events.count { it.startsWith("write:") })
        f.scheme.kmeerLab.update { it.copy(blur = KmeerLab.Blur(home = true)) }.getOrThrow()
        assertEquals(initial + 1, f.service.events.count { it.startsWith("write:") })
        f.scheme.rotation(false)
        assertEquals(initial + 1, f.service.events.count { it.startsWith("write:") })
    }

    @Test fun schedulesOnlyEnabledEligibleRotationAndUsesChangedInterval() {
        val initial = KmeerLab.Rotation(enabled = true, intervalHours = 1)
        assertEquals(60L, rotationDelayMinutes(initial, eligible = true))
        assertEquals(720L, rotationDelayMinutes(initial.copy(intervalHours = 12), eligible = true))
        assertNull(rotationDelayMinutes(initial, eligible = false))
        assertNull(rotationDelayMinutes(initial.copy(enabled = false), eligible = true))
    }

    private fun withBundle(f: Fixture, inspect: (BundleReader) -> Unit) {
        BundleReader.open(checkNotNull(f.storage.delivery.currentFile("bundle")).toPath()).use(inspect)
    }
}
