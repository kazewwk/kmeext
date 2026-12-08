package io.github.kazewwk.kmeext.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.bitmap.FitMode

enum class WallpaperSensor { GYRO, SCROLL, NONE }
data class WallpaperLayerSpec(val asset: AssetRef, val depth: Float)
data class WallpaperSpec(val layers: List<WallpaperLayerSpec>, val sensor: WallpaperSensor = WallpaperSensor.GYRO)

class ParallaxWallpaperView(context: Context, private val assets: RenderAssets) : VisualView(context) {
    private data class Layer(val bitmap: Bitmap, val depth: Float)
    private var spec = WallpaperSpec(emptyList())
    private var layers = emptyArray<Layer>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dest = RectF()
    private val placement = Placement()
    private var x = 0f
    private var y = 0f
    private var scroll = 0f
    private var visibleByHost = true
    private var enabled = true
    private var generation = 0
    private var released = false
    private var pending: java.util.concurrent.Future<*>? = null
    internal var onArtworkLoaded: (() -> Unit)? = null
    private val gyro = GyroInput(context) { gx, gy -> x = gx; y = gy; invalidate() }

    fun setWallpaper(value: WallpaperSpec) {
        check(!released)
        spec = value
        load()
        syncVisibility()
    }

    fun applyBudget(budget: RenderBudget) { enabled = budget.parallax; syncVisibility(); invalidate() }
    fun onVisible() { visibleByHost = true; syncVisibility() }
    fun onHidden() { visibleByHost = false; syncVisibility() }
    fun setScrollProgress(value: Float) { scroll = value.coerceIn(0f, 1f); invalidate() }

    fun release() {
        released = true
        generation++
        pending?.cancel(false)
        layers = emptyArray()
        syncVisibility()
        invalidate()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); syncVisibility() }
    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); syncVisibility() }
    override fun onDetachedFromWindow() { gyro.setEnabled(false); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = load()

    private fun syncVisibility() {
        gyro.setEnabled(enabled && visibleByHost && !released && isAttachedToWindow && isShown &&
            windowVisibility == VISIBLE && spec.sensor == WallpaperSensor.GYRO && spec.layers.any { it.depth > 0f })
    }

    private fun load() {
        if (released || width == 0 || height == 0) return
        val w = width
        val h = height
        val specs = spec.layers.toList()
        val token = ++generation
        pending?.cancel(false)
        pending = RenderThreads.io.submit {
            val images = specs.mapNotNull {
                assets.bitmap(it.asset, w, h, FitMode.FILL)?.let { bitmap -> Layer(bitmap, it.depth.coerceIn(0f, 1f)) }
            }.toTypedArray()
            RenderThreads.main.post {
                if (token == generation) {
                    layers = images
                    invalidate()
                    onArtworkLoaded?.invoke()
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val active = enabled && visibleByHost
        val useGyro = active && spec.sensor == WallpaperSensor.GYRO
        val useScroll = active && spec.sensor == WallpaperSensor.SCROLL
        for (layer in layers) {
            val range = if (useGyro || useScroll) minOf(width, height) * layer.depth * .075f else 0f
            val dx = if (useGyro) x * range else 0f
            val dy = if (useGyro) y * range else if (useScroll) (scroll * 2f - 1f) * range else 0f
            ImagePlacement.bounds(dest, layer.bitmap.width.toFloat(), layer.bitmap.height.toFloat(),
                width.toFloat(), height.toFloat(), placement, parallaxX = dx, parallaxY = dy, overscan = range)
            canvas.drawBitmap(layer.bitmap, null, dest, paint)
        }
    }
}
