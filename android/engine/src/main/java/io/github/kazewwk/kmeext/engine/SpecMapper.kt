package io.github.kazewwk.kmeext.engine

import android.content.Context
import android.graphics.Rect
import io.github.kazewwk.kmeext.render.*
import io.github.kazewwk.kmeext.render.asset.AssetRef as RenderAsset
import io.github.kazewwk.kmeext.render.asset.AssetSource
import io.github.kazewwk.kmeext.render.asset.AssetTier
import io.github.kazewwk.kmeext.render.asset.DensityPicker
import io.github.kazewwk.kmeext.theme.model.*
import io.github.kazewwk.kmeext.theme.model.Alignment as ThemeAlignment
import io.github.kazewwk.kmeext.theme.model.AssetRef as ThemeAsset
import io.github.kazewwk.kmeext.theme.model.AvatarShape as ThemeAvatarShape
import io.github.kazewwk.kmeext.theme.model.Insets as ThemeInsets
import io.github.kazewwk.kmeext.theme.model.ScaleMode as ThemeScale
import io.github.kazewwk.kmeext.theme.model.ScrollAnchor as ThemeAnchor

object AssetResolver {
    fun spec(ref: ThemeAsset) = RenderAsset(
        hd = ref.hd, fhd = ref.fhd, qhd = ref.qhd, preferred = ref.preferred?.let { AssetTier.valueOf(it.name) },
    )

    private fun spec(ref: ThemeAsset, shortEdge: Int): RenderAsset = spec(ref).let {
        if (it.preferred != null) it else it.copy(preferred = when {
            shortEdge <= 720 -> AssetTier.HD
            shortEdge <= 1080 -> AssetTier.FHD
            else -> AssetTier.QHD
        })
    }

    fun resolve(ref: ThemeAsset, shortEdgePx: Int, exists: (String) -> Boolean): String? =
        DensityPicker.pick(spec(ref, shortEdgePx), shortEdgePx, exists)

    @Suppress("UNUSED_PARAMETER")
    fun forContext(context: Context, assets: AssetSource): (ThemeAsset) -> RenderAsset {
        val metrics = context.resources.displayMetrics
        val shortEdge = minOf(metrics.widthPixels, metrics.heightPixels)
        return { ref -> spec(ref, shortEdge) }
    }
}

class SpecMapper(private val assetRef: (ThemeAsset) -> RenderAsset = AssetResolver::spec) {
    data class Glass(val spec: MaterialSpec, val tier: GlassTier)
    data class Font(val faces: Map<String, RenderAsset>, val scale: Float, val applyTo: Set<String>)

    fun background(value: Background?, state: VisualState = VisualState.NORMAL): BackgroundLayer {
        val source = value?.forState(state)
        fun asset(value: StateValue<ThemeAsset>?) = value?.get(state)?.let(assetRef)
        val spec = when (source) {
            is Background.Color -> BackgroundSpec.Color(source.color.argb)
            is Background.Gradient -> BackgroundSpec.Gradient(
                source.stops.mapNotNull { stop -> stop.color[state]?.let { io.github.kazewwk.kmeext.render.GradientStop(it.argb, stop.position) } },
                io.github.kazewwk.kmeext.render.GradientKind.valueOf(source.kind.name), source.angle,
                source.animate?.let { io.github.kazewwk.kmeext.render.GradientAnimation(GradientMotion.valueOf(it.mode.name), it.period) },
            )
            is Background.Image -> asset(source.src)?.let {
                BackgroundSpec.Image(
                    it, placement(source.scale, source.align, source.anchor, source.follow, source.shortImageAnchor),
                    source.blur, source.dim, source.parallax,
                    io.github.kazewwk.kmeext.render.BlurMode.valueOf(source.blurMode.name), source.particles?.spriteScale,
                )
            }
            is Background.Animated -> asset(source.src)?.let { BackgroundSpec.Animated(it, source.fps ?: 30) }
            is Background.Video -> asset(source.src)?.let {
                BackgroundSpec.Video(it, asset(source.poster), placement(source.scale, source.align, source.anchor, source.follow),
                    source.loop, source.speed, source.volume, io.github.kazewwk.kmeext.render.VideoGeometry.valueOf(source.geometry.name))
            }
            is Background.Slideshow -> BackgroundSpec.Slideshow(
                source.items.mapNotNull(::asset), SlideAdvance.valueOf(source.advance.name), source.interval,
                if (source.transition == "crossfade") 350 else 0, source.order == SlideshowOrder.RANDOM,
            )
            is Background.Layers -> BackgroundSpec.Layers(source.layers.map { background(it, state) })
            is Background.MaterialFill -> BackgroundSpec.Color(source.material.tint[state]?.argb ?: 0)
            is Background.Stateful -> background(source, state).spec
            Background.None, null -> null
        }
        return BackgroundLayer(spec ?: BackgroundSpec.None, timing(source?.motion ?: LayerMotion()),
            foreground = (source as? Background.Image)?.aboveWallpaperMask == true)
    }

    fun material(value: Material, budget: RenderBudget, enabled: Boolean = true, state: VisualState = VisualState.NORMAL): Glass {
        val tier = when {
            !enabled || value.type == MaterialType.NONE -> GlassTier.L0
            value.type == MaterialType.FROSTED && budget.glassTier == GlassTier.L3 -> GlassTier.L2
            else -> budget.glassTier
        }
        val kind = when {
            value.type == MaterialType.NONE -> MaterialKind.NONE
            value.type == MaterialType.LIQUID && tier == GlassTier.L3 -> MaterialKind.LIQUID
            else -> MaterialKind.FROSTED
        }
        return Glass(MaterialSpec(kind, value.tint[state]?.argb ?: 0, value.blur, value.saturation,
            value.refraction, value.dispersion, value.highlight, value.edge, value.noise), tier)
    }

    fun bubble(value: BubbleStyle, budget: RenderBudget): BubbleSpec? {
        fun fill(state: VisualState): BubbleFill? {
            value.imageFor(state)?.let {
                val inset = value.insets?.let { size -> Rect(size.left.toInt(), size.top.toInt(), size.right.toInt(), size.bottom.toInt()) }
                return BubbleFill.Patch(assetRef(it), inset, autoNinePatch = value.autoNinePatch)
            }
            val bg = value.background?.forState(state)
            return when (bg) {
                is Background.MaterialFill -> BubbleFill.Glass(material(bg.material, budget, state = state).spec)
                is Background.Color -> BubbleFill.Color(bg.color.argb)
                is Background.Gradient -> (background(bg, state).spec as? BackgroundSpec.Gradient)?.let(BubbleFill::Gradient)
                is Background.Image -> bg.src[state]?.let { BubbleFill.Patch(assetRef(it), autoNinePatch = value.autoNinePatch) }
                Background.None -> BubbleFill.Color(0)
                else -> null
            }
        }
        val normal = fill(VisualState.NORMAL) ?: return null
        return BubbleSpec(normal, value.radius ?: 18f, value.padding?.let(::insets),
            fill(VisualState.PRESSED)?.takeUnless { it == normal })
    }

    fun avatar(value: AvatarStyle) = AvatarSpec(
        io.github.kazewwk.kmeext.render.AvatarShape.valueOf((value.shape ?: ThemeAvatarShape.CIRCLE).name),
        value.radius ?: 12f, value.border?.width ?: 0f, value.border?.color?.normal?.argb ?: -1,
        value.frame?.normal?.let(assetRef), value.frameInset ?: 0f,
    )

    fun particles(value: ParticleEffect, budget: RenderBudget) = ParticleSpec(
        io.github.kazewwk.kmeext.render.ParticlePreset.valueOf(value.preset.name), value.count,
        value.sprites.mapNotNull { it.normal?.let(assetRef) }, value.size.min..value.size.max,
        value.speed.min..value.speed.max, value.direction, value.spread, value.rotation, value.wind,
        value.alpha.min..value.alpha.max, minOf(value.fps, budget.fps).coerceAtLeast(1),
        io.github.kazewwk.kmeext.render.ParticleSensor.valueOf(value.sensor.name),
    )

    fun burst(value: BurstEffect, budget: RenderBudget) = TouchBurstSpec(
        sprites = value.sprites.mapNotNull { it.normal?.let(assetRef) },
        count = value.count, fps = budget.fps.coerceAtLeast(1),
    )

    fun press(value: PressEffect) = PressScaleSpec(value.scale, value.duration.toLong())

    fun transition(value: TransitionEffect) = TransitionSpec(TransitionKind.valueOf(value.enter.name), value.duration.toLong(),
        TransitionCurve.entries.firstOrNull { it.name.equals(value.interpolator, true) } ?: TransitionCurve.EMPHASIZED)

    fun font(value: FontSpec) = Font(value.faces.mapValues { assetRef(it.value) }, value.scale, value.applyTo.toSet())

    fun decoration(value: Decoration): DecorationSpec? = value.src.normal?.let {
        DecorationSpec(assetRef(it), io.github.kazewwk.kmeext.render.Alignment.valueOf(value.anchor.name),
            value.width, value.height, value.inset?.let(::insets) ?: io.github.kazewwk.kmeext.render.Insets(),
            placement(value.scale), value.fadeOnScroll, timing(LayerMotion(enter = value.enter)),
            ninePatch = value.kmeerHomeCard != null, colorMultiplier = value.colorMultiplier?.argb,
            preserveColoredDetails = value.kmeerHomeCard == io.github.kazewwk.kmeext.theme.model.KmeerHomeCard.TOP)
    }

    fun wallpaper(value: LiveWallpaper) = WallpaperSpec(
        value.layers.mapNotNull { layer -> layer.src.normal?.let { WallpaperLayerSpec(assetRef(it), layer.depth) } },
        io.github.kazewwk.kmeext.render.WallpaperSensor.valueOf(value.sensor.name),
    )

    fun insets(value: ThemeInsets) = io.github.kazewwk.kmeext.render.Insets(value.left, value.top, value.right, value.bottom)

    private fun timing(value: LayerMotion) = LayerTiming(
        io.github.kazewwk.kmeext.render.LayerEnter.valueOf(value.enter.name),
        value.enterDuration, value.visibility.show, value.visibility.hide,
    )

    private fun placement(scale: ThemeScale, align: ThemeAlignment = ThemeAlignment.CENTER, anchor: ThemeAnchor = ThemeAnchor.TOP,
                          follow: Boolean = false, shortImageAnchor: ThemeAnchor? = null) = Placement(
        io.github.kazewwk.kmeext.render.ScaleMode.valueOf(scale.name),
        io.github.kazewwk.kmeext.render.Alignment.valueOf(align.name),
        io.github.kazewwk.kmeext.render.ScrollAnchor.valueOf(anchor.name), follow,
        shortImageAnchor?.let { io.github.kazewwk.kmeext.render.ScrollAnchor.valueOf(it.name) },
    )
}
