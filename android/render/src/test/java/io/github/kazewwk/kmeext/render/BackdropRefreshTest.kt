package io.github.kazewwk.kmeext.render

import org.junit.Assert.*
import org.junit.Test

class BackdropRefreshTest {
    private val state = BackdropRefresh()
    private fun record() = state.captured(100_000_000L, 5, 7, 1f, 1f)

    @Test fun firstVisibleFrameIsStale() = assertTrue(state.stale(true, false, true, 5, 7, 1f, 1f))

    @Test fun cleanSelfRequestedDrawReusesCapture() {
        record()
        assertFalse(state.stale(true, false, true, 5, 7, 1f, 1f))
    }

    @Test fun nonSelfDrawMarksCaptureStale() {
        record()
        assertTrue(state.stale(true, false, false, 5, 7, 1f, 1f))
    }

    @Test fun dirtySourceMarksCaptureStale() {
        record()
        assertTrue(state.stale(true, true, true, 5, 7, 1f, 1f))
    }

    @Test fun movingViewMarksCaptureStale() {
        record()
        assertTrue(state.stale(true, false, true, 6, 7, 1f, 1f))
    }

    @Test fun scalingViewMarksCaptureStale() {
        record()
        assertTrue(state.stale(true, false, true, 5, 7, 1f, .9f))
    }

    @Test fun explicitDirtyPersistsThroughSelfDraw() {
        record()
        state.markDirty()
        assertTrue(state.stale(true, false, true, 5, 7, 1f, 1f))
    }

    @Test fun hiddenResetForcesFreshVisibleCapture() {
        record()
        assertFalse(state.stale(false, true, false, 5, 7, 1f, 1f))
        assertTrue(state.stale(true, false, true, 5, 7, 1f, 1f))
    }

    @Test fun mediumCaptureIsCappedAtThirtyHertz() {
        record()
        assertEquals(23_333_333L, state.waitNanos(110_000_000L, RenderQuality.MEDIUM, false, 120))
        assertEquals(0L, state.waitNanos(134_000_000L, RenderQuality.MEDIUM, false, 120))
    }

    @Test fun lowProfileWaitsUntilScrollStops() {
        record()
        assertEquals(Long.MAX_VALUE, state.waitNanos(200_000_000L, RenderQuality.LOW, true, 20))
        assertEquals(0L, state.waitNanos(200_000_000L, RenderQuality.LOW, false, 20))
    }

    @Test fun highUsesFrameRateBudget() {
        record()
        assertEquals(8_666_666L, state.waitNanos(108_000_000L, RenderQuality.HIGH, false, 60))
        assertEquals(0L, state.waitNanos(108_500_000L, RenderQuality.HIGH, false, 120))
    }
}
