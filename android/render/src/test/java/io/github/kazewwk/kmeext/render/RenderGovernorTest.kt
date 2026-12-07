package io.github.kazewwk.kmeext.render

import org.junit.Assert.*
import org.junit.Test

class RenderGovernorTest {
    private val modern = RenderConditions(35, refreshHz = 120f)
    private fun decide(conditions: RenderConditions = modern, settings: RenderSettings = RenderSettings()) =
        decideRenderBudget(conditions, settings)

    @Test fun modernSelectsFullEffects() {
        val budget = decide()
        assertEquals(RenderQuality.HIGH, budget.quality)
        assertEquals(GlassTier.L3, budget.glassTier)
        assertTrue(budget.video && budget.animated && budget.particles && budget.parallax)
    }

    @Test fun respectsUserFpsCap() = assertEquals(45, decide(settings = RenderSettings(fpsCap = 45)).fps)
    @Test fun respectsDisplayRefreshRate() = assertEquals(48, decide(modern.copy(refreshHz = 48f)).fps)
    @Test fun invalidDisplayRateFallsBack() = assertEquals(60, decide(modern.copy(refreshHz = Float.NaN)).fps)
    @Test fun memoryBoundarySelectsMedium() = assertEquals(RenderQuality.MEDIUM, decide(modern.copy(memoryClassMb = 192)).quality)
    @Test fun constrainedHeapSelectsLow() = assertEquals(RenderQuality.LOW, decide(modern.copy(memoryClassMb = 128)).quality)

    @Test fun lowRamDisablesExpensiveEffects() {
        val budget = decide(modern.copy(lowRam = true))
        assertEquals(GlassTier.L1, budget.glassTier)
        assertFalse(budget.video || budget.animated || budget.particles || budget.parallax)
    }

    @Test fun gentleThermalThrottlingCapsToThirty() = assertEquals(30, decide(modern.copy(thermalStatus = 2)).fps)
    @Test fun severeThermalThrottlingDropsGlassToL1() = assertEquals(GlassTier.L1, decide(modern.copy(thermalStatus = 3)).glassTier)
    @Test fun criticalThermalThrottlingPausesEffects() = assertEquals(0, decide(modern.copy(thermalStatus = 4)).fps)
    @Test fun screenOffPausesEffects() = assertEquals(0, decide(modern.copy(screenOn = false)).fps)
    @Test fun backgroundedPausesEffects() = assertEquals(0, decide(modern.copy(foreground = false)).fps)
    @Test fun safeModeForcesL0() = assertEquals(GlassTier.L0, decide(modern.copy(safeMode = true)).glassTier)

    @Test fun powerSaveUsesTintAndPausesParticlesByDefault() {
        val budget = decide(modern.copy(powerSave = true))
        assertEquals(GlassTier.L0, budget.glassTier)
        assertFalse(budget.video || budget.animated || budget.particles || budget.parallax)
    }

    @Test fun powerSavePreferenceCanKeepCheapEffects() {
        val budget = decide(modern.copy(powerSave = true), RenderSettings(pauseOnPowerSave = false))
        assertEquals(20, budget.fps)
        assertTrue(budget.animated && budget.particles)
        assertFalse(budget.parallax || budget.video)
    }

    @Test fun userQualityCapsDeviceQuality() {
        assertEquals(GlassTier.L2, decide(settings = RenderSettings(quality = RenderQuality.MEDIUM)).glassTier)
        assertEquals(GlassTier.L1, decide(settings = RenderSettings(quality = RenderQuality.LOW)).glassTier)
    }

    @Test fun glassTierApi27() = assertEquals(GlassTier.L1, GlassTier.select(27, RenderQuality.HIGH))
    @Test fun glassTierApi30() = assertEquals(GlassTier.L1, GlassTier.select(30, RenderQuality.HIGH))
    @Test fun glassTierApi31() = assertEquals(GlassTier.L2, GlassTier.select(31, RenderQuality.HIGH))
    @Test fun glassTierApi32() = assertEquals(GlassTier.L2, GlassTier.select(32, RenderQuality.HIGH))
    @Test fun glassTierApi33() = assertEquals(GlassTier.L3, GlassTier.select(33, RenderQuality.HIGH))
    @Test fun glassTierMinimal() = assertEquals(GlassTier.L0, GlassTier.select(33, RenderQuality.MINIMAL))
}
