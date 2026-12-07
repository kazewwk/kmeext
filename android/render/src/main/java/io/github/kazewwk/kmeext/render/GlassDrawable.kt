package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.ViewGroup
import android.view.SurfaceView
import android.webkit.WebView
import androidx.annotation.RequiresApi
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Install as a background or drawable in an overlay. All calls are on the UI thread. Pass the same View
 * as the capture target. Call [close] when the drawable is removed or a recycled component is rebound.
 */
class GlassDrawable(
    private val target: View,
    private val wallpaper: BackgroundLayerView?,
    private val material: MaterialSpec,
    tier: GlassTier,
    private val cornersDp: CornerRadii = CornerRadii(18f),
    insetDp: Insets = Insets(),
    private val includeHost: Boolean = false,
    private val onRenderError: ((Throwable) -> Unit)? = null,
) : Drawable(), AutoCloseable, View.OnAttachStateChangeListener, ViewTreeObserver.OnDrawListener {
    private val density = target.resources.displayMetrics.density
    private val inset = insetDp.px(density)
    private val dest = RectF()
    private val edgeBounds = RectF()
    private val outline = Path()
    private val edgeOutline = Path()
    private val corners = FloatArray(8)
    private val edgeCorners = FloatArray(8)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (material.edgeDp * density).coerceAtLeast(0f)
    }
    private val grain = if (material.noise > 0f) Paint().apply { shader = noiseShader } else null
    private val bloom = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bloomShader = RadialGradient(0f, 0f, 1f, 0xffffffff.toInt(), 0x00ffffff, Shader.TileMode.CLAMP)
    private val bloomMatrix = Matrix()
    private val l1Filter = if (material.saturation == 1f) null else saturationFilter(material.saturation)
    private val position = IntArray(2)
    private val refresh = BackdropRefresh()
    private var observer: ViewTreeObserver? = null
    private var frameRequests: GlassFrameRequests? = null
    private var captureRoot: View? = null
    private var pending = false
    private var scrolling = false
    private var materialOnly = false
    private var lastRevision = -1L
    private var failed = false
    private var shaderFailed = false
    private var closed = false
    private var visibleLastDraw = false
    private var globalAlpha = 255
    private var filter: ColorFilter? = null
    private var pressed = false
    private var hotspotX = Float.NaN
    private var hotspotY = Float.NaN
    private var handshakeSuccess: (() -> Unit)? = null
    private var handshakeFallback: (() -> Unit)? = null
    private val timeout = Runnable { failHandshake() }
    private var frameCommit: Runnable? = null
    private val redraw = Runnable {
        pending = false
        if (!closed && target.isShown) {
            frameRequests?.request()
            invalidateSelf()
        }
    }
    private var gpu: GpuCapture? = null
    private var detectedMaterialOnly = false
    private var quality = if (tier == GlassTier.L3) RenderQuality.HIGH else RenderQuality.MEDIUM
    private var fps = 60
    private var requestedTier = tier

    val effectiveTier: GlassTier
        get() = if (detectedMaterialOnly) GlassTier.L0 else samplingTier()

    private fun samplingTier(): GlassTier = when {
        closed || failed || materialOnly || material.kind == MaterialKind.NONE -> GlassTier.L0
        requestedTier >= GlassTier.L2 && Build.VERSION.SDK_INT < 31 -> GlassTier.L1
        requestedTier == GlassTier.L3 && (Build.VERSION.SDK_INT < 33 || shaderFailed) -> GlassTier.L2
        else -> requestedTier
    }

    init {
        target.addOnAttachStateChangeListener(this)
        if (target.isAttachedToWindow) onViewAttachedToWindow(target)
        updatePreblurWatcher()
    }

    fun applyBudget(budget: RenderBudget) {
        if (quality == budget.quality && requestedTier == budget.glassTier && fps == budget.fps) return
        requestedTier = budget.glassTier
        quality = budget.quality
        fps = budget.fps
        refresh.reset()
        updatePreblurWatcher()
        invalidateSelf()
    }

    fun setScrolling(value: Boolean) {
        if (scrolling == value) return
        scrolling = value
        if (!scrolling) markBackdropDirty()
    }

    /** The engine can use this to identify capture surfaces it knows cannot be replayed. */
    fun setMaterialOnly(value: Boolean) {
        if (materialOnly == value) return
        materialOnly = value
        refresh.reset()
        updatePreblurWatcher()
        invalidateSelf()
    }

    fun markBackdropDirty() {
        refresh.markDirty()
        scheduleRedraw(0)
    }

    /** The engine keeps the original surface in place until [onReady], or restores it in [onFallback]. */
    fun startHandshake(onReady: () -> Unit, onFallback: () -> Unit) {
        check(!closed)
        cancelCommit()
        handshakeSuccess = onReady
        handshakeFallback = onFallback
        RenderThreads.main.removeCallbacks(timeout)
        RenderThreads.main.postDelayed(timeout, 1800)
        markBackdropDirty()
    }

    private fun failHandshake() {
        val fallback = handshakeFallback ?: return
        cancelCommit()
        handshakeSuccess = null
        handshakeFallback = null
        RenderThreads.main.removeCallbacks(timeout)
        failed = true
        updatePreblurWatcher()
        invalidateSelf()
        RenderThreads.main.post { if (!closed) fallback() }
    }

    private fun ready() {
        frameCommit = null
        val success = handshakeSuccess ?: return
        handshakeSuccess = null
        handshakeFallback = null
        RenderThreads.main.removeCallbacks(timeout)
        RenderThreads.main.post { if (!closed) success() }
    }

    private fun confirmDraw(hardware: Boolean) {
        if (handshakeSuccess == null || frameCommit != null) return
        val tree = observer
        if (Build.VERSION.SDK_INT >= 29 && hardware && tree != null && tree.isAlive) {
            val callback = object : Runnable {
                override fun run() {
                    if (frameCommit !== this) return
                    frameCommit = null
                    if (effectiveTier > GlassTier.L0) ready()
                }
            }
            frameCommit = callback
            tree.registerFrameCommitCallback(callback)
            // A registration during display-list recording belongs to the next traversal.
            scheduleRedraw(0)
        } else {
            ready()
        }
    }

    private fun cancelCommit() {
        val callback = frameCommit ?: return
        frameCommit = null
        if (Build.VERSION.SDK_INT >= 29) observer?.takeIf { it.isAlive }?.unregisterFrameCommitCallback(callback)
    }

    private fun updatePreblurWatcher() {
        val tier = samplingTier()
        if (target.isAttachedToWindow && (tier == GlassTier.L1 || tier >= GlassTier.L2 && !target.isHardwareAccelerated)) {
            wallpaper?.watchPreblur(this)
            wallpaper?.requestPreblur()
        } else {
            wallpaper?.unwatchPreblur(this)
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        val tree = v.viewTreeObserver
        val root = v.rootView
        captureRoot = root
        frameRequests = GlassFrameRequests.attach(root, tree)
        observer = tree
        tree.addOnDrawListener(this)
        updatePreblurWatcher()
        refresh.reset()
    }

    override fun onViewDetachedFromWindow(v: View) {
        detachObserver()
        refresh.reset()
        wallpaper?.unwatchPreblur(this)
        if (Build.VERSION.SDK_INT >= 31) gpu?.discard()
    }

    private fun detachObserver() {
        cancelCommit()
        observer?.takeIf { it.isAlive }?.removeOnDrawListener(this)
        captureRoot?.let { frameRequests?.detach(it) }
        captureRoot = null
        frameRequests = null
        observer = null
        RenderThreads.main.removeCallbacks(redraw)
        pending = false
    }

    override fun onDraw() {
        val tier = samplingTier()
        if (tier < GlassTier.L1 || closed) return
        val visible = target.isShown && target.windowVisibility == View.VISIBLE && target.alpha > 0f && !dest.isEmpty
        val self = frameRequests?.selfRequested == true
        if (!visible && !visibleLastDraw) return
        visibleLastDraw = visible
        target.getLocationOnScreen(position)
        val sourceDirty = (wallpaper != null && lastRevision != wallpaper.revision) ||
            (Build.VERSION.SDK_INT >= 31 && gpu?.backdrop?.hostDirty() == true)
        val stale = refresh.stale(visible, sourceDirty,
            self || !includeHost, position[0], position[1], screenScale(true), screenScale(false))
        if (stale) {
            val delay = refresh.waitNanos(System.nanoTime(), quality, scrolling, fps)
            if (delay != Long.MAX_VALUE) scheduleRedraw((delay + 999_999L) / 1_000_000L)
        }
    }

    private fun scheduleRedraw(delayMs: Long) {
        if (pending || closed || !target.isAttachedToWindow) return
        pending = true
        RenderThreads.main.postDelayed(redraw, delayMs)
    }

    private fun screenScale(x: Boolean): Float {
        var view: View? = target
        var scale = 1f
        while (view != null) {
            scale *= if (x) view.scaleX else view.scaleY
            view = view.parent as? View
        }
        return if (kotlin.math.abs(scale) < .001f) 1f else scale
    }

    override fun onBoundsChange(bounds: Rect) {
        dest.set((bounds.left + inset.left).toFloat(), (bounds.top + inset.top).toFloat(),
            (bounds.right - inset.right).toFloat(), (bounds.bottom - inset.bottom).toFloat())
        outline.rewind()
        edgeOutline.rewind()
        if (dest.isEmpty) return
        val maximum = minOf(dest.width(), dest.height()) / 2f
        corner(0, cornersDp.topLeft, maximum)
        corner(2, cornersDp.topRight, maximum)
        corner(4, cornersDp.bottomRight, maximum)
        corner(6, cornersDp.bottomLeft, maximum)
        outline.addRoundRect(dest, corners, Path.Direction.CW)
        val halfStroke = edge.strokeWidth / 2f
        edgeBounds.set(dest)
        edgeBounds.inset(halfStroke, halfStroke)
        for (index in edgeCorners.indices) edgeCorners[index] = (corners[index] - halfStroke).coerceAtLeast(0f)
        edgeOutline.addRoundRect(edgeBounds, edgeCorners, Path.Direction.CW)
        gloss.shader = LinearGradient(dest.left, dest.top, dest.left, dest.top + dest.height() * .65f,
            0xffffffff.toInt(), 0x00ffffff, Shader.TileMode.CLAMP)
        refresh.reset()
    }

    private fun corner(index: Int, dp: Float, maximum: Float) {
        val radius = (dp * density).coerceIn(0f, maximum)
        corners[index] = radius
        corners[index + 1] = radius
    }

    /** Approximate the flat tint without triggering a glass handshake or a backdrop capture. */
    fun contrastTint(): Int = (material.tint and 0x00ffffff) or
        ((((material.tint ushr 24) * globalAlpha / 255f).roundToInt()) shl 24)

    override fun draw(canvas: Canvas) {
        if (closed || dest.isEmpty || globalAlpha == 0) return
        val save = canvas.save()
        var sampled = false
        try {
            canvas.clipPath(outline)
            val tier = samplingTier()
            sampled = when {
                tier >= GlassTier.L2 && Build.VERSION.SDK_INT >= 31 && canvas.isHardwareAccelerated -> drawGpu(canvas, tier)
                tier == GlassTier.L1 || (tier >= GlassTier.L2 && !canvas.isHardwareAccelerated) -> drawL1(canvas)
                else -> false
            }
        } catch (e: Exception) {
            renderFailed(e)
        } finally {
            canvas.restoreToCount(save)
        }
        paint.color = material.tint
        paint.alpha = ((material.tint ushr 24) * globalAlpha / 255f).roundToInt()
        paint.colorFilter = filter
        canvas.drawPath(outline, paint)
        drawFinish(canvas, sampled)
        if (sampled) confirmDraw(canvas.isHardwareAccelerated)
    }

    private fun drawL1(canvas: Canvas): Boolean {
        if (includeHost && refresh.dirty) detectedMaterialOnly = containsCaptureSurface(target.rootView)
        if (includeHost && detectedMaterialOnly) {
            target.getLocationOnScreen(position)
            refresh.captured(System.nanoTime(), position[0], position[1], screenScale(true), screenScale(false))
            lastRevision = wallpaper?.revision ?: -1L
            return false
        }
        wallpaper?.requestPreblur()
        target.getLocationOnScreen(position)
        val x = screenScale(true)
        val y = screenScale(false)
        val sampled = wallpaper?.drawPreblur(canvas, dest, position[0].toFloat(), position[1].toFloat(),
            x, y, globalAlpha, l1Filter) ?: false
        refresh.captured(System.nanoTime(), position[0], position[1], x, y)
        lastRevision = wallpaper?.revision ?: -1L
        return sampled
    }

    @RequiresApi(31)
    private fun drawGpu(canvas: Canvas, tier: GlassTier): Boolean {
        val capture = gpu ?: GpuCapture(target, wallpaper, includeHost).also { gpu = it }
        val scale = if (quality == RenderQuality.HIGH) 1f else .5f
        val now = System.nanoTime()
        val revision = wallpaper?.revision ?: -1L
        val shared = wallpaper != null && !includeHost && globalAlpha == 255 &&
            (tier == GlassTier.L2 || material.kind == MaterialKind.FROSTED)
        if (lastRevision != revision || shared != capture.usingShared) refresh.markDirty()
        if (refresh.dirty && refresh.waitNanos(now, quality, scrolling, fps) == 0L) {
            target.getLocationOnScreen(position)
            if (shared) {
                capture.recordShared(wallpaper, material, density, scale)
            } else {
                capture.record(dest, corners, material, density, tier, scale) { error ->
                    shaderFailed = true
                    RenderLog.w("Liquid glass shader unavailable; using frosted glass", error)
                }
            }
            detectedMaterialOnly = capture.materialOnly
            lastRevision = revision
            refresh.captured(now, position[0], position[1], screenScale(true), screenScale(false))
        }
        return capture.draw(canvas, dest, globalAlpha)
    }

    private fun drawFinish(canvas: Canvas, sampled: Boolean) {
        val highlight = material.highlight.coerceIn(0f, 1f)
        if (sampled) {
            gloss.alpha = (18f * highlight * globalAlpha / 255f).roundToInt()
            canvas.drawPath(outline, gloss)
            grain?.let {
                it.alpha = (material.noise.coerceIn(0f, 1f) * globalAlpha).roundToInt()
                canvas.drawPath(outline, it)
            }
            if (pressed && highlight > 0f && effectiveTier == GlassTier.L3 && material.kind == MaterialKind.LIQUID) {
                val radius = minOf(dest.width(), dest.height()) * 1.2f
                bloomMatrix.setScale(radius, radius)
                bloomMatrix.postTranslate(if (hotspotX.isNaN()) dest.centerX() else hotspotX,
                    if (hotspotY.isNaN()) dest.centerY() else hotspotY)
                bloomShader.setLocalMatrix(bloomMatrix)
                bloom.shader = bloomShader
                bloom.alpha = (globalAlpha * .12f * highlight).roundToInt()
                canvas.drawPath(outline, bloom)
            }
        }
        if (edge.strokeWidth > 0f && !edgeBounds.isEmpty) {
            edge.color = 0xffffffff.toInt()
            edge.alpha = (46f * highlight * globalAlpha / 255f).roundToInt()
            edge.colorFilter = filter
            canvas.drawPath(edgeOutline, edge)
        }
    }

    private fun renderFailed(error: Throwable) {
        failed = true
        RenderLog.w("Glass drawing failed; using tint", error)
        failHandshake()
        updatePreblurWatcher()
        onRenderError?.let { listener -> RenderThreads.main.post { if (!closed) listener(error) } }
    }

    override fun setAlpha(alpha: Int) {
        if (globalAlpha == alpha) return
        globalAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun getAlpha() = globalAlpha

    override fun setColorFilter(colorFilter: ColorFilter?) {
        filter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Translucent drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    override fun isStateful() = true
    override fun onStateChange(state: IntArray): Boolean {
        val next = STATE_PRESSED in state
        if (pressed == next) return false
        pressed = next
        invalidateSelf()
        return true
    }

    override fun setHotspot(x: Float, y: Float) {
        hotspotX = x
        hotspotY = y
        if (pressed) invalidateSelf()
    }

    override fun close() {
        if (closed) return
        closed = true
        detachObserver()
        target.removeOnAttachStateChangeListener(this)
        wallpaper?.unwatchPreblur(this)
        RenderThreads.main.removeCallbacks(timeout)
        handshakeSuccess = null
        handshakeFallback = null
        if (Build.VERSION.SDK_INT >= 31) gpu?.discard()
        gpu = null
    }

    @RequiresApi(31)
    private class GpuCapture(target: View, background: BackgroundLayerView?, includeHost: Boolean) {
        val backdrop = Backdrop(target, background, includeHost)
        private val node = RenderNode("Kmeext glass")
        private var scale = 1f
        private var padding = 0f
        private var result = Backdrop.Result.MATERIAL_ONLY
        private var effectWidth = 0f
        private var effectHeight = 0f
        private var effectScale = 0f
        private var effectTier: GlassTier? = null
        private var shared: BackgroundLayerView.SharedBlur? = null
        var usingShared = false
            private set
        val materialOnly: Boolean get() = result == Backdrop.Result.MATERIAL_ONLY

        fun recordShared(background: BackgroundLayerView, material: MaterialSpec, density: Float, scale: Float) {
            val previous = shared
            val layer = if (previous != null && previous.scale == scale) previous else
                background.acquireBlurredNode(material, density, scale).also { shared = it }
            result = if (background.recordBlurredNode(layer)) Backdrop.Result.BACKGROUND_ONLY else Backdrop.Result.MATERIAL_ONLY
            usingShared = true
        }

        fun record(dest: RectF, corners: FloatArray, material: MaterialSpec, density: Float, tier: GlassTier, scale: Float,
            onShaderFailure: (Exception) -> Unit) {
            usingShared = false
            val blur = material.blurDp.coerceIn(0f, 128f) * density
            val refraction = material.refraction.coerceIn(0f, 1f) * minOf(24f * density, .375f * dest.height())
            this.scale = scale
            padding = ceil(maxOf(blur * 2f, refraction, 1f) * scale)
            val w = ceil(dest.width() * scale + 2f * padding).toInt()
            val h = ceil(dest.height() * scale + 2f * padding).toInt()
            if (effectWidth != dest.width() || effectHeight != dest.height() || effectScale != scale || effectTier != tier) {
                effectWidth = dest.width()
                effectHeight = dest.height()
                effectScale = scale
                effectTier = tier
                node.setPosition(0, 0, w, h)
                val filter = RenderEffect.createColorFilterEffect(saturationFilter(material.saturation))
                var effect = if (blur > 0f) RenderEffect.createBlurEffect(blur * scale, blur * scale, filter, Shader.TileMode.CLAMP) else filter
                if (tier == GlassTier.L3 && Build.VERSION.SDK_INT >= 33 && material.kind == MaterialKind.LIQUID && refraction > 0f) {
                    try {
                        effect = Lens.chain(effect, dest, corners, padding, scale, refraction, material.dispersion)
                    } catch (e: Exception) {
                        effectTier = GlassTier.L2
                        onShaderFailure(e)
                    }
                }
                node.setRenderEffect(effect)
            }
            val recording = node.beginRecording(w, h)
            try {
                recording.translate(padding, padding)
                recording.scale(scale, scale)
                recording.translate(-dest.left, -dest.top)
                result = backdrop.draw(recording, material.captureFill)
            } finally {
                node.endRecording()
            }
        }

        fun draw(canvas: Canvas, dest: RectF, alpha: Int): Boolean {
            if (result == Backdrop.Result.MATERIAL_ONLY) return false
            if (usingShared) {
                val layer = shared ?: return false
                if (!layer.node.hasDisplayList()) return false
                backdrop.setTargetTransform()
                backdrop.drawShared(canvas, layer.node, layer.scale)
                return true
            }
            if (!node.hasDisplayList()) return false
            node.alpha = alpha / 255f
            val save = canvas.save()
            try {
                canvas.translate(dest.left - padding / scale, dest.top - padding / scale)
                canvas.scale(1f / scale, 1f / scale)
                canvas.drawRenderNode(node)
            } finally {
                canvas.restoreToCount(save)
            }
            return true
        }

        fun discard() { node.discardDisplayList(); shared = null; usingShared = false }
    }

    @RequiresApi(33)
    private object Lens {
        fun chain(base: RenderEffect, dest: RectF, radii: FloatArray, pad: Float, scale: Float, refraction: Float, dispersion: Float): RenderEffect {
            val shader = RuntimeShader(GLASS_LENS)
            shader.setFloatUniform("size", dest.width() * scale, dest.height() * scale)
            shader.setFloatUniform("pad", pad, pad)
            shader.setFloatUniform("cornerRadii", radii[0] * scale, radii[2] * scale, radii[4] * scale, radii[6] * scale)
            shader.setFloatUniform("refractionHeight", refraction * scale)
            shader.setFloatUniform("dispersion", dispersion.coerceIn(0f, 1f))
            return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), base)
        }
    }

    private companion object {
        fun saturationFilter(saturation: Float): ColorMatrixColorFilter =
            ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 3f)) })

        val noiseShader by lazy {
            val random = kotlin.random.Random(0)
            val pixels = IntArray(32 * 32) {
                (random.nextInt(64) shl 24) or if (random.nextBoolean()) 0xffffff else 0
            }
            BitmapShader(Bitmap.createBitmap(pixels, 32, 32, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
}

/** Detect surfaces whose content lives outside the View display lists. */
internal fun containsCaptureSurface(view: View): Boolean {
    if (view.visibility != View.VISIBLE) return false
    if (view is SurfaceView || view is WebView) return true
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            if (containsCaptureSurface(view.getChildAt(index))) return true
        }
    }
    return false
}
