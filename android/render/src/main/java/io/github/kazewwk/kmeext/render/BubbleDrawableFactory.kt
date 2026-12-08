package io.github.kazewwk.kmeext.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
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
import kotlin.math.roundToInt

sealed interface BubbleFill {
    data class Patch(
        val asset: AssetRef, val insetsPx: Rect? = null, val uncompiled: Boolean? = null,
        val autoNinePatch: Boolean = false, val darkBody: Int? = null,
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
    val kmeerMargin: Insets? = null,
    val imageDim: Float = 0f,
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
        val metrics = target.resources.displayMetrics
        val density = metrics.density
        val margins = spec.kmeerMargin
        val glass = ArrayList<GlassDrawable>(2)
        fun create(fill: BubbleFill): Drawable? = when (fill) {
            is BubbleFill.Patch -> buildPatch(fill, metrics.widthPixels.takeIf { margins != null })?.apply {
                if (margins != null && spec.imageDim > 0f && fill.darkBody == null) {
                    val channel = ((1f - spec.imageDim) * 255).roundToInt().coerceIn(0, 255)
                    colorFilter = LightingColorFilter(Color.rgb(channel, channel, channel), 0)
                }
            }
            is BubbleFill.Color -> if (margins != null) kmeerSolidBubble(density, fill.color)
                else GradientDrawable().apply { setColor(fill.color); cornerRadius = spec.radiusDp * density }
            is BubbleFill.Gradient -> GradientBubble(fill.spec, spec.radiusDp * density)
            is BubbleFill.Glass -> GlassDrawable(target, wallpaper, fill.material, tier, CornerRadii(spec.radiusDp)).also { glass.add(it) }
        }
        val normal = create(spec.fill) ?: return null
        val pressed = spec.pressed?.let { create(it) }
        val drawable = if (pressed == null) normal else StateDrawableFactory.drawables(VisualStates(normal, pressed = pressed))
        if (margins != null) return Result(KmeerBubbleDrawable(drawable, density, margins), Rect(), glass)
        val padding = spec.paddingDp?.px(density) ?: Rect().also(normal::getPadding)
        return Result(PaddingDrawable(drawable, padding), Rect(padding), glass)
    }

    private fun buildPatch(fill: BubbleFill.Patch, screenWidth: Int?): Drawable? {
        val tier = screenWidth?.let(::kmeerBubbleTier)
        val preferred = if (fill.autoNinePatch) AssetTier.QHD else tier
        val ref = preferred?.let { fill.asset.copy(preferred = it) } ?: fill.asset
        return assets.firstUsable(ref) { path ->
            val bitmap = assets.patch(path) ?: return@firstUsable null
            val recolor: ((android.graphics.Bitmap, NinePatchGuides) -> android.graphics.Bitmap)? = fill.darkBody?.let { color ->
                { image, guides -> assets.darkPatch(path, image, guides, color) }
            }
            if (tier == null) {
                NinePatchFactory.create(bitmap, fill.uncompiled ?: path.endsWith(".9.png", ignoreCase = true),
                    fill.insetsPx, fill.autoNinePatch, recolor)?.let { patch ->
                    if (assets.source.isKmeerArtwork(path)) KmeerAuthorBubblePatch(patch) else patch
                }
            } else {
                val scale = if (fill.autoNinePatch && path == ref.qhd) when (tier) {
                    AssetTier.HD -> .5f
                    AssetTier.FHD -> .75f
                    AssetTier.QHD -> 1f
                } else 1f
                var sticker: Drawable? = null
                var body: Drawable? = null
                var paddingLimit: Rect? = null
                var fixedWidth = 0
                var fixedHeight = 0
                val drawable = NinePatchFactory.createKmeer(bitmap, scale, fill.insetsPx, recolor) { image, guides ->
                    val authored = assets.bubbleArtwork(path, image, guides)
                    val crop = authored.transparentCrop
                    val sourceWidth = crop?.width() ?: image.width
                    val sourceHeight = crop?.height() ?: image.height
                    fun fixed(size: Int, divs: IntArray, start: Int): Int {
                        val stretch = divs.indices.step(2).sumOf { index ->
                            val from = ((divs[index] - start) * scale).toInt()
                            val to = ((divs[index + 1] - start) * scale).toInt()
                            (to - from).coerceAtLeast(1)
                        }
                        return ((size * scale).toInt() - stretch).coerceAtLeast(1)
                    }
                    fixedWidth = fixed(sourceWidth, guides.xDivs, crop?.left ?: 0)
                    fixedHeight = fixed(sourceHeight, guides.yDivs, crop?.top ?: 0)
                    sticker = authored.stickerMask?.let { NinePatchFactory.stickerMask(it, guides, scale, crop) }
                    body = authored.bodyMask?.let { NinePatchFactory.stickerMask(it, guides, scale, crop) }
                    (body ?: sticker)?.let { mask ->
                        val densityScale = mask.intrinsicWidth.toFloat() / sourceWidth
                        val padding = guides.padding
                        paddingLimit = Rect((padding.left * densityScale).roundToInt(),
                            (padding.top * densityScale).roundToInt(), (padding.right * densityScale).roundToInt(),
                            (padding.bottom * densityScale).roundToInt())
                    }
                    crop
                }
                drawable?.let { patch ->
                    val tagged = if (assets.source.isKmeerArtwork(path)) KmeerAuthorBubblePatch(patch) else patch
                    AuthoredBubblePatch(tagged, sticker, body, paddingLimit, fixedWidth, fixedHeight)
                }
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
