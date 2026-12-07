package io.github.kazewwk.kmeext.engine

import org.junit.Assert.*
import org.junit.Test

class HookSafetyTest {
    class Target {
        fun number(value: Int): Int = value
        fun nullable(): String? = null
        fun nothing() {}
    }

    private val gate = FeatureGate()
    private val backend = TestBackend()
    private val tripped = mutableListOf<String>()
    private val safe = SafeHook(backend, gate, threshold = 2) { tripped += it }
    private val number = Target::class.java.getMethod("number", Int::class.javaPrimitiveType)

    @Test fun successfulBeforeUpdatesArguments() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(before = { it.args[0] = 9 }))
        assertEquals(9, backend.call(4) { it.args[0] })
    }

    @Test fun beforeCanReturnEarlyWithoutExecutingOriginal() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(before = { it.returnEarly(44) }))
        assertEquals(44, backend.call(4) { error("original was called") })
    }

    @Test fun invalidEarlyResultFallsBackToOriginal() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(before = { it.returnEarly(44L) }))
        assertEquals(4, backend.call(4) { 4 })
        assertEquals(1, backend.logs.size)
    }

    @Test fun throwingBeforeRollsBackArguments() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(before = { it.args[0] = 9; error("before") }))
        assertEquals(4, backend.call(4) { it.args[0] })
    }

    @Test fun wrongArgumentTypeRollsBack() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(before = { it.args[0] = 9L }))
        assertEquals(4, backend.call(4) { it.args[0] })
    }

    @Test fun successfulAfterReplacesInteger() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(after = { _, _ -> 7 }))
        assertEquals(7, backend.call(4) { 4 })
    }

    @Test fun throwingAfterKeepsOriginal() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(after = { _, _ -> error("after") }))
        assertEquals(4, backend.call(4) { 4 })
    }

    @Test fun wrongAfterTypeKeepsOriginal() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(after = { _, _ -> 4L }))
        assertEquals(4, backend.call(4) { 4 })
        assertEquals(1, backend.logs.size)
    }

    @Test fun validReplacementCanSkipOriginal() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(replace = { _, _ -> 7 }))
        assertEquals(7, backend.call(4) { error("original was called") })
    }

    @Test fun replacementFailureBeforeProceedCallsOriginal() {
        var calls = 0
        safe.install(number, Feature.BUBBLE, HookCallbacks(replace = { _, _ -> error("before") }))
        assertEquals(4, backend.call(4) { calls++; 4 })
        assertEquals(1, calls)
    }

    @Test fun replacementFailureAfterProceedReusesResult() {
        var calls = 0
        safe.install(number, Feature.BUBBLE, HookCallbacks(replace = { _, next -> next(); error("after") }))
        assertEquals(4, backend.call(4) { calls++; 4 })
        assertEquals(1, calls)
    }

    @Test fun duplicateProceedCallsOriginalOnce() {
        var calls = 0
        safe.install(number, Feature.BUBBLE, HookCallbacks(replace = { _, next -> next(); next() }))
        assertEquals(4, backend.call(4) { calls++; 4 })
        assertEquals(1, calls)
    }

    @Test fun replacementRestoresBadArgumentsBeforeFallback() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(replace = { call, next -> call.args[0] = null; next() }))
        assertEquals(4, backend.call(4) { it.args[0] })
    }

    @Test fun thrownOriginalEscapesWithoutCountingAsHookFailure() {
        val boom = IllegalArgumentException("host")
        safe.install(number, Feature.BUBBLE, HookCallbacks(replace = { _, next -> next() }))
        assertSame(boom, assertThrows(IllegalArgumentException::class.java) { backend.call(4) { throw boom } })
        assertTrue(backend.logs.isEmpty())
    }

    @Test fun nullIsValidForReferences() {
        safe.install(Target::class.java.getMethod("nullable"), Feature.BUBBLE, HookCallbacks(after = { _, _ -> null }))
        assertNull(backend.call { "host" })
    }

    @Test fun nonNullVoidIsRejected() {
        safe.install(Target::class.java.getMethod("nothing"), Feature.BUBBLE, HookCallbacks(replace = { _, _ -> Unit }))
        assertNull(backend.call { null })
        assertEquals(1, backend.logs.size)
    }

    @Test fun circuitTripsOnceAndSkipsFutureCallbacks() {
        var failures = 0
        safe.install(number, Feature.BUBBLE, HookCallbacks(after = { _, _ -> failures++; error("boom") }))
        repeat(4) { assertEquals(4, backend.call(4) { 4 }) }
        assertEquals(2, failures)
        assertEquals(listOf("bubble"), tripped)
        assertFalse(gate.allows(Feature.BUBBLE))
        assertTrue(gate.allows(Feature.AVATAR))
    }

    @Test fun circuitCountsInstallationFailures() {
        backend.failInstall = true
        repeat(2) { safe.install(number, Feature.BUBBLE, HookCallbacks()) }
        assertTrue(gate.isTripped("bubble"))
    }

    @Test fun changedSettingsDisableInstalledCallback() {
        safe.install(number, Feature.BUBBLE, HookCallbacks(after = { _, _ -> 10 }))
        assertEquals(10, backend.call(4) { 4 })
        gate.settings = EngineSettings(disabled = setOf("bubble"))
        assertEquals(4, backend.call(4) { 4 })
    }

    @Test fun gateCombinesReducedModeAndSwitches() {
        gate.mode = SafeMode.Level.REDUCED
        gate.settings = EngineSettings(disabled = setOf("font", "icon", "transitions"))
        assertFalse(gate.allows(Feature.VIDEO))
        assertFalse(gate.allows(Feature.GLASS))
        assertFalse(gate.allows(Feature.PARTICLES))
        assertFalse(gate.allows(Feature.FONT))
        assertFalse(gate.allows(Feature.ICONS))
        assertFalse(gate.allows(Feature.TRANSITION))
        assertTrue(gate.allows(Feature.BACKGROUND))
    }

    @Test fun disabledModeStopsEveryVisualFeature() {
        gate.mode = SafeMode.Level.DISABLED
        assertTrue(Feature.entries.none(gate::allows))
        assertFalse(gate.allows("adapter.feature"))
    }

    @Test fun blockedFeatureRemainsTrippedAfterSettingsReset() {
        gate.trip("bubble")
        gate.settings = EngineSettings(safeModeResetSeq = 10)
        assertFalse(gate.allows(Feature.BUBBLE))
    }
}
