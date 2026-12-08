package io.github.kazewwk.kmeext.manager.interop

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kazewwk.kmeext.manager.api.KmeextManagerProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class KmeerDiySafetyTest {
    @Test
    fun malformedSecondImageKeepsExistingStudioAssetsAndRetryDoesNotDuplicateThem() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = KmeextManagerProvider.get(context)
        val importer = DefaultKmeerDiyImporter(context, manager)
        val workspace = Files.createTempDirectory(context.cacheDir.toPath(), "p12-diy-safety-").toFile()
        try {
            val png = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888).let { image ->
                try {
                    image.eraseColor(0xff284044.toInt())
                    ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                } finally {
                    image.recycle()
                }
            }
            val huge = png.copyOf().also { bytes ->
                val data = ByteBuffer.wrap(bytes).putInt(16, 8192).putInt(20, 8192)
                val crc = CRC32().apply { update(bytes, 12, 17) }
                data.putInt(29, crc.value.toInt())
            }
            fun project(name: String, invalid: Boolean): File = File(workspace, "$name.cmoera.png").apply {
                outputStream().use { output ->
                    output.write(png)
                    ZipOutputStream(output).use { zip ->
                        val index = "home_top_ico_logo=logo.png" +
                            if (invalid) "\nchat_main_bg_1=large.png" else ""
                        val entries = buildMap {
                            put("主题信息.ini", "主题名称=$name\n宿主模块=flower".toByteArray())
                            put("索引.ini", index.toByteArray())
                            put("封面.png", png)
                            put("资源/logo.png", png)
                            if (invalid) put("资源/large.png", huge)
                        }
                        for ((path, data) in entries) {
                            zip.putNextEntry(ZipEntry(path))
                            zip.write(data)
                            zip.closeEntry()
                        }
                    }
                }
            }
            fun assets() = File(context.filesDir, "manager/user-assets").listFiles().orEmpty()
                .associate { it.name to it.length() }
            fun staged() = context.cacheDir.list().orEmpty().filter { it.startsWith("kmeer-diy-") }
            val before = staged()
            val valid = Uri.fromFile(project("安全验证", false))
            val failed = Uri.fromFile(project("坏图片", true))
            val first = importer.importForStudio(valid).getOrThrow()
            val installed = assets()
            assertTrue(installed.isNotEmpty())
            val error = importer.importForStudio(failed).exceptionOrNull()
            assertTrue(error?.message.orEmpty(), error?.message.orEmpty().contains("像素"))
            assertEquals(installed, assets())
            assertEquals(before, staged())
            assertEquals(first.overrides, importer.importForStudio(valid).getOrThrow().overrides)
            assertEquals(installed, assets())
        } finally {
            workspace.deleteRecursively()
        }
    }
}
