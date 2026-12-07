package io.github.kazewwk.kmeext.theme

internal object AssetMetadata {
    fun mediaType(ext: String): String = when (ext) {
        "png", "9.png" -> "image/png"
        "apng" -> "image/apng"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "agsl", "glsl", "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    fun dimensions(ext: String, bytes: ByteArray): Pair<Int, Int>? = bytes.run {
        when (ext) {
            "png", "9.png", "apng" ->
                if (size >= 24 && tag(1, "PNG") && tag(12, "IHDR")) dimensions(big(16, 4), big(20, 4)) else null
            "gif" -> if (size >= 10 && tag(0, "GIF8")) dimensions(little(6, 2), little(8, 2)) else null
            "jpg", "jpeg" -> jpeg()
            "webp" -> webp()
            "mp4" -> mp4()
            "webm" -> webm()
            else -> null
        }
    }

    private fun ByteArray.jpeg(): Pair<Int, Int>? {
        if (size < 2 || big(0, 2) != 0xffd8L) return null
        var at = 2
        while (at < size && u8(at++) == 0xff) {
            while (at < size && u8(at) == 0xff) at++
            if (at + 2 >= size) return null
            val marker = u8(at++)
            if (marker == 0xda || marker == 0xd9) return null
            val length = big(at, 2).toInt()
            if (length < 2 || at + length > size) return null
            if (marker in 0xc0..0xcf && marker !in setOf(0xc4, 0xc8, 0xcc)) {
                return if (length >= 7) dimensions(big(at + 5, 2), big(at + 3, 2)) else null
            }
            at += length
        }
        return null
    }

    private fun ByteArray.webp(): Pair<Int, Int>? {
        if (size < 25 || !tag(0, "RIFF") || !tag(8, "WEBP")) return null
        return when {
            tag(12, "VP8X") && size >= 30 -> dimensions(little(24, 3) + 1, little(27, 3) + 1)
            tag(12, "VP8L") && u8(20) == 0x2f -> {
                val bits = little(21, 4)
                dimensions((bits and 0x3fff) + 1, ((bits ushr 14) and 0x3fff) + 1)
            }
            tag(12, "VP8 ") && size >= 30 && big(23, 3) == 0x9d012aL ->
                dimensions(little(26, 2) and 0x3fff, little(28, 2) and 0x3fff)
            else -> null
        }
    }

    private data class Atom(val type: String, val start: Int, val end: Int)

    // QuickTime/ISO BMFF track header: https://developer.apple.com/documentation/quicktime-file-format/track_header_atom
    private fun ByteArray.mp4(): Pair<Int, Int>? {
        val movie = atoms(0, size).firstOrNull { it.type == "moov" } ?: return null
        return atoms(movie.start, movie.end).filter { it.type == "trak" }.firstNotNullOfOrNull { track ->
            val header = atoms(track.start, track.end).firstOrNull { it.type == "tkhd" } ?: return@firstNotNullOfOrNull null
            val minimum = if (header.start < header.end && u8(header.start) == 1) 96 else 84
            if (header.end - header.start < minimum) return@firstNotNullOfOrNull null
            dimensions(big(header.start + minimum - 8, 4) ushr 16, big(header.start + minimum - 4, 4) ushr 16)
        }
    }

    private fun ByteArray.atoms(start: Int, end: Int) = sequence {
        var at = start
        while (end - at >= 8) {
            val declared = big(at, 4)
            val header = if (declared == 1L) 16 else 8
            if (end - at < header) break
            val length = when (declared) {
                0L -> (end - at).toLong()
                1L -> big(at + 8, 8)
                else -> declared
            }
            if (length !in header.toLong()..(end - at).toLong()) break
            val next = at + length.toInt()
            yield(Atom(decodeToString(at + 4, at + 8), at + header, next))
            at = next
        }
    }

    private data class Element(val id: Long, val start: Int, val end: Int)

    // Matroska/WebM element IDs and EBML sizes: https://www.rfc-editor.org/rfc/rfc9559.html
    private fun ByteArray.webm(): Pair<Int, Int>? {
        val segment = elements(0, size).firstOrNull { it.id == 0x18538067L } ?: return null
        val tracks = elements(segment.start, segment.end).firstOrNull { it.id == 0x1654ae6bL } ?: return null
        return elements(tracks.start, tracks.end).filter { it.id == 0xaeL }.firstNotNullOfOrNull { track ->
            val video = elements(track.start, track.end).firstOrNull { it.id == 0xe0L } ?: return@firstNotNullOfOrNull null
            val dims = elements(video.start, video.end).filter { it.id == 0xb0L || it.id == 0xbaL }.associate {
                it.id to if (it.end - it.start in 1..4) big(it.start, it.end - it.start) else 0L
            }
            dimensions(dims[0xb0L] ?: 0, dims[0xbaL] ?: 0)
        }
    }

    private fun ByteArray.elements(start: Int, end: Int) = sequence {
        var at = start
        while (at < end) {
            val idWidth = vintWidth(u8(at))
            if (idWidth !in 1..4 || end - at <= idWidth) break
            val id = big(at, idWidth)
            val sizeAt = at + idWidth
            val sizeWidth = vintWidth(u8(sizeAt))
            if (sizeWidth !in 1..8 || end - sizeAt < sizeWidth) break
            val mask = (1L shl (7 * sizeWidth)) - 1
            val declared = big(sizeAt, sizeWidth) and mask
            val data = sizeAt + sizeWidth
            val length = if (declared == mask && id == 0x18538067L) (end - data).toLong() else declared
            if (length > end - data) break
            val next = data + length.toInt()
            yield(Element(id, data, next))
            at = next
        }
    }

    private fun vintWidth(first: Int) = Integer.numberOfLeadingZeros(first) - 23

    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xff
    private fun ByteArray.big(i: Int, count: Int): Long =
        (i until i + count).fold(0L) { value, index -> (value shl 8) or u8(index).toLong() }
    private fun ByteArray.little(i: Int, count: Int): Long =
        (i + count - 1 downTo i).fold(0L) { value, index -> (value shl 8) or u8(index).toLong() }
    private fun ByteArray.tag(i: Int, text: String) = text.indices.all { i + it < size && u8(i + it) == text[it].code }

    private fun dimensions(width: Long, height: Long): Pair<Int, Int>? =
        if (width in 1..Int.MAX_VALUE.toLong() && height in 1..Int.MAX_VALUE.toLong()) width.toInt() to height.toInt() else null
}
