package io.github.kazewwk.kmeext.adapter.wechat

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.ConversationViews
import io.github.kazewwk.kmeext.engine.IconTarget
import java.lang.reflect.Modifier
import java.util.Locale

internal const val NEAT_TEXT = "$WECHAT.ui.widget.MMNeat7extView"
internal const val UNMEASURED_TEXT = "$WECHAT.ui.base.NoMeasuredTextView"
internal const val TAB_ICON = "$WECHAT.ui.TabIconView"
private const val ACTION_BAR = "androidx.appcompat.widget.ActionBarContainer"
private const val TOOLBAR = "androidx.appcompat.widget.Toolbar"

internal fun View.tree(): Sequence<View> = sequence {
    val pending = ArrayDeque<View>()
    pending.add(this@tree)
    while (pending.isNotEmpty()) {
        val view = pending.removeLast()
        yield(view)
        if (view is ViewGroup) {
            for (index in view.childCount - 1 downTo 0) pending.add(view.getChildAt(index))
        }
    }
}

internal fun Any.hierarchy() = generateSequence<Class<*>>(javaClass) { it.superclass }
internal fun Any.isHostType(name: String) = hierarchy().any { it.name == name }

internal fun Context.activity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        val base = context.baseContext ?: return null
        if (base === context) return null
        context = base
    }
    return null
}

internal fun View.entryName(resource: Int = id): String? =
    if (resource != -1 && resource ushr 24 != 0) runCatching { resources.getResourceEntryName(resource) }.getOrNull() else null

internal fun Any?.holderView(): View? {
    if (this is View) return this
    if (this == null) return null
    (runCatching { javaClass.getField("itemView").get(this) }.getOrNull() as? View)?.let { return it }
    for (type in hierarchy()) {
        val root = type.declaredFields.singleOrNull {
            it.type == View::class.java && Modifier.isFinal(it.modifiers) && !Modifier.isStatic(it.modifiers)
        } ?: continue
        return root.apply { isAccessible = true }.get(this) as? View
    }
    return null
}

internal fun View.semanticName(source: String? = null) =
    listOfNotNull(entryName(), source, contentDescription?.toString()).joinToString(" ").lowercase(Locale.ROOT)

internal fun View.isShownWithin(root: View): Boolean {
    var node: View? = this
    while (node != null) {
        if (node.visibility != View.VISIBLE) return false
        if (node === root) return true
        node = node.parent as? View
    }
    return false
}

internal class WechatViews(private val sourceName: (View) -> String?) {
    val tabKeys = listOf("tab.message", "tab.contacts", "tab.discover", "tab.me")

    fun title(root: View): View? = title(root, "main")

    fun title(root: View, page: String): View? {
        val bars = root.tree().filter { parent ->
            parent.isShownWithin(root) && parent.isHostType(ACTION_BAR)
        }.mapNotNull { parent ->
            parent.tree().drop(1).firstOrNull { it.isShownWithin(parent) &&
                (it.isHostType(TOOLBAR) || it.entryName() in setOf("action_bar", "action_context_bar") ||
                    it.id == 0x7f0a00ce && it.entryName() == "ef" ||
                    it.id == 0x7f0a00ee && it.entryName() == "f3")
            }
        }.toList().ifEmpty {
            root.tree().filter { it.isHostType(TOOLBAR) && it.isShownWithin(root) }.toList()
        }
        return when (page) {
            "chat" -> bars.lastOrNull { titleIcons(it, page).any { icon -> icon.key == "titleBar.back" } }
                ?: bars.lastOrNull()
            "profile" -> bars.lastOrNull { toolbar -> toolbar.tree().any { view ->
                view.isShownWithin(toolbar) && (view is TextView && view.text.isNotBlank() ||
                    view is ImageView && view.drawable != null && !view.contentDescription.isNullOrBlank())
            } }
            else -> bars.lastOrNull()
        }
    }

    fun titleContainers(title: View): List<View> {
        val path = generateSequence(title.parent as? View) { it.parent as? View }.toList()
        val container = path.indexOfFirst { it.isHostType(ACTION_BAR) }
        return if (container >= 0) path.take(container + 1) else emptyList()
    }

    fun profileList(root: View): ViewGroup? = root.tree().filterIsInstance<ViewGroup>().firstOrNull {
        it.id == android.R.id.list && it.isShownWithin(root)
    }

    fun pageList(root: View, page: String): ViewGroup? = root.tree().filterIsInstance<ViewGroup>().firstOrNull {
        it.isShownWithin(root) && when (page) {
            "main" -> it.isHostType(CONVERSATIONS) || it.isHostType(CONVERSATIONS_RECYCLER)
            "chat" -> it.isHostType(CHAT_LIST)
            "contacts" -> it is AbsListView || it.isHostType(CONTACTS_LIST) || it.id == android.R.id.list
            "discover", "profile", "settings" -> it is AbsListView || it.id == android.R.id.list
            else -> false
        }
    }

    fun scrollingList(list: ViewGroup): ViewGroup? = list.tree().filterIsInstance<ViewGroup>().firstOrNull {
        it.isShownWithin(list) && (it is AbsListView || it.isHostType(RECYCLER_VIEW) || it.isHostType(CONTACTS_LIST))
    }

    fun backdropContainers(root: View, page: String, list: ViewGroup?): List<View> {
        val content = root.findViewById<ViewGroup>(android.R.id.content) ?: return emptyList()
        val anchor = when (page) {
            "chat" -> root.tree().firstOrNull {
                it.isShownWithin(root) && (it.isHostType(CHAT_CONTENT) || it.isHostType(CHAT_LIST))
            }
            in WechatRules.tabPages -> root.tree().firstOrNull {
                it.isShownWithin(root) && (it.isHostType(WX_PAGER) || it.isHostType(MAIN_UI))
            }
            else -> null
        } ?: return emptyList()
        fun path(view: View) = generateSequence(view) { it.parent as? View }.takeWhile { it !== content }
        // Restrict background suppression to the active content path. Toolbars, rows,
        // click targets and inactive tabs keep their own drawables.
        return (path(anchor) + list?.takeIf { it.isShownWithin(content) }?.let(::path).orEmpty())
            .filter { it is ViewGroup && it.isShownWithin(content) }.distinct().toList() +
            if (page == "main") root.tree().filter { it.isHostType(GRADIENT_BG) && (it.parent as? View)?.isHostType(MAIN_UI) == true }
                .toList() else emptyList()
    }

    fun avatars(root: View): List<ImageView> = root.tree().filterIsInstance<ImageView>().filter {
        it.entryName() in setOf("avatar_iv", "chatting_avatar_iv", "head_img", "head_image", "avatar") ||
            it.isHostType("$WECHAT.ui.widget.AvatarImageView") ||
            it.id == 0x7f0a1728 && it.entryName() == "cki" ||
            it.id == 0x7f0a16b1 && it.entryName() == "cip"
    }.toList()

    fun rowAvatars(root: View, page: String): List<ImageView> {
        val known = avatars(root).filter { it.isShownWithin(root) }
        if (known.isNotEmpty()) return known
        if (page !in setOf("main", "chat", "profile")) return emptyList()
        val density = root.resources.displayMetrics.density
        return root.tree().filterIsInstance<ImageView>().singleOrNull { image ->
            image.isShownWithin(root) && image.drawable != null && image.width > 0 &&
                kotlin.math.abs(image.width - image.height) <= density * 2 &&
                image.width / density in (if (page == "profile") 56f..80f else 36f..52f)
        }?.let(::listOf).orEmpty()
    }

    fun chatTimestamps(list: View): Sequence<TextView> = list.tree().filterIsInstance<TextView>().filter { label ->
        label.isShownWithin(list) && (label.entryName() in CHAT_TIME_IDS || label.id == 0x7f0a0fee ||
            label.parent === list && label.gravity and android.view.Gravity.HORIZONTAL_GRAVITY_MASK ==
                android.view.Gravity.CENTER_HORIZONTAL && label.text.isNotBlank())
    }

    fun hasAvatarAccessory(avatar: ImageView): Boolean {
        val parent = avatar.parent as? ViewGroup ?: return false
        if (avatar.foreground != null) return true
        return parent.tree().filterIsInstance<ImageView>().any { image ->
            image !== avatar && image.isShownWithin(parent) && image.drawable != null &&
                (image.semanticName(sourceName(image)).contains("pendant") ||
                    image.semanticName(sourceName(image)).contains("avatar_frame"))
        }
    }

    fun tabs(root: View) = root.tree().filterIsInstance<ViewGroup>().firstOrNull {
        it.isHostType(BOTTOM_TAB) && it.isShownWithin(root)
    }

    data class TabItem(val index: Int, val container: View, val icon: ImageView, val label: TextView?) {
        val page get() = WechatRules.tabPages[index]
    }

    fun tabItems(bar: ViewGroup): List<TabItem> = bar.tree().filterIsInstance<ImageView>()
        .filter { it.isHostType(TAB_ICON) && it.isShownWithin(bar) }
        .mapNotNull { icon ->
            // LauncherUIBottomTabView tags each clickable item with the index passed to its click listener.
            val item = generateSequence(icon.parent as? View) { it.parent as? View }.takeWhile { it !== bar }
                .firstOrNull { it.isClickable && (it.tag as? Int) in tabKeys.indices } ?: return@mapNotNull null
            val labels = item.tree().filterIsInstance<TextView>().filter { it.isShownWithin(item) }.toList()
            val label = labels.firstOrNull { it.entryName() == "icon_tv" || it.id == 0x7f0a38e6 }
                ?: labels.singleOrNull { it.text.any(Char::isLetter) }
            TabItem(item.tag as Int, item, icon, label)
        }
        .groupBy(TabItem::index).values.mapNotNull { it.singleOrNull() }

    fun tabStrip(bar: ViewGroup, items: List<TabItem>): View? =
        (0 until bar.childCount).asSequence().map(bar::getChildAt).firstOrNull { strip ->
            items.size == tabKeys.size && strip is android.widget.LinearLayout &&
                strip.background is android.graphics.drawable.ColorDrawable &&
                items.all { it.container.isShownWithin(strip) }
        }

    fun footer(root: View) = root.tree().filterIsInstance<ViewGroup>().firstOrNull {
        it.isHostType(CHAT_FOOTER) && it.isShownWithin(root)
    }

    fun edit(footer: ViewGroup) = footer.tree().filterIsInstance<EditText>().firstOrNull { it.isShownWithin(footer) }

    fun send(footer: ViewGroup) = footer.tree().filterIsInstance<TextView>().firstOrNull {
        it !is EditText && (it.semanticName().contains("send") || it.text.toString() in setOf("发送", "Send", "傳送"))
    }

    fun titleIcons(title: View, page: String): List<IconTarget> = title.tree().filterIsInstance<ImageView>()
        .filter { it.isShownWithin(title) }
        .mapNotNull { view ->
            val identities = listOfNotNull(view.entryName(), sourceName(view))
            val role = identifiedRole(identities, ::titleResource) { titleDescription(view.description()) }
            val key = when (role) {
                "back" -> if (page in WechatRules.tabPages || page == "chat") "titleBar.back" else "secondary.left"
                "search" -> "titleBar.search".takeIf { page in WechatRules.tabPages || page == "chat" }
                "add" -> "titleBar.add".takeIf { page in WechatRules.tabPages }
                "menu" -> "titleBar.menu".takeIf { page in WechatRules.tabPages || page == "chat" }
                else -> null
            }
            key?.let { IconTarget(it, view, fitOriginal = true) }
        }.toList()

    fun inputIcons(footer: ViewGroup): List<IconTarget> = footer.tree().filterIsInstance<ImageView>()
        .filter { it.isShownWithin(footer) }
        .mapNotNull { view ->
            // 8.0.80 initializes these exact ChatFooter button IDs, including when emoji switches to a keyboard.
            val control = if (footer.isHostType(CHAT_FOOTER)) when (view.id to view.entryName()) {
                0x7f0a0f5f to "bjz" -> "input.more"
                0x7f0a10a5 to "bqr" -> "input.emoji"
                0x7f0a1066 to "bpe" -> "input.voice"
                else -> null
            } else null
            val role = control ?: identifiedRole(listOfNotNull(view.entryName(), sourceName(view)), ::inputResource) {
                when (view.description()) {
                    "相册", "相簿", "album" -> "input.album"
                    "拍摄", "拍攝", "拍照", "camera" -> "input.camera"
                    "红包", "紅包", "red packet" -> "input.redPacket"
                    "文件", "file" -> "panel.file"
                    "表情", "emoji", "smiley" -> "input.emoji"
                    "语音", "語音", "voice", "keyboard" -> "input.voice"
                    "更多", "加号", "加號", "more", "add" -> "input.more"
                    "发送", "傳送", "send" -> "input.send"
                    else -> null
                }
            }
            role?.let { IconTarget(it, view, fitOriginal = true) }
        }.toList()

    private fun identifiedRole(names: List<String>, resource: (String) -> String?, fallback: () -> String?): String? {
        val roles = names.mapNotNull { resource(it.lowercase(Locale.ROOT)) }.distinct()
        return if (roles.isEmpty()) fallback() else roles.singleOrNull()
    }

    private companion object {
        val CHAT_TIME_IDS = setOf("chatting_time_tv", "chatting_item_time",
            "chatting_item_system_msg_tv", "chatting_item_tip_tv", "chatting_tip_tv")
    }

    private fun View.description() = contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT)

    private fun titleResource(name: String): String? = when {
        name in setOf("back", "up", "up_indicator", "action_bar_up", "action_bar_back") ||
            name.startsWith("actionbar_") && name.endsWith("_back") -> "back"
        name in setOf("search", "action_bar_search", "icons_outlined_search") ||
            name.startsWith("actionbar_") && name.endsWith("_search") -> "search"
        name in setOf("action_bar_add", "icons_outlined_add") ||
            name.startsWith("actionbar_") && name.endsWith("_add") -> "add"
        name in setOf("actionbar_menu_list_icon", "action_bar_menu", "icons_outlined_more") ||
            name.startsWith("actionbar_") && name.endsWith("_more") -> "menu"
        else -> null
    }

    private fun titleDescription(name: String?): String? = when (name) {
        "返回", "back", "navigate up" -> "back"
        "搜索", "搜尋", "search" -> "search"
        "添加", "新增", "add" -> "add"
        "更多", "more", "聊天信息", "聊天資訊", "chat info" -> "menu"
        else -> null
    }

    private fun inputResource(name: String): String? = when (name) {
        "panel_icon_pic" -> "input.album"
        "panel_icon_camera" -> "input.camera"
        "panel_icon_luckymoney" -> "input.redPacket"
        "panel_icon_file_explorer" -> "panel.file"
        "chat_emoji_button", "chatting_setmode_smiley_btn", "icons_outlined_emoji" -> "input.emoji"
        "chat_plus_btn", "chatting_attach_btn", "icons_outlined_add2", "icons_outlined_add_circle" -> "input.more"
        "chat_left_side_audio_btn", "chatting_setmode_voice_btn", "icons_outlined_voice" -> "input.voice"
        "chatting_send_btn", "icons_outlined_send" -> "input.send"
        else -> null
    }

    fun conversation(row: View): ConversationViews {
        val labels = row.tree().filterIsInstance<TextView>().filter {
            it.isShownWithin(row) && it.text.isNotBlank()
        }.toList()
        val pinned = labels.firstOrNull { it.semanticName().matchesAny("pinned", "sticky", "置顶", "置頂") ||
            it.text.toString() in setOf("置顶", "置頂", "Pinned") }
        val badge = labels.firstOrNull { it.semanticName().matchesAny("unread", "badge", "未读", "未讀") }
            ?: labels.firstOrNull { it.text.toString().matches(Regex("[0-9]{1,3}\\+?")) && it.background != null }
        val time = labels.firstOrNull { it.semanticName().matchesAny("timestamp", "time", "时间", "時間") }
            ?: labels.firstOrNull { it.text.toString().matches(Regex("(?:[^:]{0,8} )?[0-9]{1,2}:[0-9]{2}(?: [AP]M)?")) }
        val body = labels - listOfNotNull(pinned, badge, time).toSet()
        val title = body.firstOrNull { it.semanticName().matchesAny("nickname", "title", "name") }
            ?: body.maxByOrNull(TextView::getTextSize)
        val subtitle = body.firstOrNull { it !== title }
        val hasCustomLabels = row.tree().any { it.isHostType(UNMEASURED_TEXT) && it.isShownWithin(row) }
        return ConversationViews(row, title = title.takeUnless { hasCustomLabels }, time = time,
            subtitle = subtitle.takeUnless { hasCustomLabels }, content = subtitle.takeIf { hasCustomLabels },
            badge = badge, pinnedTag = pinned)
    }

    fun rowIcons(row: View, page: String): List<IconTarget> = row.tree().filterIsInstance<ImageView>().mapNotNull { view ->
        val name = view.semanticName(sourceName(view))
        val atStart = if (page !in setOf("contacts", "profile", "discover")) false
        else if (row.width > 0 && view.width > 0) {
            val origin = IntArray(2).also(row::getLocationInWindow)[0]
            val center = IntArray(2).also(view::getLocationInWindow)[0] - origin + view.width / 2
            if (row.layoutDirection == View.LAYOUT_DIRECTION_RTL) center > row.width / 2 else center < row.width / 2
        } else view.entryName() in setOf("icon", "preference_icon", "icon_iv")
        val key = when (page) {
            "main" -> when {
                name.matchesAny("unread", "red_dot", "未读", "未讀") -> "list.unreadDot"
                name.matchesAny("mute", "免打扰", "免打擾") -> "list.muted"
                name.matchesAny("pinned", "sticky", "置顶", "置頂") -> "list.pinned"
                else -> null
            }
            "contacts" -> when {
                name.matchesAny("arrow", "chevron") -> "contacts.arrow"
                !atStart -> null
                name.matchesAny("new_friend", "new friend", "新的朋友") -> "contacts.newFriend"
                name.matchesAny("group_notice", "group notice", "群通知") -> "contacts.groupNotice"
                name.matchesAny("group chats", "group_chat", "群聊") -> "drawer.groups"
                name.matchesAny("tags", "contact_tag", "标签", "標籤") -> "contacts.tag"
                name.matchesAny("official accounts", "official_account", "公众号", "公眾號") -> "contacts.officialAccounts"
                else -> null
            }
            "discover" -> when {
                name.matchesAny("arrow", "chevron") -> "secondary.right"
                !atStart -> null
                name.matchesAny("moments", "朋友圈") -> "tab.discover"
                name.matchesAny("channels", "finder", "视频号", "視頻號") -> "discover.channels"
                name.matchesAny("live", "直播") -> "discover.live"
                name.matchesAny("scan", "扫一扫", "掃一掃") -> "drawer.scan"
                name.matchesAny("shake", "摇一摇", "搖一搖") -> "discover.shake"
                name.matchesAny("search", "搜一搜") -> "titleBar.search"
                name.matchesAny("mini programs", "appbrand", "小程序") -> "discover.miniPrograms"
                else -> null
            }
            "profile" -> when {
                name.matchesAny("qr code", "qrcode", "二维码", "二維碼") -> "profile.qr"
                name.matchesAny("arrow", "chevron", "profile details") -> "secondary.right"
                !atStart -> null
                name.matchesAny("services", "wallet", "服务", "服務", "支付") -> "profile.services"
                name.matchesAny("favorites", "收藏") -> "drawer.favorites"
                name.matchesAny("settings", "设置", "設定") -> "drawer.settings"
                name.matchesAny("moments", "朋友圈") -> "tab.discover"
                name.matchesAny("stickers", "表情") -> "input.emoji"
                else -> null
            }
            "settings" -> if (name.matchesAny("arrow", "chevron")) "settings.arrow" else null
            else -> null
        }
        key?.let { IconTarget(it, view, fitOriginal = true) }
    }.toList()

    fun contactLabels(row: View): List<TextView> = row.tree().filterIsInstance<TextView>()
        .filter { it.isShownWithin(row) && it.text.isNotBlank() }.toList()
}

private fun String.matchesAny(vararg keys: String) = keys.any(::contains)
