package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Read-only Realm Core format 23 reader for the columns used by Kmeer.
 * Offsets are file-relative, and rows are streamed in cluster traversal order.
 */
class MiniRealmReader internal constructor(private val input: RandomAccessInput) {
    constructor(bytes: ByteArray) : this(KmeerArrayInput(bytes))

    private val numeric = ByteArray(8)
    private val data = ByteBuffer.wrap(numeric).order(ByteOrder.LITTLE_ENDIAN)
    private var fileEnd = input.size.toInt()

    private fun readNumber(at: Int, length: Int): ByteBuffer {
        input.readFully(at.toLong(), numeric, 0, length)
        return data
    }

    companion object {
        fun open(file: Path): MiniRealmReader = FileChannel.open(file, StandardOpenOption.READ).use { channel ->
            val size = channel.size()
            checkFormat(size in 24..MAX_INPUT.toLong()) { "Invalid Realm size or 256 MiB limit exceeded" }
            val mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0, size)
            MiniRealmReader(object : RandomAccessInput {
                override val size: Long = size
                override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
                    mapped.get(position.toInt(), buffer, offset, length)
                }
                override fun close() = Unit
            })
        }
    }

    val formatVersion: Int
    private val tableRefs: Map<String, Long>
    val tableNames: Set<String> get() = tableRefs.keys
    val schemaVersion: Long get() = table("metadata").rows().singleOrNull()?.integer("version")
        ?: throw KmeerFormatException("Realm schema version is missing")

    init {
        checkFormat(input.size in 24L..MAX_INPUT.toLong() && String(input.read(16, 4), Charsets.US_ASCII) == "T-DB") {
            "Invalid Realm header or 256 MiB limit exceeded"
        }
        val slot = byte(23) and 1
        formatVersion = byte(20 + slot)
        checkFormat(formatVersion == 23) { "Unsupported Realm file format $formatVersion (expected 23)" }
        val rootRef = readNumber(slot * 8, 8).getLong(0)
        checkFormat(rootRef != -1L) { "Unsupported streaming Realm file" }
        val group = node(rootRef)
        val committedSize = group.tagged(2)
        checkFormat(committedSize in 24L..fileEnd.toLong() && rootRef + group.length <= committedSize) {
            "Invalid Realm committed file size"
        }
        fileEnd = committedSize.toInt()
        val names = node(group.ref(0))
        val tables = node(group.ref(1))
        checkFormat(names.count == tables.count && names.count <= 256) { "Invalid Realm table list" }
        tableRefs = buildMap {
            for (i in 0 until names.count) {
                val name = names.shortString(i, false)!!.removePrefix("class_")
                val ref = tables.ref(i)
                if (ref != 0L) checkFormat(put(name, ref) == null) { "Duplicate Realm table $name" }
            }
        }
    }

    fun table(name: String): Table {
        val ref = tableRefs[name] ?: throw KmeerFormatException("Missing Realm table $name")
        val table = node(ref)
        val spec = node(table.ref(0))
        val types = node(spec.ref(0))
        val names = node(spec.ref(1))
        val attributes = node(spec.ref(2))
        val enumKeys = spec.ref(4).takeIf { it != 0L }?.let(::node)
        val keys = node(spec.ref(5))
        checkFormat(names.count <= 256 && types.count == keys.count && keys.count == attributes.count &&
            names.count <= types.count && (enumKeys == null || enumKeys.count == names.count)) {
            "Invalid Realm column list for $name"
        }
        val columns = buildMap {
            for (i in 0 until names.count) {
                val column = names.shortString(i, false)!!
                val type = types.value(i).toInt()
                val flags = attributes.value(i).toInt()
                val slot = (keys.value(i) and 0xffff).toInt() + 1
                val nullable = flags and 16 != 0
                val collection = flags and (32 or 64 or 128) != 0
                val definition = Column(slot, type, nullable, collection, enumKeys?.ref(i) ?: 0L)
                checkFormat(put(column, definition) == null) { "Duplicate Realm column $name.$column" }
            }
        }
        return Table(name, columns, table.ref(2))
    }

    inner class Table internal constructor(
        val name: String,
        private val columns: Map<String, Column>,
        private val root: Long,
    ) {
        val columnNames: Set<String> get() = columns.keys
        val rowCount: Int get() = node(root).rowCount()

        fun rows(): Sequence<Row> = sequence {
            var rows = 0
            val visited = HashSet<Long>()
            suspend fun SequenceScope<Row>.walk(ref: Long, expectedDepth: Int? = null): Int {
                checkFormat(visited.size < MAX_ROWS && visited.add(ref)) { "Cyclic or oversized Realm cluster tree in $name" }
                val cluster = node(ref)
                val count = cluster.rowCount()
                val rawDepth = if (cluster.inner) cluster.tagged(1) else 0L
                checkFormat(rawDepth in 0L..8L && (expectedDepth == null || rawDepth == expectedDepth.toLong())) {
                    "Unsupported Realm cluster depth in $name"
                }
                val depth = rawDepth.toInt()
                if (cluster.inner) {
                    checkFormat(depth > 0 && cluster.count in 4..4099) { "Invalid Realm cluster branch in $name" }
                    var actual = 0
                    for (i in 3 until cluster.count) actual += walk(cluster.ref(i), depth - 1)
                    checkFormat(actual == count) { "Realm cluster row count mismatch in $name" }
                } else {
                    rows += count
                    checkFormat(rows <= MAX_ROWS) { "Realm table $name exceeds $MAX_ROWS rows" }
                    if (count != 0) {
                        val fields = columns.mapValues { (_, column) ->
                            val values = node(cluster.ref(column.slot))
                            ColumnValues(column, values, count)
                        }
                        for (i in 0 until count) yield(Row(name, i, fields))
                    }
                }
                return count
            }
            walk(root)
        }
    }

    inner class Row internal constructor(
        private val table: String,
        private val index: Int,
        private val fields: Map<String, ColumnValues>,
    ) {
        private fun field(name: String, type: Int): ColumnValues {
            val field = fields[name] ?: throw KmeerFormatException("Missing Realm column $table.$name")
            checkFormat(!field.column.collection && field.column.type == type) {
                "Unsupported Realm column type for $table.$name (type ${field.column.type}, collection ${field.column.collection})"
            }
            return field
        }

        fun string(name: String, limit: Int = MAX_ASSET): String? = field(name, 2).string(index, limit)
        fun integer(name: String): Long? = field(name, 0).integer(index)
        internal fun hasBinary(name: String): Boolean = field(name, 4).hasBytes(index)
        fun binary(name: String, limit: Int = MAX_ASSET): ByteArray? = field(name, 4).binary(index, limit)
        internal fun openBinary(name: String, limit: Int = MAX_ASSET): FieldInput? = field(name, 4).openBinary(index, limit)
        internal fun openString(name: String, limit: Int): FieldInput? = field(name, 2).openString(index, limit)
    }

    internal data class FieldInput(val size: Long, val stream: InputStream)

    internal data class Column(val slot: Int, val type: Int, val nullable: Boolean, val collection: Boolean, val enum: Long)

    internal inner class ColumnValues(val column: Column, private val values: Node, expectedRows: Int) {
        private val binary = !column.collection && column.type in setOf(2, 4) && values.refs
        private val blob = if (binary) BlobColumn(values) else null
        private val dictionary = column.enum.takeIf { it != 0L }?.let(::node)

        init {
            val count = when {
                blob != null -> blob.count
                column.type == 0 && column.nullable && !column.collection -> values.count - 1
                else -> values.count
            }
            checkFormat(count == expectedRows) { "Realm column size $count differs from cluster size $expectedRows" }
        }

        fun string(index: Int, limit: Int): String? {
            if (blob != null) return blob.string(index, limit)
            if (dictionary != null) {
                val key = values.value(index)
                checkFormat(key in 0L..MAX_ROWS.toLong()) { "Invalid Realm string dictionary index" }
                return if (dictionary.refs) BlobColumn(dictionary).string(key.toInt(), limit)
                    else dictionary.shortString(key.toInt(), column.nullable)
            }
            return values.shortString(index, column.nullable)
        }

        fun openString(index: Int, limit: Int): FieldInput? {
            if (blob != null) return blob.openString(index, limit)
            if (dictionary?.refs == true) {
                val key = values.value(index)
                checkFormat(key in 0L..MAX_ROWS.toLong()) { "Invalid Realm string dictionary index" }
                return BlobColumn(dictionary).openString(key.toInt(), limit)
            }
            val bytes = string(index, limit)?.toByteArray(Charsets.UTF_8) ?: return null
            checkFormat(bytes.size <= limit) { "Realm string exceeds byte limit $limit" }
            return FieldInput(bytes.size.toLong(), bytes.inputStream())
        }

        fun openBinary(index: Int, limit: Int): FieldInput? =
            (blob ?: throw KmeerFormatException("Invalid Realm binary column")).read(index)?.let { value ->
                checkFormat(value.size <= minOf(limit, MAX_ASSET)) { "Realm binary exceeds byte limit $limit" }
                FieldInput(value.size, value.open(value.size))
            }

        fun integer(index: Int): Long? {
            if (!column.nullable) return values.value(index)
            val sentinel = values.value(0)
            return values.value(index + 1).takeUnless { it == sentinel }
        }

        fun hasBytes(index: Int): Boolean = (blob ?: throw KmeerFormatException("Invalid Realm binary column"))
            .hasBytes(index)

        fun binary(index: Int, limit: Int): ByteArray? = (blob ?: throw KmeerFormatException("Invalid Realm binary column"))
            .read(index)?.binary(limit)
    }

    private inner class BlobColumn(private val values: Node) {
        private val large = values.context
        private val ends = if (large) null else node(values.ref(0))
        private val blob = if (large) null else node(values.ref(1))
        private val nulls = if (large) null else node(values.ref(2))
        val count = ends?.count ?: values.count

        init {
            if (!large) checkFormat(values.count == 3 && nulls!!.count == count && blob!!.scheme == 2) {
                "Invalid Realm small blob column"
            }
        }

        fun hasBytes(index: Int): Boolean {
            if (large) {
                val ref = values.ref(index)
                if (ref == 0L) return false
                val part = node(ref)
                return part.context || part.count > 0
            }
            if (nulls!!.value(index) != 0L) return false
            val start = if (index == 0) 0L else ends!!.value(index - 1)
            val end = ends!!.value(index)
            checkFormat(start in 0..end && end <= blob!!.count) { "Invalid Realm blob offsets" }
            return end > start
        }

        fun read(index: Int): Slices? {
            if (large) {
                val ref = values.ref(index)
                if (ref == 0L) return null
                val part = node(ref)
                if (!part.context) return Slices(listOf(part.slice()))
                checkFormat(part.count in 1..4096) { "Oversized Realm split blob" }
                return Slices(List(part.count) { node(part.ref(it)).slice() })
            }

            if (nulls!!.value(index) != 0L) return null
            val start = if (index == 0) 0L else ends!!.value(index - 1)
            val end = ends!!.value(index)
            checkFormat(start in 0..end && end <= blob!!.count) { "Invalid Realm blob offsets" }
            return Slices(listOf(Slice(blob!!.start + start.toInt(), (end - start).toInt())))
        }

        private fun checkedString(index: Int, limit: Int): Slices? {
            val value = read(index) ?: return null
            checkFormat(value.size <= limit.toLong() + 1) { "Realm string exceeds byte limit $limit" }
            val last = value.parts.last()
            checkFormat(last.size > 0 && byte(last.offset + last.size - 1) == 0) {
                "Realm string lacks terminator"
            }
            return value
        }

        fun openString(index: Int, limit: Int): FieldInput? = checkedString(index, limit)?.let {
            FieldInput(it.size - 1, it.open(it.size - 1))
        }

        fun string(index: Int, limit: Int): String? {
            val value = checkedString(index, limit) ?: return null
            if (value.parts.size == 1) {
                val part = value.parts.single()
                return input.read(part.offset.toLong(), part.size - 1).utf8()
            }
            val joined = value.join()
            return joined.utf8(0, joined.size - 1)
        }
    }

    internal data class Slice(val offset: Int, val size: Int)

    private inner class Slices(val parts: List<Slice>) {
        val size = parts.sumOf { it.size.toLong() }
        init {
            // A shifted Base64 string may occupy up to 4/3 of the decoded asset limit.
            checkFormat(size <= MAX_ASSET.toLong() * 4 / 3 + 5) { "Realm blob exceeds encoded asset limit" }
        }

        fun open(length: Long): InputStream = object : InputStream() {
            private var left = length
            private var partIndex = 0
            private var offset = 0

            private fun part(): Slice {
                while (offset == parts[partIndex].size) {
                    partIndex++
                    offset = 0
                }
                return parts[partIndex]
            }

            override fun read(): Int {
                if (left == 0L) return -1
                val part = part()
                left--
                return byte(part.offset + offset++)
            }

            override fun read(bytes: ByteArray, start: Int, length: Int): Int {
                if (length == 0) return 0
                if (left == 0L) return -1
                val total = minOf(left, length.toLong()).toInt()
                var copied = 0
                while (copied < total) {
                    val part = part()
                    val count = minOf(total - copied, part.size - offset)
                    input.readFully((part.offset + offset).toLong(), bytes, start + copied, count)
                    offset += count
                    copied += count
                }
                left -= total
                return total
            }
        }

        fun join(): ByteArray = ByteArray(size.toInt()).also { bytes ->
            open(size).use { java.io.DataInputStream(it).readFully(bytes) }
        }

        fun binary(limit: Int): ByteArray {
            checkFormat(size <= minOf(limit, MAX_ASSET)) { "Realm binary exceeds byte limit $limit" }
            return join()
        }
    }

    private fun node(ref: Long): Node {
        checkFormat(ref in 24L..(fileEnd - 8).toLong() && ref % 8 == 0L) { "Invalid Realm array reference $ref" }
        return Node(ref.toInt())
    }

    internal inner class Node(offset: Int) {
        private val flags = byte(offset + 4)
        val inner = flags and 0x80 != 0
        val refs = flags and 0x40 != 0
        val context = flags and 0x20 != 0
        val scheme = (flags ushr 3) and 3
        val count = (byte(offset + 5) shl 16) or (byte(offset + 6) shl 8) or byte(offset + 7)
        private val width = (1 shl (flags and 7)) ushr 1
        val start = offset + 8
        val length: Int

        init {
            checkFormat(readNumber(offset, 4).getInt(0) == 0x41414141) { "Invalid Realm array header at $offset" }
            val body = when (scheme) {
                0 -> (count.toLong() * width + 7) / 8
                1 -> count.toLong() * width
                2 -> count.toLong()
                else -> throw KmeerFormatException("Unsupported Realm array width scheme at $offset")
            }
            checkFormat(body <= fileEnd - start) { "Truncated Realm array at $offset" }
            length = body.toInt() + 8
        }

        fun rowCount(): Int {
            val count = when {
                inner -> tagged(2)
                value(0) and 1 == 1L -> tagged(0)
                else -> node(ref(0)).count.toLong()
            }
            checkFormat(count in 0L..MAX_ROWS.toLong()) { "Realm cluster exceeds $MAX_ROWS rows" }
            return count.toInt()
        }

        fun value(index: Int): Long {
            checkFormat(scheme == 0 && index in 0 until count) { "Invalid Realm array index $index" }
            if (width == 0) return 0L
            val bit = index * width
            val at = start + (bit ushr 3)
            return when (width) {
                1, 2, 4 -> ((byte(at) ushr (bit and 7)) and ((1 shl width) - 1)).toLong()
                8 -> byte(at).toByte().toLong()
                16 -> readNumber(at, 2).getShort(0).toLong()
                32 -> readNumber(at, 4).getInt(0).toLong()
                else -> readNumber(at, 8).getLong(0)
            }
        }

        fun ref(index: Int): Long = value(index).also {
            checkFormat(refs && it >= 0 && it % 8 == 0L) { "Invalid Realm reference at array index $index" }
        }

        fun tagged(index: Int): Long {
            val value = value(index)
            checkFormat(value and 1 == 1L) { "Expected tagged Realm integer at array index $index" }
            return value ushr 1
        }

        fun shortString(index: Int, nullable: Boolean): String? {
            checkFormat(scheme == 1 && index in 0 until count) { "Unsupported Realm string array" }
            if (width == 0) return if (nullable) null else ""
            val at = start + index * width
            val size = width - 1 - byte(at + width - 1)
            if (size == -1) return if (nullable) null else ""
            checkFormat(size in 0 until width && byte(at + size) == 0) { "Invalid Realm short string" }
            return input.read(at.toLong(), size).utf8()
        }

        internal fun slice(): Slice {
            checkFormat(scheme == 2 && !refs && !context) { "Unsupported Realm blob segment" }
            return Slice(start, count)
        }
    }

    private fun byte(index: Int): Int = readNumber(index, 1).get(0).toInt() and 0xff
}


internal class KmeerArrayInput(private val bytes: ByteArray) : RandomAccessInput {
    override val size: Long get() = bytes.size.toLong()

    override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
        checkFormat(position in 0L..size && length.toLong() <= size - position) { "截断的 Kmeer 数据" }
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + length)
    }

    override fun close() = Unit
}
