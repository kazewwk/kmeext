package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.widget.ImageView
import android.widget.TextView
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.core.graphics.ColorUtils
import io.github.kazewwk.kmeext.engine.WindowStylers
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal class WechatChromeTarget(
    val view: View,
    val requested: Int,
    val minimum: Double,
    val read: (() -> Int?)? = null,
    val apply: (Int) -> Unit,
) {
    var applied: Int? = null
}

internal fun WindowStylers.bindChromeColors(
    bar: View, dark: Boolean, targets: List<WechatChromeTarget>, trustUniform: Boolean = false,
) {
    val backdrop = chromeBackdrop ?: return
    if (targets.isEmpty()) return
    val colors = WechatChromeColors(bar, backdrop, dark, targets, trustUniform)
    val observer = bar.viewTreeObserver
    observer.addOnPreDrawListener(colors)
    onVisualRestore(bar, "wechatChromeColors") {
        val current = if (observer.isAlive) observer else bar.viewTreeObserver
        current.removeOnPreDrawListener(colors)
        colors.close()
    }
    colors.onPreDraw()
}

/** Samples the painted wallpaper and the panel/field backgrounds, without drawing any foreground controls. */
internal class WechatChromeColors(
    private val bar: View,
    private val backdrop: View,
    private val dark: Boolean,
    private val targets: List<WechatChromeTarget>,
    private val trustUniform: Boolean = false,
) : ViewTreeObserver.OnPreDrawListener, AutoCloseable {
    private val position = IntArray(2)
    private val origin = IntArray(2)
    private val bounds = Rect()
    private val ink = RectF()
    private var frame: Bitmap? = null
    private var pixels = IntArray(0)
    private var wallpaperPixels = IntArray(0)
    private var lastSample = -120L
    private var deferred = false
    private val resample = Runnable {
        deferred = false
        if (bar.isAttachedToWindow) onPreDraw()
    }

    override fun onPreDraw(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (bar.width == 0 || bar.height == 0 || backdrop.width == 0 || backdrop.height == 0 || !bar.isShown) return true
        val wait = 120 - (now - lastSample)
        if (wait > 0) {
            if (!deferred) {
                deferred = bar.postDelayed(resample, wait)
            }
            return true
        }
        lastSample = now
        val width = minOf(backdrop.width, 240)
        val height = (backdrop.height.toFloat() / backdrop.width * width).roundToInt().coerceAtLeast(1)
        val bitmap = frame?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                frame?.recycle()
                frame = it
                pixels = IntArray(width * height)
                wallpaperPixels = IntArray(width * height)
            }
        bitmap.eraseColor(if (dark) Color.BLACK else Color.WHITE)
        backdrop.getLocationInWindow(origin)
        val scaleX = width.toFloat() / backdrop.width
        val scaleY = height.toFloat() / backdrop.height
        val canvas = Canvas(bitmap)
        canvas.scale(scaleX, scaleY)
        backdrop.draw(canvas)
        bitmap.getPixels(wallpaperPixels, 0, width, 0, 0, width, height)
        bitmap.eraseColor(Color.TRANSPARENT)
        val panels = linkedSetOf(bar)
        targets.forEach { target ->
            val chain = generateSequence(target.view) { it.parent as? View }.takeWhile { it !== bar }
                .toList()
            panels.addAll(chain.asReversed())
        }
        panels.forEach { panel ->
            val drawable = panel.background ?: return@forEach
            if (panel.width <= 0 || panel.height <= 0 || !panel.isShownWithin(bar)) return@forEach
            panel.getLocationInWindow(position)
            bounds.set(drawable.bounds)
            if (bounds.isEmpty) drawable.setBounds(0, 0, panel.width, panel.height)
            val save = canvas.save()
            canvas.translate((position[0] - origin[0]).toFloat(), (position[1] - origin[1]).toFloat())
            drawable.draw(canvas)
            canvas.restoreToCount(save)
            if (bounds.isEmpty) drawable.bounds = bounds
        }
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        for (target in targets) {
            val view = target.view
            if (view.width <= 0 || view.height <= 0 || !view.isShownWithin(bar)) continue
            view.getLocationInWindow(position)
            ink.set(0f, 0f, view.width.toFloat(), view.height.toFloat())
            if (view is ImageView && view.drawable?.bounds?.isEmpty == false) {
                ink.set(view.drawable.bounds)
                view.imageMatrix.mapRect(ink)
                ink.offset(view.paddingLeft.toFloat(), view.paddingTop.toFloat())
            }
            if (view is TextView && view !is android.widget.EditText) view.layout?.let { text ->
                if (text.lineCount > 0) {
                    var inkLeft = Float.POSITIVE_INFINITY
                    var inkRight = Float.NEGATIVE_INFINITY
                    for (line in 0 until text.lineCount) {
                        inkLeft = minOf(inkLeft, text.getLineLeft(line))
                        inkRight = maxOf(inkRight, text.getLineRight(line))
                    }
                    ink.set(view.compoundPaddingLeft + inkLeft,
                        (view.totalPaddingTop + text.getLineTop(0)).toFloat(),
                        view.compoundPaddingLeft + inkRight,
                        (view.totalPaddingTop + text.getLineBottom(text.lineCount - 1)).toFloat())
                }
            }
            val left = floor((position[0] - origin[0] + ink.left) * scaleX).toInt().coerceIn(0, width)
            val right = ceil((position[0] - origin[0] + ink.right) * scaleX).toInt().coerceIn(left, width)
            val top = floor((position[1] - origin[1] + ink.top) * scaleY).toInt().coerceIn(0, height)
            val bottom = ceil((position[1] - origin[1] + ink.bottom) * scaleY).toInt().coerceIn(top, height)
            if (left == right || top == bottom) continue

            var darkest = 1.0
            var lightest = 0.0
            var darkLimit = 1.0
            var lightLimit = 0.0
            val base = wallpaperPixels[top * width + left]
            var sawArtwork = false
            for (y in top until bottom) for (x in left until right) {
                val index = y * width + x
                val surface = pixels[index]
                val wallpaper = wallpaperPixels[index]
                val luminance = ColorUtils.calculateLuminance(ColorUtils.compositeColors(surface, wallpaper))
                darkest = minOf(darkest, luminance)
                lightest = maxOf(lightest, luminance)
                if (!sawArtwork && wallpaper != base) sawArtwork = true
                darkLimit = minOf(darkLimit, ColorUtils.calculateLuminance(ColorUtils.compositeColors(surface, Color.BLACK)))
                lightLimit = maxOf(lightLimit, ColorUtils.calculateLuminance(ColorUtils.compositeColors(surface, Color.WHITE)))
            }
            // A uniform frame may be the backing while the cropped picture decodes. Use the
            // same painted panel over both endpoints until local artwork is available.
            if (!sawArtwork && !trustUniform) {
                darkest = darkLimit
                lightest = lightLimit
            }
            // Retain headroom for antialiasing and the reduced-resolution backdrop sample.
            val next = readableChromeColor(target.requested, darkest, lightest, target.minimum + .2)
            if (target.applied != next || target.read?.invoke()?.let { it != next } == true) {
                target.apply(next)
                target.applied = next
            }
        }
        return true
    }

    override fun close() {
        bar.removeCallbacks(resample)
        deferred = false
        frame?.recycle()
        frame = null
        pixels = IntArray(0)
        wallpaperPixels = IntArray(0)
    }
}

internal fun inkOnTranslucentSurface(surface: Int, ink: Int, minimum: Double): Int {
    val dark = ColorUtils.calculateLuminance(ColorUtils.compositeColors(surface, Color.BLACK))
    val light = ColorUtils.calculateLuminance(ColorUtils.compositeColors(surface, Color.WHITE))
    return readableChromeColor(ink, dark, light, minimum)
}

internal fun readableChromeColor(color: Int, darkest: Double, lightest: Double, minimum: Double): Int {
    val original = ColorUtils.setAlphaComponent(color, 255)
    fun contrast(value: Int): Double {
        val luminance = ColorUtils.calculateLuminance(value)
        return when {
            luminance >= lightest -> (luminance + .05) / (lightest + .05)
            luminance <= darkest -> (darkest + .05) / (luminance + .05)
            else -> 1.0
        }
    }
    if (contrast(original) >= minimum) return original
    fun towards(endpoint: Int): Pair<Int, Float>? {
        if (contrast(endpoint) < minimum) return null
        var low = 0f
        var high = 1f
        repeat(9) {
            val mid = (low + high) / 2
            if (contrast(ColorUtils.blendARGB(original, endpoint, mid)) >= minimum) high = mid else low = mid
        }
        return ColorUtils.blendARGB(original, endpoint, high) to high
    }
    return listOfNotNull(towards(Color.BLACK), towards(Color.WHITE)).minByOrNull { it.second }?.first
        ?: if (contrast(Color.BLACK) >= contrast(Color.WHITE)) Color.BLACK else Color.WHITE
}
