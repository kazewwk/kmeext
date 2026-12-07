package io.github.kazewwk.kmeext.engine

import io.github.kazewwk.kmeext.render.BackgroundSpec
import io.github.kazewwk.kmeext.render.BubbleFill
import io.github.kazewwk.kmeext.render.GlassTier
import io.github.kazewwk.kmeext.render.MaterialKind
import io.github.kazewwk.kmeext.render.RenderConditions
import io.github.kazewwk.kmeext.render.RenderQuality
import io.github.kazewwk.kmeext.render.RenderSettings
import io.github.kazewwk.kmeext.render.decideRenderBudget
import io.github.kazewwk.kmeext.theme.model.*
import org.junit.Assert.*
import org.junit.Test

class SpecMapperTest {
    private val mapper = SpecMapper()
    private val asset = AssetRef("assets/a.png")
    private val src = StateValue(asset)
    private val red = ThemeColor.parse("#992200")
    private val liquid = Material(MaterialType.LIQUID, tint = StateValue(red))
    private val high = budget(33)

    @Test fun liquidUsesL3OnHighApi33() {
        val value = mapper.material(liquid, high)
        assertEquals(GlassTier.L3, value.tier)
        assertEquals(MaterialKind.LIQUID, value.spec.kind)
    }

    @Test fun frostedCapsAtL2OnApi33() = assertEquals(GlassTier.L2,
        mapper.material(liquid.copy(type = MaterialType.FROSTED), high).tier)

    @Test fun liquidFallsBackToFrostedOnApi31() {
        val value = mapper.material(liquid, budget(31))
        assertEquals(GlassTier.L2, value.tier)
        assertEquals(MaterialKind.FROSTED, value.spec.kind)
    }

    @Test fun lowQualityUsesL1AtAnyApi() = assertEquals(GlassTier.L1,
        mapper.material(liquid, budget(36, RenderQuality.LOW)).tier)

    @Test fun api27UsesL1() = assertEquals(GlassTier.L1, mapper.material(liquid, budget(27)).tier)
    @Test fun powerSaveUsesL0() = assertEquals(GlassTier.L0, mapper.material(liquid, budget(33, power = true)).tier)
    @Test fun safeModeUsesL0() = assertEquals(GlassTier.L0, mapper.material(liquid, budget(33, safe = true)).tier)
    @Test fun glassSwitchUsesL0() = assertEquals(GlassTier.L0, mapper.material(liquid, high, enabled = false).tier)

    @Test fun disabledMaterialUsesNoneAndTint() {
        val value = mapper.material(liquid.copy(type = MaterialType.NONE), high)
        assertEquals(GlassTier.L0, value.tier)
        assertEquals(MaterialKind.NONE, value.spec.kind)
        assertEquals(red.argb, value.spec.tint)
    }

    @Test fun mapsColor() = assertEquals(BackgroundSpec.Color(red.argb), mapper.background(Background.Color(red)).spec)
    @Test fun mapsNone() = assertSame(BackgroundSpec.None, mapper.background(Background.None).spec)
    @Test fun mapsAbsentBackground() = assertSame(BackgroundSpec.None, mapper.background(null).spec)

    @Test fun mapsGradientStopsAndMotion() {
        val gradient = Background.Gradient(GradientKind.RADIAL, 135f, listOf(GradientStop(StateValue(red), 0f),
            GradientStop(StateValue(ThemeColor.BLACK), 1f)), GradientAnimation(GradientAnimationMode.SHIFT, 900))
        val spec = mapper.background(gradient).spec as BackgroundSpec.Gradient
        assertEquals(listOf(red.argb, ThemeColor.BLACK.argb), spec.stops.map { it.color })
        assertEquals("RADIAL", spec.kind.name)
        assertEquals(900L, spec.animation?.periodMs)
    }

    @Test fun mapsImageScrollPlacementAndMotion() {
        val image = Background.Image(src, ScaleMode.SCROLL, Alignment.BOTTOM_RIGHT, 3f, .2f, .04f,
            ScrollAnchor.BOTTOM, follow = true, motion = LayerMotion(LayerEnter.RISE, 600, LayerVisibility(300, 90)),
            shortImageAnchor = ScrollAnchor.TOP, blurMode = BlurMode.KMEER, particles = SpriteParticles(1.5f))
        val layer = mapper.background(image)
        val spec = layer.spec as BackgroundSpec.Image
        assertEquals("SCROLL", spec.placement.scale.name)
        assertEquals("BOTTOM", spec.placement.anchor.name)
        assertTrue(spec.placement.follow)
        assertEquals("TOP", spec.placement.shortImageAnchor?.name)
        assertEquals("KMEER", spec.blurMode.name)
        assertEquals(1.5f, spec.particleScale)
        assertEquals(3f, spec.blurDp)
        assertEquals("RISE", layer.timing.enter.name)
        assertEquals(600L, layer.timing.enterDurationMs)
        assertEquals(90L, layer.timing.hideMs)
    }

    @Test fun mapsAnimatedAssetAndFps() {
        val spec = mapper.background(Background.Animated(src, 34)).spec as BackgroundSpec.Animated
        assertEquals(34, spec.fps)
        assertEquals(asset.hd, spec.asset.hd)
    }

    @Test fun mapsVideoAudioAndPoster() {
        val spec = mapper.background(Background.Video(StateValue(AssetRef("assets/test.mp4")), src, false, .75f,
            ScaleMode.FIT, volume = .3f, geometry = VideoGeometry.KMEER)).spec as BackgroundSpec.Video
        assertEquals(.3f, spec.volume)
        assertEquals(.75f, spec.speed)
        assertFalse(spec.loop)
        assertEquals("KMEER", spec.geometry.name)
        assertEquals(asset.fhd, spec.poster?.fhd)
    }

    @Test fun mapsSlideshowOrderAndAdvance() {
        val spec = mapper.background(Background.Slideshow(listOf(src), SlideshowAdvance.SWIPE,
            order = SlideshowOrder.RANDOM)).spec as BackgroundSpec.Slideshow
        assertEquals("SWIPE", spec.advance.name)
        assertTrue(spec.random)
        assertEquals(1, spec.items.size)
    }

    @Test fun mapsNestedLayersInPaintOrder() {
        val spec = mapper.background(Background.Layers(listOf(Background.Color(red),
            Background.Layers(listOf(Background.Image(src)))))).spec as BackgroundSpec.Layers
        assertTrue(spec.layers[0].spec is BackgroundSpec.Color)
        assertTrue((spec.layers[1].spec as BackgroundSpec.Layers).layers[0].spec is BackgroundSpec.Image)
    }

    @Test fun mapsStatefulVariantAndFallback() {
        val state = Background.Stateful(StateValue(Background.Color(red), Background.Color(ThemeColor.WHITE)))
        assertEquals(BackgroundSpec.Color(-1), mapper.background(state, VisualState.PRESSED).spec)
        assertEquals(BackgroundSpec.Color(red.argb), mapper.background(state, VisualState.DISABLED).spec)
    }

    @Test fun bothBubbleStatesMapAutoNinePatchAndRetainEveryDensityTier() {
        val tiers = AssetRef("hd.png", "fhd.png", "qhd.png", AssetTier.QHD)
        val spec = mapper.bubble(BubbleStyle(image = StateValue(tiers),
            pressedImage = AssetRef("pressed.png"), autoNinePatch = true), high)!!
        val normal = spec.fill as BubbleFill.Patch
        assertEquals(listOf("hd.png", "fhd.png", "qhd.png"), with(normal.asset) { listOf(hd, fhd, qhd) })
        assertEquals("QHD", normal.asset.preferred?.name)
        assertTrue(normal.autoNinePatch)
        assertTrue((spec.pressed as BubbleFill.Patch).autoNinePatch)
    }

    @Test fun mapsWallpaperMaterialToItsTint() {
        assertEquals(BackgroundSpec.Color(red.argb), mapper.background(Background.MaterialFill(liquid)).spec)
    }

    @Test fun mapsAvatarAndFontSpec() {
        val avatar = mapper.avatar(AvatarStyle(AvatarShape.SQUIRCLE, 13f, frame = src))
        val font = mapper.font(FontSpec(mapOf("default" to asset), 1.1f, listOf("title")))
        assertEquals("SQUIRCLE", avatar.shape.name)
        assertEquals(13f, avatar.radiusDp)
        assertEquals(setOf("title"), font.applyTo)
        assertEquals(1.1f, font.scale)
    }

    @Test fun mapsParticlesWithoutExceedingBudget() {
        val spec = mapper.particles(ParticleEffect(ParticlePreset.FLOAT, fps = 60, sensor = ParticleSensor.GYRO),
            high.copy(fps = 22))
        assertEquals("FLOAT", spec.preset.name)
        assertEquals(22, spec.fps)
        assertEquals("GYRO", spec.sensor.name)
    }

    @Test fun mapsTapAndTransitionSettings() {
        assertEquals(123L, mapper.press(PressEffect(duration = 123)).durationMs)
        assertEquals(7, mapper.burst(BurstEffect(count = 7), high).count)
        assertEquals("BLUR_REVEAL", mapper.transition(TransitionEffect(TransitionEnter.BLUR_REVEAL)).enter.name)
    }

    private fun budget(api: Int, quality: RenderQuality = RenderQuality.HIGH, power: Boolean = false, safe: Boolean = false) =
        decideRenderBudget(RenderConditions(api, powerSave = power, safeMode = safe), RenderSettings(quality))
}
