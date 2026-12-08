package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import io.github.kazewwk.kmeext.theme.source.ZipArchive
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.Closeable
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeParseException

/** Position and length point directly into the unopened, STORED ZIP data. */
data class BundleAsset(val entry: AssetIndexEntry, val offset: Long, val length: Long) {
    val path: String get() = entry.path
}

/**
 * A bundle carries final light/dark JSON objects and shared Kmeer Lab settings under `resolved.json.views.<app>`.
 * Rules have a light `apply` and an optional `darkApply` replacement. All asset paths are ZIP-relative.
 */
class BundleReader private constructor(private val zip: ZipArchive) : Closeable {
    val resolvedJson: JsonObject = json("resolved.json")
    val rulesJson: JsonObject = json("rules.json")
    val indexJson: JsonObject = json("index.json")
    val bundleVersion: Long = resolvedJson["bundleVersion"]?.asLong?.takeIf { it > 0 }
        ?: throw ThemeFormatException("bundleVersion 必须是正整数", "resolved.json:bundleVersion")
    val generatedAt: Instant = try {
        Instant.parse(resolvedJson["generatedAt"]?.asString ?: "")
    } catch (e: DateTimeParseException) {
        throw ThemeFormatException("generatedAt 必须是 ISO 8601 UTC 时间", "resolved.json:generatedAt", e)
    }
    val sources: List<ThemeRef> = readSources()
    val assets: Map<String, BundleAsset> = readIndex()
    private val views = resolvedJson["views"]?.asObject?.takeIf { it.isNotEmpty() }
        ?: throw ThemeFormatException("缺少应用视图", "resolved.json:views")
    val targets: Set<HostTarget> = views.keys.mapTo(linkedSetOf()) {
        HostTarget.fromKey(it) ?: throw ThemeFormatException("未知应用 $it", "resolved.json:views")
    }

    init {
        for ((app, view) in views) {
            view.asObject?.without("kmeerLab")?.let { checkReferences(it, "resolved.json:views.$app") }
        }
        val issues = IssueCollector()
        ThemeRules.read(rulesJson, "rules.json", issues).forEach { rule ->
            for (mode in listOf("apply", "darkApply")) {
                rule.json[mode]?.asObject?.let { checkReferences(it, "${rule.location}.$mode") }
            }
        }
        issues.errors.firstOrNull()?.let { throw ThemeFormatException(it.message, it.location) }
    }

    fun kmeerLab(app: HostTarget): KmeerLab =
        KmeerLab.fromJson(views[app.key]?.asObject?.get("kmeerLab"))

    fun view(app: HostTarget, dark: Boolean = false): ThemeView {
        val mode = if (dark) "dark" else "light"
        val json = views[app.key]?.asObject?.get(mode)?.asObject
            ?: throw ThemeFormatException("缺少应用的样式视图", "resolved.json:views.${app.key}.$mode")
        val issues = IssueCollector()
        val rules = ThemeRules.read(rulesJson, "rules.json", issues).mapNotNull { input ->
            if (input.json["app"]?.asString != app.key) return@mapNotNull null
            val darkApply = input.json["darkApply"]
            val actual = if (dark && darkApply != null) JsonObject(input.json + ("apply" to darkApply)) else input.json
            ThemeRules.bundleRule(input.copy(json = actual), issues)
        }
        val model = ThemeModel.parse(json, issues, "resolved.json:views.${app.key}.$mode")
        return ThemeView(app, dark, json, model, rules, issues.issues,
            wechatIconsAreHostLocal = resolvedJson["wechatIconsAreHostLocal"]?.asBoolean == true)
    }

    fun readAsset(path: String, verify: Boolean = false): ByteArray {
        val asset = assets[path] ?: throw ThemeFormatException("素材不在索引中", path)
        val bytes = zip.read(zip.entry(path)!!)
        if (verify && sha256(bytes) != asset.entry.sha256) throw ThemeFormatException("SHA-256 校验失败", path)
        return bytes
    }

    /** Verify all asset lengths, ZIP CRCs and index SHA-256 digests without materializing the assets. */
    fun verify() {
        val budget = ZipArchive.TotalBudget(BUNDLE_LIMITS.maxTotalBytes)
        for (file in zip.entries) {
            val indexed = assets[file.name]
            val digest = indexed?.let { MessageDigest.getInstance("SHA-256") }
            zip.stream(file, budget) { bytes, offset, length -> digest?.update(bytes, offset, length) }
            if (indexed != null && digest!!.digest().hex() != indexed.entry.sha256) {
                throw ThemeFormatException("SHA-256 校验失败", file.name)
            }
        }
    }

    override fun close() = zip.close()

    private fun json(name: String): JsonObject {
        val entry = zip.entry(name) ?: throw ThemeFormatException("bundle 缺少 $name", name)
        return ThemeJson.parseObject(zip.read(entry), name)
    }

    private fun readSources(): List<ThemeRef> {
        val array = resolvedJson["sources"]?.asArray?.takeIf { it.isNotEmpty() }
            ?: throw ThemeFormatException("缺少来源主题列表", "resolved.json:sources")
        return array.mapIndexed { i, value ->
            val ref = value.asString.orEmpty()
            val id = ref.substringBefore('@')
            val version = SemVer.parseOrNull(ref.substringAfter('@', ""))
            if (!ThemeManifest.isValidId(id) || version == null) {
                throw ThemeFormatException("来源应为 id@version", "resolved.json:sources[$i]")
            }
            ThemeRef(id, version)
        }
    }

    private fun readIndex(): Map<String, BundleAsset> {
        val array = indexJson["assets"]?.asArray ?: throw ThemeFormatException("缺少素材数组", "index.json:assets")
        val output = linkedMapOf<String, BundleAsset>()
        val hashes = hashSetOf<String>()
        array.forEachIndexed { i, entry ->
            val location = "index.json:assets[$i]"
            val info = entry.asObject ?: throw ThemeFormatException("素材索引项应为对象", location)
            val hash = info["sha256"]?.asString?.takeIf(HASH::matches)
                ?: throw ThemeFormatException("无效的 SHA-256", "$location.sha256")
            val name = info["path"]?.asString ?: throw ThemeFormatException("缺少素材路径", "$location.path")
            val extension = name.removePrefix("a/$hash")
            if (!name.startsWith("a/$hash") || !EXTENSION.matches(extension) || !PathRules.isValid(name)) {
                throw ThemeFormatException("素材路径与 SHA-256 不匹配", name)
            }
            if (!hashes.add(hash)) throw ThemeFormatException("索引重复列出了相同的 SHA-256", name)
            val file = zip.entry(name) ?: throw ThemeFormatException("索引中的素材不存在", name)
            if (file.isDirectory || !file.isStored) throw ThemeFormatException("bundle 素材须为 STORED 文件", name)
            val size = info["size"]?.asLong?.takeIf { it == file.compressedSize }
                ?: throw ThemeFormatException("索引的素材大小与 ZIP 不一致", name)
            if (size > ZipLimits.THEME.maxEntryBytes && extension !in setOf(".mp4", ".webm")) {
                throw ThemeFormatException("只有视频素材可超过 64 MiB", name)
            }
            val type = info["mediaType"]?.asString?.takeIf { it.isNotBlank() }
                ?: throw ThemeFormatException("素材媒体类型无效", name)
            fun dimension(key: String): Int? {
                val value = info[key] ?: return null
                if (value is JsonNull) return null
                return value.asLong?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
                    ?: throw ThemeFormatException("素材尺寸必须为正整数", "$location.$key")
            }
            val data = AssetIndexEntry(name, size, hash, type, dimension("width"), dimension("height"),
                kmeerArtwork = info["kmeerArtwork"]?.asBoolean == true)
            output[name] = BundleAsset(data, file.dataOffset, size)
        }
        val expected = output.keys + setOf("resolved.json", "rules.json", "index.json")
        zip.files.firstOrNull { it.name !in expected }?.let {
            throw ThemeFormatException("bundle 含未登记的文件", it.name)
        }
        return output
    }

    private fun checkReferences(json: JsonObject, location: String) {
        json.forEachString(location) { path, value ->
            if (!AssetRefs.isLiteral(path) && AssetRefs.isAssetRef(value) && value !in assets) {
                throw ThemeFormatException("bundle 素材引用未收录：$value", path)
            }
        }
    }

    companion object {
        private val HASH = Regex("[0-9a-f]{64}")
        private val EXTENSION = Regex("(?:\\.(?:[a-z0-9_-]+|9\\.png))?")

        fun open(path: Path, verify: Boolean = false): BundleReader = open(RandomAccessInput.of(path), verify)

        /** The reader owns and closes the supplied seekable source. */
        fun open(input: RandomAccessInput, verify: Boolean = false): BundleReader {
            val zip = ZipArchive.open(input, BUNDLE_LIMITS)
            try {
                return BundleReader(zip).also { if (verify) it.verify() }
            } catch (e: Throwable) {
                zip.close()
                throw e
            }
        }
    }
}

// Keep runtime limits compatible with ZIP32 even when combining several valid source archives.
internal val BUNDLE_LIMITS = ZipLimits(maxEntries = 65534, maxEntryBytes = 200L shl 20, maxTotalBytes = 0xff000000L)
