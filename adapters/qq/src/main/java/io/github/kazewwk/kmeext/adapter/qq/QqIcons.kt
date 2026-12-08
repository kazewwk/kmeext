package io.github.kazewwk.kmeext.adapter.qq

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.IconTarget

/** Semantic labels are read from existing host controls and never written back. */
internal object QqIcons {
    private val input = labels(
        "voice" to "语音|语音消息|按住说话|voice",
        "album" to "相册|照片|图片|album",
        "camera" to "拍照|拍摄|相机|camera",
        "redPacket" to "红包|red packet",
        "emoji" to "表情|emoji",
        "more" to "更多|更多功能|展开更多功能|展开更多功能面板|more",
        "panel" to "键盘|切换键盘|关闭更多功能|折叠更多功能面板|折叠更多功能面板，拉起输入框|keyboard",
        "send" to "发送|send",
    )
    private val panel = labels(
        "voiceCall" to "语音通话|语音|voice call",
        "videoCall" to "视频通话|视频|video call",
        "file" to "文件|file",
        "favorites" to "收藏|favorites",
        "graffiti" to "涂鸦|graffiti",
        "shareScreen" to "屏幕共享|共享屏幕|分享屏幕|screen share",
        "request" to "申请|请求|请求协助|远程协助|request",
        "doodle" to "画图|手绘|doodle",
        "transfer" to "转账|transfer",
        "group" to "群应用|群工具|group tools",
        "karaoke" to "K歌|一起唱|karaoke",
        "anonymous" to "匿名|anonymous",
        "location" to "位置|location",
        "album" to "相册|照片|album",
        "camera" to "拍照|相机|camera",
        "redPacket" to "红包|red packet",
    )
    private val drawer = labels(
        "settings" to "设置|settings", "help" to "帮助|帮助与反馈|help",
        "groups" to "我的群聊|群聊|groups", "wallet" to "我的钱包|QQ钱包|钱包|wallet",
        "files" to "我的文件|文件|files", "favorites" to "我的收藏|收藏|favorites",
        "scan" to "扫一扫|scan", "checkIn" to "打卡|签到|check in", "checkedIn" to "已打卡|已签到|checked in",
        "back" to "返回|back",
        "expand" to "展开|展开菜单|expand", "refresh" to "刷新|refresh",
    )
    private val contacts = labels("newFriend" to "新朋友|new friends", "groupNotice" to "群通知|group notifications")
    private val popup = labels(
        "groupChat" to "创建群聊|发起群聊|新建群聊|group chat",
        "addFriend" to "加好友/群|加好友或群|添加好友|加好友|add friend",
        "scan" to "扫一扫|scan", "fileTransfer" to "传文件|文件传输|file transfer",
        "pay" to "收付款|付款|pay",
    )
    private val settings = labels(
        "account" to "账号管理|帐号管理|账号安全|帐号安全|账号与安全|account", "privacy" to "隐私|privacy",
        "notifications" to "消息通知|通知|notifications", "general" to "通用|general",
        "accessibility" to "辅助功能|accessibility", "appearance" to "个性装扮|外观|appearance",
        "about" to "关于QQ|about", "storage" to "存储空间|storage",
        "settings" to "设置|settings", "help" to "帮助|关于QQ与帮助|帮助与反馈|help",
        "lab" to "实验室|QQ实验室|lab", "qrCode" to "我的二维码|二维码|QR code",
        "arrow" to "返回|back",
    )
    private val status = labels(
        "online" to "在线|online", "away" to "离开|away", "busy" to "忙碌|busy",
        "dnd" to "请勿打扰|勿扰|do not disturb", "qme" to "Q我吧|Q我|qme",
        "listening" to "正在听歌|听歌中|listening", "typing" to "对方正在输入|正在输入|typing",
    )

    fun page(signals: QqViewSignals, page: String, configured: Set<String>, kmeerModule: String? = null): List<IconTarget> = buildList {
        if (page in setOf("main", "contacts", "discover", "channel")) {
            // Kmeer's launcher assets target its three custom actions. QQ keeps four native glyphs.
            val pane = signals.tab?.takeIf { kmeerModule == null }?.tree()?.toList().orEmpty()
            for (label in pane.filterIsInstance<TextView>()) {
                val key = when (label.label()) {
                    "频道" -> if ("tab.channel" in configured) "channel" else "discover"
                    "小世界", "视频" -> "video"
                    "我的" -> "me"
                    else -> when (QqPages.tab(label.label())) {
                        "main" -> "message"
                        "contacts" -> "contacts"
                        "discover" -> "discover"
                        else -> null
                    }
                }
                if (key != null) (label.icon("tab.$key") ?: imageSibling(label, "tab.$key"))?.let(::add)
            }
            signals.homeTitle?.let { title ->
                find(title, "titleBar", labels("logo" to "QQ",
                    "search" to "搜索|search", "add" to "添加|更多功能|add"))
                    .filterNot { it.key == "titleBar.add" && kmeerModule != null }.let(::addAll)
            }
        }
        when (page) {
            "chat" -> {
                signals.chatTitle?.let { title ->
                    if (kmeerModule == null) {
                        for (view in title.tree()) chatAction(view)?.let { key -> view.icon(key)?.let(::add) }
                    }
                    addAll(find(title, "chatStatus", status))
                    title.tree().firstOrNull { it.javaClass.name.endsWith(".OnlineStatusLyricView") }
                        ?.let { imageSibling(it, "chatStatus.listening") }?.let(::add)
                    title.tree().filterIsInstance<ImageView>().firstOrNull {
                        it.idName()?.contains("online_status", true) == true && status[it.label().lowercase()] == null
                    }?.icon("chatStatus.other")?.let(::add)
                }
                signals.panel?.let { addAll(find(it, "panel", panel)) }
            }
            "drawer" -> signals.drawer?.let { root ->
                val icons = find(root, "drawer", drawer)
                addAll(icons)
                addAll(qqDrawerArrowTargets(root, icons))
            }
            "contacts" -> signals.content?.let { content ->
                val cards = find(content, "contacts", contacts)
                addAll(cards)
                for (target in cards) {
                    val group = target.view.parent as? ViewGroup ?: continue
                    group.tree().filterIsInstance<ImageView>().lastOrNull {
                        it !== target.view && (it.label() in setOf("详情", "更多", "进入") || it.idName()?.contains("arrow") == true)
                    }?.icon("contacts.arrow")?.let(::add)
                }
            }
            "settings" -> signals.content?.let {
                val targets = find(it, "settings", settings, prefixKey = { key ->
                    if (key == "arrow") key else "item.$key"
                })
                // The setting_top_ico_left artwork can be a decorative pill without a return glyph.
                val keepNativeBack = kmeerModule != null && "settings.avatarFrame" in configured
                addAll(targets.filterNot { keepNativeBack && it.key == "settings.arrow" })
                for (row in signals.views.filter(::settingRow)) {
                    val arrow = row.tree().filterIsInstance<ImageView>().lastOrNull { image ->
                        image.label() in setOf("详情", "进入", "前往", "More") ||
                            image.idName()?.let { id -> "arrow" in id || "right" in id } == true
                    }
                    arrow?.icon("settings.item.arrow")?.let(::add)
                }
            }
            "secondary" -> signals.secondaryNav?.let {
                val forward = kmeerModule != null && it.context.activity()?.javaClass?.name == QqPages.FORWARD_HISTORY
                val targets = find(it, "secondary", labels("left" to "返回|back", "right" to "设置|群助手设置|更多|menu"))
                // Kmeer hides the history navigation (C1943.java:63–65). Keep QQ's usable back glyph.
                addAll(targets.filterNot { target -> forward && target.key == "secondary.left" })
            }
        }
    }.distinctBy { it.view to it.compound }

    internal fun chatAction(view: View): String? {
        val text = view.label()
        return when {
            text.contains("返回消息") && (view as? TextView)?.text?.any(Char::isDigit) == true -> "titleBar.backUnread"
            text.contains("返回消息") || text in setOf("返回", "Back") -> "titleBar.back"
            text in setOf("聊天设置", "聊天信息", "Chat settings") -> "titleBar.menu"
            else -> null
        }
    }

    internal fun inputTargets(shortcuts: ViewGroup?, chat: List<View>): List<IconTarget> = buildList {
        val send = chat.firstOrNull { it.isType("${QqFinders.AIO}.input.AIOInputSendBtn") && it.isShown }
        if (send != null) add(send.icon("input.send") ?: IconTarget("input.send", send, background = true))
        if (shortcuts != null) addAll(find(shortcuts, "input", input).filter { it.view !== send })
    }

    internal fun panelKey(label: String) = panel[label.trim().lowercase()]

    internal fun settingRow(view: View): Boolean =
        view.isType("${QqFinders.MOBILE}.widget.FormSimpleItem") ||
            view.isType("${QqFinders.MOBILE}.widget.QFormSimpleItem") ||
            view.isType("${QqFinders.MOBILE}.widget.NormalSettingItem") ||
            view.javaClass.simpleName.endsWith("SettingItem")

    fun popup(root: View) = find(root, "popup", popup)
    fun dialog(root: View) = find(root, "dialog", labels("close" to "关闭|close"))

    private fun find(root: View, prefix: String, lookup: Map<String, String>, prefixKey: (String) -> String = { it }): List<IconTarget> =
        root.tree().mapNotNull { view ->
            val key = (if (prefix == "panel") panelKey(view.label()) else lookup[view.label().lowercase()]) ?: return@mapNotNull null
            val full = "$prefix.${prefixKey(key)}"
            view.icon(full) ?: imageSibling(view, full)
        }.distinctBy { it.view to it.compound }.toList()

    private fun imageSibling(view: View, key: String): IconTarget? {
        val group = view.parent as? ViewGroup ?: return null
        return (0 until group.childCount).asSequence().map(group::getChildAt).filterIsInstance<ImageView>()
            .filter { it.drawable != null }.singleOrNull()?.icon(key)
    }

    private fun labels(vararg groups: Pair<String, String>) = buildMap {
        for ((key, labels) in groups) for (label in labels.split('|')) put(label.lowercase(), key)
    }
}
