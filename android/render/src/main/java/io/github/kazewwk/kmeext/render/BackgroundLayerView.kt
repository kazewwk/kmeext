package io.github.kazewwk.kmeext.render

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import io.github.kazewwk.kmeext.render.bitmap.FitMode
import io.github.kazewwk.kmeext.render.bitmap.StackBlur
import java.util.concurrent.Future
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

/** A non-interactive scene shared by the host and preview. Drive page visibility from the engine. */
class BackgroundLayerView(context: Context, private val assets: RenderAssets) : VisualView(context) {
    private var tree: Layer? = null
    private val pictureListeners = linkedSetOf<() -> Unit>()
    private var darkeningLimits: WallpaperDarkening.Limits? = null
    private var darkeningList: ViewGroup? = null
    private var adaptiveParallax: ParallaxWallpaperView? = null
    private var sampledOpening: Rect? = null
    private var adaptiveMeasurementPending = false
    private val adaptiveMeasurement = Runnable {
        adaptiveMeasurementPending = false
        updateAdaptiveMask()
    }
    private var requestedVisible = false
    private var active = false
    private var instantShow = false
    private var released = false
    private var scrollProgress = 0f
    private var hostVolume: Float? = null
    private var mutedByHost = false
    private var budget = decideRenderBudget(RenderConditions(Build.VERSION.SDK_INT), RenderSettings())
    private val density = resources.displayMetrics.density
    private val gyro = GyroInput(context) { x, y ->
        if (tree?.updateGyro(x, y) == true) changed()
    }

    var revision = 0L
        private set
    private var recordedRevision = -1L
    private var node: RenderNode? = null
    private var wantsPreblur = false
    private var preblurPending = false
    private var preblurTask: Future<*>? = null
    private var preblurGeneration = 0
    private var preblurInvalidation = 0L
    private val preblur = Runnable { preparePreblur() }
    private val l1Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val l1Matrix = Matrix()
    private val l1Position = IntArray(2)
    private var l1Shader: BitmapShader? = null
    private var l1Width = 0
    private var l1Height = 0

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun drawForContrast(canvas: Canvas) {
        tree?.drawBackdrop(canvas, alpha, stable = true)
    }

    /** Keep a live wallpaper under the same display and measurement scrim as the base scene. */
    fun setAdaptiveParallax(wallpaper: ParallaxWallpaperView?) {
        if (adaptiveParallax === wallpaper) return
        adaptiveParallax = wallpaper
        tree?.setAdaptiveParallax(wallpaper)
    }

    /** The exposed wallpaper below the last row has its own sampling region. */
    fun setDarkeningList(list: ViewGroup?) {
        darkeningList = list
        refreshDarkeningOpening()
    }

    fun refreshDarkeningOpening() {
        if (darkeningLimits != null && exposedOpening() != sampledOpening) scheduleAdaptiveMeasurement()
    }

    private fun exposedOpening(): Rect? {
        val list = darkeningList?.takeIf { it.isLaidOut && it.isShown } ?: return null
        val origin = IntArray(2).also(::getLocationInWindow)
        val listAt = IntArray(2).also(list::getLocationInWindow)
        val end = (listAt[1] - origin[1] + list.height).coerceIn(0, height)
        val last = list.wallpaperTailRow() ?: return null
        val lastAt = IntArray(2).also(last::getLocationInWindow)
        val start = (lastAt[1] - origin[1] + last.height).coerceIn(0, end)
        val left = (listAt[0] - origin[0]).coerceIn(0, width)
        val right = (listAt[0] - origin[0] + list.width).coerceIn(left, width)
        return Rect(left, start, right, end).takeUnless(Rect::isEmpty)
    }

    private fun scheduleAdaptiveMeasurement() {
        if (darkeningLimits != null && !adaptiveMeasurementPending) {
            adaptiveMeasurementPending = true
            postOnAnimation(adaptiveMeasurement)
        }
    }

    private fun updateAdaptiveMask() {
        val limits = darkeningLimits ?: return
        if (width <= 0 || height <= 0 || !active || released) return
        val layer = tree ?: return
        val factor = 128f / minOf(width, height)
        val sampleWidth = (width * factor).roundToInt().coerceAtLeast(1)
        val sampleHeight = (height * factor).roundToInt().coerceAtLeast(1)
        val sample = Bitmap.createBitmap(sampleWidth, sampleHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(sample)
            val backing = (parent as? View)?.background as? ColorDrawable
            canvas.drawColor(layer.darkeningSurface(backing?.color))
            canvas.scale(sampleWidth.toFloat() / width, sampleHeight.toFloat() / height)
            if (limits == WallpaperDarkening.Limits.THEMED) layer.drawBeforeVeil(canvas)
            else layer.drawBackdrop(canvas, 1f, stable = true, forDarkening = true)
            val pixels = IntArray(sampleWidth * sampleHeight)
            sample.getPixels(pixels, 0, sampleWidth, 0, 0, sampleWidth, sampleHeight)
            val opening = exposedOpening()
            sampledOpening = opening
            val exposed = opening?.let { rect ->
                val sx = sampleWidth.toFloat() / width
                val sy = sampleHeight.toFloat() / height
                val x = (rect.left * sx).toInt().coerceIn(0, sampleWidth - 1)
                val y = (rect.top * sy).toInt().coerceIn(0, sampleHeight - 1)
                val w = (kotlin.math.ceil(rect.right * sx).toInt() - x).coerceIn(1, sampleWidth - x)
                val h = (kotlin.math.ceil(rect.bottom * sy).toInt() - y).coerceIn(1, sampleHeight - y)
                IntArray(w * h).also { sample.getPixels(it, 0, w, x, y, w, h) }
            } ?: IntArray(0)
            val required = WallpaperDarkening.requiredAlpha(pixels, exposed, limits, layer.wallpaperTint)
            // Leave one alpha step for rounding between the reduced sample and the full-size composite.
            val opacity = if (limits == WallpaperDarkening.Limits.ADJACENT_TO_DARK_SURFACE && required in 1..254) {
                required + 1
            } else required
            if (layer.setAdaptiveMask(opacity)) changed()
        } finally {
            sample.recycle()
        }
    }

    /** Runs on main after a decoded image has been posted to the scene. */
    fun onPictureReady(listener: () -> Unit): AutoCloseable {
        pictureListeners.add(listener)
        return AutoCloseable { pictureListeners.remove(listener) }
    }

    fun setBackgroundSpec(spec: BackgroundSpec, timing: LayerTiming = LayerTiming()) =
        setBackgroundLayer(BackgroundLayer(spec, timing))

    fun setBackgroundLayer(layer: BackgroundLayer) {
        check(!released)
        tree?.close()
        removeAllViews()
        removeCallbacks(adaptiveMeasurement)
        adaptiveMeasurementPending = false
        sampledOpening = null
        darkeningLimits = layer.adaptiveDarkening
        val next = Layer(layer, LayerLimit())
        tree = next
        addView(next, LayoutParams(-1, -1))
        next.setAdaptiveParallax(adaptiveParallax)
        next.updateScroll(scrollProgress)
        next.updateAudio()
        next.setActive(active)
        updateGyro()
        clearPreblur()
        changed()
    }

    fun applyBudget(value: RenderBudget) {
        budget = value
        tree?.updateBudget()
        updateGyro()
    }

    fun setScrollProgress(value: Float) {
        val next = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
        if (next == scrollProgress) return
        scrollProgress = next
        val updated = tree?.updateScroll(next) == true
        if (updated) changed()
        if (updated || adaptiveParallax != null) scheduleAdaptiveMeasurement()
    }

    fun onSwipe(direction: Int) { if (active) tree?.swipe(direction) }

    fun setVolume(value: Float) {
        hostVolume = value.coerceIn(0f, 1f)
        tree?.updateAudio()
    }

    fun setMutedByHost(value: Boolean) {
        mutedByHost = value
        tree?.updateAudio()
    }

    /**
     * [instant] shows the layers at full opacity at once. The engine uses it when this scene replaces another one
     * in the same window, where fading in from nothing would expose the host window behind both scenes.
     */
    fun onVisible(instant: Boolean = false) { requestedVisible = true; if (instant) instantShow = true; syncVisibility() }
    fun onHidden() { requestedVisible = false; instantShow = false; syncVisibility() }

    /** Allows the engine's media scheduler to relinquish paused decoders before the view is removed. */
    fun releaseVideoDecoders() { tree?.releaseVideos() }

    fun release() {
        pictureListeners.clear()
        if (released) return
        released = true
        syncVisibility()
        tree?.close()
        tree = null
        adaptiveParallax = null
        removeAllViews()
        clearPreblur()
        preblurListeners.clear()
        if (Build.VERSION.SDK_INT >= 31) discardGpuBackdrop()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        syncVisibility()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncVisibility()
        changed()
    }

    override fun onDetachedFromWindow() {
        setActive(false)
        tree?.stopMotions()
        releaseVideoDecoders()
        clearPreblur()
        if (Build.VERSION.SDK_INT >= 31) discardGpuBackdrop()
        super.onDetachedFromWindow()
    }

    private fun syncVisibility() = setActive(requestedVisible && isAttachedToWindow && isShown && windowVisibility == VISIBLE && !released)

    private fun setActive(value: Boolean) {
        if (active == value) return
        active = value
        tree?.setActive(value, value && instantShow)
        if (value) instantShow = false
        if (value) scheduleAdaptiveMeasurement() else {
            removeCallbacks(adaptiveMeasurement)
            adaptiveMeasurementPending = false
        }
        updateGyro()
    }

    private fun updateGyro() = gyro.setEnabled(active && budget.parallax && tree?.usesGyro() == true)

    private fun changed(static: Boolean = true) {
        revision++
        if (static && wantsPreblur && !released && isAttachedToWindow) {
            preblurInvalidation = SystemClock.uptimeMillis()
            if (!preblurPending) {
                preblurPending = true
                postDelayed(preblur, if (l1Shader == null) 32L else 100L)
            }
        }
    }

    /** Records only Kmeext-owned drawing. Videos and animated images deliberately sample their poster/first frame. */
    @RequiresApi(31)
    fun backdropNode(): RenderNode? {
        if (width <= 0 || height <= 0 || released) return null
        val renderNode = node ?: RenderNode("Kmeext background").also { node = it }
        if (!renderNode.hasDisplayList() || revision != recordedRevision ||
            renderNode.width != width || renderNode.height != height) {
            renderNode.setPosition(0, 0, width, height)
            val canvas = renderNode.beginRecording()
            try {
                tree?.drawBackdrop(canvas, 1f)
            } finally {
                renderNode.endRecording()
            }
            recordedRevision = revision
        }
        return renderNode
    }

    private val sharedBlurred = android.util.LruCache<BlurKey, SharedBlur>(3)
    private data class BlurKey(val radius: Float, val saturation: Float, val scale: Float, val fill: Int)
    internal class SharedBlur(val node: RenderNode, val scale: Float, val fill: Int) {
        var revision = -1L
        var width = 0
        var height = 0
    }

    @RequiresApi(31)
    internal fun acquireBlurredNode(material: MaterialSpec, density: Float, scale: Float): SharedBlur {
        val radius = material.blurDp.coerceIn(0f, 128f) * density * scale
        val saturation = material.saturation.coerceIn(0f, 3f)
        val key = BlurKey(radius, saturation, scale, material.captureFill)
        return sharedBlurred.get(key) ?: SharedBlur(RenderNode("Kmeext blurred wallpaper").apply {
            val filter = android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(
                android.graphics.ColorMatrix().apply { setSaturation(saturation) },
            ))
            setRenderEffect(if (radius > 0f) android.graphics.RenderEffect.createBlurEffect(
                radius, radius, filter, Shader.TileMode.CLAMP,
            ) else filter)
        }, scale, material.captureFill).also { sharedBlurred.put(key, it) }
    }

    @RequiresApi(31)
    internal fun recordBlurredNode(shared: SharedBlur): Boolean {
        val content = backdropNode() ?: return false
        val w = ceil(width * shared.scale).toInt()
        val h = ceil(height * shared.scale).toInt()
        if (shared.revision != revision || shared.width != w || shared.height != h || !shared.node.hasDisplayList()) {
            shared.node.setPosition(0, 0, w, h)
            val canvas = shared.node.beginRecording()
            try {
                canvas.drawColor(shared.fill)
                canvas.scale(shared.scale, shared.scale)
                canvas.drawRenderNode(content)
            } finally {
                shared.node.endRecording()
            }
            shared.revision = revision
            shared.width = w
            shared.height = h
        }
        return true
    }

    @RequiresApi(31)
    private fun discardGpuBackdrop() {
        node?.discardDisplayList()
        node = null
        for (shared in sharedBlurred.snapshot().values) shared.node.discardDisplayList()
        sharedBlurred.evictAll()
    }

    internal fun requestPreblur() {
        if (wantsPreblur) return
        wantsPreblur = true
        changed()
    }

    internal fun drawPreblur(canvas: Canvas, dest: RectF, targetX: Float, targetY: Float, scaleX: Float, scaleY: Float,
        alpha: Int, filter: android.graphics.ColorFilter?): Boolean {
        val shader = l1Shader ?: return false
        getLocationOnScreen(l1Position)
        l1Matrix.setScale(width.toFloat() / l1Width / scaleX, height.toFloat() / l1Height / scaleY)
        l1Matrix.postTranslate((l1Position[0] - targetX) / scaleX, (l1Position[1] - targetY) / scaleY)
        shader.setLocalMatrix(l1Matrix)
        l1Paint.shader = shader
        l1Paint.alpha = alpha
        l1Paint.colorFilter = filter
        canvas.drawRect(dest, l1Paint)
        return true
    }

    private fun clearPreblur() {
        removeCallbacks(preblur)
        preblurPending = false
        preblurGeneration++
        preblurTask?.cancel(false)
        l1Shader = null
        l1Paint.shader = null
    }

    private fun preparePreblur() {
        val remaining = 100L - (SystemClock.uptimeMillis() - preblurInvalidation)
        if (l1Shader != null && remaining > 0L) {
            postDelayed(preblur, remaining)
            return
        }
        preblurPending = false
        if (width <= 0 || height <= 0 || released) return
        val width = (width + 3) / 4
        val height = (height + 3) / 4
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(width.toFloat() / this.width, height.toFloat() / this.height)
        tree?.drawBackdrop(canvas, 1f, stable = true)
        val generation = ++preblurGeneration
        preblurTask?.cancel(false)
        preblurTask = RenderThreads.io.submit {
            StackBlur().blur(bitmap, (density * 3f).roundToInt().coerceIn(1, 16))
            RenderThreads.main.post {
                if (generation == preblurGeneration && !released) {
                    l1Shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    l1Width = width
                    l1Height = height
                    // The root must traverse again so L1 glass records with the finished bitmap.
                    rootView.invalidate()
                    for (subscriber in preblurListeners) subscriber.invalidateSelf()
                }
            }
        }
    }

    private val preblurListeners = LinkedHashSet<GlassDrawable>()
    internal fun watchPreblur(drawable: GlassDrawable) { preblurListeners.add(drawable) }
    internal fun unwatchPreblur(drawable: GlassDrawable) { preblurListeners.remove(drawable) }

    private class Picture(
        val bitmap: Bitmap, val sourceWidth: Float, val sourceHeight: Float, val tile: BitmapShader?,
        val solidColor: Int?,
    )

    private fun Bitmap.uniformOpaqueColor(): Int? {
        val first = getPixel(0, 0)
        if (Color.alpha(first) != 255) return null
        val row = IntArray(width)
        for (y in 0 until height) {
            getPixels(row, 0, width, 0, y, width, 1)
            if (row.any { it != first }) return null
        }
        return first
    }

    private class LayerLimit(var remaining: Int = 6)

    private inner class Layer(
        private val layer: BackgroundLayer,
        limit: LayerLimit,
        private val inGroup: Boolean = false,
    ) : VisualView(context), Choreographer.FrameCallback, Drawable.Callback {
        private val spec = layer.spec
        private val imagePlacement = resolvePlacement()
        private val group = if (spec is BackgroundSpec.Layers) buildList {
            for (child in spec.layers.take(6).sortedBy { it.z }) {
                if (limit.remaining == 0) break
                limit.remaining--
                if (child.visible) add(Layer(child.copy(
                    shortImageEdgeFadeDp = layer.shortImageEdgeFadeDp,
                    extendShortSolidImage = layer.extendShortSolidImage,
                ), limit, inGroup = true))
            }
        } else emptyList()
        private val foreground = layer.foreground || (spec as? BackgroundSpec.Image)?.particleScale != null
        private val imageDim = if (foreground) 0f else (spec as? BackgroundSpec.Image)?.dim?.coerceIn(0f, 1f) ?: 0f
        private val imageDimFilter = layer.imageColorCeiling?.let { LightingColorFilter(it, 0) }
            ?: if (inGroup && imageDim > 0f) {
                val channel = ((1f - imageDim) * 255).roundToInt()
                LightingColorFilter(Color.rgb(channel, channel, channel), 0)
            } else null
        val wallpaperTint = layer.wallpaperTint
        private fun veilColor(alpha: Int) =
            if (alpha == 0) Color.TRANSPARENT else (wallpaperTint and 0x00ffffff) or (alpha shl 24)

        fun darkeningSurface(backing: Int?) = if (layer.adaptiveDarkening == WallpaperDarkening.Limits.THEMED) {
            wallpaperTint
        } else backing ?: Color.BLACK

        private var maskColor = when {
            foreground -> Color.TRANSPARENT
            layer.adaptiveDarkening == WallpaperDarkening.Limits.THEMED -> veilColor(230)
            else -> veilColor((layer.wallpaperDim.coerceIn(0f, 1f) * 255).roundToInt())
        }
        private val maskView = if (!foreground && (maskColor != 0 || layer.adaptiveDarkening != null)) {
            View(context).apply { setBackgroundColor(maskColor) }
        } else null
        private val maskIndex = group.indexOfFirst { it.foreground }.takeIf { it >= 0 } ?: group.size
        private var parallax: ParallaxWallpaperView? = null
        private val motion = LayerMotion(this) {
            changed(false)
            if (alpha >= 1f) scheduleAdaptiveMeasurement()
        }
        private val containerTiming = if (spec is BackgroundSpec.Video) layer.timing.copy(enter = LayerEnter.NONE) else layer.timing
        private val particles = (spec as? BackgroundSpec.Image)?.let { image ->
            image.particleScale?.let { scale ->
                ParticleLayerView(context, ParticleSpec.kmeer(image.asset, scale), assets)
            }
        }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val dest = RectF()
        private val shortImageFade = layer.shortImageEdgeFadeDp * density
        private val erase = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        private val matrix = Matrix()
        private var shader: Shader? = null
        private val gradient = spec as? BackgroundSpec.Gradient
        private val hue = if (gradient?.animation?.mode == GradientMotion.HUE) hueFilters() else null
        private var animationPhase = 0f
        private var image: Picture? = null
        private var outgoing: Picture? = null
        private var crossfade = 1f
        private var fade: ValueAnimator? = null
        private var video: VideoLayer? = null
        private var animation: AnimatedLayer? = null
        private var playingAnimation = false
        private var elapsedMs = 0L
        private var lastFrame = 0L
        private var framePosted = false
        private var active = false
        private var closed = false
        private var slide = (spec as? BackgroundSpec.Slideshow)?.let {
            SlideshowState(it.items.size, it.advance, it.intervalMs, it.random)
        }
        private val interval = object : Runnable {
            override fun run() {
                if (!active || budget.stillFrames || spec !is BackgroundSpec.Slideshow) return
                if (slide?.interval(SystemClock.uptimeMillis()) == true) load(true)
                postDelayed(this, spec.intervalMs.coerceAtLeast(1))
            }
        }
        private var scroll = 0f
        private var gyroX = 0f
        private var gyroY = 0f
        private var generation = 0
        private var pending: Future<*>? = null

        init {
            for (child in group) addView(child, LayoutParams(-1, -1))
            maskView?.let { addView(it, maskIndex, LayoutParams(-1, -1)) }
            particles?.let {
                it.setTag(0x76656c0a, true) // Theme decoration layer
                addView(it, LayoutParams(-1, -1))
                it.applyBudget(budget)
                it.onHidden()
            }
            visibility = INVISIBLE
        }

        fun setAdaptiveParallax(wallpaper: ParallaxWallpaperView?) {
            if (parallax === wallpaper) return
            parallax?.let {
                it.onArtworkLoaded = null
                removeView(it)
            }
            parallax = wallpaper
            wallpaper?.let {
                (it.parent as? ViewGroup)?.removeView(it)
                addView(it, maskIndex, LayoutParams(-1, -1))
                it.onArtworkLoaded = {
                    changed()
                    scheduleAdaptiveMeasurement()
                }
            }
            if (!closed) {
                changed()
                scheduleAdaptiveMeasurement()
            }
        }

        fun setAdaptiveMask(alpha: Int): Boolean {
            val color = veilColor(alpha)
            if (layer.adaptiveDarkening == null || maskColor == color || maskView == null) return false
            maskColor = color
            maskView.setBackgroundColor(color)
            return true
        }

        fun setActive(value: Boolean, instant: Boolean = false) {
            if (closed || active == value) return
            active = value
            if (value) {
                motion.show(containerTiming, instant)
                particles?.onVisible()
                if (!budget.stillFrames) {
                    if (slide?.open(SystemClock.uptimeMillis()) == true) load(true)
                    if (spec is BackgroundSpec.Slideshow && spec.advance == SlideAdvance.INTERVAL) {
                        postDelayed(interval, spec.intervalMs.coerceAtLeast(1))
                    }
                }
            } else {
                removeCallbacks(interval)
                motion.hide(containerTiming)
                particles?.onHidden()
                fade?.end()
            }
            syncPlayback()
            for (child in group) child.setActive(value, instant)
            changed()
        }

        fun stopMotions() {
            motion.stop()
            for (child in group) child.stopMotions()
        }

        fun updateBudget() {
            particles?.applyBudget(budget)
            syncPlayback()
            for (child in group) child.updateBudget()
        }

        private fun syncPlayback() {
            video?.setRunning(active && budget.video)
            playingAnimation = active && budget.animated
            animation?.setRunning(playingAnimation)
            if (active && budget.fps > 0 && (gradient?.animation != null || (playingAnimation && animation != null))) {
                scheduleFrame()
            } else if (framePosted) {
                Choreographer.getInstance().removeFrameCallback(this)
                framePosted = false
                lastFrame = 0L
            }
        }

        private fun scheduleFrame() {
            if (framePosted) return
            framePosted = true
            Choreographer.getInstance().postFrameCallback(this)
        }

        override fun doFrame(frameTimeNanos: Long) {
            framePosted = false
            if (!active || budget.fps <= 0) return
            val animationFps = (spec as? BackgroundSpec.Animated)?.fps ?: budget.fps
            val fps = minOf(budget.fps, animationFps.coerceAtLeast(1)).coerceAtLeast(1)
            val period = 1_000_000_000L / fps
            val delta = frameTimeNanos - lastFrame
            if (lastFrame == 0L || delta >= period - 500_000L) {
                elapsedMs += if (lastFrame == 0L) 0 else delta / 1_000_000L
                lastFrame = frameTimeNanos
                gradient?.animation?.let {
                    val duration = it.periodMs.coerceAtLeast(1)
                    animationPhase = (elapsedMs % duration).toFloat() / duration
                    changed(false)
                }
                invalidate()
            }
            if (gradient?.animation != null || (playingAnimation && animation != null)) scheduleFrame()
        }

        fun usesGyro(): Boolean = (spec as? BackgroundSpec.Image)?.parallax?.let { it > 0f } == true || group.any { it.usesGyro() }

        fun updateGyro(x: Float, y: Float): Boolean {
            gyroX = x
            gyroY = y
            var moved = spec is BackgroundSpec.Image && spec.parallax > 0f
            if (moved) invalidate()
            for (child in group) moved = child.updateGyro(x, y) || moved
            return moved
        }

        fun updateScroll(value: Float): Boolean {
            scroll = value
            var moved = imagePlacement.scale == ScaleMode.SCROLL && imagePlacement.follow
            if (moved) {
                video?.setScrollProgress(value)
                invalidate()
            }
            for (child in group) moved = child.updateScroll(value) || moved
            return moved
        }

        fun updateAudio() {
            video?.let {
                it.volume = hostVolume ?: (spec as BackgroundSpec.Video).volume
                it.mutedByHost = mutedByHost
            }
            for (child in group) child.updateAudio()
        }

        fun releaseVideos() {
            video?.releasePlayer()
            for (child in group) child.releaseVideos()
        }

        fun swipe(direction: Int) {
            if (slide?.swipe(direction) == true) load(true)
            for (child in group) child.swipe(direction)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            shader = gradient?.let { gradient(it, w.toFloat(), h.toFloat()) }
            load(false)
            changed()
            scheduleAdaptiveMeasurement()
        }

        private fun load(animateSlide: Boolean) {
            if (width <= 0 || height <= 0 || closed || particles != null) return
            val asset = when (spec) {
                is BackgroundSpec.Image -> spec.asset
                is BackgroundSpec.Animated -> spec.asset
                is BackgroundSpec.Video -> spec.poster
                is BackgroundSpec.Slideshow -> spec.items.getOrNull(slide?.index ?: 0)
                else -> return
            }
            val placement = imagePlacement
            val w = width
            val h = height
            val decodeMotion = !budget.stillFrames
            val generationAtLoad = ++generation
            pending?.cancel(false)
            pending = RenderThreads.io.submit {
                var picture: Picture? = null
                var animated: AnimatedLayer? = null
                var videoPaths = emptyList<String>()
                try {
                    if (decodeMotion && spec is BackgroundSpec.Video) videoPaths = assets.paths(spec.asset)
                    if (asset != null) {
                        val mode = decodeMode(placement.scale)
                        val imageSpec = spec as? BackgroundSpec.Image
                        val blur = (imageSpec?.blurDp ?: 0f).coerceIn(0f, 128f) * density
                        val blurMode = imageSpec?.blurMode ?: BlurMode.DISPLAY
                        picture = assets.firstUsable(asset) { path ->
                            val bitmap = assets.bitmap(path, w, h, mode, blur, blurMode) ?: return@firstUsable null
                            val size = assets.loader.bounds(path) ?: DecodeMath.pack(bitmap.width, bitmap.height)
                            val tile = if (placement.scale == ScaleMode.TILE) {
                                BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                            } else null
                            if (decodeMotion && spec is BackgroundSpec.Animated) animated = AnimatedLayer.open(assets, path, w, h, mode, this)
                            val solidColor = if (layer.extendShortSolidImage && !foreground && imageSpec != null && tile == null) {
                                bitmap.uniformOpaqueColor()
                            } else null
                            Picture(bitmap, DecodeMath.width(size).toFloat(), DecodeMath.height(size).toFloat(), tile, solidColor)
                        }
                    }
                } catch (e: Exception) {
                    RenderLog.w("Background asset unavailable", e)
                }
                RenderThreads.main.post {
                    if (closed || generation != generationAtLoad) return@post
                    if (picture != null || !animateSlide) setPicture(picture, animateSlide)
                    animation?.setRunning(false)
                    animation = animated
                    if (spec is BackgroundSpec.Video && video == null && videoPaths.isNotEmpty()) {
                        video = VideoLayer(context, assets.source, spec, videoPaths, layer.timing).also {
                            addView(it, 0)
                            it.setScrollProgress(scroll)
                        }
                        updateAudio()
                    }
                    syncPlayback()
                    invalidate()
                    changed()
                    updateAdaptiveMask()
                    if (picture != null) pictureListeners.toList().forEach { it() }
                }
            }
        }

        private fun setPicture(next: Picture?, animateSlide: Boolean) {
            fade?.cancel()
            outgoing = if (animateSlide) image else null
            image = next
            val duration = (spec as? BackgroundSpec.Slideshow)?.crossfadeMs ?: 0L
            if (outgoing == null || duration <= 0 || !active) {
                outgoing = null
                crossfade = 1f
                return
            }
            crossfade = 0f
            fade = ValueAnimator.ofFloat(0f, 1f).apply {
                this.duration = duration
                addUpdateListener {
                    crossfade = it.animatedFraction
                    if (crossfade == 1f) outgoing = null
                    invalidate()
                    changed(crossfade == 1f)
                    if (crossfade == 1f) scheduleAdaptiveMeasurement()
                }
                start()
            }
        }

        private fun resolvePlacement() = when (spec) {
            is BackgroundSpec.Image -> spec.placement
            is BackgroundSpec.Animated -> spec.placement
            is BackgroundSpec.Video -> spec.placement
            is BackgroundSpec.Slideshow -> spec.placement
            else -> Placement()
        }

        private var samplingVeil = false

        fun drawBeforeVeil(canvas: Canvas) {
            samplingVeil = true
            try {
                draw(canvas)
            } finally {
                samplingVeil = false
            }
        }

        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            if (samplingVeil && (child === maskView || child === particles || child is Layer && child.foreground)) {
                return false
            }
            return super.drawChild(canvas, child, drawingTime)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawOwn(canvas, 1f, false)
        }

        fun drawBackdrop(canvas: Canvas, parentAlpha: Float, stable: Boolean = false, forDarkening: Boolean = false) {
            if (stable && !active || !stable && (visibility != VISIBLE || alpha <= 0f)) return
            if (forDarkening && foreground) return
            val saved = canvas.save()
            if (stable) {
                canvas.translate(left.toFloat(), top.toFloat())
            } else {
                canvas.translate(left + translationX, top + translationY)
                canvas.scale(scaleX, scaleY, pivotX, pivotY)
            }
            canvas.clipRect(0, 0, width, height)
            val opacity = if (stable) parentAlpha else parentAlpha * alpha
            drawOwn(canvas, opacity, true)
            for (index in group.indices) {
                if (index == maskIndex) drawWallpaperSurface(canvas, opacity, forDarkening)
                group[index].drawBackdrop(canvas, opacity, stable, forDarkening)
            }
            if (maskIndex == group.size) drawWallpaperSurface(canvas, opacity, forDarkening)
            canvas.restoreToCount(saved)
        }

        private fun drawWallpaperSurface(canvas: Canvas, opacity: Float, forDarkening: Boolean) {
            parallax?.takeIf { it.visibility == VISIBLE && it.alpha > 0f }?.let {
                val alpha = (255 * opacity * it.alpha).roundToInt().coerceIn(0, 255)
                if (alpha == 255) {
                    it.draw(canvas)
                } else if (alpha > 0) {
                    val saved = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), alpha)
                    it.draw(canvas)
                    canvas.restoreToCount(saved)
                }
            }
            if (!forDarkening && maskColor != 0) drawColor(canvas, maskColor, opacity)
        }

        private fun drawOwn(canvas: Canvas, opacity: Float, backdrop: Boolean) {
            when (val content = spec) {
                is BackgroundSpec.Color -> drawColor(canvas, content.color, opacity)
                is BackgroundSpec.Gradient -> drawGradient(canvas, content, opacity)
                is BackgroundSpec.Image, is BackgroundSpec.Slideshow, is BackgroundSpec.Video, is BackgroundSpec.Animated -> {
                    val animated = if (!backdrop && playingAnimation) animation else null
                    if (animated != null) {
                        ImagePlacement.bounds(dest, animated.width.toFloat(), animated.height.toFloat(), width.toFloat(), height.toFloat(), imagePlacement, scroll)
                        animated.draw(canvas, dest, elapsedMs)
                    } else {
                        outgoing?.let { drawPicture(canvas, it, opacity) }
                        image?.let { drawPicture(canvas, it, opacity * crossfade) }
                    }
                    if (!inGroup && imageDim > 0f) {
                        drawColor(canvas, (imageDim * 255).roundToInt() shl 24, opacity)
                    }
                }
                else -> Unit
            }
        }

        private fun drawColor(canvas: Canvas, color: Int, opacity: Float) {
            paint.shader = null
            paint.color = color
            paint.alpha = ((color ushr 24) * opacity).roundToInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }

        private fun drawGradient(canvas: Canvas, content: BackgroundSpec.Gradient, opacity: Float) {
            val current = shader
            if (current == null) {
                drawColor(canvas, content.stops.firstOrNull()?.color ?: 0, opacity)
                return
            }
            val phase = animationPhase
            val wave = sin(2 * Math.PI * phase).toFloat()
            when (content.animation?.mode) {
                GradientMotion.HUE -> paint.colorFilter = hue?.get((phase * 120).toInt().coerceIn(0, 119))
                GradientMotion.SHIFT -> {
                    if (content.kind == GradientKind.SWEEP) matrix.setRotate(phase * 360f, width / 2f, height / 2f)
                    else matrix.setTranslate(width * .2f * wave, height * .1f * wave)
                    current.setLocalMatrix(matrix)
                }
                GradientMotion.BREATHE -> {
                    val scale = 1f + .14f * wave
                    matrix.setScale(scale, scale, width / 2f, height / 2f)
                    current.setLocalMatrix(matrix)
                }
                null -> Unit
            }
            paint.shader = current
            paint.alpha = (opacity * 255).roundToInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null
            paint.colorFilter = null
        }

        private fun drawPicture(canvas: Canvas, picture: Picture, alpha: Float) {
            val parallax = (spec as? BackgroundSpec.Image)?.parallax?.coerceIn(0f, .15f) ?: 0f
            val range = minOf(width, height) * parallax
            ImagePlacement.bounds(dest, picture.sourceWidth, picture.sourceHeight, width.toFloat(), height.toFloat(),
                imagePlacement, scroll, gyroX * range, gyroY * range, range)
            paint.alpha = (alpha * 255).roundToInt()
            paint.colorFilter = imageDimFilter
            val tile = picture.tile
            if (tile != null) {
                ImagePlacement.matrix(matrix, dest, picture.bitmap.width, picture.bitmap.height)
                tile.setLocalMatrix(matrix)
                paint.shader = tile
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.shader = null
            } else {
                drawStillBitmap(canvas, picture)
            }
            paint.colorFilter = null
        }

        private fun drawStillBitmap(canvas: Canvas, picture: Picture) {
            val bitmap = picture.bitmap
            val top = dest.top > .5f
            val bottom = dest.bottom < height - .5f
            if (foreground || spec !is BackgroundSpec.Image || !top && !bottom) {
                canvas.drawBitmap(bitmap, null, dest, paint)
                return
            }
            // A flat opaque picture can extend into the exposed area before the same window dim.
            picture.solidColor?.let { color ->
                val alpha = paint.alpha
                paint.color = color
                paint.alpha = alpha
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                return
            }

            // Fade the exposed edge into the underlay before the full-window dim is applied.
            val fadeSize = minOf(shortImageFade, dest.height() / 2f)
            if (fadeSize <= 0f) {
                canvas.drawBitmap(bitmap, null, dest, paint)
                return
            }
            val saved = canvas.saveLayer(dest, null)
            canvas.drawBitmap(bitmap, null, dest, paint)
            if (top) {
                erase.shader = LinearGradient(0f, dest.top, 0f, dest.top + fadeSize,
                    Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
                canvas.drawRect(dest.left, dest.top, dest.right, dest.top + fadeSize, erase)
            }
            if (bottom) {
                erase.shader = LinearGradient(0f, dest.bottom - fadeSize, 0f, dest.bottom,
                    Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(dest.left, dest.bottom - fadeSize, dest.right, dest.bottom, erase)
            }
            canvas.restoreToCount(saved)
        }

        // AnimatedImageDrawable also schedules its native updates; only the capped frame loop invalidates this View.
        override fun invalidateDrawable(who: Drawable) = Unit
        override fun scheduleDrawable(who: Drawable, what: Runnable, whenMs: Long) { RenderThreads.main.postAtTime(what, who, whenMs) }
        override fun unscheduleDrawable(who: Drawable, what: Runnable) { RenderThreads.main.removeCallbacks(what, who) }

        fun close() {
            setActive(false)
            stopMotions()
            closed = true
            setAdaptiveParallax(null)
            pending?.cancel(false)
            particles?.release()
            animation?.setRunning(false)
            video?.releasePlayer()
            for (child in group) child.close()
        }
    }
}

internal fun decodeMode(mode: ScaleMode): FitMode = when (mode) {
    ScaleMode.FIT, ScaleMode.INSIDE -> FitMode.FIT
    ScaleMode.TILE, ScaleMode.NONE -> FitMode.NATIVE
    ScaleMode.SCROLL -> FitMode.WIDTH
    else -> FitMode.FILL
}

/** Return the terminal visible child only when the list exposes room below it. */
fun ViewGroup.wallpaperTailRow(): View? {
    if (!isLaidOut || !isShown || canScrollVertically(1)) return null
    var lowest: View? = null
    var bottom = Int.MIN_VALUE
    for (index in 0 until childCount) {
        val child = getChildAt(index)
        if (child.visibility != View.VISIBLE || child.height == 0 || child.alpha == 0f) continue
        val childBottom = child.bottom + child.translationY.roundToInt() - scrollY
        if (childBottom > bottom) {
            lowest = child
            bottom = childBottom
        }
    }
    return lowest?.takeIf { bottom in 1 until height }
}
