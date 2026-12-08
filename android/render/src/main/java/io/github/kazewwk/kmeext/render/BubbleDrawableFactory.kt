package io.github.kazewwk.kmeext.render

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.NinePatchDrawable
import android.view.View
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.asset.AssetTier

sealed interface BubbleFill {
    data class Patch(
        val asset: AssetRef, val insetsPx: Rect? = null, val uncompiled: Boolean? = null,
        val autoNinePatch: Boolean = false,
    ) : BubbleFill
    data class Color(val color: Int) : BubbleFill
    data class Gradient(val spec: BackgroundSpec.Gradient) : BubbleFill
    data class Glass(val material: MaterialSpec) : BubbleFill
}

data class BubbleSpec(
    val fill: BubbleFill,
    val radiusDp: Float = 18f,
    val paddingDp: Insets? = null,
    val pressed: BubbleFill? = null,
)

/** An installed NinePatch whose artwork comes from an authored Kmeer asset. */
class KmeerAuthorBubblePatch(patch: NinePatchDrawable) : DrawableWrapper(patch)

class BubbleDrawableFactory(private val assets: RenderAssets) {
    data class Result(val drawable: Drawable, val padding: Rect, private val glass: List<GlassDrawable>) : AutoCloseable {
        fun applyBudget(budget: RenderBudget) { glass.forEach { it.applyBudget(budget) } }
        override fun close() { glass.forEach { it.close() } }
    }

    /** Prepare image assets before binding a high-density list; NinePatch guides use the original pixels. */
    fun create(target: View, spec: BubbleSpec, wallpaper: BackgroundLayerView? = null, tier: GlassTier = GlassTier.L0): Result? {
        val density = target.resources.displayMetrics.density
        val glass = ArrayList<GlassDrawable>(2)
        fun create(fill: BubbleFill): Drawable? = when (fill) {
            is BubbleFill.Patch -> buildPatch(fill)
            is BubbleFill.Color -> GradientDrawable().apply { setColor(fill.color); cornerRadius = spec.radiusDp * density }
            is BubbleFill.Gradient -> GradientBubble(fill.spec, spec.radiusDp * density)
            is BubbleFill.Glass -> GlassDrawable(target, wallpaper, fill.material, tier, CornerRadii(spec.radiusDp)).also { glass.add(it) }
        }
        val normal = create(spec.fill) ?: return null
        val pressed = spec.pressed?.let { create(it) }
        val padding = spec.paddingDp?.px(density) ?: Rect().also(normal::getPadding)
        val drawable = if (pressed == null) normal else StateDrawableFactory.drawables(VisualStates(normal, pressed = pressed))
        return Result(PaddingDrawable(drawable, padding), Rect(padding), glass)
    }

    private fun buildPatch(fill: BubbleFill.Patch): Drawable? {
        val ref = if (fill.autoNinePatch) fill.asset.copy(preferred = AssetTier.QHD) else fill.asset
        return assets.firstUsable(ref) { path ->
            val bitmap = assets.patch(path) ?: return@firstUsable null
            NinePatchFactory.create(
                bitmap,
                uncompiled = fill.uncompiled ?: path.endsWith(".9.png", ignoreCase = true),
                insets = fill.insetsPx,
                autoNinePatch = fill.autoNinePatch,
            )?.let { patch ->
                if (assets.source.isKmeerArtwork(path)) KmeerAuthorBubblePatch(patch) else patch
            }
        }
    }

    private class PaddingDrawable(drawable: Drawable, private val padding: Rect) : DrawableWrapper(drawable) {
        override fun getPadding(out: Rect): Boolean {
            out.set(padding)
            return (out.left or out.top or out.right or out.bottom) != 0
        }
    }

    private class GradientBubble(private val spec: BackgroundSpec.Gradient, private val radius: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val area = RectF()
        override fun onBoundsChange(bounds: Rect) {
            area.set(bounds)
            paint.color = spec.stops.firstOrNull()?.color ?: 0
            paint.shader = gradient(spec, area.width(), area.height())
        }
        override fun draw(canvas: Canvas) {
            val saved = canvas.save()
            canvas.translate(area.left, area.top)
            canvas.drawRoundRect(0f, 0f, area.width(), area.height(), radius, radius, paint)
            canvas.restoreToCount(saved)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Deprecated("Translucent drawable")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
