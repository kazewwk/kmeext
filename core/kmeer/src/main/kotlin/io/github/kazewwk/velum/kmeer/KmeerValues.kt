// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.model.ThemeColor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.pow

internal object KmeerValues {
    fun color(raw: String): String? {
        val value = raw.trim()
        val normalized = if (value.startsWith("0x", ignoreCase = true)) "#" + value.drop(2) else value
        return ThemeColor.parseOrNull(normalized)?.toHex()
    }

    fun contrastingText(raw: String): String? {
        val color = ThemeColor.parseOrNull(raw)?.takeIf { it.alpha == 255 } ?: return null
        val luminance = luminance(color)
        val blackContrast = (luminance + 0.05) / 0.05
        val whiteContrast = 1.05 / (luminance + 0.05)
        return (if (blackContrast >= whiteContrast) ThemeColor.BLACK else ThemeColor.WHITE).toHex()
    }

    fun luminance(color: ThemeColor): Double {
        fun linear(channel: Int): Double {
            val value = channel / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }

    fun staticMode(mode: Int?): JsonObject = buildJsonObject {
        when (mode) {
            0, 1, 4 -> {
                put("scale", "scroll")
                put("anchor", if (mode == 1) "top" else "bottom")
                put("shortImageAnchor", if (mode == 4) "bottom" else "top")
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
            put("geometry", "kmeer")
        }
    }

    fun volume(value: String?): Int = if (value?.trim()?.toIntOrNull() == 1) 1 else 0

    fun switch(value: String?): Boolean? = when (value?.trim()?.lowercase()) {
        "1", "true" -> true
        "0", "false" -> false
        else -> null
    }

    fun stateColor(normal: String, pressed: String = normal): JsonObject = buildJsonObject {
        put("normal", normal)
        put("pressed", pressed)
        put("focused", normal)
        put("windowFocused", normal)
        put("enabledFocused", normal)
    }

    fun keywords(value: String): List<String> =
        value.split('/').filter(String::isNotEmpty).distinct()
}
