package io.github.kazewwk.velum.theme

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant

object BundleWriter {
    fun write(
        theme: ResolvedTheme,
        output: Path,
        app: HostTarget? = null,
        generatedAt: Instant = Instant.now(),
        bundleVersion: Long = generatedAt.toEpochMilli().coerceAtLeast(1),
    ) {
        if (bundleVersion <= 0) throw ThemeFormatException("bundleVersion 必须是正整数", "resolved.json")
        theme.issues.firstOrNull(ThemeIssue::isError)?.let { throw ThemeFormatException(it.message, it.location) }
        val targets = app?.let(::setOf) ?: theme.targets
        val views = targets.sortedBy { it.key }.associateWith { target ->
            val light = theme.buildView(target, dark = false, strictLimits = true)
            val dark = theme.buildView(target, dark = true, strictLimits = true)
            (light.issues + dark.issues).firstOrNull(ThemeIssue::isError)?.let {
                throw ThemeFormatException(it.message, it.location)
            }
            light to dark
        }
        val styles = JsonObject(views.mapKeys { it.key.key }.mapValues { (_, modes) ->
            JsonObject(mapOf("light" to modes.first.json, "dark" to modes.second.json))
        })
        val resolved = JsonObject(mapOf(
            "bundleVersion" to JsonPrimitive(bundleVersion),
            "generatedAt" to JsonPrimitive(generatedAt.toString()),
            "sources" to JsonArray(theme.sources.map { JsonPrimitive(it.toString()) }),
            "views" to styles,
        ))
        val rules = views.values.flatMap { (light, dark) ->
            light.rules.zip(dark.rules).map { (lightRule, darkRule) ->
                if (darkRule.apply == lightRule.apply) lightRule.toJson()
                else JsonObject(lightRule.toJson() + ("darkApply" to darkRule.apply))
            }
        }
        val refs = linkedSetOf<String>()
        fun collect(location: String, value: String) {
            if (AssetRefs.isLiteral(location)) return
            if (value in theme.assets) refs += value
            else if (AssetRefs.isAssetRef(value)) throw ThemeFormatException("缺少已解析的素材 $value", location)
        }
        styles.forEachString("resolved.json:views", ::collect)
        views.values.forEach { (light, dark) ->
            (light.rules + dark.rules).forEach { it.apply.forEachString("rules.json:rules.apply", ::collect) }
        }

        atomicZip(output) { zip ->
            val byHash = linkedMapOf<String, AssetIndexEntry>()
            val bundlePaths = linkedMapOf<String, String>()
            var total = 0L
            // Preserve the NinePatch suffix if identical bytes appear under multiple names.
            val order = refs.sortedWith(compareBy<String> { AssetRefs.extension(it) != "9.png" }.thenBy { it })
            for (ref in order) {
                val location = theme.assets.getValue(ref)
                val asset = location.read()
                if (asset.size > BUNDLE_LIMITS.maxEntryBytes) throw ThemeFormatException("素材超过 64 MiB", location.path)
                val hash = sha256(asset)
                val entry = byHash.getOrPut(hash) {
                    val ext = AssetRefs.extension(location.path)
                    val path = "a/$hash${if (ext.isEmpty()) "" else ".$ext"}"
                    val (width, height) = AssetMetadata.dimensions(ext, asset) ?: (null to null)
                    total += asset.size
                    if (total > BUNDLE_LIMITS.maxTotalBytes || byHash.size + 4 > BUNDLE_LIMITS.maxEntries) {
                        throw ThemeFormatException("bundle 超出 ZIP32 素材容量", path)
                    }
                    zip.putStored(path, asset)
                    AssetIndexEntry(path, asset.size.toLong(), hash, AssetMetadata.mediaType(ext), width, height)
                }
                bundlePaths[ref] = entry.path
            }

            val replace: (String, String) -> JsonPrimitive = { path, value ->
                JsonPrimitive(if (AssetRefs.isLiteral(path)) value else bundlePaths[value] ?: value)
            }
            val rewrittenRules = JsonObject(mapOf("rules" to JsonArray(rules.map { rule ->
                JsonObject(rule.mapValues { (key, value) ->
                    if (key == "apply" || key == "darkApply") value.mapStrings(transform = replace)!! else value
                })
            })))
            zip.putStored("resolved.json", exportJson(resolved.mapStrings(transform = replace)!!, "resolved.json"))
            zip.putStored("rules.json", exportJson(rewrittenRules, "rules.json"))
            val index = JsonObject(mapOf("assets" to JsonArray(byHash.values.sortedBy { it.path }.map { it.toJson() })))
            zip.putStored("index.json", exportJson(index, "index.json"))
        }
    }
}

data class AssetIndexEntry(
    val path: String,
    val size: Long,
    val sha256: String,
    val mediaType: String,
    val width: Int?,
    val height: Int?,
) {
    internal fun toJson(): JsonObject = JsonObject(mapOf(
        "path" to JsonPrimitive(path),
        "size" to JsonPrimitive(size),
        "sha256" to JsonPrimitive(sha256),
        "mediaType" to JsonPrimitive(mediaType),
        "width" to (width?.let(::JsonPrimitive) ?: JsonNull),
        "height" to (height?.let(::JsonPrimitive) ?: JsonNull),
    ))
}

internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

internal fun ByteArray.hex(): String {
    val digits = "0123456789abcdef"
    return buildString(size * 2) {
        for (byte in this@hex) {
            append(digits[byte.toInt() ushr 4 and 15])
            append(digits[byte.toInt() and 15])
        }
    }
}
