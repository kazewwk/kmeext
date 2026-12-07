package io.github.kazewwk.kmeext.render

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ParticleSystemTest {
    private fun burst(capacity: Int = 4) = ParticleSystem(
        ParticleSpec(speed = 0f..0f), Random(17), persistent = false, capacity = capacity,
    ).apply { resize(100f, 100f) }

    @Test fun emptyBeforeFirstLayout() {
        val system = ParticleSystem(ParticleSpec())
        assertEquals(0, system.activeCount)
        assertEquals(0, system.emit(0f, 0f, 2, 1f))
    }

    @Test fun configuredCountSeedsViewport() {
        val system = ParticleSystem(ParticleSpec(count = 3), Random(1))
        system.resize(50f, 20f)
        assertEquals(3, system.activeCount)
        for (i in 0 until 3) {
            assertTrue(system.particle(i).x in 0f..50f)
            assertTrue(system.particle(i).y in 0f..20f)
        }
    }

    @Test fun seededPositionsScaleOnResize() {
        val system = ParticleSystem(ParticleSpec(count = 1), Random(1))
        system.resize(40f, 50f)
        val x = system.particle(0).x
        val y = system.particle(0).y
        system.resize(80f, 100f)
        assertEquals(x * 2, system.particle(0).x, .0001f)
        assertEquals(y * 2, system.particle(0).y, .0001f)
    }

    @Test fun zeroViewportResetsPool() {
        val system = burst()
        system.emit(50f, 50f, 2, 2f)
        system.resize(0f, 100f)
        assertEquals(0, system.activeCount)
    }

    @Test fun emitAtSuppliedPoint() {
        val system = burst()
        assertEquals(3, system.emit(30f, 70f, 3, 1f))
        assertEquals(30f, system.particle(2).x, 0f)
        assertEquals(70f, system.particle(2).y, 0f)
    }

    @Test fun capacityDropsExtraEmissions() {
        val system = burst(2)
        assertEquals(2, system.emit(50f, 50f, 20, 1f))
        assertEquals(0, system.emit(50f, 50f, 20, 1f))
    }

    @Test fun expirationCompactsAndReusesSlots() {
        val system = burst(2)
        system.emit(50f, 50f, 1, .1f)
        val old = system.particle(0)
        system.emit(20f, 20f, 1, 1f)
        system.advance(.2f)
        assertEquals(1, system.activeCount)
        assertEquals(20f, system.particle(0).x, 0f)
        system.emit(40f, 40f, 1, 1f)
        assertSame(old, system.particle(1))
        assertEquals(0f, old.age, 0f)
    }

    @Test fun burstOutsideViewportReturnsToPool() {
        val system = burst()
        system.emit(-100f, 20f, 1, 5f)
        system.advance(.01f)
        assertEquals(0, system.activeCount)
    }

    @Test fun invalidTimeDoesNotAdvanceSimulation() {
        val system = burst()
        system.emit(20f, 20f, 1, 1f)
        system.advance(-1f)
        system.advance(Float.NaN)
        assertEquals(0f, system.particle(0).age, 0f)
    }

    @Test fun floatDefaultsAndInitialVariations() {
        val system = ParticleSystem(ParticleSpec(ParticlePreset.FLOAT), Random(42))
        system.resize(100f, 100f)
        assertEquals(16, system.activeCount)
        val scales = (0 until 16).map { system.particle(it).scale }
        assertTrue(scales.all { it in .2f..1f })
        assertTrue(scales.distinct().size > 1)
        assertTrue((0 until 16).all { system.particle(it).vy > 0 })
        assertTrue((0 until 16).map { system.particle(it).alpha }.distinct().size > 1)
    }

    @Test fun floatLeavesBottomAndRecyclesAtTop() {
        val system = ParticleSystem(ParticleSpec(ParticlePreset.FLOAT, count = 1), Random(2))
        system.resize(80f, 50f)
        val original = system.particle(0)
        system.advance(100f)
        assertSame(original, system.particle(0))
        assertTrue(original.y < 0f)
        assertEquals(0f, original.age, 0f)
    }

    @Test fun bubblesTravelUpward() {
        val system = ParticleSystem(ParticleSpec(ParticlePreset.BUBBLES, count = 1), Random(9))
        system.resize(200f, 200f)
        val particle = system.particle(0)
        assertTrue(particle.vy < 0f)
    }

    @Test fun frameClockThrottlesToThirtyOnSixtyHertz() {
        val clock = FrameClock()
        val times = (0L..60).map { clock.tick(it * 16_666_667, 30) }
        assertEquals(30, times.count { it > 0f })
        assertEquals(1f / 30f, times[2], .00001f)
    }

    @Test fun frameClockClampsAfterGap() {
        val clock = FrameClock()
        assertEquals(0f, clock.tick(0, 60), 0f)
        assertEquals(.1f, clock.tick(1_000_000_000, 60), 0f)
    }

    @Test fun frameClockPauseDiscardsPreviousTimestamp() {
        val clock = FrameClock()
        clock.tick(500, 60)
        assertEquals(0f, clock.tick(800, 0), 0f)
        assertEquals(0f, clock.tick(5_000_000_000, 60), 0f)
    }

    @Test fun kmeerSpritesFallWithoutRotatingUseByteAlphaAndRespawn() {
        val system = ParticleSystem(ParticleSpec.kmeer(io.github.kazewwk.kmeext.render.asset.AssetRef("sprite")), Random(42))
        system.resize(200f, 200f)
        assertEquals(16, system.activeCount)
        repeat(16) {
            val particle = system.particle(it)
            assertTrue(particle.vy in 40f..80f)
            assertEquals(0f, particle.vx, 0f)
            assertEquals(0f, particle.rotation, 0f)
            assertEquals(0f, particle.spin, 0f)
            assertTrue(particle.scale in .2f..1f)
            assertTrue(particle.alpha in 100f / 255f..254f / 255f)
            assertEquals(kotlin.math.round(particle.alpha * 255f), particle.alpha * 255f, .0001f)
        }
        val sprite = system.particle(0)
        sprite.x = 30f
        sprite.y = 10f
        val speed = sprite.vy
        system.advance(.2f, horizontalOffset = .5f)
        assertEquals(30.5f, sprite.x, .0001f)
        assertEquals(10f + speed * .2f, sprite.y, .0001f)
        sprite.y = 199f
        system.advance(.2f)
        assertEquals(0f, sprite.y, 0f)
        sprite.x = 199.9f
        system.advance(.2f, horizontalOffset = .5f)
        assertEquals(0f, sprite.y, 0f)
        assertTrue(sprite.x in 0f..200f)
    }
}
