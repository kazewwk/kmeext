package io.github.kazewwk.kmeext.manager.data

import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.FrameworkCapability
import io.github.kazewwk.kmeext.manager.api.FrameworkState
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.Feature
import io.github.kazewwk.kmeext.manager.api.Quality
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class DeliveryTest : ManagerTest() {
    @Test fun remotelyWrittenBundleIsValidAndFilePrecedesPreferences() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.scheme.publishNow().getOrThrow()
        val name = f.service.prefs["bundle"] as String
        assertTrue(name.matches(Regex("kmeext-b-[0-9]+\\.kxbundle")))
        assertEquals("write:$name", f.service.events.first())
        assertTrue(f.service.events[1].startsWith("commit:bundle"))
        val remote = temp.newFile().apply { writeBytes(f.service.files.getValue(name)) }
        assertEquals(remote.sha256(), f.service.prefs["bundleSha256"])
        BundleReader.open(remote.toPath(), verify = true).use {
            assertEquals(f.service.prefs["bundleVersion"], it.bundleVersion)
        }
    }

    @Test fun remoteRetainsCurrentAndPreviousBundleOnly() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.service.files["unrelated.json"] = byteArrayOf(1)
        repeat(3) { i ->
            f.scheme.update { it.copy(overrides = json("""{"tokens":{"color":{"primary":"#12345$i"}}}""")) }.getOrThrow()
            f.scheme.publishNow().getOrThrow()
        }
        assertEquals(setOf("kmeext-b-2.kxbundle", "kmeext-b-3.kxbundle", "unrelated.json"), f.service.files.keys)
        assertEquals("kmeext-b-3.kxbundle", f.service.prefs["bundle"])
        assertEquals(3L, f.service.prefs["bundleVersion"])
    }

    @Test fun liveSyncRestartSkipsSameContentAndPrunesRemoteOrphans() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.library.initialize()
        f.scheme.setLiveSync(true)
        f.scheme.publishNow().getOrThrow()
        f.scheme.update { it.copy(overrides = json("""{"tokens":{"color":{"primary":"#123456"}}}""")) }.getOrThrow()
        f.scheme.publishNow().getOrThrow()
        val current = f.service.files.getValue("kmeext-b-2.kxbundle").clone()
        f.service.files["kmeext-b-99.kxbundle"] = byteArrayOf(1)
        f.service.events.clear()

        val reopened = Delivery(f.root, { f.service }, legacy = false)
        val scheme = DefaultSchemeRepository(context, f.root, f.library, f.userAssets, reopened, backgroundScope,
            io = StandardTestDispatcher(testScheduler))
        runCurrent()
        advanceTimeBy(401)
        runCurrent()
        assertTrue(scheme.publish.value is io.github.kazewwk.kmeext.manager.api.PublishState.Published)
        assertEquals(listOf("delete:kmeext-b-99.kxbundle"), f.service.events)
        assertEquals(setOf("kmeext-b-1.kxbundle", "kmeext-b-2.kxbundle"), f.service.files.keys)
        assertArrayEquals(current, f.service.files.getValue("kmeext-b-2.kxbundle"))
        assertEquals(2L, f.service.prefs["bundleVersion"])
    }

    @Test fun cleanupRemovesAllBundleFilesButLeavesAdaptationAndUnrelatedFiles() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.scheme.publishNow().getOrThrow()
        f.service.files["kmeext-b-98.kxbundle"] = byteArrayOf(1)
        f.service.files["kmeext-b-99.kxbundle"] = byteArrayOf(2)
        f.service.files["other"] = byteArrayOf(3)
        f.storage.delivery.publishAdaptation(cacheFor())
        val adaptation = f.service.prefs["adapt.com.tencent.mobileqq"]
        f.service.events.clear()

        f.scheme.cleanupHosts().getOrThrow()
        assertEquals(setOf("other", adaptation), f.service.files.keys)
        assertTrue(f.service.events.first().startsWith("commit:bundle"))
        assertNull(f.storage.delivery.currentFile("bundle"))
        assertNull(f.service.prefs["bundle"])
    }

    @Test fun cleanupFencesAnInFlightPublicationUntilManualPublish() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.scheme.publishNow().getOrThrow()
        val scheme = DefaultSchemeRepository(context, f.root, f.library, f.userAssets, f.storage.delivery,
            backgroundScope, Dispatchers.IO)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        f.service.beforeListFiles = {
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS))
        }
        val publishing = async(Dispatchers.Default) { scheme.publishNow() }
        try {
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            val cleanup = async(start = CoroutineStart.UNDISPATCHED) { scheme.cleanupHosts() }
            release.countDown()
            assertTrue(publishing.await().isFailure)
            cleanup.await().getOrThrow()
        } finally {
            release.countDown()
            f.service.beforeListFiles = null
        }
        assertNull(f.storage.delivery.currentFile("bundle"))
        assertNull(f.service.prefs["bundle"])
        scheme.setLiveSync(true)
        scheme.kmeerLab.update {
            it.copy(blur = KmeerLab.Blur(chat = true))
        }.getOrThrow()
        assertNull(f.storage.delivery.currentFile("bundle"))
        assertNull(f.service.prefs["bundle"])
        scheme.publishNow().getOrThrow()
        assertNotNull(f.storage.delivery.currentFile("bundle"))
        assertNotNull(f.service.prefs["bundle"])
    }

    @Test fun failedWriteLeavesCurrentPointerAndCanRetry() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.scheme.publishNow().getOrThrow()
        f.scheme.update { it.copy(overrides = json("""{"tokens":{"color":{"primary":"#123456"}}}""")) }.getOrThrow()
        f.service.failWrite = true
        assertTrue(f.scheme.publishNow().isFailure)
        assertEquals("kmeext-b-1.kxbundle", f.service.prefs["bundle"])
        assertEquals("kmeext-b-1.kxbundle", f.storage.delivery.preferences().text("bundle"))
        f.service.failWrite = false
        f.scheme.publishNow().getOrThrow()
        assertEquals(setOf("kmeext-b-1.kxbundle", "kmeext-b-3.kxbundle"), f.service.files.keys)
    }

    @Test fun uncertainPreferenceCommitStillPreservesPreviousAcknowledgedBundle() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.scheme.publishNow().getOrThrow()
        f.scheme.update { it.copy(overrides = json("""{"tokens":{"color":{"primary":"#123456"}}}""")) }.getOrThrow()
        f.service.failCommit = true
        f.service.failAfterLocalPreferenceUpdate = true
        assertTrue(f.scheme.publishNow().isFailure)
        assertEquals("kmeext-b-1.kxbundle", f.storage.delivery.preferences().text("bundle"))
        f.service.failCommit = false
        f.scheme.publishNow().getOrThrow()
        assertEquals(setOf("kmeext-b-1.kxbundle", "kmeext-b-3.kxbundle"), f.service.files.keys)
    }

    @Test fun versionDoesNotReuseRemoteOrphanFile() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.service.files["kmeext-b-88.kxbundle"] = byteArrayOf(8)
        f.service.prefs["bundleVersion"] = 99L
        f.scheme.publishNow().getOrThrow()
        assertEquals(100L, f.service.prefs["bundleVersion"])
    }

    @Test fun legacyPublishesWithoutRemoteService() = runTest {
        val f = fixture(backgroundScope, legacy = true)
        f.storage.framework = { null }
        f.scheme.publishNow().getOrThrow()
        assertTrue(f.storage.delivery.currentFile("bundle")!!.isFile)
        assertTrue(f.service.events.isEmpty())
    }

    @Test fun inactiveModernAllowsEditsButReportsPublishFailure() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.storage.framework = { null }
        assertSame(FrameworkState.Inactive, f.framework.state.value)
        assertTrue(f.scheme.update { it.copy(name = "offline") }.isSuccess)
        assertTrue(f.scheme.publishNow().isFailure)
    }

    @Test fun remoteAdaptNamesAndRetentionArePerPackage() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.storage.delivery.publishAdaptation(cacheFor(version = 500))
        f.storage.delivery.publishAdaptation(cacheFor(app = HostApp.WECHAT, version = 80))
        f.storage.delivery.publishAdaptation(cacheFor(version = 501))
        f.storage.delivery.publishAdaptation(cacheFor(version = 502))
        assertEquals(setOf("kmeext-adapt-com.tencent.mm-80-2.json", "kmeext-adapt-com.tencent.mobileqq-501-3.json",
            "kmeext-adapt-com.tencent.mobileqq-502-4.json"), f.service.files.keys)
        assertEquals("kmeext-adapt-com.tencent.mobileqq-502-4.json", f.service.prefs["adapt.com.tencent.mobileqq"])
    }

    @Test fun clearingAdaptationRemovesPointerBeforeFilesPerHost() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.storage.delivery.publishAdaptation(cacheFor())
        f.storage.delivery.publishAdaptation(cacheFor(HostApp.WECHAT))
        f.service.events.clear()
        f.settings.clearAdaptationCache(HostApp.QQ).getOrThrow()
        assertNull(f.storage.delivery.currentFile("adapt.com.tencent.mobileqq"))
        assertNotNull(f.storage.delivery.currentFile("adapt.com.tencent.mm"))
        assertTrue(f.service.events.first().startsWith("commit:adapt.com.tencent.mobileqq"))
        assertEquals(1, f.service.files.size)
    }

    @Test fun reloadAndSafeModeSequencesAdvanceFromRemoteValues() {
        val service = FakeFramework()
        val delivery = Delivery(temp.newFolder(), { service }, legacy = false)
        service.prefs["safeModeResetSeq"] = 6
        service.prefs[Delivery.reloadKey(HostApp.QQ)] = 7L
        delivery.increment("safeModeResetSeq")
        delivery.increment(Delivery.reloadKey(HostApp.QQ))
        assertEquals(7L, service.prefs["safeModeResetSeq"])
        assertEquals(8L, service.prefs[Delivery.reloadKey(HostApp.QQ)])
        assertNull(service.prefs[Delivery.reloadKey(HostApp.WECHAT)])
    }

    @Test fun settingsPersistAndSendTypedPreferences() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.settings.update { it.copy(quality = Quality.LOW, fpsCap = 30, pauseOnPowerSave = false,
            features = it.features + (Feature.GLASS to false), verboseLog = true) }
        val reopened = Delivery(f.root, { null }, legacy = false)
        assertEquals(f.settings.settings.value, decodeSettings(reopened.preferences()))
        assertEquals(mapOf("quality" to "LOW", "fpsCap" to 30, "pauseOnPowerSave" to false,
            "features" to "glass", "verbose" to true, HOST_QUERY_ENABLED to true), f.service.prefs)
    }

    @Test fun settingsEditedOfflineSyncOnceFrameworkConnects() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        f.storage.framework = { f.framework.remote.value }
        assertTrue(f.settings.settings.value.hostQueryEnabled)
        f.settings.update { it.copy(fpsCap = 30, hostQueryEnabled = false) }
        assertTrue(f.service.prefs.isEmpty())
        f.framework.connect(f.service)
        runCurrent()
        assertEquals(30, f.service.prefs["fpsCap"])
        assertEquals(false, f.service.prefs[HOST_QUERY_ENABLED])
        assertFalse(decodeSettings(f.storage.delivery.preferences()).hostQueryEnabled)
        f.settings.update { it.copy(hostQueryEnabled = true) }
        assertEquals(true, f.service.prefs[HOST_QUERY_ENABLED])
    }

    @Test fun validAdaptationOverridePublishesAfterSchemaCheck() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        val json = cacheFor().json
        f.settings.importAdaptationOverride(input("override.json", json.toString().toByteArray())).getOrThrow()
        val name = f.service.prefs["adapt.com.tencent.mobileqq"] as String
        assertEquals(json, json(f.service.files.getValue(name).decodeToString()))
        assertEquals(1, f.storage.reports.reports.value.getValue(HostApp.QQ).adaptation.located)
    }

    @Test fun invalidAdaptationOverrideDoesNotPublish() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        assertTrue(f.settings.importAdaptationOverride(input("bad.json", """{"schema":2}""".toByteArray())).isFailure)
        assertTrue(f.service.events.isEmpty())
    }

    @Test fun schemaRejectsUnknownDescriptorsAndConflictingFinderKeys() {
        assertThrows(IllegalArgumentException::class.java) { cacheFor(results = mapOf("reader" to "bad")) }
        assertThrows(IllegalArgumentException::class.java) { cacheFor(failures = mapOf("reader" to "missing")) }
    }

    @Test fun api100NeverReadsPropertiesOrRequestsScope() = runTest {
        val framework = DefaultFrameworkRepository(backgroundScope, bind = false)
        val old = FakeFramework(apiVersion = 100)
        framework.connect(old)
        runCurrent()
        val active = framework.state.value as FrameworkState.Active
        assertEquals(setOf(FrameworkCapability.REMOTE_FILES, FrameworkCapability.REMOTE_PREFERENCES), active.capabilities)
        assertTrue(framework.requestScope(HostApp.QQ).isFailure)
        assertEquals(0, old.propertyReads)
        assertEquals(0, old.scopeRequests)
    }

    @Test fun modernScopeApprovalUpdatesStateAndDisconnectBecomesInactive() = runTest {
        val framework = DefaultFrameworkRepository(backgroundScope, bind = false)
        val service = FakeFramework()
        framework.connect(service)
        runCurrent()
        framework.requestScope(HostApp.QQ).getOrThrow()
        val active = framework.state.value as FrameworkState.Active
        assertEquals("Test Vector", active.name)
        assertEquals(102, active.apiVersion)
        assertEquals(setOf(HostApp.QQ.packageName), active.scope)
        framework.disconnect(service)
        assertSame(FrameworkState.Inactive, framework.state.value)
    }

    @Test fun frameworkWithoutRemoteCapabilityOnlyReportsScopeRequest() = runTest {
        val framework = DefaultFrameworkRepository(backgroundScope, bind = false)
        framework.connect(FakeFramework(supportsRemote = false))
        runCurrent()
        assertEquals(setOf(FrameworkCapability.SCOPE_REQUEST), (framework.state.value as FrameworkState.Active).capabilities)
        assertNull(framework.remote.value)
    }
}
