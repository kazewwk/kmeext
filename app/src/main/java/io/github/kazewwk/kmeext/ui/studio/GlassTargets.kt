package io.github.kazewwk.kmeext.ui.studio

import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.Scheme
import io.github.kazewwk.kmeext.manager.api.ThemeLibrary
import io.github.kazewwk.kmeext.manager.api.ThemeSummary
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.JsonMerge
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ReferenceExpander
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.ui.preview.obj
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal fun JsonElement?.isGlassFill(): Boolean {
    if (asString()?.startsWith("@material/") == true) return true
    val value = this as? JsonObject ?: return false
    return when (value["type"].asString()) {
        "material", "liquid", "frosted" -> true
        "layers" -> (value["layers"] as? JsonArray).orEmpty().any { it.isGlassFill() }
        else -> value["normal"].isGlassFill()
    }
}

private fun JsonElement?.glassReference(): String? {
    val value = (this as? JsonObject)?.get("ref") ?: this
    return value.asString()?.takeIf { it.startsWith("@material/") }?.removePrefix("@material/")
}

private fun JsonElement?.matchingGlassToken(materials: JsonObject): String? {
    val definition = (this as? JsonObject)?.get("ref") ?: this
    return materials.entries.firstOrNull { it.value == definition && it.value.isGlassFill() }?.key
}

internal fun glassMaterialName(effective: JsonObject, value: JsonElement? = null): String? {
    val materials = effective.obj("tokens").obj("material")
    return value.glassReference()
        ?: value.matchingGlassToken(materials)
        ?: GlassTargets.firstNotNullOfOrNull { (target, _) ->
            val fill = effective.at(path(target))
            fill.glassReference() ?: fill.matchingGlassToken(materials)
        }
        ?: materials.entries.firstOrNull { it.value.isGlassFill() }?.key
        ?: materials.keys.firstOrNull()
}

internal data class GlassTargetValues(val on: JsonElement?, val off: JsonElement)

internal fun glassTargetValues(path: JsonPath, effective: JsonObject, defaults: List<JsonElement>): GlassTargetValues {
    val tokens = effective.obj("tokens")
    val ownGlass = defaults.firstOrNull { it.isGlassFill() }
    val active = effective.at(path)
    val material = ownGlass.glassReference()
        ?: ownGlass.matchingGlassToken(tokens.obj("material"))
        ?: if (ownGlass == null) glassMaterialName(effective, active) else null
    val on = material?.let { json("@material/$it") } ?: ownGlass ?: active?.takeIf { it.isGlassFill() }
    val off = defaults.firstNotNullOfOrNull { candidate ->
        val reference = candidate.asString()?.takeIf(ReferenceExpander::isReference)
        val resolved = if (reference == null) candidate else runCatching { ReferenceExpander.resolve(reference, tokens) }.getOrNull()
        candidate.takeIf { resolved != null && !candidate.isGlassFill() && !resolved.isGlassFill() }
    } ?: json("@color/surface")
    return GlassTargetValues(on, off)
}

/** Only the resolved preview has asset-ready values, while the theme files preserve token names. */
internal suspend fun ThemeLibrary.glassDefaults(
    scheme: Scheme,
    catalog: List<ThemeSummary>,
    app: HostApp,
    dark: Boolean,
    paths: List<String>,
): Map<String, List<JsonElement>> = withContext(Dispatchers.IO) {
    val byId = catalog.associateBy { it.id }
    val definitions = mutableMapOf<String, JsonObject?>()
    val host = if (app == HostApp.QQ) HostTarget.QQ else HostTarget.WECHAT
    fun chain(id: String): List<String> =
        generateSequence(id) { byId[it]?.parentId }.take(8).toList().asReversed()
    fun definition(id: String): JsonObject? = definitions.getOrPut(id) {
        runCatching {
            openImage(ImageRef.ThemeAsset(id, LoadedTheme.THEME))?.use {
                ThemeJson.parseObject(it.readBytes(), LoadedTheme.THEME)
            }
        }.getOrNull()
    }

    val base = chain(scheme.baseId).mapNotNull(::definition)
    val layers = scheme.layers.filter { byId[it.themeId]?.targets?.contains(app) != false }
        .map { layer -> layer to chain(layer.themeId).mapNotNull(::definition) }

    paths.associateWith { dotted ->
        val parts = path(dotted)
        val stack = base + layers.filter { (layer, _) ->
            (layer.include.isEmpty() || layer.include.any { matchesThemePath(it, dotted, host.key) }) &&
                layer.exclude.none { matchesThemePath(it, dotted, host.key) }
        }.mapNotNull { (_, sources) -> sources.takeIf { it.isNotEmpty() }?.let(JsonMerge::mergeAll) }
        var merged = JsonObject(emptyMap())
        stack.mapNotNull { source ->
            merged = JsonMerge.merge(merged, source)
            JsonMerge.applyDark(JsonMerge.applyApp(merged, host), dark).at(parts)
        }.asReversed().distinct()
    }
}

private fun matchesThemePath(glob: String, path: String, app: String): Boolean {
    val pattern = glob.split('.')
    fun matches(candidate: String): Boolean {
        val keys = candidate.split('.')
        var lengths = setOf(0)
        for (segment in pattern) {
            lengths = when (segment) {
                "**" -> (lengths.min()..keys.size).toSet()
                "*" -> lengths.filter { it < keys.size }.mapTo(mutableSetOf()) { it + 1 }
                else -> lengths.filter { keys.getOrNull(it) == segment }.mapTo(mutableSetOf()) { it + 1 }
            }
            if (lengths.isEmpty()) return false
        }
        return true
    }
    return matches(path) || matches("apps.$app.$path") || matches("dark.$path")
}
