package io.github.kazewwk.kmeext.manager.api

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonObject
import java.io.InputStream
import java.io.OutputStream

/**
 * Contract between the manager UI and the manager data layer.
 *
 * The UI only talks to these interfaces. The data layer owns storage, theme parsing,
 * bundle publishing, the libxposed service connection and DexKit precomputation.
 * Every suspend function is main-safe; long work runs on the data layer's own dispatchers.
 */
interface KmeextManager {
    val framework: FrameworkRepository
    val hosts: HostRepository
    val themes: ThemeLibrary
    val scheme: SchemeRepository
    val kmeerLab: KmeerLabRepository
    val settings: SettingsRepository
    val logs: LogRepository
    val legacy: Boolean
    val frameworkScopeCleared: StateFlow<Boolean>

    suspend fun restoreScopeAndTheme(): Result<Unit>
    suspend fun cleanupHosts(): Result<Unit>
}

// ---------------------------------------------------------------------------------------------
// Framework

interface FrameworkRepository {
    val state: StateFlow<FrameworkState>

    /** Asks the framework to add [app] to the module scope, when the framework supports it. */
    suspend fun requestScope(app: HostApp): Result<Unit>
}

sealed interface FrameworkState {
    data object Checking : FrameworkState

    /** The module is not enabled in any framework, or the framework service never connected. */
    data object Inactive : FrameworkState

    data class Active(
        /** For example "LSPosed" or "Vector", as reported by the framework. */
        val name: String,
        val version: String,
        val apiVersion: Int,
        val scope: Set<String>,
        val capabilities: Set<FrameworkCapability>,
    ) : FrameworkState
}

enum class FrameworkCapability { REMOTE_PREFERENCES, REMOTE_FILES, SCOPE_REQUEST }

// ---------------------------------------------------------------------------------------------
// Hosts

enum class HostApp(val packageName: String) {
    QQ("com.tencent.mobileqq"),
    WECHAT("com.tencent.mm"),
}

data class HostState(
    val app: HostApp,
    val installed: Boolean,
    val label: String?,
    val versionName: String?,
    val versionCode: Long?,
    val inScope: Boolean,
    val adaptation: Adaptation,
    val safeMode: SafeModeState,
    /** Time of the latest host report, if available. */
    val lastSeenMillis: Long?,
    /** Version of the active bundle the host reported as loaded. */
    val loadedBundleVersion: Long?,
    /** Enum name sent by the host, or null before the host reports its mode. */
    val hostMode: String? = null,
    val transparencyDisabled: Boolean = false,
)

typealias HostStatus = HostState

data class Adaptation(
    val status: Status,
    val located: Int,
    val total: Int,
    val missing: List<FeatureIssue>,
    val computedAtMillis: Long?,
) {
    enum class Status { UNKNOWN, RUNNING, READY, PARTIAL, FAILED }

    companion object {
        val Unknown = Adaptation(Status.UNKNOWN, 0, 0, emptyList(), null)
    }
}

data class FeatureIssue(
    /** Stable finder or feature key, for example "qq.aio.bubble". */
    val key: String,
    /** Short user-facing name, for example "聊天气泡". */
    val title: String,
    val detail: String,
)

data class SafeModeState(
    val level: Level,
    val reason: String?,
    val sinceMillis: Long?,
) {
    enum class Level { NORMAL, REDUCED, DISABLED }

    companion object {
        val Normal = SafeModeState(Level.NORMAL, null, null)
    }
}

interface HostRepository {
    val hosts: StateFlow<List<HostStatus>>

    suspend fun refresh()

    suspend fun queryStatus()

    /** Re-runs DexKit for the installed host APK inside the manager and publishes the cache. */
    suspend fun readapt(app: HostApp): Result<Adaptation>

    /** Asks a running host process to reload the active bundle without restarting. */
    suspend fun reload(app: HostApp): Result<Unit>

    /** Opens the host's launcher activity. */
    fun launch(app: HostApp): Result<Unit>

    suspend fun resetSafeMode(app: HostApp): Result<Unit>
}

// ---------------------------------------------------------------------------------------------
// Theme library

enum class ThemeKind { BASE, SUB }

/** Where an installed theme came from; Kmeer themes are converted on device from the user's own files. */
enum class ThemeOrigin { KMEEXT, KMEER, KMEER_COMPAT_BASE }

/** Summary of a Kmeer-to-Kmeext conversion, shown after import and on the theme detail page. */
data class ConversionReport(
    val mapped: Int,
    val ignored: Int,
    val unmapped: Int,
    val notes: List<String>,
    val baseFallback: Int = 0,
    val entries: List<ConversionReportEntry> = emptyList(),
)

enum class ConversionCategory { MAPPED, BASE, IGNORED, UNMAPPED }

data class ConversionReportEntry(
    val id: String,
    val category: ConversionCategory,
    val reason: String,
)

/** A reference to an image the UI can display through [ThemeLibrary.openImage]. */
sealed interface ImageRef {
    data class ThemeAsset(val themeId: String, val path: String) : ImageRef
    data class UserAsset(val path: String) : ImageRef
}

data class ThemeSummary(
    val id: String,
    val name: String,
    val author: String?,
    val version: String,
    val kind: ThemeKind,
    val targets: Set<HostApp>,
    /** Direct parent id for sub themes and derived bases. */
    val parentId: String?,
    val builtIn: Boolean,
    val cover: ImageRef?,
    val tags: List<String>,
    val sizeBytes: Long,
    val installedAtMillis: Long,
    val warningCount: Int,
    val origin: ThemeOrigin = ThemeOrigin.KMEEXT,
)

data class ThemeDetails(
    val summary: ThemeSummary,
    val description: String?,
    val license: String?,
    val authorUrl: String?,
    /** Inheritance chain from the root base to this theme, inclusive. */
    val chain: List<ThemeSummary>,
    val screenshots: List<ImageRef>,
    val issues: List<ValidationIssue>,
    /** Present for themes converted from Kmeer. */
    val conversion: ConversionReport? = null,
)

data class ValidationIssue(
    val severity: Severity,
    /** JSON path or archive path, for example "theme.json:components.bubble.self.image". */
    val location: String,
    /** Chinese, user-facing. */
    val message: String,
) {
    enum class Severity { ERROR, WARNING }
}

sealed interface ImportResult {
    data class Success(
        val theme: ThemeSummary,
        val replacedVersion: String?,
        val warnings: List<ValidationIssue>,
        val conversion: ConversionReport? = null,
        /** Additional themes created by the same import, such as Kmeer variants or compatibility bases. */
        val alsoInstalled: List<ThemeSummary> = emptyList(),
        /** Generations committed by this import. Reusing a matching installation does not count. */
        val installedCount: Int = 1 + alsoInstalled.size,
    ) : ImportResult

    /** The archive is valid but its parent theme is not installed. Nothing was imported. */
    data class MissingParent(val parentId: String, val versionRange: String) : ImportResult

    data class Failure(val message: String, val issues: List<ValidationIssue>) : ImportResult
}

interface ThemeLibrary {
    val themes: StateFlow<List<ThemeSummary>>

    suspend fun details(id: String): ThemeDetails?

    /**
     * Imports Kmeext `.kxtheme` archives, Kmeer `.cmo.png` containers, or Kmeer theme ZIPs with loose media.
     * Each Kmeer variant is converted to a Kmeext sub theme on device.
     */
    suspend fun import(source: Uri, onProgress: (Float) -> Unit = {}): ImportResult

    /**
     * Builds Kmeext base themes from the default library inside the user's own Kmeer adaptation
     * package, one per Kmeer layout module, so converted Kmeer sub themes have their defaults.
     */
    suspend fun importKmeerLibrary(source: Uri, onProgress: (Float) -> Unit = {}): ImportResult =
        ImportResult.Failure("当前版本还不支持从 Kmeer 适配包生成兼容底包", emptyList())

    /** Inspect a candidate without altering the installed library. Null means unrelated ZIP. */
    suspend fun inspectKmeer(source: Uri, name: String, size: Long): KmeerScanEntry? = null

    /** Recheck the selected source content before committing an installation. */
    suspend fun installScanned(entry: KmeerScanEntry, onProgress: (Float) -> Unit = {}): ImportResult =
        installScanned(entry, shouldStop = { false }, onProgress = onProgress)

    suspend fun installScanned(
        entry: KmeerScanEntry,
        shouldStop: () -> Boolean,
        onProgress: (Float) -> Unit = {},
    ): ImportResult =
        import(entry.uri, onProgress)

    suspend fun rebuildIndex(): Result<Unit> = Result.success(Unit)

    suspend fun export(id: String, target: Uri): Result<Unit>

    /** Built-in themes cannot be deleted. Deleting a theme other installed themes extend fails. */
    suspend fun delete(id: String): Result<Unit>

    /** Opens an image for display. Returns null when the asset does not exist. Caller closes it. */
    fun openImage(ref: ImageRef): InputStream?
}

// ---------------------------------------------------------------------------------------------
// Active scheme (base + sub themes + mix layers + user overrides)

data class MixLayer(
    val themeId: String,
    /** Dotted JSON path globs, see THEME_FORMAT.md section 6. Empty means everything. */
    val include: List<String> = emptyList(),
    val exclude: List<String> = emptyList(),
)

data class Scheme(
    val name: String,
    val baseId: String,
    val layers: List<MixLayer>,
    /** User edits from the visual editor, merged last. Same structure as theme.json. */
    val overrides: JsonObject,
    /** Per conversation overrides keyed like "qq:12345". */
    val perConversation: Map<String, JsonObject>,
    val updatedAtMillis: Long,
)

/** The scheme after inheritance, mixing and overrides, for one app and one color mode. */
data class ResolvedPreview(
    val app: HostApp,
    val dark: Boolean,
    /** Effective theme.json with references expanded. Asset paths are bundle-relative. */
    val theme: JsonObject,
    /** Reads assets referenced from [theme]. */
    val assets: PreviewAssets,
    val issues: List<ValidationIssue>,
)

interface PreviewAssets {
    fun open(path: String): InputStream?
    fun exists(path: String): Boolean
    fun size(path: String): Long? = null
    fun copyTo(path: String, output: OutputStream): Long =
        open(path)?.use { it.copyTo(output) } ?: error("找不到素材 $path")

    /** Source reference accepted by scheme overrides for a resolved preview asset. */
    fun editorReference(path: String): String? = null
}

sealed interface PublishState {
    data object Idle : PublishState
    data object Building : PublishState
    data class Published(val atMillis: Long, val bundleVersion: Long, val sizeBytes: Long) : PublishState
    data class Failed(val message: String) : PublishState
}

enum class UserAssetKind { IMAGE, ANIMATED, VIDEO, FONT, NINE_PATCH }

data class UserAssetImport(val source: Uri, val kind: UserAssetKind)

data class SubThemeExport(
    val id: String,
    val name: String,
    val author: String,
    val version: String,
    val description: String?,
)

interface SchemeRepository {
    val active: StateFlow<Scheme>
    val publish: StateFlow<PublishState>
    val previewRevision: StateFlow<Long>

    /** Emits after a theme switch removes saved laboratory overrides. */
    val labOverridesReset: Flow<Unit>

    /** When true, every scheme change is published to hosts after a short debounce. */
    val liveSync: StateFlow<Boolean>

    /** Resolves the active scheme for preview. Cheap to call repeatedly; results are cached. */
    suspend fun preview(app: HostApp, dark: Boolean): ResolvedPreview

    /** Uses [themeId] alone: a base becomes the base, a sub theme brings its own chain. */
    suspend fun useTheme(themeId: String): Result<Unit>

    suspend fun update(transform: (Scheme) -> Scheme): Result<Scheme>

    /** Copies a user-picked file into manager storage and returns its "user-assets/..." path. */
    suspend fun importUserAsset(source: Uri, kind: UserAssetKind): Result<String>

    /** Validate all sources before publishing a batch. The builder receives paths in source order. */
    suspend fun <T> importUserAssets(sources: List<UserAssetImport>, build: (List<String>) -> T): Result<T> =
        Result.failure(UnsupportedOperationException("当前素材库不支持批量导入"))


    suspend fun publishNow(): Result<Unit>

    suspend fun setLiveSync(enabled: Boolean)

    /** Packs the current overrides (and referenced user assets) as a sub theme of the base. */
    suspend fun exportAsSubTheme(meta: SubThemeExport, target: Uri): Result<Unit>
}

// ---------------------------------------------------------------------------------------------
// Settings and logs

enum class Quality { AUTO, HIGH, MEDIUM, LOW }

enum class Feature { BACKGROUND, TRANSPARENCY, GLASS, BUBBLE, FONT, ICON, AVATAR, PARTICLES, TRANSITIONS, TOUCH }

data class ManagerSettings(
    val quality: Quality = Quality.AUTO,
    val fpsCap: Int = 60,
    val pauseOnPowerSave: Boolean = true,
    val features: Map<Feature, Boolean> = Feature.entries.associateWith { true },
    val verboseLog: Boolean = false,
    val hostQueryEnabled: Boolean = true,
)

interface SettingsRepository {
    val settings: StateFlow<ManagerSettings>

    suspend fun update(transform: (ManagerSettings) -> ManagerSettings)

    suspend fun resetSafeMode(): Result<Unit>

    suspend fun clearAdaptationCache(app: HostApp?): Result<Unit>

    suspend fun importAdaptationOverride(source: Uri): Result<Unit>
}

data class LogEntry(
    val atMillis: Long,
    val app: HostApp?,
    val level: Level,
    val tag: String,
    val message: String,
) {
    enum class Level { DEBUG, INFO, WARN, ERROR }
}

data class PageDiagnostic(
    val page: String,
    val snapshotView: SnapshotView?,
    val layers: List<Layer>,
    val skippedStyles: List<String>,
    val foreground: Boolean,
) {
    enum class SnapshotView { LIGHT, DARK }

    data class Layer(val key: String, val mounted: Boolean, val width: Int, val height: Int)
}

interface LogRepository {
    val diagnostics: Flow<Map<HostApp, PageDiagnostic>>
        get() = flowOf(emptyMap())

    suspend fun recent(app: HostApp?, limit: Int = 500): List<LogEntry>

    suspend fun export(target: Uri): Result<Unit>
}
