package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.JsonMerge
import io.github.kazewwk.velum.theme.model.ColorContrast
import io.github.kazewwk.velum.theme.model.ThemeColor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

private val baseSurface = ThemeColor.parse("#171B23")

/** Build only dark overrides, so a child can still inherit artwork and unrelated slots. */
internal fun kmeerDarkStyle(light: JsonObject, masks: Map<String, Double>, base: Boolean): JsonObject = buildJsonObject {
    val palette = (light["tokens"] as? JsonObject)?.get("color") as? JsonObject
    val surface = palette?.get("surface")?.color()?.let { darkColor(it, .14, true) } ?: baseSurface
    val text = ThemeColor.parse("#F1F3F7")
    val secondary = ThemeColor.parse("#CED5E2")
    if (base) put("tokens", buildJsonObject {
        put("color", buildJsonObject {
            put("surface", surface.toHex())
            put("surfaceVariant", darkColor(surface, .20, true).toHex())
            put("background", darkColor(surface, .08, true).toHex())
            put("textPrimary", text.toHex())
            put("textSecondary", secondary.toHex())
            put("textOnBubbleSelf", text.toHex())
            put("textOnBubblePeer", text.toHex())
        })
    })

    (light["surfaces"] as? JsonObject)?.let { styles ->
        put("surfaces", JsonObject(styles.mapNotNull { (page, raw) ->
            val original = raw as? JsonObject ?: return@mapNotNull null
            val dim = masks[page] ?: .40
            val override = buildJsonObject {
                if ("background" in original) put("dim", dim)
                (original["statusBar"] as? JsonObject)?.let {
                    put("statusBar", buildJsonObject {
                        put("icons", "light")
                        it["color"]?.let { value -> put("color", shade(value, .18, true)) }
                    })
                }
                (original["special"] as? JsonArray)?.let { triggers ->
                    put("special", JsonArray(triggers.map { trigger ->
                        val rule = trigger as? JsonObject ?: return@map trigger
                        val scene = rule["background"] as? JsonObject ?: return@map trigger
                        JsonObject(rule + ("background" to JsonObject(scene + ("dim" to JsonPrimitive(masks["special"] ?: dim)))))
                    }))
                }
            }
            if (override.isEmpty()) null else page to override
        }.toMap()))
    }

    val components = light["components"] as? JsonObject ?: JsonObject(emptyMap())
    val dark = darkComponents(components, surface).toMutableMap()
    if (base) {
        val title = (dark["titleBar"] as? JsonObject).orEmpty().toMutableMap()
        if ("background" !in title) title["background"] = JsonPrimitive(darkColor(surface, .17, true).toHex())
        if ("textColor" !in title) title["textColor"] = JsonPrimitive(text.toHex())
        dark["titleBar"] = JsonObject(title)
        val chat = (dark["chatTitle"] as? JsonObject).orEmpty().toMutableMap()
        if ("textColor" !in chat) chat["textColor"] = JsonPrimitive(text.toHex())
        if ("nickname" !in chat) chat["nickname"] = JsonPrimitive(text.toHex())
        dark["chatTitle"] = JsonObject(chat)
        val bubble = (dark["bubble"] as? JsonObject).orEmpty().toMutableMap()
        for (side in listOf("self", "peer")) {
            val style = (bubble[side] as? JsonObject).orEmpty().toMutableMap()
            if ("textColor" !in style) style["textColor"] = JsonPrimitive(text.toHex())
            bubble[side] = JsonObject(style)
        }
        dark["bubble"] = JsonObject(bubble)
    }
    put("components", JsonObject(dark))
}

private val textKeys = setOf(
    "textColor", "titleColor", "subtitleColor", "contentColor", "extraColor", "timeColor", "hintColor",
    "linkColor", "labelColor", "nickname", "nicknameExtra", "mutedTextColor", "nameTextColor",
    "menuTextColor", "itemTextColor", "buttonTextColor",
)
private val fillKeys = setOf(
    "background", "fieldBackground", "timeBackground", "buttonsBackground", "itemBackground",
    "menuBackgrounds", "profileCard", "bottomBar", "buttons", "profileCardTop", "profileCardBottom",
)

private fun darkComponents(light: JsonObject, surface: ThemeColor): JsonObject = buildJsonObject {
    for ((key, value) in light) {
        val dark = when {
            key in textKeys -> lightText(value, surface)
            key in fillKeys -> darkFill(value)
            key == "pressedColor" -> shade(value, .28, false)
            value is JsonObject -> darkComponents(value, surface).takeIf { it.isNotEmpty() }
            else -> null
        }
        if (dark != null) put(key, dark)
    }
    if ("image" in light && light["image"] !is JsonNull) put("imageDim", .70)
}

private fun lightText(value: JsonElement, surface: ThemeColor): JsonElement = when (value) {
    is JsonObject -> JsonObject(value.mapValues { lightText(it.value, surface) })
    else -> value.color()?.let { original ->
        val pale = ColorContrast.lightness(ThemeColor(original.argb or (0xff shl 24)), .92)
        JsonPrimitive((ColorContrast.adjust(pale, surface, 4.5) ?: ThemeColor.WHITE).toHex())
    } ?: value
}

private fun darkFill(value: JsonElement): JsonElement = when {
    value is JsonArray -> JsonArray(value.map(::darkFill))
    value is JsonObject && value["type"] == JsonPrimitive("image") -> JsonObject(value + ("dim" to JsonPrimitive(.70)))
    value is JsonObject && value.keys.any { it in setOf("hd", "fhd", "qhd") } -> dimmedImage(value)
    value is JsonObject -> JsonObject(value.mapValues { (key, nested) ->
        if (key in setOf("type", "src", "poster", "scale", "align")) nested else darkFill(nested)
    })
    value.color() != null -> shade(value, .18, false)
    value is JsonPrimitive && value.contentOrNull?.startsWith("assets/") == true -> dimmedImage(value)
    else -> value
}

private fun dimmedImage(source: JsonElement) = buildJsonObject {
    put(JsonMerge.REPLACE, true)
    put("type", "image")
    put("src", source)
    put("dim", .70)
}

private fun shade(value: JsonElement, lightness: Double, opaque: Boolean): JsonElement = when (value) {
    is JsonObject -> JsonObject(value.mapValues { shade(it.value, lightness, opaque) })
    else -> value.color()?.let { JsonPrimitive(darkColor(it, lightness, opaque).toHex()) } ?: value
}

private fun darkColor(color: ThemeColor, lightness: Double, opaque: Boolean): ThemeColor {
    val changed = ColorContrast.lightness(color, lightness)
    val alpha = if (opaque) 255 else minOf(changed.alpha, (.90 * 255).roundToInt())
    return ThemeColor.argb(alpha, changed.red, changed.green, changed.blue)
}

private fun JsonElement.color() = (this as? JsonPrimitive)?.contentOrNull?.let(ThemeColor::parseOrNull)
