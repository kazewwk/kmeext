package io.github.kazewwk.kmeext.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.Shader
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import kotlin.math.roundToInt

data class DecorationSpec(
    val asset: AssetRef,
    val anchor: Alignment = Alignment.TOP,
    val widthDp: Float? = null,
    val heightDp: Float? = null,
    val insetDp: Insets = Insets(),
    val placement: Placement = Placement(),
    val fadeOnScroll: Boolean = false,
    val timing: LayerTiming = LayerTiming(),
    val fillBounds: Boolean = false,
    val imageDim: Float = 0f,
    val imageOpacity: Float = 1f,
    val ninePatch: Boolean = false,
    val colorMultiplier: Int? = null,
    val preserveColoredDetails: Boolean = false,
)

/** The engine places this View behind or in front of its content according to the decoration slot. */
class DecorationLayerView(
    context: Context,
    private val assets: RenderAssets,
    private val onPictureReady: () -> Unit = {},
) : VisualView(context) {
    private var layers = emptyList<Decoration>()
    private var visibleByHost = true
    private var progress = 0f
    private var active = false
    private var released = false
    private var resumeInstantly = false
    private var retiring = emptyList<Decoration>()
    private val retire = Runnable { dropRetiring() }
    private val density = resources.displayMetrics.density

    /**
     * A layer whose spec is unchanged keeps its decoded art. While these decorations are on screen, new layers replace
     * the old ones without the entrance animation, and the old ones keep drawing underneath until every new layer has
     * decoded its art or [RETIRE_MS] has passed. Replaced at once, a repositioned header or home card left the page
     * without its art for frames and then played its entrance again.
     */
    fun setDecorations(specs: List<DecorationSpec>) {
        check(!released)
        val replacing = active && (layers.isNotEmpty() || retiring.isNotEmpty())
        val leaving = layers.toMutableList()
        val created = mutableListOf<Decoration>()
        layers = specs.take(8).map { spec ->
            leaving.firstOrNull { it.spec == spec }?.also { leaving.remove(it) } ?: Decoration(spec).also { created += it }
        }
        for (layer in created) {
            addView(layer, LayoutParams(-1, -1))
            if (active) layer.motion.show(layer.spec.timing, instant = replacing)
        }
        layers.forEach(::bringChildToFront)
        // A leaving layer still decoding draws nothing, so only those with art stay behind the new ones.
        val (drawn, blank) = leaving.partition { it.ready }
        blank.forEach(::removeLayer)
        if (replacing && created.isNotEmpty() && (drawn.isNotEmpty() || retiring.isNotEmpty())) {
            retiring = retiring + drawn
            removeCallbacks(retire)
            postDelayed(retire, RETIRE_MS)
        } else {
            drawn.forEach(::removeLayer)
            dropRetiring()
        }
    }

    private fun removeLayer(layer: Decoration) {
        layer.close()
        removeView(layer)
    }

    private fun dropRetiring() {
        removeCallbacks(retire)
        retiring.forEach(::removeLayer)
        retiring = emptyList()
    }

    private fun pictureArrived() {
        if (retiring.isNotEmpty() && layers.all { it.ready }) dropRetiring()
        onPictureReady()
    }

    fun setScrollProgress(value: Float) {
        progress = value.coerceIn(0f, 1f)
        for (layer in layers) if (layer.spec.fadeOnScroll) layer.invalidate()
    }

    /**
     * Keeps these decorations, hidden, while another page of the same window shows; the window hands them back with
     * [unpark] when that page returns. They then show at once: a new layer decodes its art first and was blank for
     * frames, and a plain re-show fades in.
     */
    fun park() {
        resumeInstantly = true
        visibility = GONE
    }

    fun unpark() { visibility = VISIBLE }

    fun onVisible() { visibleByHost = true; syncVisibility() }
    fun onHidden() { visibleByHost = false; syncVisibility() }
    fun release() {
        released = true
        dropRetiring()
        layers.forEach { it.close() }
        layers = emptyList()
        removeAllViews()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); syncVisibility() }
    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); syncVisibility() }
    override fun onDetachedFromWindow() {
        active = false
        for (layer in layers) layer.motion.stop()
        super.onDetachedFromWindow()
    }

    private fun syncVisibility() {
        val next = visibleByHost && isAttachedToWindow && isShown && windowVisibility == VISIBLE && !released
        if (next == active) return
        active = next
        if (!next) dropRetiring()
        for (layer in layers) {
            if (next) layer.motion.show(layer.spec.timing, instant = resumeInstantly) else layer.motion.hide(layer.spec.timing)
        }
        if (next) resumeInstantly = false
    }

    private data class Picture(
        val bitmap: Bitmap,
        val patch: Drawable?,
        val sourceWidth: Float,
        val sourceHeight: Float,
        val boxWidth: Float,
        val boxHeight: Float,
    )

    private inner class Decoration(val spec: DecorationSpec) : VisualView(context) {
        val motion = LayerMotion(this)
        private val tint = spec.colorMultiplier?.takeIf { spec.preserveColoredDetails }?.let { surface ->
            { source: Bitmap -> tintNeutralDecoration(source, surface) }
        }
        private val multiplier = spec.colorMultiplier.takeUnless { tint != null }
        private val filter = if (spec.imageDim > 0f || multiplier != null) {
            val light = 1f - spec.imageDim.coerceIn(0f, 1f)
            val color = multiplier ?: Color.WHITE
            LightingColorFilter(Color.rgb((Color.red(color) * light).roundToInt(),
                (Color.green(color) * light).roundToInt(), (Color.blue(color) * light).roundToInt()), 0)
        } else null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = filter }
        private val dest = RectF()
        private val region = RectF()
        private val inset = spec.insetDp.px(density)
        private val matrix = Matrix()
        private var bitmap: Bitmap? = null
        private var patch: Drawable? = null
        private var shader: BitmapShader? = null
        private var generation = 0
        private var pending: java.util.concurrent.Future<*>? = null
        var ready = false
            private set

        init { visibility = INVISIBLE }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            val availableWidth = (w - inset.left - inset.right).coerceAtLeast(0)
            val availableHeight = (h - inset.top - inset.bottom).coerceAtLeast(0)
            if (availableWidth == 0 || availableHeight == 0) return
            val token = ++generation
            pending?.cancel(false)
            pending = RenderThreads.io.submit {
                val (image, ninePatch, sourceWidth, sourceHeight, boxWidth, boxHeight) = assets.firstUsable(spec.asset) { path ->
                    val size = assets.loader.bounds(path) ?: return@firstUsable null
                    val sourceWidth = DecodeMath.width(size).toFloat()
                    val sourceHeight = DecodeMath.height(size).toFloat()
                    val ratio = sourceWidth / sourceHeight
                    val boxWidth = spec.widthDp?.let { it * density } ?: if (spec.ninePatch) {
                        availableWidth.toFloat()
                    } else spec.heightDp?.let { it * density * ratio } ?: availableWidth.toFloat()
                    val boxHeight = spec.heightDp?.let { it * density }
                        ?: if (spec.fillBounds) availableHeight.toFloat() else boxWidth / ratio
                    val raw = if (spec.ninePatch || spec.fillBounds && path.endsWith(".9.png", ignoreCase = true)) assets.patch(path) else null
                    val recolor: ((Bitmap, NinePatchGuides) -> Bitmap)? = tint?.let { transform ->
                        { source, _ -> transform(source) }
                    }
                    val patch = raw?.let {
                        if (spec.fillBounds) NinePatchFactory.createKmeer(it, recolor = recolor)
                        else NinePatchFactory.create(it, autoNinePatch = true, recolor = recolor)
                    }
                    val image = raw?.takeIf { patch != null } ?: assets.bitmap(path, boxWidth.roundToInt(), boxHeight.roundToInt(),
                        decodeMode(spec.placement.scale), 0f) ?: return@firstUsable null
                    Picture(if (patch == null) tint?.invoke(image) ?: image else image, patch, sourceWidth, sourceHeight, boxWidth, boxHeight)
                } ?: return@submit
                RenderThreads.main.post {
                    if (token != generation) return@post
                    bitmap = image
                    patch = ninePatch?.apply { colorFilter = filter }
                    val x = inset.left + (availableWidth - boxWidth) * spec.anchor.x
                    val y = inset.top + (availableHeight - boxHeight) * spec.anchor.y
                    region.set(x, y, x + boxWidth, y + boxHeight)
                    ImagePlacement.bounds(dest, sourceWidth, sourceHeight, boxWidth, boxHeight, spec.placement)
                    dest.offset(x, y)
                    ninePatch?.setBounds(region.left.roundToInt(), region.top.roundToInt(),
                        region.right.roundToInt(), region.bottom.roundToInt())
                    shader = if (spec.placement.scale == ScaleMode.TILE) {
                        BitmapShader(image, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
                            ImagePlacement.matrix(matrix, dest, image.width, image.height)
                            it.setLocalMatrix(matrix)
                        }
                    } else null
                    ready = true
                    invalidate()
                    pictureArrived()
                }
            }
        }

        override fun onDraw(canvas: Canvas) {
            val image = bitmap ?: return
            val scrollAlpha = if (spec.fadeOnScroll) 1f - progress else 1f
            paint.alpha = (spec.imageOpacity * scrollAlpha * 255).roundToInt()
            val save = canvas.save()
            canvas.clipRect(region)
            paint.shader = shader
            val artwork = patch
            if (artwork != null) {
                artwork.alpha = paint.alpha
                artwork.draw(canvas)
            } else if (shader == null) canvas.drawBitmap(image, null, dest, paint)
            else canvas.drawRect(region, paint)
            canvas.restoreToCount(save)
        }

        fun close() { generation++; pending?.cancel(false); motion.stop(); bitmap = null; shader = null; patch = null }
    }
}


private const val RETIRE_MS = 700L

/** Tone the neutral plate while retaining colored ink, edge antialiasing and the source alpha. */
private fun tintNeutralDecoration(source: Bitmap, surface: Int): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val tr = Color.red(surface)
    val tg = Color.green(surface)
    val tb = Color.blue(surface)
    for (index in pixels.indices) {
        val pixel = pixels[index]
        val a = Color.alpha(pixel)
        if (a == 0) continue
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        val chroma = maxOf(r, g, b) - minOf(r, g, b)
        if (chroma >= 16) continue
        val neutral = 16 - chroma
        fun channel(original: Int, tint: Int) =
            original - (original * (255 - tint) * neutral + 2040) / 4080
        pixels[index] = Color.argb(a, channel(r, tr), channel(g, tg), channel(b, tb))
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).apply {
        density = source.density
    }
}
