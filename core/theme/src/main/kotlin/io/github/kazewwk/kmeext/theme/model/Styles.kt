package io.github.kazewwk.kmeext.theme.model

import io.github.kazewwk.kmeext.theme.LocalizedText

// ---------------- tokens（第 3.2 节） ----------------

/** `tokens.font`：字符串值为字体素材，另有 `scale` 与 `applyTo`。 */
data class FontSpec(
    /** 字体名 → 素材引用，例如 `default`、`title`。 */
    val faces: Map<String, AssetRef> = emptyMap(),
    val scale: Float = 1f,
    val applyTo: List<String> = emptyList(),
) {
    val default: AssetRef? get() = faces["default"]
    val title: AssetRef? get() = faces["title"]

    companion object {
        val APPLY_TARGETS: Set<String> = setOf("chat", "list", "title", "input")
    }
}

data class Tokens(
    val colors: Map<String, StateValue<ThemeColor>> = emptyMap(),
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
    data class Color(val color: StateValue<ThemeColor>) : Tint
}

/** 分割线：`false` 隐藏、`true` 显示宿主默认、颜色值显示为该颜色。 */
data class Divider(val visible: Boolean, val color: StateValue<ThemeColor>? = null)

// ---------------- surfaces（第 3.4 节） ----------------

data class SurfaceStyle(
    val background: Background? = null,
    val transparent: Boolean? = null,
    val dim: Float? = null,
    val perConversation: Boolean? = null,
    val statusBar: SurfaceStatusBar? = null,
    val logo: StateValue<AssetRef>? = null,
    val loginButton: StateValue<AssetRef>? = null,
    val special: List<SpecialBackground> = emptyList(),
    val specialEnabled: Boolean = true,
    val liveWallpaper: Boolean? = null,
    val persistentBackground: Background? = null,
) {
    companion object {
        const val GLOBAL = "global"

        /** 规范列出的页面键。 */
        val KNOWN_PAGES: Set<String> = setOf(
            "global", "main", "chat", "contacts", "drawer", "settings", "profile", "moments", "discover", "miniapp",
            "splash", "secondary", "other", "channel",
        )
    }
}

data class SurfaceStatusBar(val color: StateValue<ThemeColor>? = null, val icons: BarStyle? = null)

enum class MessageScope(val key: String) { INPUT("input"), RECEIVED("received"), SENT("sent"), ANY("any") }
enum class SpecialDisplay(val key: String) { SWAP("swap"), OVERLAY("overlay") }
enum class KeywordEditMode { APPEND, OVERRIDE }
data class SpecialKeywordEdit(val words: List<String>, val mode: KeywordEditMode = KeywordEditMode.APPEND)

data class SpecialBackground(
    val keywords: List<String>,
    val background: Background,
    val match: String = "contains",
    val duration: Long = 0,
    val scope: MessageScope = MessageScope.ANY,
    val caseSensitive: Boolean = false,
    val display: SpecialDisplay = SpecialDisplay.SWAP,
    val dim: Float? = null,
) {
    fun matches(text: String, received: Boolean): Boolean =
        matches(text, if (received) MessageScope.RECEIVED else MessageScope.SENT)

    fun matches(text: CharSequence, source: MessageScope): Boolean =
        (scope == MessageScope.ANY || scope == source) && match == "contains" &&
            keywords.take(MAX_KEYWORDS * 2).any { it.isNotBlank() && text.contains(it, ignoreCase = !caseSensitive) }

    internal fun withKeywords(edit: SpecialKeywordEdit?): SpecialBackground {
        val defaults = if (edit?.mode == KeywordEditMode.OVERRIDE) emptyList() else keywords.take(MAX_KEYWORDS)
        val custom = edit?.words.orEmpty().asSequence().map(String::trim).filter(String::isNotEmpty)
            .distinctBy { if (caseSensitive) it else it.lowercase() }.take(MAX_KEYWORDS)
        return copy(keywords = (defaults.asSequence() + custom)
            .distinctBy { if (caseSensitive) it else it.lowercase() }.toList())
    }

    companion object {
        const val MAX_GROUPS = 16
        const val MAX_KEYWORDS = 8
    }
}

// ---------------- components（第 3.5 节） ----------------

data class TitleBarStyle(
    val background: Background? = null,
    val textColor: StateValue<ThemeColor>? = null,
    val iconTint: Tint? = null,
    val divider: Divider? = null,
    val linkColor: StateValue<ThemeColor>? = null,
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
    val labelColor: StateValue<ThemeColor>? = null,
    val icons: Map<TabIcon, StateValue<AssetRef>> = emptyMap(),
    val iconTint: Tint? = null,
)

data class SendButtonStyle(val background: Background? = null, val textColor: StateValue<ThemeColor>? = null)

data class InputBarStyle(
    val background: Background? = null,
    val fieldBackground: Background? = null,
    val fieldRadius: Float? = null,
    val textColor: StateValue<ThemeColor>? = null,
    val hintColor: StateValue<ThemeColor>? = null,
    val iconTint: Tint? = null,
    val sendButton: SendButtonStyle? = null,
    val buttonsBackground: Background? = null,
)

/** 单侧气泡。`image` 优先于 `background`；普通图片需要 `insets`。 */
data class BubbleStyle(
    val image: StateValue<AssetRef>? = null,
    val pressedImage: AssetRef? = null,
    val insets: Insets? = null,
    val background: Background? = null,
    val radius: Float? = null,
    val textColor: StateValue<ThemeColor>? = null,
    val linkColor: StateValue<ThemeColor>? = null,
    val padding: Insets? = null,
    val maxWidthRatio: Float? = null,
    val autoNinePatch: Boolean = false,
    val drawableInset: Insets? = null,
    val imageDim: Float = 0f,
) {
    fun imageFor(state: VisualState): AssetRef? =
        if (state == VisualState.PRESSED) pressedImage ?: image?.get(state) else image?.get(state)
}

data class BubbleSetStyle(
    val self: BubbleStyle? = null,
    val peer: BubbleStyle? = null,
    val applyTo: List<String>? = null,
) {
    companion object {
        val APPLY_TARGETS: Set<String> = setOf("text", "reply", "link", "voice")
    }
}

enum class AvatarShape(val key: String) {
    CIRCLE("circle"),
    SQUIRCLE("squircle"),
    ROUNDED("rounded"),
    SQUARE("square"),
}

data class Border(val width: Float, val color: StateValue<ThemeColor>)

data class AvatarStyle(
    val shape: AvatarShape? = null,
    val radius: Float? = null,
    val border: Border? = null,
    val frame: StateValue<AssetRef>? = null,
    val frameInset: Float? = null,
)

data class ListItemStyle(
    val background: Background? = null,
    val pressedColor: StateValue<ThemeColor>? = null,
    val divider: Divider? = null,
    val titleColor: StateValue<ThemeColor>? = null,
    val subtitleColor: StateValue<ThemeColor>? = null,
    val card: ListCardStyle? = null,
    val timeColor: StateValue<ThemeColor>? = null,
    val timeBackground: Background? = null,
    val contentColor: StateValue<ThemeColor>? = null,
    val extraColor: StateValue<ThemeColor>? = null,
    val badge: BadgeStyle? = null,
    val tag: TagStyle? = null,
    val swipe: SwipeStyle? = null,
    val pinnedBackground: Background? = null,
    val timeDivider: Background? = null,
    val messageBoxBackground: Background? = null,
)

data class CardStyle(val background: Background? = null, val radius: Float? = null)

data class SearchBarStyle(
    val left: Background? = null,
    val center: Background? = null,
    val right: Background? = null,
)

data class DialogStyle(
    val background: Background? = null,
    val radius: Float? = null,
    val divider: Background? = null,
    val titleColor: StateValue<ThemeColor>? = null,
    val contentColor: StateValue<ThemeColor>? = null,
    val buttonTextColor: StateValue<ThemeColor>? = null,
    val button: Background? = null,
    val buttons: List<Background?> = emptyList(),
) {
    fun buttonAt(index: Int): Background? = buttons.getOrNull(index) ?: button

    companion object {
        const val MAX_BUTTONS = 4
    }
}

data class BadgeStyle(
    val color: StateValue<ThemeColor>? = null,
    val textColor: StateValue<ThemeColor>? = null,
    val mutedColor: StateValue<ThemeColor>? = null,
    val mutedTextColor: StateValue<ThemeColor>? = null,
)

data class ListCardStyle(val background: Background? = null, val inset: Insets? = null)

data class VisualStyle(val background: Background? = null, val textColor: StateValue<ThemeColor>? = null)

data class TagStyle(
    val text: LocalizedText? = null,
    val textColor: StateValue<ThemeColor>? = null,
    val background: Background? = null,
)

data class SwipeStyle(val delete: VisualStyle? = null, val markUnread: VisualStyle? = null, val pin: VisualStyle? = null)

data class ChatTitleStyle(
    val textColor: StateValue<ThemeColor>? = null,
    val nickname: StateValue<ThemeColor>? = null,
    val nicknameExtra: StateValue<ThemeColor>? = null,
    val linkColor: StateValue<ThemeColor>? = null,
)

data class ChatTipsStyle(val unread: VisualStyle? = null, val newMessage: VisualStyle? = null)

data class InputFieldStyle(
    val background: Background? = null,
    val textColor: StateValue<ThemeColor>? = null,
    val hintColor: StateValue<ThemeColor>? = null,
    val hintText: LocalizedText? = null,
)

data class ContactsStyle(val itemTextColor: StateValue<ThemeColor>? = null, val topCard: VisualStyle? = null)

data class DrawerPanelStyle(
    val profileCard: Background? = null,
    val menuBackgrounds: List<Background?> = emptyList(),
    val menuTextColor: StateValue<ThemeColor>? = null,
    val nameTextColor: StateValue<ThemeColor>? = null,
    val bottomBar: Background? = null,
    val foregroundStart: Background? = null,
    val foregroundEnd: Background? = null,
    val profileCardTop: Background? = null,
    val profileCardBottom: Background? = null,
    val menuDivider: Background? = null,
    val menuCardBackground: Background? = null,
    val lowerPanelBackground: Background? = null,
    val footerLeftBackground: Background? = null,
    val footerRightBackground: Background? = null,
    val actions: Map<String, VisualStyle> = emptyMap(),
    val signatureTextColor: StateValue<ThemeColor>? = null,
    val illustrationCaption: String? = null,
    val alternateIllustrationCaption: String? = null,
    val illustrationLabel: VisualStyle? = null,
    val sectionTitle: String? = null,
    val sectionTitleColor: StateValue<ThemeColor>? = null,
    val menuBacking: Background? = null,
)

data class ItemPageStyle(val itemBackground: Background? = null)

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
    val popupMenu: VisualStyle? = null,
    val chatTitle: ChatTitleStyle? = null,
    val chatTips: ChatTipsStyle? = null,
    val messageMenu: VisualStyle? = null,
    val morePanel: VisualStyle? = null,
    val inputField: InputFieldStyle? = null,
    val contacts: ContactsStyle? = null,
    val drawerPanel: DrawerPanelStyle? = null,
    val settingsPage: ItemPageStyle? = null,
    val secondary: ItemPageStyle? = null,
    val searchBar: SearchBarStyle? = null,
) {
    companion object {
        val KEYS: Set<String> = setOf(
            "titleBar", "tabBar", "inputBar", "bubble", "avatar", "listItem", "card", "dialog", "badge", "statusBar", "navBar",
            "popupMenu", "chatTitle", "chatTips", "messageMenu", "morePanel", "inputField", "contacts", "drawerPanel",
            "settingsPage", "secondary", "searchBar",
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
    FLOAT("float"),
    CUSTOM("custom"),
}

enum class ParticleLayer(val key: String) { BACK("back"), FRONT("front") }

data class ParticleEffect(
    val preset: ParticlePreset = ParticlePreset.CUSTOM,
    val surfaces: List<String> = emptyList(),
    val layer: ParticleLayer = ParticleLayer.BACK,
    val count: Int = 24,
    val sprites: List<StateValue<AssetRef>> = emptyList(),
    val size: FloatRange = FloatRange(8f, 16f),
    val speed: FloatRange = FloatRange(20f, 60f),
    val direction: Float = 90f,
    val spread: Float = 30f,
    val rotation: Boolean = false,
    val wind: Float = 0f,
    val alpha: FloatRange = FloatRange(1f, 1f),
    val fps: Int = 30,
    val sensor: ParticleSensor = ParticleSensor.NONE,
    val relativeScale: FloatRange? = if (preset == ParticlePreset.FLOAT) FloatRange(0.2f, 1f) else null,
) {
    companion object {
        const val MIN_COUNT = 1
        const val MAX_COUNT = 200
        const val MIN_FPS = 1
        const val MAX_FPS = 60
    }
}

enum class ParticleSensor(val key: String) { NONE("none"), GYRO("gyro") }

data class PressEffect(val scale: Float = 0.97f, val duration: Int = 120)

enum class BurstTrigger(val key: String) { TAP("tap"), LONGPRESS("longpress"), SEND("send") }

data class BurstEffect(
    val sprites: List<StateValue<AssetRef>> = emptyList(),
    val count: Int = 8,
    val surfaces: List<String> = emptyList(),
    val trigger: BurstTrigger = BurstTrigger.TAP,
)

data class TouchEffects(
    val ripple: StateValue<ThemeColor>? = null,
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

data class LiveWallpaperLayer(val src: StateValue<AssetRef>, val depth: Float)

enum class WallpaperSensor(val key: String) { GYRO("gyro"), SCROLL("scroll"), NONE("none") }

data class LiveWallpaper(
    val layers: List<LiveWallpaperLayer> = emptyList(),
    val sensor: WallpaperSensor = WallpaperSensor.GYRO,
)

enum class AudioEvent(val key: String) {
    RING_1("ring.1"), RING_10000("ring.10000"), RING_10001("ring.10001"), RING_10002("ring.10002"),
}

data class Effects(
    val particles: List<ParticleEffect> = emptyList(),
    val touch: TouchEffects? = null,
    val transition: TransitionEffect? = null,
    val listAnimation: ListAnimation? = null,
    val liveWallpaper: LiveWallpaper? = null,
    val audio: Map<AudioEvent, AssetRef> = emptyMap(),
) {
    companion object {
        val KEYS: Set<String> = setOf("particles", "touch", "transition", "listAnimation", "liveWallpaper", "audio")
    }
}
