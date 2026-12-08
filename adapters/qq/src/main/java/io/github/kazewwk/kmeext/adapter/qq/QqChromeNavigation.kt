// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal interface QqNavigationLayer

internal sealed interface QqNavigationAction {
    fun open(activity: Activity)

    data class Native(val target: View) : QqNavigationAction {
        override fun open(activity: Activity) {
            if (QqRetainedTabs.barOf(target) != null) QqRetainedTabs.click(target)
            else if (target.isAttachedToWindow && target.isShown && target.isEnabled) target.performClick()
        }
    }

    data class Route(val intent: Intent) : QqNavigationAction {
        override fun open(activity: Activity) { tryOpen(activity) }

        fun tryOpen(activity: Activity): Boolean = runCatching { activity.startActivity(intent) }.isSuccess
    }

    class HostMethod(val method: Method, private val invoke: (Activity) -> Unit) : QqNavigationAction {
        override fun open(activity: Activity) {
            tryOpen(activity)
        }

        fun tryOpen(activity: Activity): Boolean = runCatching { invoke(activity) }.isSuccess
    }
}

internal fun Activity.qqRoute(uri: String): QqNavigationAction.Route? =
    route(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(packageName))

internal fun Activity.qqSpaceRoute() = qqRoute("mqqapi://qzone/to_friend_feeds")

private fun Activity.route(intent: Intent): QqNavigationAction.Route? =
    QqNavigationAction.Route(intent).takeIf { intent.resolveActivity(packageManager)?.packageName == packageName }

internal fun Activity.qqScannerIntent(): Intent =
    Intent().setClassName(packageName, "${QqFinders.MOBILE}.qrscan.activity.ScannerActivity")
        .putExtra("from", "Conversation").putExtra("from_+", true).putExtra("leftViewText", "相册")
        .putExtra("selfSet_leftViewText", "相册").putExtra("start_time", System.currentTimeMillis())

internal fun qqModuleIntent(module: String): Intent =
    Intent().setClassName("io.github.kazewwk.kmeext", "io.github.kazewwk.kmeext.ui.MainActivity")
        .putExtra("io.github.kazewwk.kmeext.drawer.destination", "module")
        .putExtra("io.github.kazewwk.kmeext.drawer.module", module)

internal fun Activity.qqDrawerRoute(role: String): QqNavigationAction? = when (role) {
    "wallet" -> qqRoute("mqqapi://wallet/open?src_type=web&viewtype=0&version=1")
    "scan" -> route(qqScannerIntent())
    "favorites" -> route(Intent().setClassName(packageName, "com.qqfav.activity.FavoritesListActivity"))
    "groups" -> qqCreateGroup()
    "files" -> qqFileAssistant()
    else -> null
}

internal fun Activity.qqContactsRoute(group: Boolean): QqNavigationAction? =
    if (group) qqPublicFragment("troop.troopnotification.fragment.TroopNotificationListFragment")
    else route(Intent().setClassName(packageName, "${QqFinders.MOBILE}.newfriend.ui.activity.NewFriendActivity"))

private fun Activity.qqCreateGroup(): QqNavigationAction? =
    qqPublicFragment("troop.createNewTroop.NewTroopCreateFragmentV2")

internal fun Activity.qqPublicFragment(name: String): QqNavigationAction? = runCatching {
    val fragment = classLoader.loadClass("${QqFinders.MOBILE}.$name")
    val host = classLoader.loadClass("${QqFinders.MOBILE}.activity.QPublicFragmentActivity")
    val method = host.getMethod("start", Context::class.java, Intent::class.java, Class::class.java)
    if (!Modifier.isStatic(method.modifiers)) return null
    QqNavigationAction.HostMethod(method) { activity ->
        method.invoke(null, activity, Intent(), fragment)
    }
}.getOrNull()

private fun Activity.qqFileAssistant(): QqNavigationAction? = runCatching {
    val owner = classLoader.loadClass("${QqFinders.MOBILE}.filemanager.api.impl.QQFileSelectorUtilImpl")
    val method = owner.getMethod("openFileAssistant", android.content.Context::class.java, Boolean::class.javaPrimitiveType)
    val constructor = if (Modifier.isStatic(method.modifiers)) null else owner.getConstructor()
    QqNavigationAction.HostMethod(method) { activity ->
        method.invoke(constructor?.newInstance(), activity, true)
    }
}.getOrNull()

internal fun Activity.qqSearchRoute(): QqNavigationAction? = runCatching {
    val owner = classLoader.loadClass("${QqFinders.MOBILE}.search.activity.UniteSearchActivity")
    val signature = arrayOf(Context::class.java, String::class.java, Int::class.javaPrimitiveType)
    val candidates = owner.methods.filter {
        Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && it.parameterTypes.contentEquals(signature)
    }
    val method = candidates.firstOrNull { it.name == "I1" } ?: candidates.singleOrNull() ?: return null
    QqNavigationAction.HostMethod(method) { activity ->
        runCatching { method.invoke(null, activity, null, 2) }.getOrNull()
    }
}.getOrNull()

internal fun View.qqNativeAction(matches: (View) -> Boolean): View? =
    tree().filter { it.isShown && matches(it) }.mapNotNull { match ->
        match.parents().takeWhile { it !== parent }.firstOrNull {
            it.isEnabled && it.isClickable && it.hasOnClickListeners()
        }
    }.distinct().singleOrNull()
