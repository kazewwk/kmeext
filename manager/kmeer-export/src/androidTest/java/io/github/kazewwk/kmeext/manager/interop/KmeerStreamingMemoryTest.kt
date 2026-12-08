package io.github.kazewwk.kmeext.manager.interop

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.KmeextManagerProvider
import io.github.kazewwk.kmeext.manager.api.KmeerExportCheck
import io.github.kazewwk.kmeext.theme.ThemeExporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

class KmeerStreamingMemoryTest {
    @Test
    fun exportsAndImportsTwoSixtyMiBVideosOnTheSameHeap() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val workspace = Files.createTempDirectory(context.cacheDir.toPath(), "p12-memory-").toFile()
        try {
            val source = File(workspace, "source").apply { mkdirs() }
            val assets = File(source, "assets").apply { mkdirs() }
            val clip = instrumentation.context.assets.open("interop-small.mp4").use { it.readBytes() }
            // The two files remain valid MP4 containers. A free box supplies the extra bytes.
            listOf("home", "chat").forEachIndexed { index, name ->
                RandomAccessFile(File(assets, "$name.mp4"), "rw").use { file ->
                    val size = 60 * 1024 * 1024
                    file.write(clip)
                    file.writeInt(size - clip.size)
                    file.write("free".toByteArray(Charsets.US_ASCII))
                    file.write(index)
                    file.setLength(size.toLong())
                }
            }
            val id = "kmeer.sub.p12-memory"
            File(source, "manifest.json").writeText("""
                {"format":1,"id":"$id","name":"P12 内存 验收","author":{"name":"合成夹具"},"version":"1.0.0",
                 "kind":"sub","targets":["qq"],"extends":{"id":"kmeer.compat.hana","version":"*"}}
            """.trimIndent())
            File(source, "theme.json").writeText("""
                {"surfaces":{"main":{"background":{"type":"video","src":"assets/home.mp4"}},
                             "chat":{"background":{"type":"video","src":"assets/chat.mp4"}}}}
            """.trimIndent())
            val packageFile = File(workspace, "source.kxtheme")
            ThemeExporter.pack(source.toPath(), packageFile.toPath())
            val manager = KmeextManagerProvider.get(context)
            val installed = manager.themes.import(Uri.fromFile(packageFile))
            assertTrue(installed.toString(), installed is ImportResult.Success)
            manager.scheme.useTheme(id).getOrThrow()

            val exporter = DefaultKmeerExporter(context, manager)
            val scheme = manager.scheme.active.value
            val checks = measured("CMO preflight") { exporter.check(scheme) }
            assertTrue(checks.toString(), checks.none { it.status == KmeerExportCheck.Status.FAILED })
            val output = File(workspace, "large.cmo.png")
            measured("CMO export") {
                exporter.export(scheme, Uri.fromFile(output)) {}.getOrThrow()
            }
            // Start a normal manager import from the emitted CMO and resolve the installed media.
            val imported = measured("CMO import") { manager.themes.import(Uri.fromFile(output)) }
            assertTrue(imported.toString(), imported is ImportResult.Success)
            val final = imported as ImportResult.Success
            assertTrue(final.conversion.toString(), final.conversion?.entries.orEmpty().count {
                it.id in setOf("home_anim_bg", "chat_anim_bg") && it.category.name == "MAPPED"
            } >= 2)
        } finally {
            workspace.deleteRecursively()
        }
    }

    private suspend fun <T> measured(label: String, run: suspend () -> T): T {
        val runtime = Runtime.getRuntime()
        runtime.gc()
        val mib = 1024L * 1024
        fun javaBytes() = runtime.totalMemory() - runtime.freeMemory()
        fun rssBytes() = File("/proc/self/status").useLines { lines ->
            lines.first { it.startsWith("VmRSS:") }.substringAfter(':').trim().substringBefore(' ').toLong() * 1024
        }
        val running = AtomicBoolean(true)
        var javaPeak = javaBytes()
        var rssPeak = rssBytes()
        val sampler = Thread {
            while (running.get()) {
                javaPeak = maxOf(javaPeak, javaBytes())
                rssPeak = maxOf(rssPeak, rssBytes())
                Thread.sleep(20)
            }
        }.apply { start() }
        return try {
            run()
        } finally {
            running.set(false)
            sampler.join()
            println("P12 $label peak: java=${maxOf(javaPeak, javaBytes()) / mib} MiB rss=${maxOf(rssPeak, rssBytes()) / mib} MiB heapLimit=${runtime.maxMemory() / mib} MiB")
        }
    }
}
