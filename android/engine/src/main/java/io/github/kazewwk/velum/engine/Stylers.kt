package io.github.kazewwk.velum.engine

import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.velum.render.AvatarStyler as RenderAvatarStyler
import io.github.kazewwk.velum.theme.model.*
import kotlin.math.roundToInt

class BubbleStyler internal constructor(private val styles: VisualStyles, private val theme: ThemeModel) {
    fun apply(view: View, self: Boolean, text: TextView? = null, reply: TextView? = null, links: TextView? = text) {
        restore(view, text, reply, links)
        val set = theme.components.bubble ?: return
        val bubble = (if (self) set.self else set.peer) ?: return
        val budget = styles.budget ?: return
        if (bubble.image == null && bubble.pressedImage == null && bubble.padding == null &&
            bubble.background is Background.MaterialFill
        ) {
            styles.background(view, bubble.background, bubble.radius ?: 18f)
        } else {
            styles.mapper.bubble(bubble, budget)?.let { styles.bubble(view, it, bubble.imageDim) }
        }
        val targets = set.applyTo ?: BubbleSetStyle.APPLY_TARGETS
        if ("text" in targets) styles.text(text, bubble.textColor)
        if ("reply" in targets) styles.text(reply, bubble.textColor)
        if ("link" in targets) styles.link(links, bubble.linkColor)
    }

    /** Data-layer host adapters can supply a static bubble before the row is bound. Glass is view-bound. */
    fun staticDrawable(view: View, self: Boolean): android.graphics.drawable.Drawable? {
        val set = theme.components.bubble ?: return null
        val bubble = (if (self) set.self else set.peer) ?: return null
        val budget = styles.budget ?: return null
        val spec = styles.mapper.bubble(bubble, budget) ?: return null
        if (spec.fill is io.github.kazewwk.velum.render.BubbleFill.Glass ||
            spec.pressed is io.github.kazewwk.velum.render.BubbleFill.Glass) return null
        return io.github.kazewwk.velum.render.BubbleDrawableFactory(styles.assets).create(view, spec)?.drawable?.apply {
            if (spec.fill is io.github.kazewwk.velum.render.BubbleFill.Patch) dimImage(bubble.imageDim)
        }
    }

    /** For native message bindings which install their own bubble drawable or text spans. */
    fun text(view: TextView, color: StateValue<ThemeColor>?) = styles.text(view, color)

    fun link(view: TextView, color: StateValue<ThemeColor>?) = styles.link(view, color)

    fun readableColor(view: View, color: Int, original: Int): Int = styles.readableColor(view, color, original)

    fun customText(view: View, color: StateValue<ThemeColor>?, original: ColorStateList, setter: (View, ColorStateList) -> Unit) =
        styles.customText(view, color, original, setter)

    fun rememberTextColor(view: View, restore: (View) -> Unit) = styles.remember(view, "textColor", restore)

    fun rememberLinkColor(view: View, restore: (View) -> Unit) = styles.remember(view, "linkColor", restore)

    fun onRestore(view: View, cleanup: () -> Unit) = styles.remember(view, "bubbleBinding") { cleanup() }

    fun restoreHostBackground(view: View, drawable: android.graphics.drawable.Drawable?) {
        styles.restore(view)
        TransparencyController.setVisualBackground(view, drawable)
    }

    fun restore(vararg views: View?) = views.filterNotNull().distinct().forEach(styles::restore)
}

class AvatarStyler internal constructor(private val render: RenderAvatarStyler, private val spec: AvatarStyle?, private val mapper: SpecMapper) {
    private val views = java.util.Collections.newSetFromMap(java.util.WeakHashMap<View, Boolean>())
    fun apply(view: View) {
        restore(view)
        spec?.let { render.apply(view, mapper.avatar(it)); views += view }
    }
    private val hidden = mutableMapOf<View, AutoCloseable>()

    fun hide(view: View) {
        hidden.getOrPut(view) { io.github.kazewwk.velum.render.hidePageAvatar(view) }
    }

    fun restore(view: View) {
        hidden.remove(view)?.close()
        render.restore(view)
        views -= view
    }
    internal fun restoreAll() = (views + hidden.keys).forEach(::restore)
}

class BarStyler internal constructor(private val styles: VisualStyles, private val theme: ThemeModel) {
    fun title(view: View, label: TextView? = null, icon: View? = null, divider: View? = null) {
        restore(view, label, icon, divider)
        val spec = theme.components.titleBar ?: return
        styles.background(view, spec.background, includeHost = true)
        styles.text(label, spec.textColor)
        styles.link(label, spec.linkColor)
        tint(icon, spec.iconTint)
        divider(divider, spec.divider)
    }

    fun tab(view: View, label: TextView? = null, icon: View? = null) = tab(view, label, icon, nativeLayout = false)

    /** Host-owned tabs can move the surface and its existing hit targets together. */
    fun tabInNativeLayout(view: View) = tab(view, null, null, nativeLayout = true)

    private fun tab(view: View, label: TextView?, icon: View?, nativeLayout: Boolean) {
        restore(view, label, icon)
        val spec = theme.components.tabBar ?: return
        val floating = spec.style == TabBarStyleKind.FLOATING
        val positioned = nativeLayout && floating && spec.background != null
        if (positioned) {
            val placement = FloatingTabPlacement(view, spec.margin ?: Insets(0f, 0f, 0f, 0f))
            styles.remember(view, "floatingTab") { placement.close() }
        }
        if (nativeLayout && (positioned || spec.background?.forState(VisualState.NORMAL) is Background.MaterialFill)) {
            view.setTag(THEMED_TAB_TAG, true)
            styles.remember(view, "themedTab") { it.setTag(THEMED_TAB_TAG, null) }
        }
        styles.background(view, spec.background, spec.radius ?: 0f,
            spec.margin.takeIf { floating && !positioned }, includeHost = true)
        styles.text(label, spec.labelColor)
        tint(icon, spec.iconTint)
    }

    companion object {
        private const val THEMED_TAB_TAG = 0x76656c03
        fun ownsTabBackground(view: View) = view.getTag(THEMED_TAB_TAG) == true
    }

    fun input(view: View, field: TextView? = null, send: TextView? = null, icon: View? = null) {
        restore(view, field, send, icon)
        val spec = theme.components.inputBar ?: return
        styles.background(view, spec.background, includeHost = true)
        styles.background(field, spec.fieldBackground, spec.fieldRadius ?: 0f)
        styles.text(field, spec.textColor)
        styles.hint(field, spec.hintColor)
        tint(icon, spec.iconTint)
        styles.background(send, spec.sendButton?.background)
        styles.text(send, spec.sendButton?.textColor)
    }

    fun titleItems(labels: List<TextView>, icons: List<View>) {
        val spec = theme.components.titleBar ?: return
        labels.forEach {
            styles.text(it, spec.textColor)
            styles.link(it, spec.linkColor)
        }
        icons.forEach { tint(it, spec.iconTint) }
    }

    fun tabItems(labels: List<TextView>, icons: List<View>) {
        val spec = theme.components.tabBar ?: return
        labels.forEach { styles.text(it, spec.labelColor) }
        icons.forEach { tint(it, spec.iconTint) }
    }

    fun inputIcons(icons: List<View>) = icons.forEach { tint(it, theme.components.inputBar?.iconTint) }

    private fun tint(view: View?, tint: Tint?) {
        if (view == null || tint !is Tint.Color) return
        tint.color.colorList()?.let { styles.tint(view, it) }
    }

    internal fun divider(view: View?, rule: Divider?) {
        if (view == null || rule == null) return
        if (!rule.visible) {
            val alpha = view.alpha
            styles.remember(view, "divider") { it.alpha = alpha }
            view.alpha = 0f
        } else rule.color?.let { color ->
            styles.background(view, Background.Stateful(StateValue(
                color.normal?.let { Background.Color(it) }, color.pressed?.let { Background.Color(it) },
                color.selected?.let { Background.Color(it) }, color.disabled?.let { Background.Color(it) },
            )))
        }
    }

    fun restore(vararg views: View?) = views.filterNotNull().distinct().forEach(styles::restore)
}

internal class FloatingTabPlacement(private val view: View, margins: Insets) : AutoCloseable {
    private val density = view.resources.displayMetrics.density
    private val params = view.layoutParams as? ViewGroup.MarginLayoutParams
    private val left = params?.leftMargin ?: 0
    private val right = params?.rightMargin ?: 0
    private val start = params?.marginStart ?: 0
    private val end = params?.marginEnd ?: 0
    private val top = params?.topMargin ?: 0
    private val relative = params?.isMarginRelative == true
    private val originalTranslation = view.translationY
    private val bottomGap = (margins.bottom * density).roundToInt()
    private val location = IntArray(2)
    private val observer = view.viewTreeObserver
    private val listener = ViewTreeObserver.OnGlobalLayoutListener { position() }

    init {
        val leftGap = (margins.left * density).roundToInt()
        val rightGap = (margins.right * density).roundToInt()
        params?.let {
            it.topMargin = top + (margins.top * density).roundToInt()
            if (relative) {
                val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
                it.marginStart = start + if (rtl) rightGap else leftGap
                it.marginEnd = end + if (rtl) leftGap else rightGap
            } else {
                it.leftMargin = left + leftGap
                it.rightMargin = right + rightGap
            }
            view.layoutParams = it
        }
        observer.addOnGlobalLayoutListener(listener)
        position()
    }

    private fun position() {
        val parent = view.parent as? ViewGroup ?: return
        if (view.height == 0 || parent.height == 0) return
        val decor = view.rootView
        val inset = decor.rootWindowInsets?.let {
            if (Build.VERSION.SDK_INT >= 30) it.getInsets(WindowInsets.Type.navigationBars()).bottom
            else {
                @Suppress("DEPRECATION")
                it.stableInsetBottom
            }
        } ?: 0
        decor.getLocationInWindow(location)
        val safeBottom = location[1] + decor.height - inset
        parent.getLocationInWindow(location)
        val parentBottom = location[1] + parent.height - parent.paddingBottom
        view.getLocationInWindow(location)
        val nativeBottom = location[1] + view.height - (view.translationY - originalTranslation).roundToInt()
        val delta = floatingTabOffset(nativeBottom, parentBottom, safeBottom, bottomGap)
        view.translationY = originalTranslation + delta
    }

    override fun close() {
        if (observer.isAlive) observer.removeOnGlobalLayoutListener(listener)
        else view.viewTreeObserver.removeOnGlobalLayoutListener(listener)
        view.translationY = originalTranslation
        params?.takeIf { it === view.layoutParams }?.let {
            it.topMargin = top
            if (relative) {
                it.marginStart = start
                it.marginEnd = end
            } else {
                it.leftMargin = left
                it.rightMargin = right
            }
            view.layoutParams = it
        }
    }
}

internal fun floatingTabOffset(nativeBottom: Int, parentBottom: Int, safeBottom: Int, bottomGap: Int): Int =
    minOf(nativeBottom, parentBottom, safeBottom) - bottomGap - nativeBottom

data class ConversationViews(
    val container: View,
    val title: TextView? = null,
    val subtitle: TextView? = null,
    val time: TextView? = null,
    val content: TextView? = null,
    val extra: TextView? = null,
    val badge: TextView? = null,
    val pinnedTag: TextView? = null,
    val divider: View? = null,
    val delete: TextView? = null,
    val markUnread: TextView? = null,
    val pin: TextView? = null,
) {
    internal fun all() = listOf(container, title, subtitle, time, content, extra, badge, pinnedTag, divider, delete, markUnread, pin)
}

class ComponentStyler internal constructor(private val styles: VisualStyles, private val theme: ThemeModel) {
    init { styles.surfaceColor(theme.tokens.colors["surface"]?.normal) }

    fun readableColor(view: View, color: Int, original: Int): Int = styles.readableColor(view, color, original)

    fun conversation(views: ConversationViews, muted: Boolean, pinned: Boolean) {
        restore(*views.all().toTypedArray())
        val spec = theme.components.listItem ?: return
        with(views) {
            val base = spec.card?.background ?: spec.background
            val pressed = spec.pressedColor?.normal
            val background = if (base != null && pressed != null) {
                Background.Stateful(StateValue(base.forState(VisualState.NORMAL), Background.Color(pressed),
                    base.forState(VisualState.SELECTED), base.forState(VisualState.DISABLED)))
            } else base
            styles.background(container, background, theme.tokens.radius["card"] ?: 0f, spec.card?.inset)
            styles.text(title, spec.titleColor)
            styles.text(subtitle, spec.subtitleColor)
            styles.background(time, spec.timeBackground)
            styles.text(time, spec.timeColor)
            styles.text(content, spec.contentColor)
            styles.text(extra, spec.extraColor)
            badge?.let { badge(it, muted, spec.badge ?: theme.components.badge) }
            if (pinned && pinnedTag != null) spec.tag?.let { tag ->
                tag.text?.get()?.let { label ->
                    val original = pinnedTag.text
                    styles.remember(pinnedTag, "text") { (it as TextView).text = original }
                    pinnedTag.text = label
                }
                visual(pinnedTag, VisualStyle(tag.background, tag.textColor))
            }
            BarStyler(styles, theme).divider(divider, spec.divider)
            visual(delete, spec.swipe?.delete)
            visual(markUnread, spec.swipe?.markUnread)
            visual(pin, spec.swipe?.pin)
        }
    }

    fun pinnedTagBackgroundDrawable(view: View) = theme.components.listItem?.tag?.background?.let { styles.drawable(view, it) }

    fun timeBackgroundDrawable(view: View) = theme.components.listItem?.timeBackground?.let { styles.drawable(view, it) }

    fun customText(view: View, color: StateValue<ThemeColor>?, original: ColorStateList, setter: (View, ColorStateList) -> Unit) {
        styles.customText(view, color, original, setter)
    }

    fun clearSolidImage(view: ImageView) {
        val image = view.drawable as? ColorDrawable ?: return
        styles.remember(view, "image") { host ->
            (host as ImageView).let { if (it.drawable == null) it.setImageDrawable(image) }
        }
        view.setImageDrawable(null)
    }

    fun badge(view: TextView, muted: Boolean) { styles.restore(view); badge(view, muted, theme.components.badge) }

    private fun badge(view: TextView, muted: Boolean, spec: BadgeStyle?) {
        spec ?: return
        val fill = (if (muted) spec.mutedColor ?: spec.color else spec.color)
        val original = view.background
        val drawable = original?.constantState?.newDrawable(view.resources)?.mutate()
        val tint = fill?.colorList()
        tint?.let { colors ->
            if (drawable != null) {
                drawable.setTintList(colors)
                styles.setDrawable(view, drawable)
            } else {
                val radius = (view.height.coerceAtLeast(1) / 2f) / view.resources.displayMetrics.density
                styles.background(view, Background.Color(ThemeColor(colors.defaultColor)), radius)
            }
        }
        styles.text(view, if (muted) spec.mutedTextColor ?: spec.textColor else spec.textColor,
            tint?.getColorForState(view.drawableState, tint.defaultColor))
    }

    fun chatTitle(title: TextView?, nickname: TextView?, extra: TextView?, restore: Boolean = true) {
        if (restore) restore(title, nickname, extra)
        val spec = theme.components.chatTitle ?: return
        styles.text(title, spec.textColor)
        styles.text(nickname, spec.nickname)
        styles.text(extra, spec.nicknameExtra)
        listOf(title, nickname, extra).forEach { styles.link(it, spec.linkColor) }
    }

    fun chatTip(view: View, unread: Boolean, label: TextView? = view as? TextView) =
        bind(view, label, theme.components.chatTips?.let { if (unread) it.unread else it.newMessage })

    fun popupMenu(view: View, label: TextView? = view as? TextView) = bind(view, label, theme.components.popupMenu)
    fun messageMenu(view: View, label: TextView? = view as? TextView) = bind(view, label, theme.components.messageMenu)
    fun morePanel(view: View, label: TextView? = view as? TextView) = bind(view, label, theme.components.morePanel)
    fun contactTopCard(view: View, label: TextView? = view as? TextView) = bind(view, label, theme.components.contacts?.topCard)
    fun contactItem(view: TextView) = bind(view, view, VisualStyle(textColor = theme.components.contacts?.itemTextColor))
    fun drawerProfile(view: View, name: TextView? = null) =
        bind(view, name, theme.components.drawerPanel?.let { VisualStyle(it.profileCard, it.nameTextColor) })
    fun drawerMenu(view: View, index: Int, label: TextView? = view as? TextView) =
        bind(view, label, theme.components.drawerPanel?.let { VisualStyle(it.menuBackgrounds.getOrNull(index), it.menuTextColor) })
    fun drawerBottom(view: View) = bind(view, null, VisualStyle(theme.components.drawerPanel?.bottomBar))
    fun settingsItem(view: View) = bind(view, null, VisualStyle(theme.components.settingsPage?.itemBackground))
    fun secondaryItem(view: View) = bind(view, null, VisualStyle(theme.components.secondary?.itemBackground))

    fun card(view: View) {
        styles.restore(view)
        val spec = theme.components.card ?: return
        styles.background(view, spec.background, spec.radius ?: 0f)
    }

    fun inputField(view: TextView, restore: Boolean = true) {
        if (restore) styles.restore(view)
        val spec = theme.components.inputField ?: return
        styles.background(view, spec.background)
        styles.text(view, spec.textColor)
        styles.hint(view, spec.hintColor, spec.hintText?.get())
    }

    fun dialog(view: View, title: TextView?, content: TextView?, divider: View?, buttons: List<TextView>) {
        restore(view, title, content, divider, *buttons.toTypedArray())
        val spec = theme.components.dialog ?: return
        styles.background(view, spec.background, spec.radius ?: 0f)
        styles.background(divider, spec.divider)
        styles.text(title, spec.titleColor)
        styles.text(content, spec.contentColor)
        buttons.forEachIndexed { index, button ->
            styles.background(button, spec.buttonAt(index))
            styles.text(button, spec.buttonTextColor)
        }
    }

    fun restore(vararg views: View?) = views.filterNotNull().distinct().forEach(styles::restore)

    private fun bind(view: View, label: TextView?, spec: VisualStyle?) {
        restore(view, label)
        styles.background(view, spec?.background)
        styles.text(label, spec?.textColor)
    }

    private fun visual(view: TextView?, spec: VisualStyle?) {
        styles.background(view, spec?.background)
        styles.text(view, spec?.textColor)
    }
}
