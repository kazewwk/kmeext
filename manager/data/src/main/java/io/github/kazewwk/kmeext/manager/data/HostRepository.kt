package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.FeatureIssue
import io.github.kazewwk.kmeext.manager.api.FrameworkState
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.HostRepository
import io.github.kazewwk.kmeext.manager.api.HostState
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.luckypray.dexkit.DexKitBridge
import java.io.File

internal class DefaultHostRepository(
    private val context: Context,
    private val framework: DefaultFrameworkRepository,
    private val status: StatusStore,
    private val delivery: Delivery,
    private val catalog: FinderCatalog,
    worker: CoroutineScope,
) : HostRepository {
    private val packages = MutableStateFlow<Map<HostApp, PackageInfo>>(emptyMap())
    private val running = MutableStateFlow<Set<HostApp>>(emptySet())
    private val queryClient = HostQueryClient(context)
    private val queryLock = Mutex()
    private val adaptLocks = HostApp.entries.associateWith { Mutex() }
    private val _hosts = MutableStateFlow(HostApp.entries.map {
        HostState(it, false, null, null, null, false, Adaptation.Unknown,
            io.github.kazewwk.kmeext.manager.api.SafeModeState.Normal, null, null)
    })
    override val hosts: StateFlow<List<HostState>> = _hosts.asStateFlow()

    init {
        worker.launch {
            combine(packages, framework.state,
                combine(status.reports, status.queries, status::effectiveReports), running, ::buildState).collect { _hosts.value = it }
        }
    }

    override suspend fun refresh() = withContext(Dispatchers.IO) {
        framework.refreshScope()
        packages.value = HostApp.entries.mapNotNull { app -> packageInfo(app.packageName)?.let { app to it } }.toMap()
        _hosts.value = buildState(packages.value, framework.state.value,
            status.effectiveReports(status.reports.value, status.queries.value), running.value)
    }

    override suspend fun queryStatus() = withContext(Dispatchers.IO) {
        queryLock.withLock {
            val responses = if (delivery.preferences().flag(HOST_QUERY_ENABLED) != false) coroutineScope {
                val pending = HostApp.entries.associateWith { app -> async { queryClient.query(app) } }
                val previous = status.queries.value
                pending.mapValues { (app, query) ->
                    val result = query.await()
                    if (result.report != null) result else result.copy(logs = previous[app]?.logs.orEmpty())
                }
            } else emptyMap()
            status.queries.value = if (delivery.preferences().flag(HOST_QUERY_ENABLED) != false) responses else emptyMap()
        }
    }

    private fun buildState(
        installed: Map<HostApp, PackageInfo>, framework: FrameworkState, reports: Map<HostApp, HostReport>,
        running: Set<HostApp>,
    ): List<HostState> {
        val scope = (framework as? FrameworkState.Active)?.scope.orEmpty()
        return HostApp.entries.map { app ->
            val pkg = installed[app]
            val label = pkg?.applicationInfo?.loadLabel(context.packageManager)?.toString()
            val report = reports[app] ?: HostReport()
            val adaptation = if (app in running) report.adaptation.copy(status = Adaptation.Status.RUNNING) else report.adaptation
            HostState(app, pkg != null, label, pkg?.versionName, report.versionCode ?: pkg?.versionCodeCompat(), app.packageName in scope,
                adaptation, report.safeMode, report.lastSeen, report.loadedBundle, report.hostMode, report.transparencyDisabled)
        }
    }

    override suspend fun readapt(app: HostApp): Result<Adaptation> = adaptLocks.getValue(app).withLock {
        ioResult {
            val pkg = packageInfo(app.packageName, PackageManager.GET_META_DATA) ?: error("宿主未安装")
            val apk = pkg.applicationInfo ?: error("无法读取宿主 APK")
            val files = (listOf(apk.sourceDir) + apk.splitSourceDirs.orEmpty()).map(::File).distinct()
            val finders = catalog.forHost(app)
            running.update { it + app }
            try {
                val candidates = findCandidates(finders.finders, files)
                val results = candidates.filterValues { it.size == 1 }.mapValues { it.value.single() }
                val failures = candidates.filterValues { it.size != 1 }.mapValues {
                    if (it.value.isEmpty()) "missing" else "ambiguous"
                }
                val cache = AdaptationCache.create(app, pkg.versionCodeCompat(), files.sumOf(File::length),
                    files.maxOf(File::lastModified), finders.version, packageInfo(context.packageName)?.versionName ?: "dev",
                    results, failures, finders.apkFingerprint(pkg.versionCodeCompat(), apk, files))
                delivery.publishAdaptation(cache)
                val adaptation = adaptationFrom(results.keys, failures, finders.finders.associate { it.key to it.title })
                status.update(app) { it.copy(adaptation = adaptation) }
                adaptation
            } catch (e: Exception) {
                status.update(app) {
                    it.copy(adaptation = Adaptation(Adaptation.Status.FAILED, 0, finders.finders.size,
                        listOf(FeatureIssue("dexkit", "适配预跑", e.message.orEmpty())), System.currentTimeMillis()))
                }
                throw e
            } finally {
                running.update { it - app }
            }
        }
    }

    private fun findCandidates(finders: List<FinderCatalog.Finder>, files: List<File>): Map<String, Set<String>> {
        if (finders.isEmpty()) return emptyMap()
        check(finders.map { it.key }.distinct().size == finders.size) { "finder 键必须唯一" }
        try {
            System.loadLibrary("dexkit")
        } catch (e: UnsatisfiedLinkError) {
            throw IllegalStateException("无法加载 DexKit 本地库", e)
        }
        val candidates = finders.associate { it.key to linkedSetOf<String>() }
        for (file in files) {
            DexKitBridge.create(file.absolutePath).use { bridge ->
                for (finder in finders) {
                    resultOf { finder.candidates(bridge) }
                        .onSuccess { candidates.getValue(finder.key).addAll(it) }
                        .onFailure { Log.w("KmeextDexKit", "Finder ${finder.key} failed in ${file.name}", it) }
                }
            }
        }
        return candidates
    }

    override suspend fun reload(app: HostApp): Result<Unit> = ioResult {
        delivery.increment(Delivery.reloadKey(app))
    }

    override fun launch(app: HostApp): Result<Unit> = resultOf {
        val intent = context.packageManager.getLaunchIntentForPackage(app.packageName) ?: error("宿主没有可启动的入口")
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override suspend fun resetSafeMode(app: HostApp): Result<Unit> = ioResult {
        delivery.increment("safeModeResetSeq")
    }

    @Suppress("DEPRECATION")
    private fun packageInfo(pkg: String, flags: Int = 0): PackageInfo? = try {
        context.packageManager.getPackageInfo(pkg, flags)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

@Suppress("DEPRECATION")
private fun PackageInfo.versionCodeCompat() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

internal fun adaptationStatus(located: Int, total: Int) = when {
    total == 0 -> Adaptation.Status.UNKNOWN
    located == total -> Adaptation.Status.READY
    located == 0 -> Adaptation.Status.FAILED
    else -> Adaptation.Status.PARTIAL
}

internal fun adaptationFrom(
    results: Set<String>, failures: Map<String, String>, titles: Map<String, String> = emptyMap(),
): Adaptation {
    val total = results.size + failures.size
    return Adaptation(adaptationStatus(results.size, total), results.size, total,
        failures.map { (key, detail) -> FeatureIssue(key, titles[key] ?: key, detail) }, System.currentTimeMillis())
}
