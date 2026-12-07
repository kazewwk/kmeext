package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.PreviewAssets
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.manager.api.ResolvedPreview
import io.github.kazewwk.kmeext.manager.api.Scheme
import io.github.kazewwk.kmeext.manager.api.SchemeRepository
import io.github.kazewwk.kmeext.manager.api.SubThemeExport
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.manager.api.rotationCandidates
import io.github.kazewwk.kmeext.manager.api.usesTheme
import io.github.kazewwk.kmeext.manager.api.KmeerRotationStatus
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.HostTarget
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
import kotlinx.coroutines.flow.MutableStateFlow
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
import java.nio.file.Files

internal class DefaultSchemeRepository(
    private val context: Context,
    root: File,
    private val library: DefaultThemeLibrary,
    private val assets: UserAssets,
    private val delivery: Delivery,
    worker: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val cancelRotationWork: () -> Unit = {},
) : SchemeRepository {
    private val file = File(root, "scheme.json")
    private val stored = file.readJson()
    private val _active = MutableStateFlow(stored?.let(::decodeScheme) ?: defaultScheme())
    override val active = _active.asStateFlow()
    private val rotationFile = File(root, "rotation.json")
    private val rotationDisk = rotationFile.readJson()
    private val rotation = MutableStateFlow(rotationDisk?.let(RotationSelection::read))
    private var restorePending = rotationDisk?.flag("restorePending") == true
    private var publishBlocked = rotationDisk?.flag("publishBlocked") == true
    private var userPublishedHosts = rotationDisk?.strings("userPublishedHosts").orEmpty()
        .mapNotNull(HostTarget::fromKey).toSet()
    private val cleanupRequests = AtomicInteger()
    private val cleanupEpoch = AtomicLong()
    override val previewRevision = library.revision
    private val mutableRotationStatus = MutableStateFlow(KmeerRotationStatus())
    override val rotationStatus = mutableRotationStatus.asStateFlow()
    private val _publish = MutableStateFlow<PublishState>(if (restorePending) PublishState.Pending else PublishState.Idle)
    override val publish = _publish.asStateFlow()
    private val _liveSync = MutableStateFlow(stored?.flag("liveSync") ?: false)
    override val liveSync = _liveSync.asStateFlow()
    private val publishing = Mutex()
    val kmeerLab = DefaultKmeerLabRepository(root, library.lock, delivery, io, ::publishPendingLab) {
        publish(PublishReason.ROTATION_DISABLED)
    }
    private var verifiedCandidates: CandidateValidation? = null
    private var cachedRevision = -1L
    private var observedRevision = 0L
    private var selectedSubTheme = stored?.text("selectedSubTheme")
    private val previews = mutableMapOf<Pair<HostApp, Boolean>, ResolvedPreview>()

    init {
        library.isActiveTheme = { id ->
            _active.value.usesTheme(id) || rotation.value?.targetThemeId == id ||
                id in delivery.publishedThemes()?.ids.orEmpty()
        }
        observeLibrary(worker)
        startLiveSync(worker)
        worker.launch(io) {
            library.initialize()
            combine(library.revision, active, kmeerLab.settings, rotation) { _, _, _, _ -> Unit }
                .collect { synchronized(library.lock) { refreshRotationStatus() } }
        }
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
                val displayed = rotation.value?.takeIf { it.published }?.targetThemeId
                (migrated != null && !_liveSync.value) || changed.isNotEmpty() && resultOf {
                    val sources = if (displayed == null) resolve(repaired, repo).sources
                        else ThemeResolver(repo).resolve(displayed).sources
                    sources.any { it.id in changed }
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
        val layers = if (theme != base) listOf(MixLayer(theme.id)) else emptyList()
        val new = _active.value.copy(name = theme.manifest.name(), baseId = base.id, layers = layers,
            overrides = emptyJson, perConversation = emptyMap()).touched()
        store(new, _liveSync.value, theme.id.takeIf { theme != base })
    }

    suspend fun rotateTheme(retry: Boolean = false): Result<Unit> =
        publish(if (retry) PublishReason.ROTATION_RETRY else PublishReason.ROTATE)

    private fun candidates(scope: KmeerLab.Rotation.Scope): List<io.github.kazewwk.kmeext.manager.api.ThemeSummary> {
        val repo = library.repository()
        val hosts = publishedUserTargets(repo)
        val revision = library.revision.value
        val checked = verifiedCandidates?.takeIf { it.revision == revision && it.hosts == hosts }
            ?: CandidateValidation(revision, hosts, mutableMapOf()).also { verifiedCandidates = it }
        val hostApps = HostApp.entries.filterTo(linkedSetOf()) { it.target() in hosts }
        return rotationCandidates(library.themes.value, _active.value, scope, hostApps) { id ->
            checked.results.getOrPut(id) {
                resultOf {
                    val target = ThemeResolver(repo).resolve(id)
                    check(target.issues.none { it.isError })
                    for (host in hostApps) for (dark in listOf(false, true)) target.view(host.target(), dark)
                }.isSuccess
            }
        }
    }

    private fun publishedUserTargets(repo: ThemeRepository): Set<HostTarget> =
        userPublishedHosts.ifEmpty {
            delivery.publishedThemes()?.hosts ?: resolve(repair(_active.value, repo), repo).targets
        }

    private fun refreshRotationStatus() {
        val config = kmeerLab.settings.value.withDefaults().rotation!!
        val selected = rotation.value
        val shown = selected?.let { if (it.published) it.targetThemeId else it.previousShownId }
        val name = library.themes.value.firstOrNull { it.id == shown }?.name
        mutableRotationStatus.value = KmeerRotationStatus(
            KmeerLab.Rotation.Scope.entries.associateWith { scope ->
                resultOf { candidates(scope).mapTo(linkedSetOf()) { it.id } }.getOrDefault(emptySet())
            },
            name,
            selected?.takeIf { name != null }?.let {
                it.selectedAt + config.intervalHours!!.coerceAtLeast(1) * 3_600_000L
            },
        )
    }

    private fun storeRotation(selection: RotationSelection?) {
        rotationFile.writeJson(buildJsonObject {
            put("restorePending", restorePending)
            put("publishBlocked", publishBlocked)
            put("userPublishedHosts", jsonStrings(userPublishedHosts.map { it.key }.sorted()))
            selection?.let {
                put("targetThemeId", it.targetThemeId)
                put("selectedAt", it.selectedAt)
                put("schemeVersion", it.schemeVersion)
                put("published", it.published)
                it.previousShownId?.let { id -> put("previousShownId", id) }
            }
        })
        rotation.value = selection
    }

    private fun rotationTarget(reason: PublishReason): RotationSelection? {
        val config = kmeerLab.settings.value.withDefaults().rotation!!
        if (config.enabled != true) return null
        val candidates = candidates(config.scope!!)
        val prior = rotation.value
        val applicable = prior != null && candidates.size >= 3 &&
            prior.schemeVersion == _active.value.updatedAtMillis && candidates.any { it.id == prior.targetThemeId }
        if (prior != null && !applicable) {
            restorePending = true
            storeRotation(null)
            if (reason.isRotation) return null
        }
        if (candidates.size < 3) return null
        if (reason == PublishReason.ROTATION_RETRY && prior != null) return prior.takeIf { applicable && !it.published }
        if (reason.isRotation) {
            if (applicable && !prior.published) return prior
            val shown = prior?.takeIf { applicable }?.targetThemeId ?: selectedFor(_active.value)
            val next = candidates.filterNot { it.id == shown }.randomOrNull() ?: return null
            if (userPublishedHosts.isEmpty()) userPublishedHosts = publishedUserTargets(library.repository())
            return RotationSelection(next.id, System.currentTimeMillis(), _active.value.updatedAtMillis,
                published = false, previousShownId = shown).also(::storeRotation)
        }
        return prior?.takeIf { applicable }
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
                next.copy(updatedAtMillis = current.updatedAtMillis).touched().also { store(it, _liveSync.value, selectedFor(it)) }
            }
        }
    }

    override suspend fun importUserAsset(source: Uri, kind: UserAssetKind): Result<String> =
        ioResult(io) { assets.import(source, kind) }

    override suspend fun publishNow(): Result<Unit> = publish(PublishReason.MANUAL)

    suspend fun publishPendingLab() {
        publish(PublishReason.LAB_CHANGE)
    }

    private enum class PublishReason {
        MANUAL, LIVE_SYNC, KMEER_UPDATE, LAB_CHANGE, ROTATE, ROTATION_RETRY, ROTATION_DISABLED;

        val isRotation: Boolean get() = this == ROTATE || this == ROTATION_RETRY
    }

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
                            PublishReason.KMEER_UPDATE -> true
                            PublishReason.ROTATION_DISABLED -> {
                                if (kmeerLab.settings.value.rotation?.enabled == true || (rotation.value == null && !restorePending)) {
                                    return@synchronized null
                                }
                                restorePending = true
                                storeRotation(null)
                                if (!_liveSync.value) _publish.value = PublishState.Pending
                                _liveSync.value
                            }
                            else -> true
                        }
                        if (!enabled) return@synchronized null
                        val repo = library.repository()
                        val selected = rotationTarget(reason)
                        if (reason.isRotation && selected == null) {
                            if (restorePending) _publish.value = PublishState.Pending
                            return@synchronized null
                        }
                        val resolved = if (selected == null) resolve(repair(_active.value, repo), repo)
                            else ThemeResolver(repo).resolve(selected.targetThemeId)
                        val lab = kmeerLab.settings.value
                        _publish.value = PublishState.Building
                        val published = delivery.publishBundle(lab, validate = {
                            check(canWrite()) { "正在清理宿主交付" }
                        }) { version, target ->
                            BundleWriter.write(resolved, target.toPath(), bundleVersion = version, kmeerLab = lab)
                        }
                        publishBlocked = false
                        restorePending = false
                        if (selected == null) userPublishedHosts = resolved.targets
                        storeRotation(selected?.copy(published = true))
                        kmeerLab.refreshPending()
                        refreshRotationStatus()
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
                        publishBlocked = true
                        restorePending = false
                        userPublishedHosts = emptySet()
                        storeRotation(null)
                        kmeerLab.writeLocked { it.copy(rotation = (it.rotation ?: KmeerLab.Rotation()).copy(enabled = false)) }
                        cancelRotationWork()
                        if (_liveSync.value) store(_active.value, false)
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

    private fun store(scheme: Scheme, live: Boolean, selection: String? = selectedSubTheme) {
        file.writeJson(encodeScheme(scheme, live, selection))
        if (scheme != _active.value || selection != selectedSubTheme) previews.clear()
        selectedSubTheme = selection
        _active.value = scheme
        _liveSync.value = live
    }

    private class ResolvedAssets(private val entries: Map<String, AssetLocation>) : PreviewAssets {
        override fun open(path: String) = resultOf {
            entries[path]?.let { it.source.open(it.path) }
        }.getOrNull()

        override fun size(path: String): Long? = entries[path]?.let { it.source.size(it.path) }

        override fun exists(path: String) = entries[path]?.let { it.source.exists(it.path) } ?: false
        override fun editorReference(path: String): String? = entries[path]?.toString()
    }
}

private data class CandidateValidation(
    val revision: Long,
    val hosts: Set<io.github.kazewwk.kmeext.theme.HostTarget>,
    val results: MutableMap<String, Boolean>,
)

private data class RotationSelection(
    val targetThemeId: String,
    val selectedAt: Long,
    val schemeVersion: Long,
    val published: Boolean,
    val previousShownId: String?,
) {
    companion object {
        fun read(json: JsonObject): RotationSelection? {
            return RotationSelection(
                json.text("targetThemeId") ?: return null,
                json.number("selectedAt") ?: return null,
                json.number("schemeVersion") ?: return null,
                json.flag("published") == true,
                json.text("previousShownId"),
            )
        }
    }
}

private fun Scheme.touched() = copy(updatedAtMillis = maxOf(System.currentTimeMillis(), updatedAtMillis + 1))
private fun defaultScheme() = Scheme("棱镜玻璃", DEFAULT_THEME, emptyList(), emptyJson, emptyMap(), 0)

private fun Scheme.profile() = MixProfile(
    name, baseId, layers.map { CoreLayer(it.themeId, it.include.ifEmpty { null }, it.exclude) },
    overrides, JsonObject(perConversation),
)

private fun encodeScheme(scheme: Scheme, live: Boolean, selectedSubTheme: String?) = buildJsonObject {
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
    selectedSubTheme?.let { put("selectedSubTheme", it) }
}

private fun decodeScheme(json: JsonObject): Scheme {
    val profile = MixProfile.parse(json)
    return Scheme(profile.name, profile.base, profile.layers.map { MixLayer(it.theme, it.include.orEmpty(), it.exclude) },
        profile.overrides, profile.perConversation.mapValues { (_, value) -> value as JsonObject },
        json.number("updatedAtMillis") ?: 0)
}
