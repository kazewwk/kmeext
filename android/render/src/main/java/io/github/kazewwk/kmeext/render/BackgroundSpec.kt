package io.github.kazewwk.kmeext.render

import io.github.kazewwk.kmeext.render.asset.AssetRef

enum class ScaleMode { CROP, FIT, INSIDE, STRETCH, TILE, NONE, SCROLL }
enum class Alignment(val x: Float, val y: Float) {
    CENTER(.5f, .5f), TOP(.5f, 0f), BOTTOM(.5f, 1f), LEFT(0f, .5f), RIGHT(1f, .5f),
    TOP_LEFT(0f, 0f), TOP_RIGHT(1f, 0f), BOTTOM_LEFT(0f, 1f), BOTTOM_RIGHT(1f, 1f),
}
enum class ScrollAnchor { TOP, BOTTOM }
enum class BlurMode { DISPLAY, KMEER }
enum class VideoGeometry { STANDARD, KMEER }
enum class GradientKind { LINEAR, RADIAL, SWEEP }
enum class GradientMotion { HUE, SHIFT, BREATHE }
enum class SlideAdvance { OPEN, INTERVAL, SWIPE }
enum class LayerEnter { NONE, FADE, RISE }

data class Placement(
    val scale: ScaleMode = ScaleMode.CROP,
    val align: Alignment = Alignment.CENTER,
    val anchor: ScrollAnchor = ScrollAnchor.TOP,
    val follow: Boolean = false,
    val shortImageAnchor: ScrollAnchor? = null,
)

data class LayerTiming(
    val enter: LayerEnter = LayerEnter.NONE,
    val enterDurationMs: Long? = null,
    val showMs: Long = 800,
    val hideMs: Long = 200,
)

data class GradientStop(val color: Int, val position: Float)
data class GradientAnimation(val mode: GradientMotion, val periodMs: Long = 8000)

sealed interface BackgroundSpec {
    data object None : BackgroundSpec
    data class Color(val color: Int) : BackgroundSpec
    data class Gradient(
        val stops: List<GradientStop>,
        val kind: GradientKind = GradientKind.LINEAR,
        val angle: Float = 0f,
        val animation: GradientAnimation? = null,
    ) : BackgroundSpec
    data class Image(
        val asset: AssetRef,
        val placement: Placement = Placement(),
        val blurDp: Float = 0f,
        val dim: Float = 0f,
        val parallax: Float = 0f,
        val blurMode: BlurMode = BlurMode.DISPLAY,
        val particleScale: Float? = null,
    ) : BackgroundSpec
    data class Animated(val asset: AssetRef, val fps: Int = 30, val placement: Placement = Placement()) : BackgroundSpec
    data class Video(
        val asset: AssetRef,
        val poster: AssetRef? = null,
        val placement: Placement = Placement(),
        val loop: Boolean = true,
        val speed: Float = 1f,
        val volume: Float = 0f,
        val geometry: VideoGeometry = VideoGeometry.STANDARD,
    ) : BackgroundSpec
    data class Slideshow(
        val items: List<AssetRef>,
        val advance: SlideAdvance = SlideAdvance.OPEN,
        val intervalMs: Long = 15_000,
        val crossfadeMs: Long = 350,
        val random: Boolean = false,
        val placement: Placement = Placement(),
    ) : BackgroundSpec
    data class Layers(val layers: List<BackgroundLayer>) : BackgroundSpec
}

data class BackgroundLayer(
    val spec: BackgroundSpec,
    val timing: LayerTiming = LayerTiming(),
    val visible: Boolean = true,
    val z: Int = 0,
    val foreground: Boolean = false,
    val wallpaperDim: Float = 0f,
    val adaptiveDarkening: WallpaperDarkening.Limits? = null,
    val wallpaperTint: Int = 0xff000000.toInt(),
    val imageColorCeiling: Int? = null,
    val shortImageEdgeFadeDp: Float = 0f,
    val extendShortSolidImage: Boolean = false,
)
