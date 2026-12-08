package io.github.kazewwk.kmeext.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostQueryTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun orderedQueryReturnsStatusForAuthorizedSenderEvenWhenDisabled() {
        val status = reporter()
        status.setHostMode(HostMode.SIMPLE, true)
        status.heartbeat(17090, 17, SafeMode.Level.DISABLED)
        status.log("adaptation diagnostic")
        HostQuery.register(app) { status.snapshot() }
        shadowOf(app).grantPermissions(HostQuery.PERMISSION)
        val (code, payload) = query()
        assertEquals(HostQuery.SUCCESS, code)
        assertEquals(17L, payload?.getLong("loadedBundleVersion"))
        assertEquals("DISABLED", payload?.getString("safeMode"))
        assertEquals("SIMPLE", payload?.getString("hostMode"))
        assertEquals(true, payload?.getBoolean("transparencyDisabled"))
        @Suppress("DEPRECATION")
        val logs = payload?.getParcelableArrayList<Bundle>("logs")
        assertEquals("adaptation diagnostic", logs?.single()?.getString("message"))
    }

    @Test fun orderedQueryFromSenderWithoutPermissionDoesNotReachHost() {
        var reached = false
        shadowOf(app).denyPermissions(HostQuery.PERMISSION)
        HostQuery.register(app) { reached = true; Bundle() }
        val (code, payload) = query()
        assertEquals(0, code)
        assertNull(payload)
        assertFalse(reached)
    }

    @Test fun snapshotWithLongRecentLogsStaysUnderBinderBudgetAndContainsNoDescriptors() {
        val status = reporter()
        repeat(70) { status.log("entry-$it: " + "界".repeat(4100)) }
        val identity = AdaptationIdentity(app.packageName, 17090, 0, 0, "", 1, Engine.KMEEXT_VERSION)
        val failures = (1..180).associate { "finder-$it-" + "x".repeat(256) to FinderFailure.MISSING }
        val cache = AdaptationCache(identity, FinderMatches(emptyMap(), failures))
        status.adaptReport(cache, FinderResults(emptyMap(), emptyMap(), emptySet(), emptyList()))
        status.setPage(StatusReporter.DiagnosticPage("chat", true, 17))
        repeat(15) { status.skip("skip-$it: " + "界".repeat(512)) }
        val snapshot = status.snapshot(listOf(StatusReporter.Layer("background", true, 1080, 2000)),
            foreground = false)
        val diagnostic = snapshot.getBundle("diagnostic")!!
        assertEquals("chat", diagnostic.getString("page"))
        assertEquals("dark", diagnostic.getString("view"))
        assertFalse(diagnostic.getBoolean("foreground"))
        assertEquals(12, diagnostic.getStringArrayList("skips")!!.size)
        assertTrue(diagnostic.getStringArrayList("skips")!!.first().startsWith("skip-14"))
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(snapshot)
            assertTrue(parcel.dataSize() < 100_000)
            assertFalse(parcel.hasFileDescriptors())
        } finally {
            parcel.recycle()
        }
        @Suppress("DEPRECATION")
        val logs = snapshot.getParcelableArrayList<Bundle>("logs")!!
        assertTrue(logs.first().getString("message")!!.startsWith("entry-69"))
    }

    @Test fun reportsHostTransparencyPolicyWithTheCurrentPage() {
        val status = reporter()
        for (mode in listOf(HostMode.SIMPLE, HostMode.ELDERLY, HostMode.DYNAMIC_THEME, HostMode.DEFAULT)) {
            val disabled = mode != HostMode.DEFAULT
            status.setPage(StatusReporter.DiagnosticPage("main", false, 21, mode, disabled))
            val diagnostic = status.snapshot().getBundle("diagnostic")!!
            assertEquals(mode.name, diagnostic.getString("hostMode"))
            assertEquals(disabled, diagnostic.getBoolean("transparencyDisabled"))
        }
    }

    private fun reporter() = StatusReporter(HostProvider({ false }, { null }, { 0 }), app.packageName, Executor(Runnable::run))

    private fun query(): Pair<Int, Bundle?> {
        var received: Pair<Int, Bundle?>? = null
        val id = UUID.randomUUID().toString()
        val request = Intent(HostQuery.ACTION).setPackage(app.packageName)
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY).putExtra(HostQuery.REQUEST_ID, id)
        app.sendOrderedBroadcast(request, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                received = resultCode to getResultExtras(false)
            }
        }, null, 0, null, null)
        shadowOf(Looper.getMainLooper()).idle()
        if (received?.first == HostQuery.SUCCESS) {
            assertEquals(id, received?.second?.getString(HostQuery.REQUEST_ID))
        }
        return requireNotNull(received)
    }
}
