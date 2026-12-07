package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.model.ThemeColor
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

internal enum class Media(val extension: String) {
    PNG("png"), JPEG("jpg"), WEBP("webp"), GIF("gif"), MP4("mp4"), WEBM("webm");

    val video: Boolean get() = this == MP4 || this == WEBM

    companion object {
        fun detect(bytes: ByteArray): Media? {
            fun code(at: Int, length: Int) =
                if (bytes.size >= at + length) String(bytes, at, length, Charsets.US_ASCII) else ""
            return when {
                PngStructure.matches(bytes) -> PNG
                bytes.size > 3 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte() -> JPEG
                code(0, 4) == "RIFF" && code(8, 4) == "WEBP" -> WEBP
                code(0, 6) in setOf("GIF87a", "GIF89a") -> GIF
                code(4, 4) == "ftyp" && bytes.size >= 12 -> MP4
                bytes.size >= 4 && bytes[0] == 0x1a.toByte() && bytes[1] == 0x45.toByte() &&
                    bytes[2] == 0xdf.toByte() && bytes[3] == 0xa3.toByte() -> WEBM
                else -> null
            }
        }
    }
}

internal class KmeerAssets(private val root: Path, private val pngReader: KmeerPngReader) {
    data class Reference(val json: JsonElement, val plainImage: Boolean, val skippedDensities: Int)
    private val written = hashSetOf<String>()
    private val originalPaths = mutableMapOf<Pair<String, String>, String>()
    private var total = 0L

    fun preserve(resources: Map<String, KmeerResource>, assembled: Map<String, KmeerResource>): JsonObject {
        return buildJsonObject {
            for ((id, resource) in resources.toSortedMap()) {
                put(id, buildJsonObject {
                    for ((density, bytes) in resource.variants) {
                        val kind = Media.detect(bytes)
                        val segment = id.substringAfterLast('.').toIntOrNull() != null &&
                            assembled[id.substringBeforeLast('.')]?.variants?.values?.any { Media.detect(it)?.video == true } == true
                        checkFormat(kind != null || segment) { "Unsupported default-library media: $id/${density.field}" }
                        val png = if (kind == Media.PNG) inspectPng(bytes) else null
                        val extension = when {
                            png != null && (png.ninePatch || isSourceNinePatch(bytes, png)) -> "9.png"
                            else -> kind?.extension ?: "bin"
                        }
                        val path = originalPaths.getOrPut(hash(bytes) to extension) {
                            "assets/kmeer/$id.${density.field}.$extension".also { writeFile(it, bytes) }
                        }
                        put(density.field, buildJsonObject {
                            put("file", path)
                            put("npTc", png?.ninePatch == true)
                        })
                    }
                })
            }
        }
    }

    private fun inspectPng(bytes: ByteArray): PngStructure = PngStructure.read(bytes).also {
        checkFormat(it.end == bytes.size) { "Unexpected data after asset PNG IEND" }
    }

    fun titleBackgroundColor(bytes: ByteArray): String? {
        if (Media.detect(bytes) != Media.PNG) return null
        val png = inspectPng(bytes)
        if (png.width.toLong() * png.height > 16L * MIB) return null
        var color: String? = null
        pngReader.read(bytes) { pixel ->
            val samples = (1..3).flatMap { y ->
                (1..3).map { x -> ThemeColor(pixel(png.width * x / 4, png.height * y / 4)) }
            }.filter { it.alpha == 255 }
            if (samples.size >= 5) color = samples.sortedBy(KmeerValues::luminance)[samples.size / 2].toHex()
            color != null
        }
        return color
    }

    fun write(resource: KmeerResource, video: Boolean): Reference? {
        var plainImage = false
        val paths = buildMap {
            for ((density, bytes) in resource.variants) {
                val media = Media.detect(bytes)?.takeIf { it.video == video } ?: continue
                val ninePatch = if (media == Media.PNG) {
                    val png = inspectPng(bytes)
                    png.ninePatch || isSourceNinePatch(bytes, png)
                } else false
                if (!video && !ninePatch) plainImage = true
                val extension = if (ninePatch) "9.png" else media.extension
                val digest = hash(bytes)
                val path = originalPaths[digest to extension] ?: "assets/$digest.$extension"
                writeFile(path, bytes)
                put(density.field, JsonPrimitive(path))
            }
        }
        if (paths.isEmpty()) return null
        val unique = paths.values.distinct()
        return Reference(if (unique.size == 1) unique.single() else JsonObject(paths),
            plainImage, resource.variants.size - paths.size)
    }

    fun cover(bytes: ByteArray): String = "preview/cover.png".also { path ->
        checkFormat(PngStructure.read(bytes).end == bytes.size) { "Trailing bytes in cover PNG" }
        writeFile(path, bytes)
    }

    private fun writeFile(path: String, bytes: ByteArray) {
        if (!written.add(path)) return
        checkFormat(bytes.size <= MAX_ASSET) { "Asset exceeds 64 MiB" }
        total += bytes.size
        checkFormat(total <= MAX_INPUT && written.size <= 4_080) { "Converted theme exceeds size or entry limit" }
        val target = root.resolve(path)
        Files.createDirectories(target.parent)
        Files.write(target, bytes)
    }

    private fun isSourceNinePatch(bytes: ByteArray, png: PngStructure): Boolean {
        val (width, height) = png.width to png.height
        if (width !in 3..8192 || height !in 3..8192 || width.toLong() * height > 16L * MIB) return false
        return pngReader.read(bytes) { pixel ->
            fun transparent(x: Int, y: Int) = pixel(x, y) ushr 24 == 0
            fun marker(x: Int, y: Int) = pixel(x, y) == 0xff000000.toInt()
            if (!transparent(0, 0) || !transparent(0, height - 1) ||
                !transparent(width - 1, 0) || !transparent(width - 1, height - 1)) return@read false
            val horizontal = 1 until width - 1
            val vertical = 1 until height - 1
            fun edge(x: Int, y: Int) = transparent(x, y) || marker(x, y)
            horizontal.any { marker(it, 0) } &&
                vertical.any { marker(0, it) } &&
                horizontal.all { edge(it, 0) && edge(it, height - 1) } &&
                vertical.all { edge(0, it) && edge(width - 1, it) }
        }
    }

    companion object {
        fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    }
}
