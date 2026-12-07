package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.kazewwk.kmeext.manager.api.KmeextManagerProvider
import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class KmeerRotationWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val manager = KmeextManagerProvider.get(applicationContext) as DefaultKmeextManager
        return if (manager.rotateTheme(retry = runAttemptCount > 0).isSuccess) Result.success() else Result.retry()
    }
}

internal fun observeKmeerRotation(
    context: Context,
    worker: CoroutineScope,
    library: DefaultThemeLibrary,
    schemes: DefaultSchemeRepository,
) {
    worker.launch {
        combine(schemes.kmeerLab.settings, schemes.rotationStatus) { lab, status ->
            val rotation = lab.withDefaults().rotation!!
            val count = status.candidates[rotation.scope].orEmpty().size
            RotationSchedule(rotation.enabled == true, count >= 3, (rotation.intervalHours ?: 1).coerceIn(1, 72), status.candidates.isNotEmpty())
        }.distinctUntilChanged().collect { schedule ->
            // An empty catalog of candidate sets means the repository has not performed its first check.
            if (!schedule.ready) return@collect
            if (schedule.enabled && !schedule.eligible) schemes.kmeerLab.update { current ->
                val rotation = current.withDefaults().rotation!!
                val eligible = schemes.rotationStatus.value.candidates[rotation.scope].orEmpty().size >= 3
                if (eligible) current else current.copy(rotation = current.rotation?.copy(enabled = false))
            }
            synchronized(library.lock) {
                val current = schemes.kmeerLab.settings.value.withDefaults().rotation!!
                val eligible = schemes.rotationStatus.value.candidates[current.scope].orEmpty().size >= 3
                val work = WorkManager.getInstance(context)
                val minutes = rotationDelayMinutes(current, eligible)
                if (minutes == null) {
                    work.cancelUniqueWork(ROTATION_WORK)
                } else {
                    val request = PeriodicWorkRequestBuilder<KmeerRotationWorker>(minutes, TimeUnit.MINUTES)
                        .setInitialDelay(minutes, TimeUnit.MINUTES)
                        .build()
                    work.enqueueUniquePeriodicWork(ROTATION_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
                }
            }
        }
    }
}

internal fun rotationDelayMinutes(rotation: KmeerLab.Rotation, eligible: Boolean): Long? =
    if (rotation.enabled == true && eligible) (rotation.intervalHours ?: 1).coerceIn(1, 72) * 60L else null

internal const val ROTATION_WORK = "kmeer-theme-rotation"
private data class RotationSchedule(val enabled: Boolean, val eligible: Boolean, val hours: Int, val ready: Boolean)
