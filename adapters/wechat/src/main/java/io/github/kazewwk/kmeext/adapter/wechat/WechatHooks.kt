package io.github.kazewwk.kmeext.adapter.wechat

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.TextView
import io.github.kazewwk.kmeext.adapter.wechat.WechatIconContrast.applyIcon
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnPreDraw
import io.github.kazewwk.kmeext.engine.BarStyler
import io.github.kazewwk.kmeext.engine.EngineContext
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.FeatureGate
import io.github.kazewwk.kmeext.engine.FinderResults
import io.github.kazewwk.kmeext.engine.HookCall
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.IconTarget
import io.github.kazewwk.kmeext.engine.LayoutTuner
import io.github.kazewwk.kmeext.engine.TransparencyController
import io.github.kazewwk.kmeext.engine.usesKmeerWechatLayout
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.Tint
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.util.WeakHashMap

/** Quiet time after the last repeated title repaint before the page is refreshed once (see refreshTitle). */
private const val TITLE_SETTLE_MS = 200L

internal class WechatHooks(
    private val ctx: EngineContext,
    private val found: FinderResults,
    private val views: WechatViews,
    private val images: MutableMap<View, String>,
) {
    private val diagnostics = mutableMapOf<String, Long>()
    private val bubbleLog = BubbleDiagnostics({ true }, { message ->
        renderDiagnostic("bubble", message.substringAfter(": "), verbose = message.endsWith("hook reached"))
    })

    fun renderDiagnostic(stage: String, reason: String, verbose: Boolean = false) {
        if (verbose && !ctx.features.settings.verbose) return
        val key = "$stage: $reason"
        val now = android.os.SystemClock.uptimeMillis()
        if (diagnostics[key]?.let { now - it < 10_000 } == true) return
        diagnostics[key] = now
        val message = "Kmeext WeChat $key"
        ctx.backend.log(message)
        ctx.status.log(message, if (verbose) "debug" else "warn")
    }
    private val bubbles = WechatBubbles(found, bubbleLog::report)
    private val pullDown = WechatPullDown(
        found.clazz("transparent.dynamicContainer"), found.field("panel.bounceBackdrop"),
    )
    private val activeTabs = WeakHashMap<Activity, WeakReference<ViewGroup>>()
    private var sawChatBind = false
    private val chatImages = WeakHashMap<Activity, WeakReference<ImageView>>()
    private val backgroundImage = found.field("chat.background.image")?.apply { isAccessible = true }
    private val tabIcons = WeakHashMap<ImageView, TabIcon>()
    private data class TabIcon(
        val page: String,
        val theme: ThemeView,
        val container: WeakReference<View>,
        val bar: WeakReference<ViewGroup>,
        val appearance: WechatTabIcon,
    )

    fun chatImage(activity: Activity): ImageView? = chatImages[activity]?.get()
    fun conversation(activity: Activity): String? = ctx.pages.page(activity).conversation
    fun labOverrides() = ctx.kmeerLab.overrides
    fun lightTheme() = ctx.themes.current?.light
    fun theme(activity: Activity) = ctx.theme(activity)
    private val embeddedChats = WeakHashMap<Activity, WeakReference<Any>>()
    private val activeInputs = WeakHashMap<Activity, WeakReference<View>>()
    private val pendingRefresh = WeakHashMap<Activity, Boolean>()
    private val titleValues = WeakHashMap<Activity, MutableMap<String, Any?>>()
    private val titleSettles = WeakHashMap<Activity, Runnable>()
    private val pagerPosition = found.method("tabs.current")?.apply { isAccessible = true }
    private val pagerField = found.method("tabs.selected")?.declaringClass?.declaredFields?.singleOrNull {
        it.type.name == WX_PAGER
    }?.apply { isAccessible = true }
    private val homeActivity = found.method("title.refresh")?.declaringClass?.declaredFields?.singleOrNull {
        Activity::class.java.isAssignableFrom(it.type)
    }?.apply { isAccessible = true }

    fun install() {
        installNavigation()
        installTransparency()
        installColors()
        installTabIcons()
        installBubbles()
        installListDrawing()
        installComponents()
    }

    private fun installNavigation() {
        after("launcher.resume", Feature.ADAPTATION) { call, _ ->
            val activity = call.receiver as Activity
            if (embeddedChats[activity]?.get() == null) updateTab(activity)
            refresh(activity)
        }
        after("tabs.selected", Feature.ADAPTATION) { call, _ ->
            val index = call.args[0] as Int
            val activity = (pagerField?.get(call.receiver) as? View)?.context?.activity() ?: return@after
            if (embeddedChats[activity]?.get() == null) {
                setTab(activity, index)
                refresh(activity)
            }
        }
        after("chat.fragment.content", Feature.ADAPTATION) { call, _ ->
            val root = call.args.firstOrNull() as? View ?: return@after
            call.receiver?.let { enterChat(root.context.activity(), it) }
        }
        after("chat.fragment.resume", Feature.ADAPTATION) { call, _ ->
            val fragment = call.receiver ?: return@after
            enterChat(fragment.fragmentActivity(), fragment)
        }
        after("chat.fragment.pause", Feature.ADAPTATION) { call, _ ->
            val fragment = call.receiver ?: return@after
            val activity = fragment.fragmentActivity() ?: return@after
            if (embeddedChats[activity]?.get() === fragment) {
                embeddedChats.remove(activity)
                ctx.pages.conversation(activity, null)
                ctx.pages.fragment(activity, null)
                updateTab(activity)
            }
        }
        after("chat.background", Feature.BACKGROUND) { call, _ ->
            val component = call.receiver ?: return@after
            val image = backgroundImage?.get(component) as? ImageView ?: return@after
            val activity = image.context.activity() ?: return@after
            chatImages[activity] = WeakReference(image)
            refresh(activity)
        }
        after("input.attached", Feature.BAR) { call, _ -> refresh(call.viewActivity()) }
        after("input.resize", Feature.BAR) { call, _ ->
            val activity = call.viewActivity() ?: return@after
            val input = (call.receiver as? ViewGroup)?.let(views::edit)
            if (input != null && input !== activeInputs[activity]?.get()) refresh(activity)
        }
        after("tabs.unread", Feature.BAR) { call, _ -> refresh(call.viewActivity()) }
        after("title.refresh", Feature.BAR) { call, _ ->
            refreshTitle(homeActivity?.get(call.receiver) as? Activity, "color", call.args.firstOrNull())
        }
        after("title.primary", Feature.BAR) { call, _ ->
            // A flat color compares by value; any other drawable only matches the same instance.
            val drawable = call.args.firstOrNull()
            refreshTitle(call.viewActivity(), "primary", (drawable as? ColorDrawable)?.color ?: drawable)
        }
        after("transparent.profile", Feature.TRANSPARENCY) { call, _ -> refresh(call.receiver?.fragmentActivity()) }
    }

    private fun enterChat(activity: Activity?, fragment: Any) {
        if (activity == null || !fragment.isHostType(CHAT_FRAGMENT)) return
        if (activity.isHostType(LAUNCHER)) {
            if (embeddedChats[activity]?.get() !== fragment) {
                embeddedChats[activity] = WeakReference(fragment)
                ctx.pages.fragment(activity, CHAT_FRAGMENT)
            }
        }
        if (ctx.pages.page(activity).key != "chat") return
        val args = fragment.javaClass.getMethod("getArguments").invoke(fragment) as? Bundle
        val user = args?.getString("Chat_User") ?: activity.intent?.getStringExtra("Chat_User")
        ctx.pages.conversation(activity, user?.takeIf(String::isNotBlank)?.let { "wechat:$it" })
        refresh(activity)
    }

    private fun updateTab(activity: Activity) {
        val root = activity.window.decorView
        val pager = root.tree().firstOrNull { it.isHostType(WX_PAGER) }
        val current = if (pager != null) pagerPosition?.invoke(pager) as? Int else null
        val fallback = views.tabs(root)?.let { bar ->
            runCatching { bar.javaClass.getMethod("getCurIdx").invoke(bar) as? Int }.getOrNull()
        }
        setTab(activity, current ?: fallback ?: 0)
    }

    private fun setTab(activity: Activity, index: Int) {
        if (index in WechatRules.tabPages.indices) ctx.pages.tab(activity, index.toString())
    }

    /**
     * WeChat repaints the home title from the conversation list's onScroll on every frame, nearly always with the
     * value it set last. Each refresh rebuilds the whole page, which took most of WeChat's main thread while the list
     * scrolled. A new value refreshes at once; a repeated one only schedules one refresh for when the calls stop.
     */
    private fun refreshTitle(activity: Activity?, source: String, value: Any?) {
        if (activity == null || activity.isDestroyed) return
        val values = titleValues.getOrPut(activity) { HashMap() }
        val changed = !values.containsKey(source) || values[source] != value
        values[source] = value
        val decor = activity.window.decorView
        titleSettles.remove(activity)?.let(decor::removeCallbacks)
        if (changed) return refresh(activity)
        val target = WeakReference(activity)
        val settle = Runnable { target.get()?.let { titleSettles.remove(it); refresh(it) } }
        titleSettles[activity] = settle
        decor.postDelayed(settle, TITLE_SETTLE_MS)
    }

    private fun refresh(activity: Activity?) {
        if (activity == null || activity.isDestroyed || pendingRefresh.put(activity, true) == true) return
        activity.window.decorView.post {
            pendingRefresh.remove(activity)
            ctx.hooks.run(Feature.ADAPTATION) { if (!activity.isDestroyed) ctx.decorate(activity) }
        }
    }

    private fun installTransparency() {
        found.method("list.backgroundPaint.draw")?.let { draw ->
            found.field("list.backgroundPaint")?.apply { isAccessible = true }?.let { field ->
                ctx.hook(draw, Feature.TRANSPARENCY, HookCallbacks(replace = { call, next ->
                    val view = call.receiver as View
                    val paint = if (TransparencyController.isLocked(view)) field.get(view) as? Paint else null
                    val alpha = paint?.alpha
                    if (paint != null) paint.alpha = 0
                    try { next() } finally { if (alpha != null) paint.alpha = alpha }
                }))
            }
        }
        for (key in listOf("transparent.gradientDraw", "transparent.taskDraw")) {
            found.method(key)?.let { draw ->
                ctx.hook(draw, Feature.TRANSPARENCY, HookCallbacks(before = { call ->
                    if (TransparencyController.isLocked(call.receiver as View)) call.returnEarly(null)
                }))
            }
        }
        found.method("transparent.bounceColor")?.declaringClass?.declaredMethods?.filter {
            it.name.startsWith("set") && "BgColor" in it.name &&
                it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
        }?.forEach { setter ->
            ctx.hook(setter, Feature.TRANSPARENCY, HookCallbacks(before = { call ->
                if (TransparencyController.isLocked(call.receiver as View)) call.returnEarly(null)
            }))
        }
        val draw = found.method("frosted.draw")
        val height = found.field("frosted.bottomHeight")?.apply { isAccessible = true }
        if (draw != null && height != null) {
            ctx.hook(draw, Feature.BAR, HookCallbacks(replace = { call, next ->
                val view = call.receiver as View
                val activity = view.context.activity()
                val bar = activity?.let { activeTabs[it]?.get() }
                val active = activity != null && bar != null && ctx.features.allows(Feature.BAR) &&
                    ctx.pages.page(activity).key in WechatRules.tabPages &&
                    BarStyler.ownsTabBackground(bar) && bar.isShownWithin(activity.window.decorView) &&
                    view.isShownWithin(activity.window.decorView)
                if (active) withZeroHeight(view, height, next) else next()
            }))
        }
    }

    private fun withZeroHeight(view: View, height: Field, draw: () -> Any?): Any? {
        val original = height.getInt(view)
        if (original == 0) return draw()
        height.setInt(view, 0)
        return try { draw() } finally { height.setInt(view, original) }
    }

    private fun installColors() {
        val int = Int::class.javaPrimitiveType!!
        for ((owner, name) in listOf(View::class.java to "setBackgroundColor", TextView::class.java to "setTextColor")) {
            ctx.hook(owner.getMethod(name, int), Feature.COLOR, HookCallbacks(before = ::brandColor))
        }
        val setResource = HookCallbacks(after = { call, result ->
            val view = call.receiver as ImageView
            val name = view.entryName(call.args[0] as Int)
            if (name == null) images.remove(view) else images[view] = name
            result
        })
        val iconClasses = listOf(
            "$WECHAT.ui.widget.imageview.WeImageView", "$WECHAT.ui.widget.imageview.WeImageButton",
        )
        for (klass in iconClasses) {
            val owner = runCatching { ctx.hostClassLoader.loadClass(klass) }.getOrNull() ?: continue
            owner.declaredMethods.filter { it.parameterTypes.contentEquals(arrayOf(int)) }.forEach { method ->
                when (method.name) {
                    "setIconColor" -> ctx.hook(method, Feature.COLOR, HookCallbacks(before = ::brandColor))
                    "setImageResource" -> ctx.hook(method, Feature.ADAPTATION, setResource)
                }
            }
        }
        ctx.hook(ImageView::class.java.getMethod("setImageResource", int), Feature.ADAPTATION, setResource)
    }

    private fun brandColor(call: HookCall) {
        val original = call.args[0] as Int
        if ((original and 0xFFFFFF) != WechatColors.BRAND_GREEN ||
            android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return
        val activity = call.viewActivity() ?: return
        if ((call.receiver as? ImageView)?.let { image ->
                generateSequence(image.parent as? View) { it.parent as? View }.any { it.isHostType(TASK_LIST) }
            } == true) return
        val theme = ctx.theme(activity)?.model ?: return
        call.args[0] = ctx.colors.token(WechatColors.BRAND_TOKEN, original, theme)
    }

    private fun installTabIcons() {
        val draw = found.method("tabs.iconDraw") ?: return
        val brushes = draw.declaringClass.declaredFields.filter { it.type == Paint::class.java }
            .map { it.apply { isAccessible = true } }
        ctx.hook(draw, "wechat.tabIcon", HookCallbacks(replace = { call, next ->
            val icon = call.receiver as ImageView
            val slot = tabIcons[icon] ?: return@HookCallbacks next()
            val container = slot.container.get() ?: return@HookCallbacks next()
            val bar = slot.bar.get() ?: return@HookCallbacks next()
            val activity = icon.context.activity() ?: return@HookCallbacks next()
            val page = ctx.pages.page(activity).key
            if (page !in WechatRules.tabPages || ctx.theme(activity) !== slot.theme ||
                !icon.isShownWithin(container) || !container.isShownWithin(bar) || !bar.isShownWithin(activity.window.decorView)
            ) return@HookCallbacks next()
            slot.appearance.draw(icon, call.args[0] as Canvas, page == slot.page,
                ctx.features.allows(Feature.ICONS), ctx.features.allows(Feature.BAR),
                { brushes.mapNotNull { it.get(icon) as? Paint } }, next)
        }))
    }

    private fun installListDrawing() {
        val lists = listOf(CHAT_LIST, CONVERSATIONS, CONVERSATIONS_RECYCLER, RECYCLER_VIEW).mapNotNull { name ->
            runCatching { ctx.hostClassLoader.loadClass(name) }.getOrNull()
        } + ListView::class.java
        lists.mapNotNull { list ->
            generateSequence<Class<*>>(list) { it.superclass }.firstNotNullOfOrNull { type ->
                runCatching { type.getDeclaredMethod("dispatchDraw", Canvas::class.java) }.getOrNull()
            }
        }.distinct().forEach { draw ->
            ctx.hook(draw, Feature.LAYOUT, HookCallbacks(replace = { call, next ->
                val view = call.receiver as ViewGroup
                LayoutTuner.drawListTopFade(view, call.args[0] as Canvas) { next() }
                null
            }))
        }
    }

    private fun installBubbles() {
        val bind = found.method("chat.bind") ?: return bubbleLog.report("bind hook anchor unavailable")
        val setPressed = View::class.java.getMethod("setPressed", Boolean::class.javaPrimitiveType)
        ctx.hook(setPressed, Feature.BUBBLE, HookCallbacks(after = { call, result ->
            bubbles.updatePressed(call.receiver as View)
            result
        }))
        val refreshState = View::class.java.getMethod("refreshDrawableState")
        ctx.hook(refreshState, Feature.BUBBLE, HookCallbacks(after = { call, result ->
            bubbles.updateTextState(call.receiver as View)
            result
        }))
        fun restore(call: HookCall) {
            val row = call.args.firstOrNull().holderView() ?: return bubbleLog.report("restore could not read holder itemView")
            val activity = row.activity()
            if (activity == null) bubbles.restore(row, null)
            else {
                styleRowAvatars(row, activity, "chat", restore = true)
                var restored = false
                ctx.style(activity, Feature.BUBBLE) { bubbles.restore(row, it.bubble); restored = true }
                if (!restored) bubbles.restore(row, null)
            }
        }
        ctx.hook(bind, "wechat.chatBinding", HookCallbacks(before = ::restore, after = { call, result ->
            sawChatBind = true
            bubbleLog.report("bind hook reached")
            bindBubble(call)
            result
        }))
        val recycle = found.method("chat.recycle") ?: return bubbleLog.report("recycle hook anchor unavailable")
        ctx.hook(recycle, "wechat.chatBinding", HookCallbacks(before = ::restore))
    }

    private fun bindBubble(call: HookCall) {
        val row = call.args.firstOrNull().holderView() ?: return bubbleLog.report("bind could not read holder itemView")
        val activity = row.activity()
        val self = bubbles.bind(row, call.args.getOrNull(1)) ?: return
        val token = bubbles.bindingToken(row) ?: return bubbleLog.report("row binding token unavailable")
        when {
            activity == null -> bubbleLog.report("row has no Activity at bind")
            ctx.pages.page(activity).key != "chat" -> bubbleLog.report("page at bind is not chat")
            else -> applyBubble(row, activity, self)
        }
        row.doOnPreDraw {
            val owner = row.activity() ?: return@doOnPreDraw bubbleLog.report("row has no Activity before draw")
            if (ctx.pages.page(owner).key != "chat") return@doOnPreDraw bubbleLog.report("page before draw is not chat")
            if (bubbles.bindingToken(row) !== token) return@doOnPreDraw bubbleLog.report("row rebound or recycled before draw")
            val theme = ctx.theme(owner) ?: return@doOnPreDraw bubbleLog.report("chat has no installed snapshot before draw")
            styleRowAvatars(row, owner, "chat", self = self)
            if (ctx.features.allows(Feature.BUBBLE)) {
                var applied = false
                ctx.style(owner, Feature.BUBBLE) {
                    bubbles.verifyAfterLayout(row, token, it.bubble, theme, labOverrides().bubbleMargin)
                    applied = true
                }
                if (!applied) bubbleLog.report("chat has no active bubble styler before draw")
            }
        }
    }

    private fun applyBubble(row: View, activity: Activity, self: Boolean) {
        val theme = ctx.theme(activity) ?: return bubbleLog.report("chat has no installed snapshot at bind")
        styleRowAvatars(row, activity, "chat", self = self)
        if (ctx.features.allows(Feature.BUBBLE)) {
            var applied = false
            ctx.style(activity, Feature.BUBBLE) { bubbles.apply(row, it.bubble, theme, labOverrides().bubbleMargin); applied = true }
            if (!applied) bubbleLog.report("chat has no active bubble styler")
        }
        if (!hasCustomChatBackground(activity, chatImage(activity))) {
            bubbles.messageText(row)?.let { ctx.message(activity, it, !self) }
        }
    }

    private fun preferencePage(row: View, fallback: String): String {
        if (fallback != "settings") return fallback
        return row.activity()?.let { ctx.pages.page(it).key }
            ?.takeIf { it == "profile" || it == "discover" } ?: fallback
    }

    private fun installComponents() {
        for ((key, page) in listOf(
            "list.conversation" to "main", "contacts.legacy" to "contacts", "settings.preference" to "settings",
        )) {
            found.method(key)?.let { bind ->
                val reused = if (page == "settings") 0 else 1
                ctx.hook(bind, Feature.COMPONENTS, HookCallbacks(
                    before = { call ->
                        (call.args.getOrNull(reused) as? View)?.let { row ->
                            restoreRow(row, preferencePage(row, page))
                        }
                    },
                    after = { _, result ->
                        (result as? View)?.let { row ->
                            styleBoundRow(row, preferencePage(row, page))
                        }
                        result
                    },
                ))
            }
        }
        for ((key, page) in listOf(
            "list.conversation.recycler" to "main", "contacts.mvvm" to "contacts", "settings.bind" to "settings",
        )) {
            found.method(key)?.let { bind ->
                ctx.hook(bind, Feature.COMPONENTS, HookCallbacks(
                    before = { call -> call.args.firstOrNull().holderView()?.let { restoreRow(it, preferencePage(it, page)) } },
                    after = { call, result ->
                        call.args.firstOrNull().holderView()?.let { styleBoundRow(it, preferencePage(it, page)) }
                        result
                    },
                ))
            }
        }
        found.method("input.panel")?.let { bind ->
            ctx.hook(bind, Feature.BAR, HookCallbacks(
                before = { call ->
                    val reused = call.args.getOrNull(1) as? ViewGroup
                    val activity = reused?.context?.activity()
                    if (reused != null && activity != null && ctx.pages.page(activity).key == "chat") {
                        ctx.style(activity, Feature.BAR) { stylers ->
                            views.inputIcons(reused).forEach { stylers.components.restore(it.view) }
                        }
                    }
                },
                after = { _, result ->
                    val row = result as? ViewGroup
                    val activity = row?.context?.activity()
                    val theme = activity?.let(ctx::theme)
                    if (row != null && activity != null && theme != null && ctx.pages.page(activity).key == "chat") {
                        ctx.style(activity, Feature.BAR) { stylers ->
                            val ink = WechatPullDownPalette.from(theme).text.defaultColor
                            views.inputIcons(row).forEach { stylers.chromeForeground(it.view, ink) }
                        }
                    }
                    result
                },
            ))
        }
        after("contacts.header", Feature.COMPONENTS) { call, _ -> refresh(call.receiver?.fragmentActivity()) }
        after("dialog.show", Feature.COMPONENTS) { call, _ -> styleDialog(call.receiver as Dialog) }
        installPopup()
    }

    private fun installPopup() {
        val popup = found.clazz("popup.class") ?: return
        val show = PopupWindow::class.java.getMethod("showAsDropDown", View::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        ctx.hook(show, Feature.COMPONENTS, HookCallbacks(after = { call, result ->
            val window = call.receiver as PopupWindow
            if (popup.isInstance(window)) {
                val anchor = call.args[0] as View
                val content = window.contentView
                val activity = anchor.context.activity()
                if (content != null && activity != null) ctx.style(activity, Feature.COMPONENTS) {
                    it.components.popupMenu(content, content.tree().filterIsInstance<TextView>().firstOrNull())
                }
            }
            result
        }))
    }

    private fun restoreRow(view: View, page: String) {
        val activity = view.context.activity() ?: return
        if (ctx.pages.page(activity).key != page) return
        styleRowAvatars(view, activity, page, restore = true)
        ctx.style(activity, Feature.COMPONENTS) { stylers ->
            val nodes = view.tree().toList()
            nodes.forEach(stylers.icons::restore)
            stylers.components.restore(*nodes.toTypedArray())
        }
    }

    private fun styleBoundRow(row: View, page: String) {
        val activity = row.context.activity() ?: return
        if (ctx.pages.page(activity).key != page) return
        ctx.style(activity, Feature.COMPONENTS) { styles ->
            styleRow(row, page, styles)
            if (styles.hasScene && page == "main" && !row.isLaidOut) row.doOnPreDraw {
                if (ctx.pages.page(activity).key == page) ctx.style(activity, Feature.COMPONENTS) { current ->
                    if (current === styles) styleRow(row, page, current)
                }
            }
        }
    }

    private fun styleRowAvatars(row: View, activity: Activity, page: String, restore: Boolean = false, self: Boolean? = null) {
        if (restore) {
            ctx.style(activity, Feature.ADAPTATION) { stylers ->
                row.tree().filterIsInstance<ImageView>().forEach(stylers.avatar::restore)
            }
            return
        }
        val theme = ctx.theme(activity)
        val spec = theme?.model?.components?.avatar
        val layout = theme?.model?.layout?.get(page)
        val overrides = labOverrides().chat
        val hideDirection = when (self) {
            true -> overrides?.hideSelfAvatar ?: layout?.selfAvatarVisible?.not()
            false -> overrides?.hidePeerAvatar ?: layout?.peerAvatarVisible?.not()
            null -> null
        }
        val hide = (hideDirection ?: (layout?.avatarVisible == false)) && ctx.features.allows(Feature.LAYOUT)
        if (spec == null && !hide) {
            renderDiagnostic("avatar", "no frame in active view", verbose = true)
            return
        }
        val avatars = views.rowAvatars(row, page)
        if (avatars.isEmpty()) return renderDiagnostic("avatar", "no visible avatar slot on $page", verbose = true)
        ctx.style(activity, Feature.ADAPTATION) { stylers ->
            for (view in avatars) {
                // Reusing a row or rebinding an existing avatar must retire its old overlay first.
                stylers.components.restore(view)
                stylers.avatar.restore(view)
                if (hide) {
                    stylers.avatar.hide(view)
                    continue
                }
                if (spec == null || !ctx.features.allows(Feature.AVATAR)) continue
                if (view.width <= 0 || view.height <= 0) {
                    renderDiagnostic("avatar", "empty avatar bounds on $page", verbose = true)
                    continue
                }
                if (views.hasAvatarAccessory(view)) {
                    renderDiagnostic("avatar", "retaining native avatar accessory on $page", verbose = true)
                    continue
                }
                if (!stylers.frameAvatar(view, spec)) renderDiagnostic("avatar", "frame drawable or parent unavailable on $page")
            }
        }
    }

    private fun styleRow(row: View, page: String, stylers: WindowStylers) {
        row.activity()?.let { styleRowAvatars(row, it, page) }
        val icons = views.rowIcons(row, page)
        val theme = row.activity()?.let(ctx::theme)
        val geometry = lightTheme() ?: theme
        var iconSurface: Int? = null
        when (page) {
            "main" -> {
                val items = views.conversation(row)
                var paintedSurface: Int? = null
                val surface: (() -> Unit)? = theme?.takeIf { stylers.hasScene }?.let { current ->
                    { paintedSurface = stylers.styleWechatRow(row, current, geometry ?: current) }
                }
                val muted = icons.any { it.key == "list.muted" && it.view.isShownWithin(row) }
                stylers.components.conversation(items.copy(time = null), muted = muted,
                    pinned = items.pinnedTag != null || icons.any { it.key == "list.pinned" && it.view.isShownWithin(row) },
                    nativeSurface = surface, protectPinnedInk = surface != null)
                items.time?.let { time ->
                    val color = theme?.model?.components?.listItem?.timeColor ?: theme?.model?.tokens?.colors?.get("textSecondary")
                    val backing = paintedSurface
                    if (backing != null) {
                        val requested = color?.normal?.argb ?: time.currentTextColor
                        stylers.chromeForeground(time, inkOnTranslucentSurface(backing, requested, 5.3))
                    } else color?.let { stylers.text(time, it) }
                }
                paintedSurface?.let { tint ->
                    items.pinnedTag?.let { tag ->
                        val style = theme?.model?.components?.listItem?.tag
                        val color = (style?.background?.forState(VisualState.NORMAL) as? Background.Color)?.color?.argb
                        val requested = style?.textColor?.normal?.argb ?: tag.currentTextColor
                        if (geometry?.model?.usesKmeerWechatLayout() == true) {
                            val backing = if (color == null) tint else ColorUtils.compositeColors(color, tint)
                            stylers.chromeForeground(tag, inkOnTranslucentSurface(backing, requested, 6.0))
                        } else {
                            stylers.background(tag, Background.None)
                            val ink = theme?.model?.color("primary")?.argb ?: requested
                            stylers.chromeForeground(tag, inkOnTranslucentSurface(tint, ink, 6.0))
                        }
                    }
                }
                if (surface != null) {
                    if (theme.model.components.listItem?.titleColor == null) items.title?.let { label ->
                        stylers.text(label, theme.model.tokens.colors["textPrimary"] ?: StateValue(ThemeColor(label.currentTextColor)))
                    }
                    if (theme.model.components.listItem?.subtitleColor == null) items.subtitle?.let { label ->
                        stylers.text(label, theme.model.tokens.colors["textSecondary"] ?: StateValue(ThemeColor(label.currentTextColor)))
                    }
                }
                if (paintedSurface != null && theme != null) items.badge?.let { badge ->
                    val spec = theme.model.components.listItem?.badge ?: theme.model.components.badge
                    val requested = spec?.mutedTextColor?.takeIf { muted } ?: spec?.textColor
                        ?: StateValue(ThemeColor(badge.currentTextColor))
                    stylers.kmeerText(badge, requested, minimumRatio = 5.3)
                }
                styleConversationLabels(row, stylers)
            }
            "contacts", "discover", "profile" -> {
                val labels = views.contactLabels(row)
                if (theme != null && stylers.hasScene && labels.isNotEmpty()) {
                    stylers.components.restore(row)
                    val surface = stylers.styleWechatRow(row, theme, geometry ?: theme, secondary = true)
                    iconSurface = surface
                    if (surface != null) labels.forEach { label ->
                        val ink = theme.model.color("textPrimary")?.argb ?: label.currentTextColor
                        stylers.chromeForeground(label, inkOnTranslucentSurface(surface, ink, 4.7))
                    }
                } else if (page == "contacts") labels.forEach(stylers.components::contactItem)
            }
            "settings" -> stylers.components.settingsItem(row)
        }
        if (theme != null && icons.isNotEmpty()) {
            val slots = WechatIconSets.secondary[page]
            val mapping = WechatIconSets.mapping(theme)
            val enabled = ctx.features.allows(Feature.ICONS)
            val artwork = if (enabled && slots != null) {
                WechatIconSets.artwork(mapping, slots) { stylers.icons.image(row, it) != null }
            } else emptyMap()
            for (target in icons) {
                val themed = when {
                    slots != null -> target.key in artwork && stylers.icons.apply(target, artwork)
                    page == "main" -> false // The host owns conversation status glyphs and badge shapes.
                    else -> enabled && stylers.icons.apply(target, mapping)
                }
                val backing = iconSurface
                if (slots != null && target.view is ImageView && backing != null && ctx.features.allows(Feature.BAR)) {
                    val icon = target.view as ImageView
                    val requested = theme.model.color("textSecondary")?.argb ?: WechatPullDownPalette.from(theme).text.defaultColor
                    val ink = inkOnTranslucentSurface(backing, requested, 4.0)
                    if (themed) stylers.applyIcon(icon, ink) else stylers.chromeForeground(icon, ink)
                }
            }
        }
    }

    private fun styleConversationLabels(row: View, stylers: WindowStylers) {
        val activity = row.context.activity() ?: return
        val spec = ctx.theme(activity)?.model?.components?.listItem ?: return
        val labels = row.tree().filter { it.isHostType(UNMEASURED_TEXT) && it.isShownWithin(row) }.toList()
        for ((index, label) in labels.take(2).withIndex()) {
            val color = if (index == 0) spec.titleColor else spec.subtitleColor ?: spec.timeColor
            val setter = runCatching { label.javaClass.getMethod("setTextColor", ColorStateList::class.java) }.getOrNull() ?: continue
            val original = runCatching { label.javaClass.getMethod("getTextColors").invoke(label) as? ColorStateList }
                .getOrNull() ?: continue
            stylers.components.customText(label, color, original) { view, colors -> setter.invoke(view, colors) }
        }
    }

    fun styleAfterLayout(activity: Activity, page: String, stylers: WindowStylers, features: FeatureGate) {
        val decor = activity.window.decorView
        decor.doOnPreDraw {
            if (activity.isDestroyed || ctx.pages.page(activity).key != page) {
                return@doOnPreDraw renderDiagnostic("bindings", "page changed before draw", verbose = true)
            }
            ctx.style(activity, Feature.ADAPTATION) { current ->
                if (current === stylers) {
                    styleVisible(activity, page, current, features)
                    if (page == "main" && current.hasScene && features.allows(Feature.TRANSPARENCY)) {
                        ctx.theme(activity)?.let { theme ->
                            pullDown.bind(decor, current, theme, { views.tabs(decor) },
                                { ctx.pages.page(activity).key == "main" },
                                { block -> ctx.hooks.run(Feature.TRANSPARENCY, block) },
                                { reason -> renderDiagnostic("pull-down", reason) })
                        }
                    }
                    watchChromeReplacement(activity, page, current)
                }
            }
        }
    }

    private fun watchChromeReplacement(activity: Activity, page: String, stylers: WindowStylers) {
        val decor = activity.window.decorView
        fun bindings() = listOf(
            views.title(decor, page)?.let { it to views.titleIcons(it, page) },
            views.tabs(decor).takeIf { page in WechatRules.tabPages },
            views.footer(decor).takeIf { page == "chat" }?.let { footer ->
                footer to views.inputIcons(footer).filter { it.key in WechatIconSets.composer || it.key == "input.send" }
            },
            views.pageList(decor, page)?.let { views.scrollingList(it) ?: it }.takeIf { page in WechatRules.tabPages || page == "chat" },
        )
        var previous = bindings()
        val observer = decor.viewTreeObserver
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            if (ctx.pages.page(activity).key == page) {
                val next = bindings()
                if (next != previous) {
                    previous = next
                    renderDiagnostic("bindings", "native chrome replaced on $page", verbose = true)
                    refresh(activity)
                }
            }
        }
        observer.addOnGlobalLayoutListener(listener)
        stylers.onVisualRestore(decor, "wechatChromeListener") {
            val current = if (observer.isAlive) observer else decor.viewTreeObserver
            current.removeOnGlobalLayoutListener(listener)
        }
    }

    fun styleVisible(activity: Activity, page: String, stylers: WindowStylers, features: FeatureGate) {
        val root = activity.window.decorView
        val theme = ctx.theme(activity)
        if (page in WechatRules.tabPages && theme != null) views.tabs(root)?.let { bar ->
            activeTabs[activity] = WeakReference(bar)
            val items = views.tabItems(bar)
            val complete = items.size == WechatRules.tabPages.size
            if (!complete) renderDiagnostic("tabs", "found ${items.size} native tab targets")
            val barEnabled = complete && features.allows(Feature.BAR)
            val protect = barEnabled && stylers.hasScene
            if (barEnabled) stylers.bars.tabInWechatLayout(bar, views.tabStrip(bar, items))
            if (protect) stylers.wechatGestureBacking(bar)

            val stale = tabIcons.filterValues { it.bar.get() === bar }.keys
            stale.forEach { tabIcons.remove(it); it.invalidate() }
            val draw = found.method("tabs.iconDraw")
            val icons = WechatIconSets.mapping(theme)
            val spec = theme.model.components.tabBar
            val tint = (spec?.iconTint as? Tint.Color)?.color
            val targets = mutableListOf<WechatChromeTarget>()
            val palette = if (protect) WechatPullDownPalette.from(theme) else null
            val model = theme.model
            val kmeer = model.usesKmeerWechatLayout()
            val selectedInk = model.color("primary")
                ?: (model.components.listItem?.tag?.background?.forState(VisualState.NORMAL) as? Background.Color)?.color
                ?: ctx.themes.current?.dark?.model?.color("surface")?.takeIf { kmeer }?.let { surface ->
                    val hsl = FloatArray(3)
                    ColorUtils.colorToHSL(surface.argb, hsl)
                    hsl[1] = maxOf(.42f, hsl[1])
                    hsl[2] = if (theme.dark) .70f else .33f
                    ThemeColor(ColorUtils.HSLToColor(hsl))
                }
                ?: model.color("accent") ?: palette?.text?.defaultColor?.let(::ThemeColor)
            val primary = (spec?.labelColor?.selected ?: tint?.selected ?: model.color("iconSelected")
                ?: selectedInk ?: model.color("accent"))?.argb
            val tabSurface = stylers.bars.wechatTabSurfaceTint().takeIf { protect }
            val tabColors = if (tabSurface != null && primary != null) {
                // The feather ends above the tab content. Bound both inks by the
                // actual bar tint over any wallpaper, including one still decoding.
                wechatTabColors(primary, theme.dark, ChromeLuminance.translucent(tabSurface),
                    inactiveInk = model.color("textSecondary")?.argb?.takeIf { theme.dark })
            } else null
            val inactiveLabel = items.firstNotNullOfOrNull { item -> item.label.takeIf { item.page != page } }
            val candidates = if (draw != null && complete && features.allows(Feature.ICONS) &&
                WechatIconSets.tabs.all { it in icons }
            ) items.associateWith { item ->
                WechatTabIcon(icons[views.tabKeys[item.index]], tint) { stylers.icons.image(item.icon, it) }
            } else emptyMap()
            val artwork = candidates.takeIf { group -> group.values.all(WechatTabIcon::hasArtwork) }.orEmpty()
            for (item in items.takeIf { complete }.orEmpty()) {
                val selected = item.page == page
                val key = views.tabKeys[item.index]
                val appearance = draw?.let {
                    (artwork[item] ?: WechatTabIcon(icons[key], tint) { null }).also { icon ->
                        tabIcons[item.icon] = TabIcon(item.page, theme, WeakReference(item.container), WeakReference(bar), icon)
                        item.icon.invalidate()
                    }
                }
                if (!barEnabled) continue
                stylers.bars.restore(item.label, item.icon)
                val themeInk = if (selected) theme.model.color("iconSelected") else theme.model.color("icon")
                val fallbackInk = when {
                    selected && kmeer -> selectedInk
                    !selected && (kmeer || spec?.labelColor?.selected != null || tint?.selected != null) ->
                        model.color("textSecondary") ?: model.color("textPrimary") ?: palette?.text?.defaultColor?.let(::ThemeColor)
                    else -> null
                }
                val priorityInk = tabColors?.color(selected)
                val labelColor = priorityInk ?: (if (selected) spec?.labelColor?.selected else spec?.labelColor?.normal)?.argb
                    ?: themeInk?.argb ?: fallbackInk?.argb
                val label = item.label
                if (label != null && labelColor != null) {
                    if (selected && priorityInk != null && inactiveLabel != null) {
                        stylers.matchTabWeight(label, inactiveLabel)
                    }
                    stylers.chromeForeground(label, priorityInk
                        ?: palette?.let { inkOnTranslucentSurface(it.surface, labelColor, 4.7) } ?: labelColor)
                    if (protect && priorityInk == null) targets += WechatChromeTarget(label, labelColor,
                        4.5, { label.currentTextColor }) {
                        stylers.chromeForeground(label, it)
                    }
                }
                val baseTint = (if (selected) tint?.selected else tint?.normal)?.argb ?: themeInk?.argb ?: labelColor
                val iconColor = priorityInk ?: appearance?.requestedTint(selected, baseTint) ?: baseTint
                if (iconColor != null) {
                    fun applyIcon(color: Int) {
                        if (appearance != null) {
                            appearance.readableTint = color
                            item.icon.invalidate()
                        } else stylers.chromeForeground(item.icon, color)
                    }
                    applyIcon(priorityInk ?: palette?.let { inkOnTranslucentSurface(it.surface, iconColor, 4.0) } ?: iconColor)
                    if (protect && priorityInk == null) targets += WechatChromeTarget(item.icon,
                        iconColor, 3.8, apply = ::applyIcon)
                }
            }
            if (protect) stylers.bindChromeColors(bar, theme.dark, targets)
        }
        if (theme != null) {
            val mapping = WechatIconSets.mapping(theme).takeIf { features.allows(Feature.ICONS) }.orEmpty()
            views.title(root, page)?.let { title ->
                val slots = views.titleIcons(title, page)
                val required = if (page == "chat") WechatIconSets.chatTitle else WechatIconSets.launcherTitle
                val artwork = WechatIconSets.apply(stylers.icons, slots, required, mapping)
                if (features.allows(Feature.BAR) && (page == "chat" ||
                        page in WechatRules.tabPages && stylers.hasScene)) {
                    styleTitleColors(title, slots, artwork, page, stylers, theme)
                }
            }
            if (page == "chat") views.footer(root)?.let { footer ->
                views.edit(footer)?.let { activeInputs[activity] = WeakReference(it) }
                val slots = views.inputIcons(footer).filter { it.key in WechatIconSets.composer || it.key == "input.send" }
                // The host swaps the voice and keyboard drawable on a single native control.
                if (features.allows(Feature.BAR) && stylers.hasScene) styleInputColors(footer, slots, stylers, theme)
            }
        }
        if (page == "chat") {
            val chatImage = chatImage(activity)
            // WindowDecorator has already resolved the Lab switch and native wallpaper ownership.
            if (stylers.hasScene && features.allows(Feature.BACKGROUND)) {
                val candidates = sequenceOf(chatImage).filterNotNull() +
                    root.tree().filterIsInstance<ImageView>().filter { it.isHostType(CHAT_IMAGE_BG) }
                candidates.distinct().forEach(stylers.components::clearSolidImage)
            }
        }
        if (page == "chat") root.tree().filterIsInstance<ViewGroup>()
            .firstOrNull { it.isHostType(CHAT_LIST) && it.isShownWithin(root) }?.let { list ->
                bubbles.visibleRows(list).forEach { (row, self) -> styleRowAvatars(row, activity, page, self = self) }
                if (theme != null && stylers.hasScene) {
                    val notices = views.chatTimestamps(list).toList()
                    notices.forEach { stylers.styleWechatNotice(it, theme) }
                    val scrolling = views.scrollingList(list) ?: list
                    val protection = LayoutTuner.protectWechatFadeContent(scrolling) {
                        views.chatTimestamps(list) + bubbles.fadeContent(scrolling)
                    }
                    stylers.onVisualRestore(scrolling, "wechatNotices") { protection.close() }
                }
            }
        if (page == "profile") root.tree().firstOrNull { it.isHostType(PROFILE_UI) && it.isShownWithin(root) }
            ?.let { styleRowAvatars(it, activity, page) }
        if (page == "chat" && features.allows(Feature.BUBBLE)) {
            if (!sawChatBind) bubbleLog.report("chat laid out without a bind callback yet")
            ctx.hooks.run(Feature.BUBBLE) { ctx.theme(activity)?.let { bubbles.restyle(root, stylers.bubble, it, labOverrides().bubbleMargin) } }
        }
        if (!features.allows(Feature.COMPONENTS)) return
        if (page in setOf("contacts", "discover", "profile")) {
            val pager = root.tree().firstOrNull { it.isHostType(WX_PAGER) && it.isShownWithin(root) }
            val content = pager ?: root
            val outer = views.pageList(content, page)
            val list = outer?.let { views.scrollingList(it) ?: it }
            if (outer != null && theme != null && stylers.hasScene) {
                val parent = generateSequence(outer.parent as? View) { it.parent as? View }
                    .takeWhile { it !== content }.firstOrNull {
                        it.isHostType(NESTED_BOUNCE) || it.isHostType(BOUNCE) || it.isHostType(PROFILE_UI)
                    } ?: outer
                val token = theme.model.color("background") ?: theme.model.color("surface")
                val fallback = if (theme.dark) 0xff22212a.toInt() else 0xfff3efed.toInt()
                val tint = if (theme.dark) theme.darkPanelColor(lightTheme(), alpha = 220)
                    else ColorUtils.setAlphaComponent(token?.argb ?: fallback, 135)
                if (theme.dark && list != null) {
                    stylers.bindWechatListEnd(parent, list, theme, lightTheme() ?: theme, tint)
                } else {
                    stylers.background(parent, wechatSecondaryListUnderlay(parent, tint))
                }
            }
            if (list != null) for (index in 0 until list.childCount) styleRow(list.getChildAt(index), page, stylers)
            if (page == "contacts") root.tree().firstOrNull {
                it.isShownWithin(root) && it.semanticName().contains("address") && it.semanticName().contains("header")
            }?.let { stylers.components.contactTopCard(it) }
        }
        if (page in setOf("main", "settings")) ctx.hooks.run(Feature.COMPONENTS) {
            root.tree().filterIsInstance<ViewGroup>().filter { candidate ->
                candidate.isShownWithin(root) && when (page) {
                    "main" -> candidate.isHostType(CONVERSATIONS) || candidate.isHostType(CONVERSATIONS_RECYCLER)
                    else -> candidate is ListView || candidate.isHostType(RECYCLER_VIEW)
                }
            }.forEach { list ->
                if (page == "main" && stylers.hasScene) stylers.hideWechatListDivider(list)
                for (index in 0 until list.childCount) styleRow(list.getChildAt(index), page, stylers)
            }
            if (page == "main" && theme?.dark == true && stylers.hasScene) {
                val outer = views.pageList(root, page)
                val list = outer?.let { views.scrollingList(it) ?: it }
                if (list != null) stylers.bindWechatListEnd(list, list, theme, lightTheme() ?: theme)
            }
        }
    }

    private fun WindowStylers.matchTabWeight(label: TextView, reference: TextView) {
        val originalTypeface = label.typeface
        val original = originalTypeface ?: Typeface.DEFAULT
        val inactive = reference.typeface ?: Typeface.DEFAULT
        val fakeBold = label.paint.isFakeBoldText
        val targetFakeBold = reference.paint.isFakeBoldText
        val sameWeight = if (Build.VERSION.SDK_INT >= 28) original.weight == inactive.weight
        else original.isBold == inactive.isBold
        if (sameWeight && fakeBold == targetFakeBold) return
        onVisualRestore(label, "wechatTabWeight") {
            val text = it as TextView
            text.typeface = originalTypeface
            text.paint.isFakeBoldText = fakeBold
        }
        if (!sameWeight) {
            label.typeface = if (Build.VERSION.SDK_INT >= 28) {
                Typeface.create(original, inactive.weight, original.isItalic)
            } else {
                Typeface.create(original, (original.style and Typeface.ITALIC) or (inactive.style and Typeface.BOLD))
            }
        }
        label.paint.isFakeBoldText = targetFakeBold
    }

    private fun styleTitleColors(
        title: View, slots: List<IconTarget>, artwork: Boolean, page: String, stylers: WindowStylers, theme: ThemeView,
    ) {
        val container = views.titleContainers(title).lastOrNull() ?: title
        val palette = WechatPullDownPalette.from(theme)
        val spec = theme.model.components.chatTitle.takeIf { page == "chat" }
        val colors = listOf(spec?.textColor, spec?.nickname, spec?.nicknameExtra)
        val targets = title.tree().filterIsInstance<TextView>().filter { it.isShownWithin(title) }
            .mapIndexed { index, label ->
                val foreground = colors.getOrNull(index)?.normal?.argb ?: theme.model.components.titleBar?.textColor?.normal?.argb
                    ?: palette.text.defaultColor
                val requested = palette.readableOnSurface(foreground)
                stylers.chromeForeground(label, requested)
                WechatChromeTarget(label, requested, 4.5, { label.currentTextColor }) {
                    stylers.chromeForeground(label, palette.readableOnSurface(it))
                }
            }.toMutableList()
        for (target in slots) {
            val icon = target.view as? ImageView ?: continue
            val requested = WechatIconContrast.authoredTone(icon.drawable).takeIf { artwork }
                ?: theme.model.color("icon")?.argb ?: palette.text.defaultColor
            fun applyInk(color: Int) {
                if (artwork) stylers.applyIcon(icon, color) else stylers.chromeForeground(icon, color)
            }
            val ink = inkOnTranslucentSurface(palette.surface, requested, 4.0)
            applyInk(ink)
            targets += WechatChromeTarget(icon, ink, 3.6) { applyInk(it) }
        }
        stylers.bindChromeColors(container, theme.dark, targets, trustUniform = true)
    }

    private fun styleInputColors(
        footer: ViewGroup, slots: List<IconTarget>, stylers: WindowStylers, theme: ThemeView,
    ) {
        val targets = mutableListOf<WechatChromeTarget>()
        val input = theme.model.components.inputBar
        val fieldStyle = theme.model.components.inputField
        views.edit(footer)?.let { field ->
            val text = fieldStyle?.textColor?.normal ?: input?.textColor?.normal
            val hint = fieldStyle?.hintColor?.normal ?: input?.hintColor?.normal
            targets += WechatChromeTarget(field, text?.argb ?: field.currentTextColor, 4.5) { stylers.chromeForeground(field, it) }
            targets += WechatChromeTarget(field, hint?.argb ?: field.currentHintTextColor, 4.5) { stylers.chromeForeground(field, it, hint = true) }
        }
        views.send(footer)?.let { send ->
            val color = input?.sendButton?.textColor?.normal
            targets += WechatChromeTarget(send, color?.argb ?: send.currentTextColor, 4.5) { stylers.chromeForeground(send, it) }
        }
        val inputTint = (input?.iconTint as? Tint.Color)?.color
        val palette = WechatPullDownPalette.from(theme)
        for (slot in slots) {
            val icon = slot.view as? ImageView ?: continue
            val state = if (icon.isEnabled) VisualState.NORMAL else VisualState.DISABLED
            val requested = inputTint?.get(state)?.argb ?: theme.model.color("icon")?.argb ?: palette.text.defaultColor
            val ink = inkOnTranslucentSurface(palette.surface, requested, 4.0)
            stylers.chromeForeground(icon, ink)
            targets += WechatChromeTarget(icon, ink, 3.6) { stylers.chromeForeground(icon, it) }
        }
        stylers.bindChromeColors(footer, theme.dark, targets)
    }

    private fun styleDialog(dialog: Dialog) {
        val root = dialog.window?.decorView ?: return
        val panel = root.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) ?: return
        val activity = dialog.context.activity() ?: return
        val texts = panel.tree().filterIsInstance<TextView>().filter { it.isShownWithin(panel) }.toList()
        val buttons = texts.filterIsInstance<Button>().sortedBy { it.left }
        val labels = texts.filter { it !in buttons && it.text.isNotBlank() }
        val title = labels.firstOrNull { it.semanticName().contains("title") } ?: labels.firstOrNull()
        val divider = panel.tree().firstOrNull { it.semanticName().contains("divider") }
        ctx.style(activity, Feature.COMPONENTS) {
            it.components.dialog(panel, title, labels.firstOrNull { label -> label !== title }, divider, buttons)
        }
        val icons = ctx.theme(activity)?.model?.icons ?: return
        ctx.style(activity, Feature.ICONS) { stylers ->
            panel.tree().filterIsInstance<ImageView>().firstOrNull {
                it.semanticName(images[it]).let { name -> "close" in name || "关闭" in name }
            }?.let { stylers.icons.apply(IconTarget("dialog.close", it), icons) }
        }
    }

    private fun after(key: String, feature: Feature, action: (HookCall, Any?) -> Unit) {
        found.method(key)?.let { method ->
            ctx.hook(method, feature, HookCallbacks(after = { call, result -> action(call, result); result }))
        }
    }

    private fun View.activity(): Activity? = generateSequence(this) { it.parent as? View }
        .firstNotNullOfOrNull { it.context.activity() }

    private fun HookCall.viewActivity() = (receiver as? View)?.context?.activity()
    private fun Any.fragmentActivity(): Activity? =
        runCatching { javaClass.getMethod("getActivity").invoke(this) as? Activity }.getOrNull()
}
