package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KmeerExportMetadataTest {
    @TempDir lateinit var temporary: Path
    @ParameterizedTest
    @CsvSource("usagi,rabbit", "hana,flower", "amai,sweet", "ocha,tea", "scarlet,flan", "breeze,ccon", "rrine,ling")
    fun exportsOnlyKmeerHostNamesForGlobalAndSections(alias: String, expected: String) {
        val info = KmeerThemeInfo("测试", hostModule = alias,
            hostOverrides = mapOf("main" to alias, "chat" to alias, "drawer" to alias))
        val original = info.encode()
        val theme = KmeerTheme(4, info, emptyMap(), emptyMap(), infoIni = original)
        val encoded = KmeerThemeInfo.parse(theme.exportInfoIni().decodeToString())
        assertEquals(expected, encoded.hostModule)
        assertEquals(setOf(expected), encoded.hostOverrides.values.toSet())
        assertEquals(3, encoded.hostOverrides.size)
        assertContentEquals(original, theme.infoIni)
    }

    @Test
    fun repairsMissingUnknownAndDamagedHostsUsingThemeParents() {
        val original = "主题名称=试验\n主页宿主=坏模块\n聊天宿主=amai\n侧栏宿主=坏模块\n资源简介=文字".toByteArray() +
            byteArrayOf(0xff.toByte())
        val mapping = mapped(original, """{"main":"kmeer.compat.hana"}""")
        val exported = KmeerThemeInfo.parse(mapping.theme.exportInfoIni().decodeToString())
        assertEquals("flan", exported.hostModule)
        assertEquals(mapOf("main" to "flower", "chat" to "sweet"), exported.hostOverrides)
        assertTrue(mapping.hostRepairs.any { "损坏编码" in it })
        assertTrue(mapping.hostRepairs.any { "宿主模块缺失" in it })
        assertTrue(mapping.hostRepairs.any { "侧栏宿主无法识别" in it })
        assertContentEquals(original, mapping.theme.infoIni)
        assertFalse('�' in mapping.theme.exportInfoIni().decodeToString())
    }

    @Test
    fun replacesUnknownGlobalHostUsingThemeParent() {
        val mapping = mapped("主题名称=试验\n宿主模块=未知\n".toByteArray())
        assertEquals("flan", KmeerThemeInfo.parse(mapping.theme.exportInfoIni().decodeToString()).hostModule)
        assertTrue(mapping.hostRepairs.any { "未知宿主模块" in it })
    }

    @Test
    fun retainsValidIniAndReportsFormattingRepairForDuplicateFields() {
        val valid = "主题名称=试验\r\n宿主模块=flan\r\n主页宿主=flower\r\n"
        val mapping = mapped(valid.toByteArray())
        assertTrue(mapping.hostRepairs.isEmpty())
        assertEquals(valid, mapping.theme.exportInfoIni().decodeToString())
        val duplicate = mapped(("宿主模块=坏模块\n" + valid).toByteArray())
        assertTrue(duplicate.hostRepairs.any { "原始宿主字段格式已规范" in it })
        val exported = duplicate.theme.exportInfoIni().decodeToString()
        assertEquals(1, exported.lineSequence().count { it.startsWith("宿主模块=") })
        assertFalse("坏模块" in exported)
    }

    private fun mapped(ini: ByteArray, parents: String? = null): KmeerExportMapping {
        val source = MemoryThemeSource(buildMap {
            put("manifest.json", """
                {"format":1,"id":"kmeer.sub.p1","name":"试验","version":"1.0.0","kind":"sub","targets":["qq"],
                 "extends":{"id":"kmeer.compat.scarlet","version":"*"}}
            """.trimIndent().toByteArray())
            put("theme.json", "{}".toByteArray())
            put(KMEER_SOURCE_INFO, ini)
            parents?.let { put(ThemeResolver.SECTION_PARENTS, it.toByteArray()) }
        })
        return source.use { KmeerExportMapping.from(LoadedTheme.load(it), temporary) }
    }
}
