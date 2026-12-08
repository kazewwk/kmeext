package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

internal enum class MediaKind { IMAGE, VIDEO, AUDIO }

internal enum class Media(val extension: String, val kind: MediaKind = MediaKind.IMAGE) {
    PNG("png"), JPEG("jpg"), WEBP("webp"), GIF("gif"),
    MP4("mp4", MediaKind.VIDEO), WEBM("webm", MediaKind.VIDEO),
    MP3("mp3", MediaKind.AUDIO), OGG("ogg", MediaKind.AUDIO), WAV("wav", MediaKind.AUDIO),
    M4A("m4a", MediaKind.AUDIO), AAC("aac", MediaKind.AUDIO), FLAC("flac", MediaKind.AUDIO);

    val video: Boolean get() = kind == MediaKind.VIDEO

    companion object {
        fun detect(bytes: ByteArray): Media? {
            fun code(at: Int, length: Int) =
                if (bytes.size >= at + length) String(bytes, at, length, Charsets.US_ASCII) else ""
            return when {
                PngStructure.matches(bytes) -> PNG
                bytes.size > 3 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte() -> JPEG
                code(0, 4) == "RIFF" && code(8, 4) == "WEBP" -> WEBP
                code(0, 6) in setOf("GIF87a", "GIF89a") -> GIF
                code(0, 4) == "OggS" -> OGG
                code(0, 4) == "RIFF" && code(8, 4) == "WAVE" -> WAV
                code(0, 4) == "fLaC" -> FLAC
                code(4, 4) == "ftyp" && code(8, 4) in setOf("M4A ", "M4B ") -> M4A
                code(4, 4) == "ftyp" && bytes.size >= 12 -> MP4
                bytes.size >= 7 && bytes[0] == 0xff.toByte() &&
                    bytes[1].toInt() and 0xf6 == 0xf0 -> AAC
                code(0, 3) == "ID3" || bytes.size >= 4 && bytes[0] == 0xff.toByte() &&
                    bytes[1].toInt() and 0xe6 in setOf(0xe2, 0xe4, 0xe6) -> MP3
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

    fun preserveSource(theme: KmeerTheme, cover: String?) {
        val source = buildJsonObject {
            put("resources", buildJsonObject {
                val media = theme.looseMedia.mapValues { (_, loose) ->
                    KmeerResource.fromAssets(mapOf(KmeerDensity.QHD to loose.asset))
                } + theme.resources
                for ((id, resource) in media) put(id, buildJsonObject {
                    for ((density, asset) in resource.assets) {
                        val kind = asset.media()
                        val ninePatch = if (kind == Media.PNG) {
                            val bytes = asset.bytes()
                            val png = inspectPng(bytes)
                            png.ninePatch || isSourceNinePatch(bytes, png)
                        } else false
                        val extension = if (ninePatch) "9.png" else kind?.extension ?: "bin"
                        val digest = asset.digest()
                        val path = originalPaths[digest to extension] ?: "assets/$digest.$extension"
                        writeFile(path, asset)
                        put(density.field, path)
                    }
                })
            })
            put("settings", JsonObject(theme.settings.mapValues { JsonPrimitive(it.value) }))
            theme.preview?.let {
                val path = if (cover != null && theme.cover?.contentEquals(it) == true) cover else {
                    "preview/kmeer-preview.png".also { preview -> writeFile(preview, it) }
                }
                put("preview", path)
            }
        }
        // Store the source settings as UTF-8 text so their separate Realm limit applies.
        writeFile(KMEER_SOURCE, source.toString().toByteArray(Charsets.UTF_8))
        writeFile(KMEER_SOURCE_INFO, theme.infoIni ?: theme.info.encode())
    }

    fun sample(bytes: ByteArray): KmeerImageSample? = pngReader.sample(bytes)

    fun isAvatarFrame(bytes: ByteArray): Boolean {
        if (Media.detect(bytes) != Media.PNG) return false
        val png = inspectPng(bytes)
        val w = png.width
        val h = png.height
        if (w < 8 || h < 8 || w.toLong() * h > 16L * MIB || maxOf(w, h) > minOf(w, h) * 1.5) return false
        return pngReader.read(bytes) { pixel ->
            // The middle 40% of the actual avatar must remain completely uncovered.
            val transparentCenter = (h * 3 / 10 until h * 7 / 10).all { y ->
                (w * 3 / 10 until w * 7 / 10).all { x -> pixel(x, y) ushr 24 == 0 }
            }
            fun painted(xs: IntRange, ys: IntRange) = ys.any { y -> xs.any { x -> pixel(x, y) ushr 24 > 32 } }
            val left = w * 3 / 10
            val right = w * 7 / 10
            val top = h * 3 / 10
            val bottom = h * 7 / 10
            transparentCenter && listOf(
                painted(left until right, 0 until top), painted(left until right, bottom until h),
                painted(0 until left, top until bottom), painted(right until w, top until bottom),
            ).count { it } >= 3
        }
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

    fun write(resource: KmeerResource, kind: MediaKind, forceQhd: Boolean): Reference? {
        var plainImage = false
        val paths = buildMap {
            for ((density, asset) in resource.assets) {
                val media = asset.media()?.takeIf { it.kind == kind || (kind == MediaKind.AUDIO && it == Media.MP4) } ?: continue
                val ninePatch = if (media == Media.PNG) {
                    val bytes = asset.bytes()
                    val png = inspectPng(bytes)
                    png.ninePatch || isSourceNinePatch(bytes, png)
                } else false
                if (kind == MediaKind.IMAGE && !ninePatch) plainImage = true
                val extension = if (ninePatch) "9.png" else media.extension
                val digest = asset.digest()
                val path = originalPaths[digest to extension] ?: "assets/$digest.$extension"
                writeFile(path, asset)
                put(density.field, JsonPrimitive(path))
            }
        }
        if (paths.isEmpty()) return null
        val preferred = if (forceQhd || paths.size == 1) {
            listOf("qhd", "fhd", "hd").first { it in paths }
        } else "auto"
        return Reference(JsonObject(paths + ("preferred" to JsonPrimitive(preferred))),
            plainImage, resource.assets.size - paths.size)
    }

    fun cover(bytes: ByteArray): String {
        val media = Media.detect(bytes)?.takeIf { it.kind == MediaKind.IMAGE }
            ?: throw KmeerFormatException("Unsupported Kmeer cover image")
        if (media == Media.PNG) inspectPng(bytes)
        val path = originalPaths[hash(bytes) to media.extension] ?: "preview/cover.${media.extension}"
        writeFile(path, bytes)
        return path
    }

    private fun writeFile(path: String, bytes: ByteArray) = writeFile(path, KmeerAsset(bytes))

    private fun writeFile(path: String, asset: KmeerAsset) {
        if (!written.add(path)) return
        checkFormat(asset.size <= MAX_ASSET) { "Asset exceeds 64 MiB" }
        total += asset.size
        checkFormat(total <= MAX_INPUT && written.size <= 4_080) { "Converted theme exceeds size or entry limit" }
        val target = root.resolve(path)
        Files.createDirectories(target.parent)
        asset.open().use { Files.copy(it, target) }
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

data class KmeerImageSample(val luminance: Double, val meanColor: ThemeColor)

/** Samples only visible image content and weights both measurements by alpha. */
fun sampleKmeerImage(width: Int, height: Int, pixel: (Int, Int) -> Int): KmeerImageSample? {
    var luminance = 0.0
    var red = 0L
    var green = 0L
    var blue = 0L
    var weight = 0L
    for (y in 0 until height) for (x in 0 until width) {
        val color = ThemeColor(pixel(x, y))
        val alpha = color.alpha
        luminance += ColorContrast.luminance(color) * alpha
        red += color.red * alpha
        green += color.green * alpha
        blue += color.blue * alpha
        weight += alpha
    }
    if (weight == 0L) return null
    fun average(sum: Long) = ((sum + weight / 2) / weight).toInt()
    return KmeerImageSample(luminance / weight, ThemeColor.argb(255, average(red), average(green), average(blue)))
}

internal const val KMEER_SOURCE = "kmeer/source.txt"
internal const val KMEER_SOURCE_INFO = "kmeer/info.ini"
