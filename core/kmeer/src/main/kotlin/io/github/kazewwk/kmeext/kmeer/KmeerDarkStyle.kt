package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val body = ThemeColor.parse("#F3F1F6")
private val secondary = ThemeColor.parse("#C9C4D2")
private val muted = ThemeColor.parse("#9C96A8")

/** Builds a palette without reusing the colors or art of the light component surfaces. */
internal fun kmeerDarkStyle(
    light: JsonObject, masks: Map<String, Double>, themeHue: ThemeColor, wallpaperColors: List<ThemeColor>,
): JsonObject = buildJsonObject {
    fun shade(lightness: Double, alpha: Int = 255): ThemeColor {
        val color = ColorContrast.withHsl(themeHue, .18, lightness)
        return ThemeColor.argb(alpha, color.red, color.green, color.blue)
    }
    val canvas = shade(.10)
    val backgrounds = wallpaperColors + canvas
    val inks = listOf(body, secondary, muted)
    val panelAlphas = listOf(204, 184, 255)
    val lightness = if (panelAlphas.all { alpha ->
        val panel = shade(.16, alpha)
        backgrounds.all { backdrop ->
            val surface = ColorContrast.composite(panel, backdrop)
            inks.all { ColorContrast.ratio(it, surface) >= 4.5 }
        }
    }) .16 else .13
    put("tokens", buildJsonObject {
        put("color", buildJsonObject {
            put("background", canvas.toHex())
            val panel = shade(lightness, 204).toHex()
            put("surface", panel)
            put("surfaceVariant", panel)
            put("chrome", shade(lightness, 184).toHex())
            put("divider", shade(.28, 153).toHex())
            put("textPrimary", body.toHex())
            put("textSecondary", secondary.toHex())
            put("textTertiary", muted.toHex())
            put("textOnBubbleSelf", body.toHex())
            put("textOnBubblePeer", body.toHex())
        })
    })

    val surfaces = (light["surfaces"] as? JsonObject).orEmpty()
    put("surfaces", buildJsonObject {
        for (page in SurfaceStyle.KNOWN_PAGES) {
            val dim = masks[page] ?: .40
            put(page, buildJsonObject {
                put("dim", dim)
                if (page == "global") {
                    put("background", "@color/background")
                    put("transparent", true)
                    put("statusBar", buildJsonObject { put("icons", "light") })
                }
                val original = surfaces[page] as? JsonObject
                if ((original?.get("statusBar") as? JsonObject)?.containsKey("color") == true) {
                    put("statusBar", buildJsonObject {
                        put("color", "@color/chrome")
                        val icons = (original["statusBar"] as? JsonObject)?.get("icons")
                        if (page in setOf("other", "secondary") && icons != null) put("icons", icons)
                        else put("icons", "light")
                    })
                }
                (original?.get("special") as? JsonArray)?.let { triggers ->
                    put("special", JsonArray(triggers.map { trigger ->
                        val rule = trigger as? JsonObject ?: return@map trigger
                        JsonObject(rule + ("dim" to JsonPrimitive(masks["special"] ?: dim)))
                    }))
                }
            })
        }
    })

    val components = (light["components"] as? JsonObject).orEmpty()
    val dark = darkComponents(components).toMutableMap()
    fun update(key: String, vararg additions: Pair<String, JsonElement>) {
        dark[key] = JsonObject((dark[key] as? JsonObject).orEmpty() + additions)
    }
    update("titleBar", "background" to chrome, "textColor" to primaryText)
    val tabs = (components["tabBar"] as? JsonObject).orEmpty()
    fun darkTabColor(key: String) = (tabs[key] as? JsonObject)?.takeIf { "selected" in it }
        ?.let { JsonObject(it + ("normal" to primaryText)) }
    update("tabBar", "background" to chrome, "labelColor" to (darkTabColor("labelColor") ?: primaryText))
    darkTabColor("iconTint")?.let { update("tabBar", "iconTint" to it) }
    update("chatTitle", "textColor" to primaryText, "nicknameExtra" to secondaryText)
    (dark["chatTitle"] as? JsonObject)?.let { dark["chatTitle"] = JsonObject(it - "nickname") }
    update("card", "background" to surface)
    update("listItem",
        "card" to JsonObject(mapOf("background" to surface)),
        "divider" to divider, "titleColor" to primaryText, "subtitleColor" to secondaryText,
        "contentColor" to secondaryText, "timeColor" to mutedText,
    )
    if ((components["listItem"] as? JsonObject)?.containsKey("pinnedBackground") == true) {
        update("listItem", "pinnedBackground" to surface)
    }
    update("inputBar", "background" to surface, "fieldBackground" to surface, "textColor" to primaryText, "hintColor" to mutedText)
    update("inputField", "background" to surface, "textColor" to primaryText, "hintColor" to mutedText)
    val search = (components["searchBar"] as? JsonObject).orEmpty()
    val searchEnds = listOf("left", "right").mapNotNull { end -> search[end]?.let { end to darkFill(it) } }
    update("searchBar", "center" to surface, *searchEnds.toTypedArray())
    update("settingsPage", "itemBackground" to surface)
    update("secondary", "itemBackground" to surface)

    val bubble = (dark["bubble"] as? JsonObject).orEmpty().toMutableMap()
    for (side in listOf("self", "peer")) {
        val style = (bubble[side] as? JsonObject).orEmpty()
        val normal = (components["bubble"] as? JsonObject)?.get(side) as? JsonObject
        val hasImage = normal?.get("image")?.let { it != JsonNull } == true
        bubble[side] = if (hasImage) JsonObject(style - "textColor")
            else JsonObject(style + mapOf("background" to surface, "textColor" to primaryText))
    }
    dark["bubble"] = JsonObject(bubble)
    put("components", JsonObject(dark))
}

private val surface = JsonPrimitive("@color/surface")
private val chrome = JsonPrimitive("@color/chrome")
private val divider = JsonPrimitive("@color/divider")
private val primaryText = JsonPrimitive("@color/textPrimary")
private val secondaryText = JsonPrimitive("@color/textSecondary")
private val mutedText = JsonPrimitive("@color/textTertiary")

private val fillKeys = setOf(
    "background", "fieldBackground", "timeBackground", "buttonsBackground", "itemBackground",
    "menuBackgrounds", "profileCard", "bottomBar", "buttons", "profileCardTop", "profileCardBottom",
)
private val textKeys = setOf(
    "textColor", "titleColor", "nickname", "nameTextColor", "menuTextColor", "itemTextColor", "buttonTextColor",
)

private fun darkComponents(light: Map<String, JsonElement>, preserveFill: Boolean = false): JsonObject = buildJsonObject {
    for ((key, value) in light) {
        val dark = when {
            key in textKeys -> primaryText
            key in setOf("subtitleColor", "contentColor", "extraColor", "nicknameExtra") -> secondaryText
            key in setOf("hintColor", "timeColor", "mutedTextColor") -> mutedText
            key in setOf("divider", "timeDivider", "menuDivider") -> divider
            key == "pressedColor" || key == "bottomBar" -> chrome
            key in fillKeys && !preserveFill -> darkFill(value)
            value is JsonObject && key !in fillKeys -> darkComponents(value, preserveFill = key == "tag").takeIf { it.isNotEmpty() }
            else -> null
        }
        if (dark != null) put(key, dark)
    }
}

private fun darkFill(value: JsonElement): JsonElement = when {
    value is JsonArray -> JsonArray(value.map(::darkFill))
    value == JsonNull || value == JsonPrimitive("none") -> value
    else -> surface
}
