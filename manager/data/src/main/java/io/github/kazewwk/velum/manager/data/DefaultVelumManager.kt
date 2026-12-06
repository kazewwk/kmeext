package io.github.kazewwk.velum.manager.data

import android.content.Context
import io.github.kazewwk.velum.manager.api.VelumManager
import io.github.kazewwk.velum.manager.api.FrameworkRepository
import io.github.kazewwk.velum.manager.api.HostRepository
import io.github.kazewwk.velum.manager.api.LogRepository
import io.github.kazewwk.velum.manager.api.SchemeRepository
import io.github.kazewwk.velum.manager.api.SettingsRepository
import io.github.kazewwk.velum.manager.api.ThemeLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.io.FileNotFoundException

class DefaultVelumManager internal constructor(
    context: Context,
    worker: CoroutineScope,
    storage: ManagerStorage,
    internal val frameworkRepository: DefaultFrameworkRepository,
    catalog: FinderCatalog,
) : VelumManager {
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
    private val userAssets = UserAssets(context, storage.root)

    init {
        storage.framework = { frameworkRepository.remote.value }
    }

    private val library = DefaultThemeLibrary(context, File(storage.root, "themes"), userAssets)
    override val themes: ThemeLibrary get() = library
    override val scheme: SchemeRepository = DefaultSchemeRepository(context, storage.root, library, userAssets, storage.delivery, worker)
    override val hosts: HostRepository = DefaultHostRepository(context, frameworkRepository, storage.reports, storage.delivery, catalog, worker)
    override val settings: SettingsRepository =
        DefaultSettingsRepository(context, storage.delivery, storage.reports, frameworkRepository, worker, catalog)
    override val logs: LogRepository = DefaultLogRepository(context, storage.logs)
}

/** The provider can access host storage before the activity or framework service starts. */
internal class ManagerStorage(val root: File, legacy: Boolean) {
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
