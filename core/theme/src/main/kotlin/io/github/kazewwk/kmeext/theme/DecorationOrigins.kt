package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.DecorationYield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// These fields travel with resolved views so the manager and host make the same decision.
internal const val DECORATION_ORIGIN = "_decorationOrigin"
internal const val PAGE_BACKGROUND_ORIGIN = "_pageBackgroundOrigin"

internal fun JsonObject.withDecorationOrigins(origin: Int): JsonObject {
    val order = JsonPrimitive(origin)

    fun background(value: JsonObject): JsonObject {
        var result = value.without(PAGE_BACKGROUND_ORIGIN)
        if (result.keys.any { it != JsonMerge.DARK && it != JsonMerge.REPLACE }) {
            result = JsonObject(result + (PAGE_BACKGROUND_ORIGIN to order))
        }
        return result.mapObject(JsonMerge.DARK, ::background)
    }

    fun surface(value: JsonObject): JsonObject {
        var result = value.without(PAGE_BACKGROUND_ORIGIN)
        val fill = result["background"]
        if (fill is JsonPrimitive) result = JsonObject(result + (PAGE_BACKGROUND_ORIGIN to order))
        return result.mapObject("background", ::background).mapObject(JsonMerge.DARK, ::surface)
    }

    fun decoration(value: JsonObject): JsonObject = JsonObject(value + (DECORATION_ORIGIN to order))
        .mapObject(JsonMerge.DARK, ::decoration)

    return mapObject("surfaces") { pages ->
        JsonObject(pages.mapValues { (_, value) -> value.asObject?.let(::surface) ?: value })
    }.mapObject("decorations") { pages ->
        JsonObject(pages.mapValues { (_, value) ->
            value.asArray?.let { items -> JsonArray(items.map { it.asObject?.let(::decoration) ?: it }) } ?: value
        })
    }.mapObject(JsonMerge.APPS) { apps ->
        JsonObject(apps.mapValues { (_, value) -> value.asObject?.withDecorationOrigins(origin) ?: value })
    }.mapObject(JsonMerge.DARK) { it.withDecorationOrigins(origin) }
}

/** Include provenance only where it participates in the resolved view's visibility decision. */
internal fun JsonObject.withoutUnusedDecorationOrigins(): JsonObject {
    val yieldingPages = mutableSetOf<String>()
    val style = mapObject("decorations") { pages ->
        JsonObject(pages.mapValues { (page, value) ->
            value.asArray?.let { items ->
                JsonArray(items.map { item ->
                    val spec = item.asObject ?: return@map item
                    if (spec["yieldTo"]?.asString == DecorationYield.PAGE_BACKGROUND.key) {
                        yieldingPages.add(page)
                        spec
                    } else spec.without(DECORATION_ORIGIN)
                })
            } ?: value
        })
    }
    return style.mapObject("surfaces") { pages ->
        JsonObject(pages.mapValues { (page, value) ->
            if (page in yieldingPages || "global" in yieldingPages) value
            else value.asObject?.without(PAGE_BACKGROUND_ORIGIN)
                ?.mapObject("background") { it.without(PAGE_BACKGROUND_ORIGIN) } ?: value
        })
    }
}

private fun JsonObject.mapObject(key: String, transform: (JsonObject) -> JsonObject): JsonObject {
    val value = this[key]?.asObject ?: return this
    return JsonObject(this + (key to transform(value)))
}
