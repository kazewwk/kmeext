package io.github.kazewwk.kmeext.adapter.qq.messages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevokeSessionTest {
    private val key = RevokeKey(1, "peer", "sender", 15, 110, 123)
    private val calls = mutableListOf<String>()
    private val sessions = RevokeSession<Observer>()

    private inner class Observer(private val account: String) : AutoCloseable {
        val cache = RevokeBuffer { 0L }
        override fun close() {
            calls += "close $account"
            cache.clear()
        }
    }

    private fun bind(account: String): Observer {
        calls += "open $account"
        return Observer(account)
    }

    @Test fun disabledMissingFinderAndSafeModeNeverInstallHooks() {
        sessions.sync(false, true, false, "first", ::bind)
        sessions.sync(true, false, false, "first", ::bind)
        sessions.sync(true, true, true, "first", ::bind)
        sessions.sync(true, true, false, null, ::bind)
        assertEquals(emptyList<String>(), calls)
        assertNull(sessions.current("first"))
    }

    @Test fun switchingAccountsClosesTheOldListenersAndClearsTheirMessages() {
        sessions.sync(true, true, false, "first", ::bind)
        val first = checkNotNull(sessions.current("first"))
        first.cache.remember(key, "private")
        sessions.sync(true, true, false, "first", ::bind)
        assertNull(sessions.current("second"))
        sessions.sync(true, true, false, "second", ::bind)
        assertNull(sessions.current("first"))
        assertNull(first.cache.find(key))
        val second = checkNotNull(sessions.current("second"))
        assertNull(second.cache.find(key))
        second.cache.remember(key, "second")
        sessions.sync(false, true, false, "second", ::bind)
        assertNull(second.cache.find(key))
        assertEquals(listOf("open first", "close first", "open second", "close second"), calls)
    }

    @Test fun failedBindingKeepsTheOfficialRenderingPath() {
        sessions.sync(true, true, false, "first", ::bind)
        val original = "原生灰条"
        sessions.sync(true, true, false, "second") { null }
        val result = sessions.current("second")?.cache?.find(key)?.text ?: original
        assertEquals(original, result)
        assertEquals(listOf("open first", "close first"), calls)
    }
}
