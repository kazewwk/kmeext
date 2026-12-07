package io.github.kazewwk.kmeext.kmeer

import java.nio.file.Path
import java.util.Base64

data class KmeerThemeInfo(
    val name: String,
    val author: String? = null,
    val hostModule: String? = null,
    val hostOverrides: Map<String, String> = emptyMap(),
    val description: String? = null,
) {
    companion object {
        fun parse(text: String): KmeerThemeInfo {
            val fields = text.removePrefix("\uFEFF").lineSequence().mapNotNull { line ->
                val delimiter = line.indexOf('=')
                if (delimiter < 0) null else line.substring(0, delimiter).trim() to
                    line.substring(delimiter + 1).trim()
            }.filter { it.second.isNotBlank() }.toMap()
            return KmeerThemeInfo(
                name = fields["主题名称"] ?: "Kmeer 主题",
                author = fields["作者"],
                hostModule = fields["宿主模块"],
                hostOverrides = buildMap {
                    mapOf("主页宿主" to "main", "聊天宿主" to "chat", "侧栏宿主" to "drawer").forEach { (key, section) ->
                        fields[key]?.let { put(section, it) }
                    }
                },
                description = fields["资源简介"]?.replace("<换行>", "\n"),
            )
        }
    }
}

enum class KmeerDensity(val field: String) { HD("hd"), FHD("fhd"), QHD("qhd") }

data class KmeerResource(val variants: Map<KmeerDensity, ByteArray>) {
    fun preferred(density: KmeerDensity): ByteArray? =
        variants[density] ?: variants[KmeerDensity.QHD] ?: variants[KmeerDensity.FHD] ?: variants[KmeerDensity.HD]
}

data class KmeerTheme(
    val schemaVersion: Long,
    val info: KmeerThemeInfo,
    val resources: Map<String, KmeerResource>,
    val settings: Map<String, String>,
    val cover: ByteArray? = null,
    val looseMedia: Map<String, KmeerLooseMedia> = emptyMap(),
) {
    companion object {
        fun read(path: Path): KmeerTheme = read(CmoContainer.read(path))

        fun read(container: CmoContainer, checkpoint: () -> Unit = {}): KmeerTheme =
            readRealm(MiniRealmReader(container.decryptRealm(checkpoint)), container.preview, checkpoint)

        fun readRealm(realm: MiniRealmReader, preview: ByteArray? = null, checkpoint: () -> Unit = {}): KmeerTheme {
            val schema = realm.schemaVersion
            checkFormat(schema == 1L || schema == 4L) { "Unsupported Kmeer schema $schema" }
            val settings = linkedMapOf<String, String>()
            var settingChars = 0L
            var info = KmeerThemeInfo.parse("")
            var cover = preview
            val strings = realm.table("AobaString")
            for (row in strings.rows()) {
                checkpoint()
                if ("k1" in strings.columnNames && row.hasBinary("k1")) continue
                val id = row.string("id", 1024) ?: continue
                if (id == "style_cover" && preview != null) continue
                val content = row.string("content", if (id == "style_cover") ENCODED_LIMIT else 64 * 1024) ?: continue
                when (id) {
                    "style_info" -> info = KmeerThemeInfo.parse(KmeerStringCodec.decode(content).utf8())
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
            val imageTable = realm.table("AobaImage")
            val resources = readResources(imageTable, imageTable.rows().mapNotNull { row ->
                checkpoint()
                if ("k2" in imageTable.columnNames && row.hasBinary("k2")) null
                else row.string("id", 1024)?.let { it to row }
            })
            return KmeerTheme(schema, info, resources, settings, cover)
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

private data class ImageFields(val resource: KmeerResource, val counts: Map<KmeerDensity, Int>)

internal fun readResources(
    table: MiniRealmReader.Table,
    rows: Sequence<Pair<String, MiniRealmReader.Row>>,
    budget: ResourceBudget = ResourceBudget(),
    originals: MutableMap<String, KmeerResource>? = null,
): Map<String, KmeerResource> {
    val images = linkedMapOf<String, ImageFields>()
    for ((id, row) in rows) {
        val variants = linkedMapOf<KmeerDensity, ByteArray>()
        val counts = linkedMapOf<KmeerDensity, Int>()
        for (density in KmeerDensity.entries) {
            val binary = "${density.field}Data"
            val data = if (binary in table.columnNames) row.binary(binary)?.takeIf { it.isNotEmpty() } else null
            val text = if (data == null && density.field in table.columnNames) row.string(density.field, ENCODED_LIMIT) else null
            val count = text?.toIntOrNull()?.takeIf { id.endsWith("_anim_bg") }
            if (count != null) {
                checkFormat(count in 1..256) { "Invalid Kmeer segment count $count for $id" }
                counts[density] = count
            } else {
                val decoded = data ?: text?.takeIf { it.isNotEmpty() }?.let(KmeerStringCodec::decode)
                if (decoded != null) {
                    budget.charge(decoded.size.toLong())
                    variants[density] = decoded
                }
            }
        }
        checkFormat(images.put(id, ImageFields(KmeerResource(variants), counts)) == null) {
            "Duplicate Kmeer resource $id"
        }
    }

    val used = hashSetOf<String>()
    val videos = images.filterValues { it.counts.isNotEmpty() }.mapValues { (id, fields) ->
        KmeerResource(fields.resource.variants + fields.counts.mapValues { (density, count) ->
            val parts = List(count) { index ->
                val name = "$id.$index"
                used.add(name)
                images[name]?.resource?.preferred(density)
                    ?: throw KmeerFormatException("Missing Kmeer video segment $name for ${density.field}")
            }
            val size = parts.sumOf { it.size.toLong() }
            checkFormat(size <= MAX_ASSET) { "Assembled Kmeer video $id exceeds 64 MiB" }
            budget.charge(size)
            ByteArray(size.toInt()).also { joined ->
                var offset = 0
                for (part in parts) {
                    part.copyInto(joined, offset)
                    offset += part.size
                }
            }
        })
    }
    if (originals != null) {
        images.filterValues { it.resource.variants.isNotEmpty() }
            .forEach { (id, fields) -> originals[id] = fields.resource }
        // The segment rows remain in the index as original bytes. The assembled video is used for slots.
    }
    return (images.filterKeys { it !in used }.mapValues { it.value.resource } + videos)
        .filterValues { it.variants.isNotEmpty() }
}
