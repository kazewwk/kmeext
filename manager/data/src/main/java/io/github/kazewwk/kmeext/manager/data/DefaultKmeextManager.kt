package io.github.kazewwk.kmeext.manager.data

import android.app.Activity
import androidx.work.WorkManager
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import io.github.kazewwk.kmeext.manager.api.KmeextManager
import io.github.kazewwk.kmeext.manager.api.FrameworkRepository
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.HostRepository
import io.github.kazewwk.kmeext.manager.api.KmeerLabRepository
import io.github.kazewwk.kmeext.manager.api.LogRepository
import io.github.kazewwk.kmeext.manager.api.SchemeRepository
import io.github.kazewwk.kmeext.manager.api.SettingsRepository
import io.github.kazewwk.kmeext.manager.api.ThemeLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException

class DefaultKmeextManager internal constructor(
    context: Context,
    worker: CoroutineScope,
    storage: ManagerStorage,
    internal val frameworkRepository: DefaultFrameworkRepository,
    catalog: FinderCatalog,
) : KmeextManager {
    constructor(context: Context) : this(context, FinderCatalog.Empty)

    constructor(context: Context, catalog: FinderCatalog) :
        this(context.applicationContext, ManagerStorage.get(context), catalog)

    private constructor(
        context: Context,
        storage: ManagerStorage,
        catalog: FinderCatalog,
        worker: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    ) : this(context, worker, storage, DefaultFrameworkRepository(worker), catalog)

    override val framework: FrameworkRepository get() = frameworkRepository
    override val legacy = storage.legacy
    private val userAssets = UserAssets(context, storage.root)

    init {
        storage.framework = { frameworkRepository.remote.value }
    }

    private val library = DefaultThemeLibrary(context, File(storage.root, "themes"), userAssets)
    override val themes: ThemeLibrary get() = library
    private val schemes = DefaultSchemeRepository(context, storage.root, library, userAssets, storage.delivery, worker,
        cancelRotationWork = { WorkManager.getInstance(context).cancelUniqueWork(ROTATION_WORK) })
    override val scheme: SchemeRepository get() = schemes
    internal suspend fun rotateTheme(retry: Boolean = false) = schemes.rotateTheme(retry)

    override val kmeerLab: KmeerLabRepository get() = schemes.kmeerLab
    private val recovery = FrameworkRecovery(legacy, frameworkRepository, storage.delivery, schemes::publishNow) {
        HostApp.entries.filterTo(linkedSetOf()) { app ->
            try {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(app.packageName, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }
    override val frameworkScopeCleared = recovery.scopeCleared

    override suspend fun restoreScopeAndTheme(): Result<Unit> = withContext(Dispatchers.IO) { recovery.restore() }
    override suspend fun cleanupHosts(): Result<Unit> = schemes.cleanupHosts()

    override val hosts: HostRepository = DefaultHostRepository(context, frameworkRepository, storage.reports, storage.delivery, catalog, worker)
    override val settings: SettingsRepository =
        DefaultSettingsRepository(context, storage.delivery, storage.reports, frameworkRepository, worker, catalog)
    override val logs: LogRepository = DefaultLogRepository(context, storage.logs, storage.reports)

    init {
        (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) worker.launch { refresh() }
            }
            override fun onActivityStopped(activity: Activity) { started-- }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        worker.launch { refresh() }
        observeKmeerRotation(context, worker, library, schemes)
        if (!legacy) worker.launch {
            frameworkRepository.remote.collect { service ->
                if (service != null) {
                    checkDelivery()
                    if (!frameworkScopeCleared.value) schemes.publishPendingLab()
                }
            }
        }
    }

    private suspend fun refresh() {
        hosts.refresh()
        checkDelivery()
    }

    private suspend fun checkDelivery() {
        recovery.refresh().onFailure { Log.w("KmeextDelivery", "无法检查框架交付状态", it) }
    }
}

/** The provider can access host storage before the activity or framework service starts. */
internal class ManagerStorage(val root: File, val legacy: Boolean) {
    @Volatile var framework: () -> FrameworkService? = { null }
    val delivery = Delivery(root, { framework() }, legacy)
    val reports = StatusStore(root)
    val logs = LogRing(File(root, "host-log.jsonl"))

    companion object {
        @Volatile private var instance: ManagerStorage? = null

        fun get(context: Context): ManagerStorage = instance ?: synchronized(this) {
            instance ?: ManagerStorage(File(context.filesDir, "manager"), isLegacy(context)).also { instance = it }
        }

        private fun isLegacy(context: Context): Boolean = try {
            context.assets.open("xposed_init").use { true }
        } catch (_: FileNotFoundException) {
            false
        }
    }
}
