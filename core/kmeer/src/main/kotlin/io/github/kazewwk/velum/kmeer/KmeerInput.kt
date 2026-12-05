package io.github.kazewwk.velum.kmeer

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path

class KmeerFormatException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

internal const val MIB = 1024 * 1024
internal const val MAX_INPUT = 256 * MIB
internal const val MAX_ASSET = 64 * MIB
internal const val MAX_ROWS = 100_000

internal inline fun checkFormat(condition: Boolean, message: () -> String) {
    if (!condition) throw KmeerFormatException(message())
}

internal fun Path.readKmeerInput(): ByteArray {
    checkFormat(Files.size(this) <= MAX_INPUT) { "Input exceeds 256 MiB: $this" }
    return Files.newInputStream(this).use { it.readBounded(MAX_INPUT) }
}

internal fun InputStream.readBounded(limit: Int): ByteArray {
    val bytes = readNBytes(limit)
    checkFormat(read() == -1) { "Input exceeds ${limit / MIB} MiB" }
    return bytes
}

internal fun ByteArray.utf8(offset: Int = 0, size: Int = this.size): String =
    try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this, offset, size)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) {
        throw KmeerFormatException("Invalid UTF-8 in Kmeer data", e)
    }
