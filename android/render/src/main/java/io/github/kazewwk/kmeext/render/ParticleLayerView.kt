package io.github.kazewwk.kmeext.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class ParticleLayerView(context: Context, private val spec: ParticleSpec, assets: RenderAssets? = null) : VisualView(context) {
    private val density = resources.displayMetrics.density
    private val system = ParticleSystem(spec)
    private val painter = ParticlePainter(spec.preset, density, kmeerScale = spec.kmeerSpriteScale)
    private var enabled = true
    private var parallax = true
    private var visibleByHost = true
    private var cap = spec.fps
    private var gyroX = 0f
    private var released = false
    private val gyro = GyroInput(context) { x, _ -> gyroX = x; invalidate() }
    private var accelerationOffset = 0f
    private val acceleration = spec.kmeerSpriteScale?.let {
        AccelerometerInput(context) { axis -> accelerationOffset = axis / 20f }
    }
    private val loop = FrameLoop {
        system.advance(it, accelerationOffset)
        invalidate()
        true
    }

    init {
        if (assets != null) painter.loadSprites(assets, spec.sprites, this)
    }

    fun applyBudget(budget: RenderBudget) {
        enabled = budget.particles
        parallax = budget.parallax
        cap = minOf(budget.fps, spec.fps)
        syncVisibility()
        invalidate()
    }

    fun onVisible() { visibleByHost = true; syncVisibility() }
    fun onHidden() { visibleByHost = false; syncVisibility() }
    fun release() {
        released = true
        system.clear()
        painter.release()
        syncVisibility()
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        syncVisibility()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); syncVisibility() }
    override fun onDetachedFromWindow() {
        loop.stop()
        gyro.setEnabled(false)
        acceleration?.setEnabled(false)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        system.resize(w / density, h / density)
        syncVisibility()
    }

    private fun syncVisibility() {
        val active = !released && enabled && visibleByHost && isAttachedToWindow && isShown &&
            windowVisibility == VISIBLE && system.activeCount > 0 && cap > 0
        loop.setFps(if (active) cap else 0)
        gyro.setEnabled(active && parallax && spec.sensor == ParticleSensor.GYRO)
        acceleration?.setEnabled(active && parallax)
        if (active) loop.start()
    }

    override fun onDraw(canvas: Canvas) {
        if (enabled && !released) painter.draw(canvas, system, gyroX * width * .045f)
    }
}

private class AccelerometerInput(context: Context, private val changed: (Float) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var registered = false

    fun setEnabled(value: Boolean) {
        if (manager == null || sensor == null || value == registered) return
        if (value) {
            registered = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        } else {
            registered = false
            manager.unregisterListener(this, sensor)
            changed(0f)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (registered) changed(event.values.firstOrNull()?.takeIf(Float::isFinite) ?: 0f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

internal class ParticlePainter(
    private val preset: ParticlePreset, private val density: Float, private val tint: Int? = null,
    private val kmeerScale: Float? = null,
) {
    private data class Sprite(val bitmap: Bitmap, val originalWidth: Int, val originalHeight: Int)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()
    private val shape = Path().apply {
        when (preset) {
            ParticlePreset.STARS -> {
                for (i in 0 until 10) {
                    val angle = i * PI / 5 - PI / 2
                    val radius = if (i % 2 == 0) 1f else .43f
                    val x = cos(angle).toFloat() * radius
                    val y = sin(angle).toFloat() * radius
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
            ParticlePreset.SAKURA -> {
                moveTo(0f, 1f)
                cubicTo(-1.15f, -.1f, -.78f, -1.3f, 0f, -.72f)
                cubicTo(.78f, -1.3f, 1.15f, -.1f, 0f, 1f)
            }
            else -> Unit
        }
        close()
    }
    private var sprites: Array<Sprite?>? = null
    @Volatile private var released = false

    fun loadSprites(assets: RenderAssets, refs: List<io.github.kazewwk.kmeext.render.asset.AssetRef>, view: VisualView) {
        if (refs.isEmpty()) return
        val size = (64 * density).roundToInt().coerceAtLeast(1)
        RenderThreads.io.execute {
            val decoded = Array(refs.size) { index ->
                assets.firstUsable(refs[index]) { path ->
                    val bitmap = assets.bitmap(path, size, size, io.github.kazewwk.kmeext.render.bitmap.FitMode.FIT, 0f)
                        ?: return@firstUsable null
                    val source = if (kmeerScale != null) assets.loader.bounds(path) else null
                    Sprite(bitmap, source?.let(DecodeMath::width) ?: bitmap.width,
                        source?.let(DecodeMath::height) ?: bitmap.height)
                }
            }
            RenderThreads.main.post {
                if (!released) {
                    sprites = decoded
                    view.invalidate()
                }
            }
        }
    }

    fun release() { released = true; sprites = null }

    fun draw(canvas: Canvas, system: ParticleSystem, offsetX: Float = 0f) {
        for (index in 0 until system.activeCount) {
            val p = system.particle(index)
            val alpha = if (p.life > 0f) p.alpha * (1f - p.age / p.life) else p.alpha
            val flicker = if (preset == ParticlePreset.STARS || preset == ParticlePreset.FIREFLIES)
                .65f + .35f * sin(system.elapsed * 4f + p.rotation + index) else 1f
            val color = tint ?: when (preset) {
                ParticlePreset.SAKURA -> 0xffffadd3.toInt()
                ParticlePreset.RAIN -> 0xff81bbef.toInt()
                ParticlePreset.FIREFLIES, ParticlePreset.STARS -> 0xffffea91.toInt()
                ParticlePreset.CONFETTI -> confetti[index % confetti.size]
                else -> 0xffffffff.toInt()
            }
            paint.color = color
            paint.alpha = (alpha * flicker * (color ushr 24)).roundToInt().coerceIn(0, 255)
            val radius = p.size * density * p.scale / 2f
            val saved = canvas.save()
            canvas.translate(p.x * density + offsetX, p.y * density)
            if (preset != ParticlePreset.RAIN && kmeerScale == null) canvas.rotate(p.rotation)
            val sprite = sprites?.getOrNull(p.sprite)
            if (sprite != null) {
                if (kmeerScale != null) {
                    val scale = kmeerScale * p.scale
                    bounds.set(0f, 0f, sprite.originalWidth * scale, sprite.originalHeight * scale)
                } else {
                    val ratio = sprite.bitmap.width.toFloat() / sprite.bitmap.height
                    val w = radius * minOf(1f, ratio)
                    val h = radius * minOf(1f, 1f / ratio)
                    bounds.set(-w, -h, w, h)
                }
                canvas.drawBitmap(sprite.bitmap, null, bounds, paint)
            } else if (kmeerScale == null) {
                when (preset) {
                    ParticlePreset.SAKURA, ParticlePreset.STARS -> {
                        canvas.scale(radius, radius)
                        canvas.drawPath(shape, paint)
                    }
                    ParticlePreset.RAIN -> {
                        paint.strokeWidth = density * 1.4f
                        canvas.drawLine(0f, 0f, -p.vx * density * .04f, -p.vy * density * .04f, paint)
                    }
                    ParticlePreset.BUBBLES -> {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = density
                        canvas.drawCircle(0f, 0f, radius, paint)
                        paint.style = Paint.Style.FILL
                        canvas.drawCircle(-radius * .35f, -radius * .35f, radius * .18f, paint)
                    }
                    ParticlePreset.CONFETTI -> canvas.drawRect(-radius, -radius * .55f, radius, radius * .55f, paint)
                    else -> canvas.drawCircle(0f, 0f, radius * .65f, paint)
                }
            }
            canvas.restoreToCount(saved)
        }
    }

    private companion object {
        val confetti = intArrayOf(0xffff96b2.toInt(), 0xff90d7ff.toInt(), 0xfffbe187.toInt(), 0xffb49aff.toInt())
    }
}
