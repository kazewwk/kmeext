package io.github.kazewwk.velum.adapter.wechat

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.TextView
import io.github.kazewwk.velum.engine.EngineContext
import io.github.kazewwk.velum.engine.Feature
import io.github.kazewwk.velum.engine.FeatureGate
import io.github.kazewwk.velum.engine.FinderResults
import io.github.kazewwk.velum.engine.HookCall
import io.github.kazewwk.velum.engine.HookCallbacks
import io.github.kazewwk.velum.engine.IconStyler
import io.github.kazewwk.velum.engine.IconTarget
import io.github.kazewwk.velum.engine.TransparencyController
import io.github.kazewwk.velum.engine.WindowStylers
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.Tint
import io.github.kazewwk.velum.theme.model.VisualState
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.util.WeakHashMap

internal class WechatHooks(
    private val ctx: EngineContext,
    private val found: FinderResults,
    private val views: WechatViews,
    private val images: MutableMap<View, String>,
) {
    private val bubbles = WechatBubbles(found)
    private val chatImages = WeakHashMap<Activity, WeakReference<ImageView>>()
    private val backgroundImage = found.field("chat.background.image")?.apply { isAccessible = true }
    private val tabIcons = WeakHashMap<ImageView, TabIcon>()
    private data class TabIcon(
        val page: String,
        val styler: WeakReference<IconStyler>,
        val image: Boolean,
        val tint: Boolean,
    )

    fun chatImage(activity: Activity): ImageView? = chatImages[activity]?.get()
    private val embeddedChats = WeakHashMap<Activity, WeakReference<Any>>()
    private val activeInputs = WeakHashMap<Activity, WeakReference<View>>()
    private val pendingRefresh = WeakHashMap<Activity, Boolean>()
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
            enterChat(fragment.activity(), fragment)
        }
        after("chat.fragment.pause", Feature.ADAPTATION) { call, _ ->
            val fragment = call.receiver ?: return@after
            val activity = fragment.activity() ?: return@after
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
        after("title.refresh", Feature.BAR) { call, _ -> refresh(homeActivity?.get(call.receiver) as? Activity) }
        after("title.primary", Feature.BAR) { call, _ -> refresh(call.viewActivity()) }
        after("transparent.profile", Feature.TRANSPARENCY) { call, _ -> refresh(call.receiver?.activity()) }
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
        // This container inherits dispatchDraw on builds where it has no local drawing override.
        val dynamicDraw = found.method("transparent.dynamicDraw") ?: ViewGroup::class.java.getDeclaredMethod(
            "dispatchDraw", android.graphics.Canvas::class.java,
        )
        ctx.hook(dynamicDraw, Feature.TRANSPARENCY, HookCallbacks(before = { call ->
            val view = call.receiver as View
            if (TransparencyController.isLocked(view) && view.isHostType(DYNAMIC_BG)) call.returnEarly(null)
        }))
        val draw = found.method("frosted.draw")
        val height = found.field("frosted.bottomHeight")?.apply { isAccessible = true }
        if (draw != null && height != null) {
            ctx.hook(draw, Feature.GLASS, HookCallbacks(replace = { call, next ->
                val view = call.receiver as View
                val activity = view.context.activity()
                val bar = activity?.let { ctx.theme(it)?.model?.components?.tabBar?.background }
                val active = activity != null && ctx.features.allows(Feature.BAR) &&
                    ctx.pages.page(activity).key in WechatRules.tabPages && bar?.forState(VisualState.NORMAL) is Background.MaterialFill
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
        val theme = ctx.theme(activity)?.model ?: return
        call.args[0] = ctx.colors.token(WechatColors.BRAND_TOKEN, original, theme)
    }

    private fun installTabIcons() {
        val draw = found.method("tabs.iconDraw") ?: return
        val brushes = draw.declaringClass.declaredFields.filter { it.type == Paint::class.java }
            .map { it.apply { isAccessible = true } }
        val imageDraw = ImageView::class.java.getDeclaredMethod("onDraw", Canvas::class.java)
        ctx.hook(draw, "wechat.tabIcon", HookCallbacks(replace = { call, next ->
            val icon = call.receiver as ImageView
            val slot = tabIcons[icon] ?: return@HookCallbacks next()
            val activity = icon.context.activity() ?: return@HookCallbacks next()
            val page = ctx.pages.page(activity).key
            if (page !in WechatRules.tabPages) return@HookCallbacks next()
            val state = icon.drawableState.filter { it != android.R.attr.state_selected }.toIntArray()
                .let { if (page == slot.page) it + android.R.attr.state_selected else it }
            if (slot.image && slot.styler.get()?.isApplied(icon) == true && icon.drawable != null && ctx.features.allows(Feature.ICONS)) {
                icon.drawable.state = state
                ctx.backend.invokeOriginal(imageDraw, icon, call.args)
            } else if (slot.tint && ctx.features.allows(Feature.BAR) ||
                slot.styler.get()?.isApplied(icon) == true && ctx.features.allows(Feature.ICONS)) {
                val tint = icon.imageTintList ?: return@HookCallbacks next()
                val filter = PorterDuffColorFilter(tint.getColorForState(state, tint.defaultColor), PorterDuff.Mode.SRC_IN)
                val previous = brushes.mapNotNull { field -> (field.get(icon) as? Paint)?.let { it to it.colorFilter } }
                previous.forEach { (paint, _) -> paint.colorFilter = filter }
                try { next() } finally { previous.forEach { (paint, original) -> paint.colorFilter = original } }
            } else next()
        }))
    }

    private fun installBubbles() {
        val bind = found.method("chat.bind") ?: return
        val recycle = found.method("chat.recycle") ?: return
        fun restore(call: HookCall) {
            val row = call.args.firstOrNull().holderView() ?: return
            val activity = row.context.activity()
            if (activity == null) bubbles.restore(row, null)
            else ctx.style(activity, Feature.BUBBLE) { bubbles.restore(row, it.bubble) }
        }
        ctx.hook(bind, "wechat.chatBinding", HookCallbacks(before = ::restore, after = { call, result ->
            val row = call.args.firstOrNull().holderView()
            val activity = row?.context?.activity()
            if (row != null && activity != null && ctx.pages.page(activity).key == "chat") {
                val self = bubbles.bind(row, call.args.getOrNull(1))
                if (self != null) {
                    ctx.theme(activity)?.let { theme -> ctx.style(activity, Feature.BUBBLE) { bubbles.apply(row, it.bubble, theme) } }
                    if (!hasCustomChatBackground(activity, chatImage(activity))) bubbles.messageText(row)?.let { ctx.message(activity, it, !self) }
                }
            }
            result
        }))
        ctx.hook(recycle, "wechat.chatBinding", HookCallbacks(before = ::restore))
    }

    private fun installComponents() {
        for ((key, page) in listOf(
            "list.conversation" to "main", "contacts.legacy" to "contacts", "settings.preference" to "settings",
        )) {
            found.method(key)?.let { bind ->
                val reused = if (page == "settings") 0 else 1
                ctx.hook(bind, Feature.COMPONENTS, HookCallbacks(
                    before = { call -> (call.args.getOrNull(reused) as? View)?.let { restoreRow(it, page) } },
                    after = { _, result -> (result as? View)?.let { styleBoundRow(it, page) }; result },
                ))
            }
        }
        for ((key, page) in listOf(
            "list.conversation.recycler" to "main", "contacts.mvvm" to "contacts", "settings.bind" to "settings",
        )) {
            found.method(key)?.let { bind ->
                ctx.hook(bind, Feature.COMPONENTS, HookCallbacks(
                    before = { call -> call.args.firstOrNull().holderView()?.let { restoreRow(it, page) } },
                    after = { call, result -> call.args.firstOrNull().holderView()?.let { styleBoundRow(it, page) }; result },
                ))
            }
        }
        found.method("input.panel")?.let { bind ->
            ctx.hook(bind, Feature.ICONS, HookCallbacks(
                before = { call ->
                    val reused = call.args.getOrNull(1) as? View
                    val activity = reused?.context?.activity()
                    if (reused != null && activity != null && ctx.pages.page(activity).key == "chat") {
                        ctx.style(activity, Feature.ICONS) { stylers -> reused.tree().forEach(stylers.icons::restore) }
                    }
                },
                after = { _, result ->
                    val row = result as? ViewGroup
                    val activity = row?.context?.activity()
                    val icons = activity?.let(ctx::theme)?.model?.icons
                    if (row != null && activity != null && icons != null && ctx.pages.page(activity).key == "chat") {
                        ctx.style(activity, Feature.ICONS) { stylers ->
                            views.inputIcons(row).forEach { target -> stylers.icons.apply(target, icons) }
                        }
                    }
                    result
                },
            ))
        }
        after("contacts.header", Feature.COMPONENTS) { call, _ -> refresh(call.receiver?.activity()) }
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
        ctx.style(activity, Feature.COMPONENTS) { stylers ->
            val nodes = view.tree().toList()
            nodes.forEach(stylers.icons::restore)
            stylers.components.restore(*nodes.toTypedArray())
        }
    }

    private fun styleBoundRow(row: View, page: String) {
        val activity = row.context.activity() ?: return
        if (ctx.pages.page(activity).key != page) return
        ctx.style(activity, Feature.COMPONENTS) { styleRow(row, page, it) }
    }

    private fun styleRow(row: View, page: String, stylers: WindowStylers) {
        val icons = views.rowIcons(row, page)
        when (page) {
            "main" -> {
                val items = views.conversation(row)
                stylers.components.conversation(items, muted = icons.any { it.key == "list.muted" && it.view.isShownWithin(row) },
                    pinned = items.pinnedTag != null || icons.any { it.key == "list.pinned" && it.view.isShownWithin(row) })
                styleConversationLabels(row, stylers)
            }
            "contacts" -> views.contactLabels(row).forEach(stylers.components::contactItem)
            "settings" -> stylers.components.settingsItem(row)
        }
        val theme = row.context.activity()?.let(ctx::theme)?.model
        if (theme != null && ctx.features.allows(Feature.ICONS)) icons.forEach { stylers.icons.apply(it, theme.icons) }
    }

    private fun styleConversationLabels(row: View, stylers: WindowStylers) {
        val activity = row.context.activity() ?: return
        val spec = ctx.theme(activity)?.model?.components?.listItem ?: return
        val labels = row.tree().filter { it.isHostType(UNMEASURED_TEXT) && it.isShownWithin(row) }.toList()
        for ((index, label) in labels.take(2).withIndex()) {
            val color = if (index == 0) spec.titleColor else spec.subtitleColor ?: spec.timeColor
            val getter = label.javaClass.getMethod("getTextColors")
            val setter = label.javaClass.getMethod("setTextColor", ColorStateList::class.java)
            val original = getter.invoke(label) as? ColorStateList ?: continue
            stylers.components.customText(label, color, original) { view, colors -> setter.invoke(view, colors) }
        }
    }

    fun styleVisible(activity: Activity, page: String, stylers: WindowStylers, features: FeatureGate) {
        val root = activity.window.decorView
        val theme = ctx.theme(activity)
        if (page in WechatRules.tabPages && theme != null) {
            views.tabs(root)?.let(views::tabItems)?.forEachIndexed { index, (key, icon, _) ->
                val spec = theme.model.icons[key]
                val images = theme.model.components.tabBar?.icons?.entries?.firstOrNull { "tab.${it.key.key}" == key }?.value
                val replacement = spec is IconSpec.Image || spec is IconSpec.States || spec == null && images != null
                val tint = theme.model.components.tabBar?.iconTint is Tint.Color
                tabIcons[icon] = TabIcon(WechatRules.tabPages[index], WeakReference(stylers.icons), replacement, tint)
            }
        }
        if (page == "chat") {
            views.footer(root)?.let(views::edit)?.let { activeInputs[activity] = WeakReference(it) }
            val conversation = ctx.pages.page(activity).conversation
            val background = theme?.model?.surfaces?.get("chat")?.background
            val override = conversation?.let { theme?.model?.perConversation?.get(it)?.background }
                ?.takeIf { theme?.model?.surface("chat")?.perConversation == true }
            val chatImage = chatImage(activity)
            if (features.allows(Feature.BACKGROUND) && (override ?: background).let { it != null && it != Background.None } &&
                !hasCustomChatBackground(activity, chatImage)) {
                val candidates = sequenceOf(chatImage).filterNotNull() +
                    root.tree().filterIsInstance<ImageView>().filter { it.isHostType(CHAT_IMAGE_BG) }
                candidates.distinct().forEach(stylers.components::clearSolidImage)
            }
        }
        if (page == "chat" && features.allows(Feature.BUBBLE)) {
            ctx.hooks.run(Feature.BUBBLE) { ctx.theme(activity)?.let { bubbles.restyle(root, stylers.bubble, it) } }
        }
        if (!features.allows(Feature.COMPONENTS)) return
        if (page in setOf("main", "contacts", "settings")) ctx.hooks.run(Feature.COMPONENTS) {
            root.tree().filterIsInstance<ViewGroup>().filter { candidate ->
                candidate.isShownWithin(root) && when (page) {
                    "main" -> candidate.isHostType(CONVERSATIONS) || candidate.isHostType("$WECHAT.ui.conversation.ConversationListRecyclerView")
                    else -> candidate is ListView || candidate.isHostType("androidx.recyclerview.widget.RecyclerView")
                }
            }.forEach { list ->
                for (index in 0 until list.childCount) styleRow(list.getChildAt(index), page, stylers)
            }
            if (page == "contacts") root.tree().firstOrNull {
                it.isShownWithin(root) && it.semanticName().contains("address") && it.semanticName().contains("header")
            }?.let { stylers.components.contactTopCard(it) }
        }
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

    private fun HookCall.viewActivity() = (receiver as? View)?.context?.activity()
    private fun Any.activity(): Activity? =
        runCatching { javaClass.getMethod("getActivity").invoke(this) as? Activity }.getOrNull()
}
