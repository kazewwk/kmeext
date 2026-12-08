package io.github.kazewwk.kmeext.adapter.qq.messages

/** Owns all per-account hooks and releases a partially installed session on failure. */
internal class RevokeSession<R : AutoCloseable> {
    @Volatile private var active: Pair<String, R>? = null

    fun sync(enabled: Boolean, supported: Boolean, safeMode: Boolean, account: String?, open: (String) -> R?) {
        val next = account?.takeIf { enabled && supported && !safeMode && it.isNotBlank() }
        if (next == active?.first) return
        close()
        if (next != null) open(next)?.let { active = next to it }
    }

    fun current(account: String?): R? = active?.takeIf { it.first == account }?.second

    fun close() {
        val previous = active
        active = null
        previous?.second?.close()
    }
}
