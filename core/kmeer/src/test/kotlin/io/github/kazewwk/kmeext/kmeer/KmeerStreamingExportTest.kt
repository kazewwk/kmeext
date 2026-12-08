package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KmeerStreamingExportTest {
    @TempDir lateinit var temporary: Path

    @Test
    fun knownOversizeIsRejectedBeforeOpeningAnyAsset() {
        val source = source(65L * MIB) { error("oversize asset must never be opened") }
        val problem = assertFailsWith<KmeerFormatException> {
            KmeerExportMapping.from(LoadedTheme.load(source), temporary.resolve("staged"))
        }
        assertContains(problem.message.orEmpty(), "64 MiB")
        assertContains(problem.message.orEmpty(), "160 MiB")
        assertFalse(Files.exists(temporary.resolve("staged")))
    }

    @Test
    fun mapsVideoFromAStreamAndOwnsOnlyAFileReference() {
        val mp4 = byteArrayOf(0, 0, 0, 16, 102, 116, 121, 112, 105, 115, 111, 109) + ByteArray(32)
        var streamed = 0
        val source = source(mp4.size.toLong()) { output -> output.write(mp4); streamed++ }
        val mapped = KmeerExportMapping.from(LoadedTheme.load(source), temporary)
        val resource = mapped.theme.resources.getValue("chat_anim_bg")
        assertEquals(mp4.size.toLong(), resource.sizes.getValue(KmeerDensity.QHD))
        assertEquals(1, streamed)
        assertTrue(Files.isRegularFile(resource.assets.getValue(KmeerDensity.QHD).filePath))
    }

    private fun source(size: Long, copy: (OutputStream) -> Unit): ThemeSource {
        val base = MemoryThemeSource(mapOf(
            "manifest.json" to """{"format":1,"id":"test.stream","name":"测试","version":"1.0.0","kind":"base","targets":["qq"]}""".toByteArray(),
            "theme.json" to """{"surfaces":{"chat":{"background":{"type":"video","src":"assets/clip.mp4"}}}}""".toByteArray(),
            "assets/clip.mp4" to byteArrayOf(),
        ))
        return object : ThemeSource by base {
            override fun size(path: String): Long? = if (path == "assets/clip.mp4") size else base.size(path)
            override fun read(path: String): ByteArray {
                check(path != "assets/clip.mp4")
                return base.read(path)
            }
            override fun copyTo(path: String, output: OutputStream): Long {
                check(path == "assets/clip.mp4")
                copy(output)
                return size
            }
        }
    }
}
