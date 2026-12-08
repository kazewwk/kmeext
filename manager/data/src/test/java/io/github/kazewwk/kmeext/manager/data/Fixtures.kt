package io.github.kazewwk.kmeext.manager.data

import android.app.Application
import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.theme.ThemeExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal const val THEME_ID = "test.prism"
internal const val CHILD_ID = "test.child"
internal val primary = """{"tokens":{"color":{"primary":"#123456"}}}"""
internal val pngBytes = java.util.Base64.getDecoder().decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jT0YAAAAASUVORK5CYII=",
)
internal val mp4Header = byteArrayOf(0, 0, 0, 16, 102, 116, 121, 112, 105, 115, 111, 109, 0, 0, 0, 1)

internal fun json(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

internal class FakeFramework(
    override val apiVersion: Int = 102,
    private val supportsRemote: Boolean = true,
) : FrameworkService {
    override val name = "Test Vector"
    override val version = "1.0"
    val scopes = linkedSetOf<String>()
    var propertyReads = 0
    var scopeRequests = 0
    var failCommit = false
    var failAfterLocalPreferenceUpdate = false
    var failWrite = false
    var beforeListFiles: (() -> Unit)? = null
    val events = mutableListOf<String>()
    val files = linkedMapOf<String, ByteArray>()
    val prefs = linkedMapOf<String, Any?>()

    override fun scope() = scopes.toSet()
    override fun supportsRemote() = supportsRemote.also { propertyReads++ }
    override suspend fun requestScope(packageName: String): Result<Unit> {
        scopeRequests++
        scopes.add(packageName)
        return Result.success(Unit)
    }
    override fun preferences(): Map<String, Any?> = prefs.toMap()
    override fun commit(values: Map<String, Any?>) {
        events += "commit:${values.keys.joinToString(",")}"
        if (failCommit && !failAfterLocalPreferenceUpdate) error("commit failed")
        for ((key, value) in values) {
            if (value == null) prefs.remove(key) else prefs[key] = value
        }
        if (failCommit) error("commit failed")
    }
    override fun listFiles(): List<String> {
        beforeListFiles?.invoke()
        return files.keys.toList()
    }
    override fun writeFile(name: String, from: File) {
        events += "write:$name"
        if (failWrite) error("write failed")
        files[name] = from.readBytes()
    }
    override fun deleteFile(name: String) {
        events += "delete:$name"
        files.remove(name)
    }
}

abstract class ManagerTest {
    @get:Rule val temp = TemporaryFolder()
    internal val context: Application get() = RuntimeEnvironment.getApplication()

    internal fun fixture(worker: CoroutineScope, legacy: Boolean = true): Fixture =
        Fixture(temp.newFolder(), context, worker, legacy)

    internal fun archive(
        id: String = THEME_ID,
        version: String = "1.0.0",
        parent: String? = null,
        parentVersion: String = "^1.0",
        kind: String = if (parent == null) "base" else "sub",
        theme: String = primary,
        targets: String = """["qq","wechat"]""",
        extra: String = "",
        assets: Map<String, ByteArray> = emptyMap(),
    ): Uri {
        val directory = temp.newFolder()
        val extends = parent?.let { ""","extends":{"id":"$it","version":"$parentVersion"}""" }.orEmpty()
        File(directory, "manifest.json").writeText(
            """{"format":1,"id":"$id","name":"$id","author":{"name":"Author","url":"https://example.org"},"version":"$version","kind":"$kind","targets":$targets$extends$extra}""",
        )
        File(directory, "theme.json").writeText(theme)
        for ((path, bytes) in assets) {
            File(directory, path).apply {
                parentFile!!.mkdirs()
                writeBytes(bytes)
            }
        }
        val archive = temp.newFile("$id-$version-${directory.name}.kxtheme")
        ThemeExporter.pack(directory.toPath(), archive.toPath())
        return Uri.fromFile(archive)
    }

    internal fun rawArchive(vararg entries: Pair<String, String>): Uri {
        val file = temp.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, value) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        return Uri.fromFile(file)
    }

    internal fun input(name: String, data: ByteArray): Uri = Uri.fromFile(temp.newFile(name).apply { writeBytes(data) })

    internal class Fixture(
        val root: File, context: Application, worker: CoroutineScope, legacy: Boolean,
    ) {
        val storage = ManagerStorage(root, legacy)
        val service = FakeFramework()
        val framework = DefaultFrameworkRepository(worker, bind = false)
        val userAssets = UserAssets(context, root)
        val library = DefaultThemeLibrary(context, File(root, "themes"), userAssets)
        val scheme = DefaultSchemeRepository(context, root, library, userAssets, storage.delivery, worker,
            worker.coroutineContext[ContinuationInterceptor] as CoroutineDispatcher)
        val settings = DefaultSettingsRepository(context, storage.delivery, storage.reports, framework, worker)

        init {
            storage.framework = { service }
        }
    }
}

internal fun cacheFor(
    app: HostApp = HostApp.QQ, version: Long = 5,
    results: Map<String, String> = mapOf("reader" to "La/B;->read(I)V"), failures: Map<String, String> = emptyMap(),
) = AdaptationCache.create(app, version, 284, 123, 5, "1.0", results, failures)
