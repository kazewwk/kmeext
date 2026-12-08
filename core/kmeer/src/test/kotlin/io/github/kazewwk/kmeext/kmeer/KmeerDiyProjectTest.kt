package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.LoadedTheme
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KmeerDiyProjectTest {
    @TempDir
    lateinit var temporary: Path

    @Test
    fun readsKmeerRootAndDensityDirectoriesWithGb18030FilenamesAndIni() {
        val png = samplePng()
        val cover = samplePng(true)
        val project = fixture(Charset.forName("GB18030"), png, mapOf(
            "主题信息.ini" to "主题名称=雾雨魔理沙\r\n作者=林间𠀀\r\n宿主模块=flan\r\n资源简介=第一行<换行>第二行",
            "索引.ini" to "home_top_ico_logo=兰花图标.png\r\nchat_edit_hint_text=请发消息=继续",
            "封面.png" to cover,
            "资源/兰花图标.png" to cover,
            "资源/hd/兰花图标.png" to png,
            "资源/2k/兰花图标.png" to cover,
        ))
        val theme = KmeerDiyProject.read(project, Files.createTempDirectory(temporary, "unpacked-"))
        assertEquals(KmeerThemeInfo("雾雨魔理沙", "林间𠀀", "flan", description = "第一行\n第二行"), theme.info)
        assertContentEquals(png, theme.preview)
        assertContentEquals(cover, theme.cover)
        assertEquals(mapOf("chat_edit_hint_text" to "请发消息=继续"), theme.settings)
        val icon = theme.resources.getValue("home_top_ico_logo")
        assertEquals(setOf(KmeerDensity.HD, KmeerDensity.QHD), icon.variants.keys)
        assertContentEquals(png, icon.variants[KmeerDensity.HD])
        assertContentEquals(cover, icon.variants[KmeerDensity.QHD])
    }

    @Test
    fun diyToKmeextAndBackPreservesEditableSource() {
        val png = samplePng()
        val cover = samplePng(true)
        val original = KmeerTheme(4, KmeerThemeInfo("花翼方案", "作者", "flower", description = "中文说明\n第二行"),
            mapOf("home_top_ico_logo" to KmeerResource(mapOf(KmeerDensity.FHD to png))),
            mapOf("home_item_topico_text" to "置顶"), cover, preview = png)
        val project = temporary.resolve("工程.cmoera.png")
        Files.newOutputStream(project).use { KmeerDiyProject.write(original, it) }
        val installed = temporary.resolve("installed.kxtheme")
        KmeerConverter().convert(KmeerDiyProject.read(project, Files.createTempDirectory(temporary, "unpacked-")), installed)
        val pkg = LoadedTheme.load(installed)
        val plan = pkg.source.use { KmeerExportMapping.from(pkg, temporary.resolve("stage")) }
        Files.newOutputStream(project).use { KmeerDiyProject.write(plan.theme, it) }

        val next = KmeerDiyProject.read(project, Files.createTempDirectory(temporary, "unpacked-"))
        assertEquals(original.info, next.info)
        assertEquals(original.settings, next.settings)
        assertContentEquals(original.exportInfoIni(), next.exportInfoIni())
        assertContentEquals(png, next.preview)
        assertContentEquals(cover, next.cover)
        assertEquals(original.resources.keys, plan.checklist.resourceIds)
        assertContentEquals(png, next.resources.getValue("home_top_ico_logo").variants.getValue(KmeerDensity.FHD))
    }

    @Test
    fun utf8WinsAndDamagedBomTextUsesUtf8Replacement() {
        val text = "主题名称=初音未来\n作者=暝决\n"
        assertEquals(DecodedKmeerText(text, false), text.toByteArray().kmeerText())
        assertEquals(DecodedKmeerText(text, false), ("\uFEFF" + text).toByteArray().kmeerText())
        assertEquals(DecodedKmeerText(text, false), text.toByteArray(Charset.forName("GB18030")).kmeerText())
        assertEquals(DecodedKmeerText("©", false), byteArrayOf(0xc2.toByte(), 0xa9.toByte()).kmeerText())
        assertTrue(byteArrayOf(0x81.toByte()).kmeerText().damaged)
        val bom = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())
        val gbk = "你好".toByteArray(Charset.forName("GBK"))
        val recovered = (bom + gbk).kmeerText()
        assertTrue(recovered.damaged)
        assertEquals(gbk.decodeToString(), recovered.text)
    }

    @Test
    fun damagedDiyMetadataAndIndexKeepValidResourcesAndText() {
        val png = samplePng()
        val invalid = byteArrayOf(0xff.toByte())
        val project = fixture(Charsets.UTF_8, png, mapOf(
            "主题信息.ini" to ("主题名称=青".toByteArray() + invalid + "岚\n作者=林风\n资源简介=第一".toByteArray() +
                invalid + "行".toByteArray()),
            "索引.ini" to ("home_top_ico_logo=兰花图标.png\nchat_edit_hint_text=请".toByteArray() + invalid +
                "发消息\n坏".toByteArray() + invalid + "键=丢弃".toByteArray()),
            "封面.png" to png,
            "资源/兰花图标.png" to png,
        ))
        val theme = KmeerDiyProject.read(project, Files.createTempDirectory(temporary, "unpacked-"))
        assertEquals(KmeerThemeInfo("青岚", "林风", description = "第一行"), theme.info)
        assertContentEquals(png, theme.resources.getValue("home_top_ico_logo").variants.getValue(KmeerDensity.QHD))
        assertEquals(mapOf("chat_edit_hint_text" to "请发消息"), theme.settings)
        val output = temporary.resolve("repaired")
        val report = KmeerConverter().convert(theme, output)
        assertTrue(DAMAGED_THEME_INFO in report.notices)
        assertTrue(report.notices.any { "索引.ini 含无效编码" in it })
        assertFalse('\uFFFD' in Files.readString(output.resolve("manifest.json")))
    }

    @Test
    fun rejectsIniAndTotalBudgetBeforeCreatingStagedFiles() {
        val png = samplePng()
        val files = linkedMapOf<String, Any>(
            "主题信息.ini" to "主题名称=试验",
            "索引.ini" to "",
            "封面.png" to png,
        )
        repeat(4) { files["资源/unused-$it.bin"] = byteArrayOf(0) }
        val output = temporary.resolve("unpacked")
        val badIni = fixture(Charsets.UTF_8, png, files)
        updateDeclaredSizes(badIni, png.size, mapOf(1 to MIB + 1))
        assertContains(assertFailsWith<KmeerFormatException> { KmeerDiyProject.read(badIni, output) }
            .message.orEmpty(), "配置")
        assertTrue(Files.notExists(output))

        val excess = fixture(Charsets.UTF_8, png, files)
        updateDeclaredSizes(excess, png.size, (4..7).associateWith { MAX_ASSET })
        assertContains(assertFailsWith<KmeerFormatException> { KmeerDiyProject.read(excess, output) }
            .message.orEmpty(), "解压总量")
        assertTrue(Files.notExists(output))
    }

    @Test
    fun rejectsOversizeImageDimensionsWithoutDecodingPixels() {
        val png = samplePng()
        val oversizedHeader = ByteBuffer.wrap(png.copyOfRange(16, 29))
            .putInt(0, 8192).putInt(4, 8192).array()
        val oversized = png.copyOf(8) + chunk("IHDR", oversizedHeader) + png.copyOfRange(33, png.size)
        val project = fixture(Charsets.UTF_8, png, mapOf(
            "主题信息.ini" to "主题名称=试验",
            "索引.ini" to "home_main_bg_1=big.png",
            "封面.png" to png,
            "资源/big.png" to oversized,
        ))
        assertContains(assertFailsWith<KmeerFormatException> {
            KmeerDiyProject.read(project, temporary.resolve("unpacked"))
        }.message.orEmpty(), "像素上限")
    }

    @Test
    fun exportsNativeSlotsAndListsUnsupportedEffects() {
        val folder = Files.createDirectory(temporary.resolve("native"))
        Files.writeString(folder.resolve("manifest.json"), """
            {"format":1,"id":"user.native","name":"原生样式","version":"1.0.0","kind":"base","targets":["qq"]}
        """.trimIndent())
        Files.writeString(folder.resolve("theme.json"), """
            {
                "apps": {
                    "qq": {
                        "surfaces": {"chat":{"background":{"type":"image","src":"assets/chat.png","scale":"stretch"}}},
                        "components": {
                            "bubble": {"self":{"image":{"hd":"assets/chat.png","qhd":"assets/chat.png"},
                                "textColor":{"normal":"#FF112233","pressed":"#FF445566"}}},
                            "inputField":{"hintText":"发条消息"}
                        },
                        "effects": {"touch":{"ripple":{"radius":12}}},
                        "dark":{"effects":{"touch":{"ripple":{"radius":8}}}}
                    }
                }
            }
        """.trimIndent())
        val png = samplePng()
        Files.write(Files.createDirectory(folder.resolve("assets")).resolve("chat.png"), png)
        val loaded = LoadedTheme.load(folder)
        val mapped = loaded.source.use { KmeerExportMapping.from(loaded, temporary.resolve("stage-native")) }
        assertEquals(setOf("bubble_my", "chat_main_bg_1"), mapped.checklist.resourceIds)
        assertContentEquals(png, mapped.theme.resources.getValue("bubble_my").variants.getValue(KmeerDensity.HD))
        assertEquals("#FF112233", mapped.theme.settings.getValue("bubble_text_color_my"))
        assertEquals("发条消息", mapped.theme.settings.getValue("chat_edit_hint_text"))
        assertEquals("3", mapped.theme.settings.getValue("chat_main_bg_1.mode"))
        val paths = mapped.checklist.omissions.map { it.path }.toSet()
        assertEquals(setOf("components.bubble.self.textColor.pressed", "effects.touch.ripple.radius", "dark"), paths)
    }

    private fun updateDeclaredSizes(project: Path, pngLength: Int, sizes: Map<Int, Int>) {
        val bytes = Files.readAllBytes(project)
        val zip = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val end = bytes.size - 22
        var entry = pngLength + zip.getInt(end + 16)
        repeat(zip.getShort(end + 10).toInt()) { index ->
            sizes[index + 1]?.let { zip.putInt(entry + 24, it) }
            entry += 46 + zip.getShort(entry + 28) + zip.getShort(entry + 30) + zip.getShort(entry + 32)
        }
        Files.write(project, bytes)
    }

    private fun fixture(charset: Charset, png: ByteArray, entries: Map<String, Any>): Path {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip, charset).use { file ->
            for ((name, data) in entries) {
                file.putNextEntry(ZipEntry(name))
                file.write(if (data is String) data.toByteArray(charset) else data as ByteArray)
                file.closeEntry()
            }
        }
        return Files.write(temporary.resolve("fixture.cmoera.png"), png + zip.toByteArray())
    }
}
