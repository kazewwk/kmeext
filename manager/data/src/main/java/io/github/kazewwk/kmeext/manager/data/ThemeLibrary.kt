package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import io.github.kazewwk.kmeext.manager.api.KmeerScanEntry
import android.net.Uri
import android.provider.OpenableColumns
import io.github.kazewwk.kmeext.kmeer.KmeerConverter
import io.github.kazewwk.kmeext.kmeer.KmeerFormatException
import io.github.kazewwk.kmeext.kmeer.KmeerLibraryImporter
import io.github.kazewwk.kmeext.kmeer.KmeerPngReader
import io.github.kazewwk.kmeext.kmeer.classifyLegacyKmeerFallbacks
import io.github.kazewwk.kmeext.kmeer.KmeerImageSample
import io.github.kazewwk.kmeext.kmeer.sampleKmeerImage
import io.github.kazewwk.kmeext.manager.api.ConversionReport
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.ThemeDetails
import io.github.kazewwk.kmeext.manager.api.ThemeKind
import io.github.kazewwk.kmeext.manager.api.ThemeLibrary
import io.github.kazewwk.kmeext.manager.api.ThemeOrigin
import io.github.kazewwk.kmeext.manager.api.ThemeSummary
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.theme.AssetRefs
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.PathRules
import io.github.kazewwk.kmeext.theme.ReservedIdPolicy
import io.github.kazewwk.kmeext.theme.SemVer
import io.github.kazewwk.kmeext.theme.ThemeIssue
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.ThemeKind as ManifestKind
import io.github.kazewwk.kmeext.theme.ThemeExporter
import io.github.kazewwk.kmeext.theme.ThemeManifest
import io.github.kazewwk.kmeext.theme.ThemeValidator
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID

internal const val DEFAULT_THEME = "kmeext.base.glass"
private const val BUILT_IN_ASSETS = "kmeext-themes"
private const val ARCHIVE_MAX = 270L * 1024 * 1024

private val androidKmeerPngReader = object : KmeerPngReader {
    override fun read(bytes: ByteArray, inspect: ((Int, Int) -> Int) -> Boolean): Boolean {
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw KmeerFormatException("Invalid source PNG")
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
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        options.inSampleSize = Integer.highestOneBit((maxOf(options.outWidth, options.outHeight) / 48).coerceAtLeast(1))
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return try {
            sampleKmeerImage(bitmap.width, bitmap.height, bitmap::getPixel)
        } finally {
            bitmap.recycle()
        }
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
    private val kmeerChanges = mutableMapOf<String, Long>()
    @Volatile private var imageRecords = emptyMap<String, InstalledTheme>()
    private var initialized = false
    internal var isActiveTheme: (String) -> Boolean = { false }


    fun initialize() = synchronized(lock) {
        if (initialized) return@synchronized
        root.ensureDirectory()
        resultOf { indexFile.readJson() }.getOrNull()?.forEach { (id, metadata) ->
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
                    ThemeOrigin.entries.firstOrNull { it.name == entry.text("origin") } ?: ThemeOrigin.KMEEXT,
                    entry.objectAt("conversion")?.toConversionReport(), entry.text("sourceHash"))
            }
        }
        initializeBuiltIns()
        migrateKmeerChildren()
        initialized = true
        imageRecords = records.toMap()
        _themes.value = records.values.map(InstalledTheme::summary)
    }

    private fun initializeBuiltIns() {
        val packaged = context.assets.list(BUILT_IN_ASSETS).orEmpty().toSet()
        if ("index.txt" !in packaged) return
        val ids = context.assets.open("$BUILT_IN_ASSETS/index.txt").bufferedReader().useLines { entries ->
            entries.mapNotNull { entry ->
                val fields = entry.split('\t', limit = 3)
                val id = fields[0]
                val version = checkNotNull(SemVer.parseOrNull(fields[1]))
                val code = fields.getOrNull(2)?.toLongOrNull() ?: 0
                val previous = records[id]?.loaded?.manifest
                id.takeIf {
                    !id.startsWith("kmeer.compat.") || previous == null ||
                        version > previous.version || (version == previous.version && code > (previous.versionCode ?: 0))
                }
            }.toList()
        }
        if (ids.isEmpty()) return
        val temporary = Files.createTempDirectory(root.toPath(), ".builtin-").toFile()
        try {
            val candidates = ids.map { id ->
                val archive = File(temporary, "$id.kxtheme")
                context.assets.open("$BUILT_IN_ASSETS/${archive.name}").use { input ->
                    archive.outputStream().use { input.copyBounded(it, ARCHIVE_MAX) }
                }
                val compat = id.startsWith("kmeer.compat.")
                val conversion = if (compat) ThemeSource.open(archive.toPath()).use { source ->
                    ThemeJson.parseObject(source.read(KMEER_REPORT), KMEER_REPORT).toKmeerReport()
                } else null
                InstallInput(archive, builtIn = true, conversion = conversion,
                    origin = if (compat) ThemeOrigin.KMEER_COMPAT_BASE else ThemeOrigin.KMEEXT)
            }
            if (candidates.isNotEmpty()) when (val result = installThemes(candidates)) {
                is ImportResult.Failure -> error(result.failure?.detail ?: result.message)
                is ImportResult.MissingParent -> error("内置主题缺少父主题 ${result.parentId}")
                is ImportResult.Success -> Unit
            }
        } finally {
            temporary.deleteRecursively()
        }
    }

    private fun migrateKmeerChildren() {
        val oldThemes = records.values.filter {
            it.origin == ThemeOrigin.KMEER && it.loaded.manifest.extends?.id == DEFAULT_THEME
        }
        if (oldThemes.isEmpty()) return
        withConversionDirectory { output ->
            for (theme in oldThemes) {
                val report = File(theme.directory, KMEER_REPORT).readJson()
                val manifest = File(theme.directory, LoadedTheme.MANIFEST).readJson()
                val original = report?.text("hostModule") ?: manifest?.text("hostModule")
                val parent = original?.let(KmeerConverter::compatibilityBase)
                if (parent == null || manifest == null || records[parent]?.loaded?.manifest?.kind != ManifestKind.BASE) continue
                val directory = File(output, theme.loaded.id)
                check(theme.directory.copyRecursively(directory)) { "无法迁移 Kmeer 主题" }
                File(directory, LoadedTheme.MANIFEST).writeJson(JsonObject(manifest + mapOf(
                    "extends" to buildJsonObject { put("id", parent); put("version", "*") },
                )))
                if (report != null) {
                    val notices = report.strings("notices").filterNot { DEFAULT_THEME in it } +
                        "已迁移到 Kmeer 兼容底包 $parent。"
                    File(directory, KMEER_REPORT).writeJson(buildJsonObject {
                        report.forEach { (key, value) -> put(key, value) }
                        put("notices", jsonStrings(notices))
                        put("migratedFrom", DEFAULT_THEME)
                    })
                }
                installThemes(listOf(InstallInput(directory, origin = ThemeOrigin.KMEER,
                    conversion = File(directory, KMEER_REPORT).readJson()?.toKmeerReport(), replaceSameVersion = true)))
            }
        }
    }

    fun repository(): InMemoryThemeRepository = synchronized(lock) {
        initialize()
        InMemoryThemeRepository(records.values.map { it.loaded })
    }

    /** Called with the library lock held by the active scheme observer. */
    internal fun changedKmeerThemes(afterRevision: Long): Set<String> =
        kmeerChanges.filterValues { it > afterRevision }.keys

    /** A user selection made after this migration takes priority over the recorded old parent. */
    internal fun migratedKmeerBase(id: String, oldBase: String, selectedAt: Long): String? {
        val child = records[id]?.takeIf { it.origin == ThemeOrigin.KMEER && it.installedAt >= selectedAt } ?: return null
        val parent = child.loaded.manifest.extends?.id?.takeIf { it.startsWith("kmeer.compat.") } ?: return null
        val report = File(child.directory, KMEER_REPORT).readJson() ?: return null
        return parent.takeIf {
            report.text("migratedFrom") == oldBase || (oldBase == DEFAULT_THEME &&
                report.strings("notices").any { it == "已迁移到 Kmeer 兼容底包 $parent。" })
        }
    }

    override suspend fun details(id: String): ThemeDetails? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            initialize()
            val installed = records[id] ?: return@synchronized null
            val manifest = installed.loaded.manifest
            val conversion = installed.conversion?.let { summary ->
                val source = installed.loaded.source
                if (!source.exists(KMEER_REPORT)) summary
                else runCatching {
                    val raw = ThemeJson.parseObject(source.read(KMEER_REPORT), KMEER_REPORT)
                    val report = manifest.extends?.id?.let { classifyLegacyKmeerFallbacks(raw, repository(), it) } ?: raw
                    report.toKmeerReport()
                }.getOrDefault(summary)
            }
            val details = if (installed.origin == ThemeOrigin.KMEER && manifest.extends?.id == DEFAULT_THEME) {
                (conversion ?: ConversionReport(0, 0, 0, emptyList())).let {
                    it.copy(notes = it.notes + KMEER_REIMPORT)
                }
            } else conversion
            val chain = generateSequence(installed) { current ->
                current.loaded.manifest.extends?.let { records[it.id] }
            }.take(io.github.kazewwk.kmeext.theme.ThemeResolver.MAX_CHAIN).toList().asReversed()
            val screenshots = installed.loaded.source.list().filter {
                it.startsWith("screenshots/") || it.startsWith("assets/screenshots/")
            }.filter { AssetRefs.extension(it) in setOf("png", "jpeg", "jpg", "webp", "gif", "apng") }
            ThemeDetails(installed.summary(), manifest.description(), manifest.license, manifest.author?.url,
                chain.map(InstalledTheme::summary), screenshots.map { ImageRef.ThemeAsset(id, it) }, installed.issues,
                details)
        }
    }

    override suspend fun import(source: Uri, onProgress: (Float) -> Unit): ImportResult =
        importUri(source, ARCHIVE_MAX, onProgress) { archive, progress -> installThemeArchive(archive, progress) }

    override suspend fun inspectKmeer(source: Uri, name: String, size: Long): KmeerScanEntry? =
        withContext(Dispatchers.IO) {
            resultOf {
                initialize()
                val jobContext = currentCoroutineContext()
                context.readUri(source).use { input ->
                    withImportFile(input, ARCHIVE_MAX, progress = { jobContext.ensureActive() }) { archive ->
                        val hash = archive.sha256()
                        withConversionDirectory { output ->
                            val inputs = convertKmeer(archive, output, hash) ?: return@withConversionDirectory null
                            val loaded = LoadedTheme.load(inputs.first().file.toPath(), ReservedIdPolicy.REJECT)
                            val installed = synchronized(lock) {
                                inputs.all { candidate ->
                                    val manifest = LoadedTheme.load(candidate.file.toPath(), ReservedIdPolicy.REJECT).manifest
                                    val record = records[manifest.id]
                                    record != null && (record.sourceHash == hash ||
                                        record.sourceHash == null && sameTheme(candidate.file, record.loaded.source))
                                }
                            }
                            KmeerScanEntry(source, loaded.manifest.name(), loaded.manifest.author?.name, archive.length(),
                                hash, loaded.manifest.cover?.let { previewPng(File(inputs.first().file, it)) },
                                if (installed) KmeerScanEntry.Status.INSTALLED else KmeerScanEntry.Status.READY)
                        }
                    }
                }
            }.getOrElse {
                KmeerScanEntry(source, name, null, size, null, null, KmeerScanEntry.Status.DAMAGED)
            }
        }

    override suspend fun installScanned(entry: KmeerScanEntry, onProgress: (Float) -> Unit): ImportResult =
        importUri(entry.uri, ARCHIVE_MAX, onProgress) { archive, progress ->
            val hash = archive.sha256()
            require(entry.status == KmeerScanEntry.Status.READY && hash == entry.sha256) { "文件已更改，请重新扫描" }
            installThemeArchive(archive, progress, hash, allowExisting = true)
        }

    private fun installThemeArchive(
        archive: File, progress: (Float) -> Unit, hash: String = archive.sha256(), allowExisting: Boolean = false,
    ): ImportResult = withConversionDirectory { output ->
        val inputs = convertKmeer(archive, output, hash) ?: listOf(InstallInput(archive))
        installThemes(inputs, progress, allowExisting)
    }

    private fun convertKmeer(archive: File, output: File, hash: String): List<InstallInput>? {
        val reports = KmeerConverter(androidKmeerPngReader)
            .convertImport(archive.toPath(), output.toPath(), repository())?.values ?: return null
        return reports.map { report ->
            val directory = if (reports.size == 1) output else File(output, report.themeId)
            InstallInput(directory, origin = ThemeOrigin.KMEER, conversion = report.toManagerReport(), sourceHash = hash)
        }
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHexString()
    }

    private fun previewPng(file: File): ByteArray? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 200) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val image = BitmapFactory.decodeFile(file.path, options) ?: return null
        return try {
            ByteArrayOutputStream().use { out ->
                if (image.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
            }
        } finally {
            image.recycle()
        }
    }

    override suspend fun importKmeerLibrary(source: Uri, onProgress: (Float) -> Unit): ImportResult =
        importKmeerLibrary(source, onProgress, replaceSameVersion = false)

    internal suspend fun importKmeerLibrary(
        source: Uri, onProgress: (Float) -> Unit, replaceSameVersion: Boolean,
    ): ImportResult = importUri(source, KmeerLibraryImporter.MAX_ARCHIVE_BYTES, onProgress) { archive, progress ->
        withConversionDirectory { output ->
            val sourceName = context.displayName(source).orEmpty()
            val bases = KmeerLibraryImporter(KmeerConverter(androidKmeerPngReader))
                .import(archive.toPath(), output.toPath(), sourceName)
            installThemes(bases.values.map { report ->
                InstallInput(File(output, report.themeId), origin = ThemeOrigin.KMEER_COMPAT_BASE,
                    conversion = report.toManagerReport(), replaceSameVersion = replaceSameVersion)
            }, progress)
        }
    }

    private fun Context.displayName(source: Uri): String? = when (source.scheme) {
        "file" -> source.lastPathSegment
        "content" -> resultOf {
            contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        else -> null
    }

    private suspend fun importUri(
        source: Uri, limit: Long, progress: (Float) -> Unit, process: (File, (Float) -> Unit) -> ImportResult,
    ): ImportResult = withContext(Dispatchers.IO) {
        val jobContext = currentCoroutineContext()
        val reportProgress: (Float) -> Unit = { value ->
            if (value < 1f) jobContext.ensureActive()
            progress(value)
        }
        resultOf {
            reportProgress(0f)
            val length = context.contentResolver.openAssetFileDescriptor(source, "r")?.use { it.length }
                ?.takeIf { it > 0 } ?: limit
            context.readUri(source).use { input ->
                synchronized(lock) {
                    initialize()
                    withImportFile(input, limit, length, reportProgress) { archive -> process(archive, reportProgress) }
                }
            }
        }.getOrElse { (it as Exception).toImportFailure() }
    }

    private fun <T> withConversionDirectory(process: (File) -> T): T {
        val temporary = Files.createTempDirectory(root.toPath(), ".convert-").toFile()
        try {
            return process(File(temporary, "output"))
        } finally {
            temporary.deleteRecursively()
        }
    }

    private fun <T> withImportFile(
        input: InputStream,
        limit: Long,
        estimatedBytes: Long = limit,
        progress: (Float) -> Unit = {},
        process: (File) -> T,
    ): T {
        val archive = File.createTempFile(".import-", ".kxtheme", root)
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
        val origin: ThemeOrigin = ThemeOrigin.KMEEXT,
        val conversion: ConversionReport? = null,
        val replaceSameVersion: Boolean = false,
        val sourceHash: String? = null,
    )

    private fun installThemes(
        inputs: List<InstallInput>, progress: (Float) -> Unit = {}, allowExisting: Boolean = false,
    ): ImportResult {
        val updated = records.toMutableMap()
        val installed = mutableListOf<InstalledTheme>()
        val created = mutableListOf<File>()
        val replaced = mutableListOf<InstalledTheme>()
        var committed = false
        var updatedHashes = false
        try {
            for (input in inputs) {
                val path = input.file.toPath()
                val repo = InMemoryThemeRepository(updated.values.map { it.loaded })
                val policy = if (input.builtIn) ReservedIdPolicy.ALLOW else ReservedIdPolicy.REJECT
                val result = ThemeSource.open(path).use { source ->
                    val loaded = LoadedTheme.load(source, policy)
                    val global = loaded.manifest.extends
                    if (global != null && repo.find(global.id, global.version) == null) {
                        return ImportResult.MissingParent(global.id, global.version.text)
                    }
                    val missing = ThemeResolver.sectionParents(loaded).values.firstOrNull {
                        repo.find(it)?.manifest?.kind != ManifestKind.BASE
                    }
                    if (missing != null) return ImportResult.MissingParent(missing, "*")
                    ThemeValidator(repo, policy).validate(source)
                }
                val manifest = result.manifest
                val issues = result.issues.map(ThemeIssue::toValidationIssue)
                val parent = manifest?.extends
                if (parent != null && repo.find(parent.id, parent.version) == null &&
                    result.errors.singleOrNull()?.location in setOf("manifest.json:extends.id", "manifest.json:extends.version")) {
                    return ImportResult.MissingParent(parent.id, parent.version.text)
                }
                if (manifest == null || !result.isValid) return importFailure(ImportStage.VALIDATION,
                    "主题包校验失败", issues.joinToString("\n") { "${it.location} ${it.message}" }, issues)
                val previous = updated[manifest.id]
                val isKmeer = input.origin == ThemeOrigin.KMEER || input.origin == ThemeOrigin.KMEER_COMPAT_BASE
                val newer = previous?.loaded?.manifest?.let { installedManifest ->
                    if (isKmeer && input.origin == previous.origin) {
                        manifest.version > installedManifest.version || (manifest.version == installedManifest.version &&
                            (manifest.versionCode ?: 0) > (installedManifest.versionCode ?: 0))
                    } else manifest.isNewerThan(installedManifest)
                } ?: true
                if (previous != null && !newer) {
                    if (allowExisting && input.sourceHash != null && previous.origin == input.origin &&
                        (input.sourceHash == previous.sourceHash ||
                            previous.sourceHash == null && sameTheme(input.file, previous.loaded.source))) {
                        val tagged = previous.copy(sourceHash = input.sourceHash)
                        updated[manifest.id] = tagged
                        updatedHashes = updatedHashes || tagged != previous
                        installed += tagged
                        continue
                    }
                    val sameVersion = manifest.version == previous.loaded.version
                    val sameCompatOrigin = input.origin == ThemeOrigin.KMEER_COMPAT_BASE && previous.origin == input.origin
                    val recoveringChild = sameVersion && input.origin == ThemeOrigin.KMEER && previous.origin == input.origin &&
                        (previous.loaded.manifest.extends?.id == DEFAULT_THEME ||
                            (previous.conversion?.needsDistributionZip == true && input.conversion?.needsDistributionZip == false))
                    if (input.builtIn || (sameCompatOrigin && sameVersion && sameTheme(input.file, previous.loaded.source))) {
                        installed += previous
                        continue
                    }
                    if (!recoveringChild && !(sameVersion && sameCompatOrigin && input.replaceSameVersion)) {
                        val message = if (sameVersion && sameCompatOrigin) "同版本 Kmeer 底包内容不同，请明确选择替换"
                            else "已安装相同或更新版本的主题"
                        return importFailure(ImportStage.VERSION_CONFLICT, message, "${manifest.id} @ ${manifest.version}", issues)
                    }
                }
                val directory = File(root, "${manifest.id}/${manifest.version}/${UUID.randomUUID()}")
                created += directory
                val size = installFiles(input.file, directory)
                val builtIn = input.builtIn || (previous?.builtIn == true && input.origin == ThemeOrigin.KMEER_COMPAT_BASE)
                val candidate = InstalledTheme(LoadedTheme.load(directory.toPath()), directory, builtIn,
                    System.currentTimeMillis(), size, issues.filter { it.severity == ValidationIssue.Severity.WARNING },
                    input.origin, input.conversion, input.sourceHash)
                updated[manifest.id] = candidate
                installed += candidate
                if (previous != null) replaced += previous
            }
            for (previous in replaced) validateDependents(previous.loaded.id, updated)
            progress(.95f)
            if (created.isNotEmpty() || updatedHashes) {
                val changed = replaced.map { it.loaded.id }.filter { id ->
                    updated[id]?.origin == ThemeOrigin.KMEER_COMPAT_BASE || updated[id]?.origin == ThemeOrigin.KMEER
                }
                save(updated, changed)
            }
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

    private fun sameTheme(candidate: File, installed: ThemeSource): Boolean =
        ThemeSource.open(candidate.toPath()).use { source ->
            val paths = source.list()
            if (paths != installed.list()) return@use false
            paths.all { path ->
                if (path.endsWith(".json")) {
                    val next = ThemeJson.parse(source.read(path), path)
                    val previous = ThemeJson.parse(installed.read(path), path)
                    next == previous || path == LoadedTheme.THEME &&
                        next.withoutSampledKmeerColors() == previous.withoutSampledKmeerColors()
                } else {
                    source.size(path) == installed.size(path) && source.open(path).use { left ->
                        installed.open(path).use { right -> left.sameBytes(right) }
                    }
                }
            }
        }

    private fun dependencies(record: InstalledTheme): Set<String> =
        ThemeResolver.sectionParents(record.loaded).values.toSet() +
            listOfNotNull(record.loaded.manifest.extends?.id)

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
                val bytes = source.read(path)
                destination.writeBytes(if (path == LoadedTheme.MANIFEST) ThemeManifest.canonicalizeIds(bytes) else bytes)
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
            for (child in updated.values.filter { parent in dependencies(it) }) {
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
            File.createTempFile("export-", ".kxtheme", context.cacheDir).also {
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
            check(!isActiveTheme(id)) { "正在使用的主题不能删除" }
            check(!record.builtIn) { "内置主题不能删除" }
            check(records.values.none { id in dependencies(it) }) { "有已安装主题继承此主题" }
            save(records - id)
            record.directory.removeGeneration()
        }
    }

    override suspend fun rebuildIndex(): Result<Unit> = ioResult {
        synchronized(lock) {
            initialize()
            val rebuilt = records.mapNotNull { (id, record) ->
                resultOf { record.copy(loaded = LoadedTheme.load(record.directory.toPath())) }
                    .getOrNull()?.takeIf { it.loaded.id == id }?.let { id to it }
            }.toMap(linkedMapOf())
            root.listFiles().orEmpty().filter { it.isDirectory && ThemeManifest.isValidId(it.name) }
                .filterNot { it.name in rebuilt }.forEach { folder ->
                    val recovered = folder.listFiles().orEmpty().filter { SemVer.parseOrNull(it.name) != null }
                        .flatMap { it.listFiles().orEmpty().toList() }.mapNotNull { generation ->
                            resultOf { LoadedTheme.load(generation.toPath(), ReservedIdPolicy.REJECT) }.getOrNull()
                                ?.takeIf { it.id == folder.name }?.let { it to generation }
                        }.maxWithOrNull(compareBy({ it.first.version }, { it.second.lastModified() }))
                    if (recovered != null) {
                        val (loaded, directory) = recovered
                        val report = resultOf { File(directory, KMEER_REPORT).readJson()?.toKmeerReport() }.getOrNull()
                        val origin = when {
                            loaded.id.startsWith("kmeer.compat.") -> ThemeOrigin.KMEER_COMPAT_BASE
                            report != null -> ThemeOrigin.KMEER
                            else -> ThemeOrigin.KMEEXT
                        }
                        rebuilt[folder.name] = InstalledTheme(loaded, directory, false, directory.lastModified(),
                            directory.walkTopDown().filter(File::isFile).sumOf(File::length), emptyList(), origin, report)
                    }
                }
            save(rebuilt)
            initializeBuiltIns()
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

    private fun save(updated: Map<String, InstalledTheme>, changedKmeer: List<String> = emptyList()) {
        indexFile.writeJson(JsonObject(updated.mapValues { (_, record) ->
            buildJsonObject {
                put("folder", record.directory.relativeTo(root).invariantSeparatorsPath)
                put("builtIn", record.builtIn)
                put("installedAtMillis", record.installedAt)
                put("sizeBytes", record.size)
                put("origin", record.origin.name)
                record.sourceHash?.let { put("sourceHash", it) }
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
        val nextRevision = _revision.value + 1
        changedKmeer.forEach { kmeerChanges[it] = nextRevision }
        _revision.value = nextRevision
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
        val sourceHash: String? = null,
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
