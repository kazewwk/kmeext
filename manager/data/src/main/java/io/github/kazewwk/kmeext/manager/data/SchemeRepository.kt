package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.KmeerLabItem
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.PreviewAssets
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.manager.api.ResolvedPreview
import io.github.kazewwk.kmeext.manager.api.Scheme
import io.github.kazewwk.kmeext.manager.api.SchemeRepository
import io.github.kazewwk.kmeext.manager.api.SubThemeExport
import io.github.kazewwk.kmeext.manager.api.UserAssetImport
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.manager.api.usesTheme
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import io.github.kazewwk.kmeext.theme.AssetLocation
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.MixLayer as CoreLayer
import io.github.kazewwk.kmeext.theme.MixProfile
import io.github.kazewwk.kmeext.theme.ReservedIdPolicy
import io.github.kazewwk.kmeext.theme.ThemeExporter
import io.github.kazewwk.kmeext.theme.ThemeKind
import io.github.kazewwk.kmeext.theme.ThemeRepository
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.ThemeValidator
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.OutputStream
import java.nio.file.Files

internal class DefaultSchemeRepository(
    private val context: Context,
    root: File,
    private val library: DefaultThemeLibrary,
    private val assets: UserAssets,
    private val delivery: Delivery,
    worker: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : SchemeRepository {
    private val file = File(root, "scheme.json")
    private val stored = file.readJson()
    private val _active = MutableStateFlow(stored?.let(::decodeScheme) ?: defaultScheme())
    override val active = _active.asStateFlow()
    private val _labOverridesReset = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val labOverridesReset = _labOverridesReset.asSharedFlow()
    private var publishBlocked = stored?.flag("publishBlocked") == true
    private val cleanupRequests = AtomicInteger()
    private val cleanupEpoch = AtomicLong()
    override val previewRevision = library.revision
    private val _publish = MutableStateFlow<PublishState>(PublishState.Idle)
    override val publish = _publish.asStateFlow()
    private val _liveSync = MutableStateFlow(stored?.flag("liveSync") ?: false)
    override val liveSync = _liveSync.asStateFlow()
    private val publishing = Mutex()
    val kmeerLab = DefaultKmeerLabRepository(root, library.lock, delivery, io, ::publishPendingLab)
    private var cachedRevision = -1L
    private var observedRevision = 0L
    private var selectedSubTheme = stored?.text("selectedSubTheme")
    private val previews = mutableMapOf<Pair<HostApp, Boolean>, ResolvedPreview>()

    init {
        val retiredScheduleFile = File(root, "rotation.json")
        if (retiredScheduleFile.isFile) {
            // Carry forward the cleanup fence before discarding the retired state file.
            if (stored?.flag("publishBlocked") == null &&
                resultOf { retiredScheduleFile.readJson()?.flag("publishBlocked") }.getOrNull() == true
            ) {
                store(_active.value, _liveSync.value, blocked = true)
            }
            retiredScheduleFile.delete()
        }
        library.isActiveTheme = { id -> _active.value.usesTheme(id) || id in delivery.publishedThemeIds() }
        observeLibrary(worker)
        startLiveSync(worker)
    }

    private fun observeLibrary(worker: CoroutineScope) = worker.launch {
        library.initialize()
        library.revision.collect { revision ->
            val publishKmeerUpdate = synchronized(library.lock) {
                val repo = library.repository()
                val current = _active.value
                val migrated = selectedFor(current)?.let {
                    library.migratedKmeerBase(it, current.baseId, current.updatedAtMillis)
                }
                val repaired = repair(if (migrated == null) current else current.copy(baseId = migrated), repo)
                if (repaired != current) store(repaired.touched(), _liveSync.value, selectedFor(repaired))

                val changed = library.changedKmeerThemes(observedRevision)
                if (revision != observedRevision) {
                    observedRevision = revision
                    previews.clear()
                    cachedRevision = revision
                }
                (migrated != null && !_liveSync.value) || changed.isNotEmpty() && resultOf {
                    resolve(repaired, repo).sources.any { it.id in changed }
                }.getOrDefault(false)
            }
            if (publishKmeerUpdate) publish(PublishReason.KMEER_UPDATE)
        }
    }

    @OptIn(FlowPreview::class)
    private fun startLiveSync(worker: CoroutineScope) = worker.launch {
        combine(active, liveSync) { scheme, enabled -> scheme.takeIf { enabled } }
            .debounce(400)
            .collect { if (it != null) publish(PublishReason.LIVE_SYNC) }
    }

    override suspend fun preview(app: HostApp, dark: Boolean): ResolvedPreview = withContext(io) {
        synchronized(library.lock) {
            val repo = library.repository()
            val revision = library.revision.value
            if (revision != cachedRevision) {
                previews.clear()
                cachedRevision = revision
            }
            previews.getOrPut(app to dark) {
                resultOf {
                    val resolved = resolve(repair(_active.value, repo), repo)
                    val view = BundleWriter.preview(resolved, app.target(), dark)
                    ResolvedPreview(app, dark, view.theme, ResolvedAssets(view.assets), view.issues.map { it.toValidationIssue() })
                }.getOrElse {
                    ResolvedPreview(app, dark, emptyJson, ResolvedAssets(emptyMap()), listOf(
                        ValidationIssue(ValidationIssue.Severity.ERROR, "mix.json", it.message ?: "无法解析方案"),
                    ))
                }
            }
        }
    }

    override suspend fun useTheme(themeId: String): Result<Unit> = ioResult(io) {
        synchronized(library.lock) { selectTheme(themeId) }
    }

    private fun selectTheme(themeId: String) {
        val repo = library.repository()
        val theme = repo.find(themeId) ?: error("找不到主题 $themeId")
        val base = baseOf(theme, repo)
        val current = _active.value
        val selection = theme.id.takeIf { theme != base }
        val layers = if (selection == null) emptyList() else listOf(MixLayer(selection))
        val new = current.copy(name = theme.manifest.name(), baseId = base.id, layers = layers,
            overrides = emptyJson, perConversation = emptyMap()).touched()
        store(new, _liveSync.value, selection,
            resetLab = new.baseId != current.baseId || selection != selectedFor(current))
    }

    override suspend fun update(transform: (Scheme) -> Scheme): Result<Scheme> = ioResult(io) {
        synchronized(library.lock) {
            val current = _active.value
            val next = transform(current)
            val repo = library.repository()
            check(repo.find(next.baseId)?.manifest?.kind == ThemeKind.BASE) { "方案需要已安装的底包" }
            check(next.layers.all { repo.find(it.themeId) != null }) { "方案包含未安装的主题" }
            next.profile()
            if (next.copy(updatedAtMillis = current.updatedAtMillis) == current) current else {
                next.copy(updatedAtMillis = current.updatedAtMillis).touched().also {
                    store(it, _liveSync.value, selectedFor(it), resetLab = it.baseId != current.baseId)
                }
            }
        }
    }

    override suspend fun importUserAsset(source: Uri, kind: UserAssetKind): Result<String> =
        ioResult(io) { assets.import(source, kind) }

    override suspend fun <T> importUserAssets(sources: List<UserAssetImport>, build: (List<String>) -> T): Result<T> =
        resultOf { assets.importBatch(sources, io, build) }


    override suspend fun publishNow(): Result<Unit> = publish(PublishReason.MANUAL)

    suspend fun publishPendingLab() {
        publish(PublishReason.LAB_CHANGE)
    }

    private enum class PublishReason { MANUAL, LIVE_SYNC, KMEER_UPDATE, LAB_CHANGE }

    private suspend fun publish(reason: PublishReason): Result<Unit> {
        val epoch = cleanupEpoch.get()
        if (cleanupRequests.get() != 0) return Result.success(Unit)
        return publishing.withLock {
            try {
                val result = ioResult(io) {
                    synchronized(library.lock) {
                        fun canWrite() = cleanupRequests.get() == 0 && cleanupEpoch.get() == epoch
                        if (!canWrite() || ((publishBlocked || delivery.bundleWasCleared()) && reason != PublishReason.MANUAL)) {
                            return@synchronized null
                        }
                        val enabled = when (reason) {
                            PublishReason.LIVE_SYNC -> _liveSync.value
                            PublishReason.LAB_CHANGE -> _liveSync.value && kmeerLab.pendingPublish.value
                            PublishReason.MANUAL, PublishReason.KMEER_UPDATE -> true
                        }
                        if (!enabled) return@synchronized null
                        val repo = library.repository()
                        val resolved = resolve(repair(_active.value, repo), repo)
                        val lab = kmeerLab.settings.value
                        _publish.value = PublishState.Building
                        val published = delivery.publishBundle(lab, validate = {
                            check(canWrite()) { "正在清理宿主交付" }
                        }) { version, target ->
                            BundleWriter.write(resolved, target.toPath(), bundleVersion = version, kmeerLab = lab)
                        }
                        if (publishBlocked) {
                            store(_active.value, _liveSync.value, blocked = false)
                        }
                        kmeerLab.refreshPending()
                        published
                    }
                }
                result.fold(
                    onSuccess = { published ->
                        if (published != null) _publish.value = PublishState.Published(published.atMillis, published.version, published.bytes)
                    },
                    onFailure = { _publish.value = PublishState.Failed(it.message ?: "发布方案失败") },
                )
                result.map { Unit }
            } finally {
                if (_publish.value == PublishState.Building) _publish.value = PublishState.Idle
            }
        }
    }

    suspend fun cleanupHosts(): Result<Unit> {
        cleanupRequests.incrementAndGet()
        cleanupEpoch.incrementAndGet()
        try {
            return publishing.withLock {
                ioResult(io) {
                    synchronized(library.lock) {
                        store(_active.value, live = false, blocked = true)
                        try {
                            delivery.cleanupHosts()
                        } finally {
                            kmeerLab.refreshPending()
                        }
                        _publish.value = PublishState.Idle
                    }
                }
            }
        } finally {
            cleanupRequests.decrementAndGet()
        }
    }

    override suspend fun setLiveSync(enabled: Boolean) = withContext(io) {
        synchronized(library.lock) {
            if (_liveSync.value != enabled) store(_active.value, enabled)
        }
    }

    override suspend fun exportAsSubTheme(meta: SubThemeExport, target: Uri): Result<Unit> = ioResult(io) {
        val staging = Files.createTempDirectory(context.cacheDir.toPath(), "subtheme-").toFile()
        try {
            val sourceDirectory = File(staging, "theme").ensureDirectory()
            val archive = File(staging, "export.kxtheme")
            synchronized(library.lock) {
                val repo = library.repository()
                val scheme = repair(_active.value, repo)
                val base = repo.find(scheme.baseId) ?: error("找不到底包 ${scheme.baseId}")
                val theme = ThemeExporter.localizeUserAssets(scheme.overrides) { from, to ->
                    val asset = assets.file(from) ?: error("缺少用户素材 $from")
                    require(asset.length() <= ZipLimits.THEME.maxEntryBytes) { "素材 $from 超过子主题的 64 MiB 条目上限" }
                    val destination = File(sourceDirectory, to)
                    destination.parentFile!!.ensureDirectory()
                    if (!destination.isFile) asset.copyTo(destination)
                }
                File(sourceDirectory, LoadedTheme.MANIFEST).writeJson(buildJsonObject {
                    put("format", 1)
                    put("kind", "sub")
                    put("id", meta.id)
                    put("name", meta.name)
                    put("version", meta.version)
                    put("author", meta.author)
                    meta.description?.let { put("description", it) }
                    put("extends", buildJsonObject {
                        put("id", base.id)
                        put("version", base.version.toString())
                    })
                    put("targets", jsonStrings(base.manifest.targets.map { it.key }))
                })
                File(sourceDirectory, LoadedTheme.THEME).writeJson(theme)
                val result = ThemeValidator(repo, ReservedIdPolicy.REJECT).validate(sourceDirectory.toPath())
                require(result.isValid) { result.errors.joinToString("；") { it.toString() } }
                ThemeExporter.pack(sourceDirectory.toPath(), archive.toPath())
            }
            context.writeUri(target, archive)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun resolve(scheme: Scheme, repo: ThemeRepository): io.github.kazewwk.kmeext.theme.ResolvedTheme {
        val selected = selectedFor(scheme)?.let { repo.find(it) }?.takeIf {
            it.manifest.kind == ThemeKind.SUB && baseOf(it, repo).id == scheme.baseId
        }
        val profile = if (selected == null) scheme.profile() else scheme.copy(layers = scheme.layers.drop(1)).profile()
        return ThemeResolver(repo).resolve(profile, assets.source(), selectedSubTheme = selected?.id)
    }

    private fun baseOf(theme: LoadedTheme, repo: ThemeRepository): LoadedTheme {
        var candidate = theme
        while (candidate.manifest.kind != ThemeKind.BASE) {
            val parent = candidate.manifest.extends ?: error("子主题缺少底包")
            candidate = repo.find(parent.id, parent.version) ?: error("找不到父主题 ${parent.id}")
        }
        return candidate
    }

    private fun repair(scheme: Scheme, repo: ThemeRepository): Scheme =
        if (repo.find(scheme.baseId)?.manifest?.kind == ThemeKind.BASE) {
            scheme.copy(layers = scheme.layers.filter { repo.find(it.themeId) != null })
        } else defaultScheme().copy(updatedAtMillis = scheme.updatedAtMillis)

    private fun selectedFor(scheme: Scheme): String? {
        val first = scheme.layers.firstOrNull() ?: return null
        return selectedSubTheme?.takeIf {
            first.themeId == it && first.include.isEmpty() && first.exclude.isEmpty()
        }
    }

    private fun store(
        scheme: Scheme, live: Boolean, selection: String? = selectedSubTheme, blocked: Boolean = publishBlocked,
        resetLab: Boolean = false,
    ) {
        val previous = if (resetLab) file.readJson() else null
        file.writeJson(encodeScheme(scheme, live, selection, blocked))
        val labChanged = try {
            resetLab && kmeerLab.reset(THEME_SWITCH_LAB_ITEMS)
        } catch (failure: Exception) {
            resultOf {
                if (previous == null) Files.deleteIfExists(file.toPath()) else file.writeJson(previous)
            }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
        publishBlocked = blocked
        if (scheme != _active.value || selection != selectedSubTheme) previews.clear()
        selectedSubTheme = selection
        _active.value = scheme
        _liveSync.value = live
        if (labChanged) _labOverridesReset.tryEmit(Unit)
    }

    private class ResolvedAssets(private val entries: Map<String, AssetLocation>) : PreviewAssets {
        override fun open(path: String) = resultOf {
            entries[path]?.let { it.source.open(it.path) }
        }.getOrNull()

        override fun exists(path: String) = entries[path]?.let { it.source.exists(it.path) } ?: false
        override fun size(path: String): Long? = entries[path]?.let { it.source.size(it.path) }
        override fun copyTo(path: String, output: OutputStream): Long =
            entries[path]?.let { it.source.copyTo(it.path, output) } ?: error("找不到素材 $path")

        override fun editorReference(path: String): String? = entries[path]?.toString()
    }
}

// The nine preferences removed by Kmeer AbstractC1901.m3899.
private val THEME_SWITCH_LAB_ITEMS = listOf(
    KmeerLabItem.BUBBLE_MARGIN_TOP,
    KmeerLabItem.BUBBLE_MARGIN_BOTTOM,
    KmeerLabItem.BUBBLE_MARGIN_LEFT,
    KmeerLabItem.BUBBLE_MARGIN_RIGHT,
    KmeerLabItem.BLUR_CHAT,
    KmeerLabItem.BLUR_HOME,
    KmeerLabItem.BLUR_SIDE,
    KmeerLabItem.BLUR_OTHER,
    KmeerLabItem.EGG_KEYWORDS,
)

private fun Scheme.touched() = copy(updatedAtMillis = maxOf(System.currentTimeMillis(), updatedAtMillis + 1))
private fun defaultScheme() = Scheme("棱镜玻璃", DEFAULT_THEME, emptyList(), emptyJson, emptyMap(), 0)

private fun Scheme.profile() = MixProfile(
    name, baseId, layers.map { CoreLayer(it.themeId, it.include.ifEmpty { null }, it.exclude) },
    overrides, JsonObject(perConversation),
)

private fun encodeScheme(
    scheme: Scheme, live: Boolean, selectedSubTheme: String?, publishBlocked: Boolean,
) = buildJsonObject {
    put("format", 1)
    put("name", scheme.name)
    put("base", scheme.baseId)
    put("layers", JsonArray(scheme.layers.map { layer ->
        buildJsonObject {
            put("theme", layer.themeId)
            if (layer.include.isNotEmpty()) put("include", jsonStrings(layer.include))
            if (layer.exclude.isNotEmpty()) put("exclude", jsonStrings(layer.exclude))
        }
    }))
    put("overrides", scheme.overrides)
    put("perConversation", JsonObject(scheme.perConversation))
    put("updatedAtMillis", scheme.updatedAtMillis)
    put("liveSync", live)
    put("publishBlocked", publishBlocked)
    selectedSubTheme?.let { put("selectedSubTheme", it) }
}

private fun decodeScheme(json: JsonObject): Scheme {
    val profile = MixProfile.parse(json)
    return Scheme(profile.name, profile.base, profile.layers.map { MixLayer(it.theme, it.include.orEmpty(), it.exclude) },
        profile.overrides, profile.perConversation.mapValues { (_, value) -> value as JsonObject },
        json.number("updatedAtMillis") ?: 0)
}
