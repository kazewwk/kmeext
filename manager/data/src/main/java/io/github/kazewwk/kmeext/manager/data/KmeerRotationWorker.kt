package io.github.kazewwk.kmeext.manager.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.kazewwk.kmeext.manager.api.KmeextManagerProvider
import io.github.kazewwk.kmeext.manager.api.rotationCandidates
import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class KmeerRotationWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val manager = KmeextManagerProvider.get(applicationContext) as DefaultKmeextManager
        // A failed delivery leaves the new scheme selected. Retry delivery before picking again.
        val result = if (runAttemptCount > 0) manager.scheme.publishNow() else manager.rotateTheme()
        return if (result.isSuccess) Result.success() else Result.retry()
    }
}

internal fun observeKmeerRotation(
    context: Context,
    worker: CoroutineScope,
    library: DefaultThemeLibrary,
    schemes: DefaultSchemeRepository,
) {
    worker.launch {
        // Finish loading the catalog before interpreting an empty candidate list.
        library.initialize()
        combine(schemes.kmeerLab.settings, schemes.active, library.themes) { lab, scheme, themes ->
            val rotation = lab.withDefaults().rotation!!
            val count = if (rotation.enabled == true) rotationCandidates(themes, scheme, rotation.scope!!).size else 0
            RotationSchedule(rotation.enabled == true, count >= 3, (rotation.intervalHours ?: 1).coerceIn(1, 72))
        }.distinctUntilChanged().collect { schedule ->
            val work = WorkManager.getInstance(context)
            if (!schedule.enabled || !schedule.eligible) {
                work.cancelUniqueWork(ROTATION_WORK)
                if (schedule.enabled) schemes.kmeerLab.update { current ->
                    val rotation = current.withDefaults().rotation!!
                    val eligible = rotationCandidates(library.themes.value, schemes.active.value, rotation.scope!!).size >= 3
                    if (eligible) current else current.copy(rotation = current.rotation?.copy(enabled = false))
                }
            } else {
                val request = PeriodicWorkRequestBuilder<KmeerRotationWorker>(schedule.hours.toLong(), TimeUnit.HOURS)
                    .setInitialDelay(schedule.hours.toLong(), TimeUnit.HOURS)
                    .build()
                work.enqueueUniquePeriodicWork(ROTATION_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
            }
        }
    }
}

private const val ROTATION_WORK = "kmeer-theme-rotation"
private data class RotationSchedule(val enabled: Boolean, val eligible: Boolean, val hours: Int)
