package io.github.kazewwk.kmeext.kmeer

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import io.github.kazewwk.kmeext.theme.LoadedTheme
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KmeerThemeArchiveTest {
    @TempDir
    lateinit var temporary: Path

    @Test
    fun ignoresInvalidMemberCommentsAndNestedZipWithChineseNames() {
        val target = archive(
            "主题/聊天.cmo.png" to withIconReference("图标.png"),
            "主题/素材/图标.png" to samplePng(),
            "主题/素材/附加.zip" to byteArrayOf(1, 2, 3),
            comment = "comment-marker",
        )
        val bytes = Files.readAllBytes(target)
        val at = bytes.toList().windowed(14).indexOf("comment-marker".toByteArray().toList())
        assertTrue(at >= 0)
        bytes[at] = 0xff.toByte()
        Files.write(target, bytes)
        val report = KmeerConverter().convertArchive(target, temporary.resolve("theme")).values.single()
        assertEquals(ConversionStatus.MAPPED, report.entries.single { it.id == "home_top_ico_logo" }.status)
    }

    @Test
    fun decodesGb18030WithoutEfs() {
        val target = archive("主题/聊天.cmo.png" to withIconReference("图标.png"),
            "主题/素材/图标.png" to samplePng(), charset = Charset.forName("GB18030"))
        KmeerThemeArchive.open(target).use { zip ->
            val variant = zip.read(zip.members.single())
            assertEquals("主题/素材/图标.png", variant.looseMedia.getValue("home_top_ico_logo").member)
        }
    }

    @ParameterizedTest(name = "{0}, valid as GB18030: {1}")
    @CsvSource("图.png,false", "聊天语音.png,true")
    fun resolvesUtf8LooseNamesWithoutEfs(filename: String, validGb18030: Boolean) {
        val raw = ByteBuffer.wrap(filename.toByteArray())
        val gb18030 = Charset.forName("GB18030").newDecoder()
        if (validGb18030) assertTrue(gb18030.decode(raw).toString() != filename)
        else assertFailsWith<CharacterCodingException> { gb18030.decode(raw) }

        val path = archive("test.cmo.png" to withIconReference(filename), filename to samplePng())
        clearEfs(path)
        assertLooseName(path, filename)
        val report = KmeerConverter().convertArchive(path, temporary.resolve("thread")).values.single()
        assertEquals(ConversionStatus.MAPPED, report.entries.single { it.id == "home_top_ico_logo" }.status)
        assertFalse(report.needsDistributionZip)
    }

    @Test
    fun resolvesEfsUtf8LooseName() {
        val filename = "聊天语音.png"
        assertLooseName(archive("test.cmo.png" to withIconReference(filename), filename to samplePng()), filename)
    }

    @Test
    fun unicodePathWithValidCrcOverridesTheLegacyName() {
        val asciiName = "icon.png"
        val name = "聊天语音.png"
        val path = archive("test.cmo.png" to withIconReference(name), asciiName to samplePng(),
            extras = mapOf(asciiName to unicodePath(asciiName, name)))
        assertLooseName(path, name)
        clearEfs(path)
        assertLooseName(path, name)
    }

    @Test
    fun unicodePathWithWrongCrcFallsBackToTheHeaderName() {
        val name = "聊天语音.png"
        val path = archive("test.cmo.png" to withIconReference(name), name to samplePng(),
            extras = mapOf(name to unicodePath(name, "错误的名称.png", validCrc = false)))
        assertLooseName(path, name)
    }

    @Test
    fun importsGbkStyleInfoAndExposesReadableManifest() {
        val ini = "主题名称=青岚\n作者=林风".toByteArray(Charset.forName("GBK"))
        val cmo = Files.write(temporary.resolve("gbk.cmo.png"),
            withIconReference("图.png", KmeerStringCodec.encode(ini)))
        val theme = KmeerTheme.read(cmo, temporary)
        assertEquals("青岚", theme.info.name)
        assertEquals("林风", theme.info.author)
        assertTrue(theme.notices.isEmpty())
        assertManifest(cmo, "青岚", "林风")
    }

    @Test
    fun importsDamagedStyleInfoAndWarnsWithoutDisplayingReplacementCharacters() {
        val invalid = byteArrayOf(0xff.toByte())
        val ini = "主题名称=青".toByteArray() + invalid + "岚\n作者=林".toByteArray() + invalid + "风".toByteArray()
        val cmo = Files.write(temporary.resolve("damaged.cmo.png"),
            withIconReference("图.png", KmeerStringCodec.encode(ini)))
        val theme = KmeerTheme.read(cmo, temporary)
        assertEquals("青岚", theme.info.name)
        assertEquals("林风", theme.info.author)
        assertEquals("图.png", theme.settings["home_top_ico_logo"])
        assertTrue('\uFFFD' !in theme.exportInfoIni().decodeToString())
        assertContains(assertManifest(cmo, "青岚", "林风").notices, DAMAGED_THEME_INFO)
    }

    @Test
    fun skipsBrokenStyleInfoRecordAndKeepsOtherSettings() {
        val cmo = Files.write(temporary.resolve("broken-info.cmo.png"), withIconReference("图.png", "!"))
        val theme = KmeerTheme.read(cmo, temporary)
        assertEquals("图.png", theme.settings["home_top_ico_logo"])
        assertTrue(assertManifest(cmo, "Kmeer 主题", null).notices.any { "无法读取主题信息.ini" in it })
    }

    @Test
    fun reportsOrdinalForInvalidEncodedNameAndCmo() {
        val target = archive("not-a-theme.txt" to byteArrayOf(1), "聊天.cmo.png" to byteArrayOf(2))
        val converter = KmeerConverter()
        val invalidCmo = assertFailsWith<KmeerFormatException> {
            converter.convertImport(target, temporary.resolve("out"))
        }
        assertEquals(KmeerImportStage.CMO, invalidCmo.stage)
        assertEquals(2, invalidCmo.entryOrdinal)

        val bytes = Files.readAllBytes(target)
        val centralRecord = listOf<Byte>(0x50, 0x4b, 0x01, 0x02)
        val second = (0 until bytes.size - 46).filter { offset ->
            bytes.slice(offset until offset + 4) == centralRecord
        }[1]
        bytes[second + 46] = 0xff.toByte()
        Files.write(target, bytes)
        val invalidName = assertFailsWith<KmeerFormatException> {
            converter.convertImport(target, temporary.resolve("out"))
        }
        assertEquals(KmeerImportStage.DIRECTORY, invalidName.stage)
        assertEquals(2, invalidName.entryOrdinal)
        assertContains(invalidName.message.orEmpty(), "文件名编码错误")
        assertContains(invalidName.message.orEmpty(), "第 2 条")

        clearEfs(target)
        val noEfs = assertFailsWith<KmeerFormatException> { converter.convertImport(target, temporary.resolve("out")) }
        assertEquals(2, noEfs.entryOrdinal)
        assertContains(noEfs.message.orEmpty(), "无法按 UTF-8 或 GB18030 解码")
    }

    @Test
    fun importsNamedMediaFromInsideSameBundle() {
        val archive = archive(
            "主题/style.cmo.png" to withIconReference("图标.png"),
            "主题/素材/图标.png" to samplePng(),
            "无关/图标.png" to samplePng(true),
        )
        val output = temporary.resolve("theme")
        val report = KmeerConverter().convertArchive(archive, output).values.single()
        val icon = report.entries.single { it.id == "home_top_ico_logo" }
        assertEquals("setting", icon.source)
        assertEquals(ConversionStatus.MAPPED, icon.status)
        assertContains(icon.reason, "主题/素材/图标.png")
        assertEquals(1, Files.list(output.resolve("assets")).use { it.count().toInt() })
    }

    @Test
    fun skipsAmbiguousBasenameInsteadOfGuessing() {
        val archive = archive(
            "style.cmo.png" to withIconReference("图标.png"),
            "a/图标.png" to samplePng(),
            "b/图标.png" to samplePng(true),
        )
        val output = temporary.resolve("theme")
        val report = KmeerConverter().convertArchive(archive, output).values.single()
        assertEquals(ConversionStatus.UNMAPPED, report.entries.single { it.id == "home_top_ico_logo" }.status)
        assertTrue(Files.notExists(output.resolve("assets")))
    }

    @Test
    fun doesNotResolveParentPaths() {
        val archive = archive(
            "主题/style.cmo.png" to withIconReference("../图标.png"),
            "图标.png" to samplePng(),
            "../图标.png" to samplePng(),
        )
        KmeerThemeArchive.open(archive).use {
            val theme = it.read(it.members.single())
            assertTrue(theme.looseMedia.isEmpty())
        }
    }

    @Test
    fun readsAnExplicitRelativeMemberPath() {
        val archive = archive(
            "主题/style.cmo.png" to withIconReference("素材/图标.png"),
            "主题/素材/图标.png" to samplePng(),
        )
        KmeerThemeArchive.open(archive).use {
            val media = assertNotNull(it.read(it.members.single()).looseMedia["home_top_ico_logo"])
            assertEquals("主题/素材/图标.png", media.member)
        }
    }

    @Test
    fun multipleVariantsCannotBeWrittenToOneVtheme() {
        val cmo = withIconReference("图标.png")
        val archive = archive("a.cmo.png" to cmo, "b.cmo.png" to cmo)
        val output = temporary.resolve("theme.kxtheme")
        assertContains(assertFailsWith<KmeerFormatException> {
            KmeerConverter().convertArchive(archive, output)
        }.message.orEmpty(), "multiple")
        assertTrue(Files.notExists(output))
    }

    private fun assertLooseName(path: Path, name: String) {
        KmeerThemeArchive.open(path).use { zip ->
            assertEquals(name, zip.read(zip.members.single()).looseMedia.getValue("home_top_ico_logo").member)
        }
    }

    private fun assertManifest(cmo: Path, name: String, author: String?): ConversionReport {
        val output = temporary.resolve("converted")
        val report = KmeerConverter().convert(cmo, output)
        val theme = LoadedTheme.load(output)
        theme.source.use {
            assertEquals(name, theme.manifest.name())
            assertEquals(author, theme.manifest.author?.name)
            assertTrue('\uFFFD' !in it.read("manifest.json").decodeToString())
        }
        return report
    }

    private fun clearEfs(path: Path) {
        val bytes = Files.readAllBytes(path)
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val end = bytes.size - 22
        assertEquals(0x06054b50, data.getInt(end)) // These fixtures have no archive-level comment.
        var entry = data.getInt(end + 16)
        repeat(data.getShort(end + 10).toInt()) {
            assertEquals(0x02014b50, data.getInt(entry))
            val local = data.getInt(entry + 42)
            for (flagAt in listOf(entry + 8, local + 6)) {
                data.putShort(flagAt, (data.getShort(flagAt).toInt() and 0x800.inv()).toShort())
            }
            entry += 46 + data.getShort(entry + 28) + data.getShort(entry + 30) + data.getShort(entry + 32)
        }
        Files.write(path, bytes)
    }

    private fun unicodePath(original: String, name: String, validCrc: Boolean = true): ByteArray {
        val utf8 = name.toByteArray()
        val crc = CRC32().apply { update(original.toByteArray()) }.value.toInt()
        return ByteBuffer.allocate(9 + utf8.size).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0x7075).putShort((5 + utf8.size).toShort())
            .put(1).putInt(if (validCrc) crc else crc xor 1).put(utf8).array()
    }

    private fun archive(
        vararg files: Pair<String, ByteArray>, comment: String? = null, charset: Charset = Charsets.UTF_8,
        extras: Map<String, ByteArray> = emptyMap(),
    ): Path =
        temporary.resolve("distribution.zip").also { target ->
            ZipOutputStream(Files.newOutputStream(target), charset).use { zip ->
                for ((name, bytes) in files) {
                    zip.putNextEntry(ZipEntry(name).apply {
                        if (name == files.first().first) this.comment = comment
                        extras[name]?.let { extra = it }
                    })
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }

    private fun withIconReference(filename: String, styleInfo: String? = null): ByteArray {
        val fixture = RealmFixture()
        val metadata = fixture.table(listOf("version"), longArrayOf(0), longArrayOf(0), longArrayOf(0),
            fixture.refs(3, fixture.numbers(1)))
        val ids = listOfNotNull("home_top_ico_logo", "style_info".takeIf { styleInfo != null })
        val values = listOfNotNull(filename, styleInfo)
        val strings = fixture.table(listOf("id", "content"), longArrayOf(2, 2), longArrayOf(16, 16),
            longArrayOf(0, 1), fixture.refs((ids.size * 2 + 1).toLong(),
                fixture.strings(*ids.toTypedArray()), fixture.strings(*values.toTypedArray())))
        val images = fixture.table(listOf("id"), longArrayOf(2), longArrayOf(16), longArrayOf(0), fixture.refs(1L))
        val nameArray = fixture.strings("metadata", "class_AobaString", "class_AobaImage")
        val tableArray = fixture.refs(metadata, strings, images)
        val root = fixture.refs(nameArray, tableArray, ((fixture.offset + 32L) shl 1) or 1)
        return container(encrypted = encryptPages(listOf(fixture.finish(root).copyOf(4096))))
    }
}
