package io.github.kazewwk.kmeext.adapter.qq.messages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevokeBufferTest {
    private val key = RevokeKey(1, "peer", "sender", 15, 110, 123)
    private var time = 0L
    private val buffer = RevokeBuffer { time }

    @Test fun expiresWithoutExtendingTheDeadlineOnRepeatedBinding() {
        buffer.remember(key, "中文消息")
        time = RevokeBuffer.KEEP_MS - 1
        buffer.remember(key, "中文消息")
        assertEquals("中文消息", buffer.find(key)?.text)
        assertEquals(RevokeBuffer.KEEP_MS, buffer.nextExpiry())
        time++
        assertNull(buffer.find(key))
        assertNull(buffer.nextExpiry())
    }

    @Test fun capsEntriesAndRequiresAGenuineConversationAndSenderMatch() {
        buffer.remember(key, "first")
        repeat(RevokeBuffer.MAX_ITEMS) { index ->
            buffer.remember(key.copy(id = 1000L + index, sequence = 1000L + index), "new")
        }
        assertNull(buffer.find(key))
        val remaining = key.copy(id = 1000, sequence = 1000)
        assertEquals("new", buffer.find(remaining)?.text)
        assertNull(buffer.find(remaining.copy(peer = "other peer")))
        assertNull(buffer.find(remaining.copy(sender = "other sender")))
        assertNull(buffer.find(remaining.copy(id = 0, time = 124)))
        assertEquals("new", buffer.find(remaining.copy(id = 0))?.text)
    }

    @Test fun nativeSelfRevokeAndMissingIdentityUseOfficialWording() {
        buffer.remember(key, "incoming")
        assertNull(buffer.findPeerRevoke(key, "me", "me", false))
        assertNull(buffer.findPeerRevoke(key, "me", "other", true))
        assertNull(buffer.findPeerRevoke(key, "me", "", false))
        val own = key.copy(sender = "me")
        buffer.remember(own, "outgoing")
        assertNull(buffer.findPeerRevoke(own, "me", "other", false))
        assertEquals("incoming", buffer.findPeerRevoke(key, "me", "other", false)?.text)
    }

    @Test fun lookupDoesNotGuessOnDuplicateSequenceOrUnsupportedConversation() {
        buffer.remember(key, "first")
        buffer.remember(key.copy(id = 22), "second")
        assertNull(buffer.find(key.copy(id = 0)))
        assertEquals("first", buffer.find(key)?.text)
        assertEquals("second", buffer.find(key.copy(id = 22))?.text)
        buffer.remember(key.copy(chatType = 4), "unsupported")
        assertNull(buffer.find(key.copy(chatType = 4)))
    }
}
