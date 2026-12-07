package io.github.kazewwk.velum.adapter.qq

import android.app.Activity
import android.app.Dialog
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import io.github.kazewwk.velum.engine.Feature
import io.github.kazewwk.velum.engine.HookCallbacks
import io.github.kazewwk.velum.engine.OverlayLayer
import io.github.kazewwk.velum.engine.SpecMapper
import io.github.kazewwk.velum.engine.WindowStylers
import io.github.kazewwk.velum.render.DecorationLayerView
import io.github.kazewwk.velum.render.StateDrawableFactory
import io.github.kazewwk.velum.render.VisualStates
import io.github.kazewwk.velum.theme.model.AssetRef
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.Decoration
import io.github.kazewwk.velum.theme.model.ParticleLayer
import io.github.kazewwk.velum.theme.model.StateValue
import io.github.kazewwk.velum.theme.model.ThemeModel
import io.github.kazewwk.velum.theme.model.VisualState
import java.lang.ref.WeakReference
import java.util.WeakHashMap

internal class QqChrome(private val runtime: QqRuntime) {
    private val ctx get() = runtime.ctx
    private val splash = QqDrawableOverrides()
    private val homeTitleAreas = WeakHashMap<Activity, WeakReference<View>>()
    private val adjustedHomeDecorations = WeakHashMap<DecorationLayerView, Unit>()
    private var nextInputBarWarning = 0L

    fun install() {
        for (key in listOf("main.listBg", "main.handleSuperThemeBg", "main.initDynamicTheme",
            "contacts.controller", "contacts.superBg", "contacts.skinBg", "contacts.themeChanged",
            "aio.root", "aio.notification", "tab.legacy", "tab.modern", "tab.changed",
            "drawer.scale", "drawer.position", "aio.sessionResume", "aio.sessionIntent")) {
            runtime.after(key, Feature.ADAPTATION) { call, result ->
                val view = call.receiver as? View ?: result as? View
                val activity = view?.context?.activity() ?: QqReflect.call(call.receiver, "getActivity") as? Activity
                runtime.schedule(activity, key !in setOf("drawer.scale", "drawer.position", "main.listBg"))
            }
        }
        runtime.after("list.twoLevel", Feature.TRANSPARENCY) { call, _ ->
            val panel = call.args.firstOrNull() as? View ?: return@after
            runtime.schedule(panel.context, true)
        }
        runtime.constructor("list.twoLevelCreate")?.let {
            runtime.hook(it, Feature.TRANSPARENCY, HookCallbacks(after = { call, result ->
                runtime.schedule((call.receiver as? View)?.context, true)
                result
            }))
        }
        runtime.after("main.titleBar", Feature.BAR) { call, _ ->
            (call.args.getOrNull(1) as? View)?.let { homeTitle(it, rememberArea = true) }
        }
        for (name in listOf("clearStatusBarBg", "onPostThemeChanged", "setStatusInfoGuideBg")) {
            runtime.after("main.$name", Feature.BAR) { call, _ ->
                val area = QqReflect.read(call.receiver, "mTitleArea") as? View ?: return@after
                val divider = QqReflect.read(call.receiver, "mStatusTitleDivider") as? View
                homeTitle(area, divider, rememberArea = true)
                val guide = QqReflect.read(call.receiver, "mStatusInfoGuide") as? View
                if (guide != null) style(guide) { it.components.card(guide) }
            }
        }
        for (name in listOf("refreshTip", "refreshTipLegacy")) {
            runtime.after("main.$name", Feature.BAR) { call, _ ->
                val root = call.receiver as? View ?: return@after
                homeTitle(root)
            }
        }
        runtime.after("list.littleEar", Feature.COMPONENTS) { _, value ->
            val root = value as? View ?: return@after
            style(root) { it.components.card(root) }
        }
        for ((key, convert) in mapOf("troopHeader" to 0, "friendHeader" to 0, "troopGroup" to 2,
            "friendGroup" to 2, "troopChild" to 3, "friendChild" to 2)) {
            runtime.hook("contacts.$key", Feature.COMPONENTS, HookCallbacks(
                before = { call ->
                    (call.args.getOrNull(convert) as? View)?.let(::restore)
                },
                after = { call, value ->
                    val row = value as? View ?: call.args.getOrNull(convert) as? View
                    if (row != null) contactRow(row, key.endsWith("Header") || key.endsWith("Group"))
                    value
                },
            ))
        }
        runtime.after("popup.plus", Feature.COMPONENTS) { _, value -> (value as? View)?.let { popup(it, false) } }
        val popup = PopupWindow::class.java.getMethod("showAtLocation", View::class.java, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        runtime.hook(popup, Feature.COMPONENTS, HookCallbacks(after = { call, result ->
            val host = call.receiver as PopupWindow
            val content = host.contentView ?: return@HookCallbacks result
            if (host.javaClass.name == "com.tencent.qqnt.aio.widget.BubblePopupWindow") popup(content, true)
            result
        }))
        runtime.hook(PopupWindow::class.java.getMethod("dismiss"), Feature.COMPONENTS, HookCallbacks(before = { call ->
            val host = call.receiver as PopupWindow
            if (host.javaClass.name.startsWith("com.tencent.")) host.contentView?.let(::restore)
        }))
        runtime.hook(Dialog::class.java.getMethod("show"), Feature.COMPONENTS, HookCallbacks(after = { call, result ->
            (call.receiver as Dialog).takeIf { isQqDialog(it) }?.let(::dialog)
            result
        }))
        runtime.hook(Dialog::class.java.getMethod("dismiss"), Feature.COMPONENTS, HookCallbacks(before = { call ->
            val dialog = call.receiver as Dialog
            if (isQqDialog(dialog)) (QqReflect.read(dialog, "rootView") as? View)?.let(::restore)
        }))
        runtime.after("splash.widget", Feature.ICONS) { _, value ->
            val logo = value as? ImageView ?: return@after
            val screen = logo.context.activity() ?: return@after
            splash.override(logo, runtime.theme(screen)?.model?.surface("splash")?.logo?.let { drawable(logo, it) }, true)
            runtime.schedule(screen)
        }
        runtime.after("splash.image", Feature.BACKGROUND) { call, _ -> runtime.schedule((call.receiver as? View)?.context, true) }
    }

    fun apply(activity: Activity, page: String, signals: QqViewSignals) {
        if (page == "login") {
            applyLogin(activity, signals)
            return
        }
        if (page == "splash") {
            val widget = signals.widget ?: return
            val spec = runtime.theme(activity)?.model?.surface("splash")
            val logo = runtime.method("splash.widget")?.invoke(widget) as? ImageView
            if (logo != null) {
                val image = spec?.logo?.takeIf { ctx.features.allows(Feature.ICONS) }?.let { drawable(logo, it) }
                splash.override(logo, image, true)
            }
            val hostBackground = runtime.method("splash.backgroundImage")?.invoke(widget) as? ImageView
            if (hostBackground != null) {
                val useVelum = ctx.features.allows(Feature.BACKGROUND) &&
                    spec?.background != null && spec.background != Background.None
                val replacement = if (useVelum) android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT) else null
                splash.override(hostBackground, replacement, true)
            }
            return
        }
        restoreSplash(activity)
        if (ctx.pages.page(activity).excluded) return
        if (page in setOf("main", "contacts", "discover")) {
            (signals.homeTitle?.parent as? View)?.let { homeTitle(it) }
            signals.tab?.let { bar ->
                style(bar, Feature.BAR) { it.bars.tab(bar) }
                bar.tree().filterIsInstance<TextView>().filter { QqPages.tab(it.label()) != null }.forEach { label ->
                    style(label, Feature.BAR) { it.bars.tab(bar, label) }
                }
            }
            signals.homeTitle?.tree()?.firstOrNull { it.idName() == "conversation_head" }?.let { avatar ->
                style(avatar, Feature.AVATAR) { it.avatar.apply(avatar) }
            }
        }
        when (page) {
            "main" -> adjustHomeDecorations(activity, signals)
            "chat" -> {
                signals.chatTitle?.let { bar ->
                    title(bar)
                    val label = bar.tree().filterIsInstance<TextView>()
                        .filter { it.isShown && it.text.isNotBlank() && it.javaClass.simpleName == "CommonTextView" }
                        .maxByOrNull { it.textSize }
                    if (label != null) style(bar) { it.components.chatTitle(label, null, null) }
                }
                val inputBar = signals.inputBar
                if (inputBar != null) {
                    style(inputBar, Feature.BAR) { it.bars.input(inputBar, signals.edit) }
                } else if ((signals.edit?.visibleOnScreen() == true || signals.chatList?.visibleOnScreen() == true) &&
                    ctx.features.allows(Feature.BAR) &&
                    runtime.theme(activity)?.model?.components?.inputBar?.background != null
                ) {
                    val now = SystemClock.uptimeMillis()
                    if (now >= nextInputBarWarning) {
                        nextInputBarWarning = now + 60_000
                        ctx.backend.log("Velum QQ skipped styling the chat input bar because its bounds could not be verified")
                    }
                }
                signals.edit?.let { input -> style(input) { it.components.inputField(input, restore = false) } }
                signals.panel?.let { panel -> style(panel) { it.components.morePanel(panel) } }
            }
            "contacts" -> signals.views.firstOrNull { it.idName() == "b7z" }?.let { card ->
                val labels = card.tree().filterIsInstance<TextView>().toList()
                style(card) { styler ->
                    styler.components.contactTopCard(card)
                    labels.forEach { styler.components.contactTopCard(it, it) }
                }
            }
            "drawer" -> signals.drawer?.let(::drawer)
            "settings", "secondary" -> {
                for (row in signals.views) {
                    if (page == "settings" && !QqIcons.settingRow(row)) continue
                    if (page == "secondary" && !row.isType(QqFinders.SWIPE) &&
                        !row.javaClass.simpleName.endsWith("RecentContactItemLayout")) continue
                    style(row) {
                        if (page == "settings") it.components.settingsItem(row) else it.components.secondaryItem(row)
                    }
                }
            }
        }
    }

    private fun adjustHomeDecorations(activity: Activity, signals: QqViewSignals) {
        if (!ctx.features.allows(Feature.DECORATIONS) || !runtime.hasHomeArtwork(activity)) return
        val parent = runtime.bindings(activity, "main").backgroundContainer ?: signals.content
        val back = parent?.getChildAt(0) as? OverlayLayer ?: return
        val layer = (0 until back.childCount).map(back::getChildAt).filterIsInstance<DecorationLayerView>().singleOrNull()
            ?: return
        if (layer in adjustedHomeDecorations) return
        val decorations = runtime.theme(activity)?.model?.homeBackdropDecorations() ?: return
        val assets = runtime.assets() ?: return
        layer.setDecorations(decorations.mapNotNull(SpecMapper(assets.resolve)::decoration))
        adjustedHomeDecorations[layer] = Unit
    }

    private fun applyLogin(activity: Activity, signals: QqViewSignals) {
        val spec = runtime.assets()?.snapshot?.view(QqColors.nightTheme(activity.classLoader) == true)
            ?.model?.surface("splash")?.loginButton
        val button = signals.views.firstOrNull {
            it is Button && (it.label().lowercase() in setOf("登录", "登 录", "log in", "login") ||
                it.idName() in setOf("login", "login_btn", "login_button"))
        } ?: return
        if (ctx.features.allows(Feature.ICONS)) splash.override(button, spec?.let { drawable(button, it) }, false)
        else splash.restore(button)
    }

    fun restoreSplash(activity: Activity) = splash.restore(activity)

    private fun drawable(view: View, style: StateValue<AssetRef>): Drawable? {
        val normal = style.normal?.let { runtime.image(view, it) } ?: return null
        return StateDrawableFactory.drawables(VisualStates(normal, style.pressed?.let { runtime.image(view, it) },
            style.selected?.let { runtime.image(view, it) }, style.disabled?.let { runtime.image(view, it) }))
    }

    fun homeTitleArea(activity: Activity): View? =
        homeTitleAreas[activity]?.get()?.takeIf { it.isAttachedToWindow }

    private fun homeTitle(view: View, divider: View? = null, rememberArea: Boolean = false) {
        val activity = runtime.activity(view.context) ?: return
        if (rememberArea && homeTitleAreas[activity]?.get() !== view) {
            homeTitleAreas[activity] = WeakReference(view)
            runtime.schedule(activity)
        }
        if (ctx.pages.page(activity).key == "main" && runtime.hasHomeArtwork(activity)) {
            val labels = view.tree().filterIsInstance<TextView>().filter { it.text.isNotEmpty() }.take(8).toList()
            style(view, Feature.BAR) {
                it.bars.restore(view, divider)
                it.bars.titleItems(labels, emptyList())
            }
        } else {
            title(view, divider)
        }
    }

    private fun title(view: View, divider: View? = null) {
        val labels = view.tree().filterIsInstance<TextView>().filter { it.text.isNotEmpty() }.take(8).toList()
        style(view, Feature.BAR) { styler ->
            styler.bars.title(view, labels.firstOrNull(), divider = divider)
            styler.bars.titleItems(labels.drop(1), emptyList())
        }
    }

    private fun contactRow(row: View, header: Boolean) {
        style(row) { styler ->
            if (header) styler.components.contactTopCard(row) else styler.components.card(row)
            row.tree().filterIsInstance<TextView>().forEach(styler.components::contactItem)
        }
    }

    private fun drawer(root: ViewGroup) {
        val scroll = root.tree().firstOrNull { it is android.widget.ScrollView }
        val rows = root.tree().filterIsInstance<TextView>().filter { it.isShown && it.text.isNotBlank() }.toList()
        val nickname = rows.firstOrNull { it.idName() == "pr3" || it.idName()?.contains("nickname") == true }
        val nameCard = nickname?.parent as? View
        val container = scroll?.let { (it as? ViewGroup)?.getChildAt(0) } as? ViewGroup
        style(root) { styler ->
            if (nameCard != null) styler.components.drawerProfile(nameCard, nickname)
            if (container != null) for (index in 0 until container.childCount) {
                val group = container.getChildAt(index)
                styler.components.drawerMenu(group, index)
                group.tree().filterIsInstance<TextView>().forEach { styler.components.drawerMenu(group, index, it) }
            }
            val settings = rows.firstOrNull { it.label() == "设置" }?.parent as? View
            if (settings != null) styler.components.drawerBottom(settings)
        }
    }

    private fun popup(root: View, message: Boolean) {
        val model = runtime.theme(root.context)?.model ?: return
        style(root) { styler ->
            val labels = root.tree().filterIsInstance<TextView>().toList()
            if (message) {
                styler.components.messageMenu(root)
                labels.forEach { styler.components.messageMenu(root, it) }
            } else {
                styler.components.popupMenu(root)
                labels.forEach { styler.components.popupMenu(root, it) }
            }
        }
        if (!message) style(root, Feature.ICONS) { styler -> QqIcons.popup(root).forEach { styler.icons.apply(it, model.icons) } }
    }

    private fun dialog(dialog: Dialog) {
        val root = QqReflect.read(dialog, "rootView") as? View ?: return
        val title = QqReflect.read(dialog, "title") as? TextView
        val text = QqReflect.read(dialog, "text") as? TextView
        val divider = QqReflect.read(dialog, "dialogDivider") as? View
        val buttons = listOfNotNull(QqReflect.read(dialog, "lBtn") as? TextView, QqReflect.read(dialog, "rBtn") as? TextView)
        style(root) { it.components.dialog(root, title, text, divider, buttons) }
        val icons = runtime.theme(root.context)?.model?.icons ?: return
        style(root, Feature.ICONS) { styler -> QqIcons.dialog(root).forEach { styler.icons.apply(it, icons) } }
    }

    private fun isQqDialog(dialog: Dialog) =
        generateSequence(dialog.javaClass as Class<*>) { it.superclass }.any { it.name == "com.tencent.mobileqq.utils.QQCustomDialog" }

    private fun restore(view: View) = style(view) { styler ->
        view.tree().forEach { child -> styler.components.restore(child); styler.icons.restore(child) }
    }

    private fun style(view: View, feature: Feature = Feature.COMPONENTS, block: (WindowStylers) -> Unit) {
        runtime.activity(view.context)?.let { ctx.style(it, feature, block) }
    }
}

/** Keeps the QQ-owned drawable as the restore point across repeated application and host refreshes. */
internal class QqDrawableOverrides {
    private data class Entry(val image: Boolean, val original: Drawable?, val applied: Drawable)
    private val records = WeakHashMap<View, Entry>()

    fun override(view: View, value: Drawable?, image: Boolean) {
        restore(view)
        if (value == null) return
        val original = if (image) (view as ImageView).drawable else view.background
        records[view] = Entry(image, original, value)
        set(view, value, image)
    }

    fun restore(view: View) {
        val entry = records.remove(view) ?: return
        val current = if (entry.image) (view as ImageView).drawable else view.background
        if (current === entry.applied) set(view, entry.original, entry.image)
    }

    fun restore(activity: Activity) = records.keys.toList().filter { it.context.activity() === activity }.forEach(::restore)

    private fun set(view: View, value: Drawable?, image: Boolean) {
        if (image) {
            (view as ImageView).setImageDrawable(value)
        } else {
            val relative = view.isPaddingRelative
            val left = if (relative) view.paddingStart else view.paddingLeft
            val right = if (relative) view.paddingEnd else view.paddingRight
            val top = view.paddingTop
            val bottom = view.paddingBottom
            view.background = value
            if (relative) view.setPaddingRelative(left, top, right, bottom) else view.setPadding(left, top, right, bottom)
        }
    }
}


/** Packaged asset paths preserve the content digest, even for art inherited from a base theme. */
private val glassSampleDecorations = setOf(
    "a/e3c8878a5a21989e4251d87c640d988361c3506cef6f376f6f13c488d8480b93.png",
    "a/d32ec9f501046fe8e086796e66f9c3d95861c8136cd7a2ba9ace78acb52fa6cd.png",
)

internal fun ThemeModel.homeBackdropDecorations(): List<Decoration>? {
    val background = surface("main").background?.forState(VisualState.NORMAL)
    // A dedicated wallpaper carries its own art. Keep the sample theme's layered composition.
    if (background !is Background.Image && background !is Background.Video &&
        background !is Background.Animated && background !is Background.Slideshow
    ) return null
    val main = decorations["main"].orEmpty().filter { it.layer == ParticleLayer.BACK }
    val retained = main.filterNot { item ->
        val paths = item.src.normal?.paths.orEmpty()
        paths.isNotEmpty() && glassSampleDecorations.containsAll(paths)
    }
    if (retained.size == main.size) return null
    return decorations["global"].orEmpty().filter { it.layer == ParticleLayer.BACK } + retained
}
