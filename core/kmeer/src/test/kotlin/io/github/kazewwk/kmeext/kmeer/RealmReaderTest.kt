package io.github.kazewwk.kmeext.kmeer

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.*

class RealmReaderTest {
    @ParameterizedTest
    @ValueSource(longs = [1, 4])
    fun readsBusinessSchemaFromMetadata(schema: Long) {
        val (bytes) = realmFixture(schema)
        val realm = MiniRealmReader(bytes)
        assertEquals(23, realm.formatVersion)
        assertEquals(schema, realm.schemaVersion)
        assertEquals(setOf("metadata", "Fixture"), realm.tableNames)
    }

    @Test
    fun readsRowsByColumnNamesInClusterOrder() {
        val (bytes) = realmFixture()
        val table = MiniRealmReader(bytes).table("Fixture")
        assertEquals(setOf("blob", "number", "title"), table.columnNames)
        assertEquals(2, table.rowCount)
        val rows = table.rows().toList()
        assertEquals(listOf("你好", null), rows.map { it.string("title") })
        assertEquals(listOf(-23L, null), rows.map { it.integer("number") })
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), rows[0].binary("blob"))
        assertNull(rows[1].binary("blob"))
    }

    @Test
    fun selectsCommittedSlotAndItsVersion() {
        val (bytes) = realmFixture()
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        data.putLong(8, data.getLong(0)).putLong(0, 0)
        bytes[20] = 55
        bytes[21] = 23
        bytes[23] = 1
        assertEquals(1L, MiniRealmReader(bytes).schemaVersion)
    }

    @Test
    fun rejectsUnsupportedFormat() {
        val (bytes) = realmFixture()
        bytes[20] = 22
        assertContains(assertFailsWith<KmeerFormatException> { MiniRealmReader(bytes) }.message!!, "format 22")
    }

    @Test
    fun rejectsOutOfRangeAndUnalignedTopRef() {
        val (bytes) = realmFixture()
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        header.putLong(0, bytes.size.toLong())
        assertFailsWith<KmeerFormatException> { MiniRealmReader(bytes) }
        header.putLong(0, 25L)
        assertFailsWith<KmeerFormatException> { MiniRealmReader(bytes) }
    }

    @Test
    fun rejectsClusterCycles() {
        val (bytes, cluster) = realmFixture()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(cluster + 32, cluster.toLong())
        val table = MiniRealmReader(bytes).table("Fixture")
        assertContains(assertFailsWith<KmeerFormatException> { table.rows().toList() }.message!!, "Cyclic")
    }

    @Test
    fun rejectsExcessiveRowCounts() {
        val (bytes, cluster) = realmFixture()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(cluster + 24, 200_003L)
        assertContains(assertFailsWith<KmeerFormatException> { MiniRealmReader(bytes).table("Fixture").rowCount }.message!!, "rows")
    }

    @Test
    fun rejectsTypeMismatchAndUnknownColumns() {
        val (bytes) = realmFixture()
        val row = MiniRealmReader(bytes).table("Fixture").rows().first()
        assertContains(assertFailsWith<KmeerFormatException> { row.binary("title") }.message!!, "column type")
        assertContains(assertFailsWith<KmeerFormatException> { row.string("missing") }.message!!, "Missing")
    }

    @Test
    fun rejectsTruncatedCommittedLength() {
        val (bytes) = realmFixture()
        assertFailsWith<KmeerFormatException> { MiniRealmReader(bytes.copyOf(bytes.size - 1)) }
    }
}

private data class Fixture(val bytes: ByteArray, val cluster: Int)

private fun realmFixture(schema: Long = 1): Fixture {
    val writer = RealmFixture()
    val metadata = writer.table(
        listOf("version"), longArrayOf(0), longArrayOf(0), longArrayOf(0),
        writer.refs(3, writer.numbers(schema)),
    )
    val blobs = writer.refs(0x60, writer.refs(0x60, writer.blob(byteArrayOf(1, 2, 3)), writer.blob(byteArrayOf(4, 5))))
    val firstLeaf = writer.refs(3, writer.strings("你好"), blobs, writer.numbers(99, -23))
    val secondLeaf = writer.refs(3, writer.strings(null), writer.refs(0x60, 0), writer.numbers(99, 99))
    val branch = writer.refs(0xc0, 0, 3, 5, firstLeaf, secondLeaf)
    val fixture = writer.table(
        listOf("blob", "number", "title"), longArrayOf(4, 0, 2), longArrayOf(16, 16, 16),
        longArrayOf(1, 2, 0), branch,
    )
    val names = writer.strings("metadata", "class_Fixture")
    val tables = writer.refs(metadata, fixture)
    val root = writer.refs(names, tables, ((writer.offset + 32L) shl 1) or 1)
    return Fixture(writer.finish(root), branch.toInt())
}

internal class RealmFixture {
    private val data = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
    val offset: Int get() = data.position()

    init { data.position(24) }

    private fun node(flags: Int, count: Int, body: ByteArray): Long {
        val start = data.position()
        data.putInt(0x41414141).put(flags.toByte()).put((count ushr 16).toByte())
            .put((count ushr 8).toByte()).put(count.toByte()).put(body)
        while (data.position() % 8 != 0) data.put(0)
        return start.toLong()
    }

    private fun longs(flags: Int, values: LongArray): Long {
        val body = ByteBuffer.allocate(values.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach(body::putLong)
        return node(flags or 7, values.size, body.array())
    }

    // Int literals identify cluster flags. Long literals are array entries.
    fun refs(vararg values: Long): Long = longs(0x40, values)
    fun refs(flags: Int, vararg values: Long): Long =
        if (flags == 3) longs(0x40, longArrayOf(3, *values)) else longs(flags, values)

    fun numbers(vararg values: Long): Long = longs(0, values)

    fun blob(bytes: ByteArray): Long = node(0x10, bytes.size, bytes)

    fun strings(vararg values: String?): Long {
        val longest = values.maxOfOrNull { it?.toByteArray()?.size ?: 0 } ?: 0
        val width = if (longest < 16) 16 else 64
        return node(if (width == 16) 0x0d else 0x0f, values.size, ByteArray(values.size * width).also { body ->
            values.forEachIndexed { index, value ->
                val start = index * width
                val utf8 = value?.toByteArray()
                utf8?.copyInto(body, start)
                body[start + width - 1] = if (utf8 == null) width.toByte() else (width - 1 - utf8.size).toByte()
            }
        })
    }

    fun table(names: List<String>, types: LongArray, attrs: LongArray, keys: LongArray, cluster: Long): Long {
        val spec = refs(numbers(*types), strings(*names.toTypedArray()), numbers(*attrs), 0, 0, numbers(*keys))
        return refs(spec, 0, cluster)
    }

    fun finish(root: Long): ByteArray {
        data.putLong(0, root)
        "T-DB".toByteArray().copyInto(data.array(), 16)
        data.put(20, 23)
        return data.array().copyOf(data.position())
    }
}
