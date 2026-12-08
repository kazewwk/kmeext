package io.github.kazewwk.kmeext.manager.data

import io.github.kazewwk.kmeext.manager.api.KmeerLabItem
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
            synchronized(lock) { updateLocked(transform) }
        }
        if (result.getOrNull()?.second == true) publishPending()
        return result.map { it.first }
    }

    /** The scheme switch holds the lock and handles live publication of both changes. */
    fun reset(items: List<KmeerLabItem>): Boolean = updateLocked { current ->
        items.fold(current) { lab, item -> item.clear(lab) }
    }.second

    private fun updateLocked(transform: (KmeerLab) -> KmeerLab): Pair<KmeerLab, Boolean> {
        val current = saved.value
        val next = transform(current).normalized()
        if (next == current) return current to false
        file.writeJson(next.toJson())
        saved.value = next
        refreshPending()
        return next to true
    }

    /** Called under the same lock as settings writes and bundle delivery. */
    fun refreshPending() {
        pending.value = hasPendingPublish()
    }

    private fun hasPendingPublish() = saved.value.toJson().toString() != delivery.publishedKmeerLab()
}
