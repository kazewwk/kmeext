package io.github.kazewwk.kmeext.theme

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

enum class DarkMode(val key: String) {
    AUTOMATIC("automatic"),
    SAME_AS_LIGHT("sameAsLight"),
    BACKGROUND_ONLY("backgroundOnly");

    companion object {
        fun fromKey(key: String?): DarkMode? = entries.firstOrNull { it.key == key }
    }
}

/** Retain page media and its geometry while leaving the host in charge of text and chrome. */
internal fun JsonObject.backgroundOnly(): JsonObject = JsonObject(
    filterKeys { it == "darkMode" } + listOf("surfaces", "perConversation").mapNotNull { section ->
        val pages = this[section]?.asObject ?: return@mapNotNull null
        section to JsonObject(pages.mapNotNull { (page, node) ->
            val style = node.asObject ?: return@mapNotNull null
            val background = style["background"]?.onlyMedia()
            if (background == null) null else page to JsonObject(
                style.filterKeys { it in setOf("transparent", "dim", "perConversation", "backgroundVisible") } +
                    ("background" to background),
            )
        }.toMap())
    },
)

private fun JsonElement.onlyMedia(): JsonElement? {
    val objectValue = asObject
    if (objectValue == null) return takeIf { it.asString?.let(AssetRefs::isAssetRef) == true }
    if (objectValue.keys.any { it in setOf("hd", "fhd", "qhd") }) return this
    if (objectValue["visible"]?.asBoolean == false) return null
    return when (objectValue["type"]?.asString) {
        "image" -> objectValue.without("particles")
        "animated", "video", "slideshow" -> this
        "layers" -> objectValue["layers"]?.asArray.orEmpty().mapNotNull { it.onlyMedia() }.takeIf { it.isNotEmpty() }
            ?.let { JsonObject(objectValue + ("layers" to JsonArray(it))) }
        else -> objectValue["normal"]?.onlyMedia()
    }
}
