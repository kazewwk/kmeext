package io.github.kazewwk.kmeext.kmeer

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64

data class KmeerThemeInfo(
    val name: String,
    val author: String? = null,
    val hostModule: String? = null,
    val hostOverrides: Map<String, String> = emptyMap(),
    val description: String? = null,
) {
    internal fun exportHosts(
        fallback: String? = null,
        sections: Map<String, String> = emptyMap(),
        changes: MutableList<String> = mutableListOf(),
    ): KmeerThemeInfo {
        val host = KmeerSlots.nativeHost(hostModule) ?: KmeerSlots.nativeHost(fallback) ?: "rabbit"
        if (hostModule != host) changes += when {
            hostModule.isNullOrBlank() -> "宿主模块缺失，已补为 $host"
            KmeerSlots.nativeHost(hostModule) == null -> "未知宿主模块 $hostModule，已改为 $host"
            else -> "宿主模块 $hostModule 已规范为 $host"
        }
        val overrides = buildMap {
            for ((section, label) in hostSections) {
                val original = hostOverrides[section]
                if (original == null && section !in sections) continue
                val native = KmeerSlots.nativeHost(original) ?: KmeerSlots.nativeHost(sections[section])
                if (native != null) put(section, native)
                if (original != native || native == null) {
                    changes += if (native == null) "${label}无法识别，已继承全局宿主 $host"
                    else "${label}已规范为 $native"
                }
            }
        }
        return copy(hostModule = host, hostOverrides = overrides)
    }

    internal fun hasExactHostFields(text: String): Boolean {
        val keys = hostSections.values.toSet() + "宿主模块"
        val raw = text.lineSequence().filter { it.substringBefore('=').trim() in keys }.toList()
        val expected = buildSet {
            hostModule?.let { add("宿主模块=$it") }
            for ((section, label) in hostSections) hostOverrides[section]?.let { add("$label=$it") }
        }
        return raw.size == expected.size && raw.toSet() == expected
    }

    internal fun encode(): ByteArray = buildString {
        fun field(key: String, value: String?) {
            if (value != null) appendLine("$key=${value.replace("\r\n", "\n").replace('\r', '\n').replace("\n", "<换行>")}")
        }
        field("主题名称", name)
        field("作者", author)
        field("宿主模块", hostModule)
        field("主页宿主", hostOverrides["main"])
        field("聊天宿主", hostOverrides["chat"])
        field("侧栏宿主", hostOverrides["drawer"])
        field("资源简介", description)
    }.toByteArray(Charsets.UTF_8)

    companion object {
        private val hostSections = mapOf("main" to "主页宿主", "chat" to "聊天宿主", "drawer" to "侧栏宿主")

        fun parse(text: String): KmeerThemeInfo {
            val fields = text.removePrefix("\uFEFF").replace("\uFFFD", "").lineSequence().mapNotNull { line ->
                val delimiter = line.indexOf('=')
                if (delimiter < 0) null else line.substring(0, delimiter).trim() to
                    line.substring(delimiter + 1).trim()
            }.filter { it.second.isNotBlank() }.toMap()
            return KmeerThemeInfo(
                name = fields["主题名称"] ?: "Kmeer 主题",
                author = fields["作者"],
                hostModule = fields["宿主模块"],
                hostOverrides = buildMap {
                    hostSections.forEach { (section, key) ->
                        fields[key]?.let { put(section, it) }
                    }
                },
                description = fields["资源简介"]?.replace("<换行>", "\n"),
            )
        }
    }
}

enum class KmeerDensity(val field: String) { HD("hd"), FHD("fhd"), QHD("qhd") }

class KmeerResource private constructor(
    private val memory: Map<KmeerDensity, ByteArray>?,
    internal val assets: Map<KmeerDensity, KmeerAsset>,
) {
    constructor(variants: Map<KmeerDensity, ByteArray>) : this(variants, variants.mapValues { KmeerAsset(it.value) })

    val variants: Map<KmeerDensity, ByteArray> get() = memory ?: assets.mapValues { it.value.bytes() }

    val sizes: Map<KmeerDensity, Long> get() = assets.mapValues { it.value.size }

    fun open(density: KmeerDensity): InputStream? = assets[density]?.open()

    fun preferred(density: KmeerDensity): ByteArray? = preferredAsset(density)?.bytes()

    internal fun preferredAsset(density: KmeerDensity): KmeerAsset? =
        assets[density] ?: assets[KmeerDensity.QHD] ?: assets[KmeerDensity.FHD] ?: assets[KmeerDensity.HD]

    companion object {
        internal fun fromAssets(assets: Map<KmeerDensity, KmeerAsset>) = KmeerResource(null, assets)
    }
}

data class KmeerTheme(
    val schemaVersion: Long,
    val info: KmeerThemeInfo,
    val resources: Map<String, KmeerResource>,
    val settings: Map<String, String>,
    val cover: ByteArray? = null,
    val looseMedia: Map<String, KmeerLooseMedia> = emptyMap(),
    val preview: ByteArray? = cover,
    val infoIni: ByteArray? = null,
    val notices: List<String> = emptyList(),
) {
    fun exportInfoIni(): ByteArray {
        val canonical = info.exportHosts()
        val original = infoIni?.kmeerText()
        return if (original != null && !original.damaged && KmeerThemeInfo.parse(original.text) == canonical &&
            canonical.hasExactHostFields(original.text)) {
            original.text.toByteArray(Charsets.UTF_8)
        } else canonical.encode()
    }

    companion object {
        /** The caller owns staging and keeps it alive through conversion of the returned resources. */
        fun read(path: Path, staging: Path, budget: KmeerReadBudget = KmeerReadBudget()): KmeerTheme {
            Files.createDirectories(staging)
            val plaintext = Files.createTempFile(staging, "realm-", ".tmp")
            try {
                val preview = Files.newOutputStream(plaintext).use { CmoContainer.readPayload(path, it, budget) }
                return readRealm(MiniRealmReader.open(plaintext), preview, staging, budget.checkpoint)
            } finally {
                Files.deleteIfExists(plaintext)
            }
        }

        fun read(container: CmoContainer, checkpoint: () -> Unit = {}): KmeerTheme =
            readRealm(MiniRealmReader(container.decryptRealm(checkpoint)), container.preview, checkpoint)

        fun readRealm(realm: MiniRealmReader, preview: ByteArray? = null, checkpoint: () -> Unit = {}): KmeerTheme =
            readRealm(realm, preview, null, checkpoint)

        private fun readRealm(
            realm: MiniRealmReader, preview: ByteArray?, staging: Path?, checkpoint: () -> Unit,
        ): KmeerTheme {
            val schema = realm.schemaVersion
            checkFormat(schema == 1L || schema == 4L) { "Unsupported Kmeer schema $schema" }
            val settings = linkedMapOf<String, String>()
            var settingChars = 0L
            val notices = mutableListOf<String>()
            var cover = preview
            var infoIni: ByteArray? = null
            val strings = realm.table("AobaString")
            for (row in strings.rows()) {
                checkpoint()
                if ("k1" in strings.columnNames && row.hasBinary("k1")) continue
                val id = row.string("id", 1024) ?: continue
                if (id == "style_info") {
                    try {
                        val content = row.string("content", 64 * 1024) ?: continue
                        infoIni = KmeerStringCodec.decode(content)
                    } catch (_: KmeerFormatException) {
                        notices.add("无法读取主题信息.ini 中的一条记录，已保留可读的主题信息。")
                    }
                    continue
                }
                if (id == "style_cover" && staging != null) {
                    val encoded = row.openString("content", ENCODED_LIMIT) ?: continue
                    val limit = 16 * MIB
                    val asset = storeAsset(encoded, encodedText = true, staging, ResourceBudget(), limit)
                    cover = asset.bytes().also {
                        Files.deleteIfExists(requireNotNull(asset.filePath))
                        checkFormat(PngStructure.read(it).end == it.size) { "Trailing data in Kmeer cover" }
                    }
                    continue
                }
                val content = row.string("content", if (id == "style_cover") ENCODED_LIMIT else 64 * 1024) ?: continue
                when (id) {
                    "style_cover" -> cover = KmeerStringCodec.decode(content).also {
                        checkFormat(PngStructure.read(it).end == it.size) { "Trailing data in Kmeer cover" }
                    }
                    else -> {
                        settingChars += id.length + content.length
                        checkFormat(settingChars <= 8L * MIB) { "Kmeer settings exceed character limit" }
                        checkFormat(settings.put(id, content) == null) { "Duplicate Kmeer setting $id" }
                    }
                }
            }
            val decodedInfo = infoIni?.kmeerText()
            val info = KmeerThemeInfo.parse(decodedInfo?.text.orEmpty())
            if (decodedInfo?.damaged == true) notices.add(DAMAGED_THEME_INFO)
            val imageTable = realm.table("AobaImage")
            val resources = readResources(imageTable, imageTable.rows().mapNotNull { row ->
                checkpoint()
                if ("k2" in imageTable.columnNames && row.hasBinary("k2")) null
                else row.string("id", 1024)?.let { it to row }
            }, staging = staging)
            return KmeerTheme(schema, info, resources, settings, cover,
                preview = preview ?: cover, infoIni = infoIni, notices = notices)
        }
    }
}

private const val ENCODED_LIMIT = ((MAX_ASSET + 2) / 3) * 4

object KmeerStringCodec {
    fun decode(value: String): ByteArray {
        checkFormat(value.length <= ENCODED_LIMIT) { "Encoded Kmeer asset exceeds 64 MiB decoded limit" }
        val base64 = ByteArray(value.length)
        for (i in value.indices) {
            val c = value[i].code - 1
            checkFormat(c in 0..127) { "Expected shifted ASCII Base64 in Kmeer resource" }
            base64[i] = c.toByte()
        }
        val decoded = try {
            Base64.getDecoder().decode(base64)
        } catch (e: IllegalArgumentException) {
            throw KmeerFormatException("Invalid shifted Base64 in Kmeer resource", e)
        }
        checkFormat(decoded.size <= MAX_ASSET) { "Decoded Kmeer asset exceeds 64 MiB" }
        return decoded
    }

    internal fun copyDecoded(input: InputStream, output: OutputStream, account: (Int) -> Unit) {
        val buffered = input.buffered()
        val shifted = object : InputStream() {
            override fun read(): Int {
                val value = buffered.read()
                if (value < 0) return -1
                checkFormat(value in 1..128) { "Expected shifted ASCII Base64 in Kmeer resource" }
                return value - 1
            }
        }
        val decoder = Base64.getDecoder().wrap(shifted)
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = try {
                decoder.read(buffer)
            } catch (e: IOException) {
                throw KmeerFormatException("Invalid shifted Base64 in Kmeer resource", e)
            }
            if (count < 0) break
            account(count)
            output.write(buffer, 0, count)
        }
        checkFormat(shifted.read() == -1) { "Trailing data in shifted Kmeer Base64" }
    }

    fun encode(bytes: ByteArray): String {
        checkFormat(bytes.size <= MAX_ASSET) { "Kmeer asset exceeds 64 MiB" }
        val base64 = Base64.getEncoder().encode(bytes)
        for (i in base64.indices) base64[i] = (base64[i] + 1).toByte()
        return String(base64, Charsets.US_ASCII)
    }
}

internal class ResourceBudget {
    private var size = 0L

    fun charge(bytes: Long) {
        size += bytes
        checkFormat(size <= MAX_INPUT) { "Decoded Kmeer resources exceed 256 MiB in aggregate" }
    }
}

private fun storeAsset(
    input: MiniRealmReader.FieldInput,
    encodedText: Boolean,
    staging: Path?,
    budget: ResourceBudget,
    limit: Int = MAX_ASSET,
): KmeerAsset = input.stream.use { stream ->
    fun copy(output: OutputStream) {
        if (encodedText) {
            var bytes = 0L
            KmeerStringCodec.copyDecoded(stream, output) { count ->
                bytes += count
                checkFormat(bytes <= limit) { "Kmeer 解码素材超过 ${limit / MIB} MiB 上限" }
                budget.charge(count.toLong())
            }
        } else {
            checkFormat(input.size <= limit) { "Kmeer 素材超过 ${limit / MIB} MiB 上限" }
            budget.charge(input.size)
            stream.copyTo(output)
        }
    }
    if (staging == null) KmeerAsset(ByteArrayOutputStream().also(::copy).toByteArray())
    else {
        val target = Files.createTempFile(staging, "asset-", ".tmp")
        Files.newOutputStream(target).use(::copy)
        KmeerAsset(target)
    }
}

private data class ImageFields(val resource: KmeerResource, val counts: Map<KmeerDensity, Int>)

internal fun readResources(
    table: MiniRealmReader.Table,
    rows: Sequence<Pair<String, MiniRealmReader.Row>>,
    budget: ResourceBudget = ResourceBudget(),
    originals: MutableMap<String, KmeerResource>? = null,
    staging: Path? = null,
): Map<String, KmeerResource> {
    val index = linkedMapOf<String, MiniRealmReader.Row>()
    for ((id, row) in rows) {
        checkFormat(index.put(id, row) == null) { "Duplicate Kmeer resource $id" }
    }

    val decoded = mutableMapOf<String, ImageFields>()
    fun image(id: String): ImageFields = decoded.getOrPut(id) {
        val row = index.getValue(id)
        val variants = linkedMapOf<KmeerDensity, KmeerAsset>()
        val counts = linkedMapOf<KmeerDensity, Int>()
        for (density in KmeerDensity.entries) {
            val binary = "${density.field}Data"
            val data = if (binary in table.columnNames) row.openBinary(binary) else null
            if (data != null && data.size > 0) {
                variants[density] = storeAsset(data, encodedText = false, staging, budget)
                continue
            }
            data?.stream?.close()
            if (density.field !in table.columnNames) continue
            val text = row.openString(density.field, ENCODED_LIMIT) ?: continue
            val count = if (id.endsWith("_anim_bg") && text.size <= 10) row.string(density.field, 10)?.toIntOrNull() else null
            if (count != null) {
                text.stream.close()
                checkFormat(count in 1..256) { "Invalid Kmeer segment count $count for $id" }
                counts[density] = count
            } else if (text.size != 0L) {
                variants[density] = storeAsset(text, encodedText = true, staging, budget)
            } else text.stream.close()
        }
        ImageFields(KmeerResource.fromAssets(variants), counts)
    }

    val used = hashSetOf<String>()
    val videos = linkedMapOf<String, KmeerResource>()
    // Temporary parts and the final output are bounded independently on disk.
    val outputBudget = staging?.let { ResourceBudget() }
    // Assemble one video before loading unrelated artwork. Imported themes only need the
    // final media; the compatibility library additionally retains the original segment rows.
    for (id in index.keys) {
        if (!id.endsWith("_anim_bg")) continue
        val fields = image(id)
        if (fields.counts.isEmpty()) continue
        val segments = hashSetOf<String>()
        val assembled = fields.counts.mapValues { (density, count) ->
            val parts = List(count) { part ->
                val name = "$id.$part"
                segments.add(name)
                val segment = decoded[name] ?: if (name in index) image(name) else null
                segment?.resource?.preferredAsset(density)
                    ?: throw KmeerFormatException("Missing Kmeer video segment $name for ${density.field}")
            }
            val size = parts.sumOf { it.size }
            checkFormat(size <= MAX_ASSET) { "视频 $id 超过 Kmeext 64 MiB 上限（Kmeer 构建器允许到 160 MiB）" }
            (outputBudget ?: budget).charge(size)
            fun join(output: OutputStream) {
                for (part in parts) part.open().use { it.copyTo(output) }
            }
            if (staging == null) KmeerAsset(ByteArrayOutputStream(size.toInt()).also(::join).toByteArray())
            else {
                val video = Files.createTempFile(staging, "video-", ".tmp")
                Files.newOutputStream(video).use(::join)
                KmeerAsset(video)
            }
        }
        if (originals == null) {
            for (segment in segments) {
                decoded.remove(segment)?.resource?.assets?.values?.forEach {
                    it.filePath?.let(Files::deleteIfExists)
                }
            }
        }
        used.addAll(segments)
        videos[id] = KmeerResource.fromAssets(fields.resource.assets + assembled)
    }
    return buildMap {
        for (id in index.keys) {
            if (originals == null && id in used) continue
            val resource = image(id).resource
            if (resource.assets.isEmpty()) continue
            originals?.put(id, resource)
            if (id !in used) {
                outputBudget?.charge(resource.assets.values.sumOf { it.size })
                put(id, resource)
            }
        }
        putAll(videos)
    }
}
