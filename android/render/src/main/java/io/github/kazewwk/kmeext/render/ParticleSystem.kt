package io.github.kazewwk.kmeext.render

import io.github.kazewwk.kmeext.render.asset.AssetRef
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class ParticlePreset { SNOW, SAKURA, RAIN, BUBBLES, STARS, FIREFLIES, CONFETTI, FLOAT, CUSTOM }
enum class ParticleSensor { NONE, GYRO }

data class ParticleSpec(
    val preset: ParticlePreset = ParticlePreset.SNOW,
    val count: Int = if (preset == ParticlePreset.FLOAT) 16 else 24,
    val sprites: List<AssetRef> = emptyList(),
    val size: ClosedFloatingPointRange<Float> = 10f..22f,
    val speed: ClosedFloatingPointRange<Float> = when (preset) {
        ParticlePreset.RAIN -> 220f..380f
        ParticlePreset.FIREFLIES, ParticlePreset.STARS -> 6f..18f
        else -> 20f..60f
    },
    val direction: Float = if (preset == ParticlePreset.BUBBLES || preset == ParticlePreset.FIREFLIES) 270f else 90f,
    val spread: Float = if (preset == ParticlePreset.FLOAT) 0f else 25f,
    val rotation: Boolean = true,
    val wind: Float = 0f,
    val alpha: ClosedFloatingPointRange<Float> = if (preset == ParticlePreset.FLOAT) .25f..1f else .6f..1f,
    val fps: Int = 30,
    val sensor: ParticleSensor = ParticleSensor.NONE,
    val kmeerSpriteScale: Float? = null,
) {
    companion object {
        fun kmeer(sprite: AssetRef, scale: Float = 1f): ParticleSpec = ParticleSpec(
            preset = ParticlePreset.FLOAT, sprites = listOf(sprite), speed = 40f..80f, rotation = false,
            kmeerSpriteScale = scale,
        )
    }
}

/** Space is measured in dp; this simulation has no Android runtime dependencies. */
class ParticleSystem(
    private val spec: ParticleSpec,
    private val random: Random = Random.Default,
    private val persistent: Boolean = true,
    capacity: Int = spec.count,
) {
    class Particle internal constructor() {
        var x = 0f
            internal set
        var y = 0f
            internal set
        var vx = 0f
            internal set
        var vy = 0f
            internal set
        var size = 0f
            internal set
        var scale = 1f
            internal set
        var alpha = 1f
            internal set
        var rotation = 0f
            internal set
        var spin = 0f
            internal set
        var sprite = 0
            internal set
        var age = 0f
            internal set
        var life = 0f
            internal set
    }

    private val pool = Array(capacity.coerceIn(0, 512)) { Particle() }
    private var width = 0f
    private var height = 0f
    var activeCount = 0
        private set
    var elapsed = 0f
        private set

    fun particle(index: Int): Particle = pool[index]

    fun resize(width: Float, height: Float) {
        val oldWidth = this.width
        val oldHeight = this.height
        this.width = width.coerceAtLeast(0f)
        this.height = height.coerceAtLeast(0f)
        if (this.width == 0f || this.height == 0f) {
            clear()
            return
        }
        if (persistent && activeCount == 0) {
            repeat(minOf(spec.count.coerceAtLeast(0), pool.size)) {
                spawn(pool[activeCount++], random.nextFloat() * width, random.nextFloat() * height, 0f, false)
            }
        } else if (oldWidth > 0f && oldHeight > 0f) {
            for (i in 0 until activeCount) {
                pool[i].x *= width / oldWidth
                pool[i].y *= height / oldHeight
            }
        }
    }

    /** Emit into available slots. A full pool drops excess emissions. */
    fun emit(x: Float, y: Float, count: Int, life: Float): Int {
        if (width <= 0f || height <= 0f || life <= 0f) return 0
        val emitted = count.coerceIn(0, pool.size - activeCount)
        repeat(emitted) { spawn(pool[activeCount++], x, y, life, true) }
        return emitted
    }

    fun advance(seconds: Float, horizontalOffset: Float = 0f) {
        if (!seconds.isFinite() || seconds <= 0f || width <= 0f || height <= 0f) return
        elapsed += seconds
        var index = 0
        while (index < activeCount) {
            val p = pool[index]
            p.age += seconds
            p.x += (p.vx + spec.wind * 20f) * seconds
            if (spec.kmeerSpriteScale != null) p.x += horizontalOffset
            p.y += p.vy * seconds
            p.rotation += p.spin * seconds
            val margin = p.size * p.scale
            if (p.life > 0f && (p.age >= p.life || p.x < -margin || p.x > width + margin || p.y < -margin || p.y > height + margin)) {
                pool[index] = pool[--activeCount]
                pool[activeCount] = p
                continue
            }
            if (persistent && p.life == 0f) {
                if (spec.kmeerSpriteScale != null) {
                    if (p.x < -margin || p.x > width || p.y > height) {
                        spawn(p, random.nextFloat() * width, 0f, 0f, false)
                    }
                } else {
                    if (p.x < -margin) p.x = width + margin
                    if (p.x > width + margin) p.x = -margin
                    if (p.y > height + margin || p.y < -margin) {
                        spawn(p, random.nextFloat() * width, if (p.vy >= 0f) -margin else height + margin, 0f, false)
                    }
                }
            }
            index++
        }
    }

    fun clear() {
        activeCount = 0
        elapsed = 0f
    }

    private fun spawn(p: Particle, x: Float, y: Float, life: Float, burst: Boolean) {
        val direction = if (burst) random.nextFloat() * 360f else spec.direction + (random.nextFloat() * 2f - 1f) * spec.spread
        val angle = direction * (Math.PI.toFloat() / 180f)
        val speed = within(spec.speed).coerceAtLeast(0f)
        p.x = x
        p.y = y
        p.vx = if (spec.kmeerSpriteScale != null) 0f else cos(angle) * speed
        p.vy = sin(angle) * speed
        p.size = within(spec.size).coerceAtLeast(1f)
        p.scale = if (spec.preset == ParticlePreset.FLOAT) .2f + random.nextFloat() * .8f else 1f
        p.alpha = if (spec.kmeerSpriteScale != null) random.nextInt(100, 255) / 255f
            else within(spec.alpha).coerceIn(0f, 1f)
        p.rotation = if (spec.rotation) random.nextFloat() * 360f else 0f
        p.spin = if (spec.rotation) (random.nextFloat() - .5f) * 150f else 0f
        p.sprite = if (spec.sprites.isEmpty()) 0 else random.nextInt(spec.sprites.size)
        p.age = 0f
        p.life = life
    }

    private fun within(range: ClosedFloatingPointRange<Float>): Float =
        range.start + random.nextFloat() * (range.endInclusive - range.start)
}

/** Returns elapsed simulation seconds, or zero when the frame is skipped. */
internal class FrameClock {
    private var last = Long.MIN_VALUE

    fun reset() { last = Long.MIN_VALUE }

    fun tick(now: Long, fps: Int): Float {
        if (fps <= 0) { reset(); return 0f }
        if (last == Long.MIN_VALUE) {
            last = now
            return 0f
        }
        val delta = now - last
        val interval = 1_000_000_000L / fps
        if (delta <= 0 || delta < interval - 500_000L) return 0f
        last = now
        return (delta * 1e-9f).coerceAtMost(.1f)
    }
}
