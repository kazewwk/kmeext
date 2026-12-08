package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.source.ZipLimits
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.CRC32
import java.util.zip.ZipEntry

data class BundlePreview(val theme: JsonObject, val assets: Map<String, AssetLocation>, val issues: List<ThemeIssue>)

object BundleWriter {
    /** Resolves a preview and gives its assets the same content-addressed path form as a bundle. */
    fun preview(theme: ResolvedTheme, app: HostTarget, dark: Boolean): BundlePreview {
        val view = theme.buildView(app, dark)
        val refs = linkedSetOf<String>()
        view.json.forEachString("resolved.json:views") { path, value ->
            if (!AssetRefs.isLiteral(path) && value in theme.assets) refs += value
        }
        val byHash = linkedMapOf<String, String>()
        val byPath = linkedMapOf<String, AssetLocation>()
        val paths = linkedMapOf<String, String>()
        for (ref in orderedAssets(refs)) {
            val location = theme.assets.getValue(ref)
            val hash = scanAsset(location).hash
            val path = byHash.getOrPut(hash) { assetPath(location, hash) }
            paths[ref] = path
            byPath.putIfAbsent(path, location)
        }
        val json = view.json.mapStrings { path, value ->
            JsonPrimitive(if (AssetRefs.isLiteral(path)) value else paths[value] ?: value)
        } as JsonObject
        return BundlePreview(json, byPath, (theme.issues + view.issues).distinct())
    }

    fun write(
        theme: ResolvedTheme,
        output: Path,
        app: HostTarget? = null,
        generatedAt: Instant = Instant.now(),
        bundleVersion: Long = generatedAt.toEpochMilli().coerceAtLeast(1),
        kmeerLab: KmeerLab = KmeerLab(),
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
        val resolved = JsonObject(buildMap {
            put("bundleVersion", JsonPrimitive(bundleVersion))
            put("generatedAt", JsonPrimitive(generatedAt.toString()))
            put("sources", JsonArray(theme.sources.map { JsonPrimitive(it.toString()) }))
            if (HostTarget.WECHAT in targets) put("wechatIconsAreHostLocal", JsonPrimitive(true))
        })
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
            for (ref in orderedAssets(refs)) {
                val location = theme.assets.getValue(ref)
                val size = location.source.size(location.path)
                    ?: throw ThemeFormatException("素材不存在", location.path)
                val ext = AssetRefs.extension(location.path)
                if (size > BUNDLE_LIMITS.maxEntryBytes ||
                    (size > MAX_THEME_ENTRY && (location.themeId != null || ext !in setOf("mp4", "webm")))) {
                    throw ThemeFormatException("素材超过运行时 bundle 的条目限制", location.path)
                }
                val largeVideo = size > MAX_THEME_ENTRY
                val bytes = if (largeVideo) null else location.read()
                val scan = if (bytes == null) scanAsset(location) else null
                val hash = scan?.hash ?: sha256(bytes!!)
                val entry = byHash.getOrPut(hash) {
                    val path = assetPath(location, hash)
                    val (width, height) = bytes?.let { AssetMetadata.dimensions(ext, it) } ?: (null to null)
                    total += size
                    if (total > BUNDLE_LIMITS.maxTotalBytes || byHash.size + 4 > BUNDLE_LIMITS.maxEntries) {
                        throw ThemeFormatException("bundle 超出 ZIP32 素材容量", path)
                    }
                    if (bytes != null) {
                        zip.putStored(path, bytes)
                    } else {
                        val stored = ZipEntry(path).apply { configureStored(size, scan!!.crc) }
                        zip.putNextEntry(stored)
                        location.source.open(location.path).use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                    AssetIndexEntry(path, size, hash, AssetMetadata.mediaType(ext), width, height)
                }
                if (location.path.startsWith("assets/kmeer/") && !entry.kmeerArtwork) {
                    byHash[hash] = entry.copy(kmeerArtwork = true)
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
            val lab = kmeerLab.toJson()
            val rewrittenViews = JsonObject(styles.mapValues { (_, host) ->
                val modes = host.mapStrings(transform = replace) as JsonObject
                JsonObject(modes + ("kmeerLab" to lab))
            })
            val rewritten = JsonObject(resolved + ("views" to rewrittenViews))
            zip.putStored("resolved.json", exportJson(rewritten, "resolved.json"))
            zip.putStored("rules.json", exportJson(rewrittenRules, "rules.json"))
            val index = JsonObject(mapOf("assets" to JsonArray(byHash.values.sortedBy { it.path }.map { it.toJson() })))
            zip.putStored("index.json", exportJson(index, "index.json"))
        }
    }
}

private val MAX_THEME_ENTRY = ZipLimits.THEME.maxEntryBytes

// Identical bytes use the NinePatch suffix when any reference requires it.
private fun orderedAssets(refs: Set<String>) =
    refs.sortedWith(compareBy<String> { AssetRefs.extension(it) != "9.png" }.thenBy { it })

private fun assetPath(location: AssetLocation, hash: String): String {
    val extension = AssetRefs.extension(location.path)
    return "a/$hash${if (extension.isEmpty()) "" else ".$extension"}"
}

private data class AssetScan(val hash: String, val crc: Long)

private fun scanAsset(location: AssetLocation): AssetScan {
    val digest = MessageDigest.getInstance("SHA-256")
    val crc = CRC32()
    location.source.open(location.path).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
            crc.update(buffer, 0, count)
        }
    }
    return AssetScan(digest.digest().hex(), crc.value)
}

data class AssetIndexEntry(
    val path: String,
    val size: Long,
    val sha256: String,
    val mediaType: String,
    val width: Int?,
    val height: Int?,
    val kmeerArtwork: Boolean = false,
) {
    internal fun toJson(): JsonObject = JsonObject(mapOf(
        "path" to JsonPrimitive(path),
        "size" to JsonPrimitive(size),
        "sha256" to JsonPrimitive(sha256),
        "mediaType" to JsonPrimitive(mediaType),
        "width" to (width?.let(::JsonPrimitive) ?: JsonNull),
        "height" to (height?.let(::JsonPrimitive) ?: JsonNull),
    ) + if (kmeerArtwork) mapOf("kmeerArtwork" to JsonPrimitive(true)) else emptyMap())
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
