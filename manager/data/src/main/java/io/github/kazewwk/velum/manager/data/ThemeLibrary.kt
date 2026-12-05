package io.github.kazewwk.velum.manager.data

import android.content.Context
import android.net.Uri
import io.github.kazewwk.velum.manager.api.ImageRef
import io.github.kazewwk.velum.manager.api.ImportResult
import io.github.kazewwk.velum.manager.api.ThemeDetails
import io.github.kazewwk.velum.manager.api.ThemeKind
import io.github.kazewwk.velum.manager.api.ThemeLibrary
import io.github.kazewwk.velum.manager.api.ThemeSummary
import io.github.kazewwk.velum.manager.api.ValidationIssue
import io.github.kazewwk.velum.theme.AssetRefs
import io.github.kazewwk.velum.theme.InMemoryThemeRepository
import io.github.kazewwk.velum.theme.LoadedTheme
import io.github.kazewwk.velum.theme.PathRules
import io.github.kazewwk.velum.theme.ReservedIdPolicy
import io.github.kazewwk.velum.theme.SemVer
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
import io.github.kazewwk.velum.theme.ThemeIssue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.InputStream
import java.util.UUID

internal const val DEFAULT_THEME = "velum.base.glass"
private const val BUILT_IN_ASSETS = "velum-themes"
private val builtInIds = listOf(DEFAULT_THEME, "velum.sub.sakura")
private const val ARCHIVE_MAX = 270L * 1024 * 1024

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
            val entry = metadata as JsonObject
            val folder = entry.text("folder")
            val segments = folder?.split('/') ?: return@forEach
            if (!ThemeManifest.isValidId(id) || segments.size != 3 || segments[0] != id ||
                SemVer.parseOrNull(segments[1]) == null || !PathRules.isValid(segments[2])) return@forEach
            val directory = File(root, folder)
            val loaded = resultOf { LoadedTheme.load(directory.toPath()) }.getOrNull() ?: return@forEach
            if (loaded.id == id) {
                records[id] = InstalledTheme(loaded, directory, entry.flag("builtIn") == true,
                    entry.number("installedAtMillis") ?: 0, entry.number("sizeBytes") ?: 0, decodeIssues(entry))
            }
        }
        val packaged = context.assets.list(BUILT_IN_ASSETS).orEmpty().toSet()
        for (id in builtInIds) {
            val name = "$id.vtheme"
            if (name in packaged) {
                context.assets.open("$BUILT_IN_ASSETS/$name").use { input ->
                    when (val result = importStream(input, builtIn = true)) {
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
                chain.map(InstalledTheme::summary), screenshots.map { ImageRef.ThemeAsset(id, it) }, installed.issues)
        }
    }

    override suspend fun import(source: Uri, onProgress: (Float) -> Unit): ImportResult =
        withContext(Dispatchers.IO) {
            resultOf {
                onProgress(0f)
                val length = context.contentResolver.openAssetFileDescriptor(source, "r")?.use { it.length }
                    ?.takeIf { it > 0 } ?: ARCHIVE_MAX
                context.readUri(source).use { input ->
                    synchronized(lock) {
                        initialize()
                        importStream(input, builtIn = false, length, onProgress)
                    }
                }
            }.getOrElse { ImportResult.Failure(it.message ?: "导入主题失败", emptyList()) }
        }

    private fun importStream(
        input: InputStream,
        builtIn: Boolean,
        estimatedBytes: Long = ARCHIVE_MAX,
        progress: (Float) -> Unit = {},
    ): ImportResult {
        val archive = File.createTempFile(".import-", ".vtheme", root)
        try {
            archive.outputStream().use { output ->
                input.copyBounded(output, ARCHIVE_MAX) { bytes ->
                    progress((bytes.toDouble() / estimatedBytes).coerceAtMost(1.0).toFloat() * .65f)
                }
            }
            progress(.7f)
            val repo = InMemoryThemeRepository(records.values.map { it.loaded })
            val policy = if (builtIn) ReservedIdPolicy.ALLOW else ReservedIdPolicy.REJECT
            val result = ThemeValidator(repo, policy).validate(archive.toPath())
            val manifest = result.manifest
            val issues = result.issues.map(ThemeIssue::toValidationIssue)
            val parent = manifest?.extends
            if (parent != null && repo.find(parent.id, parent.version) == null &&
                result.errors.singleOrNull()?.location in setOf("manifest.json:extends.id", "manifest.json:extends.version")) {
                return ImportResult.MissingParent(parent.id, parent.version.text)
            }
            if (manifest == null || !result.isValid) return ImportResult.Failure("主题包校验失败", issues)
            val previous = records[manifest.id]
            if (previous != null && !manifest.isNewerThan(previous.loaded.manifest)) {
                if (builtIn) return ImportResult.Success(previous.summary(), null, previous.issues)
                return ImportResult.Failure("已安装相同或更新版本的主题", issues)
            }
            val warnings = issues.filter { it.severity == ValidationIssue.Severity.WARNING }
            val directory = File(root, "${manifest.id}/${manifest.version}/${UUID.randomUUID()}").ensureDirectory()
            var installed = false
            try {
                ThemeSource.open(archive.toPath()).use { source ->
                    for (path in source.list()) {
                        val destination = File(directory, path)
                        destination.parentFile!!.ensureDirectory()
                        destination.writeBytes(source.read(path))
                    }
                }
                val candidate = InstalledTheme(LoadedTheme.load(directory.toPath()), directory, builtIn,
                    System.currentTimeMillis(), archive.length(), warnings)
                val updated = records + (manifest.id to candidate)
                if (previous != null) validateDependents(manifest.id, updated)
                progress(.95f)
                save(updated)
                installed = true
                previous?.directory?.removeGeneration()
                progress(1f)
                return ImportResult.Success(candidate.summary(), previous?.loaded?.version?.toString(), warnings)
            } finally {
                if (!installed) directory.removeGeneration()
            }
        } finally {
            archive.delete()
        }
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
    ) {
        fun summary(): ThemeSummary = with(loaded.manifest) {
            ThemeSummary(id, name(), author?.name, version.toString(), ThemeKind.valueOf(kind.name),
                targets.mapTo(linkedSetOf()) { it.host() }, extends?.id, builtIn,
                cover?.let { ImageRef.ThemeAsset(id, it) }, tags, size, installedAt, issues.size)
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
