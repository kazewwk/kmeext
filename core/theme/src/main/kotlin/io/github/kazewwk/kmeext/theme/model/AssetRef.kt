package io.github.kazewwk.kmeext.theme.model

enum class AssetTier(val key: String) { HD("hd"), FHD("fhd"), QHD("qhd") }

/** Resolution-specific paths. A single path fills all three slots. */
data class AssetRef(
    val hd: String? = null,
    val fhd: String? = null,
    val qhd: String? = null,
    val preferred: AssetTier? = null,
) {
    constructor(path: String) : this(path, path, path)

    val paths: List<String> get() = listOfNotNull(hd, fhd, qhd).distinct()

    fun select(shortEdgePx: Int): String? {
        val tier = preferred ?: when {
            shortEdgePx <= 720 -> AssetTier.HD
            shortEdgePx <= 1080 -> AssetTier.FHD
            else -> AssetTier.QHD
        }
        val path = when (tier) {
            AssetTier.HD -> hd
            AssetTier.FHD -> fhd
            AssetTier.QHD -> qhd
        }
        return path ?: qhd ?: fhd ?: hd
    }
}

enum class VisualState(val key: String) {
    NORMAL("normal"), PRESSED("pressed"), SELECTED("selected"), DISABLED("disabled"),
    FOCUSED("focused"), WINDOW_FOCUSED("windowFocused"), ENABLED_FOCUSED("enabledFocused"),
}

data class StateValue<out T>(
    val normal: T? = null,
    val pressed: T? = null,
    val selected: T? = null,
    val disabled: T? = null,
    val focused: T? = null,
    val windowFocused: T? = null,
    val enabledFocused: T? = null,
) {
    val hasVariants: Boolean get() =
        pressed != null || selected != null || disabled != null ||
            focused != null || windowFocused != null || enabledFocused != null

    internal val variants: List<T> get() =
        listOfNotNull(normal, pressed, selected, disabled, focused, windowFocused, enabledFocused)

    internal fun <R> map(transform: (T) -> R): StateValue<R> = StateValue(
        normal?.let(transform), pressed?.let(transform), selected?.let(transform), disabled?.let(transform),
        focused?.let(transform), windowFocused?.let(transform), enabledFocused?.let(transform),
    )

    operator fun get(state: VisualState): T? = when (state) {
        VisualState.NORMAL -> normal
        VisualState.PRESSED -> pressed ?: normal
        VisualState.SELECTED -> selected ?: normal
        VisualState.DISABLED -> disabled ?: normal
        VisualState.FOCUSED -> focused ?: normal
        VisualState.WINDOW_FOCUSED -> windowFocused ?: normal
        VisualState.ENABLED_FOCUSED -> enabledFocused ?: focused ?: normal
    }
}

sealed interface IconSpec {
    data class Image(val src: AssetRef, val tintable: Boolean = false) : IconSpec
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
        "titleBar.logo", "titleBar.avatarFrame", "titleBar.user",
        "homeHeader.avatarFrame", "homeHeader.avatarForeground", "homeHeader.controlsCard",
        "homeHeader.messageBox", "homeHeader.messageBoxCard", "homeHeader.messageBoxUnread", "homeHeader.profileCard",
        "tab.message", "tab.contacts", "tab.discover", "tab.me", "tab.channel", "tab.video", "tab.search",
        "tab.expandFlan", "tab.flanMessage", "tab.flanContacts", "tab.flanDiscover",
        "tab.flanModule", "tab.flanSettings", "tab.sweetBackground",
        "popup.groupChat", "popup.addFriend", "popup.scan", "popup.fileTransfer", "popup.pay",
        "list.pinned", "list.unreadDot", "list.muted",
        "chatStatus.online", "chatStatus.away", "chatStatus.busy", "chatStatus.dnd", "chatStatus.qme",
        "chatStatus.listening", "chatStatus.typing", "chatStatus.other",
        "chatTips.unread", "chatTips.newMessage",
        "input.voice", "input.album", "input.camera", "input.redPacket", "input.emoji", "input.more",
        "input.send", "input.panel",
        "drawer.settings", "drawer.help", "drawer.groups", "drawer.wallet", "drawer.files", "drawer.favorites",
        "drawer.scan", "drawer.checkIn", "drawer.checkedIn", "drawer.avatarFrame", "drawer.back", "contacts.newFriend",
        "contacts.groupNotice", "contacts.arrow", "contacts.tag", "contacts.officialAccounts", "discover.channels",
        "discover.live", "discover.shake", "discover.miniPrograms", "profile.services", "profile.qr",
        "drawer.footerAvatarFrame", "drawer.lab", "drawer.mod", "drawer.modTop", "drawer.section",
        "settings.arrow", "settings.avatarFrame", "secondary.left", "secondary.right", "dialog.close",
        "list.unpinned", "list.expand", "list.collapse", "list.expandBottom", "list.unreadDotActive",
        "tab.expand", "drawer.expand", "drawer.refresh", "homeHeader.fold",
        "drawer.helpArrow", "drawer.walletArrow", "drawer.groupsArrow", "drawer.favoritesArrow", "drawer.filesArrow",
    )

    private val adapterKey = Regex("(?:panel|settings\\.item)\\.[A-Za-z0-9_-]+")

    fun isKnown(key: String): Boolean = key in STANDARD || adapterKey.matches(key)
}
