package io.github.kazewwk.kmeext.kmeer

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith

class KmeerDiySafetyTest {
    @TempDir lateinit var temporary: Path

    @Test
    fun rejectsAParentPathBeforeExtractingAnything() {
        val project = project { zip -> zip.entry("../outside.png", samplePng()) }
        val output = temporary.resolve("stage")
        assertContains(assertFailsWith<KmeerFormatException> { KmeerDiyProject.read(project, output) }
            .message.orEmpty(), "无效路径")
        assertFalse(Files.exists(output))
        assertFalse(Files.exists(temporary.resolve("outside.png")))
    }

    @Test
    fun rejectsArchiveWhoseActualDeclaredOutputExceedsTotalBudget() {
        val project = project { zip ->
            zip.setLevel(Deflater.BEST_SPEED)
            val block = ByteArray(64 * 1024)
            repeat(5) { index ->
                zip.putNextEntry(ZipEntry("资源/asset-$index.bin"))
                repeat(52 * MIB / block.size) { zip.write(block) }
                zip.closeEntry()
            }
        }
        val output = temporary.resolve("stage")
        assertContains(assertFailsWith<KmeerFormatException> { KmeerDiyProject.read(project, output) }
            .message.orEmpty(), "解压总量")
        assertFalse(Files.exists(output))
    }

    @Test
    fun rejectsCentralDirectoryOffsetMeasuredAgainstTheWholeContainer() {
        val project = project {}
        val bytes = Files.readAllBytes(project)
        val trailer = bytes.size - 22
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val cdOffset = data.getInt(trailer + 16)
        // Forge a full-file offset where the ZIP can only use a slice-relative offset.
        data.putInt(trailer + 16, cdOffset + samplePng().size)
        Files.write(project, bytes)
        val output = temporary.resolve("stage")
        val failure = assertFailsWith<KmeerFormatException> { KmeerDiyProject.read(project, output) }
        assertContains(failure.message.orEmpty(), "中央目录")
        assertFalse(Files.exists(output))
    }

    private fun project(extra: (ZipOutputStream) -> Unit): Path {
        val file = temporary.resolve("safety.cmoera.png")
        val png = samplePng()
        Files.newOutputStream(file).use { output ->
            output.write(png)
            ZipOutputStream(output).use { zip ->
                zip.entry("主题信息.ini", "主题名称=夹具\n宿主模块=flower".toByteArray())
                zip.entry("索引.ini", byteArrayOf())
                zip.entry("封面.png", png)
                extra(zip)
            }
        }
        return file
    }

    private fun ZipOutputStream.entry(name: String, data: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(data)
        closeEntry()
    }
}
