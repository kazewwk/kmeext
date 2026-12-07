package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.ImageView
import java.lang.ref.WeakReference
import io.github.kazewwk.kmeext.render.asset.AssetRef
import java.util.WeakHashMap

enum class AvatarShape { CIRCLE, SQUIRCLE, ROUNDED, SQUARE }

data class AvatarSpec(
    val shape: AvatarShape = AvatarShape.CIRCLE,
    val radiusDp: Float = 12f,
    val borderWidthDp: Float = 0f,
    val borderColor: Int = 0xffffffff.toInt(),
    val frame: AssetRef? = null,
    val frameInsetDp: Float = 0f,
)

class AvatarStyler(private val assets: RenderAssets) {
    private data class Binding(val original: ViewOutlineProvider?, val clipped: Boolean, val overlay: AvatarOverlay)
    private val bindings = WeakHashMap<View, Binding>()

    fun apply(view: View, spec: AvatarSpec) = apply(view, spec, null)

    fun applyFrameAroundContent(view: View, spec: AvatarSpec, acceptsFrame: (Bitmap) -> Boolean) =
        apply(view, spec, acceptsFrame)

    private fun apply(view: View, spec: AvatarSpec, acceptsFrame: ((Bitmap) -> Boolean)?) {
        restore(view)
        val density = view.resources.displayMetrics.density
        val frame = spec.frame?.let { assets.bitmap(it, view.width, view.height) }
            ?.takeIf { acceptsFrame?.invoke(it) != false }
        val overlay = AvatarOverlay(view, spec, density, frame, acceptsFrame != null)
        bindings[view] = Binding(view.outlineProvider, view.clipToOutline, overlay)
        view.outlineProvider = object : ViewOutlineProvider() {
            private val path = Path()
            override fun getOutline(view: View, outline: Outline) {
                val w = view.width
                val h = view.height
                val radius = avatarRadius(spec, density, w.toFloat(), h.toFloat())
                when (spec.shape) {
                    AvatarShape.CIRCLE -> {
                        val size = minOf(w, h)
                        val left = (w - size) / 2
                        val top = (h - size) / 2
                        outline.setRoundRect(left, top, left + size, top + size, size / 2f)
                    }
                    AvatarShape.SQUIRCLE -> if (Build.VERSION.SDK_INT >= 33) {
                        squircle(path, 0f, 0f, w.toFloat(), h.toFloat())
                        outline.setPath(path)
                    } else outline.setRoundRect(0, 0, w, h, radius)
                    else -> outline.setRoundRect(0, 0, w, h, radius)
                }
            }
        }
        view.clipToOutline = true
        overlay.attach()
        view.invalidateOutline()
    }

    fun restore(view: View) {
        val binding = bindings.remove(view) ?: return
        binding.overlay.detach()
        view.outlineProvider = binding.original
        view.clipToOutline = binding.clipped
        view.invalidateOutline()
    }

    private class AvatarOverlay(
        view: View,
        private val spec: AvatarSpec,
        private val density: Float,
        private val frame: Bitmap?,
        private val protectPortrait: Boolean,
    ) : Drawable(), View.OnLayoutChangeListener, View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        private val target = WeakReference(view)
        private var overlayHost: WeakReference<View>? = null
        private var observer: ViewTreeObserver? = null
        private val transform = Matrix()
        private var targetX = 0
        private var targetY = 0
        private var targetAlpha = 0f
        private var opacity = 255

        fun attach() {
            val view = target.get() ?: return
            view.addOnLayoutChangeListener(this)
            view.addOnAttachStateChangeListener(this)
            if (view.isAttachedToWindow) onViewAttachedToWindow(view)
        }

        fun detach() {
            target.get()?.let {
                it.removeOnLayoutChangeListener(this)
                it.removeOnAttachStateChangeListener(this)
            }
            removeOverlay()
        }

        override fun onViewAttachedToWindow(v: View) {
            val host = v.parent as? View ?: v
            overlayHost = WeakReference(host)
            host.overlay.add(this)
            observer = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
            update(v, host)
        }

        override fun onViewDetachedFromWindow(v: View) = removeOverlay()

        private fun removeOverlay() {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            overlayHost?.get()?.overlay?.remove(this)
            overlayHost = null
        }

        private fun update(view: View, host: View) {
            val x = if (host === view) 0 else view.left
            val y = if (host === view) 0 else view.top
            val alpha = if (view.visibility != View.VISIBLE) 0f else if (host === view) 1f else view.alpha
            if (bounds.width() != view.width || bounds.height() != view.height) {
                setBounds(0, 0, view.width, view.height)
            }
            val matrix = view.matrix
            if (x == targetX && y == targetY && alpha == targetAlpha && (host === view || transform == matrix)) return
            targetX = x
            targetY = y
            targetAlpha = alpha
            if (host === view) transform.reset() else transform.set(matrix)
            // The overlay is outside the avatar's clipped RenderNode.
            host.invalidate()
        }

        override fun onPreDraw(): Boolean {
            val view = target.get()
            val host = overlayHost?.get()
            if (view != null && host != null) update(view, host)
            return true
        }

        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (spec.borderWidthDp * density).coerceAtLeast(0f)
            color = spec.borderColor
        }
        private val bitmapShader = frame?.let {
            // Request mipmaps for minification and linear filtering for the frame's transformed edges.
            it.setHasMipMap(true)
            BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                if (Build.VERSION.SDK_INT >= 33) setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            }
        }
        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = bitmapShader
        }
        private val frameMatrix = Matrix()
        private val path = Path()
        private val frameBounds = RectF()
        private val area = RectF()
        private val portrait = Path()

        override fun onBoundsChange(bounds: Rect) {
            area.set(bounds)
            val image = target.get() as? ImageView
            if (protectPortrait && image != null) {
                area.set(bounds.left + image.paddingLeft.toFloat(), bounds.top + image.paddingTop.toFloat(),
                    bounds.right - image.paddingRight.toFloat(), bounds.bottom - image.paddingBottom.toFloat())
            }
            if (spec.shape == AvatarShape.CIRCLE) {
                val radius = minOf(area.width(), area.height()) / 2f
                area.set(area.centerX() - radius, area.centerY() - radius, area.centerX() + radius, area.centerY() + radius)
            }
            frameBounds.set(area)
            val inset = spec.frameInsetDp * density
            frameBounds.inset(inset, inset)
            if (frame != null && !frameBounds.isEmpty) {
                if (protectPortrait) {
                    val scale = minOf(frameBounds.width() / frame.width, frameBounds.height() / frame.height)
                    frameBounds.inset((frameBounds.width() - frame.width * scale) / 2f,
                        (frameBounds.height() - frame.height * scale) / 2f)
                    portrait.rewind()
                    portrait.addCircle(area.centerX(), area.centerY(), minOf(area.width(), area.height()) * .42f,
                        Path.Direction.CW)
                }
                ImagePlacement.matrix(frameMatrix, frameBounds, frame.width, frame.height)
                bitmapShader?.setLocalMatrix(frameMatrix)
            }
            val half = stroke.strokeWidth / 2f
            area.inset(half, half)
            if (spec.shape == AvatarShape.SQUIRCLE && Build.VERSION.SDK_INT >= 33) squircle(path, area.left, area.top, area.right, area.bottom)
        }

        override fun draw(canvas: Canvas) {
            if (targetAlpha <= 0f) return
            val saved = canvas.save()
            canvas.translate(targetX.toFloat(), targetY.toFloat())
            canvas.concat(transform)
            stroke.alpha = ((spec.borderColor ushr 24) * targetAlpha * opacity / 255f).toInt()
            bitmapPaint.alpha = (targetAlpha * opacity).toInt()
            if (stroke.strokeWidth > 0f && !area.isEmpty) {
                if (spec.shape == AvatarShape.SQUIRCLE && Build.VERSION.SDK_INT >= 33) canvas.drawPath(path, stroke)
                else {
                    val radius = avatarRadius(spec, density, area.width(), area.height())
                    canvas.drawRoundRect(area, radius, radius, stroke)
                }
            }
            if (bitmapShader != null && !frameBounds.isEmpty) {
                if (protectPortrait) canvas.clipOutPath(portrait)
                canvas.drawRect(frameBounds, bitmapPaint)
            }
            canvas.restoreToCount(saved)
        }

        override fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
            overlayHost?.get()?.let { update(v, it); it.invalidate() }
        }

        override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0, 255); overlayHost?.get()?.invalidate() }
        override fun setColorFilter(colorFilter: ColorFilter?) { stroke.colorFilter = colorFilter; bitmapPaint.colorFilter = colorFilter; invalidateSelf() }
        @Deprecated("Translucent drawable")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private companion object {
        fun avatarRadius(spec: AvatarSpec, density: Float, width: Float, height: Float): Float {
            val side = minOf(width, height).coerceAtLeast(0f)
            return when (spec.shape) {
                AvatarShape.CIRCLE -> side / 2f
                AvatarShape.SQUIRCLE -> side * .28f
                AvatarShape.ROUNDED -> (spec.radiusDp * density).coerceIn(0f, side / 2f)
                AvatarShape.SQUARE -> 0f
            }
        }

        fun squircle(path: Path, l: Float, t: Float, r: Float, b: Float) {
            val x = (l + r) / 2f
            val y = (t + b) / 2f
            val dx = (r - l) * .45f
            val dy = (b - t) * .45f
            path.rewind()
            path.moveTo(x, t)
            path.cubicTo(x + dx, t, r, y - dy, r, y)
            path.cubicTo(r, y + dy, x + dx, b, x, b)
            path.cubicTo(x - dx, b, l, y + dy, l, y)
            path.cubicTo(l, y - dy, x - dx, t, x, t)
            path.close()
        }
    }
}
