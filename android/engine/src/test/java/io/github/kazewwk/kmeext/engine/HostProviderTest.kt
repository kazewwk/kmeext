package io.github.kazewwk.kmeext.engine

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostProviderTest {
    @Test fun negativePreflightSuppressesAllCallsUntilEligibleForeground() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        var visible = false
        var probes = 0
        var acquisitions = 0
        var now = 0L
        val provider = HostProvider(
            { probes++; visible },
            { acquisitions++; resolver.acquireUnstableContentProviderClient(HostProvider.AUTHORITY) },
            { now },
        )
        repeat(20) { assertNull(provider.use { it.call("heartbeat", null, null) }); now += 10_000 }
        assertEquals(1, probes)
        assertEquals(0, acquisitions)
        provider.onForeground()
        assertEquals(1, probes)
        visible = true
        ShadowContentResolver.registerProviderInternal(HostProvider.AUTHORITY, EchoProvider())
        now = HostProvider.RETRY_MILLIS
        assertNull(provider.use { it.call("settings", null, null) })
        assertEquals(1, probes)
        provider.onForeground()
        assertEquals("settings", provider.use { it.call("settings", null, null) }?.getString("method"))
        assertEquals(2, probes)
        assertEquals(1, acquisitions)
    }

    @Test fun acquisitionFailureBlocksEvenWhenThePackageManagerResolvesTheProvider() {
        var now = 0L
        var attempts = 0
        var probes = 0
        val provider = HostProvider({ probes++; true }, { attempts++; null }, { now })
        repeat(10) { assertNull(provider.use { fail("Unable to acquire provider") }) }
        assertEquals(1, probes)
        assertEquals(1, attempts)
        now = HostProvider.RETRY_MILLIS
        provider.onForeground()
        provider.use { fail("Unable to acquire provider") }
        assertEquals(2, probes)
        assertEquals(2, attempts)
    }

    private class EchoProvider : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?) = Bundle().apply { putString("method", method) }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            args: Array<out String>?, sortOrder: String?) = null
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }
}
