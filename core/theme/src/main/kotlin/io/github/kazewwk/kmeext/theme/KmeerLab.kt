package io.github.kazewwk.kmeext.theme

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

/** Manager overrides. A null field inherits the theme value or the Kmeer default. */
@Serializable
data class KmeerLab(
    val blur: Blur? = null,
    val fade: Fade? = null,
    val bubbleMargin: BubbleMargin? = null,
    val topScale: Int? = null,
    val fold: Fold? = null,
    val chat: Chat? = null,
    val egg: Egg? = null,
    val display: Display? = null,
    val rotation: Rotation? = null,
    val experimental: Experimental? = null,
) {
    @Serializable
    data class Blur(val home: Boolean? = null, val chat: Boolean? = null, val side: Boolean? = null, val other: Boolean? = null)

    @Serializable
    data class Fade(val homeTop: Int? = null, val homeBottom: Int? = null, val chatTop: Int? = null, val chatBottom: Int? = null)

    @Serializable
    data class BubbleMargin(val top: Int? = null, val bottom: Int? = null, val left: Int? = null, val right: Int? = null)

    @Serializable
    data class Fold(val cutSize: Int? = null, val initialFold: Boolean? = null, val secondaryFold: Boolean? = null)

    @Serializable
    data class Chat(
        val hidePeerAvatar: Boolean? = null,
        val hideSelfAvatar: Boolean? = null,
        val longPressSendVoice: Boolean? = null,
        val inputHint: String? = null,
    )

    @Serializable
    data class Egg(val enabled: Boolean? = null, val reverse: Boolean? = null, val keywords: List<String>? = null)

    @Serializable
    data class Display(
        val chatBackground: Boolean? = null,
        val cameraEntry: Boolean? = null,
        val pullDownMiniApps: Boolean? = null,
    )

    @Serializable
    data class Rotation(val enabled: Boolean? = null, val intervalHours: Int? = null, val scope: Scope? = null) {
        @Serializable
        enum class Scope {
            @SerialName("module") MODULE,
            @SerialName("all") ALL,
        }
    }

    @Serializable
    data class Experimental(val antiRevoke: Boolean? = null)

    /** Clamp numeric overrides and canonicalize empty sections to null. */
    fun normalized(): KmeerLab = copy(
        blur = blur?.takeUnless { it == Blur() },
        fade = fade?.let {
            Fade(it.homeTop?.coerceIn(0, 300), it.homeBottom?.coerceIn(0, 300),
                it.chatTop?.coerceIn(0, 300), it.chatBottom?.coerceIn(0, 300))
        }?.takeUnless { it == Fade() },
        bubbleMargin = bubbleMargin?.let {
            BubbleMargin(it.top?.coerceIn(-5, 5), it.bottom?.coerceIn(-5, 5),
                it.left?.coerceIn(-5, 5), it.right?.coerceIn(-5, 5))
        }?.takeUnless { it == BubbleMargin() },
        topScale = topScale?.let { (it.coerceIn(0, 150) + 25) / 50 * 50 },
        fold = fold?.copy(cutSize = fold.cutSize?.coerceIn(3, 6))?.takeUnless { it == Fold() },
        chat = chat?.takeUnless { it == Chat() },
        egg = egg?.copy(keywords = egg.keywords?.toList())?.takeUnless { it == Egg() },
        display = display?.takeUnless { it == Display() },
        rotation = rotation?.copy(intervalHours = rotation.intervalHours?.coerceIn(0, 100))?.takeUnless { it == Rotation() },
        experimental = experimental?.takeUnless { it == Experimental() },
    )

    fun toJson(): JsonObject = json.encodeToJsonElement(normalized()).jsonObject

    /** The bundle uses the same field names as local settings. */
    fun toHostJson(): JsonObject = copy(rotation = null).toJson()

    /** Resolve at field granularity, with the supplied theme values taking precedence over Kmeer defaults. */
    fun withDefaults(theme: KmeerLab = KmeerLab()): KmeerLab =
        normalized().over(theme.copy(topScale = null, rotation = null).over(DEFAULTS))

    private fun over(fallback: KmeerLab) = KmeerLab(
        blur = Blur(blur?.home ?: fallback.blur?.home, blur?.chat ?: fallback.blur?.chat,
            blur?.side ?: fallback.blur?.side, blur?.other ?: fallback.blur?.other),
        fade = Fade(fade?.homeTop ?: fallback.fade?.homeTop, fade?.homeBottom ?: fallback.fade?.homeBottom,
            fade?.chatTop ?: fallback.fade?.chatTop, fade?.chatBottom ?: fallback.fade?.chatBottom),
        bubbleMargin = BubbleMargin(
            bubbleMargin?.top ?: fallback.bubbleMargin?.top, bubbleMargin?.bottom ?: fallback.bubbleMargin?.bottom,
            bubbleMargin?.left ?: fallback.bubbleMargin?.left, bubbleMargin?.right ?: fallback.bubbleMargin?.right,
        ),
        topScale = topScale ?: fallback.topScale,
        fold = Fold(fold?.cutSize ?: fallback.fold?.cutSize, fold?.initialFold ?: fallback.fold?.initialFold,
            fold?.secondaryFold ?: fallback.fold?.secondaryFold),
        chat = Chat(chat?.hidePeerAvatar ?: fallback.chat?.hidePeerAvatar, chat?.hideSelfAvatar ?: fallback.chat?.hideSelfAvatar,
            chat?.longPressSendVoice ?: fallback.chat?.longPressSendVoice, chat?.inputHint ?: fallback.chat?.inputHint),
        egg = Egg(egg?.enabled ?: fallback.egg?.enabled, egg?.reverse ?: fallback.egg?.reverse,
            egg?.keywords ?: fallback.egg?.keywords),
        display = Display(
            display?.chatBackground ?: fallback.display?.chatBackground,
            display?.cameraEntry ?: fallback.display?.cameraEntry,
            display?.pullDownMiniApps ?: fallback.display?.pullDownMiniApps,
        ),
        rotation = Rotation(rotation?.enabled ?: fallback.rotation?.enabled, rotation?.intervalHours ?: fallback.rotation?.intervalHours,
            rotation?.scope ?: fallback.rotation?.scope),
        experimental = Experimental(experimental?.antiRevoke ?: fallback.experimental?.antiRevoke),
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        const val DEFAULT_TOP_SCALE = 100

        val DEFAULT_EGG_KEYWORDS: List<String> = listOf(
            "GHS", "ghs", "Ghs", "涩涩", "色色", "彩蛋", "SP", "涩图", "R18", "不可以", "羞羞", "嘿嘿", "开车", "18+", "诱惑", "福利",
        )

        val DEFAULTS = KmeerLab(
            blur = Blur(home = false, chat = false, side = false, other = false),
            fade = Fade(homeTop = 40, homeBottom = 120, chatTop = 160, chatBottom = 120),
            bubbleMargin = BubbleMargin(top = 3, bottom = 3, left = 3, right = 3),
            topScale = DEFAULT_TOP_SCALE,
            fold = Fold(cutSize = 5, initialFold = true, secondaryFold = true),
            chat = Chat(hidePeerAvatar = false, hideSelfAvatar = false, longPressSendVoice = true),
            egg = Egg(enabled = true, reverse = false, keywords = DEFAULT_EGG_KEYWORDS),
            display = Display(chatBackground = true, cameraEntry = true, pullDownMiniApps = false),
            // Kmeer defaults to a sub-hour delay and rotates among all installed themes.
            rotation = Rotation(enabled = false, intervalHours = 0, scope = Rotation.Scope.ALL),
            experimental = Experimental(antiRevoke = false),
        )

        fun fromJson(value: JsonElement?): KmeerLab =
            if (value == null || value == JsonNull) KmeerLab() else json.decodeFromJsonElement<KmeerLab>(value).normalized()

        internal fun fromHostJson(value: JsonElement?): KmeerLab =
            fromJson(if (value is JsonObject) value.without("rotation") else value)
    }
}
