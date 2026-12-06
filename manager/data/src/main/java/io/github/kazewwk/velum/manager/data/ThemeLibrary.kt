package io.github.kazewwk.velum.manager.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import io.github.kazewwk.velum.kmeer.CmoContainer
import io.github.kazewwk.velum.kmeer.KmeerConverter
import io.github.kazewwk.velum.kmeer.KmeerFormatException
import io.github.kazewwk.velum.kmeer.KmeerLibraryImporter
import io.github.kazewwk.velum.kmeer.KmeerPngReader
import io.github.kazewwk.velum.kmeer.KmeerTheme
import io.github.kazewwk.velum.manager.api.ConversionReport
import io.github.kazewwk.velum.manager.api.ImageRef
import io.github.kazewwk.velum.manager.api.ImportResult
import io.github.kazewwk.velum.manager.api.ThemeDetails
import io.github.kazewwk.velum.manager.api.ThemeKind
import io.github.kazewwk.velum.manager.api.ThemeLibrary
import io.github.kazewwk.velum.manager.api.ThemeOrigin
import io.github.kazewwk.velum.manager.api.ThemeSummary
import io.github.kazewwk.velum.manager.api.ValidationIssue
import io.github.kazewwk.velum.theme.AssetRefs
import io.github.kazewwk.velum.theme.InMemoryThemeRepository
import io.github.kazewwk.velum.theme.LoadedTheme
import io.github.kazewwk.velum.theme.PathRules
import io.github.kazewwk.velum.theme.ReservedIdPolicy
import io.github.kazewwk.velum.theme.SemVer
import io.github.kazewwk.velum.theme.ThemeIssue
import io.github.kazewwk.velum.theme.ThemeKind as ManifestKind
import io.github.kazewwk.velum.theme.ThemeExporter
import io.github.kazewwk.velum.theme.ThemeManifest
import io.github.kazewwk.velum.theme.ThemeValidator
import io.github.kazewwk.velum.theme.source.ThemeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID

internal const val DEFAULT_THEME = "velum.base.glass"
private const val BUILT_IN_ASSETS = "velum-themes"
private val builtInIds = listOf(DEFAULT_THEME, "velum.sub.sakura")
private const val ARCHIVE_MAX = 270L * 1024 * 1024

private val androidKmeerPngReader = KmeerPngReader { bytes, inspect ->
    val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        ?: throw KmeerFormatException("Invalid NinePatch source PNG")
    try {
        inspect(bitmap::getPixel)
    } finally {
        bitmap.recycle()
    }
}

internal class DefaultThemeLibrary(
    private val context: Context,
    private val root: File,
    private val userAssets: UserAssets,
    internal val lock: Any = Any(),
) : ThemeLibrary {
    private val indexFile = File(root, "index.json")
    private val _themes = MutableStateFlow<List<ThemeSummary>>(emptyList())
    override val themes = _themes.asStateFlow()
    private val _revision = MutableStateFlow(0L)
    val revision = _revision.asStateFlow()
    private val records = linkedMapOf<String, InstalledTheme>()
    @Volatile private var imageRecords = emptyMap<String, InstalledTheme>()
    private var initialized = false

    fun initialize() = synchronized(lock) {
        if (initialized) return@synchronized
        root.ensureDirectory()
        indexFile.readJson()?.forEach { (id, metadata) ->
            val entry = metadata as? JsonObject ?: return@forEach
            val folder = entry.text("folder")
            val segments = folder?.split('/') ?: return@forEach
            if (!ThemeManifest.isValidId(id) || segments.size != 3 || segments[0] != id ||
                SemVer.parseOrNull(segments[1]) == null || !PathRules.isValid(segments[2])) return@forEach
            val directory = File(root, folder)
            val loaded = resultOf { LoadedTheme.load(directory.toPath()) }.getOrNull() ?: return@forEach
            if (loaded.id == id) {
                records[id] = InstalledTheme(loaded, directory, entry.flag("builtIn") == true,
                    entry.number("installedAtMillis") ?: 0, entry.number("sizeBytes") ?: 0, decodeIssues(entry),
                    ThemeOrigin.entries.firstOrNull { it.name == entry.text("origin") } ?: ThemeOrigin.VELUM,
                    entry.objectAt("conversion")?.toConversionReport())
            }
        }
        val packaged = context.assets.list(BUILT_IN_ASSETS).orEmpty().toSet()
        for (id in builtInIds) {
            val name = "$id.vtheme"
            if (name in packaged) {
                context.assets.open("$BUILT_IN_ASSETS/$name").use { input ->
                    val result = withImportFile(input, ARCHIVE_MAX) { archive ->
                        installThemes(listOf(InstallInput(archive, builtIn = true)))
                    }
                    when (result) {
                        is ImportResult.Failure -> error(result.message)
                        is ImportResult.MissingParent -> error("内置主题缺少父主题 ${result.parentId}")
                        is ImportResult.Success -> Unit
                    }
                }
            }
        }
        initialized = true
        imageRecords = records.toMap()
        _themes.value = records.values.map(InstalledTheme::summary)
    }

    fun repository(): InMemoryThemeRepository = synchronized(lock) {
        initialize()
        InMemoryThemeRepository(records.values.map { it.loaded })
    }

    override suspend fun details(id: String): ThemeDetails? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            initialize()
            val installed = records[id] ?: return@synchronized null
            val manifest = installed.loaded.manifest
            val chain = generateSequence(installed) { current ->
                current.loaded.manifest.extends?.let { records[it.id] }
            }.take(io.github.kazewwk.velum.theme.ThemeResolver.MAX_CHAIN).toList().asReversed()
            val screenshots = installed.loaded.source.list().filter {
                it.startsWith("screenshots/") || it.startsWith("assets/screenshots/")
            }.filter { AssetRefs.extension(it) in setOf("png", "jpeg", "jpg", "webp", "gif", "apng") }
            ThemeDetails(installed.summary(), manifest.description(), manifest.license, manifest.author?.url,
                chain.map(InstalledTheme::summary), screenshots.map { ImageRef.ThemeAsset(id, it) }, installed.issues,
                installed.conversion)
        }
    }

    override suspend fun import(source: Uri, onProgress: (Float) -> Unit): ImportResult =
        importUri(source, ARCHIVE_MAX, onProgress) { archive ->
            val path = archive.toPath()
            val container = CmoContainer.readOrNull(path)
            val converter = KmeerConverter(androidKmeerPngReader)
            if (container == null && !converter.isThemeArchive(path)) {
                installThemes(listOf(InstallInput(archive)), onProgress)
            } else {
                withConversionDirectory { output ->
                    val reports = if (container == null) converter.convertArchive(path, output.toPath()).values
                        else listOf(converter.convert(KmeerTheme.read(container), output.toPath()))
                    val inputs = reports.map { report ->
                        val directory = if (reports.size == 1) output else File(output, report.themeId)
                        val conversion = prepareKmeerTheme(directory, report) { id ->
                            records[id]?.loaded?.manifest?.kind == ManifestKind.BASE
                        }
                        InstallInput(directory, origin = ThemeOrigin.KMEER, conversion = conversion)
                    }
                    installThemes(inputs, onProgress)
                }
            }
        }

    override suspend fun importKmeerLibrary(source: Uri, onProgress: (Float) -> Unit): ImportResult =
        importUri(source, KmeerLibraryImporter.MAX_ARCHIVE_BYTES, onProgress) { archive ->
            withConversionDirectory { output ->
                val bases = KmeerLibraryImporter(KmeerConverter(androidKmeerPngReader))
                    .import(archive.toPath(), output.toPath())
                installThemes(bases.values.map { report ->
                    InstallInput(File(output, report.themeId), origin = ThemeOrigin.KMEER_COMPAT_BASE,
                        conversion = report.toManagerReport())
                }, onProgress)
            }
        }

    private suspend fun importUri(
        source: Uri, limit: Long, progress: (Float) -> Unit, process: (File) -> ImportResult,
    ): ImportResult = withContext(Dispatchers.IO) {
        resultOf {
            progress(0f)
            val length = context.contentResolver.openAssetFileDescriptor(source, "r")?.use { it.length }
                ?.takeIf { it > 0 } ?: limit
            context.readUri(source).use { input ->
                synchronized(lock) {
                    initialize()
                    withImportFile(input, limit, length, progress, process)
                }
            }
        }.getOrElse { ImportResult.Failure(it.message ?: "导入主题失败", emptyList()) }
    }

    private fun withConversionDirectory(process: (File) -> ImportResult): ImportResult {
        val temporary = Files.createTempDirectory(root.toPath(), ".convert-").toFile()
        try {
            return process(File(temporary, "output"))
        } finally {
            temporary.deleteRecursively()
        }
    }

    private fun withImportFile(
        input: InputStream,
        limit: Long,
        estimatedBytes: Long = limit,
        progress: (Float) -> Unit = {},
        process: (File) -> ImportResult,
    ): ImportResult {
        val archive = File.createTempFile(".import-", ".vtheme", root)
        try {
            archive.outputStream().use { output ->
                input.copyBounded(output, limit) { bytes ->
                    progress((bytes.toDouble() / estimatedBytes).coerceAtMost(1.0).toFloat() * .65f)
                }
            }
            progress(.7f)
            return process(archive)
        } finally {
            archive.delete()
        }
    }

    private data class InstallInput(
        val file: File,
        val builtIn: Boolean = false,
        val origin: ThemeOrigin = ThemeOrigin.VELUM,
        val conversion: ConversionReport? = null,
    )

    private fun installThemes(inputs: List<InstallInput>, progress: (Float) -> Unit = {}): ImportResult {
        val updated = records.toMutableMap()
        val installed = mutableListOf<InstalledTheme>()
        val created = mutableListOf<File>()
        val replaced = mutableListOf<InstalledTheme>()
        var committed = false
        try {
            for (input in inputs) {
                val path = input.file.toPath()
                val repo = InMemoryThemeRepository(updated.values.map { it.loaded })
                val policy = if (input.builtIn) ReservedIdPolicy.ALLOW else ReservedIdPolicy.REJECT
                val result = ThemeValidator(repo, policy).validate(path)
                val manifest = result.manifest
                val issues = result.issues.map(ThemeIssue::toValidationIssue)
                val parent = manifest?.extends
                if (parent != null && repo.find(parent.id, parent.version) == null &&
                    result.errors.singleOrNull()?.location in setOf("manifest.json:extends.id", "manifest.json:extends.version")) {
                    return ImportResult.MissingParent(parent.id, parent.version.text)
                }
                if (manifest == null || !result.isValid) return ImportResult.Failure("主题包校验失败", issues)
                val previous = updated[manifest.id]
                if (previous != null && !manifest.isNewerThan(previous.loaded.manifest)) {
                    val sameCompatOrigin = input.origin == ThemeOrigin.KMEER_COMPAT_BASE && previous.origin == input.origin
                    val refreshCompat = sameCompatOrigin && manifest.version == previous.loaded.version &&
                        previous.conversion != input.conversion &&
                        File(previous.directory, "conversion-report.json").readJson()?.containsKey("authorizationSkipped") != true
                    if (input.builtIn || (sameCompatOrigin && !refreshCompat)) {
                        installed += previous
                        continue
                    }
                    if (!refreshCompat) return ImportResult.Failure("已安装相同或更新版本的主题", issues)
                }
                val directory = File(root, "${manifest.id}/${manifest.version}/${UUID.randomUUID()}")
                created += directory
                val size = installFiles(input.file, directory)
                val candidate = InstalledTheme(LoadedTheme.load(directory.toPath()), directory, input.builtIn,
                    System.currentTimeMillis(), size, issues.filter { it.severity == ValidationIssue.Severity.WARNING },
                    input.origin, input.conversion)
                updated[manifest.id] = candidate
                installed += candidate
                if (previous != null) replaced += previous
            }
            for (previous in replaced) validateDependents(previous.loaded.id, updated)
            progress(.95f)
            if (created.isNotEmpty()) save(updated)
            committed = true
            replaced.forEach { it.directory.removeGeneration() }
            progress(1f)
            val primary = installed.first()
            return ImportResult.Success(primary.summary(), replaced.firstOrNull { it.loaded.id == primary.loaded.id }
                ?.loaded?.version?.toString(), primary.issues, primary.conversion, installed.drop(1).map(InstalledTheme::summary))
        } finally {
            if (!committed) created.forEach { it.removeGeneration() }
        }
    }

    private fun installFiles(input: File, directory: File): Long {
        if (input.isDirectory) {
            val size = input.walkTopDown().filter(File::isFile).sumOf(File::length)
            directory.parentFile!!.ensureDirectory()
            Files.move(input.toPath(), directory.toPath())
            return size
        }
        directory.ensureDirectory()
        ThemeSource.open(input.toPath()).use { source ->
            for (path in source.list()) {
                val destination = File(directory, path)
                destination.parentFile!!.ensureDirectory()
                destination.writeBytes(source.read(path))
            }
        }
        return input.length()
    }

    private fun validateDependents(id: String, updated: Map<String, InstalledTheme>) {
        val validator = ThemeValidator(InMemoryThemeRepository(updated.values.map { it.loaded }), ReservedIdPolicy.ALLOW)
        val pending = ArrayDeque(listOf(id))
        val visited = mutableSetOf(id)
        while (pending.isNotEmpty()) {
            val parent = pending.removeFirst()
            for (child in updated.values.filter { it.loaded.manifest.extends?.id == parent }) {
                if (!visited.add(child.loaded.id)) continue
                val result = validator.validate(child.loaded.source)
                check(result.isValid) { "升级会使子主题 ${child.loaded.manifest.name()} 失效：${result.errors.first().message}" }
                pending.addLast(child.loaded.id)
            }
        }
    }

    override suspend fun export(id: String, target: Uri): Result<Unit> = ioResult {
        val temp = synchronized(lock) {
            initialize()
            val record = records[id] ?: error("找不到主题 $id")
            File.createTempFile("export-", ".vtheme", context.cacheDir).also {
                try {
                    ThemeExporter.pack(record.directory.toPath(), it.toPath())
                } catch (e: Exception) {
                    it.delete()
                    throw e
                }
            }
        }
        try {
            context.writeUri(target, temp)
        } finally {
            temp.delete()
        }
    }

    override suspend fun delete(id: String): Result<Unit> = ioResult {
        synchronized(lock) {
            initialize()
            val record = records[id] ?: error("找不到主题 $id")
            check(!record.builtIn) { "内置主题不能删除" }
            check(records.values.none { it.loaded.manifest.extends?.id == id }) { "有已安装主题继承此主题" }
            save(records - id)
            record.directory.removeGeneration()
        }
    }

    override fun openImage(ref: ImageRef): InputStream? = when (ref) {
        is ImageRef.UserAsset -> userAssets.open(ref.path)
        is ImageRef.ThemeAsset -> {
            // The catalog is populated on the I/O dispatcher before images are shown.
            val theme = imageRecords[ref.themeId]
            if (theme != null && PathRules.isValid(ref.path) && theme.loaded.source.exists(ref.path)) {
                resultOf { File(theme.directory, ref.path).inputStream() }.getOrNull()
            } else null
        }
    }

    private fun save(updated: Map<String, InstalledTheme>) {
        indexFile.writeJson(JsonObject(updated.mapValues { (_, record) ->
            buildJsonObject {
                put("folder", record.directory.relativeTo(root).invariantSeparatorsPath)
                put("builtIn", record.builtIn)
                put("installedAtMillis", record.installedAt)
                put("sizeBytes", record.size)
                put("origin", record.origin.name)
                record.conversion?.let { put("conversion", it.toJson()) }
                put("issues", JsonArray(record.issues.map { issue ->
                    buildJsonObject {
                        put("location", issue.location)
                        put("message", issue.message)
                    }
                }))
            }
        }))
        records.clear()
        records.putAll(updated)
        imageRecords = records.toMap()
        _themes.value = records.values.map(InstalledTheme::summary)
        _revision.value++
    }

    private data class InstalledTheme(
        val loaded: LoadedTheme,
        val directory: File,
        val builtIn: Boolean,
        val installedAt: Long,
        val size: Long,
        val issues: List<ValidationIssue>,
        val origin: ThemeOrigin,
        val conversion: ConversionReport?,
    ) {
        fun summary(): ThemeSummary = with(loaded.manifest) {
            ThemeSummary(id, name(), author?.name, version.toString(), ThemeKind.valueOf(kind.name),
                targets.mapTo(linkedSetOf()) { it.host() }, extends?.id, builtIn,
                cover?.let { ImageRef.ThemeAsset(id, it) }, tags, size, installedAt, issues.size, origin)
        }
    }

    private fun File.removeGeneration() {
        deleteRecursively()
        parentFile?.delete()
        parentFile?.parentFile?.delete()
    }

    private fun decodeIssues(entry: JsonObject): List<ValidationIssue> =
        (entry["issues"] as? JsonArray).orEmpty().mapNotNull { value ->
            val json = value as? JsonObject ?: return@mapNotNull null
            ValidationIssue(ValidationIssue.Severity.WARNING,
                json.text("location") ?: return@mapNotNull null, json.text("message") ?: return@mapNotNull null)
        }
}
