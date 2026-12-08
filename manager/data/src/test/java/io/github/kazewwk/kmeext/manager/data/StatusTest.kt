package io.github.kazewwk.kmeext.manager.data

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.LogEntry
import io.github.kazewwk.kmeext.manager.api.SafeModeState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder
import java.io.File
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class StatusTest : ManagerTest() {
    @After fun resetBinderUid() = ShadowBinder.reset()

    @Test fun providerDeniesNonHostUidEvenWithSpoofedPackageExtra() {
        val (_, provider) = provider()
        val pm = shadowOf(context.packageManager)
        pm.setPackagesForUid(4199, "other.app")
        ShadowBinder.setCallingUid(4199)
        val extras = Bundle().apply { putString("pkg", HostApp.QQ.packageName) }
        for (method in listOf("heartbeat", "log", "adaptReport", "safeMode", "settings")) {
            assertThrows(SecurityException::class.java) { provider.call(method, HostApp.QQ.packageName, extras) }
        }
        assertThrows(SecurityException::class.java) { provider.openFile(uri("bundle"), "r") }
    }

    @Test fun packageNameClaimWithoutInstalledMatchingUidIsRejected() {
        val (_, provider) = provider()
        installHost(HostApp.QQ, 4100)
        shadowOf(context.packageManager).setPackagesForUid(4199, HostApp.QQ.packageName)
        ShadowBinder.setCallingUid(4199)
        assertThrows(SecurityException::class.java) { provider.call("heartbeat", null, null) }
    }

    @Test fun onlyActualHostUidDeterminesReportOwnership() {
        val (storage, provider) = provider()
        setCaller(HostApp.QQ)
        val extras = Bundle().apply { putLong("loadedBundleVersion", 61); putString("pkg", HostApp.WECHAT.packageName) }
        assertTrue(provider.call("heartbeat", HostApp.WECHAT.packageName, extras).getBoolean("ok"))
        val report = storage.reports.reports.value.getValue(HostApp.QQ)
        assertEquals(61L, report.loadedBundle)
        assertNotNull(report.lastSeen)
        assertNull(storage.reports.reports.value[HostApp.WECHAT])
        assertEquals(report, StatusStore(storage.root).reports.value[HostApp.QQ])
    }

    @Test fun heartbeatModeSurvivesReloadAndReachesHostStatus() = runTest {
        val (storage, provider) = provider()
        setCaller(HostApp.QQ)
        val registry = DefaultFrameworkRepository(backgroundScope)
        fun send(mode: String, disabled: Boolean) {
            provider.call("heartbeat", null, Bundle().apply {
                putString("hostMode", mode)
                putBoolean("transparencyDisabled", disabled)
            })
        }

        send("SIMPLE", true)
        provider.call("heartbeat", null, Bundle())
        val durable = StatusStore(storage.root)
        val hosts = DefaultHostRepository(context, registry, durable, storage.delivery, FinderCatalog.Empty, backgroundScope)
        hosts.refresh()
        val qq = hosts.hosts.value.first { it.app == HostApp.QQ }
        assertEquals("SIMPLE", qq.hostMode)
        assertTrue(qq.transparencyDisabled)
        assertNull(hosts.hosts.value.first { it.app == HostApp.WECHAT }.hostMode)

        send("ELDERLY", true)
        assertEquals("ELDERLY", StatusStore(storage.root).reports.value.getValue(HostApp.QQ).hostMode)
        send("DEFAULT", false)
        val cleared = StatusStore(storage.root).reports.value.getValue(HostApp.QQ)
        assertEquals("DEFAULT", cleared.hostMode)
        assertFalse(cleared.transparencyDisabled)
    }

    @Test fun heartbeatWithoutBundleVersionPreservesLastReportedVersion() {
        val (storage, provider) = provider()
        setCaller(HostApp.WECHAT)
        provider.call("heartbeat", null, Bundle().apply { putLong("loadedBundleVersion", 8) })
        provider.call("heartbeat", null, null)
        assertEquals(8L, storage.reports.reports.value.getValue(HostApp.WECHAT).loadedBundle)
        provider.call("heartbeat", null, Bundle().apply { putLong("loadedBundleVersion", 0) })
        assertNull(storage.reports.reports.value.getValue(HostApp.WECHAT).loadedBundle)
    }

    @Test fun adaptReportAndSafeModeReachPersistentStore() {
        val (storage, provider) = provider()
        setCaller(HostApp.QQ)
        provider.call("adaptReport", null, Bundle().apply {
            putInt("located", 1)
            putInt("total", 2)
            putParcelableArrayList("missing", arrayListOf(Bundle().apply {
                putString("key", "qq.test"); putString("title", "测试"); putString("detail", "ambiguous")
            }))
        })
        provider.call("safeMode", null, Bundle().apply {
            putString("level", "REDUCED"); putString("reason", "crash"); putLong("sinceMillis", 40)
        })
        val durable = StatusStore(storage.root).reports.value.getValue(HostApp.QQ)
        assertEquals(Adaptation.Status.PARTIAL, durable.adaptation.status)
        assertEquals("ambiguous", durable.adaptation.missing.single().detail)
        assertEquals(SafeModeState(SafeModeState.Level.REDUCED, "crash", 40), durable.safeMode)
    }

    @Test fun invalidAdaptationCountsAreRejected() {
        val (storage, provider) = provider()
        setCaller(HostApp.QQ)
        assertThrows(IllegalArgumentException::class.java) {
            provider.call("adaptReport", null, Bundle().apply { putInt("located", 3); putInt("total", 2) })
        }
        assertTrue(storage.reports.reports.value.isEmpty())
    }

    @Test fun legacySettingsExposeTypedValuesAndOnlyCallersReloadSequence() {
        val (storage, provider) = provider()
        setCaller(HostApp.QQ)
        storage.delivery.settings(mapOf("quality" to "HIGH", "fpsCap" to 30, "features" to "glass",
            "pauseOnPowerSave" to false, "verbose" to true))
        storage.delivery.increment(Delivery.reloadKey(HostApp.QQ))
        storage.delivery.increment("safeModeResetSeq")
        val settings = provider.call("settings", null, null)
        assertEquals("HIGH", settings.getString("quality"))
        assertEquals(30, settings.getInt("fpsCap"))
        assertEquals("glass", settings.getString("features"))
        assertFalse(settings.getBoolean("pauseOnPowerSave"))
        assertTrue(settings.getBoolean("verbose"))
        assertEquals(1L, settings.getLong("safeModeResetSeq"))
        assertEquals(1L, settings.getLong("reloadSeq"))
        setCaller(HostApp.WECHAT)
        assertEquals(0L, provider.call("settings", null, null).getLong("reloadSeq"))
    }

    @Test fun legacyProviderOpensReadOnlyCurrentBundleAndOwnAdaptation() {
        val (storage, provider) = provider()
        storage.delivery.publishBundle { _, file -> file.writeText("test bundle") }
        storage.delivery.publishAdaptation(cacheFor(HostApp.QQ))
        setCaller(HostApp.QQ)
        assertEquals("test bundle", ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(uri("bundle"), "r"))
            .bufferedReader().use { it.readText() })
        val cacheBytes = ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(uri("adapt"), "r")).use { it.readBytes() }
        assertEquals(HostApp.QQ, AdaptationCache.parse(json(cacheBytes.decodeToString())).app)
        val key = Delivery.adaptKey(HostApp.QQ)
        val firstPointer = provider.call("settings", null, null).getString(key)
        assertEquals(storage.delivery.currentFile(key)!!.name, firstPointer)
        storage.delivery.publishAdaptation(cacheFor(HostApp.QQ))
        assertNotEquals(firstPointer, provider.call("settings", null, null).getString(key))
        setCaller(HostApp.WECHAT)
        assertNull(provider.call("settings", null, null).getString(key))
        setCaller(HostApp.QQ)
        storage.delivery.clearAdaptation(HostApp.QQ)
        assertNull(provider.call("settings", null, null).getString(key))
        assertThrows(FileNotFoundException::class.java) { provider.openFile(uri("bundle"), "rw") }
        assertThrows(FileNotFoundException::class.java) { provider.openFile(uri("adapt/${HostApp.WECHAT.packageName}"), "r") }
    }

    @Test fun legacyFdSurvivesReplacementAndPruning() {
        val (storage, provider) = provider()
        setCaller(HostApp.QQ)
        storage.delivery.publishBundle { _, file -> file.writeText("first") }
        ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(uri("bundle"), "r")).use { first ->
            repeat(2) { storage.delivery.publishBundle { _, next -> next.writeText("newer") } }
            assertEquals("first", first.bufferedReader().readText())
        }
    }

    @Test fun hostLogsAreReadAndExportedAsText() = runTest {
        val (storage, provider) = provider()
        setCaller(HostApp.QQ)
        provider.call("log", null, Bundle().apply {
            putString("tag", "engine"); putString("level", "warn"); putString("message", "渲染降级")
        })
        val logs = DefaultLogRepository(context, storage.logs)
        assertEquals(LogEntry.Level.WARN, logs.recent(HostApp.QQ).single().level)
        assertTrue(logs.recent(HostApp.WECHAT).isEmpty())
        val output = temp.newFile()
        logs.export(Uri.fromFile(output)).getOrThrow()
        assertTrue(output.readText().contains("WARN com.tencent.mobileqq/engine 渲染降级"))
    }

    @Test fun ringEvictsOldestRecordsAndHonorsPhysicalSizeCap() {
        val file = temp.newFile()
        val ring = LogRing(file, 1_024)
        repeat(30) { ring.add(LogEntry(it.toLong(), HostApp.QQ, LogEntry.Level.INFO, "test", "你好".repeat(35))) }
        val recovered = LogRing(file, 1_024).recent(HostApp.QQ, 100)
        assertTrue(file.length() <= 1_024)
        assertEquals(29L, recovered.first().atMillis)
        assertTrue(recovered.size in 1..29)
        assertTrue(recovered.all { it.message == "你好".repeat(35) })
        assertEquals(1, ring.recent(null, 1).size)
    }

    @Test fun ringRecoversAfterTruncatedTailAndKeepsEarlierRecords() {
        val file = temp.newFile()
        val ring = LogRing(file)
        ring.add(LogEntry(1, HostApp.QQ, LogEntry.Level.INFO, "tag", "one"))
        file.appendText("""{"atMillis":2,"message":""")
        ring.add(LogEntry(3, HostApp.WECHAT, LogEntry.Level.INFO, "tag", "three"))
        assertEquals(listOf(3L, 1L), ring.recent(null, 10).map { it.atMillis })
    }

    @Test fun refreshReadsPackageManagerVersionScopeAndStatus() = runTest {
        val f = fixture(backgroundScope)
        installHost(HostApp.QQ, 4100)
        f.service.scopes += HostApp.QQ.packageName
        f.framework.connect(f.service)
        val heartbeatAt = System.currentTimeMillis()
        f.storage.reports.update(HostApp.QQ) { it.copy(lastSeen = heartbeatAt, loadedBundle = 40) }
        val hosts = DefaultHostRepository(context, f.framework, f.storage.reports, f.storage.delivery, FinderCatalog.Empty, backgroundScope)
        runCurrent()
        hosts.refresh()
        val qq = hosts.hosts.value.first { it.app == HostApp.QQ }
        assertTrue(qq.installed)
        assertEquals("QQ", qq.label)
        assertEquals("9.0", qq.versionName)
        assertEquals(501L, qq.versionCode)
        assertTrue(qq.inScope)
        assertEquals(heartbeatAt, qq.lastSeenMillis)
        assertEquals(40L, qq.loadedBundleVersion)
        assertFalse(hosts.hosts.value.first { it.app == HostApp.WECHAT }.installed)
    }

    @Test fun queryTimeoutSupersedesAnEarlierHeartbeatButAcceptsANewProviderReport() {
        val store = StatusStore(temp.newFolder())
        val now = System.currentTimeMillis()
        val query = mapOf(HostApp.QQ to HostQueryResult(now - 2_500, null))
        val old = HostReport(lastSeen = now - 5_000, loadedBundle = 6)
        val newer = old.copy(lastSeen = now - 500, loadedBundle = 7)
        assertNull(store.effectiveReports(mapOf(HostApp.QQ to old), query).getValue(HostApp.QQ).lastSeen)
        assertEquals(newer, store.effectiveReports(mapOf(HostApp.QQ to newer), query).getValue(HostApp.QQ))
    }

    @Test fun emptyFinderCatalogPublishesSchemaWithBaseAndSplitMetadata() = runTest {
        val f = fixture(backgroundScope, legacy = false)
        installHost(HostApp.QQ, 4100)
        val hosts = DefaultHostRepository(context, f.framework, f.storage.reports, f.storage.delivery, FinderCatalog.Empty, backgroundScope)
        val adaptation = hosts.readapt(HostApp.QQ).getOrThrow()
        assertEquals(Adaptation.Status.UNKNOWN, adaptation.status)
        val cache = f.storage.delivery.currentFile(Delivery.adaptKey(HostApp.QQ))!!.readJson()!!
        assertEquals(12L, cache.number("apkSize"))
        assertEquals(501L, cache.number("versionCode"))
        assertEquals("", cache.text("patchFingerprint"))
        assertTrue(cache.objectAt("results")!!.isEmpty())
    }

    private fun provider(): Pair<ManagerStorage, StatusProvider> {
        val storage = ManagerStorage(temp.newFolder(), legacy = true)
        val provider = StatusProvider(storage)
        provider.attachInfo(context, ProviderInfo().apply { authority = StatusProvider.AUTHORITY; exported = true })
        return storage to provider
    }

    private fun setCaller(app: HostApp) {
        val uid = 4100 + app.ordinal
        installHost(app, uid)
        ShadowBinder.setCallingUid(uid)
    }

    @Suppress("DEPRECATION")
    private fun installHost(app: HostApp, uid: Int) {
        val base = temp.newFile().apply { writeText("BASEAPK") }
        val split = temp.newFile().apply { writeText("SPLIT") }
        val info = PackageInfo().apply {
            packageName = app.packageName
            versionName = "9.0"
            versionCode = 501
            applicationInfo = ApplicationInfo().apply {
                packageName = app.packageName
                this.uid = uid
                sourceDir = base.absolutePath
                splitSourceDirs = arrayOf(split.absolutePath)
                nonLocalizedLabel = app.name
            }
        }
        shadowOf(context.packageManager).apply {
            installPackage(info)
            setPackagesForUid(uid, app.packageName)
        }
    }

    private fun uri(path: String) = Uri.parse("content://${StatusProvider.AUTHORITY}/$path")
}
