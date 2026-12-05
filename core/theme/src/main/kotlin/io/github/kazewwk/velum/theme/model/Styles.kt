package io.github.kazewwk.velum.theme.model

// ---------------- tokens（第 3.2 节） ----------------

/** `tokens.font`：字符串值为字体素材，另有 `scale` 与 `applyTo`。 */
data class FontSpec(
    /** 字体名 → 素材引用，例如 `default`、`title`。 */
    val faces: Map<String, String> = emptyMap(),
    val scale: Float = 1f,
    val applyTo: List<String> = emptyList(),
) {
    val default: String? get() = faces["default"]
    val title: String? get() = faces["title"]

    companion object {
        val APPLY_TARGETS: Set<String> = setOf("chat", "list", "title", "input")
    }
}

data class Tokens(
    val colors: Map<String, ThemeColor> = emptyMap(),
    val radius: Map<String, Float> = emptyMap(),
    val font: FontSpec? = null,
    val materials: Map<String, Material> = emptyMap(),
) {
    companion object {
        /** 引擎识别的标准颜色键（第 6 节）。 */
        val STANDARD_COLORS: List<String> = listOf(
            "primary", "onPrimary", "surface", "surfaceVariant", "textPrimary", "textSecondary",
            "textOnBubbleSelf", "textOnBubblePeer", "link", "divider", "badge", "icon", "iconSelected", "background",
        )
    }
}

// ---------------- 通用小结构 ----------------

/** `[l, t, r, b]`。 */
data class Insets(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** `[min, max]`。 */
data class FloatRange(val min: Float, val max: Float)

/** 图标着色：`"none"` 表示保留原色。 */
sealed interface Tint {
    data object None : Tint
    data class Color(val color: ThemeColor) : Tint
}

/** 分割线：`false` 隐藏、`true` 显示宿主默认、颜色值显示为该颜色。 */
data class Divider(val visible: Boolean, val color: ThemeColor? = null)

data class StateColors(val normal: ThemeColor? = null, val selected: ThemeColor? = null)

data class StateIcons(val normal: String? = null, val selected: String? = null)

// ---------------- surfaces（第 3.4 节） ----------------

data class SurfaceStyle(
    val background: Background? = null,
    val transparent: Boolean? = null,
    val dim: Float? = null,
    val perConversation: Boolean? = null,
) {
    companion object {
        const val GLOBAL = "global"

        /** 规范列出的页面键。 */
        val KNOWN_PAGES: Set<String> = setOf(
            "global", "main", "chat", "contacts", "drawer", "settings", "profile", "moments", "discover", "miniapp",
        )
    }
}

// ---------------- components（第 3.5 节） ----------------

data class TitleBarStyle(
    val background: Background? = null,
    val textColor: ThemeColor? = null,
    val iconTint: Tint? = null,
    val divider: Divider? = null,
)

enum class TabBarStyleKind(val key: String) { DOCKED("docked"), FLOATING("floating") }

enum class TabIcon(val key: String) {
    MESSAGE("message"),
    CONTACTS("contacts"),
    DISCOVER("discover"),
    ME("me"),
    CHANNEL("channel"),
    VIDEO("video"),
}

data class TabBarStyle(
    val background: Background? = null,
    val style: TabBarStyleKind? = null,
    val radius: Float? = null,
    val margin: Insets? = null,
    val labelColor: StateColors? = null,
    val icons: Map<TabIcon, StateIcons> = emptyMap(),
    val iconTint: Tint? = null,
)

data class SendButtonStyle(val background: Background? = null, val textColor: ThemeColor? = null)

data class InputBarStyle(
    val background: Background? = null,
    val fieldBackground: Background? = null,
    val fieldRadius: Float? = null,
    val textColor: ThemeColor? = null,
    val hintColor: ThemeColor? = null,
    val iconTint: Tint? = null,
    val sendButton: SendButtonStyle? = null,
)

/** 单侧气泡。`image` 优先于 `background`；普通图片需要 `insets`。 */
data class BubbleStyle(
    val image: String? = null,
    val insets: Insets? = null,
    val background: Background? = null,
    val radius: Float? = null,
    val textColor: ThemeColor? = null,
    val linkColor: ThemeColor? = null,
    val padding: Insets? = null,
    val maxWidthRatio: Float? = null,
) {
    val isNinePatch: Boolean get() = image?.lowercase()?.endsWith(".9.png") == true
}

data class BubbleSetStyle(
    val self: BubbleStyle? = null,
    val peer: BubbleStyle? = null,
    val applyTo: List<String>? = null,
) {
    companion object {
        val APPLY_TARGETS: Set<String> = setOf("text", "reply", "link")
    }
}

enum class AvatarShape(val key: String) {
    CIRCLE("circle"),
    SQUIRCLE("squircle"),
    ROUNDED("rounded"),
    SQUARE("square"),
}

data class Border(val width: Float, val color: ThemeColor)

data class AvatarStyle(
    val shape: AvatarShape? = null,
    val radius: Float? = null,
    val border: Border? = null,
    val frame: String? = null,
    val frameInset: Float? = null,
)

data class ListItemStyle(
    val background: Background? = null,
    val pressedColor: ThemeColor? = null,
    val divider: Divider? = null,
    val titleColor: ThemeColor? = null,
    val subtitleColor: ThemeColor? = null,
)

data class CardStyle(val background: Background? = null, val radius: Float? = null)

data class DialogStyle(val background: Background? = null, val radius: Float? = null)

data class BadgeStyle(val color: ThemeColor? = null, val textColor: ThemeColor? = null)

enum class BarStyle(val key: String) { AUTO("auto"), LIGHT("light"), DARK("dark") }

data class SystemBarStyle(val style: BarStyle? = null, val background: Background? = null)

data class Components(
    val titleBar: TitleBarStyle? = null,
    val tabBar: TabBarStyle? = null,
    val inputBar: InputBarStyle? = null,
    val bubble: BubbleSetStyle? = null,
    val avatar: AvatarStyle? = null,
    val listItem: ListItemStyle? = null,
    val card: CardStyle? = null,
    val dialog: DialogStyle? = null,
    val badge: BadgeStyle? = null,
    val statusBar: SystemBarStyle? = null,
    val navBar: SystemBarStyle? = null,
) {
    companion object {
        val KEYS: Set<String> = setOf(
            "titleBar", "tabBar", "inputBar", "bubble", "avatar", "listItem", "card", "dialog", "badge", "statusBar", "navBar",
        )
    }
}

// ---------------- effects（第 3.6 节） ----------------

enum class ParticlePreset(val key: String) {
    SNOW("snow"),
    SAKURA("sakura"),
    RAIN("rain"),
    BUBBLES("bubbles"),
    STARS("stars"),
    FIREFLIES("fireflies"),
    CONFETTI("confetti"),
    CUSTOM("custom"),
}

enum class ParticleLayer(val key: String) { BACK("back"), FRONT("front") }

data class ParticleEffect(
    val preset: ParticlePreset = ParticlePreset.CUSTOM,
    val surfaces: List<String> = emptyList(),
    val layer: ParticleLayer = ParticleLayer.BACK,
    val count: Int = 24,
    val sprites: List<String> = emptyList(),
    val size: FloatRange = FloatRange(8f, 16f),
    val speed: FloatRange = FloatRange(20f, 60f),
    val direction: Float = 90f,
    val spread: Float = 30f,
    val rotation: Boolean = false,
    val wind: Float = 0f,
    val alpha: FloatRange = FloatRange(1f, 1f),
    val fps: Int = 30,
) {
    companion object {
        const val MIN_COUNT = 1
        const val MAX_COUNT = 200
        const val MIN_FPS = 1
        const val MAX_FPS = 60
    }
}

data class PressEffect(val scale: Float = 0.97f, val duration: Int = 120)

enum class BurstTrigger(val key: String) { TAP("tap"), LONGPRESS("longpress"), SEND("send") }

data class BurstEffect(
    val sprites: List<String> = emptyList(),
    val count: Int = 8,
    val surfaces: List<String> = emptyList(),
    val trigger: BurstTrigger = BurstTrigger.TAP,
)

data class TouchEffects(
    val ripple: ThemeColor? = null,
    val press: PressEffect? = null,
    val burst: BurstEffect? = null,
)

enum class TransitionEnter(val key: String) {
    NONE("none"),
    FADE("fade"),
    SLIDE("slide"),
    ZOOM("zoom"),
    BLUR_REVEAL("blurReveal"),
}

data class TransitionEffect(
    val enter: TransitionEnter = TransitionEnter.NONE,
    val duration: Int = 280,
    val interpolator: String = "emphasized",
)

enum class ListAnimationType(val key: String) { NONE("none"), FADE_UP("fadeUp"), SCALE("scale") }

data class ListAnimation(
    val type: ListAnimationType = ListAnimationType.NONE,
    val duration: Int = 220,
    val stagger: Int = 24,
)

data class LiveWallpaperLayer(val src: String, val depth: Float)

enum class WallpaperSensor(val key: String) { GYRO("gyro"), SCROLL("scroll"), NONE("none") }

data class LiveWallpaper(
    val layers: List<LiveWallpaperLayer> = emptyList(),
    val sensor: WallpaperSensor = WallpaperSensor.GYRO,
)

data class Effects(
    val particles: List<ParticleEffect> = emptyList(),
    val touch: TouchEffects? = null,
    val transition: TransitionEffect? = null,
    val listAnimation: ListAnimation? = null,
    val liveWallpaper: LiveWallpaper? = null,
) {
    companion object {
        val KEYS: Set<String> = setOf("particles", "touch", "transition", "listAnimation", "liveWallpaper")
    }
}
