package io.github.kazewwk.kmeext.engine

import android.content.ContentProviderClient
import android.content.Context
import android.net.Uri
import android.os.RemoteException
import android.os.SystemClock

/** A process-wide decision shared by status reporting and legacy delivery. */
class HostProvider internal constructor(
    private val resolve: () -> Boolean,
    private val acquire: () -> ContentProviderClient?,
    private val now: () -> Long,
) {
    @Suppress("DEPRECATION")
    constructor(context: Context) : this(
        { context.packageManager.resolveContentProvider(AUTHORITY, 0) != null },
        { context.contentResolver.acquireUnstableContentProviderClient(AUTHORITY) },
        SystemClock::elapsedRealtime,
    )

    private enum class State { UNCHECKED, REACHABLE, BLOCKED }
    private var state = State.UNCHECKED
    private var lastFailure = 0L

    @Synchronized fun onForeground(): Boolean {
        if (state != State.BLOCKED || now() - lastFailure < RETRY_MILLIS) return false
        preflight()
        return state == State.REACHABLE
    }

    private fun preflight() {
        if (runCatching(resolve).getOrDefault(false)) state = State.REACHABLE
        else block()
    }

    @Synchronized private fun block() {
        lastFailure = now()
        state = State.BLOCKED
    }

    @Synchronized private fun client(): ContentProviderClient? {
        if (state == State.UNCHECKED) preflight()
        if (state != State.REACHABLE) return null
        return runCatching(acquire).getOrNull() ?: run {
            block()
            null
        }
    }

    fun <T> use(operation: (ContentProviderClient) -> T): T? {
        val client = client() ?: return null
        return client.use {
            try {
                operation(it)
            } catch (_: RemoteException) {
                block()
                null
            } catch (_: SecurityException) {
                block()
                null
            }
        }
    }

    companion object {
        const val AUTHORITY = "io.github.kazewwk.kmeext.status"
        val URI: Uri = Uri.parse("content://$AUTHORITY")
        internal const val RETRY_MILLIS = 10 * 60 * 1000L
    }
}
