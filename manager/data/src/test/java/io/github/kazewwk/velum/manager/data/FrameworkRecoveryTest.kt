package io.github.kazewwk.velum.manager.data

import io.github.kazewwk.velum.manager.api.HostApp
import io.github.kazewwk.velum.manager.api.PublishState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class FrameworkRecoveryTest : ManagerTest() {
    @Test fun scopeWithClearedPreferencesAndFilesRepushesLastDelivery() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.service.scopes += HostApp.QQ.packageName
        f.framework.connect(f.service)
        runCurrent()
        f.scheme.publishNow().getOrThrow()
        f.storage.delivery.increment("safeModeResetSeq")
        val expected = f.service.files.getValue("b-1.vbundle")
        f.service.prefs.clear()
        f.service.files.clear()
        f.service.events.clear()
        val recovery = FrameworkRecovery(false, f.framework, f.storage.delivery, f.scheme::publishNow)
        recovery.refresh().getOrThrow()
        assertFalse(recovery.scopeCleared.value)
        assertArrayEquals(expected, f.service.files.getValue("b-1.vbundle"))
        assertEquals("write:b-1.vbundle", f.service.events.first())
        assertEquals(1L, f.service.prefs["bundleVersion"])
        assertEquals(1L, f.service.prefs["safeModeResetSeq"])
    }

    @Test fun remotePartialFileIsOverwrittenBeforeRestoringThePointer() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.service.scopes += HostApp.QQ.packageName
        f.framework.connect(f.service)
        runCurrent()
        f.scheme.publishNow().getOrThrow()
        val expected = f.service.files.getValue("b-1.vbundle")
        f.service.prefs.clear()
        f.service.files["b-1.vbundle"] = byteArrayOf(1)
        val recovery = FrameworkRecovery(false, f.framework, f.storage.delivery, f.scheme::publishNow)
        recovery.refresh().getOrThrow()
        assertArrayEquals(expected, f.service.files.getValue("b-1.vbundle"))
        assertEquals("b-1.vbundle", f.service.prefs["bundle"])
    }

    @Test fun olderRemotePointerIsReplacedAndNewerPointerIsPreserved() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.service.scopes += HostApp.QQ.packageName
        f.framework.connect(f.service)
        runCurrent()
        f.scheme.publishNow().getOrThrow()
        f.scheme.update { it.copy(overrides = json("""{"tokens":{"color":{"primary":"#123456"}}}""")) }.getOrThrow()
        f.scheme.publishNow().getOrThrow()
        val recovery = FrameworkRecovery(false, f.framework, f.storage.delivery, f.scheme::publishNow)
        f.service.prefs["bundleVersion"] = 1L
        f.service.prefs["bundle"] = "b-1.vbundle"
        recovery.refresh().getOrThrow()
        assertEquals("b-2.vbundle", f.service.prefs["bundle"])
        f.service.prefs["bundleVersion"] = 99L
        f.service.prefs["bundle"] = "b-99.vbundle"
        recovery.refresh().getOrThrow()
        assertEquals("b-99.vbundle", f.service.prefs["bundle"])
    }

    @Test fun clearedScopePromptsRecoveryAndReappliesTheCurrentTheme() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.service.scopes += HostApp.entries.map(HostApp::packageName)
        f.framework.connect(f.service)
        runCurrent()
        f.scheme.publishNow().getOrThrow()
        val recovery = FrameworkRecovery(false, f.framework, f.storage.delivery, f.scheme::publishNow)
        recovery.refresh().getOrThrow()
        f.service.scopes.clear()
        f.service.prefs.clear()
        f.service.files.clear()
        recovery.refresh().getOrThrow()
        assertTrue(recovery.scopeCleared.value)
        assertNull(f.service.prefs["bundle"])
        recovery.restore().getOrThrow()
        assertEquals(2, f.service.scopeRequests)
        assertEquals(2L, f.service.prefs["bundleVersion"])
        assertFalse(recovery.scopeCleared.value)
    }

    @Test fun firstModernLaunchAndLegacyVariantWithEmptyScopeDoNotPromptRecovery() = runTest {
        for (legacy in listOf(false, true)) {
            val f = fixture(backgroundScope, legacy = legacy)
            f.framework.connect(f.service)
            runCurrent()
            if (legacy) f.scheme.publishNow().getOrThrow()
            val recovery = FrameworkRecovery(legacy, f.framework, f.storage.delivery, f.scheme::publishNow)
            recovery.refresh().getOrThrow()
            assertFalse(recovery.scopeCleared.value)
            assertEquals(0, f.service.scopeRequests)
        }
    }

    @Test fun cleanupAdvancesRemoteSequenceAndClearsPointersInOneCommit() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.service.scopes += HostApp.QQ.packageName
        f.framework.connect(f.service)
        runCurrent()
        f.scheme.publishNow().getOrThrow()
        f.scheme.setLiveSync(true)
        f.service.prefs["cleanupSeq"] = 6L
        f.service.events.clear()
        f.scheme.cleanupHosts().getOrThrow()
        assertEquals(listOf("commit:bundle,bundleVersion,bundleSha256,cleanupSeq", "delete:b-1.vbundle"), f.service.events)
        assertEquals(7L, f.service.prefs["cleanupSeq"])
        assertEquals(7L, f.storage.delivery.preferences().number("cleanupSeq"))
        assertNull(f.storage.delivery.currentFile("bundle"))
        assertNull(f.service.prefs["bundleVersion"])
        assertNull(f.service.prefs["bundleSha256"])
        assertFalse(f.scheme.liveSync.value)
        assertSame(PublishState.Idle, f.scheme.publish.value)
        val recovery = FrameworkRecovery(false, f.framework, f.storage.delivery, f.scheme::publishNow)
        recovery.refresh().getOrThrow()
        assertNull(f.service.prefs["bundle"])
    }
}
