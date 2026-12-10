// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.theme.KmeerTopSpacer
import io.github.kazewwk.kmeext.theme.ThemeView
import java.util.WeakHashMap

internal class QqHomeHeader(private val runtime: QqRuntime) {
    private data class NativeState(
        val view: View, val collapse: Boolean = false, val visibility: Int = view.visibility,
        val accessibility: Int = view.importantForAccessibility,
    ) {
        private val params = view.layoutParams
        private val height = params?.height
        private val hidden = if (collapse) View.GONE else View.INVISIBLE
        fun hide() {
            view.visibility = hidden
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            if (collapse && params != null && view.layoutParams === params && params.height != 0) {
                params.height = 0
                view.layoutParams = params
            }
        }
        fun restore() {
            if (view.visibility == hidden) view.visibility = visibility
            if (view.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                view.importantForAccessibility = accessibility
            }
            if (collapse && params != null && height != null && view.layoutParams === params && params.height == 0) {
                params.height = height
                view.layoutParams = params
            }
        }
    }

    private data class Targets(
        val avatar: View, val add: View, val search: View?, val box: View?,
        val friends: View?, val space: View?, val requests: View?, val contactsTab: View?, val tabs: View?,
    )
    private data class Plan(
        val host: FrameLayout, val mount: FrameLayout, val titleRoots: List<View>, val list: ViewGroup?,
        val listSearch: View?, val theme: ThemeView,
        val targets: Targets, val width: Int, val status: Int, val spacer: Int, val nickname: String,
        val avatarImage: ImageView?, val avatar: Drawable?, val canFold: Boolean,
    )
    private data class Binding(
        val plan: Plan, val layer: QqHomeHeaderView, val hidden: List<NativeState>,
        val searchRoute: QqNavigationAction?,
    )

    private val installed = WeakHashMap<Activity, Binding>()
    private val logged = WeakHashMap<Activity, Boolean>()

    fun bind(activity: Activity, page: String, signals: QqViewSignals, theme: ThemeView?, titleArea: View?,
        addAction: View?, menuMounted: Boolean,
    ) {
        val layout = theme?.model?.layout?.get("main")
        if (page != "main" || theme == null || layout?.kmeerModule == null ||
            signals.twoLevelOpen || signals.drawer != null || !runtime.allowsWallpaper(activity) ||
            !runtime.ctx.features.allows(Feature.LAYOUT) || !runtime.ctx.features.allows(Feature.ICONS)) {
            remove(activity)
            return
        }

        val host = signals.content as? FrameLayout ?: return failOpen(activity, "home content")
        val mount = signals.homeMount ?: host
        if (!host.isAttachedToWindow || host.width <= 0 || host.height <= 0) {
            remove(activity)
            return
        }
        val nativeTitle = signals.homeTitle ?: return failOpen(activity, "native title")
        val rightBar = signals.views.firstOrNull {
            it.isType("${QqFinders.MOBILE}.activity.home.view.TitleAreaRightLayout") ||
                it.isType("${QqFinders.MOBILE}.statustitle.widget.TitleAreaRightLayout")
        }
        val bar = (titleArea ?: rightBar?.parent as? View)?.takeIf { area ->
            area !== host && area.isAttachedToWindow && area.parents().any { it === host } &&
                signals.homeList?.parents()?.none { it === area } == true && signals.tab?.parents()?.none { it === area } == true
        }
        val candidates = listOfNotNull(nativeTitle, bar).distinct()
        val titleRoots = candidates.filter { node -> candidates.none { other ->
            other !== node && node.parents().any { parent -> parent === other }
        } }
        val nativeAvatar = signals.homeAvatar ?: return failOpen(activity, "native avatar")
        val avatarAction = nativeTitle.qqHeaderTarget(::looksLikeAvatarAction)
            ?: nativeTitle.qqHeaderTarget { it === nativeAvatar }
            ?: return failOpen(activity, "avatar action")
        if (addAction == null) return failOpen(activity, "add action")
        if (!menuMounted) return remove(activity)
        val previous = installed[activity]
        val list = signals.homeList
        val search = list?.tree()?.firstOrNull {
            it.isType(QqFinders.SEARCH_BAR) && (it.isShown || it === previous?.plan?.listSearch)
        }
        val searchAction = titleRoots.firstNotNullOfOrNull { it.qqHeaderTarget(::looksLikeSearch) }
            ?: search?.qqHeaderTarget { it === search || looksLikeSearch(it) }
            ?: signals.homeSearch?.qqHeaderTarget(::looksLikeSearch)
        val searchRoute = if (searchAction == null) activity.qqSearchRoute() else null
        if (searchAction == null && searchRoute == null) return failOpen(activity, "search action")
        val boxAction = titleRoots.firstNotNullOfOrNull { it.qqHeaderTarget(View::isQqMessageBox) }
            ?: signals.homeList?.qqHeaderTarget(View::isQqMessageBox)
        val friends = signals.tab?.qqMessageTab()
        if (boxAction == null && friends == null) return failOpen(activity, "message box destination")
        val space = signals.tab?.qqHeaderTarget { QqPages.tab(it.label()) == "discover" }
        val contactsTab = signals.tab?.qqHeaderTarget { QqPages.tab(it.label()) == "contacts" }
        val requests = host.qqHeaderTarget {
            it.label() in setOf("请求通知", "新朋友", "Requests") && it.isShown &&
                it.parents().none { node -> node === signals.homeList }
        }
        val avatarImage = nativeAvatar as? ImageView
        val avatar = avatarImage?.drawable
        val nickname = if (layout.kmeerModule == "rrine") nickname(activity, nativeAvatar) else ""
        val plan = Plan(host, mount, titleRoots, list, search, theme, Targets(avatarAction, addAction, searchAction, boxAction,
            friends, space, requests, contactsTab, signals.tab), host.width, host.qqStatusBarHeight(),
            (KmeerTopSpacer.heightDp(layout, "main", runtime.ctx.kmeerLab.overrides.topScale, host.qqImeVisible()) *
                host.resources.displayMetrics.density).toInt(), nickname, avatarImage, avatar, runtime.hasHomeFold(activity))
        installed[activity]?.takeIf { it.plan == plan && it.layer.isAttachedToWindow }?.let {
            if (search != null && search.visibility != View.GONE) {
                it.hidden.firstOrNull { state -> state.view === search }?.hide()
                if (list != null) runtime.homeSearchChanged(list, search)
            }
            it.layer.translationY = signals.refreshHeaderOffset.toFloat()
            it.layer.ensureLogoContrast(activity)
            syncUnread(activity)
            return
        }
        remove(activity)

        var mounting: QqHomeHeaderView? = null
        runCatching {
            val art = avatar?.constantState?.newDrawable(host.resources)?.mutate() ?: avatar?.let { snapshot(host, it) }
            val layer = QqHomeHeaderView(activity, runtime, theme, plan.width, plan.status, plan.spacer,
                art, nickname, plan.canFold) { action ->
                val active = installed[activity]
                if (active != null && active.plan === plan) invoke(activity, active, action)
            }
            val height = layer.build() ?: error("header bounds")
            if (height > host.height) error("header exceeds content")
            val hidden = buildList {
                addAll(titleRoots)
                if (search != null && search.parents().none { it in titleRoots }) add(search)
                if (addAction.parents().none { it in titleRoots }) add(addAction)
            }.distinct().map { NativeState(it, collapse = it === search) }

            // Lay out the proxy first. The QQ controls keep their measured anchor for native menus.
            mounting = layer
            layer.translationY = signals.refreshHeaderOffset.toFloat()
            mount.addView(layer, FrameLayout.LayoutParams(-1, height))
            layer.measure(View.MeasureSpec.makeMeasureSpec(plan.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            layer.layout(0, 0, plan.width, height)
            if (!layer.isAttachedToWindow || layer.width != plan.width || layer.height != height) error("header layout")
            installed[activity] = Binding(plan, layer, hidden, searchRoute)
            mounting = null
            hidden.forEach(NativeState::hide)
            layer.ensureLogoContrast(activity)
            if (list != null && search != null) runtime.homeSearchChanged(list, search)
            syncUnread(activity)
        }.onFailure {
            mounting?.let { (it.parent as? ViewGroup)?.removeView(it) }
            failOpen(activity, it.message ?: "header install")
        }
    }

    fun findAdd(activity: Activity, signals: QqViewSignals, titleArea: View?): View? {
        val host = signals.content ?: return null
        val bar = titleArea?.takeIf { candidate ->
            candidate !== host && candidate.parents().any { it === host } &&
                signals.homeList?.parents()?.none { it === candidate } != false &&
                signals.tab?.parents()?.none { it === candidate } != false
        }
        return listOfNotNull(bar, signals.homeTitle).firstNotNullOfOrNull { it.qqHeaderTarget(::looksLikeAdd) }
            ?: installed[activity]?.plan?.targets?.add?.takeIf { it.isUsable() && it.parents().any { node -> node === host } }
            ?: host.qqHeaderTarget { it.isShown && looksLikeAdd(it) &&
                it.parents().none { node -> node === signals.homeList || node === signals.tab } }
    }

    fun openAdd(activity: Activity): Boolean {
        val binding = installed[activity] ?: return false
        invoke(activity, binding, "add")
        return true
    }

    fun hasSearch(activity: Activity) = installed.containsKey(activity)

    fun openSearch(activity: Activity): Boolean {
        val binding = installed[activity] ?: return false
        invoke(activity, binding, "search")
        return true
    }

    fun syncUnread(activity: Activity) {
        val binding = installed[activity] ?: return
        if (binding.plan.avatarImage?.drawable !== binding.plan.avatar) runtime.schedule(activity)
        val targets = binding.plan.targets
        binding.layer.setUnread(maxOf(unread(targets).total, targets.box.qqHomeUnreadCount()))
    }

    fun remove(activity: Activity) {
        installed.remove(activity)?.let { binding ->
            binding.hidden.forEach(NativeState::restore)
            binding.plan.list?.let { runtime.homeSearchChanged(it, null) }
            binding.plan.mount.removeView(binding.layer)
        }
    }

    private fun failOpen(activity: Activity, reason: String) {
        remove(activity)
        if (logged.put(activity, true) != true) {
            runtime.ctx.backend.log("Kmeext QQ home header fell back to native controls ($reason)")
        }
    }

    private fun invoke(activity: Activity, binding: Binding, action: String) {
        val targets = binding.plan.targets
        when (action) {
            "avatar" -> click(activity, binding, targets.avatar)
            "add" -> click(activity, binding, targets.add)
            "search" -> if (targets.search.isUsable()) click(activity, binding, checkNotNull(targets.search))
                else (binding.searchRoute ?: activity.qqSearchRoute())?.open(activity)
                    ?: failOpen(activity, "search target unavailable")
            "messageBox" -> {
                if (targets.box.isUsable()) click(activity, binding, checkNotNull(targets.box))
                else if (targets.friends.isUsable()) {
                    activity.qqShowHomeMessageBox(checkNotNull(targets.friends), targets.space, targets.requests, unread(targets))
                } else failOpen(activity, "message box target detached")
            }
        }
    }

    private fun click(activity: Activity, binding: Binding, target: View) {
        if (!target.isUsable()) {
            failOpen(activity, "retained control unavailable")
            return
        }
        val hiddenOwners = binding.hidden.filter { owner -> target.parents().any { it === owner.view } }.asReversed()
        val alphas = hiddenOwners.map { it.view.alpha }
        // A native popup is still allowed to use the original anchor bounds.
        hiddenOwners.forEach {
            it.view.alpha = 0f
            it.view.visibility = View.VISIBLE
        }
        val delivered = try {
            runCatching { target.performClick() }.getOrDefault(false)
        } finally {
            hiddenOwners.forEachIndexed { index, owner ->
                if (installed[activity] === binding) owner.hide() else owner.restore()
                owner.view.alpha = alphas[index]
            }
        }
        if (!delivered) failOpen(activity, "native click not delivered")
    }

    private fun View?.isUsable(): Boolean =
        this != null && isAttachedToWindow && isEnabled && hasOnClickListeners()

    private fun unread(targets: Targets): QqHomeUnread {
        fun count(target: View?, destination: QqTabDestination): Int =
            targets.tabs?.let { target?.retainedTabUnread(it, destination) } ?: 0
        return QqHomeUnread(
            count(targets.friends, QqTabDestination.MESSAGE),
            count(targets.space, QqTabDestination.SPACE),
            maxOf(count(targets.contactsTab, QqTabDestination.CONTACTS), targets.requests.qqHomeUnreadCount()),
        )
    }

    private fun looksLikeAvatarAction(view: View) =
        view.idName() == "ba1" || view.label().lowercase() in setOf("账户及设置", "账号及设置", "account and settings")

    private fun looksLikeAdd(view: View) =
        view.label().lowercase() in setOf("添加", "快捷入口", "快捷菜单", "更多功能", "add", "quick menu") ||
            view.idName() in setOf("ba3", "ivTitleBtnRight", "title_btn_right", "title_bar_add")

    private fun looksLikeSearch(view: View) =
        view.label().lowercase() in setOf("搜索", "search") || view.isType(QqFinders.SEARCH_BAR)

    private fun nickname(activity: Activity, avatar: View): String {
        val name = QqReflect.call(QqReflect.call(activity.application, "getRuntime"), "getCurrentNickname") as? String
        return name?.trim()?.takeIf { it.isNotEmpty() }
            ?: avatar.contentDescription?.toString()?.substringAfter("头像，", "")?.takeIf(String::isNotBlank)
            ?: "QQ 用户"
    }

    private fun snapshot(host: View, drawable: Drawable): Drawable {
        val size = (host.resources.displayMetrics.density * 60 + .5f).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val old = Rect(drawable.bounds)
        try {
            drawable.setBounds(0, 0, size, size)
            drawable.draw(Canvas(bitmap))
        } finally {
            drawable.bounds = old
        }
        return BitmapDrawable(host.resources, bitmap)
    }
}
