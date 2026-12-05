package io.github.kazewwk.velum.kmeer

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream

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

internal class KmeerAssets(private val root: Path) {
    data class Reference(val json: JsonElement, val plainImage: Boolean, val skippedDensities: Int)
    private val written = hashSetOf<String>()
    private var total = 0L

    fun write(resource: KmeerResource, video: Boolean): Reference? {
        var plainImage = false
        val paths = buildMap {
            for ((density, bytes) in resource.variants) {
                val media = Media.detect(bytes)?.takeIf { it.video == video } ?: continue
                val ninePatch = if (media == Media.PNG) {
                    val png = PngStructure.read(bytes)
                    checkFormat(png.end == bytes.size) { "Unexpected data after asset PNG IEND" }
                    png.ninePatch || isSourceNinePatch(bytes, png)
                } else false
                if (!video && !ninePatch) plainImage = true
                val extension = if (ninePatch) "9.png" else media.extension
                val path = "assets/${hash(bytes)}.$extension"
                if (written.add(path)) writeFile(path, bytes)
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
        val reader = ImageIO.getImageReadersByFormatName("png").next()
        try {
            MemoryCacheImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                reader.setInput(input, true, true)
                val image = reader.read(0)
                fun transparent(x: Int, y: Int) = image.getRGB(x, y) ushr 24 == 0
                fun marker(pixel: Int) = pixel == 0xff000000.toInt()
                if (!transparent(0, 0) || !transparent(0, height - 1) ||
                    !transparent(width - 1, 0) || !transparent(width - 1, height - 1)) return false
                val horizontal = 1 until width - 1
                val vertical = 1 until height - 1
                fun edge(x: Int, y: Int) = transparent(x, y) || marker(image.getRGB(x, y))
                return horizontal.any { marker(image.getRGB(it, 0)) } &&
                    vertical.any { marker(image.getRGB(0, it)) } &&
                    horizontal.all { edge(it, 0) && edge(it, height - 1) } &&
                    vertical.all { edge(0, it) && edge(width - 1, it) }
            }
        } catch (e: IOException) {
            throw KmeerFormatException("Invalid NinePatch source PNG", e)
        } finally {
            reader.dispose()
        }
    }

    companion object {
        fun hash(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}
