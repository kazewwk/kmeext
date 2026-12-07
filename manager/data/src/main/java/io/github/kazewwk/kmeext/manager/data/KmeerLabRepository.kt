package io.github.kazewwk.kmeext.manager.data

import io.github.kazewwk.kmeext.manager.api.KmeerLabRepository
import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

internal class DefaultKmeerLabRepository(
    root: File,
    private val lock: Any,
    private val delivery: Delivery,
    private val io: CoroutineDispatcher,
    private val publishPending: suspend () -> Unit,
    private val rotationDisabled: suspend () -> Unit,
) : KmeerLabRepository {
    private val file = File(root, "kmeer-lab.json")
    private val saved = MutableStateFlow(KmeerLab.fromJson(file.readJson()))
    override val settings = saved.asStateFlow()
    private val pending = MutableStateFlow(hasPendingPublish())
    override val pendingPublish = pending.asStateFlow()

    override suspend fun update(transform: (KmeerLab) -> KmeerLab): Result<KmeerLab> {
        val result = ioResult(io) {
            synchronized(lock) {
                val current = saved.value
                val next = writeLocked(transform)
                val disabled = current.rotation?.enabled == true && next.rotation?.enabled != true
                val hostChanged = next.toHostJson() != current.toHostJson()
                Triple(next, disabled, hostChanged)
            }
        }
        result.getOrNull()?.let { (_, disabled, hostChanged) ->
            if (disabled) rotationDisabled()
            else if (hostChanged) publishPending()
        }
        return result.map { it.first }
    }

    fun writeLocked(transform: (KmeerLab) -> KmeerLab): KmeerLab {
        val current = saved.value
        val next = transform(current).normalized()
        if (next != current) {
            file.writeJson(next.toJson())
            saved.value = next
            refreshPending()
        }
        return next
    }

    /** Called under the same lock as settings writes and bundle delivery. */
    fun refreshPending() {
        pending.value = hasPendingPublish()
    }

    private fun hasPendingPublish() = saved.value.toHostJson().toString() != delivery.publishedKmeerLab()
}
