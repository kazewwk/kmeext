package io.github.kazewwk.velum.kmeer

import java.io.DataInputStream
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
    val size = Files.size(this)
    checkFormat(size in 0..MAX_INPUT.toLong()) { "Input exceeds 256 MiB: $this" }
    return Files.newInputStream(this).use { input ->
        ByteArray(size.toInt()).also {
            DataInputStream(input).readFully(it)
            checkFormat(input.read() == -1) { "Input size changed while reading: $this" }
        }
    }
}

internal fun ByteArray.utf8(offset: Int = 0, size: Int = this.size): String =
    try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this, offset, size)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) {
        throw KmeerFormatException("Invalid UTF-8 in Kmeer data", e)
    }
