package io.github.kazewwk.velum.manager.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.kazewwk.velum.manager.api.HostApp
import io.github.kazewwk.velum.manager.api.SafeModeState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(ExperimentalCoroutinesApi::class)
class HostQueryClientTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun sendsAnOrderedPackageQueryAndAcceptsOnlyMatchingSuccess() = runTest {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                assertTrue(isOrderedBroadcast)
                assertEquals(HostApp.QQ.packageName, intent.`package`)
                assertNull(intent.component)
                assertTrue(intent.flags and Intent.FLAG_RECEIVER_REGISTERED_ONLY != 0)
                resultCode = HostQueryClient.SUCCESS
                setResultExtras(Bundle().apply {
                    putString(HostQueryClient.REQUEST_ID, intent.getStringExtra(HostQueryClient.REQUEST_ID))
                    putLong("versionCode", 17090)
                    putLong("loadedBundleVersion", 17)
                    putString("safeMode", "REDUCED")
                    putInt("located", 2)
                    putInt("total", 3)
                    putParcelableArrayList("missing", arrayListOf(Bundle().apply { putString("key", "qq.finder") }))
                    putParcelableArrayList("logs", arrayListOf(Bundle().apply { putString("message", "log tail") }))
                })
            }
        }
        app.registerReceiver(receiver, IntentFilter(HostQueryClient.ACTION), Context.RECEIVER_EXPORTED)
        val result = async { HostQueryClient(app).query(HostApp.QQ) }
        runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        val reply = result.await()
        val report = requireNotNull(reply.report)
        assertEquals(17L, report.loadedBundle)
        assertEquals(17090L, report.versionCode)
        assertEquals(SafeModeState.Level.REDUCED, report.safeMode.level)
        assertEquals("qq.finder", report.adaptation.missing.single().key)
        assertEquals("log tail", reply.logs.single().message)
    }

    @Test fun wrongRequestIdIsIgnored() = runTest {
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                resultCode = HostQueryClient.SUCCESS
                setResultExtras(Bundle().apply {
                    putString(HostQueryClient.REQUEST_ID, "another request")
                    putString("safeMode", "NORMAL")
                })
            }
        }, IntentFilter(HostQueryClient.ACTION), Context.RECEIVER_EXPORTED)
        val result = async { HostQueryClient(app).query(HostApp.QQ) }
        runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(result.await().report)
    }

    @Test fun frozenHostTimesOutEvenIfTheFrameworkNeverCallsBack() = runTest {
        val stalled = object : ContextWrapper(app) {
            override fun sendOrderedBroadcast(intent: Intent, receiverPermission: String?,
                resultReceiver: BroadcastReceiver?, scheduler: Handler?, initialCode: Int,
                initialData: String?, initialExtras: Bundle?,
            ) {
                assertNull(receiverPermission)
                assertNotNull(resultReceiver)
            }
        }
        assertNull(HostQueryClient(stalled, timeoutMillis = 50).query(HostApp.WECHAT).report)
        assertEquals(50L, testScheduler.currentTime)
    }
}
