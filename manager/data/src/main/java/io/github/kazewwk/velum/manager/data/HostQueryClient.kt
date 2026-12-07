package io.github.kazewwk.velum.manager.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.kazewwk.velum.manager.api.Adaptation
import io.github.kazewwk.velum.manager.api.HostApp
import io.github.kazewwk.velum.manager.api.LogEntry
import io.github.kazewwk.velum.manager.api.SafeModeState
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

internal data class HostQueryResult(
    val requestedAt: Long,
    val report: HostReport?,
    val logs: List<LogEntry> = emptyList(),
)

internal class HostQueryClient(private val context: Context, private val timeoutMillis: Long = 2_500) {
    suspend fun query(app: HostApp): HostQueryResult {
        val requestedAt = System.currentTimeMillis()
        val noReply = HostQueryResult(requestedAt, null)
        return withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                val id = UUID.randomUUID().toString()
                val request = Intent(ACTION).setPackage(app.packageName)
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                    .putExtra(REQUEST_ID, id)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (!continuation.isActive) return
                        val extras = getResultExtras(false)
                        val response = if (resultCode == SUCCESS && extras?.getString(REQUEST_ID) == id) {
                            runCatching { decode(app, extras, requestedAt) }.getOrNull()
                        } else null
                        continuation.resume(response ?: noReply)
                    }
                }
                runCatching { context.sendOrderedBroadcast(request, null, receiver, null, 0, null, null) }
                    .onFailure { if (continuation.isActive) continuation.resume(noReply) }
            }
        } ?: noReply
    }

    @Suppress("DEPRECATION")
    private fun decode(app: HostApp, payload: Bundle, requestedAt: Long): HostQueryResult {
        val now = System.currentTimeMillis()
        val level = SafeModeState.Level.valueOf(requireNotNull(payload.getString("safeMode")))
        val mode = if (level == SafeModeState.Level.NORMAL) SafeModeState.Normal
            else SafeModeState(level, null, payload.getLong("sinceMillis", now))
        val report = HostReport(
            lastSeen = now,
            loadedBundle = payload.getLong("loadedBundleVersion").takeIf { it > 0 },
            adaptation = if (payload.containsKey("total")) readAdaptation(payload, now) else Adaptation.Unknown,
            safeMode = mode,
            versionCode = payload.getLong("versionCode").takeIf { it > 0 },
        )
        val logs = payload.getParcelableArrayList<Bundle>("logs").orEmpty().take(64).map {
            readLog(app, it, now)
        }
        return HostQueryResult(requestedAt, report, logs)
    }

    companion object {
        internal const val ACTION = "io.github.kazewwk.velum.action.QUERY_HOST"
        internal const val REQUEST_ID = "requestId"
        internal const val SUCCESS = 1
    }
}
