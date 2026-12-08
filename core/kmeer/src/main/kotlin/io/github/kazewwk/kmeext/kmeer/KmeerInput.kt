package io.github.kazewwk.kmeext.kmeer

import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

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
    if (e is KmeerSizeException || e is KmeerFormatException && e.stage != null) throw e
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

internal fun Path.readKmeerInput(checkpoint: () -> Unit = {}): ByteArray {
    val size = Files.size(this)
    checkFormat(size in 0..MAX_INPUT.toLong()) { "Input exceeds 256 MiB: $this" }
    return Files.newInputStream(this).use { input ->
        ByteArray(size.toInt()).also {
            val stream = DataInputStream(input)
            var offset = 0
            while (offset < it.size) {
                checkpoint()
                val count = minOf(64 * 1024, it.size - offset)
                stream.readFully(it, offset, count)
                offset += count
            }
            checkFormat(input.read() == -1) { "Input size changed while reading: $this" }
        }
    }
}

internal fun ByteArray.utf8(offset: Int = 0, size: Int = this.size): String =
    try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this, offset, size)).toString()
    } catch (e: CharacterCodingException) {
        throw KmeerFormatException("Invalid UTF-8 in Kmeer data", e)
    }


class KmeerSizeException : IllegalArgumentException("文件过大")

/** Limits used both by metadata preflight and by the full importer. */
class KmeerReadBudget(
    val expandedBytes: Long = MAX_INPUT.toLong(),
    val imagePixels: Long = 40_000_000L,
    val checkpoint: () -> Unit = {},
    val inspectImage: (ByteArray) -> Pair<Int, Int>? = { null },
) {
    fun checkBytes(bytes: Long) {
        checkpoint()
        if (bytes > expandedBytes) throw KmeerSizeException()
    }

    fun checkPixels(width: Int, height: Int) {
        checkpoint()
        if (width.toLong() * height > imagePixels) throw KmeerSizeException()
    }

    fun checkImage(bytes: ByteArray) {
        checkpoint()
        if (Media.detect(bytes)?.kind == MediaKind.IMAGE) {
            inspectImage(bytes)?.let { (width, height) -> checkPixels(width, height) }
        }
    }
}

internal data class DecodedKmeerText(val text: String, val damaged: Boolean)

/** A UTF-8 BOM selects UTF-8 even when some of the following bytes are damaged. */
internal fun ByteArray.kmeerText(): DecodedKmeerText {
    val bom = size >= 3 && this[0] == 0xef.toByte() && this[1] == 0xbb.toByte() && this[2] == 0xbf.toByte()
    val offset = if (bom) 3 else 0
    val length = size - offset
    fun strict(charset: Charset): String? = try {
        charset.newDecoder().decode(ByteBuffer.wrap(this, offset, length)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
    val text = strict(Charsets.UTF_8) ?: if (bom) null else strict(Charset.forName("GB18030"))
    return if (text != null) DecodedKmeerText(text, '\uFFFD' in text)
    else DecodedKmeerText(String(this, offset, length, Charsets.UTF_8), damaged = true)
}

internal const val DAMAGED_THEME_INFO = "主题信息.ini 含无效编码，已忽略无法解码的字符。"

@OptIn(ExperimentalPathApi::class)
internal inline fun <T> withKmeerStaging(block: (Path) -> T): T {
    val staging = Files.createTempDirectory("kmeer-import-")
    return try {
        block(staging)
    } finally {
        staging.deleteRecursively()
    }
}
