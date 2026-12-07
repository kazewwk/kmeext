package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.ThemeRepository
import io.github.kazewwk.kmeext.theme.ThemeResolver
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Tests whether the selected compatibility base supplies the exact destination slot. */
internal class KmeerBaseCoverage(repository: ThemeRepository, private val info: KmeerThemeInfo) {
    private val resolver = ThemeResolver(repository)
    private val styles = mutableMapOf<String, JsonObject?>()

    fun provides(id: String, reportedTarget: String?): Boolean {
        val section = when {
            id.startsWith("home_") -> "main"
            id.startsWith("chat_") || id.startsWith("bubble") -> "chat"
            id.startsWith("side_") -> "drawer"
            id.startsWith("lxr_") -> "contacts"
            id.startsWith("qzs_") -> "secondary"
            else -> ""
        }
        val alternate = info.hostOverrides[section]?.takeIf { KmeerSlots.module(it) != null }
        val base = KmeerSlots.baseId(alternate ?: info.hostModule)
        val style = styles.getOrPut(base) { runCatching { resolver.resolve(base).view(HostTarget.QQ).json }.getOrNull() }
            ?: return false
        val target = when {
            id.endsWith("_float_img") && section.isNotEmpty() -> "surfaces.$section.background.layers[30]"
            id.endsWith("_anim_bg") && section.isNotEmpty() -> "surfaces.$section.background.layers[10]"
            KmeerSlots.rule(id)?.kind == KmeerSlots.Kind.ICON -> "icons.${KmeerSlots.rule(id)?.path}"
            id in KmeerSlots.avatarFrameIds -> "components.avatar.frame"
            else -> reportedTarget
        } ?: return false
        val value = if (target.startsWith("icons.")) {
            val icons = style["icons"] as? JsonObject ?: return false
            val key = target.removePrefix("icons.")
            icons[key] ?: (icons[key.substringBeforeLast('.')] as? JsonObject)?.get(key.substringAfterLast('.'))
        } else slot(style, target)
        return value != null && value != JsonNull &&
            (value as? JsonPrimitive)?.contentOrNull !in setOf("none", "")
    }

    private fun slot(style: JsonObject, target: String): JsonElement? {
        var current: JsonElement = style
        for (key in target.split('.')) {
            val z = key.substringAfter('[', "").substringBefore(']').toIntOrNull()
            current = when (val node = current) {
                is JsonObject -> node[key.substringBefore('[')]
                is JsonArray -> key.toIntOrNull()?.let(node::getOrNull)
                else -> null
            } ?: return null
            if (z != null) current = (current as? JsonArray)?.firstOrNull { layer ->
                ((layer as? JsonObject)?.get("z") as? JsonPrimitive)?.intOrNull == z
            } ?: return null
        }
        return current
    }
}

/** Reclassifies missing media in older reports against the bases installed today. */
fun classifyLegacyKmeerFallbacks(report: JsonObject, repository: ThemeRepository, baseId: String): JsonObject {
    val counts = report["counts"] as? JsonObject ?: return report
    if ("base" in counts || !baseId.startsWith("kmeer.compat.")) return report
    val entries = report["entries"] as? JsonArray ?: return report
    val regionalHosts = (report["hostOverrides"] as? JsonObject).orEmpty().mapNotNull { (page, host) ->
        (host as? JsonPrimitive)?.contentOrNull?.let { page to it }
    }.toMap()
    val coverage = KmeerBaseCoverage(repository, KmeerThemeInfo("", hostModule = baseId.substringAfterLast('.'), hostOverrides = regionalHosts))
    var inherited = 0
    val updated = entries.map { node ->
        val row = node as? JsonObject ?: return@map node
        fun value(key: String) = (row[key] as? JsonPrimitive)?.contentOrNull
        val id = value("id") ?: return@map node
        val reason = value("reason").orEmpty()
        if (value("status") != "unmapped" ||
            (value("reasonCode") != "missing_sample_media" && !reason.startsWith("No matching embedded")) ||
            !coverage.provides(id, value("target"))
        ) return@map node
        inherited++
        JsonObject(row + mapOf("status" to JsonPrimitive("base"),
            "reason" to JsonPrimitive("主题未提供可用素材，由底包补齐"), "reasonCode" to JsonPrimitive("base_fallback")))
    }
    if (inherited == 0) return report
    val unmapped = updated.count { (it as? JsonObject)?.get("status") == JsonPrimitive("unmapped") }
    return JsonObject(report + mapOf("entries" to JsonArray(updated),
        "counts" to JsonObject(counts + mapOf("unmapped" to JsonPrimitive(unmapped), "base" to JsonPrimitive(inherited)))))
}
