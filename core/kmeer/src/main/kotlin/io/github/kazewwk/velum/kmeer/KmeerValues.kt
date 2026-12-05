package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.model.ThemeColor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object KmeerValues {
    fun color(raw: String): String? {
        val value = raw.trim()
        val normalized = if (value.startsWith("0x", ignoreCase = true)) "#" + value.drop(2) else value
        return ThemeColor.parseOrNull(normalized)?.toHex()
    }

    fun staticMode(mode: Int?): JsonObject = buildJsonObject {
        when (mode) {
            0, 1, 4 -> {
                put("scale", "scroll")
                put("anchor", if (mode == 1) "top" else "bottom")
                put("follow", true)
            }
            3 -> put("scale", "stretch")
            else -> {
                put("scale", "crop")
                put("align", "center")
            }
        }
    }

    private val videoModes = listOf(
        "crop" to "center", "crop" to "left", "crop" to "right",
        "inside" to "top-left", "inside" to "center", "inside" to "bottom-right",
        "crop" to "top", "crop" to "bottom",
        "fit" to "top-left", "fit" to "center", "fit" to "bottom-right", "stretch" to "center",
    )

    fun videoMode(mode: Int?): JsonObject {
        val (scale, align) = videoModes.getOrElse((mode ?: 1) - 1) { videoModes.first() }
        return buildJsonObject {
            put("scale", scale)
            put("align", align)
        }
    }

    fun volume(value: String?): Int? = when (value?.trim()) {
        null, "0" -> 0
        "1" -> 1
        else -> null
    }

    fun keywords(value: String): List<String> =
        value.split('/').map(String::trim).filter(String::isNotEmpty).distinctBy(String::lowercase)
}
