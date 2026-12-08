// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.kazewwk.kmeext.theme.ThemeJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/** Reads the published Kmeer resource inventory without passing it through the Kmeext converter. */
internal class KmeerReferenceAssets(private val directory: File) {
    private fun load(file: File) = ThemeJson.parse(file.readText(), file.name) as JsonObject

    private val builtIns = (load(directory.resolve("plugin-data/manifest.json"))["references"] as JsonArray)
        .filterIsInstance<JsonObject>().groupBy { it.string("variant") to it.string("resource_id") }
    private val variants = (load(directory.resolve("theme-data/index.json"))["variants"] as JsonArray)
        .filterIsInstance<JsonObject>().associate { it.string("name") to it.string("file") }
    private val sampleData = mutableMapOf<String, JsonObject>()

    fun source(module: String, name: String?, qhd: Boolean, tier: String = if (qhd) "qhd" else "hd"): Source {
        val selected = name?.let(variants::get)?.let { file ->
            sampleData.getOrPut(file) { load(directory.resolve("theme-data").resolve(file)) }
        }
        return Source(module, selected, tier)
    }

    inner class Source(private val module: String, private val sample: JsonObject?, private val tier: String) {
        private val decoded = mutableMapOf<Triple<String, String, Boolean>, Bitmap?>()

        fun setting(key: String): String? = (sample?.get("settings") as? JsonObject)?.string(key)

        fun hasSampleBubble(key: String): Boolean =
            setting(key)?.let { runCatching { android.graphics.Color.parseColor(it) }.isSuccess } == true ||
                (sample?.get("resources") as? JsonObject)?.get(key) is JsonObject

        fun image(key: String, preferred: String = tier, baseOnly: Boolean = false): Bitmap? =
            decoded.getOrPut(Triple(key, preferred, baseOnly)) {
            val resources = sample?.get("resources") as? JsonObject
            val item = (resources?.get(key) as? JsonObject)?.string("file").takeUnless { baseOnly }
            val override = item?.let { directory.resolve("theme-data").resolve(it) }
            val default = builtIns[module to key].orEmpty()
            // Runtime m3915 tries the selected tier, then QHD, FHD and HD. Test density
            // is QHD, but the source can be selected at the lower tier for direct checks.
            val order = listOf(preferred, "qhd", "fhd", "hd").distinct()
            val fallback = order.firstNotNullOfOrNull { tier ->
                default.firstOrNull { it.string("field") in setOf(tier + "Data", tier) }?.string("file")
            }?.let { directory.resolve("plugin-data").resolve(it) }
            (override ?: fallback)?.takeIf(File::isFile)?.let { BitmapFactory.decodeFile(it.path) }
        }
    }

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.content
}
