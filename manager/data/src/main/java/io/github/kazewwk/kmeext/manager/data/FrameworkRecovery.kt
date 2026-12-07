package io.github.kazewwk.kmeext.manager.data

import io.github.kazewwk.kmeext.manager.api.HostApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class FrameworkRecovery(
    private val legacy: Boolean,
    private val framework: DefaultFrameworkRepository,
    private val delivery: Delivery,
    private val publish: suspend () -> Result<Unit>,
    private val installed: () -> Set<HostApp> = { HostApp.entries.toSet() },
) {
    private val lock = Mutex()
    private val _scopeCleared = MutableStateFlow(false)
    val scopeCleared = _scopeCleared.asStateFlow()
    private var restoreTargets = emptySet<HostApp>()

    suspend fun refresh(): Result<Unit> = lock.withLock {
        resultOf {
            if (legacy) return@resultOf
            val service = framework.remote.value ?: return@resultOf
            val scoped = currentHosts(service)
            if (scoped.isEmpty()) {
                val remembered = delivery.rememberedHosts()
                if (remembered.isNotEmpty() || delivery.preferences().text("bundle") != null) {
                    restoreTargets = remembered.ifEmpty(installed)
                    _scopeCleared.value = restoreTargets.isNotEmpty()
                }
            } else if (restoreTargets.isEmpty() || scoped.containsAll(restoreTargets)) {
                delivery.rememberHosts(scoped)
                delivery.reconcile(service)
                _scopeCleared.value = false
                restoreTargets = emptySet()
            }
        }
    }

    suspend fun restore(): Result<Unit> = lock.withLock {
        resultOf {
            check(!legacy && restoreTargets.isNotEmpty()) { "没有需要恢复的宿主作用域" }
            val service = framework.remote.value ?: error("框架远程配置服务未连接")
            val scoped = currentHosts(service)
            for (host in restoreTargets - scoped) framework.requestScope(host).getOrThrow()
            check(currentHosts(service).containsAll(restoreTargets)) { "框架未恢复全部宿主作用域" }
            publish().getOrThrow()
            delivery.reconcile(service)
            delivery.rememberHosts(currentHosts(service))
            restoreTargets = emptySet()
            _scopeCleared.value = false
        }
    }

    private fun currentHosts(service: FrameworkService): Set<HostApp> {
        val scope = service.scope()
        return HostApp.entries.filterTo(linkedSetOf()) { it.packageName in scope }
    }
}
