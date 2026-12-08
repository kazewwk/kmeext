package io.github.kazewwk.kmeext.manager.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.LogEntry
import io.github.kazewwk.kmeext.manager.api.PageDiagnostic
import io.github.kazewwk.kmeext.manager.api.SafeModeState
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

internal data class HostQueryResult(
    val requestedAt: Long,
    val report: HostReport?,
    val logs: List<LogEntry> = emptyList(),
    val diagnostic: PageDiagnostic? = null,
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
        val page = payload.getBundle("diagnostic")
        val modePayload = if (payload.containsKey("hostMode")) payload else page ?: Bundle.EMPTY
        val report = HostReport(
            lastSeen = now,
            loadedBundle = payload.getLong("loadedBundleVersion").takeIf { it > 0 },
            adaptation = if (payload.containsKey("total")) readAdaptation(payload, now) else Adaptation.Unknown,
            safeMode = mode,
            versionCode = payload.getLong("versionCode").takeIf { it > 0 },
            hostMode = modePayload.getString("hostMode")?.take(64),
            transparencyDisabled = modePayload.getBoolean("transparencyDisabled"),
        )
        val logs = payload.getParcelableArrayList<Bundle>("logs").orEmpty().take(64).map {
            readLog(app, it, now)
        }
        val diagnostic = page?.let { runCatching { decodeDiagnostic(it) }.getOrNull() }
        return HostQueryResult(requestedAt, report, logs, diagnostic)
    }

    @Suppress("DEPRECATION")
    private fun decodeDiagnostic(payload: Bundle): PageDiagnostic? {
        val page = payload.getString("page")?.take(128)?.takeIf(String::isNotBlank) ?: return null
        val view = when (payload.getString("view")) {
            "light" -> PageDiagnostic.SnapshotView.LIGHT
            "dark" -> PageDiagnostic.SnapshotView.DARK
            else -> null
        }
        val layers = payload.getParcelableArrayList<Bundle>("layers").orEmpty().take(24).mapNotNull {
            val key = it.getString("key")?.take(40) ?: return@mapNotNull null
            PageDiagnostic.Layer(key, it.getBoolean("mounted"), it.getInt("width").coerceAtLeast(0),
                it.getInt("height").coerceAtLeast(0))
        }
        val skips = payload.getStringArrayList("skips").orEmpty().take(12).map { it.take(256) }
        return PageDiagnostic(page, view, layers, skips, payload.getBoolean("foreground"))
    }

    companion object {
        internal const val ACTION = "io.github.kazewwk.kmeext.action.QUERY_HOST"
        internal const val REQUEST_ID = "requestId"
        internal const val SUCCESS = 1
    }
}
