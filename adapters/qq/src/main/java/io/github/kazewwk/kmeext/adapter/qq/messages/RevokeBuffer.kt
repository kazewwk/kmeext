// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq.messages

internal data class RevokeKey(
    val chatType: Int,
    val peer: String,
    val sender: String,
    val id: Long,
    val sequence: Long,
    val time: Long,
) {
    fun isValid() = chatType in 1..2 && peer.isNotBlank() && sender.isNotBlank() &&
        (id > 0 || sequence > 0 && time > 0)
}

internal class RevokeBuffer(private val now: () -> Long) {
    data class Content(val text: String, val expires: Long)

    private val entries = LinkedHashMap<RevokeKey, Content>()

    @Synchronized
    fun remember(key: RevokeKey, text: String) {
        if (!key.isValid() || text.isBlank() || text.length > MAX_TEXT) return
        val time = now()
        prune(time)
        val deadline = entries[key]?.expires ?: (time + KEEP_MS)
        entries[key] = Content(text, deadline)
        if (entries.size > MAX_ITEMS) entries.remove(entries.keys.first())
    }

    fun findPeerRevoke(key: RevokeKey, account: String, operator: String, isSelf: Boolean): Content? =
        if (isSelf || operator.isBlank() || operator == account || key.sender == account) null else find(key)

    @Synchronized
    fun find(key: RevokeKey): Content? {
        if (!key.isValid()) return null
        prune(now())
        val candidates = entries.entries.asSequence().filter { (cached, _) ->
            cached.chatType == key.chatType && cached.peer == key.peer && cached.sender == key.sender
        }
        val exact = candidates.filter { (cached, _) -> key.id > 0 && cached.id == key.id }.toList()
        if (exact.isNotEmpty()) return exact.singleOrNull()?.value
        if (key.sequence <= 0 || key.time <= 0) return null
        return candidates.filter { (cached, _) -> cached.sequence == key.sequence && cached.time == key.time }
            .toList().singleOrNull()?.value
    }

    @Synchronized
    fun nextExpiry(): Long? {
        prune(now())
        return entries.values.minOfOrNull(Content::expires)
    }

    @Synchronized
    fun clear() = entries.clear()

    private fun prune(time: Long) {
        entries.entries.removeAll { it.value.expires <= time }
    }

    companion object {
        const val KEEP_MS = 10 * 60 * 1000L
        const val MAX_ITEMS = 500
        private const val MAX_TEXT = 8192
    }
}
