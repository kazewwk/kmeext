package io.github.kazewwk.kmeext.manager.data

import android.os.ParcelFileDescriptor
import android.system.Os
import io.github.kazewwk.kmeext.manager.api.FrameworkCapability
import io.github.kazewwk.kmeext.manager.api.FrameworkRepository
import io.github.kazewwk.kmeext.manager.api.FrameworkState
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

internal const val PREFS_GROUP = "kmeext"

internal interface FrameworkService {
    val apiVersion: Int
    val name: String
    val version: String
    fun scope(): Set<String>
    fun supportsRemote(): Boolean
    suspend fun requestScope(packageName: String): Result<Unit>

    fun preferences(): Map<String, Any?>
    /** Values are Boolean, String, Int, Long or null (remove). */
    fun commit(values: Map<String, Any?>)
    fun listFiles(): List<String>
    fun writeFile(name: String, from: File)
    fun deleteFile(name: String)
}

internal class XposedFrameworkService(private val service: XposedService) : FrameworkService {
    override val apiVersion get() = service.apiVersion
    override val name get() = service.frameworkName
    override val version get() = service.frameworkVersion
    override fun scope() = service.scope.toSet()
    override fun supportsRemote() = service.frameworkProperties and XposedService.PROP_CAP_REMOTE != 0L

    override suspend fun requestScope(packageName: String): Result<Unit> = suspendCancellableCoroutine { continuation ->
        service.requestScope(listOf(packageName), object : XposedService.OnScopeEventListener {
            override fun onScopeRequestApproved(approved: List<String>) {
                continuation.resume(
                    if (packageName in approved) Result.success(Unit)
                    else Result.failure(IllegalStateException("框架未批准此应用的作用域")),
                )
            }

            override fun onScopeRequestFailed(message: String) {
                continuation.resume(Result.failure(IllegalStateException(message)))
            }
        })
    }

    private fun prefs() = service.getRemotePreferences(PREFS_GROUP)
    override fun preferences(): Map<String, Any?> = prefs().all

    override fun commit(values: Map<String, Any?>) {
        val editor = prefs().edit()
        for ((key, value) in values) {
            when (value) {
                null -> editor.remove(key)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is String -> editor.putString(key, value)
                else -> error("不支持的首选项类型")
            }
        }
        check(editor.commit()) { "无法写入框架首选项" }
    }

    override fun listFiles() = service.listRemoteFiles().toList()

    override fun writeFile(name: String, from: File) {
        ParcelFileDescriptor.AutoCloseOutputStream(service.openRemoteFile(name)).use { output ->
            Os.ftruncate(output.fd, 0)
            from.inputStream().use { it.copyTo(output) }
            output.fd.sync()
        }
    }

    override fun deleteFile(name: String) {
        check(service.deleteRemoteFile(name) || name !in listFiles()) { "无法删除框架文件 $name" }
    }
}

internal class DefaultFrameworkRepository(
    private val worker: CoroutineScope,
    bind: Boolean = true,
) : FrameworkRepository {
    private val lock = Any()
    private val connected = linkedMapOf<FrameworkService, FrameworkState.Active?>()
    private val _state = MutableStateFlow<FrameworkState>(if (bind) FrameworkState.Checking else FrameworkState.Inactive)
    override val state = _state.asStateFlow()
    private val _remote = MutableStateFlow<FrameworkService?>(null)
    val remote = _remote.asStateFlow()

    init {
        if (bind) {
            val adapters = mutableMapOf<XposedService, FrameworkService>()
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    val adapter = XposedFrameworkService(service)
                    synchronized(adapters) {
                        adapters[service] = adapter
                        connect(adapter)
                    }
                }

                override fun onServiceDied(service: XposedService) {
                    synchronized(adapters) { adapters.remove(service)?.let(::disconnect) }
                }
            })
            worker.launch {
                delay(1_500)
                synchronized(lock) {
                    if (_state.value == FrameworkState.Checking) chooseService()
                }
            }
        }
    }

    fun connect(service: FrameworkService) {
        synchronized(lock) { connected[service] = null }
        worker.launch { updateState(service) }
    }

    fun disconnect(service: FrameworkService) = synchronized(lock) {
        connected.remove(service)
        chooseService()
    }

    private fun chooseService() {
        val selected = connected.entries.filter { it.value != null }
            .maxByOrNull { it.value!!.apiVersion }
        val active = selected?.value
        _remote.value = selected?.key?.takeIf { FrameworkCapability.REMOTE_FILES in active!!.capabilities }
        _state.value = active ?: FrameworkState.Inactive
    }

    private fun updateState(service: FrameworkService) {
        val active = resultOf {
            val api = service.apiVersion
            val capabilities = buildSet {
                if (api == 100 || service.supportsRemote()) {
                    add(FrameworkCapability.REMOTE_PREFERENCES)
                    add(FrameworkCapability.REMOTE_FILES)
                }
                if (api >= 101) add(FrameworkCapability.SCOPE_REQUEST)
            }
            FrameworkState.Active(service.name, service.version, api, service.scope(), capabilities)
        }.getOrNull()
        synchronized(lock) {
            if (service in connected) {
                connected[service] = active
                chooseService()
            }
        }
    }

    fun refreshScope() {
        val service = synchronized(lock) { connected.entries.firstOrNull { it.value == _state.value }?.key }
        service?.let(::updateState)
    }

    override suspend fun requestScope(app: HostApp): Result<Unit> = withContext(Dispatchers.IO) {
        resultOf {
            val service = synchronized(lock) {
                connected.entries.firstOrNull { (_, active) -> active == _state.value &&
                    FrameworkCapability.SCOPE_REQUEST in active.capabilities }?.key
            } ?: error("当前框架不支持从管理器请求作用域")
            service.requestScope(app.packageName).getOrThrow()
            updateState(service)
        }
    }
}
