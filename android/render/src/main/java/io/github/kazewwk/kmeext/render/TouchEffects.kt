package io.github.kazewwk.kmeext.render

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.animation.OvershootInterpolator
import io.github.kazewwk.kmeext.render.asset.AssetRef

data class TouchBurstSpec(
    val sprites: List<AssetRef> = emptyList(),
    val count: Int = 8,
    val durationMs: Long = 550,
    val color: Int = 0xffff7aa2.toInt(),
    val fps: Int = 60,
)

class TouchEffectLayer(context: Context, private val spec: TouchBurstSpec, assets: RenderAssets? = null) : VisualView(context) {
    private val density = resources.displayMetrics.density
    private val system = ParticleSystem(
        ParticleSpec(ParticlePreset.STARS, sprites = spec.sprites, size = 5f..15f, speed = 50f..125f),
        persistent = false, capacity = 128,
    )
    private val painter = ParticlePainter(ParticlePreset.STARS, density, spec.color)
    private var cap = spec.fps
    private var released = false
    private val loop = FrameLoop {
        system.advance(it)
        invalidate()
        system.activeCount > 0
    }.also { it.setFps(cap) }

    init { if (assets != null) painter.loadSprites(assets, spec.sprites, this) }

    /** Coordinates are local to this overlay, in pixels. */
    fun burst(x: Float, y: Float) {
        if (released || !isAttachedToWindow || !isShown || windowVisibility != VISIBLE || cap <= 0) return
        if (system.emit(x / density, y / density, spec.count, spec.durationMs / 1000f) == 0) return
        loop.start()
        invalidate()
    }

    fun applyBudget(budget: RenderBudget) {
        cap = if (budget.particles) minOf(spec.fps, budget.fps) else 0
        loop.setFps(cap)
        if (cap == 0) clear()
    }

    fun clear() { loop.stop(); system.clear(); invalidate() }
    fun release() { released = true; clear(); painter.release() }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) clear()
    }
    override fun onDetachedFromWindow() { clear(); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = system.resize(w / density, h / density)
    override fun onDraw(canvas: Canvas) = painter.draw(canvas, system)
}

data class PressScaleSpec(val scale: Float = .97f, val durationMs: Long = 120)

/** Call from the host's existing dispatch path. Keeps the View's listeners and click behavior intact. */
class PressScaleHelper(private val view: View, private val spec: PressScaleSpec = PressScaleSpec()) : AutoCloseable {
    private var pressed = false
    private var engaged = false
    private var baseX = 1f
    private var baseY = 1f
    private var motion: android.animation.ValueAnimator? = null

    fun setPressed(value: Boolean) {
        if (pressed == value || (value && !view.isClickable)) return
        motion?.cancel()
        if (value && !engaged) {
            baseX = view.scaleX
            baseY = view.scaleY
            engaged = true
        }
        pressed = value
        val factor = if (value) spec.scale.coerceIn(.5f, 1f) else 1f
        val fromX = view.scaleX
        val fromY = view.scaleY
        motion = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = spec.durationMs.coerceAtLeast(0)
            if (!value) interpolator = OvershootInterpolator()
            addUpdateListener {
                val f = it.animatedFraction
                view.scaleX = fromX + (baseX * factor - fromX) * f
                view.scaleY = fromY + (baseY * factor - fromY) * f
                if (it.currentPlayTime >= duration && !value) engaged = false
            }
            start()
        }
    }

    override fun close() {
        motion?.cancel()
        if (engaged) {
            view.scaleX = baseX
            view.scaleY = baseY
        }
        engaged = false
        pressed = false
    }
}

object RippleFactory {
    fun create(color: Int, radiusPx: Float = 0f, content: Drawable? = null): RippleDrawable =
        create(ColorStateList.valueOf(color), radiusPx, content)

    fun create(colors: ColorStateList, radiusPx: Float = 0f, content: Drawable? = null): RippleDrawable {
        val mask = GradientDrawable().apply {
            setColor(0xffffffff.toInt())
            cornerRadius = radiusPx.coerceAtLeast(0f)
        }
        return RippleDrawable(colors, content, mask)
    }
}
