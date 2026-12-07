package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32

/** The PNG ends at IEND. The following 12 bytes identify the observed CMO envelope. */
class CmoContainer private constructor(
    private val bytes: ByteArray,
    val pngLength: Int,
) {
    val realmOffset: Int get() = pngLength + PREFIX.size + 64
    val preview: ByteArray get() = bytes.copyOfRange(0, pngLength)
    val key: ByteArray get() = bytes.copyOfRange(realmOffset - 64, realmOffset)
    val encryptedRealm: ByteArray get() = bytes.copyOfRange(realmOffset, bytes.size)

    fun decryptRealm(checkpoint: () -> Unit = {}): ByteArray = RealmPageCipher.decrypt(bytes, key, realmOffset, checkpoint)

    companion object {
        private val PREFIX = byteArrayOf(0x10, 0x3e, 3, 3, 0x1e, 0, 0, 0x31, 0x55, 0x58, 0x30, 2)

        fun read(path: Path): CmoContainer = parse(path.readKmeerInput())

        /** Recognizes an envelope by its PNG signature, IEND boundary and trailing CMO structure. */
        fun readOrNull(path: Path): CmoContainer? {
            val header = ByteArray(8)
            val isPng = Files.newInputStream(path).buffered().use { input ->
                for (index in header.indices) {
                    val byte = input.read()
                    if (byte < 0) return@use false
                    header[index] = byte.toByte()
                }
                PngStructure.matches(header)
            }
            return if (isPng) try {
                read(path)
            } catch (_: KmeerFormatException) {
                null
            } else null
        }

        internal fun metadata(path: Path, budget: KmeerReadBudget): Pair<PngStructure, KmeerThemeInfo> =
            RandomAccessInput.of(path).use { input ->
                budget.checkBytes(input.size)
                val png = PngStructure.read(input, budget.checkpoint, MAX_ASSET)
                budget.checkPixels(png.width, png.height)
                val tail = png.end.toLong()
                checkFormat(input.size - tail >= PREFIX.size + 64 + 2 * RealmPageCipher.PAGE_SIZE) {
                    "Truncated CMO envelope or Realm"
                }
                checkFormat(input.read(tail, PREFIX.size).contentEquals(PREFIX)) { "Unsupported CMO prefix" }
                val payload = tail + PREFIX.size
                val realm = MiniRealmReader(RealmPageCipher.pages(input, input.read(payload, 64), payload + 64, budget.checkpoint))
                val schema = realm.schemaVersion
                checkFormat(schema == 1L || schema == 4L) { "Unsupported Kmeer schema $schema" }
                val strings = realm.table("AobaString")
                val info = strings.rows().firstNotNullOfOrNull { row ->
                    budget.checkpoint()
                    if ("k1" in strings.columnNames && row.hasBinary("k1") || row.string("id", 1024) != "style_info") null
                    else row.string("content", 64 * 1024)?.let { KmeerThemeInfo.parse(KmeerStringCodec.decode(it).utf8()) }
                } ?: KmeerThemeInfo.parse("")
                png to info
            }

        fun parse(bytes: ByteArray): CmoContainer {
            checkFormat(bytes.size <= MAX_INPUT) { "CMO exceeds 256 MiB" }
            val png = PngStructure.read(bytes)
            checkFormat(png.end <= MAX_ASSET) { "CMO preview exceeds 64 MiB" }
            checkFormat(bytes.size - png.end >= PREFIX.size + 64 + 2 * RealmPageCipher.PAGE_SIZE) {
                "Truncated CMO envelope or Realm"
            }
            checkFormat(PREFIX.indices.all { bytes[png.end + it] == PREFIX[it] }) { "Unsupported CMO prefix" }
            RealmPageCipher.pageCount(bytes.size - (png.end + PREFIX.size + 64))
            return CmoContainer(bytes, png.end)
        }
    }
}

internal data class PngStructure(val end: Int, val width: Int, val height: Int, val ninePatch: Boolean) {
    companion object {
        private val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 13, 10, 26, 10)
        private val depths = mapOf(0 to setOf(1, 2, 4, 8, 16), 2 to setOf(8, 16),
            3 to setOf(1, 2, 4, 8), 4 to setOf(8, 16), 6 to setOf(8, 16))

        fun matches(bytes: ByteArray): Boolean =
            bytes.size >= signature.size && signature.indices.all { bytes[it] == signature[it] }

        fun read(bytes: ByteArray): PngStructure = read(KmeerArrayInput(bytes))

        fun read(input: RandomAccessInput, checkpoint: () -> Unit = {}, maxBytes: Int = MAX_INPUT): PngStructure {
            checkFormat(input.size >= signature.size && matches(input.read(0, signature.size))) { "Invalid PNG signature" }
            val chunk = ByteArray(32 * 1024)
            val header = ByteArray(8)
            val trailer = ByteArray(4)
            var position = signature.size
            var width = 0
            var height = 0
            var color = -1
            var depth = 0
            var palette = false
            var idat = false
            var dataEnded = false
            var ninePatch = false
            val crc = CRC32()
            repeat(65_536) { index ->
                checkpoint()
                checkFormat(input.size - position >= 12) { "Truncated PNG before IEND" }
                input.readFully(position.toLong(), header)
                val length = ByteBuffer.wrap(header).getInt(0)
                checkFormat(length >= 0 && length <= input.size - position - 12) { "Invalid PNG chunk length" }
                val start = position + 8
                if (start.toLong() + length + 4 > maxBytes) throw KmeerSizeException()
                val type = String(header, 4, 4, Charsets.ISO_8859_1)
                checkFormat(type.all { it in 'A'..'Z' || it in 'a'..'z' } && type[2] in 'A'..'Z') {
                    "Invalid PNG chunk type"
                }
                crc.reset()
                crc.update(header, 4, 4)
                var checked = 0
                while (checked < length) {
                    checkpoint()
                    val count = minOf(length - checked, chunk.size)
                    input.readFully(start.toLong() + checked, chunk, 0, count)
                    crc.update(chunk, 0, count)
                    checked += count
                }
                input.readFully(start.toLong() + length, trailer)
                checkFormat(crc.value.toInt() == ByteBuffer.wrap(trailer).getInt()) { "PNG CRC mismatch in $type" }
                checkFormat((type == "IHDR") == (index == 0)) { "PNG must begin with one IHDR" }
                position = start + length + 4
                if (idat && type != "IDAT") dataEnded = true
                when (type) {
                    "IHDR" -> {
                        checkFormat(length == 13) { "Invalid PNG IHDR length" }
                        val data = ByteBuffer.wrap(chunk)
                        width = data.getInt(0)
                        height = data.getInt(4)
                        depth = chunk[8].toInt()
                        color = chunk[9].toInt()
                        checkFormat(width > 0 && height > 0 && depth in depths[color].orEmpty() &&
                            chunk[10] == 0.toByte() && chunk[11] == 0.toByte() &&
                            chunk[12].toInt() in 0..1) { "Invalid PNG IHDR fields" }
                    }
                    "PLTE" -> {
                        checkFormat(!palette && !idat && color != 0 && color != 4 &&
                            length in 3..768 && length % 3 == 0 && (color != 3 || length / 3 <= 1.shl(depth))) {
                            "Invalid PNG palette"
                        }
                        palette = true
                    }
                    "IDAT" -> {
                        checkFormat(!dataEnded && (color != 3 || palette)) { "Invalid PNG IDAT order or palette" }
                        idat = true
                    }
                    "npTc" -> ninePatch = true
                    "IEND" -> {
                        checkFormat(length == 0 && idat) { "Invalid PNG IEND or missing IDAT" }
                        return PngStructure(position, width, height, ninePatch)
                    }
                    else -> checkFormat(type[0].isLowerCase()) { "Unsupported PNG critical chunk $type" }
                }
            }
            throw KmeerFormatException("PNG exceeds 65,536 chunks")
        }
    }
}
