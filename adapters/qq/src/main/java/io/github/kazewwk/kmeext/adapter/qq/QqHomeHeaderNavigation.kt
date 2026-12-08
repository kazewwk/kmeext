// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import java.lang.reflect.Modifier

/** Match a semantic control to its QQ click listener, including a retained invisible title. */
internal fun View.qqHeaderTarget(matches: (View) -> Boolean): View? = tree()
    .filter { matches(it) && QqRetainedTabs.visibleInsideBar(it, this) }
    .mapNotNull { match ->
        match.parents().takeWhile { it !== parent }.firstOrNull {
            it.isAttachedToWindow && it.isEnabled && it.hasOnClickListeners()
        }
    }.distinct().singleOrNull()

internal fun View.qqMessageTab(): View? = qqHeaderTarget {
    QqPages.tab(it.label()) == "main" || QqPages.tab(it.tag as? String) == "main" ||
        (it as? TextView)?.text?.toString() == "消息"
}

private fun Activity.qqNewFriendRoute(): QqNavigationAction? {
    val target = Intent().setClassName(packageName, "$packageName.newfriend.ui.activity.NewFriendActivity")
    return QqNavigationAction.Route(target).takeIf { target.resolveActivity(packageManager)?.packageName == packageName }
}

private fun Activity.qqGroupNoticeRoute(): QqNavigationAction? = runCatching {
    val host = classLoader.loadClass("$packageName.activity.QPublicFragmentActivity")
    val fragment = classLoader.loadClass("$packageName.troop.troopnotification.fragment.TroopNotificationListFragment")
    val method = host.getMethod("start", Context::class.java, Intent::class.java, Class::class.java)
    if (!Modifier.isStatic(method.modifiers)) return null
    QqNavigationAction.HostMethod(method) { activity ->
        runCatching { method.invoke(null, activity, Intent(), fragment) }.getOrNull()
    }
}.getOrNull()

internal data class QqHomeUnread(val friends: Int, val space: Int, val requests: Int) {
    val total = (friends + space + requests).coerceAtMost(100)
}

private val badgeNumber = Regex("""(?<![\d])(\d+)(\+)?""")

internal fun View?.qqHomeUnreadCount(): Int {
    val scope = this ?: return 0
    val badges = scope.tree().filter {
        it !== scope && QqRetainedTabs.visibleInsideBar(it, scope) && (it.javaClass.simpleName.contains("Badge", ignoreCase = true) ||
            it.idName()?.let { id -> id.contains("unread", true) || id.contains("badge", true) } == true)
    }.toList()
    fun count(view: View): Int {
        val text = listOfNotNull(view.contentDescription?.toString(), (view as? TextView)?.text?.toString())
        return text.firstNotNullOfOrNull { value ->
            badgeNumber.find(value)?.let { match ->
                if (match.groups[2] != null) 100 else (match.groupValues[1].toIntOrNull() ?: 100).coerceAtMost(100)
            }
        } ?: 0
    }
    val knownCount = badges.maxOfOrNull(::count) ?: 0
    if (knownCount > 0) return knownCount
    val description = scope.contentDescription?.toString().orEmpty()
    if (description.contains("未读") || description.contains("unread", true)) return count(scope)
    return 0
}

/** C1966's chooser delegates to host destinations and leaves absent routes disabled. */
internal fun Activity.qqShowHomeMessageBox(friends: View, space: View?, requests: View?, unread: QqHomeUnread) {
    fun label(text: String, count: Int) = when {
        count == 0 -> text
        count >= 100 -> "$text（99+）"
        else -> "$text（$count）"
    }
    val spaceRoute = qqRoute("mqqapi://qzone/to_friend_feeds") ?: space?.let { QqNavigationAction.Native(it) }
    val friendRequest = qqNewFriendRoute()
    val groupNotice = qqGroupNoticeRoute()
    val actions: List<Pair<String, () -> Unit>> = buildList {
        add(label("好友消息", unread.friends) to { QqNavigationAction.Native(friends).open(this@qqShowHomeMessageBox) })
        if (spaceRoute != null) add(label("空间消息", unread.space) to { spaceRoute.open(this@qqShowHomeMessageBox) })
        if (requests != null || friendRequest != null || groupNotice != null) {
            add(label("请求通知", unread.requests) to {
                if (requests != null) QqNavigationAction.Native(requests).open(this@qqShowHomeMessageBox)
                else {
                    val items = listOfNotNull(friendRequest?.let { "新朋友" to it }, groupNotice?.let { "群通知" to it })
                    AlertDialog.Builder(this@qqShowHomeMessageBox).setTitle("请求通知")
                        .setItems(items.map { it.first }.toTypedArray()) { _, option ->
                            items[option].second.open(this@qqShowHomeMessageBox)
                        }.show()
                }
            })
        }
    }
    AlertDialog.Builder(this).setTitle("消息盒子").setItems(actions.map { it.first }.toTypedArray()) { _, which ->
        actions[which].second()
    }.show()
}

internal fun qqUnreadDescription(label: String, unread: Int): String =
    if (unread <= 0) label else "$label，${if (unread >= 100) "99+" else unread}条未读"
