package io.github.kazewwk.kmeext.engine

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafeModeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val marker get() = tmp.root.resolve("boot")
    private val manual get() = tmp.root.resolve("kmeext_safe_mode")
    private var time = 0L
    private fun engine() = SafeMode({ tmp.root }, 123, 456, { time }, { _, _ -> null }) { manual }

    @Test fun coldStartWithoutAWindowDoesNotWriteMarker() {
        repeat(4) { assertEquals(SafeMode.Level.NORMAL, engine().start(0)) }
        assertFalse(marker.exists())
    }

    @Test fun firstForegroundDecorationRecordsProcessIdentity() {
        engine().apply { start(0); decorating() }
        assertEquals("0 0 1 123 456 0", marker.readText())
    }

    @Test fun frozenExitKeepsFailureCount() = exitCase(ApplicationExitInfo.REASON_FREEZER, SafeMode.Level.NORMAL)

    @Test fun lowMemoryExitKeepsFailureCount() = exitCase(ApplicationExitInfo.REASON_LOW_MEMORY, SafeMode.Level.NORMAL)

    @Test fun crashIncrementsFailureCount() = exitCase(ApplicationExitInfo.REASON_CRASH, SafeMode.Level.REDUCED)

    @Test fun missingMatchingExitRecordUsesTheOldCount() = exitCase(null, SafeMode.Level.REDUCED)

    @Test fun otherReasonRequiresExplicitEvidenceOfAnExternalKill() {
        assertFalse(SafeMode.failure(ApplicationExitInfo.REASON_OTHER, "Sync transaction while frozen"))
        assertTrue(SafeMode.failure(ApplicationExitInfo.REASON_OTHER, "unknown cause"))
        assertTrue(SafeMode.failure(ApplicationExitInfo.REASON_OTHER, null))
        assertFalse(SafeMode.failure(ApplicationExitInfo.REASON_USER_REQUESTED, null))
        assertTrue(SafeMode.failure(ApplicationExitInfo.REASON_INITIALIZATION_FAILURE, null))
    }

    private fun exitCase(reason: Int?, expected: SafeMode.Level) {
        val app = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        val manager = shadowOf(app.getSystemService(ActivityManager::class.java))
        fun record(pid: Int, time: Long, reason: Int) = manager.addApplicationExitInfo(
            ApplicationExitInfoBuilder.newBuilder().setProcessName(app.packageName)
                .setPid(pid).setTimestamp(time).setReason(reason).build(),
        )
        marker.writeText("0 1 1 123 ${now - 60_000} 0")
        record(123, now - 90_000, ApplicationExitInfo.REASON_FREEZER)
        record(124, now - 100, ApplicationExitInfo.REASON_FREEZER)
        if (reason != null) record(123, now - 5_000, reason)
        assertEquals(expected, SafeMode(app, { tmp.root }) { manual }.start(0))
    }

    @Test fun backgroundTimeDoesNotCompleteTheStabilityWindow() {
        val mode = engine().apply { start(0); decorating() }
        assertEquals(15_000L, mode.visible(true))
        time = 5_000
        assertNull(mode.visible(false))
        time = 25_000
        assertEquals(10_000L, mode.visible(true))
        assertTrue(marker.exists())
        time = 34_999
        assertEquals(1L, mode.visible(true))
        time = 35_000
        assertNull(mode.visible(true))
        assertFalse(marker.exists())
    }

    @Test fun backgroundKillKeepsPendingBootForExitClassification() {
        val mode = engine().apply { start(0); decorating(); visible(true) }
        time = 4_000
        mode.visible(false)
        time = 60_000
        assertTrue(marker.exists())
        val next = SafeMode({ tmp.root }, 124, 567, { time }, { _, _ -> false }) { manual }
        assertEquals(SafeMode.Level.NORMAL, next.start(0))
        next.decorating()
        assertEquals("0 0 1 124 567 0", marker.readText())
    }

    @Test fun noticeIsShownOncePerLatchAcrossRestarts() {
        repeat(2) { engine().apply { start(0); decorating() } }
        val reduced = engine()
        assertEquals(SafeMode.Level.REDUCED, reduced.start(0))
        assertTrue(reduced.takeNotice())
        assertFalse(reduced.takeNotice())
        val resumed = engine()
        assertEquals(SafeMode.Level.REDUCED, resumed.start(0))
        assertFalse(resumed.takeNotice())
        resumed.decorating()
        val disabled = engine()
        assertEquals(SafeMode.Level.DISABLED, disabled.start(0))
        assertTrue(disabled.takeNotice())
        assertFalse(engine().apply { start(0) }.takeNotice())
        assertEquals(SafeMode.Level.NORMAL, disabled.refresh(1))
        assertFalse(marker.exists())
    }

    @Test fun manualFileOverridesResetAndCanBeRemoved() {
        manual.createNewFile()
        val mode = engine()
        assertEquals(SafeMode.Level.DISABLED, mode.start(0))
        assertEquals(SafeMode.Level.DISABLED, mode.refresh(1))
        manual.delete()
        assertEquals(SafeMode.Level.NORMAL, mode.refresh(1))
    }
}
