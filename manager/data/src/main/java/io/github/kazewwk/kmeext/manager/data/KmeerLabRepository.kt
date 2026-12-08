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
                val next = transform(current).normalized()
                val hostChanged = next.copy(rotation = null) != current.copy(rotation = null)
                if (next != current) {
                    file.writeJson(next.toJson())
                    saved.value = next
                    refreshPending()
                }
                next to hostChanged
            }
        }
        if (result.getOrNull()?.second == true) publishPending()
        return result.map { it.first }
    }

    /** Called under the same lock as settings writes and bundle delivery. */
    fun refreshPending() {
        pending.value = hasPendingPublish()
    }

    private fun hasPendingPublish() = saved.value.toHostJson().toString() != delivery.publishedKmeerLab()
}
