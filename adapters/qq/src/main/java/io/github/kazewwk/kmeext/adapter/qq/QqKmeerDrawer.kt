// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.OverlayLayer
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import java.util.WeakHashMap

internal val QQ_REPLACEMENT_DRAWERS = setOf("hana", "scarlet", "usagi", "rrine", "amai", "ocha")

internal fun ThemeView.qqDrawerModule() = model.layout["drawer"]?.kmeerModule ?: model.layout["main"]?.kmeerModule

internal fun ThemeView.qqKmeerDrawerSurface(): SurfaceStyle {
    val surface = model.surface("drawer")
    if (qqDrawerModule() == null) return surface
    val wallpaper = surface.background?.takeUnless { it == Background.None } ?: return surface
    val underlay = Background.Color(ThemeColor(if (dark) qqChromeTint(this) else Color.WHITE))
    return surface.copy(background = if (wallpaper is Background.Layers) {
        val visible = if (qqDrawerModule() == "rrine") wallpaper.layers.filterNot { it is Background.Image && it.foreground }
            else wallpaper.layers
        wallpaper.copy(layers = listOf(underlay) + visible)
    } else Background.Layers(listOf(underlay, wallpaper)))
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

    fun bind(
        activity: Activity, root: ViewGroup, theme: ThemeView, styler: WindowStylers, module: String, preset: Int,
    ) {
        if (!runtime.ctx.features.allows(Feature.LAYOUT) || !runtime.allowsWallpaper(activity)) {
            remove(activity)
            return
        }
        val host = root.qqDrawerMount() ?: return failOpen(activity, "mount")
        if (!host.isAttachedToWindow || host.width == 0 || host.height == 0) return
        val current = bindings[activity]
        val targets = QqDrawerTargets.read(activity, root, host)
            ?: return failOpen(activity, "native entries")
        if (current?.native === root && current.theme === theme && current.targets == targets) return
        remove(activity)

        var mounted: QqKmeerDrawerView? = null
        runCatching {
            val layer = QqKmeerDrawerView(activity, styler, theme, module, preset, targets) { role ->
                failOpen(activity, "action $role")
            }
            layer.build()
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
                if (!root.isAttachedToWindow || !root.visibleOnScreen()) {
                    remove(activity)
                } else {
                    hidden.forEach(NativeView::hide)
                    layer.updateProfile()
                }
                true
            }
            bindings[activity] = Binding(root, host, layer, theme, targets, hidden, observer, refresh)
            hidden.forEach(NativeView::hide)
            observer.addOnPreDrawListener(refresh)
            host.post {
                if (bindings[activity]?.layer === layer) runtime.ctx.decorate(activity)
            }
            mounted = null
        }.onFailure { error ->
            mounted?.takeIf { it.parent === host }?.let(host::removeView)
            failOpen(activity, error.message ?: "layout")
        }
    }

    fun remove(activity: Activity) {
        val binding = bindings.remove(activity) ?: return
        if (binding.observer.isAlive) binding.observer.removeOnPreDrawListener(binding.refresh)
        binding.hidden.forEach(NativeView::restore)
        binding.host.removeView(binding.layer)
    }

    private fun failOpen(activity: Activity, reason: String) {
        remove(activity)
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
        when (role) {
            "mod", "help", "lab" -> {
                activity.startActivity(managerIntent(role))
                true
            }
            else -> {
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
            }
        }
    }.getOrDefault(false)

    fun has(role: String) = role in native || role in routes

    fun isChecked(): Boolean = checked?.isShown == true || native["checkIn"]?.tree()?.any { view ->
        view.label().let { "已打卡" in it || "已签到" in it }
    } == true

    companion object {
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
            "refresh" to setOf("刷新", "刷新侧栏"),
        )
        private val required = setOf("profile", "checkIn", "scan", "groups", "wallet", "files", "favorites", "settings", "close", "account")

        fun read(activity: Activity, root: ViewGroup, host: ViewGroup): QqDrawerTargets? {
            val scope = host.takeIf { it.isNativeDrawerContainer(root) } ?: root
            val views = scope.tree().filter(View::isShown).toList()
            val status = views.firstOrNull { it.isType(QqPages.DRAWER_STATUS) }
            val header = status?.parent as? View
            val headerRoot = header?.parent as? ViewGroup
            val portrait = (header?.tree()?.filterIsInstance<ImageView>()?.firstOrNull(View::isQqAvatarImage)
                ?: views.filterIsInstance<ImageView>().firstOrNull(View::isQqAvatarImage)) ?: return null
            val nickname = views.filterIsInstance<TextView>().firstOrNull {
                it.idName() == "pr3" || it.idName()?.contains("nickname", true) == true
            } ?: header?.tree()?.filterIsInstance<TextView>()?.filter {
                it.isShown && it.text.isNotBlank() && it.label() !in names.values.flatten() &&
                    it.parents().none { parent -> parent === status }
            }?.maxByOrNull(TextView::getTextSize) ?: return null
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
            if (missing.any { it !in routes }) return null
            val used = native.values.toSet()
            val extras = views.mapNotNull { label ->
                val name = label.label()
                if (name.isBlank() || label === nickname || label === portrait ||
                    label.parents().any { it === status }) return@mapNotNull null
                val target = label.drawerClick(scope)?.takeUnless { it in used } ?: return@mapNotNull null
                QqDrawerEntry(name, target)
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
    if (route is QqNavigationAction.Route) startActivity(route.intent) else route.open(this)
    return true
}

private fun managerIntent(role: String) = Intent()
    .setClassName("io.github.kazewwk.kmeext", "io.github.kazewwk.kmeext.ui.MainActivity")
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    .putExtra("io.github.kazewwk.kmeext.drawer.destination", role)
