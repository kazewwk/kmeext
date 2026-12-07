package io.github.kazewwk.kmeext.kmeer

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertContains
import kotlin.test.assertEquals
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

    private fun archive(
        vararg files: Pair<String, ByteArray>, comment: String? = null, charset: Charset = Charsets.UTF_8,
    ): Path =
        temporary.resolve("distribution.zip").also { target ->
            ZipOutputStream(Files.newOutputStream(target), charset).use { zip ->
                for ((name, bytes) in files) {
                    zip.putNextEntry(ZipEntry(name).apply { if (name == files.first().first) this.comment = comment })
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }

    private fun withIconReference(filename: String): ByteArray {
        val fixture = RealmFixture()
        val metadata = fixture.table(listOf("version"), longArrayOf(0), longArrayOf(0), longArrayOf(0),
            fixture.refs(3, fixture.numbers(1)))
        val strings = fixture.table(listOf("id", "content"), longArrayOf(2, 2), longArrayOf(16, 16),
            longArrayOf(0, 1), fixture.refs(3, fixture.strings("home_top_ico_logo"), fixture.strings(filename)))
        val images = fixture.table(listOf("id"), longArrayOf(2), longArrayOf(16), longArrayOf(0), fixture.refs(1L))
        val nameArray = fixture.strings("metadata", "class_AobaString", "class_AobaImage")
        val tableArray = fixture.refs(metadata, strings, images)
        val root = fixture.refs(nameArray, tableArray, ((fixture.offset + 32L) shl 1) or 1)
        return container(encrypted = encryptPages(listOf(fixture.finish(root).copyOf(4096))))
    }
}
