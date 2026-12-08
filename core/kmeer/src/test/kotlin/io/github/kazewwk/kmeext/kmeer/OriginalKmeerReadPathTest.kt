package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Evaluates the native reader's field selection over the actual SDK-produced Realm rows. */
@EnabledIfEnvironmentVariable(named = "KMEEXT_KMEER_READER_FIXTURES", matches = ".+")
class OriginalKmeerReadPathTest {
    @TempDir lateinit var temporary: Path

    @Test
    fun allSixSdkExportsMatchOriginalResourcesAndSettingsInEveryReadMode() {
        val fixtures = Path.of(requireNotNull(System.getenv("KMEEXT_KMEER_READER_FIXTURES")))
        val variants = mapOf(
            "miku-static" to (30 to 108),
            "miku-floating" to (33 to 105),
            "marisa-static" to (36 to 120),
            "marisa-dynamic1" to (37 to 119),
            "marisa-dynamic2" to (38 to 118),
            "marisa-dynamic3" to (39 to 117),
        )
        for ((variant, totals) in variants) {
            val original = open(fixtures.resolve("original/$variant.cmo.png"), temporary.resolve("$variant-original.realm"))
            val exported = open(fixtures.resolve("exported/$variant.cmo.png"), temporary.resolve("$variant-exported.realm"))
            assertEquals(4L, exported.schemaVersion, variant)
            assertEquals(23, exported.formatVersion, variant)
            val sourceSettings = settings(original)
            val resultSettings = settings(exported)
            val sourceTitle = title(sourceSettings)
            assertTrue(sourceTitle.isNotBlank() && '\uFFFD' !in sourceTitle, variant)
            assertEquals(sourceTitle, title(resultSettings), variant)
            assertContentEquals(unshift(sourceSettings.getValue("style_info")),
                unshift(resultSettings.getValue("style_info")), "$variant 主题信息")
            assertContentEquals(unshift(sourceSettings.getValue("style_cover")),
                unshift(resultSettings.getValue("style_cover")), "$variant 封面")
            val metadata = setOf("style_info", "style_cover")
            assertEquals(sourceSettings - metadata, resultSettings - metadata, "$variant settings")
            val source = Images(original)
            val result = Images(exported)
            assertEquals(source.ids, result.ids, "$variant resource IDs")
            assertEquals(totals, result.ids.size to (resultSettings - metadata).size, variant)
            for (id in source.ids) {
                for (density in listOf("hd", "fhd", "qhd")) for (autoNinePatch in listOf(false, true)) {
                    val mode = "$variant/$id/$density/auto_9_patch=$autoNinePatch"
                    val expected = assertNotNull(source.read(id, density, autoNinePatch), mode)
                    assertContentEquals(expected, result.read(id, density, autoNinePatch), mode)
                }
            }
            println("$variant $sourceTitle: ${result.ids.size} resources, ${(resultSettings - metadata).size} settings, 6 read modes")
        }
    }

    // RunnableC1854 / C1859: first marker in the first 12 MiB, then 64 raw key bytes.
    private fun open(file: Path, plain: Path): MiniRealmReader {
        val marker = byteArrayOf(16, 62, 3, 3, 30, 0, 0, 49, 85, 88, 48, 2)
        RandomAccessInput.of(file).use { input ->
            val prefix = input.read(0, minOf(input.size, 12L * 1024 * 1024).toInt())
            val start = (0..prefix.size - marker.size).first { offset ->
                marker.indices.all { prefix[offset + it] == marker[it] }
            }
            val keyOffset = start + marker.size
            assertTrue(keyOffset + 64 <= prefix.size, file.fileName.toString())
            assertEquals("IEND", prefix.copyOfRange(start - 8, start - 4).decodeToString(), file.fileName.toString())
            val key = prefix.copyOfRange(keyOffset, keyOffset + 64)
            Files.newOutputStream(plain).use { output -> RealmPageCipher.decrypt(input, key, keyOffset + 64, output) }
        }
        return MiniRealmReader.open(plain)
    }

    private fun settings(realm: MiniRealmReader): Map<String, String> {
        val table = realm.table("AobaString")
        return table.rows()
            .filter { "k1" !in table.columnNames || !it.hasBinary("k1") }
            .associate { requireNotNull(it.string("id")) to requireNotNull(it.string("content")) }
    }

    // C1858 reads the last nonempty value keyed by the exact name.
    private fun title(settings: Map<String, String>): String =
        unshift(settings.getValue("style_info")).decodeToString().lineSequence()
            .filter { it.startsWith("主题名称=") }.map { it.substringAfter('=') }.last { it.isNotEmpty() }

    private class Images(realm: MiniRealmReader) {
        private val table = realm.table("AobaImage")
        private val rows = table.rows()
            .filter { "k2" !in table.columnNames || !it.hasBinary("k2") }
            .associateBy { requireNotNull(it.string("id")) }
        val ids = rows.keys.filterNot { id ->
            id.substringBeforeLast('.').endsWith("_anim_bg") && id.substringAfterLast('.').toIntOrNull() != null
        }.toSet()

        // AbstractC1901.m3920: the count uses device tier even when m3915 forces QHD for the pieces.
        fun read(id: String, device: String, autoNinePatch: Boolean): ByteArray? {
            val row = rows.getValue(id)
            val preferred = if (autoNinePatch) "qhd" else device
            if (!id.endsWith("_anim_bg")) return image(row, preferred)
            val count = order(device).firstNotNullOfOrNull { tier -> row.string(tier) }?.toIntOrNull()
                ?: return null
            return ByteArrayOutputStream().use { joined ->
                repeat(count) { part ->
                    joined.write(assertNotNull(rows["$id.$part"]?.let { image(it, preferred) }, "$id.$part"))
                }
                joined.toByteArray()
            }
        }

        // AbstractC1901.m3915: try every binary tier before the shifted Base64 fields.
        private fun image(row: MiniRealmReader.Row, preferred: String): ByteArray? {
            val tiers = order(preferred)
            val binary = tiers.firstNotNullOfOrNull { tier ->
                val field = "${tier}Data"
                if (field in table.columnNames) row.binary(field)?.takeIf { it.size > 20 } else null
            }
            if (binary != null) return binary
            val encoded = tiers.firstNotNullOfOrNull { tier -> row.string(tier)?.takeIf { it.length > 20 } }
            return encoded?.let(::unshift)
        }

        private fun order(first: String) = listOf(first, "qhd", "fhd", "hd").distinct()
    }

    companion object {
        // AbstractC1901.m3903 subtracts one before decoding standard Base64.
        private fun unshift(text: String): ByteArray =
            Base64.getMimeDecoder().decode(ByteArray(text.length) { (text[it].code - 1).toByte() })
    }
}
