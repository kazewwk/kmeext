package io.github.kazewwk.kmeext.theme.source

import io.github.kazewwk.kmeext.theme.PathRules
import io.github.kazewwk.kmeext.theme.ThemeFormatException
import io.github.kazewwk.kmeext.theme.ThemeJson
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** 随机读取的字节源（文件或内存）。 */
interface RandomAccessInput : Closeable {
    val size: Long

    /** 从 [position] 读满 [length] 字节，读不满抛 [EOFException]。 */
    fun readFully(position: Long, buffer: ByteArray, offset: Int = 0, length: Int = buffer.size)

    fun read(position: Long, length: Int): ByteArray = ByteArray(length).also { readFully(position, it) }

    companion object {
        fun of(path: Path): RandomAccessInput = FileInput(path)
        fun of(bytes: ByteArray): RandomAccessInput = BytesInput(bytes.copyOf())
    }
}

private class FileInput(path: Path) : RandomAccessInput {
    private val channel = FileChannel.open(path, StandardOpenOption.READ)
    override val size: Long get() = channel.size()

    override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
        val bb = ByteBuffer.wrap(buffer, offset, length)
        var pos = position
        while (bb.hasRemaining()) {
            val n = channel.read(bb, pos)
            if (n < 0) throw EOFException("读取越过文件末尾")
            pos += n
        }
    }

    override fun close() = channel.close()
}

private class BytesInput(private val bytes: ByteArray) : RandomAccessInput {
    override val size: Long get() = bytes.size.toLong()

    override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
        if (position < 0 || position + length > bytes.size) throw EOFException("读取越过数据末尾")
        System.arraycopy(bytes, position.toInt(), buffer, offset, length)
    }

    override fun close() {}
}

/** ZIP 安全上限（第 1 节）。 */
data class ZipLimits(
    val maxEntries: Int = 4096,
    val maxEntryBytes: Long = 64L shl 20,
    val maxTotalBytes: Long = 256L shl 20,
    val maxRatio: Int = 100,
    val maxDirectoryBytes: Long = Long.MAX_VALUE,
) {
    companion object {
        val THEME = ZipLimits()
    }
}

/** 中央目录中的一个条目，加上从本地文件头算出的数据起始偏移。 */
class ZipEntryInfo internal constructor(
    val name: String,
    val method: Int,
    val flags: Int,
    val crc: Long,
    val compressedSize: Long,
    /** ZIP 头里声明的解压大小：只用于一致性比对，不作为安全依据。 */
    val declaredSize: Long,
    val localHeaderOffset: Long,
    /** 条目数据（压缩后）在 ZIP 文件内的起始偏移。 */
    val dataOffset: Long,
    val isDirectory: Boolean,
    val ordinal: Int,
) {
    val isStored: Boolean get() = method == METHOD_STORED

    companion object {
        const val METHOD_STORED = 0
        const val METHOD_DEFLATED = 8
    }
}

/** A malformed central-directory record, identified by its 1-based position. */
class ZipDirectoryException(val ordinal: Int, cause: ThemeFormatException) :
    ThemeFormatException("中央目录第 ${ordinal} 条：${cause.reason}", cause.entry, cause)

/**
 * 自行解析中央目录与本地文件头的 ZIP 读取器。
 *
 * - 拒收 ZIP64、分卷、加密、未知压缩方式、条目重叠、本地头与中央目录不一致；
 * - 解压时流式计数实际输出字节，单条目、总量、压缩比任何一项超限立即中止；
 * - 校验 CRC 与声明大小。
 */
class ZipArchive private constructor(
    private val input: RandomAccessInput,
    val entries: List<ZipEntryInfo>,
    private val limits: ZipLimits,
) : Closeable {

    private val byName: Map<String, ZipEntryInfo> = entries.associateBy { it.name }

    /** 文件条目（不含目录条目）。 */
    val files: List<ZipEntryInfo> get() = entries.filter { !it.isDirectory }

    fun entry(name: String): ZipEntryInfo? = byName[name]

    /** 读出条目的完整解压内容。 */
    fun read(entry: ZipEntryInfo): ByteArray {
        // Validate and count the actual output before allocating a contiguous array.
        val length = stream(entry, null, null)
        if (length > Int.MAX_VALUE) throw ThemeFormatException("条目过大，无法读入内存", entry.name)
        val bytes = ByteArray(length.toInt())
        var offset = 0
        stream(entry, null) { chunk, start, length ->
            if (length > bytes.size - offset) throw ThemeFormatException("实际解压大小超过 ZIP 头声明", entry.name)
            chunk.copyInto(bytes, offset, start, start + length)
            offset += length
        }
        return bytes
    }

    /**
     * 流式解压并把数据交给 [sink]，返回实际解压字节数。
     * [budget] 用于累计整个包的解压总量。
     */
    fun stream(entry: ZipEntryInfo, budget: TotalBudget?, sink: ((ByteArray, Int, Int) -> Unit)?): Long {
        val crc = CRC32()
        var total = 0L
        val name = entry.name
        fun emit(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            total += len
            if (total > limits.maxEntryBytes) {
                throw ThemeFormatException("条目解压后超过 ${limits.maxEntryBytes shr 20} MiB 上限", name)
            }
            if (total > entry.declaredSize) {
                throw ThemeFormatException("实际解压大小超过 ZIP 头声明", name)
            }
            if (name.endsWith(".json", ignoreCase = true) && total > ThemeJson.MAX_JSON_BYTES) {
                throw ThemeFormatException("JSON 文件超过 1 MiB 上限", name)
            }
            budget?.add(len.toLong(), name)
            crc.update(b, off, len)
            sink?.invoke(b, off, len)
        }

        val chunk = ByteArray(64 * 1024)
        when (entry.method) {
            ZipEntryInfo.METHOD_STORED -> {
                var pos = entry.dataOffset
                var remaining = entry.compressedSize
                while (remaining > 0) {
                    val n = minOf(remaining, chunk.size.toLong()).toInt()
                    input.readFully(pos, chunk, 0, n)
                    emit(chunk, 0, n)
                    pos += n
                    remaining -= n
                }
            }
            ZipEntryInfo.METHOD_DEFLATED -> {
                val inflater = Inflater(true)
                try {
                    val outBuf = ByteArray(64 * 1024)
                    var pos = entry.dataOffset
                    var remaining = entry.compressedSize
                    val maxByRatio = limits.maxRatio.toLong() * maxOf(entry.compressedSize, 1L)
                    var dummyFed = false
                    var realConsumed = 0L
                    while (!inflater.finished()) {
                        if (inflater.needsInput()) {
                            if (remaining > 0) {
                                val n = minOf(remaining, chunk.size.toLong()).toInt()
                                input.readFully(pos, chunk, 0, n)
                                inflater.setInput(chunk, 0, n)
                                pos += n
                                remaining -= n
                            } else if (!dummyFed) {
                                // 原始 deflate 流在 zlib 中末尾可能需要一个哑字节
                                realConsumed = inflater.bytesRead
                                inflater.setInput(ByteArray(1))
                                dummyFed = true
                            } else {
                                throw ThemeFormatException("压缩数据被截断", name)
                            }
                        }
                        val n = try {
                            inflater.inflate(outBuf)
                        } catch (e: DataFormatException) {
                            throw ThemeFormatException("压缩数据损坏：${e.message}", name, e)
                        }
                        if (n == 0 && inflater.needsDictionary()) throw ThemeFormatException("压缩数据需要预设字典，不支持", name)
                        emit(outBuf, 0, n)
                        if (total > maxByRatio) {
                            throw ThemeFormatException("压缩比超过 ${limits.maxRatio}（疑似 ZIP 炸弹）", name)
                        }
                    }
                    val consumed = if (dummyFed) realConsumed else inflater.bytesRead
                    if (total > limits.maxRatio.toLong() * maxOf(consumed, 1L)) {
                        throw ThemeFormatException("压缩比超过 ${limits.maxRatio}（疑似 ZIP 炸弹）", name)
                    }
                    if (consumed != entry.compressedSize || inflater.bytesRead > entry.compressedSize) {
                        throw ThemeFormatException("压缩数据长度与目录记录不符", name)
                    }
                } finally {
                    inflater.end()
                }
            }
            else -> throw ThemeFormatException("不支持的压缩方式 ${entry.method}", name)
        }
        if (total != entry.declaredSize) {
            throw ThemeFormatException("实际解压大小 $total 与 ZIP 头声明的 ${entry.declaredSize} 不符", name)
        }
        if (crc.value != entry.crc) {
            throw ThemeFormatException("CRC 校验失败，数据损坏", name)
        }
        return total
    }

    /** 整个包解压总量计数器。 */
    class TotalBudget(private val max: Long) {
        var used: Long = 0
            private set

        fun add(n: Long, entry: String) {
            used += n
            if (used > max) throw ThemeFormatException("整个包解压后超过 ${max shr 20} MiB 上限", entry)
        }
    }

    /** 逐条流式解压整个包，检查全部上限。返回实际解压总字节数。 */
    fun verifyAll(verifyJson: Boolean = false): Long {
        val budget = TotalBudget(limits.maxTotalBytes)
        for (entry in entries) {
            if (verifyJson && !entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true)) {
                val output = ByteArrayOutputStream()
                stream(entry, budget, output::write)
                ThemeJson.parse(output.toByteArray(), entry.name)
            } else stream(entry, budget, null)
        }
        return budget.used
    }

    override fun close() = input.close()

    companion object {
        private const val SIG_LOCAL = 0x04034b50L
        private const val SIG_CENTRAL = 0x02014b50L
        private const val SIG_EOCD = 0x06054b50L
        private const val SIG_ZIP64_LOCATOR = 0x07064b50L

        /** 打开并解析目录结构（不解压）；出错时关闭 [input] 并抛 [ThemeFormatException]。 */
        fun open(
            input: RandomAccessInput,
            limits: ZipLimits = ZipLimits.THEME,
            legacyNameCharset: Charset? = null,
        ): ZipArchive {
            try {
                return ZipArchive(input, parse(input, limits, legacyNameCharset), limits)
            } catch (e: Throwable) {
                input.close()
                when (e) {
                    is ThemeFormatException -> throw e
                    is EOFException -> throw ThemeFormatException("ZIP 文件被截断或结构损坏", null, e)
                    is java.io.IOException -> throw ThemeFormatException("读取 ZIP 失败：${e.message}", null, e)
                    else -> throw e
                }
            }
        }

        private fun u16(b: ByteArray, p: Int): Int = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)

        private fun u32(b: ByteArray, p: Int): Long =
            (u16(b, p).toLong()) or (u16(b, p + 2).toLong() shl 16)

        private fun Charset.decodeName(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size): String? =
            try {
                newDecoder().decode(ByteBuffer.wrap(bytes, offset, length)).toString()
            } catch (_: CharacterCodingException) {
                null
            }

        // APPNOTE 4.6.9. An optional Unicode Path is usable only for the original name it describes.
        private fun unicodePath(extra: ByteArray, name: ByteArray): String? {
            var pos = 0
            while (extra.size - pos >= 4) {
                val tag = u16(extra, pos)
                val length = u16(extra, pos + 2)
                val payload = pos + 4
                if (length > extra.size - payload) break
                if (tag == 0x7075 && length > 5 && extra[payload] == 1.toByte()) {
                    val crc = CRC32().apply { update(name) }.value
                    if (crc == u32(extra, payload + 1)) {
                        Charsets.UTF_8.decodeName(extra, payload + 5, length - 5)?.let { return it }
                    }
                }
                pos = payload + length
            }
            return null
        }

        private fun decodeName(name: ByteArray, extra: ByteArray, flags: Int, legacyCharset: Charset): String =
            unicodePath(extra, name)
                ?: Charsets.UTF_8.decodeName(name)
                ?: if (flags and 0x800 != 0) {
                    throw ThemeFormatException("ZIP 文件名编码错误（EFS 标记要求 UTF-8）")
                } else {
                    legacyCharset.decodeName(name)
                        ?: throw ThemeFormatException("ZIP 文件名编码错误（无法按 UTF-8 或 ${legacyCharset.name()} 解码）")
                }

        private fun parse(input: RandomAccessInput, limits: ZipLimits, legacyNameCharset: Charset?): List<ZipEntryInfo> {
            val size = input.size
            if (size < 22) throw ThemeFormatException("不是有效的 ZIP 文件（太短）")
            val tailLen = minOf(size, 22L + 0xFFFF).toInt()
            val tailStart = size - tailLen
            val tail = input.read(tailStart, tailLen)
            var eocd = -1
            var i = tailLen - 22
            while (i >= 0) {
                if (u32(tail, i) == SIG_EOCD && i + 22 + u16(tail, i + 20) == tailLen) {
                    eocd = i
                    break
                }
                i--
            }
            if (eocd < 0) throw ThemeFormatException("不是有效的 ZIP 文件（找不到中央目录结尾）")
            val eocdPos = tailStart + eocd
            val diskNo = u16(tail, eocd + 4)
            val cdDisk = u16(tail, eocd + 6)
            val entriesThisDisk = u16(tail, eocd + 8)
            val totalEntries = u16(tail, eocd + 10)
            val cdSize = u32(tail, eocd + 12)
            val cdOffset = u32(tail, eocd + 16)
            if (eocd >= 20 && u32(tail, eocd - 20) == SIG_ZIP64_LOCATOR) throw ThemeFormatException("不支持 ZIP64 格式")
            if (totalEntries == 0xFFFF || cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL) {
                throw ThemeFormatException("不支持 ZIP64 格式")
            }
            if (diskNo != 0 || cdDisk != 0 || entriesThisDisk != totalEntries) throw ThemeFormatException("不支持分卷 ZIP")
            if (totalEntries > limits.maxEntries) {
                throw ThemeFormatException("条目数 $totalEntries 超过上限 ${limits.maxEntries}")
            }
            if (cdSize > limits.maxDirectoryBytes) throw ThemeFormatException("中央目录超过大小上限")
            if (cdOffset + cdSize > eocdPos) throw ThemeFormatException("中央目录位置无效")

            val result = ArrayList<ZipEntryInfo>(totalEntries)
            val names = HashSet<String>()
            val end = cdOffset + cdSize
            var position = cdOffset
            try {
                while (position < end) {
                    if (result.size >= limits.maxEntries) {
                        throw ThemeFormatException("条目数超过上限 ${limits.maxEntries}")
                    }
                    if (end - position < 46) throw ThemeFormatException("中央目录损坏")
                    val header = input.read(position, 46)
                    if (u32(header, 0) != SIG_CENTRAL) throw ThemeFormatException("中央目录损坏")
                    val flags = u16(header, 8)
                    val method = u16(header, 10)
                    val crc = u32(header, 16)
                    val csize = u32(header, 20)
                    val usize = u32(header, 24)
                    val nameLen = u16(header, 28)
                    val extraLen = u16(header, 30)
                    val commentLen = u16(header, 32)
                    val disk = u16(header, 34)
                    val localOffset = u32(header, 42)
                    val next = position + 46 + nameLen + extraLen + commentLen
                    if (next > end) throw ThemeFormatException("中央目录损坏")
                    val nameBytes = input.read(position + 46, nameLen)
                    val rawName = if (legacyNameCharset == null) {
                        if (nameBytes.any { it < 0 }) {
                            throw ThemeFormatException("路径包含非 ASCII 字符", String(nameBytes, Charsets.UTF_8))
                        }
                        String(nameBytes, Charsets.US_ASCII)
                    } else {
                        val extra = if (extraLen == 0) ByteArray(0) else input.read(position + 46 + nameLen, extraLen)
                        decodeName(nameBytes, extra, flags, legacyNameCharset)
                    }
                    position = next

                    val isDir = rawName.endsWith("/")
                    val checkName = if (isDir) rawName.dropLast(1) else rawName
                    if (legacyNameCharset == null) {
                        PathRules.check(checkName)?.let { throw ThemeFormatException(it, rawName) }
                    }
                    if (disk != 0) throw ThemeFormatException("不支持分卷 ZIP 条目", rawName)
                    if (!names.add(rawName)) throw ThemeFormatException("条目重复", rawName)
                    if (flags and 0x1 != 0) throw ThemeFormatException("不支持加密条目", rawName)
                    if (method != ZipEntryInfo.METHOD_STORED && method != ZipEntryInfo.METHOD_DEFLATED) {
                        throw ThemeFormatException("不支持的压缩方式 $method", rawName)
                    }
                    if (csize == 0xFFFFFFFFL || usize == 0xFFFFFFFFL || localOffset == 0xFFFFFFFFL) {
                        throw ThemeFormatException("不支持 ZIP64 条目", rawName)
                    }
                    if (method == ZipEntryInfo.METHOD_STORED && csize != usize) {
                        throw ThemeFormatException("STORED 条目的压缩大小与解压大小不一致", rawName)
                    }
                    if (isDir && usize != 0L) throw ThemeFormatException("目录条目不应包含数据", rawName)
                    if (usize > limits.maxEntryBytes) {
                        throw ThemeFormatException("条目声明大小超过 ${limits.maxEntryBytes shr 20} MiB 上限", rawName)
                    }

                    // 本地文件头
                    if (localOffset + 30 > cdOffset) throw ThemeFormatException("本地文件头位置越界", rawName)
                    val lh = input.read(localOffset, 30)
                    if (u32(lh, 0) != SIG_LOCAL) throw ThemeFormatException("本地文件头签名错误", rawName)
                    val lNameLen = u16(lh, 26)
                    val lExtraLen = u16(lh, 28)
                    val lMethod = u16(lh, 8)
                    if (lMethod != method || flags != u16(lh, 6)) {
                        throw ThemeFormatException("本地文件头与中央目录的方式或标记不一致", rawName)
                    }
                    if (flags and 0x08 == 0 && (u32(lh, 14) != crc || u32(lh, 18) != csize || u32(lh, 22) != usize)) {
                        throw ThemeFormatException("本地文件头与中央目录的大小或 CRC 不一致", rawName)
                    }
                    if (localOffset + 30 + lNameLen > cdOffset) throw ThemeFormatException("本地文件头位置越界", rawName)
                    val lName = input.read(localOffset + 30, lNameLen)
                    if (!lName.contentEquals(nameBytes)) {
                        throw ThemeFormatException("本地文件头与中央目录的条目名不一致", rawName)
                    }
                    val dataOffset = localOffset + 30 + lNameLen + lExtraLen
                    if (dataOffset + csize > cdOffset) throw ThemeFormatException("条目数据越界", rawName)
                    result += ZipEntryInfo(rawName, method, flags, crc, csize, usize, localOffset, dataOffset, isDir, result.size + 1)
                }
            } catch (e: ThemeFormatException) {
                if (legacyNameCharset == null) throw e
                throw ZipDirectoryException(result.size + 1, e)
            }
            if (result.size != totalEntries) throw ThemeFormatException("中央目录条目数与结尾记录不一致")

            // 条目之间不得重叠（防止重叠式 ZIP 炸弹）
            val sorted = result.sortedBy { it.localHeaderOffset }
            for (k in 1 until sorted.size) {
                val prev = sorted[k - 1]
                if (prev.dataOffset + prev.compressedSize > sorted[k].localHeaderOffset) {
                    val error = ThemeFormatException("条目数据互相重叠（疑似 ZIP 炸弹）", sorted[k].name)
                    if (legacyNameCharset != null) throw ZipDirectoryException(sorted[k].ordinal, error)
                    throw error
                }
            }
            return result
        }
    }
}
