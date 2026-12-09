// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Rect
import android.graphics.PorterDuff
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.render.InsetCardDrawable
import io.github.kazewwk.kmeext.render.StateDrawableFactory
import io.github.kazewwk.kmeext.render.VisualStates
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.lang.ref.WeakReference
import java.util.WeakHashMap

internal class QqChrome(private val runtime: QqRuntime) {
    private val ctx get() = runtime.ctx
    private val splash = QqDrawableOverrides()
    private val inputArtwork = QqInputArtwork(runtime)
    private val surfaces = QqChromeSurfaces(runtime)
    private val homeMisc = QqHomeMisc()
    private val contactImages = QqDrawableOverrides()
    private val contactsChrome = QqContactsChrome(runtime)
    private val contactColors = QqRowColors()
    private val contactRows = WeakHashMap<View, QqContactRowKind>()
    private val overlays = QqSlotOverlays()
    private val themedRefresh = WeakHashMap<View, Boolean>()
    private val paintingRefresh = ThreadLocal<Boolean>()
    private val homeTitleAreas = WeakHashMap<Activity, WeakReference<View>>()
    private var nextInputBarWarning = 0L

    fun install() {
        runtime.hook(View::class.java.getMethod("performClick"), Feature.TOUCH, HookCallbacks(after = { call, result ->
            val button = call.receiver as View
            if (result == true && button.isType("${QqFinders.AIO}.input.AIOInputSendBtn") && button.isEnabled) {
                val activity = button.context.activity()
                if (activity != null && ctx.pages.page(activity).key == "chat") {
                    val xy = IntArray(2)
                    button.getLocationOnScreen(xy)
                    ctx.touchBurst(activity, io.github.kazewwk.kmeext.theme.model.BurstTrigger.SEND,
                        xy[0] + button.width / 2f, xy[1] + button.height / 2f)
                }
            }
            result
        }))
        for (key in listOf("main.listBg", "main.handleSuperThemeBg", "main.initDynamicTheme",
            "contacts.controller", "contacts.superBg", "contacts.skinBg", "contacts.themeChanged",
            "aio.root", "tab.legacy", "tab.modern", "tab.changed",
            "drawer.position", "aio.sessionResume", "aio.sessionIntent")) {
            runtime.after(key, Feature.ADAPTATION) { call, result ->
                val view = call.receiver as? View ?: result as? View
                val activity = view?.context?.activity() ?: QqReflect.call(call.receiver, "getActivity") as? Activity
                runtime.schedule(activity, key !in setOf("drawer.position", "main.listBg"))
            }
        }
        runtime.after("drawer.scale", Feature.LAYOUT) { call, _ ->
            val drawer = call.receiver as? View ?: return@after
            val activity = drawer.context.activity() ?: return@after
            if (kmeerHomeEnabled(activity)) {
                val home = QqReflect.read(drawer, "w") as? View
                    ?: drawer.tree().firstOrNull { it.isType("com.tencent.mobileqq.activity.recent.cur.DragFrameLayout") }
                home?.let { QqHomeMisc.resetDrawerScale(it) }
            }
            runtime.schedule(activity)
        }
        runtime.hook(runtime.named("com.tencent.biz.qui.noticebar.QUINoticeBarManager", "f", View::class.java),
            Feature.LAYOUT, HookCallbacks(before = { call ->
                val view = call.args.firstOrNull() as? View ?: return@HookCallbacks
                val activity = view.context.activity() ?: return@HookCallbacks
                if (view.isQqNoticeBar() && ctx.pages.page(activity).key == "main" && kmeerHomeEnabled(activity)) {
                    call.returnEarly(false)
                }
            }))
        runtime.after("aio.notification", Feature.ADAPTATION) { call, _ ->
            val notifications = QqReflect.call(call.receiver, "getHostView") as? View ?: return@after
            runtime.schedule(notifications.context)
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
        installRefreshGuide()
        for (name in listOf("refreshTip", "refreshTipLegacy")) {
            runtime.after("main.$name", Feature.BAR) { call, _ ->
                val root = call.receiver as? View ?: return@after
                homeTitle(root)
            }
        }
        runtime.after("list.littleEar", Feature.COMPONENTS) { _, value ->
            val root = value as? View ?: return@after
            homeMisc.rememberEar(root)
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
                    if (row != null) contactRow(row, when {
                        row.qqInactiveGroupRow() -> QqContactRowKind.INACTIVE
                        key == "friendChild" -> QqContactRowKind.FRIEND
                        key == "troopChild" -> QqContactRowKind.GROUP
                        else -> QqContactRowKind.HEADING
                    })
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

    private fun installRefreshGuide() {
        val layout = runtime.method("list.hongBaoDraw") ?: return
        val guide = runtime.method("list.hongBaoGuide") ?: return
        runtime.hook(layout, Feature.TRANSPARENCY, HookCallbacks(replace = { call, next ->
            val view = call.receiver as? View
            val activity = view?.context?.activity()
            if (activity == null || themedRefresh[view] != true || ctx.pages.page(activity).key != "main") next()
            else {
                paintingRefresh.set(true)
                try { next() } finally { paintingRefresh.remove() }
            }
        }))
        runtime.hook(guide, Feature.TRANSPARENCY, HookCallbacks(replace = { call, next ->
            val canvas = call.args.firstOrNull() as? Canvas
            if (paintingRefresh.get() != true || canvas == null) next()
            else {
                // The holiday painter can keep advancing the original QQ refresh animation.
                val save = canvas.save()
                try {
                    canvas.clipRect(0, 0, 0, 0)
                    next()
                } finally {
                    canvas.restoreToCount(save)
                }
            }
        }))
    }

    private val qzsRows = QqConversationRowGeometry()
    private val backplates = QqAvatarBackplates(runtime)
    private val kmeerDrawer = QqKmeerDrawer(runtime)
    private val header = QqHomeHeader(runtime)
    private val shortcuts = QqHomeShortcuts(runtime, header)

    private fun kmeerHomeEnabled(activity: Activity) =
        runtime.allowsWallpaper(activity) && ctx.features.allows(Feature.LAYOUT) &&
            runtime.theme(activity)?.model?.layout?.get("main")?.kmeerModule != null

    fun homeNavigation(activity: Activity, page: String, signals: QqViewSignals) {
        homeMisc.apply(activity, signals.content, signals.homeList, page == "main" && !signals.twoLevelOpen &&
            kmeerHomeEnabled(activity))
        val theme = runtime.theme(activity).takeIf { ctx.features.allows(Feature.ICONS) }
        // Release the title proxy before the mini-app panel takes ownership of the original views.
        if (page == "main" && signals.twoLevelOpen) header.remove(activity)
        val area = homeTitleArea(activity)
        val add = if (page == "main" && theme?.model?.layout?.get("main")?.kmeerModule != null)
            header.findAdd(activity, signals, area) else null
        shortcuts.bind(activity, page, signals, theme, add)
        header.bind(activity, page, signals, theme, area, add, shortcuts.hasHomeMenu(activity))
    }

    fun syncHomeHeader(activity: Activity) = header.syncUnread(activity)

    fun restoreNavigation(activity: Activity) {
        kmeerDrawer.remove(activity)
        header.remove(activity)
        shortcuts.remove(activity)
        homeMisc.apply(activity, null, null, false)
    }

    fun apply(activity: Activity, page: String, signals: QqViewSignals) {
        // A bound Kmeer drawer stays in its panel while the home tabs show, so it slides in and out with the panel
        // instead of QQ's own drawer. drawer() replaces or removes it once the drawer is the page again.
        val drawerTheme = runtime.theme(activity)
        val keepDrawer = page in HOME_TABS && drawerTheme?.qqDrawerModule() in QQ_REPLACEMENT_DRAWERS &&
            kmeerDrawer.bound(activity, drawerTheme) && ctx.features.allows(Feature.LAYOUT) && runtime.allowsWallpaper(activity)
        if (ctx.pages.page(activity).excluded || !keepDrawer && (page != "drawer" || signals.drawer == null)) {
            kmeerDrawer.remove(activity)
        }
        if (page == "login") {
            restoreSplash(activity)
            applyLogin(activity, signals)
            return
        }
        if (page == "splash") {
            val widget = signals.activeSplash ?: return
            val spec = runtime.theme(activity)?.model?.surface("splash")
            val logo = runtime.method("splash.widget")?.invoke(widget) as? ImageView
            if (logo != null) {
                val image = spec?.logo?.takeIf { ctx.features.allows(Feature.ICONS) }?.let { drawable(logo, it) }
                splash.override(logo, image, true)
            }
            val hostBackground = runtime.method("splash.backgroundImage")?.invoke(widget) as? ImageView
            if (hostBackground != null) {
                val useKmeext = ctx.features.allows(Feature.BACKGROUND) &&
                    spec?.background != null && spec.background != Background.None
                val replacement = if (useKmeext) ColorDrawable(Color.TRANSPARENT) else null
                splash.override(hostBackground, replacement, true)
            }
            return
        }
        restoreSplash(activity)
        if (page != "contacts") restoreContacts(activity)
        if (ctx.pages.page(activity).excluded) return
        if (page in setOf("main", "contacts", "discover", "channel")) {
            (signals.homeTitle?.parent as? View)?.let { homeTitle(it) }
            signals.tab?.let { bar ->
                val theme = runtime.theme(activity)
                if (theme != null) style(bar, Feature.BAR) { surfaces.tab(it, bar, theme) }
            }
            signals.homeAvatar?.let { avatar ->
                style(avatar, Feature.AVATAR) {
                    if (runtime.theme(activity)?.model?.layout?.get("main")?.kmeerModule == null) it.avatar.qqAvatar(avatar)
                    else it.avatar.restore(avatar)
                }
            }
        }
        when (page) {
            "main" -> {
                val theme = runtime.theme(activity)
                val model = theme?.model
                signals.hongBaoRefresh?.let { refresh ->
                    val hasBackdrop = theme != null && runtime.allowsWallpaper(activity) && ctx.features.allows(Feature.BACKGROUND) &&
                        theme.qqDefaultTransparency("main", theme.model.surface("main")).let {
                            it.transparent == true && it.background != null && it.background != Background.None
                        }
                    if (hasBackdrop) themedRefresh[refresh] = true else themedRefresh.remove(refresh)
                }
                val search = signals.homeSearch
                if (search != null && theme != null) style(search) { surfaces.search(it, search, theme) }
                if (theme != null) ctx.style(activity, Feature.COMPONENTS) { surfaces.refresh(it, signals, theme) }
                val title = homeTitleArea(activity) as? ViewGroup ?: signals.homeTitle
                if (title != null && ctx.features.allows(Feature.LAYOUT)) {
                    model?.layout?.get("main")?.menuAtRight?.let { end -> style(title, Feature.LAYOUT) {
                        qqMoveTitleMenu(title, end, it)
                    } }
                }
            }
            "chat" -> {
                signals.notificationContainer?.takeIf(View::visibleOnScreen)?.let { todo ->
                    val theme = runtime.theme(activity)
                    if (theme?.model?.layout?.get("main")?.kmeerModule != null) style(todo) {
                        surfaces.groupTodo(it, todo, theme)
                    }
                }
                signals.chatTitle?.let { bar ->
                    val model = runtime.theme(activity)?.model
                    val module = model?.layout?.get("chat")?.kmeerModule ?: model?.layout?.get("main")?.kmeerModule
                    if (module == null) title(bar) else {
                        val authored = ctx.themes.current?.light?.model?.components?.titleBar?.background
                            ?.forState(VisualState.NORMAL)
                        val darkSurface = runtime.theme(activity)?.takeIf { it.dark }?.darkPanelColor(ctx.themes.current?.light)
                        style(bar, Feature.BAR) { styler ->
                            styleKmeerChatTitle(styler, bar, module, authored, darkSurface)
                        }
                    }
                    val label = bar.tree().filterIsInstance<TextView>()
                        .filter { it.isShown && it.text.isNotBlank() && it.javaClass.simpleName == "CommonTextView" }
                        .maxByOrNull { it.textSize }
                    if (label != null) style(bar) { styler ->
                        val theme = runtime.theme(activity) ?: return@style
                        styler.components.chatTitle(label, null, null)
                        val title = theme.model.components.titleBar
                        val color = theme.model.components.chatTitle?.textColor
                            ?: if (module != null) StateValue(ThemeColor(0xff666666.toInt())) else title?.textColor
                        if (module != null && color != null) styler.kmeerText(label, color)
                        else styler.qqReadableText(label, color, runtime.qqTitleSurfaceColor(bar, title?.background, theme.dark))
                    }
                    style(bar, Feature.ICONS) { styler ->
                        runtime.theme(activity)?.let { surfaces.chatActions(styler, bar, it) }
                    }
                }
                val chatTheme = runtime.theme(activity)
                val chatLayout = chatTheme?.model?.layout
                val chatModule = chatLayout?.get("chat")?.kmeerModule ?: chatLayout?.get("main")?.kmeerModule
                val inputBar = signals.inputBar
                val authoredInput = if (chatModule == null) null else ctx.themes.current?.light?.model?.components
                val inputStyle = if (chatModule != null) authoredInput?.inputBar else chatTheme?.model?.components?.inputBar
                val darkSurface = chatTheme?.takeIf { it.dark }?.darkPanelColor(ctx.themes.current?.light)
                val sharedField = chatModule == "hana" || chatModule == "amai"
                if (inputBar != null) {
                    style(inputBar, Feature.BAR) {
                        if (chatModule == null) {
                            it.bars.input(inputBar, signals.edit, signals.send as? TextView, behindContent = true)
                        } else {
                            it.bars.restore(inputBar, signals.edit, signals.send)
                            // The default Flower and Sweet row shows only chat_edit_bg behind the editor and send button.
                            val rowArtwork = inputStyle?.background?.takeUnless { sharedField } ?: Background.None
                            it.chatInputBackground(inputBar, rowArtwork, darkSurface, opaque = chatModule == "scarlet")
                        }
                    }
                    val shortcuts = signals.inputIcons
                    if (shortcuts != null && shortcuts !== inputBar) {
                        val nested = shortcuts.parents().any { it === inputBar }
                        val fill = inputStyle?.buttonsBackground ?: inputStyle?.background.takeUnless { nested }
                            ?: Background.None.takeIf { chatModule != null }
                        if (fill != null) style(shortcuts, Feature.BAR) {
                            it.chatInputBackground(shortcuts, fill, darkSurface, opaque = chatModule == "scarlet")
                        }
                    }
                } else if ((signals.edit?.visibleOnScreen() == true || signals.chatList?.visibleOnScreen() == true) &&
                    ctx.features.allows(Feature.BAR) &&
                    runtime.theme(activity)?.model?.components?.inputBar?.background != null
                ) {
                    val now = SystemClock.uptimeMillis()
                    if (now >= nextInputBarWarning) {
                        nextInputBarWarning = now + 60_000
                        ctx.backend.log("Kmeext QQ skipped styling the chat input bar because its bounds could not be verified")
                    }
                }
                signals.edit?.let { input ->
                    style(input) { styler ->
                        val theme = runtime.theme(activity) ?: return@style
                        val field = theme.model.components.inputField
                        val bar = theme.model.components.inputBar
                        val module = theme.model.layout["chat"]?.kmeerModule ?: theme.model.layout["main"]?.kmeerModule
                        if (module != null) {
                            val fill = authoredInput?.inputField?.background ?: inputStyle?.fieldBackground
                                ?: kmeerChatFieldDefault(module)
                            val artwork = if (fill is Background.Color && fill.color.alpha == 0) Background.None else fill
                            if (artwork != Background.None && sharedField) {
                                inputArtwork.field(styler, signals, artwork, radius = 20f, darkSurface = darkSurface)
                            } else {
                                styler.chatInputBackground(input, artwork, darkSurface, radius = 20f)
                            }
                            styler.kmeerEditorPadding(input, module)
                            field?.hintText?.get()?.let { hint ->
                                val original = input.hint
                                styler.onVisualRestore(input, "qq:inputThemeHint") { (it as TextView).hint = original }
                                input.hint = hint
                            }
                        } else {
                            styler.components.inputField(input, restore = false)
                            if (theme.dark && bar?.fieldBackground != null) {
                                // The example's dark field includes its own native-size fill.
                                styler.background(input, bar.fieldBackground, bar.fieldRadius ?: 0f, behindContent = true)
                            }
                        }
                        val kmeerLight = module != null && !theme.dark
                        val nativeText = if (kmeerLight) 0xff444444.toInt() else input.currentTextColor
                        val nativeHint = if (kmeerLight) 0x88444444.toInt() else input.currentHintTextColor
                        val text = field?.textColor ?: bar?.textColor ?: StateValue(ThemeColor(nativeText))
                        val hint = field?.hintColor ?: bar?.hintColor ?: StateValue(ThemeColor(nativeHint))
                        if (module != null) {
                            styler.kmeerText(input, text, minimumRatio = 5.0)
                            styler.kmeerText(input, hint, hint = true, minimumRatio = 5.0)
                        } else {
                            styler.text(input, text)
                            styler.hint(input, hint, minimumRatio = 4.5)
                        }
                    }
                }
                ctx.style(activity, Feature.ICONS) {
                    inputArtwork.apply(it, signals, runtime.theme(activity)?.model?.icons.orEmpty())
                }
                signals.panel?.let { panel -> style(panel) { it.components.morePanel(panel) } }
            }
            "channel" -> signals.channelRoot?.let { channel ->
                val theme = runtime.theme(activity) ?: return@let
                val model = theme.model
                style(channel) { styler ->
                    val labels = channel.tree().filterIsInstance<TextView>().filter { it.visibleOnScreen() && it.text.isNotBlank() }
                    val pageColor = runtime.qqTitleSurfaceColor(channel, theme.qqChannelSurface().background, theme.dark)
                    for (label in labels) {
                        val surface = label.parents().takeWhile { it !== channel }.firstNotNullOfOrNull {
                            (it.background as? ColorDrawable)?.color?.takeIf { color -> Color.alpha(color) == 255 }
                        } ?: pageColor
                        styler.components.restore(label)
                        styler.qqReadableText(label, model.components.listItem?.titleColor, surface)
                    }
                }
            }
            "contacts" -> applyContacts(activity, signals)
            "drawer" -> signals.drawer?.let { drawer(it, signals.drawerList) }
            "settings", "secondary" -> {
                val theme = runtime.theme(activity)
                if (page == "settings" && theme != null) ctx.style(activity, Feature.AVATAR) {
                    backplates.settings(it, signals.views, theme)
                }
                val backdrop = theme?.takeIf { page == "secondary" }?.qqSecondarySurface()?.background
                val itemBackground = theme?.model?.components?.secondary?.itemBackground
                val kmeer = theme?.model?.layout?.get("main")?.kmeerModule != null
                val forward = kmeer && activity.javaClass.name == QqPages.FORWARD_HISTORY
                val qzsModule = theme?.model?.layout?.get("main")?.kmeerModule.takeIf {
                    page == "secondary" && signals.isGroupAssistant && runtime.allowsWallpaper(activity)
                }
                val darkFill = (itemBackground?.forState(VisualState.NORMAL) as? Background.Color)?.takeIf {
                    page == "secondary" && theme?.dark == true && theme.model.layout["main"]?.kmeerModule != null
                }
                val lightShape = if (darkFill != null) runtime.assets()?.snapshot?.light?.model?.components
                    ?.secondary?.itemBackground?.forState(VisualState.NORMAL) as? Background.Image else null
                if (page == "secondary" && theme != null) signals.secondaryNav?.let { nav ->
                    style(nav) { styler ->
                        val ink = theme.model.tokens.colors["textPrimary"]
                        if (forward) styler.qqForwardLabels(nav, ink)
                        else {
                            val base = runtime.qqTitleSurfaceColor(nav, backdrop, theme.dark)
                            nav.tree().filterIsInstance<TextView>().forEach {
                                styler.qqReadableText(it, ink, base)
                            }
                        }
                    }
                }
                for (row in signals.views) {
                    if (page == "settings" && !QqIcons.settingRow(row)) continue
                    if (page == "secondary" && !row.isType(QqFinders.SWIPE) &&
                        !row.javaClass.simpleName.endsWith("RecentContactItemLayout")) continue
                    style(row) {
                        if (page == "settings") it.components.settingsItem(row)
                        else if (forward && theme != null) {
                            it.qqForwardLabels(row, theme.model.tokens.colors["textPrimary"])
                        } else {
                            val shape = if (lightShape != null && darkFill != null) {
                                it.qqTintedShape(row, lightShape, darkFill.color.argb)
                            } else null
                            val qzsInset = if (qzsModule == null) 0 else row.dp(if (qzsModule == "breeze") 15 else 18)
                            val qzsShape = if (qzsModule == null) null else shape ?: it.drawable(row, itemBackground)
                            if (qzsModule != null && qzsShape != null) {
                                it.backgroundDrawable(row, InsetCardDrawable(qzsShape, Rect(qzsInset, 0, qzsInset, 0)))
                            } else if (shape == null) it.components.secondaryItem(row)
                            else it.backgroundDrawable(row, shape)
                            if (qzsModule != null && ctx.features.allows(Feature.LAYOUT)) {
                                val rowLabels = row.tree().filterIsInstance<TextView>().filter { it.text.isNotBlank() }.take(2).toList()
                                val avatar = row.tree().filterIsInstance<ImageView>().firstOrNull { it.isQqAvatarImage() }
                                val views = listOfNotNull(row, avatar) + rowLabels
                                views.forEach { view -> it.onVisualRestore(view, "qq:qzs-row") { child -> qzsRows.restore(child) } }
                                qzsRows.apply(row, row, qzsModule, avatar, rowLabels.getOrNull(0), rowLabels.getOrNull(1), null,
                                    rowInset = qzsInset)
                                // The authored Qzs row binds the group's name; QQ's stock acknowledgment duplicates the page title.
                                rowLabels.getOrNull(1)?.takeIf { it.text.toString() == "已收进群助手" }?.let(qzsRows::hide)
                            }
                            if (theme != null) {
                                val base = runtime.qqTitleSurfaceColor(row, itemBackground ?: backdrop, theme.dark)
                                row.tree().filterIsInstance<TextView>().forEach { label ->
                                    it.qqReadableText(label, theme.model.tokens.colors["textPrimary"], base)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun applyLogin(activity: Activity, signals: QqViewSignals) {
        val theme = runtime.theme(activity) ?: return
        val spec = theme.qqLoginSurface()
        val button = signals.loginButton
        val darkPanel = theme.takeIf { it.dark }?.darkPanelColor(ctx.themes.current?.light)
        val graphic = if (button != null && darkPanel == null && ctx.features.allows(Feature.ICONS)) {
            spec.loginButton?.let { drawable(button, it) }?.let { QqGlyphDrawable(it, glyphSize = 1) }
        } else null
        if (button != null) {
            splash.override(button, graphic, false)
            if (darkPanel != null) style(button) { styler ->
                val plate = GradientDrawable().apply {
                    setColor(darkPanel)
                    cornerRadius = button.dp(26).toFloat()
                }
                val ink = theme.model.color("accent")?.argb ?: Color.WHITE
                val feedback = qqReadableColor(ink, darkPanel)
                styler.backgroundDrawable(button, RippleDrawable(
                    ColorStateList.valueOf(0x33000000 or (feedback and 0xffffff)), plate, null))
            }
        }
        signals.loginLogo?.let { logo ->
            val image = spec.logo?.takeIf { ctx.features.allows(Feature.ICONS) }?.let { drawable(logo, it) }
            splash.override(logo, image, true)
        }
        signals.loginFields.forEach { view ->
            style(view) { styler ->
                val surface = darkPanel ?: qqChromeTint(theme)
                val fill = Background.Color(ThemeColor(surface))
                styler.background(view, fill, radius = 40f)
                val readable = qqSurfaceColor(fill, theme.dark)
                view.tree().filterIsInstance<android.widget.EditText>().forEach { field ->
                    val primary = theme.model.tokens.colors["textPrimary"]
                    val hint = theme.model.tokens.colors["textSecondary"]
                    styler.qqReadableText(field, primary, readable)
                    styler.hint(field, qqReadableStates(hint, field.currentHintTextColor, readable))
                }
            }
        }
        if (button is TextView) style(button) { styler ->
            if (graphic != null) {
                val original = button.textColors
                styler.onVisualRestore(button, "qq:login-glyph") { (it as TextView).setTextColor(original) }
                button.setTextColor(Color.TRANSPARENT)
            } else if (darkPanel != null) {
                val ink = theme.model.tokens.colors["textPrimary"] ?: StateValue(ThemeColor(button.textColors.defaultColor))
                val disabled = ink.disabled ?: theme.model.color("textSecondary")
                    ?: ThemeColor(button.textColors.getColorForState(intArrayOf(-android.R.attr.state_enabled), button.currentTextColor))
                styler.qqReadableText(button, ink.copy(disabled = disabled), darkPanel)
            } else if (spec.background != null && spec.background != Background.None) {
                val ink = theme.model.tokens.colors["textPrimary"] ?: StateValue(ThemeColor(button.currentTextColor))
                styler.kmeerText(button, ink, minimumRatio = 4.7)
            }
        }
    }

    fun restoreSplash(activity: Activity) = splash.restore(activity)

    fun restoreContacts(activity: Activity) {
        contactImages.restore(activity)
        contactColors.restore(activity)
        contactsChrome.restore(activity)
    }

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

    private fun styleKmeerChatTitle(
        styler: WindowStylers, bar: ViewGroup, module: String, authored: Background?, darkSurface: Int?,
    ) {
        styler.bars.restore(bar)
        // C1942 paints Rabbit/Flan on the title strip. Ccon uses chat_title0_bg on
        // the inner action group, while Ling's art comes from ChatFG.
        val fill = when (module) {
            "usagi", "breeze", "rrine" -> authored
            "scarlet" -> when (authored) {
                is Background.Layers -> authored.layers.filterIsInstance<Background.Image>().lastOrNull()
                is Background.Image -> authored
                else -> null
            }
            else -> null
        }
        val bitmap = (fill as? Background.Image)?.src?.normal?.let { runtime.image(bar, it)?.bitmap }
        val drawable = if (bitmap?.hasVisiblePixels() != false) styler.drawable(bar, fill, fitFixedRegions = true) else null
        if (darkSurface != null) {
            val darkDrawable = drawable?.apply {
                colorFilter = LightingColorFilter(darkSurface, 0)
            }
            styler.backgroundDrawable(bar, darkDrawable ?: ColorDrawable(
                if (module == "rrine") darkSurface else Color.TRANSPARENT,
            ))
        } else styler.backgroundDrawable(bar, drawable ?: ColorDrawable(Color.TRANSPARENT))
    }

    private fun WindowStylers.chatInputBackground(
        view: View, fill: Background, darkSurface: Int?, radius: Float = 0f, opaque: Boolean = false,
    ) {
        if (opaque && darkSurface != null) {
            background(view, Background.Color(ThemeColor(darkSurface)), radius, behindContent = true)
            if (fill != Background.None) drawable(view, fill, radius, fitFixedRegions = true)?.let { artwork ->
                artwork.colorFilter = LightingColorFilter(darkSurface, 0)
                layerOnBackground(view, artwork, key = "qq:composerArtwork")
            }
        } else if (fill is Background.Image || fill is Background.Layers || darkSurface != null && fill != Background.None) {
            drawable(view, fill, radius, fitFixedRegions = true)?.let { artwork ->
                if (darkSurface != null) artwork.colorFilter = LightingColorFilter(darkSurface, 0)
                backgroundDrawable(view, artwork)
            }
        } else background(view, fill, radius, behindContent = true)
    }

    private fun kmeerChatFieldDefault(module: String): Background {
        // C1950 setRabbit/setFlower/setSweet, setCcon and setTea call m4108 with these fills.
        return when (module) {
            "scarlet", "rrine" -> Background.None
            "breeze" -> Background.Color(ThemeColor(0xfff4f4f4.toInt()))
            "ocha" -> Background.Color(ThemeColor(0xefffffff.toInt()))
            else -> Background.Color(ThemeColor(0xeffff1ed.toInt()))
        }
    }

    private fun WindowStylers.kmeerEditorPadding(editor: TextView, module: String) {
        val density = editor.resources.displayMetrics.density
        val side = ((if (module == "rrine") 12f else 16f) * density).toInt()
        val vertical = (6f * density).toInt()
        if (editor.paddingLeft == side && editor.paddingRight == side &&
            editor.paddingTop == vertical && editor.paddingBottom == vertical) return
        val relative = editor.isPaddingRelative
        val leading = if (relative) editor.paddingStart else editor.paddingLeft
        val trailing = if (relative) editor.paddingEnd else editor.paddingRight
        val top = editor.paddingTop
        val bottom = editor.paddingBottom
        onVisualRestore(editor, "qq:inputPadding") {
            if (relative) it.setPaddingRelative(leading, top, trailing, bottom)
            else it.setPadding(leading, top, trailing, bottom)
        }
        editor.setPadding(side, vertical, side, vertical)
    }

    private fun title(view: View, divider: View? = null) {
        val labels = view.tree().filterIsInstance<TextView>().filter { it.text.isNotEmpty() }.take(8).toList()
        style(view, Feature.BAR) { styler ->
            styler.bars.title(view, labels.firstOrNull(), divider = divider)
            styler.bars.titleItems(labels.drop(1), emptyList())
        }
    }

    private fun applyContacts(activity: Activity, signals: QqViewSignals) {
        val theme = runtime.theme(activity) ?: return restoreContacts(activity)
        val surface = theme.qqDefaultTransparency("contacts", theme.qqContactsSurface())
        val revealWallpaper = ctx.features.allows(Feature.BACKGROUND) && ctx.features.allows(Feature.TRANSPARENCY) &&
            surface.transparent == true && surface.background != null && surface.background != Background.None &&
            runtime.allowsWallpaper(activity)
        contactImages.restore(activity)
        if (revealWallpaper) signals.contactBackdrops.forEach {
            contactImages.override(it, ColorDrawable(Color.TRANSPARENT), image = true)
        }
        if (theme.model.layout["main"]?.kmeerModule != null) {
            if (runtime.allowsWallpaper(activity)) {
                ctx.style(activity, Feature.COMPONENTS) { styler -> contactsChrome.apply(activity, signals, theme, styler) }
                val pager = signals.contactsPager
                contactRows.entries.map { it.key to it.value }.forEach { (row, kind) ->
                    if (row.isAttachedToWindow && row.parents().any { it === pager }) contactRow(row, kind)
                }
            } else contactsChrome.restore(activity)
            return
        }
        val card = signals.contactTopCard ?: return
        style(card) { stylers ->
            stylers.components.contactTopCard(card)
            card.tree().filterIsInstance<TextView>().forEach { view ->
                stylers.components.customText(view, theme.model.components.contacts?.topCard?.textColor, view.textColors) {
                    host, colors -> (host as TextView).setTextColor(colors)
                }
            }
        }
    }

    private fun contactRow(row: View, kind: QqContactRowKind) {
        val activity = row.context.activity() ?: return
        val theme = runtime.theme(activity) ?: return
        val model = theme.model
        if (model.layout["main"]?.kmeerModule != null) {
            contactRows[row] = kind
            if (ctx.pages.page(activity).key == "contacts" && runtime.allowsWallpaper(activity)) {
                style(row) { styler ->
                    row.tree().forEach { child ->
                        contactColors.restore(child)
                        styler.components.restore(child)
                    }
                    runtime.styleKmeerContactRow(row, kind, theme, contactColors, styler)
                }
            }
            return
        }
        val header = kind == QqContactRowKind.HEADING
        val spec = model.components.contacts ?: return
        val layout = model.layout["contacts"]
        val rowHeight = layout?.contactRowHeight
        val cardInset = layout?.contactCardInset
        style(row) { styler ->
            if (header) {
                styler.components.restore(row)
                val inset = layout?.contactGroupInset
                if (inset != null && ctx.features.allows(Feature.LAYOUT)) qqContactGroupInset(row, inset, styler)
            } else {
                styler.components.card(row)
                if (cardInset != null) model.components.card?.let { card ->
                    styler.background(row, card.background, card.radius ?: 0f,
                        io.github.kazewwk.kmeext.theme.model.Insets(cardInset, 0f, 0f, 0f))
                }
                if (rowHeight != null && ctx.features.allows(Feature.LAYOUT)) qqContactRowHeight(row, rowHeight, styler)
            }
            for (view in row.tree()) {
                when {
                    view is TextView -> styler.components.contactItem(view)
                    view.isType(QqFinders.SINGLE_LINE) -> {
                        val current = QqReflect.call(view, "getTextColor") as? ColorStateList ?: continue
                        val replacement = spec.itemTextColor?.stateColors(current.defaultColor)
                        contactColors.override(view, -1, current, replacement)
                    }
                }
            }
        }
    }

    /**
     * Binds the Kmeer drawer as soon as QQ's drawer starts to slide in over a home tab, so the first slide after a
     * start shows it as well. The drawer becomes the page only once it has slid in (see QqViewSignals.drawer).
     * Returns true when a layer was added, which the caller must lay out before drawing.
     */
    fun preloadDrawer(activity: Activity, signals: QqViewSignals): Boolean {
        if (ctx.pages.page(activity).let { it.excluded || it.key !in HOME_TABS }) return false
        val root = signals.slidingDrawer() ?: return false
        val theme = runtime.theme(activity) ?: return false
        val module = theme.qqDrawerModule()?.takeIf { it in QQ_REPLACEMENT_DRAWERS } ?: return false
        if (kmeerDrawer.bound(activity, theme) || !ctx.features.allows(Feature.LAYOUT) ||
            !runtime.allowsWallpaper(activity)) return false
        style(root, Feature.LAYOUT) { styler ->
            kmeerDrawer.bind(activity, root, theme, styler, module, theme.model.layout["drawer"]?.preset ?: 0)
        }
        return kmeerDrawer.bound(activity, theme)
    }

    private fun drawer(root: ViewGroup, content: ViewGroup?) {
        val activity = root.context.activity() ?: return
        val theme = runtime.theme(activity)
        if (theme == null) {
            kmeerDrawer.remove(activity)
            return
        }
        val layout = theme.model.layout["drawer"]
        val module = theme.qqDrawerModule()
        if (module in QQ_REPLACEMENT_DRAWERS) {
            if (!ctx.features.allows(Feature.LAYOUT) || !runtime.allowsWallpaper(activity)) {
                kmeerDrawer.remove(activity)
                return
            }
            style(root, Feature.LAYOUT) { styler ->
                kmeerDrawer.bind(activity, root, theme, styler, checkNotNull(module), layout?.preset ?: 0)
            }
            return
        }
        kmeerDrawer.remove(activity)
        val labels = root.tree().filterIsInstance<TextView>().filter { it.isShown && it.text.isNotBlank() }.toList()
        val menu = if (content is android.widget.ScrollView) content.getChildAt(0) as? ViewGroup else content
        val header = root.tree().firstOrNull { it.isType(QqPages.DRAWER_STATUS) }?.parent as? View
        val parts = qqDrawerParts(menu, labels, header)
        val skin = theme.model.components.drawerPanel
        style(root, Feature.AVATAR) { backplates.drawer(it, root, theme) }
        style(root) { styler ->
            if (module != null) surfaces.drawerActions(styler, root, menu, theme)
            parts.profile?.let { styler.components.drawerProfile(it, parts.nickname) }
            parts.groups.forEachIndexed { index, group ->
                styler.components.drawerMenu(group, index)
                val base = runtime.qqTitleSurfaceColor(group, skin?.menuBackgrounds?.getOrNull(index), theme.dark)
                group.tree().filterIsInstance<TextView>().forEach { label ->
                    styler.qqReadableText(label, skin?.menuTextColor, base)
                }
            }
            parts.footer?.let(styler.components::drawerBottom)
            if (skin != null) {
                styler.drawerDetails(root, parts, skin, overlays)
                if (theme.dark && (skin.profileCardTop != null || skin.profileCardBottom != null)) {
                    // Recolor only the newly constructed Kmeer profile backing and retain the authored shape.
                    parts.profile?.background?.mutate()?.apply {
                        setTint(qqChromeTint(theme) or 0xff000000.toInt())
                        setTintMode(PorterDuff.Mode.SRC_IN)
                    }
                }
            }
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
        view.tree().forEach { child ->
            contactColors.restore(child)
            styler.components.restore(child)
            styler.icons.restore(child)
        }
    }

    private fun style(view: View, feature: Feature = Feature.COMPONENTS, block: (WindowStylers) -> Unit) {
        runtime.activity(view.context)?.let { ctx.style(it, feature, block) }
    }
}

internal data class QqDrawerParts(
    val profile: View?,
    val nickname: TextView?,
    val groups: List<View>,
    val footer: View?,
)

internal fun qqDrawerParts(menu: ViewGroup?, labels: List<TextView>, header: View? = null): QqDrawerParts {
    val nickname = labels.firstOrNull { it.idName() == "pr3" || it.idName()?.contains("nickname") == true }
        ?: header?.tree()?.filterIsInstance<TextView>()?.filter { it in labels }?.maxByOrNull { it.textSize }
    val profile = header ?: nickname?.parent as? View
    // A Settings entry in the scrollable list is a menu item; the fixed entry is the footer.
    val settings = labels.firstOrNull { label ->
        label.qqDrawerRole() == "settings" && label.parents().none { it === menu }
    }
    val holder = settings?.parent as? View
    val container = holder?.parent as? ViewGroup
    val footer = container?.takeIf {
        holder.hasOnClickListeners() && it.childCount == 2 &&
            (0 until it.childCount).all { index -> it.getChildAt(index).hasOnClickListeners() }
    } ?: holder
    val groups = if (menu == null) emptyList() else (0 until menu.childCount).map(menu::getChildAt).filter { group ->
        group !== profile && labels.any { label -> label !== nickname && label.parents().any { it === group } }
    }
    return QqDrawerParts(profile, nickname, groups, footer)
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
