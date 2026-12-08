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
import io.github.kazewwk.kmeext.manager.api.UserAssetImport
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.theme.AssetRefs
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeExporter
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.Scheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.nio.file.Files
import java.nio.file.Path

data class KmeerDiyImportResult(
    val installation: ImportResult,
    val scheme: Scheme?,
    val conversion: ConversionReport,
) {
    val notices: List<String> get() = conversion.notices
}

data class KmeerStudioProject(
    val name: String,
    val baseId: String,
    val overrides: JsonObject,
    val layers: List<MixLayer>,
    val notices: List<String>,
) {
    fun applyTo(scheme: Scheme): Scheme = scheme.copy(
        name = name, baseId = baseId, layers = layers, overrides = overrides, perConversation = emptyMap(),
    )
}

class DefaultKmeerDiyImporter(context: Context, private val manager: KmeextManager) : KmeerDiyImporter {
    private val app = context.applicationContext

    override suspend fun importProject(source: Uri): Result<KmeerDiyProject> = interopResult {
        convert(source) { directory, theme, report ->
            check(ThemeResolver.sectionParents(theme).isEmpty()) {
                "此工程使用分区底包，请在工作室的 DIY 导入入口打开"
            }
            localize(directory, theme, report) { KmeerDiyProject(it.name, it.baseId, it.overrides) }
        }
    }

    suspend fun importForStudio(source: Uri): Result<KmeerStudioProject> = interopResult {
        convert(source) { directory, theme, report ->
            if (ThemeResolver.sectionParents(theme).isEmpty()) {
                localize(directory, theme, report) { it }
            } else {
                val installed = installConverted(directory, report)
                val scheme = installed.scheme ?: when (val failure = installed.installation) {
                    is ImportResult.MissingParent -> error("请先安装 Kmeer 兼容底包 ${failure.parentId}")
                    is ImportResult.Failure -> error(failure.message)
                    is ImportResult.Success -> error("找不到已导入工程的底包")
                }
                KmeerStudioProject(scheme.name, scheme.baseId, scheme.overrides, scheme.layers, report.notices)
            }
        }
    }

    private suspend fun <T> localize(
        directory: Path,
        theme: LoadedTheme,
        report: ConversionReport,
        build: (KmeerStudioProject) -> T,
    ): T {
        val parent = requireNotNull(theme.manifest.extends?.id)
        checkNotNull(manager.themes.details(parent)) { "请先安装 Kmeer 兼容底包 $parent" }
        val requests = linkedMapOf<String, UserAssetImport>()
        ThemeExporter.mapLocalAssets(theme.theme) { path ->
            requests.getOrPut(path) {
                check(theme.source.exists(path)) { "DIY 工程缺少素材 $path" }
                val kind = when (AssetRefs.extension(path)) {
                    "9.png" -> UserAssetKind.NINE_PATCH
                    "mp4", "webm" -> UserAssetKind.VIDEO
                    "png", "apng", "jpg", "webp", "gif" -> UserAssetKind.IMAGE
                    "mp3", "ogg", "wav", "m4a", "aac", "flac" ->
                        throw KmeerFormatException("工作室暂不支持此音频，请改用「导入主题文件」入口。")
                    else -> throw KmeerFormatException("工作室素材库暂不支持该素材格式：$path")
                }
                UserAssetImport(Uri.fromFile(directory.resolve("project").resolve(path).toFile()), kind)
            }
            path
        }
        fun localized(overrides: JsonObject) = build(
            KmeerStudioProject(theme.manifest.name(), parent, overrides, emptyList(), report.notices),
        )
        if (requests.isEmpty()) return localized(theme.theme)
        return manager.scheme.importUserAssets(requests.values.toList()) { paths ->
            val replacements = requests.keys.zip(paths).toMap()
            localized(ThemeExporter.mapLocalAssets(theme.theme, replacements::getValue))
        }.getOrThrow()
    }

    /** Retains the full editable theme as a library layer, including audio supported by the theme engine. */
    suspend fun install(source: Uri): KmeerDiyImportResult = convert(source) { directory, _, report ->
        installConverted(directory, report)
    }

    private suspend fun installConverted(directory: Path, report: ConversionReport): KmeerDiyImportResult {
        val archive = directory.resolve("project.kxtheme")
        withContext(Dispatchers.IO) { ThemeExporter.pack(directory.resolve("project"), archive) }
        val outcome = manager.themes.import(Uri.fromFile(archive.toFile()))
        val scheme = if (outcome is ImportResult.Success) {
            val summary = outcome.theme
            val base = manager.themes.details(summary.id)?.chain?.firstOrNull()?.id ?: summary.parentId ?: summary.id
            Scheme(summary.name, base, if (base == summary.id) emptyList() else listOf(MixLayer(summary.id)),
                JsonObject(emptyMap()), emptyMap(), System.currentTimeMillis())
        } else null
        return KmeerDiyImportResult(outcome, scheme, report)
    }

    private suspend fun <T> convert(
        source: Uri,
        action: suspend (Path, LoadedTheme, ConversionReport) -> T,
    ): T {
        val directory = Files.createTempDirectory(app.cacheDir.toPath(), "kmeer-diy-")
        try {
            val (loaded, report) = withContext(Dispatchers.IO) {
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
                LoadedTheme.load(converted) to report
            }
            // Let the asset transaction deliver its result directly to the import caller's dispatcher.
            return loaded.source.use { action(directory, loaded, report) }
        } finally {
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    directory.toFile().deleteRecursively()
                }
            }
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
