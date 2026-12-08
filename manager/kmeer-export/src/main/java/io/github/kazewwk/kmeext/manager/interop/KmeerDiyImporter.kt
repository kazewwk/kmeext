package io.github.kazewwk.kmeext.manager.interop

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import io.github.kazewwk.kmeext.kmeer.ConversionReport
import io.github.kazewwk.kmeext.kmeer.KmeerConverter
import io.github.kazewwk.kmeext.kmeer.KmeerDiyProject as DiyContainer
import io.github.kazewwk.kmeext.kmeer.KmeerFormatException
import io.github.kazewwk.kmeext.kmeer.KmeerImageSample
import io.github.kazewwk.kmeext.kmeer.KmeerPngReader
import io.github.kazewwk.kmeext.kmeer.sampleKmeerImage
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.KmeerDiyImporter
import io.github.kazewwk.kmeext.manager.api.KmeerDiyProject
import io.github.kazewwk.kmeext.manager.api.KmeextManager
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.theme.AssetRefs
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeExporter
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.Scheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path

data class KmeerDiyImportResult(
    val installation: ImportResult,
    val scheme: Scheme?,
    val conversion: ConversionReport,
)

class DefaultKmeerDiyImporter(context: Context, private val manager: KmeextManager) : KmeerDiyImporter {
    private val app = context.applicationContext

    override suspend fun importProject(source: Uri): Result<KmeerDiyProject> = interopResult {
        convert(source) { directory, theme, _ ->
            val parent = requireNotNull(theme.manifest.extends?.id)
            checkNotNull(manager.themes.details(parent)) { "请先安装 Kmeer 兼容底包 $parent" }
            val paths = mutableMapOf<String, String>()
            suspend fun localize(value: JsonElement): JsonElement = when (value) {
                is JsonObject -> JsonObject(value.mapValues { (_, child) -> localize(child) })
                is JsonArray -> JsonArray(value.map { localize(it) })
                is JsonPrimitive -> {
                    val path = value.content
                    if (!value.isString || !AssetRefs.isLocal(path) || !theme.source.exists(path)) value
                    else JsonPrimitive(paths.getOrPut(path) {
                        val kind = when (AssetRefs.extension(path)) {
                            "9.png" -> UserAssetKind.NINE_PATCH
                            "mp4", "webm" -> UserAssetKind.VIDEO
                            "png", "apng", "jpg", "webp", "gif" -> UserAssetKind.IMAGE
                            else -> throw KmeerFormatException("工作室素材库暂不支持该素材格式：$path")
                        }
                        val safeName = "asset-${paths.size}.${AssetRefs.extension(path)}"
                        val file = directory.resolve(safeName)
                        theme.source.open(path).use { input -> Files.copy(input, file) }
                        try {
                            manager.scheme.importUserAsset(Uri.fromFile(file.toFile()), kind).getOrThrow()
                        } finally {
                            Files.deleteIfExists(file)
                        }
                    })
                }
            }
            KmeerDiyProject(theme.manifest.name(), parent, localize(theme.theme) as JsonObject)
        }
    }

    /** Retains the full editable theme as a library layer, including audio supported by the theme engine. */
    suspend fun install(source: Uri): KmeerDiyImportResult = convert(source) { directory, _, report ->
        val archive = directory.resolve("project.kxtheme")
        ThemeExporter.pack(directory.resolve("project"), archive)
        val outcome = manager.themes.import(Uri.fromFile(archive.toFile()))
        val scheme = if (outcome is ImportResult.Success) {
            val summary = outcome.theme
            val base = manager.themes.details(summary.id)?.chain?.firstOrNull()?.id ?: summary.parentId ?: summary.id
            Scheme(summary.name, base, if (base == summary.id) emptyList() else listOf(MixLayer(summary.id)),
                JsonObject(emptyMap()), emptyMap(), System.currentTimeMillis())
        } else null
        KmeerDiyImportResult(outcome, scheme, report)
    }

    private suspend fun <T> convert(
        source: Uri,
        action: suspend (Path, LoadedTheme, ConversionReport) -> T,
    ): T = withContext(Dispatchers.IO) {
        val directory = Files.createTempDirectory(app.cacheDir.toPath(), "kmeer-diy-")
        try {
            val project = directory.resolve("project.cmoera.png")
            val stream = app.contentResolver.openInputStream(source) ?: error("无法打开所选 DIY 工程")
            stream.use { input ->
                Files.newOutputStream(project).use { output ->
                    check(input.copyToBounded(output) > 0) { "DIY 工程为空" }
                }
            }
            val parsed = DiyContainer.read(project, directory.resolve("unpacked"), AndroidPngReader::bounds)
            val converted = directory.resolve("project")
            val report = KmeerConverter(AndroidPngReader).convert(parsed, converted)
            val loaded = LoadedTheme.load(converted)
            loaded.source.use { action(directory, loaded, report) }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    private fun java.io.InputStream.copyToBounded(output: java.io.OutputStream): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var size = 0L
        while (true) {
            val count = read(buffer)
            if (count < 0) return size
            size += count
            if (size > 256L * 1024 * 1024) throw KmeerFormatException("DIY 工程超过 256 MiB")
            output.write(buffer, 0, count)
        }
    }
}

internal object AndroidPngReader : KmeerPngReader {
    fun bounds(file: Path): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.toString(), options)
        return if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
    }

    override fun read(bytes: ByteArray, inspect: ((Int, Int) -> Int) -> Boolean): Boolean {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw KmeerFormatException("无法解码 Kmeer PNG")
        return try {
            inspect(bitmap::getPixel)
        } finally {
            bitmap.recycle()
        }
    }

    override fun sample(bytes: ByteArray): KmeerImageSample? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = Integer.highestOneBit((maxOf(options.outWidth, options.outHeight) / 48).coerceAtLeast(1))
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return try {
            sampleKmeerImage(bitmap.width, bitmap.height, bitmap::getPixel)
        } finally {
            bitmap.recycle()
        }
    }
}
