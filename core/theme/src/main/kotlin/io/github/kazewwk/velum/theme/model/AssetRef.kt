package io.github.kazewwk.velum.theme.model

/** Resolution-specific paths. A single path fills all three slots. */
data class AssetRef(val hd: String? = null, val fhd: String? = null, val qhd: String? = null) {
    constructor(path: String) : this(path, path, path)

    val paths: List<String> get() = listOfNotNull(hd, fhd, qhd).distinct()

    fun select(shortEdgePx: Int): String? {
        val preferred = when {
            shortEdgePx <= 720 -> hd
            shortEdgePx <= 1080 -> fhd
            else -> qhd
        }
        return preferred ?: qhd ?: fhd ?: hd
    }
}

enum class VisualState(val key: String) {
    NORMAL("normal"), PRESSED("pressed"), SELECTED("selected"), DISABLED("disabled"),
}

data class StateValue<out T>(
    val normal: T? = null,
    val pressed: T? = null,
    val selected: T? = null,
    val disabled: T? = null,
) {
    operator fun get(state: VisualState): T? = when (state) {
        VisualState.NORMAL -> normal
        VisualState.PRESSED -> pressed ?: normal
        VisualState.SELECTED -> selected ?: normal
        VisualState.DISABLED -> disabled ?: normal
    }
}

sealed interface IconSpec {
    data class Image(val src: AssetRef) : IconSpec
    data class Tint(val color: StateValue<ThemeColor>) : IconSpec
    data class States(val values: StateValue<IconSpec>) : IconSpec
    data object None : IconSpec

    fun forState(state: VisualState): IconSpec? = when (this) {
        is States -> values[state]
        else -> this
    }
}

object IconKeys {
    val STANDARD: Set<String> = setOf(
        "titleBar.back", "titleBar.backUnread", "titleBar.menu", "titleBar.search", "titleBar.add",
        "titleBar.logo", "titleBar.avatarFrame",
        "tab.message", "tab.contacts", "tab.discover", "tab.me", "tab.channel", "tab.video",
        "popup.groupChat", "popup.addFriend", "popup.scan", "popup.fileTransfer", "popup.pay",
        "list.pinned", "list.unreadDot", "list.muted",
        "chatStatus.online", "chatStatus.away", "chatStatus.busy", "chatStatus.dnd", "chatStatus.qme",
        "chatStatus.listening", "chatStatus.typing", "chatStatus.other",
        "chatTips.unread", "chatTips.newMessage",
        "input.voice", "input.album", "input.camera", "input.redPacket", "input.emoji", "input.more",
        "input.send", "input.panel",
        "drawer.settings", "drawer.help", "drawer.groups", "drawer.wallet", "drawer.files", "drawer.favorites",
        "drawer.scan", "drawer.checkIn", "drawer.checkedIn", "drawer.avatarFrame", "drawer.back",
        "contacts.newFriend", "contacts.groupNotice", "contacts.arrow",
        "settings.arrow", "settings.avatarFrame", "secondary.left", "secondary.right", "dialog.close",
    )

    private val adapterKey = Regex("(?:panel|settings\\.item)\\.[A-Za-z0-9_-]+")

    fun isKnown(key: String): Boolean = key in STANDARD || adapterKey.matches(key)
}
