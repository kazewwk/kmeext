package io.github.kazewwk.kmeext.kmeer

import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path

enum class KmeerImportStage(val summary: String) {
    RECOGNITION("无法识别主题文件"), DIRECTORY("无法读取 ZIP 目录"), CMO("无法读取 Kmeer CMO"),
    MEDIA("无法读取 Kmeer 素材"),
}

class KmeerFormatException(
    message: String,
    cause: Throwable? = null,
    val stage: KmeerImportStage? = null,
    val entryOrdinal: Int? = null,
    val entryName: String? = null,
) : IllegalArgumentException(message, cause)

internal inline fun <T> atStage(
    stage: KmeerImportStage,
    entryOrdinal: Int? = null,
    entryName: String? = null,
    read: () -> T,
): T = try {
    read()
} catch (e: Exception) {
    if (e is KmeerFormatException && e.stage != null) throw e
    if (e !is java.io.IOException && e !is IllegalArgumentException &&
        e !is io.github.kazewwk.kmeext.theme.ThemeFormatException) throw e
    val ordinal = entryOrdinal ?: (e as? io.github.kazewwk.kmeext.theme.source.ZipDirectoryException)?.ordinal
    val name = entryName ?: (e as? io.github.kazewwk.kmeext.theme.ThemeFormatException)?.entry
    val prefix = listOfNotNull(ordinal?.let { "ZIP #$it" }, name).joinToString(" ")
    val detail = e.message ?: e.javaClass.simpleName
    throw KmeerFormatException(if (prefix.isEmpty()) detail else "$prefix: $detail", e, stage, ordinal, name)
}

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

/** INI payloads have no charset field. A UTF-8 BOM is authoritative. */
internal fun ByteArray.kmeerText(): String {
    val bom = size >= 3 && this[0] == 0xef.toByte() && this[1] == 0xbb.toByte() && this[2] == 0xbf.toByte()
    if (bom) return utf8(3, size - 3)
    return try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this)).toString()
    } catch (_: CharacterCodingException) {
        try {
            Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(this)).toString()
        } catch (e: CharacterCodingException) {
            throw KmeerFormatException("Invalid UTF-8 or GB18030 in Kmeer text", e)
        }
    }
}
