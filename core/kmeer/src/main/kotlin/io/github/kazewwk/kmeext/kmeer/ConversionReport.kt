package io.github.kazewwk.kmeext.kmeer

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class ConversionStatus(val key: String) { MAPPED("mapped"), BASE("base"), IGNORED("ignored"), UNMAPPED("unmapped") }

data class ConversionEntry(
    val id: String,
    val source: String,
    val status: ConversionStatus,
    val reason: String,
    val target: String? = null,
    val reasonCode: String? = null,
)

data class ConversionReport(
    val themeId: String,
    val entries: List<ConversionEntry>,
    val notices: List<String> = emptyList(),
    val needsDistributionZip: Boolean = false,
    val hostModule: String? = null,
    val hostOverrides: Map<String, String> = emptyMap(),
) {
    val counts: Map<ConversionStatus, Int> get() =
        ConversionStatus.entries.associateWith { status -> entries.count { it.status == status } }

    val authorizationSkipped: Int get() =
        entries.count { it.reasonCode == KmeerLibraryAccess.ACCOUNT_LINKED.reasonCode }

    fun toJson(): JsonObject = buildJsonObject {
        put("themeId", themeId)
        put("authorizationSkipped", authorizationSkipped)
        if (needsDistributionZip) put("needsDistributionZip", true)
        hostModule?.let { put("hostModule", it) }
        if (hostOverrides.isNotEmpty()) put("hostOverrides", JsonObject(hostOverrides.mapValues { JsonPrimitive(it.value) }))
        put("counts", buildJsonObject { counts.forEach { (status, count) -> put(status.key, count) } })
        put("entries", JsonArray(entries.map { entry ->
            buildJsonObject {
                put("id", entry.id)
                put("source", entry.source)
                put("status", entry.status.key)
                put("reason", entry.reason)
                entry.reasonCode?.let { put("reasonCode", it) }
                entry.target?.let { put("target", it) }
            }
        }))
        if (notices.isNotEmpty()) put("notices", JsonArray(notices.map { JsonPrimitive(it) }))
    }
}
