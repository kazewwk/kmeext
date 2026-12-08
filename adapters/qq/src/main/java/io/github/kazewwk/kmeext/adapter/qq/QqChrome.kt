package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.dimImage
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
    private val contactImages = QqDrawableOverrides()
    private val contactColors = QqRowColors()
    private val overlays = QqSlotOverlays()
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
            "drawer.scale", "drawer.position", "aio.sessionResume", "aio.sessionIntent")) {
            runtime.after(key, Feature.ADAPTATION) { call, result ->
                val view = call.receiver as? View ?: result as? View
                val activity = view?.context?.activity() ?: QqReflect.call(call.receiver, "getActivity") as? Activity
                runtime.schedule(activity, key !in setOf("drawer.scale", "drawer.position", "main.listBg"))
            }
        }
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
                style(avatar, Feature.AVATAR) { it.avatar.qqAvatar(avatar) }
            }
        }
        when (page) {
            "main" -> {
                val theme = runtime.theme(activity)
                val model = theme?.model
                val search = signals.homeSearch
                if (search != null && theme != null) style(search) { surfaces.search(it, search, theme) }
                if (theme != null) ctx.style(activity, Feature.ICONS) { surfaces.homeLauncher(it, signals, theme) }
                val title = homeTitleArea(activity) as? ViewGroup ?: signals.homeTitle
                if (title != null && ctx.features.allows(Feature.LAYOUT)) {
                    model?.layout?.get("main")?.menuAtRight?.let { end -> style(title, Feature.LAYOUT) {
                        qqMoveTitleMenu(title, end, it)
                    } }
                }
            }
            "chat" -> {
                signals.chatTitle?.let { bar ->
                    val model = runtime.theme(activity)?.model
                    val module = model?.layout?.get("chat")?.kmeerModule ?: model?.layout?.get("main")?.kmeerModule
                    if (module == null) title(bar) else {
                        val authored = ctx.themes.current?.light?.model?.components?.titleBar?.background
                            ?.forState(VisualState.NORMAL)
                        val dark = runtime.theme(activity)?.dark == true
                        style(bar, Feature.BAR) { styler ->
                            styleKmeerChatTitle(styler, bar, module, authored, dark)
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
                val dim = if (chatModule != null && chatTheme?.dark == true) .62f else 0f
                val sharedField = chatModule == "hana" || chatModule == "amai"
                if (inputBar != null) {
                    style(inputBar, Feature.BAR) {
                        if (chatModule == null) {
                            it.bars.input(inputBar, signals.edit, signals.send as? TextView, behindContent = true)
                        } else {
                            it.bars.restore(inputBar, signals.edit, signals.send)
                            // The default Flower and Sweet row shows only chat_edit_bg behind the editor and send button.
                            val rowArtwork = inputStyle?.background?.takeUnless { sharedField } ?: Background.None
                            it.chatInputBackground(inputBar, rowArtwork, dim)
                        }
                    }
                    val shortcuts = signals.inputIcons
                    if (shortcuts != null && shortcuts !== inputBar) {
                        val nested = shortcuts.parents().any { it === inputBar }
                        val fill = inputStyle?.buttonsBackground ?: inputStyle?.background.takeUnless { nested }
                            ?: Background.None.takeIf { chatModule != null }
                        if (fill != null) style(shortcuts, Feature.BAR) { it.chatInputBackground(shortcuts, fill, dim) }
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
                                inputArtwork.field(styler, signals, artwork, radius = 20f, dim = dim)
                            } else {
                                styler.chatInputBackground(input, artwork, dim, radius = 20f)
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
                            styler.kmeerText(input, text, minimumRatio = 4.5)
                            styler.kmeerText(input, hint, hint = true, minimumRatio = 4.5)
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
                val darkPanel = model.color("surface").takeIf { theme.dark && model.layout["main"]?.kmeerModule != null }
                style(channel) { styler ->
                    val labels = channel.tree().filterIsInstance<TextView>().filter { it.visibleOnScreen() && it.text.isNotBlank() }
                    if (darkPanel != null) {
                        styler.background(channel, Background.Color(darkPanel))
                        val ink = model.components.listItem?.titleColor ?: model.tokens.colors["textPrimary"]
                        if (ink != null) labels.forEach { styler.text(it, ink) }
                    } else {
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
            }
            "contacts" -> applyContacts(activity, signals)
            "drawer" -> signals.drawer?.let { drawer(it, signals.drawerList) }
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

    fun restoreContacts(activity: Activity) {
        contactImages.restore(activity)
        contactColors.restore(activity)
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
        styler: WindowStylers, bar: ViewGroup, module: String, authored: Background?, dark: Boolean,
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
        val drawable = if (bitmap?.hasVisiblePixels() != false) styler.drawable(bar, fill) else null
        if (dark && drawable != null) drawable.colorFilter = LightingColorFilter(0xff606060.toInt(), 0)
        styler.backgroundDrawable(bar, drawable ?: ColorDrawable(Color.TRANSPARENT))
    }

    private fun WindowStylers.chatInputBackground(view: View, fill: Background, dim: Float, radius: Float = 0f) {
        if (dim > 0f && fill != Background.None) {
            drawable(view, fill, radius)?.let { artwork ->
                artwork.dimImage(dim)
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

    private fun Bitmap.hasVisiblePixels(): Boolean {
        if (!hasAlpha()) return true
        val row = IntArray(width)
        for (y in 0 until height) {
            getPixels(row, 0, width, 0, y, width, 1)
            if (row.any { Color.alpha(it) > 0 }) return true
        }
        return false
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

    private fun contactRow(row: View, header: Boolean) {
        val activity = row.context.activity() ?: return
        val model = runtime.theme(activity)?.model ?: return
        val spec = model.components.contacts ?: return
        val layout = model.layout["contacts"]
        val module = model.layout["main"]?.kmeerModule
        val rowHeight = layout?.contactRowHeight ?: 80f.takeIf { module != null }
        val cardInset = layout?.contactCardInset ?: 15f.takeIf { module in setOf("usagi", "ocha", "breeze", "rrine") }
        style(row) { styler ->
            if (header) {
                styler.components.restore(row)
                val inset = layout?.contactGroupInset ?: 20f.takeIf { module != null }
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

    private fun drawer(root: ViewGroup, content: ViewGroup?) {
        val labels = root.tree().filterIsInstance<TextView>().filter { it.isShown && it.text.isNotBlank() }.toList()
        val menu = if (content is android.widget.ScrollView) content.getChildAt(0) as? ViewGroup else content
        val parts = qqDrawerParts(menu, labels)
        val skin = runtime.theme(root.context)?.model?.components?.drawerPanel
        style(root) { styler ->
            parts.profile?.let { styler.components.drawerProfile(it, parts.nickname) }
            parts.groups.forEachIndexed { index, group ->
                styler.components.drawerMenu(group, index)
                val text = skin?.menuTextColor
                group.tree().filterIsInstance<TextView>().forEach { label ->
                    styler.components.customText(label, text, label.textColors) {
                        host, colors -> (host as TextView).setTextColor(colors)
                    }
                }
            }
            parts.footer?.let(styler.components::drawerBottom)
            if (skin != null) styler.drawerDetails(root, parts, skin, overlays)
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

internal fun qqDrawerParts(menu: ViewGroup?, labels: List<TextView>): QqDrawerParts {
    val nickname = labels.firstOrNull { it.idName() == "pr3" || it.idName()?.contains("nickname") == true }
    val profile = nickname?.parent as? View
    // A Settings entry in the scrollable list is a menu item; the fixed entry is the footer.
    val footer = labels.firstOrNull { label ->
        label.label() in setOf("设置", "Settings") && label.parents().none { it === menu }
    }?.parent as? View
    val groups = if (menu == null) emptyList() else (0 until menu.childCount).map(menu::getChildAt).filter { group ->
        labels.any { label -> label !== nickname && label.parents().any { it === group } }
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
