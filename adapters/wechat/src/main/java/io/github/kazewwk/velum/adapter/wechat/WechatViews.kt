package io.github.kazewwk.velum.adapter.wechat

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.velum.engine.ConversationViews
import io.github.kazewwk.velum.engine.IconTarget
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
    if (resource > 0) runCatching { resources.getResourceEntryName(resource) }.getOrNull() else null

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

    fun title(root: View): View? {
        val views = root.tree().toList()
        return views.firstOrNull { it.isHostType(ACTION_BAR) && it.isShownWithin(root) }
            ?: views.firstOrNull { it.isHostType(TOOLBAR) && it.isShownWithin(root) }
    }

    fun tabs(root: View) = root.tree().filterIsInstance<ViewGroup>().firstOrNull { it.isHostType(BOTTOM_TAB) }

    fun tabItems(bar: ViewGroup): List<Triple<String, ImageView, TextView?>> {
        val images = bar.tree().filterIsInstance<ImageView>().filter { it.isHostType(TAB_ICON) }.toList()
        if (images.size != tabKeys.size) return emptyList()
        return tabKeys.zip(images).map { (key, icon) ->
            val label = generateSequence(icon.parent as? ViewGroup) { it.parent as? ViewGroup }
                .takeWhile { it !== bar }
                .mapNotNull { group ->
                    group.tree().filterIsInstance<TextView>().firstOrNull { text ->
                        text.text.any(Char::isLetter) && text.isShownWithin(group)
                    }
                }.firstOrNull()
            Triple(key, icon, label)
        }
    }

    fun footer(root: View) = root.tree().filterIsInstance<ViewGroup>().firstOrNull {
        it.isHostType(CHAT_FOOTER) && it.isShownWithin(root)
    }

    fun edit(footer: ViewGroup) = footer.tree().filterIsInstance<EditText>().firstOrNull { it.isShownWithin(footer) }

    fun send(footer: ViewGroup) = footer.tree().filterIsInstance<TextView>().firstOrNull {
        it !is EditText && (it.semanticName().contains("send") || it.text.toString() in setOf("发送", "Send", "傳送"))
    }

    fun titleIcons(title: View, page: String): List<IconTarget> = title.tree().filterIsInstance<ImageView>().mapNotNull { view ->
        val name = view.semanticName(sourceName(view))
        val key = when {
            name.matchesAny("back", "返回", "navigate up", "up_indicator") ->
                if (page in WechatRules.tabPages) "titleBar.back" else "secondary.left"
            name.matchesAny("search", "搜索", "搜尋") -> "titleBar.search"
            name.matchesAny("add", "添加") ->
                if (page in WechatRules.tabPages) "titleBar.add" else "secondary.right"
            name.matchesAny("more", "更多") ->
                if (page in WechatRules.tabPages) "titleBar.menu" else "secondary.right"
            else -> null
        }
        key?.let { IconTarget(it, view) }
    }.toList()

    fun inputIcons(footer: ViewGroup): List<IconTarget> = footer.tree().filterIsInstance<ImageView>().mapNotNull { view ->
        val name = view.semanticName(sourceName(view))
        val key = when {
            name.matchesAny("panel_icon_pic", "album", "相册", "相簿") -> "input.album"
            name.matchesAny("panel_icon_camera", "camera", "拍摄", "拍攝", "拍照") -> "input.camera"
            name.matchesAny("panel_icon_luckymoney", "red packet", "红包", "紅包") -> "input.redPacket"
            name.matchesAny("panel_icon_file_explorer", "file", "文件") -> "panel.file"
            name.matchesAny("emoji", "smiley", "表情") -> "input.emoji"
            name.matchesAny("voice", "keyboard", "语音", "語音", "键盘", "鍵盤") -> "input.voice"
            name.matchesAny("more", "更多", "加号", "加號", "add") -> "input.more"
            name.matchesAny("send", "发送", "傳送") -> "input.send"
            else -> null
        }
        key?.let { IconTarget(it, view) }
    }.toList()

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
        val key = when (page) {
            "main" -> when {
                name.matchesAny("unread", "red_dot", "未读", "未讀") -> "list.unreadDot"
                name.matchesAny("mute", "免打扰", "免打擾") -> "list.muted"
                name.matchesAny("pinned", "sticky", "置顶", "置頂") -> "list.pinned"
                else -> null
            }
            "contacts" -> when {
                name.matchesAny("new_friend", "new friend", "新的朋友") -> "contacts.newFriend"
                name.matchesAny("group_notice", "group notice", "群通知") -> "contacts.groupNotice"
                name.matchesAny("arrow", "chevron") -> "contacts.arrow"
                else -> null
            }
            "settings" -> if (name.matchesAny("arrow", "chevron")) "settings.arrow" else null
            else -> null
        }
        key?.let { IconTarget(it, view) }
    }.toList()

    fun contactLabels(row: View): List<TextView> = row.tree().filterIsInstance<TextView>()
        .filter { it.isShownWithin(row) && it.text.isNotBlank() }.toList()
}

private fun String.matchesAny(vararg keys: String) = keys.any(::contains)
