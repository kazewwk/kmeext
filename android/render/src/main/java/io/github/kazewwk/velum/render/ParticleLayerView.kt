package io.github.kazewwk.velum.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class ParticleLayerView(context: Context, private val spec: ParticleSpec, assets: RenderAssets? = null) : VisualView(context) {
    private val density = resources.displayMetrics.density
    private val system = ParticleSystem(spec)
    private val painter = ParticlePainter(spec.preset, density)
    private var enabled = true
    private var parallax = true
    private var visibleByHost = true
    private var cap = spec.fps
    private var gyroX = 0f
    private var released = false
    private val gyro = GyroInput(context) { x, _ -> gyroX = x; invalidate() }
    private val loop = FrameLoop {
        system.advance(it)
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
        if (active) loop.start()
    }

    override fun onDraw(canvas: Canvas) {
        if (enabled && !released) painter.draw(canvas, system, gyroX * width * .045f)
    }
}

internal class ParticlePainter(private val preset: ParticlePreset, private val density: Float, private val tint: Int? = null) {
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
    private var sprites: Array<Bitmap?>? = null
    @Volatile private var released = false

    fun loadSprites(assets: RenderAssets, refs: List<io.github.kazewwk.velum.render.asset.AssetRef>, view: VisualView) {
        if (refs.isEmpty()) return
        val size = (64 * density).roundToInt().coerceAtLeast(1)
        RenderThreads.io.execute {
            val decoded = Array(refs.size) { assets.bitmap(refs[it], size, size, io.github.kazewwk.velum.render.bitmap.FitMode.FIT) }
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
            if (preset != ParticlePreset.RAIN) canvas.rotate(p.rotation)
            val sprite = sprites?.getOrNull(p.sprite)
            if (sprite != null) {
                val ratio = sprite.width.toFloat() / sprite.height
                val w = radius * minOf(1f, ratio)
                val h = radius * minOf(1f, 1f / ratio)
                bounds.set(-w, -h, w, h)
                canvas.drawBitmap(sprite, null, bounds, paint)
            } else {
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
