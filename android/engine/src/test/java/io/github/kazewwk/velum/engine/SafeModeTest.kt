package io.github.kazewwk.velum.engine

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafeModeTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun engine() = SafeMode(tmp.root) { File(tmp.root, "velum_safe_mode") }

    @Test fun cleanBootWritesMarker() {
        assertEquals(SafeMode.Level.NORMAL, engine().start(0))
        assertTrue(File(tmp.root, "boot").isFile)
    }

    @Test fun oneInterruptedBootStaysNormal() {
        engine().start(0)
        assertEquals(SafeMode.Level.NORMAL, engine().start(0))
    }

    @Test fun twoInterruptedBootsReduceFeatures() {
        repeat(2) { engine().start(0) }
        assertEquals(SafeMode.Level.REDUCED, engine().start(0))
    }

    @Test fun thirdInterruptedBootDisablesAndFurtherFailuresStayDisabled() {
        repeat(3) { engine().start(0) }
        assertEquals(SafeMode.Level.DISABLED, engine().start(0))
        assertEquals(SafeMode.Level.DISABLED, engine().start(0))
    }

    @Test fun stableBootClearsPreviousFailures() {
        repeat(2) { engine().start(0) }
        engine().apply { start(0); stable() }
        assertFalse(File(tmp.root, "boot").exists())
        assertEquals(SafeMode.Level.NORMAL, engine().start(0))
    }

    @Test fun resetSequenceOnStartupClearsFailures() {
        repeat(3) { engine().start(10) }
        assertEquals(SafeMode.Level.NORMAL, engine().start(11))
    }

    @Test fun hotResetClearsLatchedStateAndRestartsFailureCount() {
        repeat(3) { engine().start(5) }
        val mode = engine()
        assertEquals(SafeMode.Level.DISABLED, mode.start(5))
        assertEquals(SafeMode.Level.NORMAL, mode.refresh(6))
        assertEquals(SafeMode.Level.NORMAL, engine().start(6))
        assertEquals(SafeMode.Level.REDUCED, engine().start(6))
    }

    @Test fun manualFileOverridesResetAndCanBeRemoved() {
        val flag = File(tmp.root, "velum_safe_mode")
        flag.createNewFile()
        val mode = engine()
        assertEquals(SafeMode.Level.DISABLED, mode.start(0))
        assertEquals(SafeMode.Level.DISABLED, mode.refresh(1))
        flag.delete()
        assertEquals(SafeMode.Level.NORMAL, mode.refresh(1))
    }

    @Test fun emptyMarkerCountsAsInterruptedBoot() {
        File(tmp.root, "boot").createNewFile()
        assertEquals(SafeMode.Level.NORMAL, engine().start(0))
        assertEquals(SafeMode.Level.REDUCED, engine().start(0))
    }
}
