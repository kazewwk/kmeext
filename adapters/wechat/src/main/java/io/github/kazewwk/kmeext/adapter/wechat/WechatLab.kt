package io.github.kazewwk.kmeext.adapter.wechat

import io.github.kazewwk.kmeext.engine.usesKmeerWechatLayout
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.BlurMode
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.SpecialBackground
import io.github.kazewwk.kmeext.theme.model.SpecialDisplay
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import kotlinx.serialization.json.JsonObject

internal fun SurfaceStyle.withKmeerWechatDarkEgg(light: ThemeView?): SurfaceStyle {
    if (light == null || !light.model.usesKmeerWechatLayout()) return this
    val source = light.model.surface("chat")
    if (source.special.isEmpty()) return this
    val dim = special.firstNotNullOfOrNull { it.dim } ?: this.dim
    // Kmeer uses a single set of keywords and artwork across modes. Keep the dark backdrop dim.
    val rules = source.special.map { rule ->
        special.firstOrNull { it.keywords == rule.keywords && it.background == rule.background }
            ?: rule.copy(dim = dim ?: rule.dim)
    }
    return copy(special = rules, specialEnabled = specialEnabled && source.specialEnabled)
}

internal fun KmeerLab.applyWechatSurface(page: String, theme: ThemeView, style: SurfaceStyle): SurfaceStyle {
    val blurEnabled = when (page) {
        "main" -> blur?.home
        "chat" -> blur?.chat
        else -> blur?.other
    }
    if (page != "chat") return style.copy(background = style.background.withWechatBlur(blurEnabled))
    if (display?.chatBackground == false) return style.nativeWechatChat()

    var background = style.background
    if (background == Background.None && display?.chatBackground == true) {
        val chat = (theme.json["surfaces"] as? JsonObject)?.get("chat") as? JsonObject
        if (chat != null && "backgroundVisible" in chat) {
            val restored = JsonObject(mapOf("surfaces" to JsonObject(mapOf(
                "chat" to JsonObject(chat - "backgroundVisible"),
            ))))
            background = ThemeModel.parse(restored).surface("chat").background ?: background
        }
    }
    val enabled = egg?.enabled ?: style.specialEnabled
    var rules = style.special.takeIf { enabled }.orEmpty()
    val eggImage = rules.firstOrNull { it.display == SpecialDisplay.SWAP }?.background
    egg?.keywords?.let { words ->
        val keywords = words.map(String::trim).filter(String::isNotEmpty).distinct()
            .take(SpecialBackground.MAX_GROUPS * SpecialBackground.MAX_KEYWORDS)
        rules = rules.distinctBy { it.copy(keywords = emptyList()) }.flatMap { rule ->
            keywords.chunked(SpecialBackground.MAX_KEYWORDS).map { rule.copy(keywords = it) }
        }.take(SpecialBackground.MAX_GROUPS)
    }
    if (egg?.reverse == true && background != null && background != Background.None && eggImage != null) {
        val normal = background
        rules = rules.map { rule ->
            if (rule.display == SpecialDisplay.SWAP && rule.background == eggImage) rule.copy(background = normal)
            else rule
        }
        background = eggImage
    }
    return style.copy(
        background = background.withWechatBlur(blurEnabled),
        specialEnabled = enabled,
        special = rules.map { it.copy(background = it.background.withWechatBlur(blurEnabled) ?: it.background) },
    )
}

internal fun SurfaceStyle.nativeWechatChat() = copy(
    background = Background.None, transparent = false, special = emptyList(), specialEnabled = false, liveWallpaper = false,
)

private fun Background?.withWechatBlur(enabled: Boolean?): Background? {
    if (enabled == null) return this
    return when (this) {
        is Background.Image -> if (aboveWallpaperMask) this else
            copy(blur = 0f, blurMode = if (enabled) BlurMode.KMEER else BlurMode.DISPLAY)
        is Background.Layers -> copy(layers = layers.mapNotNull { it.withWechatBlur(enabled) })
        is Background.Stateful -> copy(states = states.copy(
            normal = states.normal.withWechatBlur(enabled),
            pressed = states.pressed.withWechatBlur(enabled),
            selected = states.selected.withWechatBlur(enabled),
            disabled = states.disabled.withWechatBlur(enabled),
        ))
        else -> this
    }
}

internal fun KmeerLab.BubbleMargin?.wechatInsets(theme: Insets?): Insets? {
    if (this == null) return theme
    val fallback = checkNotNull(KmeerLab.DEFAULTS.bubbleMargin)
    return Insets(
        left?.toFloat() ?: theme?.left ?: checkNotNull(fallback.left).toFloat(),
        top?.toFloat() ?: theme?.top ?: checkNotNull(fallback.top).toFloat(),
        right?.toFloat() ?: theme?.right ?: checkNotNull(fallback.right).toFloat(),
        bottom?.toFloat() ?: theme?.bottom ?: checkNotNull(fallback.bottom).toFloat(),
    )
}
