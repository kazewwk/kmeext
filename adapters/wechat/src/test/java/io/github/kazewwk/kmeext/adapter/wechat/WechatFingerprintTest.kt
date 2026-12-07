package io.github.kazewwk.kmeext.adapter.wechat

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Bundle
import io.github.kazewwk.kmeext.engine.AdaptationCache
import io.github.kazewwk.kmeext.engine.AdaptationIdentity
import io.github.kazewwk.kmeext.engine.FinderRunner
import io.github.kazewwk.kmeext.manager.api.HostApp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WechatFingerprintTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun tinkerRejectsTheManagersBaseAndSplitApkCache() {
        val context = RuntimeEnvironment.getApplication()
        val adapter = WechatAdapter()
        val catalog = WechatFinderCatalog.forHost(HostApp.WECHAT)
        val base = directory.newFile("base.apk").apply { writeText("base") }
        val split = directory.newFile("split.apk").apply { writeText("split") }
        val apk = ApplicationInfo().apply {
            packageName = adapter.packageName
            sourceDir = base.absolutePath
            splitSourceDirs = arrayOf(split.absolutePath)
            dataDir = directory.root.absolutePath
            metaData = Bundle().apply { putString("TINKER_ID", "tinker-base") }
        }
        val pkg = PackageInfo().apply {
            packageName = adapter.packageName
            longVersionCode = 3180
            applicationInfo = apk
        }
        shadowOf(context.packageManager).installPackage(pkg)
        val app = object : Application() {
            init { attachBaseContext(context) }
            override fun getApplicationInfo() = apk
            override fun getPackageName() = adapter.packageName
        }
        val unpatched = AdaptationIdentity.of(app, adapter, "0.1.0")
        val manager = unpatched.copy(patchFingerprint = catalog.apkFingerprint(3180, apk, listOf(base, split)))
        val matches = FinderRunner.collect(adapter.finders) { emptyList() }
        val cache = AdaptationCache(manager, matches)
        assertTrue(cache.validFor(unpatched, adapter.finders))

        directory.newFolder("tinker").resolve("patch.info").writeText("old=123456789abcdef0123456789abcdef0")
        val patched = AdaptationIdentity.of(app, adapter, "0.1.0")
        assertFalse(cache.validFor(patched, adapter.finders))
        assertTrue(cache.copy(identity = patched).validFor(patched, adapter.finders))
    }
}
