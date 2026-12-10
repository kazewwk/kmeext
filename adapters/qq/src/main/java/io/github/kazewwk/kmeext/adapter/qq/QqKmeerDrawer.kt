// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.OverlayLayer
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import java.util.WeakHashMap

internal val QQ_REPLACEMENT_DRAWERS = setOf("hana", "scarlet", "usagi", "rrine", "amai", "ocha", "breeze")

/** Pages of the main window that the drawer slides in over. */
internal val HOME_TABS = setOf("main", "contacts", "discover", "channel")

internal fun ThemeView.qqDrawerModule() = model.layout["drawer"]?.kmeerModule ?: model.layout["main"]?.kmeerModule

internal fun ThemeView.qqKmeerDrawerSurface(): SurfaceStyle {
    val surface = model.surface("drawer")
    if (qqDrawerModule() == null) return surface
    val wallpaper = surface.background?.takeUnless { it == Background.None } ?: return surface
    val underlay = Background.Color(ThemeColor(if (dark) darkPanelColor() else Color.WHITE))
    val background = if (wallpaper is Background.Layers) {
        val visible = if (qqDrawerModule() == "rrine") wallpaper.layers.filterNot { it is Background.Image && it.foreground }
            else wallpaper.layers
        wallpaper.copy(layers = listOf(underlay) + visible)
    } else Background.Layers(listOf(underlay, wallpaper))
    return surface.copy(background = background)
}

/** True when this view starts past the middle of [portrait] and its centre line lies within the portrait's height. */
private fun View.besides(portrait: View): Boolean {
    val face = IntArray(2).also(portrait::getLocationOnScreen)
    val own = IntArray(2).also(::getLocationOnScreen)
    return own[0] >= face[0] + portrait.width / 2 && own[1] + height / 2 in face[1]..face[1] + portrait.height
}

private fun ViewGroup.isNativeDrawerContainer(native: ViewGroup): Boolean =
    this is RelativeLayout && (idName() == "fzc" || native.isType(QqPages.DRAWER) && native.parent === this)

internal fun ViewGroup.qqDrawerMount(): ViewGroup? {
    val candidate = parents().drop(1).filterIsInstance<ViewGroup>()
        .firstOrNull { it.isNativeDrawerContainer(this) }
        ?: parent as? ViewGroup
    return candidate?.takeIf { it is FrameLayout || it is RelativeLayout }
}

internal class QqKmeerDrawer(private val runtime: QqRuntime) {
    private data class Binding(
        val native: ViewGroup,
        val host: ViewGroup,
        val layer: QqKmeerDrawerView,
        val theme: ThemeView,
        val viewportWidth: Int,
        val targets: QqDrawerTargets,
        val hidden: List<NativeView>,
        val observer: ViewTreeObserver,
        val refresh: ViewTreeObserver.OnPreDrawListener,
    )

    private class NativeView(val view: View) {
        private val alpha = view.alpha
        private val accessibility = view.importantForAccessibility
        private val focus = (view as? ViewGroup)?.descendantFocusability

        fun hide() {
            if (view is ViewGroup) view.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            view.alpha = 0f
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        fun restore() {
            if (view is ViewGroup && focus != null && view.descendantFocusability == ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
                view.descendantFocusability = focus
            }
            if (view.alpha == 0f) view.alpha = alpha
            if (view.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                view.importantForAccessibility = accessibility
            }
        }
    }

    private val bindings = WeakHashMap<Activity, Binding>()
    private val logged = WeakHashMap<Activity, Boolean>()
    private val failed = WeakHashMap<Activity, ViewGroup>()

    fun bind(
        activity: Activity, root: ViewGroup, theme: ThemeView, styler: WindowStylers, module: String, preset: Int,
    ) {
        if (failed[activity] === root) return
        val host = root.qqDrawerMount() ?: return failOpen(activity, "mount", root)
        if (!host.isAttachedToWindow || host.width == 0 || host.height == 0) return
        val current = bindings[activity]
        var gap = "unknown"
        val targets = runCatching { QqDrawerTargets.read(activity, root, host) { gap = it } }
            .onFailure { gap = it.javaClass.simpleName }.getOrNull()
            ?: return failOpen(activity, "native entries: $gap")
        if (current?.native === root && current.theme === theme && current.viewportWidth == host.width &&
            current.targets == targets) {
            current.layer.restyle(styler)
            return
        }
        release(activity)

        var mounted: QqKmeerDrawerView? = null
        runCatching {
            val light = runtime.ctx.themes.current?.light ?: theme
            val layer = QqKmeerDrawerView(activity, styler, theme, light, module, preset, host.width, targets) { role ->
                failOpen(activity, "action $role", root)
            }
            layer.build()
            layer.setStill(runtime.ctx.panelWallpaper(activity, "drawer"))
            mounted = layer
            val layout = if (host is RelativeLayout) RelativeLayout.LayoutParams(-1, -1)
                else FrameLayout.LayoutParams(-1, -1)
            val branch = root.parents().first { it.parent === host }
            val originals = if (host.isNativeDrawerContainer(root)) {
                (0 until host.childCount).map(host::getChildAt)
                    .filterNot { it is OverlayLayer || it is QqNavigationLayer }
            } else listOf(branch)
            val hidden = originals.map(::NativeView)
            layer.translationZ = (originals.maxOfOrNull(View::getZ) ?: 0f) + 1f
            host.addView(layer, layout)
            check(layer.isAttachedToWindow)
            layer.requestFocus()
            val observer = host.viewTreeObserver
            val refresh = ViewTreeObserver.OnPreDrawListener {
                // The layer stays while the drawer is closed, so the next slide-in already shows it. It follows the
                // native panel's position and visibility, so a closed drawer never covers the home page or takes its taps.
                if (!root.isAttachedToWindow) {
                    remove(activity)
                } else {
                    val open = root.isShown && root.visibleOnScreen()
                    layer.follow(root, host, open)
                    if (open) runCatching {
                        hidden.forEach(NativeView::hide)
                        layer.updateProfile()
                    }.onFailure { failOpen(activity, "profile state", root) }
                }
                true
            }
            bindings[activity] = Binding(root, host, layer, theme, host.width, targets, hidden, observer, refresh)
            hidden.forEach(NativeView::hide)
            observer.addOnPreDrawListener(refresh)
            host.post {
                if (bindings[activity]?.layer === layer) runtime.ctx.decorate(activity)
            }
            mounted = null
        }.onFailure { error ->
            mounted?.releaseStill()
            mounted?.takeIf { it.parent === host }?.let(host::removeView)
            failOpen(activity, error.message ?: "layout", root)
        }
    }

    /** A bound layer was built for [theme]; a layer from another theme or palette must not slide in. */
    fun bound(activity: Activity, theme: ThemeView?): Boolean = theme != null && bindings[activity]?.theme === theme

    fun remove(activity: Activity) {
        failed.remove(activity)
        release(activity)
    }

    private fun release(activity: Activity) {
        val binding = bindings.remove(activity) ?: return
        if (binding.observer.isAlive) binding.observer.removeOnPreDrawListener(binding.refresh)
        binding.hidden.forEach(NativeView::restore)
        binding.layer.releaseStill()
        binding.host.removeView(binding.layer)
    }

    private fun failOpen(activity: Activity, reason: String, root: ViewGroup? = null) {
        if (root != null) failed[activity] = root
        val replaced = bindings.containsKey(activity)
        release(activity)
        if (replaced) activity.window.decorView.post {
            if (!activity.isDestroyed) runtime.ctx.decorate(activity)
        }
        if (logged.put(activity, true) != true) runtime.ctx.backend.log("Kmeext QQ drawer kept the native view ($reason)")
    }
}

internal data class QqDrawerEntry(val name: String, val target: View)

internal data class QqDrawerTargets(
    val activity: Activity,
    val portrait: ImageView,
    val nickname: TextView,
    val status: View?,
    val sign: TextView?,
    val checked: View?,
    val native: Map<String, View>,
    val extras: List<QqDrawerEntry>,
    private val routes: Set<String>,
    private val frame: View?,
) {
    fun open(role: String): Boolean = runCatching {
        val target = native[role]
        when {
            target != null -> target.openDrawerTarget()
            role == "close" && frame != null -> {
                frame.javaClass.getMethod("b").invoke(frame)
                true
            }
            role in routes -> activity.openDrawerRoute(role)
            else -> false
        }
    }.getOrDefault(false)

    fun has(role: String) = role in native || role in routes

    fun isChecked(): Boolean {
        val labels = listOfNotNull(checked).asSequence() + native["checkIn"]?.tree().orEmpty()
        return labels.any { view -> view.isShown && view.label().let { "已打卡" in it || "已签到" in it } }
    }

    companion object {
        private const val PRO_AVATAR = "${QqFinders.MOBILE}.proavatar.QQProAvatarView"
        private const val FLASH_NICKNAME = "${QqFinders.MOBILE}.vas.flash.VipFlashNickNameView"
        private val names = mapOf(
            "profile" to setOf("个人资料", "查看个人资料", "我的资料"),
            "account" to setOf("切换账号", "切换帐号", "账号切换", "账号管理"),
            "signature" to setOf("编辑签名", "编辑个性签名", "个性签名", "添加个性签名"),
            "checkIn" to setOf("打卡", "签到", "去打卡", "已打卡", "已签到"),
            "scan" to setOf("扫一扫", "扫码", "扫二维码"),
            "groups" to setOf("发起群聊", "创建群聊", "新建群聊", "建群"),
            "wallet" to setOf("我的钱包", "QQ钱包", "钱包"),
            "files" to setOf("我的文件", "文件管理", "文件"),
            "favorites" to setOf("我的收藏", "消息收藏", "收藏"),
            "settings" to setOf("设置", "QQ设置", "Settings"),
            "close" to setOf("关闭侧栏", "收起侧栏", "返回", "关闭"),
            "help" to setOf("帮助", "QQ 帮助", "帮助与反馈", "查看帮助"),
            "lab" to setOf("QQ实验室", "实验室"),
        )
        private val required = setOf("profile", "checkIn", "scan", "groups", "wallet", "files", "favorites", "settings", "close", "account")

        fun read(activity: Activity, root: ViewGroup, host: ViewGroup, gap: (String) -> Unit = {}): QqDrawerTargets? {
            val scope = host.takeIf { it.isNativeDrawerContainer(root) } ?: root
            val views = scope.tree().filter(View::isShown).toList()
            val status = views.firstOrNull { it.isType(QqPages.DRAWER_STATUS) }
            val header = status?.parent as? View
            val headerRoot = header?.parent as? ViewGroup
            // QQ 9.3.90 (device dump 2026-12-09): the profile card holds QQProAvatarView#puw as a container
            // around QQProAvatarLayerImageView, and the nickname is VipFlashNickNameView#puu. Collapsed copies of
            // both exist for other card states. The card on screen wins; a laid-out copy is the fallback for a drawer
            // read before it is fully on screen.
            fun View.laidOut() = isShown && width > 0 && height > 0
            val portrait = (header?.tree()?.filterIsInstance<ImageView>()?.firstOrNull(View::isQqAvatarImage)
                ?: views.filterIsInstance<ImageView>().firstOrNull(View::isQqAvatarImage)
                ?: views.filterIsInstance<ImageView>().filter {
                    (it.parent as? View)?.isType(PRO_AVATAR) == true && it.laidOut()
                }.sortedWith(compareByDescending<ImageView> { it.visibleOnScreen() }.thenByDescending { it.width * it.height })
                    .firstOrNull()) ?: return null.also {
                    val pro = views.filterIsInstance<ImageView>().filter { (it.parent as? View)?.isType(PRO_AVATAR) == true }
                    gap("portrait (pro ${pro.size}, laid out ${pro.count { it.laidOut() }}, header ${header != null})")
                }
            // Take the nickname from the portrait's own card; an alternate card carries a same-sized copy.
            val card = portrait.parents().drop(1).take(4).toList()
            fun TextView.cardDistance() =
                card.indexOfFirst { ancestor -> parents().any { it === ancestor } }.takeIf { it >= 0 } ?: card.size
            val flash = views.filterIsInstance<TextView>().filter { it.isType(FLASH_NICKNAME) }
            val nickname = views.filterIsInstance<TextView>().filter {
                it.idName() == "pr3" || it.idName()?.contains("nickname", true) == true ||
                    it.isType(FLASH_NICKNAME) && it.laidOut() && it.text.isNotBlank()
            }.sortedWith(compareBy<TextView> { it.cardDistance() }.thenByDescending { it.visibleOnScreen() })
                .firstOrNull() ?: header?.tree()?.filterIsInstance<TextView>()?.filter {
                it.isShown && it.text.isNotBlank() && it.label() !in names.values.flatten() &&
                    it.parents().none { parent -> parent === status }
            }?.maxByOrNull(TextView::getTextSize)
                // After a cold start (device, 2026-12-10) QQ 9.3.90 shows the nickname as plain text beside the
                // portrait, outside the header, while both flash nickname views are still empty and unmeasured.
                ?: card.firstNotNullOfOrNull { ancestor ->
                    (ancestor as? ViewGroup)?.tree()?.filterIsInstance<TextView>()?.filter {
                        it.laidOut() && it.text.isNotBlank() && it.label() !in names.values.flatten() &&
                            it.parents().none { parent -> parent === status } && it.besides(portrait)
                    }?.maxByOrNull(TextView::getTextSize)
                }
                // The card's own nickname view may not have its text yet when the drawer first opens. The layer reads
                // the text again on every frame, so the view itself is enough.
                ?: flash.filter { it.laidOut() && it.cardDistance() < card.size }.minByOrNull { it.cardDistance() }
                ?: return null.also {
                    val laidOut = flash.count { it.laidOut() }
                    val withText = flash.count { it.text.isNotBlank() }
                    gap("nickname (flash ${flash.size}, laid out $laidOut, with text $withText, header ${header != null})")
                }
            fun match(role: String) = views.filter { view ->
                view.label() in names.getValue(role) || (view as? TextView)?.text?.toString()?.trim() in names.getValue(role)
            }.mapNotNull { it.drawerClick(scope) }.distinct().singleOrNull()

            val native = names.keys.mapNotNull { role ->
                val target = match(role) ?: when (role) {
                    "profile" -> portrait.drawerClick(scope)
                    "account" -> views.firstOrNull { it.idName() in setOf("switch_account", "account_switch") }
                        ?.drawerClick(scope)
                    // NTSideBar mappings in QQSettingMe V3 use the online status as their anchor.
                    "close" -> (headerRoot?.getChildAt(4) as? ViewGroup)?.getChildAt(1)?.drawerClick(scope)
                    "checkIn" -> {
                        val branch = headerRoot?.getChildAt(1) as? ViewGroup
                        (branch?.getChildAt(0) as? ViewGroup)?.getChildAt(1)?.drawerClick(scope)
                    }
                    else -> null
                }
                target?.let { role to it }
            }.toMap()
            val frame = root.parents().firstOrNull { it.isType("com.tencent.mobileqq.activity.recent.DrawerFrame") }
            val missing = required.filter { it !in native && (it != "close" || frame == null) }
            val routes = (missing + "account").filterNot { it in native }.mapNotNull { role ->
                val available = when (role) {
                    "account" -> activity.qqPublicFragment("account.fragment.AccountManagerFragment") != null
                    "settings" -> activity.qqPublicFragment("setting.main.MainSettingFragment") != null
                    else -> activity.qqDrawerRoute(role) != null
                }
                role.takeIf { available }
            }.toSet()
            missing.filter { it !in routes }.takeIf { it.isNotEmpty() }?.let { absent ->
                gap("missing ${absent.joinToString(",")}")
                return null
            }
            val used = native.values.toSet()
            val extras = views.mapNotNull { label ->
                val name = label.label()
                if (name.isBlank() || label === nickname || label === portrait ||
                    label.parents().any { it === status }) return@mapNotNull null
                val target = label.drawerClick(scope)?.takeUnless { it in used } ?: return@mapNotNull null
                val caption = if (name == "帮助") "QQ 帮助" else name
                QqDrawerEntry(caption, target)
            }.distinctBy(QqDrawerEntry::target)
            val checked = views.firstOrNull { it.label() in setOf("已打卡", "已签到") }
            val sign = views.filterIsInstance<TextView>().firstOrNull {
                it.idName()?.contains("signature", true) == true
            }
            return QqDrawerTargets(activity, portrait, nickname, status, sign, checked, native, extras, routes, frame)
        }
    }
}

private fun View.drawerClick(scope: View): View? =
    parents().takeWhile { it !== scope }.firstOrNull { it.isEnabled && it.hasOnClickListeners() }

internal fun View.openDrawerTarget(): Boolean =
    isAttachedToWindow && isShown && isEnabled && hasOnClickListeners() && performClick()

private fun Activity.openDrawerRoute(role: String): Boolean {
    val route = when (role) {
        "account" -> qqPublicFragment("account.fragment.AccountManagerFragment")
        "settings" -> qqPublicFragment("setting.main.MainSettingFragment")
        else -> qqDrawerRoute(role)
    } ?: return false
    return when (route) {
        is QqNavigationAction.Route -> {
            startActivity(route.intent)
            true
        }
        is QqNavigationAction.HostMethod -> route.tryOpen(this)
        is QqNavigationAction.Native -> route.target.openDrawerTarget()
    }
}
