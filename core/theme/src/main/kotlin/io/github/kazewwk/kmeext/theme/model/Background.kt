package io.github.kazewwk.kmeext.theme.model

/** 材质类型（第 3.2 节）。设备不支持时 liquid → frosted → 半透明纯色。 */
enum class MaterialType(val key: String) {
    NONE("none"),
    FROSTED("frosted"),
    LIQUID("liquid"),
}

/** `tokens.material.*`。未写的数值取中性默认值。 */
data class Material(
    val type: MaterialType,
    val blur: Float = 0f,
    val tint: StateValue<ThemeColor> = StateValue(ThemeColor.TRANSPARENT),
    val saturation: Float = 1f,
    val refraction: Float = 0f,
    val dispersion: Float = 0f,
    val highlight: Float = 0f,
    val edge: Float = 0f,
    val noise: Float = 0f,
)

enum class ScaleMode(val key: String) {
    CROP("crop"),
    FIT("fit"),
    INSIDE("inside"),
    SCROLL("scroll"),
    STRETCH("stretch"),
    TILE("tile"),
    NONE("none"),
}

/** 对齐方式：`center`、`top`、`bottom`、`left`、`right` 及组合（如 `top-left`）。 */
enum class Alignment(val key: String, val horizontal: Int, val vertical: Int) {
    CENTER("center", 0, 0),
    TOP("top", 0, -1),
    BOTTOM("bottom", 0, 1),
    LEFT("left", -1, 0),
    RIGHT("right", 1, 0),
    TOP_LEFT("top-left", -1, -1),
    TOP_RIGHT("top-right", 1, -1),
    BOTTOM_LEFT("bottom-left", -1, 1),
    BOTTOM_RIGHT("bottom-right", 1, 1);

    companion object {
        fun parse(text: String): Alignment? {
            entries.firstOrNull { it.key == text }?.let { return it }
            val parts = text.split('-')
            if (parts.size != 2) return null
            // 允许 left-top 这类顺序颠倒的写法
            return entries.firstOrNull { it.key == "${parts[1]}-${parts[0]}" }
        }
    }
}

enum class GradientKind(val key: String) {
    LINEAR("linear"),
    RADIAL("radial"),
    SWEEP("sweep"),
}

enum class GradientAnimationMode(val key: String) {
    HUE("hue"),
    SHIFT("shift"),
    BREATHE("breathe"),
}

data class GradientStop(val color: StateValue<ThemeColor>, val position: Float)

data class GradientAnimation(val mode: GradientAnimationMode, val period: Long = 8000)

enum class SlideshowAdvance(val key: String) {
    OPEN("open"),
    INTERVAL("interval"),
    SWIPE("swipe"),
}

enum class SlideshowOrder(val key: String) {
    SEQUENTIAL("sequential"),
    RANDOM("random"),
}

enum class ScrollAnchor(val key: String) { TOP("top"), BOTTOM("bottom") }
enum class BlurMode(val key: String) { DISPLAY("display"), KMEER("kmeer") }
enum class VideoGeometry(val key: String) { STANDARD("standard"), KMEER("kmeer") }

data class SpriteParticles(val spriteScale: Float = 1f)

enum class LayerEnter(val key: String) { NONE("none"), FADE("fade"), RISE("rise") }

data class LayerVisibility(val show: Long = 800, val hide: Long = 200)

data class LayerMotion(
    val enter: LayerEnter = LayerEnter.NONE,
    val enterDuration: Long? = null,
    val visibility: LayerVisibility = LayerVisibility(),
)

/** Background 对象（第 3.3 节）。 */
sealed interface Background {
    val motion: LayerMotion get() = LayerMotion()

    data class Stateful(val states: StateValue<Background>) : Background

    fun forState(state: VisualState): Background? =
        if (this is Stateful) states[state] else this

    data class Color(val color: ThemeColor, override val motion: LayerMotion = LayerMotion()) : Background

    data class Gradient(
        val kind: GradientKind = GradientKind.LINEAR,
        val angle: Float = 0f,
        val stops: List<GradientStop>,
        val animate: GradientAnimation? = null,
        override val motion: LayerMotion = LayerMotion(),
    ) : Background

    data class Image(
        val src: StateValue<AssetRef>,
        val scale: ScaleMode = ScaleMode.CROP,
        val align: Alignment = Alignment.CENTER,
        val blur: Float = 0f,
        val dim: Float = 0f,
        val parallax: Float = 0f,
        val anchor: ScrollAnchor = ScrollAnchor.TOP,
        val follow: Boolean = false,
        override val motion: LayerMotion = LayerMotion(),
        val shortImageAnchor: ScrollAnchor? = null,
        val blurMode: BlurMode = BlurMode.DISPLAY,
        val particles: SpriteParticles? = null,
        val foreground: Boolean = false,
    ) : Background {
        val aboveWallpaperMask: Boolean get() = foreground || particles != null
    }

    data class Animated(
        val src: StateValue<AssetRef>,
        val fps: Int? = null,
        override val motion: LayerMotion = LayerMotion(),
    ) : Background

    data class Video(
        val src: StateValue<AssetRef>,
        val poster: StateValue<AssetRef>? = null,
        val loop: Boolean = true,
        val speed: Float = 1f,
        val scale: ScaleMode = ScaleMode.CROP,
        val align: Alignment = Alignment.CENTER,
        val volume: Float = 0f,
        val anchor: ScrollAnchor = ScrollAnchor.TOP,
        val follow: Boolean = false,
        override val motion: LayerMotion = LayerMotion(),
        val geometry: VideoGeometry = VideoGeometry.STANDARD,
    ) : Background

    data class Slideshow(
        val items: List<StateValue<AssetRef>>,
        val advance: SlideshowAdvance = SlideshowAdvance.INTERVAL,
        val interval: Long = 15000,
        val transition: String = "crossfade",
        val order: SlideshowOrder = SlideshowOrder.SEQUENTIAL,
        override val motion: LayerMotion = LayerMotion(),
    ) : Background

    /** 自下而上叠加，最多 [MAX_LAYERS] 层。 */
    data class Layers(
        val layers: List<Background>,
        override val motion: LayerMotion = LayerMotion(),
    ) : Background

    data class MaterialFill(
        val material: Material,
        override val motion: LayerMotion = LayerMotion(),
    ) : Background

    data object None : Background

    companion object {
        const val MAX_LAYERS: Int = 6
        const val MAX_PARALLAX: Float = 0.15f
    }
}
