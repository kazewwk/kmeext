package io.github.kazewwk.kmeext.engine

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.render.AvatarStyler as RenderAvatarStyler
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.render.BubbleFill
import io.github.kazewwk.kmeext.render.BubbleSpec
import io.github.kazewwk.kmeext.render.CornerRadii
import io.github.kazewwk.kmeext.render.GlassDrawable
import io.github.kazewwk.kmeext.render.GlassTier
import io.github.kazewwk.kmeext.render.RenderBudget
import io.github.kazewwk.kmeext.theme.model.*
import kotlin.math.roundToInt

class BubbleStyler @JvmOverloads internal constructor(
    private val styles: VisualStyles, private val theme: ThemeModel, private val dark: Boolean = false,
    private val wechatGeometry: ThemeModel? = null,
) {
    private val stickerLayout = KmeerStickerLayout(styles)

    private fun withDarkPatch(spec: BubbleSpec): BubbleSpec {
        if (!dark) return spec
        val hue = theme.color("primary") ?: theme.color("surface") ?: theme.color("accent") ?: ThemeColor(0xff242934.toInt())
        val tone = ColorContrast.withHsl(hue, .18, .16).argb or 0xff000000.toInt()
        fun shade(fill: BubbleFill?) =
            if (fill is BubbleFill.Patch) fill.copy(darkBody = tone) else fill
        return spec.copy(fill = checkNotNull(shade(spec.fill)), pressed = shade(spec.pressed))
    }

    fun apply(view: View, self: Boolean, text: TextView? = null, reply: TextView? = null, links: TextView? = text,
              preserveHostPadding: Boolean = false) {
        restore(view, text, reply, links)
        val set = theme.components.bubble ?: return
        val bubble = (if (self) set.self else set.peer) ?: return
        val budget = styles.budget ?: return
        if (bubble.image == null && bubble.pressedImage == null && bubble.padding == null &&
            bubble.background is Background.MaterialFill
        ) {
            styles.background(view, bubble.background, bubble.radius ?: 18f, behindContent = preserveHostPadding)
        } else {
            styles.mapper.bubble(bubble, budget)?.let {
                val mapped = withDarkPatch(it)
                val dim = if ((mapped.fill as? BubbleFill.Patch)?.darkBody == null) bubble.imageDim else 0f
                styles.bubble(view, mapped, imageDim = dim, preserveHostPadding = preserveHostPadding)
            }
        }
        val targets = set.applyTo ?: BubbleSetStyle.APPLY_TARGETS
        if ("text" in targets) styles.text(text, bubble.textColor)
        if ("reply" in targets) styles.text(reply, bubble.textColor)
        if ("link" in targets) styles.link(links, bubble.linkColor)
    }

    fun limitExtremeBubbleInsets(bubble: View, labels: List<View>) =
        stickerLayout.limitExtremeInsets(bubble, labels)

    private val hostLayout by lazy {
        fun normalize(bubble: BubbleStyle?) = bubble?.copy(radius = bubble.radius ?: 16f, padding = null)
        theme.components.bubble?.let { set ->
            val native = set.copy(self = normalize(set.self), peer = normalize(set.peer))
            BubbleStyler(styles, theme.copy(components = theme.components.copy(bubble = native)), dark)
        }
    }

    fun applyInHostLayout(view: View, self: Boolean) {
        hostLayout?.apply(view, self, preserveHostPadding = true)
    }

    /** Shared entry point for a Kmeer skin drawn inside the host's existing message layout. */
    fun applyKmeer(
        view: View, self: Boolean, margins: Insets, usePressed: Boolean = false, fitPatch: Boolean = false,
    ): Boolean {
        val set = theme.components.bubble ?: return false
        val skin = (if (self) set.self else set.peer) ?: return false
        val budget = styles.budget ?: return false
        val spec = styles.mapper.bubble(skin, budget) ?: return false
        val reference = wechatGeometry?.components?.bubble?.let { if (self) it.self else it.peer }
            ?.let { styles.mapper.bubble(it, budget) }
        fun matchGeometry(fill: BubbleFill?, original: BubbleFill?): BubbleFill? = when {
            fill is BubbleFill.Color && original is BubbleFill.Color ->
                fill.copy(color = fill.color and 0xffffff or (original.color and 0xff000000.toInt()))
            fill is BubbleFill.Patch && original is BubbleFill.Patch ->
                original.copy(darkBody = fill.darkBody)
            else -> fill
        }
        val normal = checkNotNull(matchGeometry(spec.fill, reference?.fill))
        val pressed = matchGeometry(spec.pressed, reference?.pressed).takeIf { usePressed }
        val mapped = withDarkPatch(spec.copy(fill = normal, pressed = pressed,
            radiusDp = reference?.radiusDp ?: spec.radiusDp, kmeerMargin = styles.mapper.insets(margins), fitPatch = fitPatch))
        return styles.bubble(view, mapped, imageDim = skin.imageDim, preserveHostPadding = true)
    }

    /** Kmeer takes both horizontal pads from the side opposite the native bubble arrow. */
    fun symmetricKmeerPadding(view: View, self: Boolean): Rect {
        val original = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        val horizontal = if (self) original.left else original.right
        if (original.left != horizontal || original.right != horizontal) {
            val relative = if (view.isPaddingRelative) view.paddingStart to view.paddingEnd else null
            styles.remember(view, "kmeerBubblePadding") {
                if (relative == null) it.setPadding(original.left, original.top, original.right, original.bottom)
                else it.setPaddingRelative(relative.first, original.top, relative.second, original.bottom)
            }
            view.setPadding(horizontal, original.top, horizontal, original.bottom)
        }
        return Rect(horizontal, original.top, horizontal, original.bottom)
    }

    private data class Overflow(var users: Int, val children: Boolean, val padding: Boolean)
    private val overflowOwners = java.util.WeakHashMap<ViewGroup, Overflow>()

    fun allowKmeerOverflow(view: View, row: View) {
        val stop = row.parent as? ViewGroup
        val parents = generateSequence(view.parent as? ViewGroup) { group ->
            if (group === stop) null else group.parent as? ViewGroup
        }.filter { it.clipChildren || it !== stop && it.clipToPadding || it in overflowOwners }.toList()
        if (parents.isEmpty()) return
        for (parent in parents) {
            val ownership = overflowOwners.getOrPut(parent) { Overflow(0, parent.clipChildren, parent.clipToPadding) }
            ownership.users++
            parent.clipChildren = false
            if (parent !== stop) parent.clipToPadding = false
        }
        styles.remember(view, "kmeerBubbleOverflow") {
            for (parent in parents) {
                val ownership = checkNotNull(overflowOwners[parent])
                if (--ownership.users == 0) {
                    overflowOwners.remove(parent)
                    parent.clipChildren = ownership.children
                    parent.clipToPadding = ownership.padding
                }
            }
        }
    }

    /**
     * Keep native ink 10dp from the sides and 7dp from the ends of the authored body, and clear its
     * sticker. Call after layout. True requests remeasurement before drawing the new padding.
     */
    fun avoidKmeerSticker(
        bubble: View, labels: List<View>, paddingOwner: View = bubble, remeasureInk: Boolean = false,
    ): Boolean = stickerLayout.avoid(bubble, labels, paddingOwner, remeasureInk)

    fun paintedBubbleColors(view: View, requested: StateValue<ThemeColor>, original: ColorStateList, siblingSkin: View? = null) =
        styles.bubbleColors(view, requested, original, siblingSkin)

    fun bubbleBackdropStamp() = styles.bubbleBackdropStamp()

    fun restoreWechatBubbleGeometry(view: View, restore: (View) -> Unit) =
        styles.remember(view, "wechatBubbleGeometry", restore)

    fun releaseSharedBubbleFill(view: View) = styles.background(view, Background.None)

    fun hostText(view: TextView, color: StateValue<ThemeColor>, backdrop: Int? = null) =
        styles.text(view, color, tintedBackground = backdrop)

    fun hostText(
        view: View, color: StateValue<ThemeColor>, original: ColorStateList, backdrop: Int? = null,
        setter: (View, ColorStateList) -> Unit,
    ) = styles.customText(view, color, original, setter, backdrop)

    fun hostLink(view: TextView, color: StateValue<ThemeColor>?) = styles.link(view, color)

    /** Data-layer host adapters can supply a static bubble before the row is bound. Glass is view-bound. */
    fun staticDrawable(view: View, self: Boolean): android.graphics.drawable.Drawable? {
        val set = theme.components.bubble ?: return null
        val bubble = (if (self) set.self else set.peer) ?: return null
        val budget = styles.budget ?: return null
        val spec = styles.mapper.bubble(bubble, budget)?.let(::withDarkPatch) ?: return null
        if (spec.fill is BubbleFill.Glass ||
            spec.pressed is BubbleFill.Glass) return null
        return io.github.kazewwk.kmeext.render.BubbleDrawableFactory(styles.assets).create(view, spec)?.drawable?.apply {
            (spec.fill as? BubbleFill.Patch)?.takeIf { it.darkBody == null }?.let { dimImage(bubble.imageDim) }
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
    /** Applies a host frame only when its center leaves the portrait visible. */
    fun applyFrameAroundContent(view: View, acceptsFrame: (android.graphics.Bitmap) -> Boolean) {
        restore(view)
        spec?.let {
            render.applyFrameAroundContent(view, mapper.avatar(it), acceptsFrame)
            views += view
        }
    }

    private val hidden = java.util.Collections.newSetFromMap(java.util.WeakHashMap<View, Boolean>())
    private val detach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {}
        override fun onViewDetachedFromWindow(view: View) { restore(view) }
    }

    fun hide(view: View) {
        if (view.visibility != View.VISIBLE || !hidden.add(view)) return
        view.addOnAttachStateChangeListener(detach)
        view.visibility = View.INVISIBLE
    }

    fun restore(view: View) {
        if (hidden.remove(view)) {
            view.removeOnAttachStateChangeListener(detach)
            if (view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        }
        render.restore(view)
        views -= view
    }
    internal fun restoreAll() = (views + hidden).forEach(::restore)
}

class BarStyler internal constructor(
    private val styles: VisualStyles,
    private val theme: ThemeModel,
    private val nativeBackdrop: (() -> BackgroundLayerView?)? = null,
) {
    private val nativeGlass = linkedMapOf<GlassDrawable, GlassTier>()
    private var wechatSurface: Background.Color? = null
    private var wechatBottomSurface: Background.Color? = null
    private var darkWechatSurface = false

    internal fun prepareWechatSurface(darkSurface: Int?) {
        val dark = darkSurface != null
        darkWechatSurface = dark
        val token = theme.color("surface") ?: theme.color("background")
        val rgb = darkSurface ?: token?.argb ?: 0xfff7f3f0.toInt()
        fun surface(alpha: Int) = Background.Color(ThemeColor(rgb and 0xffffff or (alpha shl 24)))
        wechatSurface = surface(if (dark) 179 else 199)
        wechatBottomSurface = surface(if (dark) 184 else 204)
    }

    private fun wechatBarBackground(requested: Background?, bottom: Boolean = false): Background? {
        val surface = (if (bottom) wechatBottomSurface else wechatSurface) ?: return requested
        val glass = requested?.forState(VisualState.NORMAL) as? Background.MaterialFill
        if (glass == null || glass.material.type == MaterialType.NONE) return surface
        if (darkWechatSurface) return glass.copy(material = glass.material.copy(
            tint = StateValue(surface.color)))
        if (!bottom) return glass
        val color = glass.material.tint.normal ?: surface.color
        val tint = ThemeColor(color.argb and 0xffffff or (maxOf(color.alpha, surface.color.alpha) shl 24))
        return glass.copy(material = glass.material.copy(tint = glass.material.tint.copy(normal = tint)))
    }

    fun wechatTabSurfaceTint(): Int? {
        val background = wechatBarBackground(theme.components.tabBar?.background, bottom = true)
        val color = when (background) {
            is Background.Color -> background.color
            is Background.MaterialFill -> background.material.tint.normal
            else -> null
        } ?: wechatBottomSurface?.color
        return color?.argb
    }

    private fun nativeBackground(view: View, background: Background?, radius: Float = 0f, soften: Boolean = false) {
        val feather = 4 * view.resources.displayMetrics.density
        val budget = styles.budget
        val material = background as? Background.MaterialFill
        if (material == null || budget == null) {
            if (soften && background != null) {
                styles.drawable(view, background, radius)?.let {
                    styles.setDrawable(view, WechatChromeFeather(it, feather))
                }
            } else styles.background(view, background, radius)
            return
        }
        val maximum = styles.mapper.material(material.material, budget.copy(glassTier = GlassTier.L3))
        val tier = minOf(budget.glassTier, maximum.tier)
        // The material sits behind native children throughout the live rebind.
        val glass = GlassDrawable(view, nativeBackdrop?.invoke(), maximum.spec, tier, CornerRadii(radius))
        nativeGlass[glass] = maximum.tier
        glass.applyBudget(budget.copy(glassTier = tier))
        val drawable = if (soften) WechatChromeFeather(glass, feather) else glass
        styles.setDrawable(view, drawable) {
            nativeGlass.remove(glass)
            glass.close()
        }
    }

    internal fun applyNativeBudget(value: RenderBudget) {
        nativeGlass.forEach { (glass, maximum) ->
            glass.applyBudget(value.copy(glassTier = minOf(maximum, value.glassTier)))
        }
    }

    fun title(view: View, label: TextView? = null, icon: View? = null, divider: View? = null) {
        restore(view, label, icon, divider)
        val spec = theme.components.titleBar ?: return
        styles.background(view, spec.background, includeHost = true)
        styles.text(label, spec.textColor)
        styles.link(label, spec.linkColor)
        tint(icon, spec.iconTint)
        divider(divider, spec.divider)
    }

    /** Use the window scene as the backdrop for an already positioned native toolbar. */
    fun titleInNativeLayout(view: View, backing: View? = null, protectedSurface: Background? = null) {
        if (backing != null) styles.background(view, Background.None) else restore(view)
        nativeBackground(backing ?: view, protectedSurface ?: wechatBarBackground(theme.components.titleBar?.background))
    }

    fun tab(view: View, label: TextView? = null, icon: View? = null) = tab(view, label, icon, nativeLayout = false)

    /** Host-owned tabs can move the surface and its existing hit targets together. */
    fun tabInNativeLayout(view: View) = tab(view, null, null, nativeLayout = true)

    /** WeChat paints a second opaque surface on the strip that owns the four hit targets. */
    fun tabInWechatLayout(view: View, strip: View?) {
        tabInNativeLayout(view)
        val background = wechatBarBackground(theme.components.tabBar?.background, bottom = true) ?: return
        if (strip != null && background != Background.None &&
            (InstalledVisualBackground.isInstalled(view) || ownsTabBackground(view))
        ) styles.background(strip, Background.None)
    }

    private fun tab(view: View, label: TextView?, icon: View?, nativeLayout: Boolean) {
        restore(view, label, icon)
        val spec = theme.components.tabBar ?: (if (wechatSurface != null && nativeLayout) TabBarStyle() else return)
        val floating = spec.style == TabBarStyleKind.FLOATING
        val background = if (nativeLayout) wechatBarBackground(spec.background, bottom = true) else spec.background
        val positioned = nativeLayout && background != null && (floating || wechatSurface != null)
        if (positioned) {
            val placement = FloatingTabPlacement(view, spec.margin.takeIf { floating } ?: Insets(0f, 0f, 0f, 0f))
            styles.remember(view, "floatingTab") { placement.close() }
        }
        if (nativeLayout && (positioned || spec.background?.forState(VisualState.NORMAL) is Background.MaterialFill)) {
            view.setTag(THEMED_TAB_TAG, true)
            styles.remember(view, "themedTab") { it.setTag(THEMED_TAB_TAG, null) }
        }
        if (nativeLayout && nativeBackdrop != null) {
            nativeBackground(view, background, if (wechatSurface == null || floating) spec.radius ?: 0f else 0f,
                soften = wechatSurface != null && !floating)
        } else {
            styles.background(view, spec.background, spec.radius ?: 0f,
                spec.margin.takeIf { floating && !positioned }, includeHost = true)
        }
        styles.text(label, spec.labelColor)
        tint(icon, spec.iconTint)
    }

    companion object {
        private const val THEMED_TAB_TAG = 0x76656c03
        fun ownsTabBackground(view: View) = view.getTag(THEMED_TAB_TAG) == true
    }

    fun input(
        view: View, field: TextView? = null, send: TextView? = null, icon: View? = null,
        behindContent: Boolean = false, fieldSurface: Background.Color? = null,
    ) {
        restore(view, field, send, icon)
        val spec = theme.components.inputBar ?: (if (wechatSurface != null || fieldSurface != null) InputBarStyle() else return)
        if (nativeBackdrop != null) {
            nativeBackground(view, wechatBarBackground(spec.background, bottom = true), soften = wechatSurface != null)
            if (wechatSurface != null) {
                val placement = FloatingTabPlacement(view, Insets(0f, 0f, 0f, 0f))
                styles.remember(view, "wechatInputSafeArea") { placement.close() }
            }
        } else styles.background(view, spec.background, includeHost = !behindContent, behindContent = behindContent)
        styles.background(field, fieldSurface ?: spec.fieldBackground ?: wechatSurface,
            spec.fieldRadius ?: if (wechatSurface != null || fieldSurface != null) 8f else 0f)
        if (wechatSurface == null) {
            styles.text(field, spec.textColor)
            styles.hint(field, spec.hintColor)
        }
        tint(icon, spec.iconTint)
        styles.background(send, spec.sendButton?.background)
        if (wechatSurface == null) styles.text(send, spec.sendButton?.textColor)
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

/** Fade the exposed edges while keeping the declared glass and native hit targets. */
private class WechatChromeFeather(surface: android.graphics.drawable.Drawable, private val feather: Float) : DrawableWrapper(surface) {
    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val edge = (feather / bounds.height().coerceAtLeast(1)).coerceAtMost(.45f)
        mask.shader = LinearGradient(0f, bounds.top.toFloat(), 0f, (bounds.bottom.coerceAtLeast(bounds.top + 1)).toFloat(),
            intArrayOf(0, -1, -1), floatArrayOf(0f, edge, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val layer = canvas.saveLayer(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), null)
        super.draw(canvas)
        canvas.drawRect(b, mask)
        canvas.restoreToCount(layer)
    }
}

internal fun View.navigationBottomInset(): Int = rootWindowInsets?.let {
    if (Build.VERSION.SDK_INT >= 30) {
        it.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.mandatorySystemGestures()).bottom
    } else {
        @Suppress("DEPRECATION")
        it.stableInsetBottom
    }
} ?: 0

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
        val inset = decor.navigationBottomInset()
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

    fun conversation(
        views: ConversationViews, muted: Boolean, pinned: Boolean, nativeSurface: (() -> Unit)? = null,
        protectPinnedInk: Boolean = false,
    ) {
        restore(*views.all().toTypedArray())
        nativeSurface?.invoke()
        val spec = theme.components.listItem ?: return
        with(views) {
            val base = spec.card?.background ?: spec.background
            val pressed = spec.pressedColor?.normal
            val background = if (base != null && pressed != null) {
                Background.Stateful(StateValue(base.forState(VisualState.NORMAL), Background.Color(pressed),
                    base.forState(VisualState.SELECTED), base.forState(VisualState.DISABLED)))
            } else base
            if (nativeSurface == null) styles.background(container, background, theme.tokens.radius["card"] ?: 0f, spec.card?.inset)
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
                styles.background(pinnedTag, tag.background)
                if (!protectPinnedInk) styles.text(pinnedTag, tag.textColor)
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

    fun inputField(
        view: TextView, restore: Boolean = true, colorFromBackdrop: Boolean = false, keepSurface: Boolean = false,
    ) {
        if (restore) styles.restore(view)
        val spec = theme.components.inputField ?: return
        if (!keepSurface) styles.background(view, spec.background)
        if (!colorFromBackdrop) styles.text(view, spec.textColor)
        styles.hint(view, spec.hintColor.takeUnless { colorFromBackdrop }, spec.hintText?.get())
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
