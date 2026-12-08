// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.theme.ThemeView
import java.util.WeakHashMap

internal enum class QqTabDestination(val page: String, val label: String, val icon: String) {
    MESSAGE("main", "消息", "tab.message"),
    CONTACTS("contacts", "联系人", "tab.contacts"),
    SPACE("discover", "动态", "tab.discover"),
    CHANNEL("channel", "频道", "tab.channel"),
}

internal enum class QqFlanShortcut(val label: String, val slot: String, val icon: String) {
    SCAN("扫码", "scan", "popup.scan"),
    MODULE("模块", "mod", "tab.flanModule"),
    SETTINGS("设置", "set", "tab.flanSettings");

    fun route(activity: Activity): QqNavigationAction.Route? {
        val intent = when (this) {
            SCAN -> activity.qqScannerIntent()
            // QQ's package visibility can hide the manager from queries even when it can launch it.
            MODULE -> return QqNavigationAction.Route(
                qqModuleIntent("scarlet").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            SETTINGS -> {
                val fragment = "${QqFinders.MOBILE}.setting.main.MainSettingFragment"
                try {
                    activity.classLoader.loadClass(fragment)
                } catch (_: ClassNotFoundException) {
                    return null
                }
                // The QQ settings API opens this fragment in its public fragment activity.
                Intent().setClassName(activity.packageName, "${QqFinders.MOBILE}.activity.QPublicFragmentActivity")
                    .putExtra("public_fragment_class", fragment)
            }
        }
        val component = checkNotNull(intent.component)
        val info = try {
            activity.packageManager.getActivityInfo(component, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        return QqNavigationAction.Route(intent).takeIf {
            info.enabled && info.applicationInfo.enabled && (component.packageName == activity.packageName || info.exported)
        }
    }
}

internal class QqHomeShortcuts(private val runtime: QqRuntime, private val header: QqHomeHeader) {
    private data class NativeVisibility(
        val view: View, val visibility: Int = view.visibility,
        val accessibility: Int = view.importantForAccessibility,
    ) {
        fun hide() {
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            view.visibility = View.INVISIBLE
        }
        fun restore() {
            if (view.visibility == View.INVISIBLE) view.visibility = visibility
            if (view.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                view.importantForAccessibility = accessibility
            }
        }
    }

    private data class Plan(
        val host: FrameLayout, val bar: ViewGroup, val theme: ThemeView, val module: String, val page: String,
        val targets: Map<QqTabDestination, View>, val width: Int, val height: Int,
        val search: View?, val canOpenSearch: Boolean, val add: View?, val miniAppsUnderlay: List<View>,
        val contactPage: View?,
    )

    private class ContactSpace(private val view: View, private val params: FrameLayout.LayoutParams) {
        private val inset = params.bottomMargin

        fun reclaim() {
            params.bottomMargin = 0
            view.layoutParams = params
        }

        fun restore() {
            if (view.layoutParams !== params || params.bottomMargin != 0) return
            params.bottomMargin = inset
            view.layoutParams = params
        }
    }

    private inner class Binding(
        val plan: Plan, val layer: QqKmeerNavigationView, val native: List<NativeVisibility>,
        private val contactSpace: ContactSpace?,
        val expandedByModule: MutableMap<String, Boolean>,
    ) {
        private val observer = layer.viewTreeObserver
        private val refresh = ViewTreeObserver.OnPreDrawListener {
            refreshUnread(this)
            true
        }

        fun watchUnread() {
            refreshUnread(this)
            observer.addOnPreDrawListener(refresh)
        }

        fun release() {
            if (observer.isAlive) observer.removeOnPreDrawListener(refresh)
            native.forEach(NativeVisibility::restore)
            contactSpace?.restore()
            QqRetainedTabs.release(plan.bar)
            plan.host.removeView(layer)
        }
    }

    private val custom = QqCustomHomeShortcuts(runtime)
    private val bindings = WeakHashMap<Activity, Binding>()
    private val logged = WeakHashMap<Activity, Boolean>()

    fun bind(activity: Activity, page: String, signals: QqViewSignals, theme: ThemeView?, add: View?) {
        val module = theme?.model?.layout?.get("main")?.kmeerModule
        if (theme == null || module == null) {
            removeKmeer(activity)
            custom.bind(activity, page, signals, theme)
            return
        }
        custom.remove(activity)
        // Keep the QQ strip on the channel page so its original navigation stays available.
        if (page !in setOf("main", "contacts", "discover") || signals.drawer != null ||
            !runtime.allowsWallpaper(activity) || !runtime.ctx.features.allows(Feature.LAYOUT) ||
            !runtime.ctx.features.allows(Feature.BAR)) {
            removeKmeer(activity)
            return
        }

        val bar = signals.tab ?: return failOpen(activity, "QQ tab strip")
        val host = signals.content as? FrameLayout ?: return failOpen(activity, "navigation mount")
        if (!host.isAttachedToWindow || host.width == 0 || host.height == 0 || bar.width == 0 || bar.height == 0) {
            removeKmeer(activity)
            return
        }
        if (bar.visibility == View.GONE || (!bar.visibleOnScreen() && !QqRetainedTabs.isRetained(bar))) {
            removeKmeer(activity)
            return
        }
        val targets = QqTabDestination.entries.mapNotNull { destination ->
            bar.nativeDestination(destination)?.let { destination to it }
        }.toMap()
        if (targets.size != QqTabDestination.entries.size || targets.values.toSet().size != targets.size) {
            return failOpen(activity, "four QQ destinations")
        }

        val headerSearch = module == "rrine" && header.hasSearch(activity)
        val search = signals.homeSearch?.takeIf { module == "rrine" && !headerSearch && !signals.twoLevelOpen }
            ?.qqNativeAction { it === signals.homeSearch || it.label() == "搜索" }
        val searchRoute = if (module == "rrine" && !headerSearch && search == null) activity.qqSearchRoute() else null
        val contactPage = signals.contactsPager?.takeIf { page == "contacts" }?.parents()?.firstOrNull {
            it.parent === bar.parent
        }
        val underlay = if (page == "main" && signals.twoLevelOpen) listOfNotNull(signals.homeTitle, signals.homeList).filter { candidate ->
            signals.twoLevel?.parents()?.none { it === candidate } == true
        } else emptyList()
        val plan = Plan(host, bar, theme, module, page, targets, host.width, host.height,
            search, headerSearch || search != null || searchRoute != null, add, underlay, contactPage)
        val existing = bindings[activity]
        if (existing?.plan == plan) {
            existing.native.filter { it.view.visibility == View.VISIBLE }.forEach(NativeVisibility::hide)
            refreshUnread(existing)
            return
        }
        val expandedByModule = existing?.takeIf {
            it.plan.host === host && it.plan.bar === bar && it.plan.page == page && it.plan.miniAppsUnderlay == underlay
        }?.let {
            it.expandedByModule.also { state -> state[it.plan.module] = it.layer.menuExpanded }
        } ?: mutableMapOf()
        removeKmeer(activity)

        var pending: QqKmeerNavigationView? = null
        runCatching {
            val view = QqKmeerNavigationView(activity, runtime, theme, module, page, plan.width, plan.height,
                plan.canOpenSearch, select = { destination ->
                    val active = bindings[activity]
                    if (active != null && active.plan === plan) {
                        val target = active.plan.targets.getValue(destination)
                        if (runCatching { QqRetainedTabs.click(target) }.getOrDefault(false)) {
                            runtime.schedule(activity, true)
                        } else failOpen(activity, "QQ tab click")
                    }
                }, openSpace = {
                    bindings[activity]?.plan === plan && activity.qqSpaceRoute()?.tryOpen(activity) == true
                }, openSearch = {
                    if (!header.openSearch(activity)) {
                        if (search != null) QqNavigationAction.Native(search).open(activity)
                        else (searchRoute ?: activity.qqSearchRoute())?.open(activity)
                    }
                }, openAdd = add?.let { target ->
                    { if (!header.openAdd(activity)) QqNavigationAction.Native(target).open(activity) }
                })
            check(view.build()) { "navigation artwork or bounds" }
            pending = view
            val originals = (listOfNotNull(bar, bar.qqNativeTabBacking()) + plan.miniAppsUnderlay)
                .distinct().map { NativeVisibility(it) }
            // QQ still lays out its hidden tabs. Reclaim only the adjacent contacts pane's matching tab inset.
            val contactSpace = plan.contactPage?.let { pane ->
                (pane.layoutParams as? FrameLayout.LayoutParams)?.takeIf {
                    it.height == ViewGroup.LayoutParams.MATCH_PARENT && it.bottomMargin == bar.height
                }?.let { ContactSpace(pane, it) }
            }
            host.addView(view, FrameLayout.LayoutParams(-1, -1))
            view.measure(View.MeasureSpec.makeMeasureSpec(plan.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(plan.height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, plan.width, plan.height)
            check(view.isAttachedToWindow && view.width == plan.width && view.height == plan.height)
            val binding = Binding(plan, view, originals, contactSpace, expandedByModule)
            bindings[activity] = binding
            pending = null
            QqRetainedTabs.retain(bar)
            originals.forEach(NativeVisibility::hide)
            contactSpace?.reclaim()
            binding.watchUnread()
            if (expandedByModule[module] == true) view.setExpanded(true, animate = false)
        }.onFailure {
            pending?.takeIf { it.parent === host }?.let(host::removeView)
            failOpen(activity, "navigation layout")
        }
    }

    fun hasHomeMenu(activity: Activity): Boolean = bindings[activity]?.plan?.let {
        it.add != null && (it.module != "rrine" || it.canOpenSearch)
    } == true

    fun remove(activity: Activity) {
        removeKmeer(activity)
        custom.remove(activity)
    }

    private fun removeKmeer(activity: Activity) {
        bindings.remove(activity)?.release()
    }

    private fun failOpen(activity: Activity, reason: String) {
        removeKmeer(activity)
        header.remove(activity)
        if (logged.put(activity, true) != true) {
            runtime.ctx.backend.log("Kmeext QQ navigation kept the native tabs ($reason)")
        }
    }

    private fun refreshUnread(binding: Binding) {
        val counts = binding.plan.targets.mapValues { (destination, target) ->
            target.retainedTabUnread(binding.plan.bar, destination)
        }
        binding.layer.setUnread(counts)
    }
}

private fun View.nativeDestination(destination: QqTabDestination): View? {
    // A retained bar has no visible descendants from Android's perspective.
    val bar = this
    return tree().filter { view ->
        QqRetainedTabs.visibleInsideBar(view, bar) &&
            (QqPages.tab(view.label()) == destination.page || QqPages.tab(view.tag as? String) == destination.page ||
                view is android.widget.TextView && QqPages.tab(view.text.toString()) == destination.page)
    }.mapNotNull { hit ->
        hit.parents().takeWhile { it !== bar }.firstOrNull {
            it.isAttachedToWindow && it.isEnabled && it.hasOnClickListeners()
        }
    }.distinct().singleOrNull()
}

private val qqTabNumber = Regex("""(\d+)(\+)?""")

internal fun View.retainedTabUnread(bar: View, destination: QqTabDestination): Int {
    fun read(label: CharSequence?): Int {
        val number = label?.let(qqTabNumber::find) ?: return 0
        return if (number.groups[2] != null) 100 else (number.groupValues[1].toIntOrNull() ?: 100).coerceAtMost(100)
    }
    fun readBadge(view: View): Int {
        val description = view.contentDescription
        val count = maxOf(read(description), read((view as? android.widget.TextView)?.text))
        // QQ's visible message badge can expose an empty description for overflow.
        return if (count == 0 && destination == QqTabDestination.MESSAGE && description?.isEmpty() == true) 100 else count
    }
    val badges = tree().filter {
        it !== this && QqRetainedTabs.visibleInsideBar(it, bar) &&
            (it.javaClass.simpleName.contains("Badge", true) || it.idName()?.let { name ->
                name.contains("badge", true) || name.contains("unread", true)
            } == true)
    }.toList()
    val count = badges.maxOfOrNull(::readBadge) ?: 0
    if (count > 0) return count
    val description = contentDescription?.toString().orEmpty()
    if (description.contains("未读") || description.contains("unread", true)) return read(description)
    val root = this as? ViewGroup ?: return 0
    val index = if (destination == QqTabDestination.MESSAGE) root.childCount - 1
        else if (destination == QqTabDestination.CONTACTS) 3 else return 0
    return root.getChildAt(index)?.takeIf { QqRetainedTabs.visibleInsideBar(it, bar) }
        ?.let { child ->
            val description = child.contentDescription
            if (destination == QqTabDestination.MESSAGE && description?.isEmpty() == true) 100 else read(description)
        } ?: 0
}
