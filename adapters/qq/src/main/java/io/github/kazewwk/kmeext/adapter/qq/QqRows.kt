// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.ConversationViews
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.render.StateDrawableFactory
import io.github.kazewwk.kmeext.render.VisualStates
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.AssetTier
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.BadgeStyle
import io.github.kazewwk.kmeext.theme.model.TagStyle
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.VisualState
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal class QqRows(private val runtime: QqRuntime) {
    private val ctx get() = runtime.ctx
    private val flanCards = WeakHashMap<QqAssets, MutableMap<String, Bitmap?>>()
    private val pinned = WeakHashMap<View, Boolean>()
    private val fills = WeakHashMap<View, WeakReference<View>>()
    private val pinnedLabels = WeakHashMap<View, WeakReference<TextView>>()
    private val rowSurfaces = WeakHashMap<View, Int>()
    private val activeBadges = WeakHashMap<View, Boolean>()
    private val slots = QqSlotOverlays()
    private val muted = WeakHashMap<View, Boolean>()
    private val installed = WeakHashMap<View, Boolean>()
    private val native = QqRowColors()
    private val geometry = QqConversationRowGeometry()
    private val authorClocks = QqHomeClocks(geometry)
    private val summaryChips = WeakHashMap<View, TextView>()
    private val nativeSizes = WeakHashMap<View, Float>()
    private val titleDefault = StateValue(ThemeColor(0xff444444.toInt()))
    private val secondaryDefault = StateValue(ThemeColor(0xff888888.toInt()))
    private val timeDefault = StateValue(ThemeColor(0xff999999.toInt()))
    private val drawingTime = ThreadLocal<View?>()
    private val timeBacks = WeakHashMap<View, Drawable>()
    private val timeDividers = WeakHashMap<View, Drawable>()
    private val flanClocks = WeakHashMap<View, FlanClock>()
    private val extendPaddings = WeakHashMap<View, MutableMap<Int, Int>>()

    private data class FlanClock(val background: Drawable, val pinnedIcon: Drawable?)
    private val timeLabel = Regex("[0-9]{1,2}:[0-9]{2}")
    private val pinOverlays = WeakHashMap<View, PinOverlay>()

    fun install() {
        runtime.after("list.itemLayout", Feature.COMPONENTS) { _, result ->
            val row = result as? View ?: return@after
            apply(row)
        }
        runtime.hook("list.holderBind", Feature.COMPONENTS, HookCallbacks(
            before = { call ->
                holderView(call.receiver)?.let { row ->
                    restore(row)
                    pinned.remove(row)
                }
            },
            after = { call, result ->
                holderView(call.receiver)?.let { row ->
                    updatePinned(row, call.args.firstOrNull())
                    apply(row)
                }
                result
            },
        ))
        runtime.hook("list.recycle", Feature.COMPONENTS, HookCallbacks(before = { call ->
            holderView(call.receiver)?.let { row ->
                restore(row)
                pinned.remove(row)
            }
        }))
        runtime.after("list.itemBgPart", Feature.COMPONENTS) { call, _ ->
            val row = holderView(call.args.getOrNull(1)) ?: return@after
            updatePinned(row, call.args.firstOrNull())
            apply(row)
        }
        runtime.after("list.itemBgInject", Feature.COMPONENTS) { call, _ ->
            val background = call.args.getOrNull(1) as? View ?: return@after
            rowOf(background)?.let { row ->
                fills[row] = WeakReference(background)
                updatePinned(row, call.args.firstOrNull())
                apply(row)
            }
        }
        runtime.after("list.text", Feature.COMPONENTS) { call, _ ->
            val view = call.receiver as? View ?: return@after
            if (rowOf(view) != null) applySingle(view)
        }
        runtime.after("list.extendText", Feature.COMPONENTS) { call, _ ->
            val view = call.receiver as? View ?: return@after
            val index = call.args.getOrNull(1) as? Int ?: return@after
            val row = rowOf(view) ?: return@after
            if (index !in 0..1) return@after
            applyTime(view, index)
            if (runtime.theme(view.context)?.model?.layout?.get("main")?.kmeerModule in setOf("breeze", "rrine")) apply(row)
        }
        runtime.after("list.summary", Feature.COMPONENTS) { call, _ ->
            val view = call.receiver as? View ?: return@after
            if (rowOf(view) != null) applyTextSummary(view)
        }
        val badge = "${QqFinders.MOBILE}.quibadge.QUIBadge"
        val draw = runtime.named(badge, "onDraw", Canvas::class.java)
        runtime.hook(draw, Feature.COMPONENTS, HookCallbacks(replace = { call, next ->
            val view = call.receiver as? View
            if (view == null || rowOf(view) == null) next() else drawBadge(view, next)
        }))
        for ((key, quiet) in listOf("red" to false, "gray" to true)) {
            runtime.after("badge.$key", Feature.COMPONENTS) { call, _ ->
                val view = call.receiver as? View ?: return@after
                if (view.isType("${QqFinders.NT}.chats.view.RollingTextView") || rowOf(view) != null) {
                    muted[view] = quiet
                    val active = !quiet && ((call.args.firstOrNull() as? Int) ?: 0) > 0
                    val changed = activeBadges.put(view, active) != active
                    view.invalidate()
                    if (changed) rowOf(view)?.takeIf { row -> row.tree().any(View::isQqMessageBox) }?.let(::apply)
                }
            }
        }
        installTimeDraw()
        installMembershipFilter()
    }

    private fun installMembershipFilter() {
        val processor = QqReflect.load(ctx.hostClassLoader, QqFinders.MOBILE + ".vas.vipicon.RecentVipIconProcessor")
            ?: return
        val method = QqReflect.methods(processor, "updateTitle").singleOrNull {
            it.declaringClass == processor && it.parameterCount == 2 && it.returnType == Void.TYPE &&
                View::class.java.isAssignableFrom(it.parameterTypes[1])
        } ?: return
        runtime.hook(method, Feature.COMPONENTS, HookCallbacks(replace = { call, next ->
            val title = call.args.getOrNull(1) as? View
            val host = title?.context?.activity()
            if (title != null && host != null && rowOf(title) != null && ctx.pages.page(host).key == "main" &&
                runtime.allowsWallpaper(host) && ctx.theme(host)?.model?.layout?.get("main")?.kmeerModule != null) null
            else next()
        }))
    }

    private fun updatePinned(row: View, data: Any?) {
        val read = runtime.method("list.pinned") ?: return
        if (read.declaringClass.isInstance(data)) {
            (read.invoke(data) as? Boolean)?.let { pinned[row] = it }
        }
    }

    private fun holderView(holder: Any?): View? {
        val item = QqReflect.read(holder, "itemView") as? View
        if (item != null) return item
        if (holder == null) return null
        val layout = runtime.method("list.holderLayout")?.invoke(holder)
        return (QqReflect.call(layout, "getRoot") as? View)
    }

    private fun rowOf(view: View) = view.parents().firstOrNull { it.isType(QqFinders.SWIPE) }

    fun apply(view: View) {
        val row = rowOf(view) ?: return
        val activity = row.context.activity() ?: return
        if (ctx.pages.page(activity).key != "main") return
        if (installed.put(row, true) == null) row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = apply(view)
            override fun onViewDetachedFromWindow(view: View) = restore(view)
        })
        val theme = ctx.theme(activity) ?: return
        val model = theme.model
        val module = model.layout["main"]?.kmeerModule
        val kmeer = module != null
        if (kmeer && !runtime.allowsWallpaper(activity)) {
            restore(row)
            return
        }
        if (model.components.listItem == null && model.components.avatar == null && model.icons.isEmpty()) return
        val clockTag = "qq-kmeer-conversation-clock"
        val children = row.tree { it.tag == clockTag }.filter { it !== summaryChips[row] && it.tag != clockTag }.toList()
        val texts = children.filterIsInstance<TextView>()
        val nativeFill = fills[row]?.get()?.takeIf { it in children }
        val card = children.firstOrNull { it.idName() == "aua" } ?: nativeFill ?: row
        val messageBox = children.any(View::isQqMessageBox)
        val activeDot = messageBox && children.any { activeBadges[it] == true }
        val item = model.components.listItem
        val summary = texts.firstOrNull { it.inQqSummary() && !extra(it) }
        val highlight = texts.firstOrNull { it.inQqSummary() && extra(it) }
        val time = texts.firstOrNull { it.idName()?.contains("time") == true ||
            timeLabel.matches(it.text) }
        val title = texts.firstOrNull { it.idName()?.contains("title") == true && it !== summary }
            ?: texts.firstOrNull { it !== summary && it !== highlight && it !== time &&
                it.text.isNotBlank() && it.textSize >= 15f * it.resources.displayMetrics.density }
        val content = summary ?: texts.firstOrNull { it !== title && it !== time && it.text.isNotBlank() }
        val tags = texts.filter {
            (it.label() in nativePinLabels || it.text.toString().trim() in nativePinLabels) &&
                it.parents().any { parent -> parent === card }
        }
        val tag = tags.firstOrNull() ?: pinnedLabels[row]?.get()?.takeIf { it in texts &&
            it.parents().any { parent -> parent === card } }
        if (tag != null) pinnedLabels[row] = WeakReference(tag) else pinnedLabels.remove(row)
        val badgeView = children.firstOrNull {
            it is TextView && (it.javaClass.simpleName.contains("Badge") ||
                it.contentDescription?.toString().equals("unread", ignoreCase = true))
        }
        val badge = badgeView as? TextView
        val mutedText = texts.firstOrNull { it.contentDescription?.toString().equals("muted", ignoreCase = true) }
        val avatars = children.filterIsInstance<ImageView>().filter {
            it.isQqAvatarImage() || it.javaClass.simpleName.contains("Avatar") ||
                it.parents().any { p -> p.javaClass.simpleName.endsWith("RecentAvatarViewWrapper") }
        }
        val flan = module == "scarlet"
        val ling = module == "rrine"
        val customTime = flan || ling || module == "breeze"
        val themedTimeBackground = !customTime && model.hasQqTimeBackground()
        val rowViews = ConversationViews(card, title = title, time = time.takeIf { themedTimeBackground },
            content = content, extra = highlight, badge = badge,
            pinnedTag = tag.takeUnless { kmeer }, delete = texts.firstOrNull { it.label() in setOf("删除", "Delete") },
            markUnread = texts.firstOrNull { it.label() in setOf("标为未读", "标记未读", "未读", "Mark unread") },
            pin = texts.firstOrNull { it.label() in setOf("置顶", "取消置顶", "Pin", "Unpin") && it !== tag })
        val isPinned = pinned[row] ?: (tag?.let { it.isShown || geometry.wasVisible(it) } == true)
        removePin(card)
        if (kmeer) {
            (tags + listOfNotNull(tag)).distinct().forEach(geometry::hide)
            children.filter { it !== title && it !== time && it !== content && it !== highlight && it !== badge &&
                it !in avatars && it.isQqMembershipBadge() }.forEach(geometry::hide)
        }
        val rowTitle = title ?: children.firstOrNull { it.isType(QqFinders.SINGLE_LINE) && !it.inQqSummary() }
        val hostPinIcon = children.filterIsInstance<ImageView>().any { it.label() in setOf("置顶", "Pinned") }
        val pinKey = if (isPinned) "list.pinned" else "list.unpinned"
        // Kmeer's ling row has a bound marker; do not synthesize that asset at the avatar edge.
        val standaloneMark = !kmeer
        val pinIcon = if (standaloneMark && isPinned && !hostPinIcon && ctx.features.allows(Feature.ICONS)) {
            (model.icons[pinKey]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(card, it) }
        } else null
        fun rowBackground(item: io.github.kazewwk.kmeext.theme.model.ListItemStyle?): Background? = when {
            messageBox && item?.messageBoxBackground != null -> item.messageBoxBackground
            isPinned && item?.pinnedBackground != null -> item.pinnedBackground
            else -> rowFill(card, item?.card?.background ?: item?.background, model)
        }
        val pageCard = if (model.layout["main"]?.kmeerModule in setOf("hana", "scarlet", "amai")) {
            runtime.homePageCard(card, theme)
        } else null
        val replacement = if (module in setOf("hana", "scarlet", "amai")) Background.None else rowBackground(item)
        val darkFill = replacement?.forState(VisualState.NORMAL) as? Background.Color
        val lightItem = if (theme.dark && darkFill != null && model.layout["main"]?.kmeerModule != null) {
            runtime.assets()?.snapshot?.light?.model?.components?.listItem
        } else null
        val lightShape = rowBackground(lightItem)?.forState(VisualState.NORMAL) as? Background.Image
        val raised = if (ling && darkFill != null && lightShape != null) {
            val bitmap = lightShape.src.normal?.let { runtime.image(card, it)?.bitmap }
            val sample = bitmap?.getPixel(bitmap.width / 2, bitmap.height / 2)
                ?.takeIf { Color.alpha(it) > 0 } ?: 0xffffefef.toInt()
            qqRaisedDarkCardColor(sample, theme.qqHomePanelColor())
        } else null
        val authorInset = if (lightItem?.card != null) lightItem.card?.inset else item?.card?.inset
        val inset = authorInset ?: if (kmeer && replacement != null && replacement != Background.None) {
            val side = if (module == "breeze") 15f else 18f
            Insets(side, 0f, side, 0f)
        } else null
        val rowSurface = raised ?: (pageCard ?: replacement?.takeUnless { it == Background.None })?.let {
            val material = if (pageCard != null && theme.dark) Background.Color(ThemeColor(theme.qqHomePanelColor())) else it
            runtime.qqTitleSurfaceColor(card, material, theme.dark).also { color -> rowSurfaces[row] = color }
        }
        val readableSurface = rowSurface ?: qqSurfaceColor(null, theme.dark).takeIf { kmeer }
        if (readableSurface != null) rowSurfaces[row] = readableSurface else rowSurfaces.remove(row)
        ctx.style(activity, Feature.COMPONENTS) { styler ->
            styler.components.conversation(rowViews, badge != null && muted[badge] == true, isPinned)
            if (replacement != null) {
                if (row !== card) styler.background(row, Background.None)
                if (nativeFill != null && nativeFill !== card && nativeFill !== row) styler.background(nativeFill, Background.None)
                val fill = item?.pressedColor?.normal?.let { pressed ->
                    Background.Stateful(StateValue(replacement.forState(VisualState.NORMAL), Background.Color(pressed),
                        replacement.forState(VisualState.SELECTED), replacement.forState(VisualState.DISABLED)))
                } ?: replacement
                val rawCard = if (model.layout["main"]?.kmeerModule == "scarlet") legacyFlanCard(card, replacement) else null
                val darkCard = if (darkFill != null && lightShape != null) {
                    fun colored(color: Int) = styler.qqTintedShape(card, lightShape, color, fitFixedRegions = true)
                    colored(raised ?: darkFill.color.argb)?.let { normal ->
                        StateDrawableFactory.drawables(VisualStates(normal,
                            item?.pressedColor?.normal?.argb?.let(::colored)))
                    }
                } else null
                if (rawCard != null || darkCard != null) {
                    val artwork = darkCard ?: if (fill is Background.Stateful) {
                        StateDrawableFactory.drawables(VisualStates(checkNotNull(rawCard),
                            styler.drawable(card, fill.states.pressed),
                            styler.drawable(card, fill.states.selected),
                            styler.drawable(card, fill.states.disabled)))
                    } else checkNotNull(rawCard)
                    val density = card.resources.displayMetrics.density
                    styler.backgroundDrawable(card, if (inset != null) io.github.kazewwk.kmeext.render.InsetCardDrawable(
                        artwork, Rect((inset.left * density).roundToInt(), (inset.top * density).roundToInt(),
                            (inset.right * density).roundToInt(), (inset.bottom * density).roundToInt())) else artwork)
                } else styler.background(card, fill, model.tokens.radius["card"] ?: 0f, inset, fitFixedRegions = kmeer)
                val themedDarkDivider = theme.dark && item?.divider?.color != null && lightShape == null
                if (pageCard != null || replacement != Background.None && item?.card?.background != null && !themedDarkDivider) {
                    for (divider in children.filter { it.isQqRowDivider(card) }) {
                        val alpha = divider.alpha
                        if (alpha == 0f) continue
                        styler.onVisualRestore(divider, "qq:row-divider") { restored ->
                            if (restored.alpha == 0f) restored.alpha = alpha
                        }
                        divider.alpha = 0f
                    }
                }
            }
            val timeInk = if (kmeer) rowInk(theme, item?.timeColor, "textTertiary", timeDefault)
                else item?.timeColor
            if (time != null && !themedTimeBackground) {
                styler.components.restore(time)
                if (ling) styler.background(time, Background.None)
                styler.components.customText(time, timeInk, time.textColors) { label, colors ->
                    (label as TextView).setTextColor(colors)
                }
            }
            if (tag != null && isPinned && !kmeer) {
                val tagSurface = runtime.qqTitleSurfaceColor(tag, item?.tag?.background, theme.dark)
                styler.qqReadableText(tag, item?.tag?.textColor, tagSurface)
            }
            if (readableSurface != null) {
                fun label(view: TextView?, ink: StateValue<ThemeColor>?, minimum: Double) {
                    if (view == null) return
                    if (kmeer) {
                        val shade = if (flan && theme.dark && view === content) card to ThemeColor(theme.qqHomePanelColor())
                            else null
                        styler.kmeerText(view, checkNotNull(ink), minimumRatio = minimum, fallbackShade = shade)
                    } else styler.qqReadableText(view, ink, readableSurface)
                }
                val titleInk = if (kmeer) rowInk(theme, item?.titleColor, "textPrimary", titleDefault) else item?.titleColor
                val previewInk = if (kmeer) rowInk(theme, item?.contentColor, "textSecondary", secondaryDefault)
                    else item?.contentColor
                label(title, titleInk, 5.6)
                label(content, previewInk, 5.1)
                label(highlight, if (kmeer) rowInk(theme, item?.extraColor ?: previewInk, "textSecondary", secondaryDefault)
                    else item?.extraColor, 5.1)
                label(time?.takeUnless { flan || !kmeer && themedTimeBackground }, timeInk, 4.7)
                if (kmeer) label(mutedText, previewInk, 5.1)
            }
            if (ling && rowTitle != null) {
                val key = if (isPinned) "list.pinned" else "list.unpinned"
                val mark = rowIcon(rowTitle, model, key)
                if (mark != null) {
                    geometry.prependIcon(rowTitle, rowTitle.dp(14))
                    slots.bind(styler, rowTitle, "ling-row-mark", mark) { label, art ->
                        val size = label.dp(14)
                        val y = (label.height - size) / 2
                        val x = if (label.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                            label.width - label.paddingRight
                        } else label.paddingLeft - size
                        art.setBounds(x, y, x + size, y + size)
                    }
                }
            }
            if (flan) {
                val mark = if (isPinned) rowIcon(card, model, "list.pinned") else null
                val fill = flanTimeBackground(theme)
                if (time != null) {
                    val background = flanTimeDrawable(styler, time, fill)
                    val leading = if (mark != null) time.dp(24) else 0
                    styler.backgroundDrawable(time, InsetDrawable(background, leading, 0, 0, 0))
                    geometry.timeCapsule(time, leading)
                    styler.kmeerText(time, checkNotNull(timeInk), minimumRatio = 4.7)
                    slots.bind(styler, time, "flan-time-mark", mark) { label, art ->
                        val side = label.dp(20)
                        val y = (label.height - side) / 2
                        art.setBounds(0, y, side, y + side)
                    }
                } else if (rowTitle != null) {
                    flanClocks[rowTitle] = FlanClock(flanTimeDrawable(styler, rowTitle, fill), mark)
                    reserveFlanTime(rowTitle, mark != null)
                }
            }
            if (module in setOf("hana", "usagi", "ocha", "amai") && isPinned) {
                val summaryView = content ?: children.firstOrNull { it.isType(QqFinders.SINGLE_LINE) && it.inQqSummary() }
                val defaultLabel = if (module == "ocha") "UP" else "TOP"
                val chip = attachSummaryChip(row, card, summaryView, badgeView, item?.tag?.text?.get() ?: defaultLabel)
                if (chip != null) {
                    val fill = item?.tag?.background ?: Background.Color(ThemeColor(0xffffc3b2.toInt()))
                    styler.background(chip, fill, if (item?.tag?.background == null) 9f else 16f)
                    // Nine-patch content insets never change the caption's usable width.
                    chip.setPadding(chip.dp(9), 0, chip.dp(9), 0)
                    styler.kmeerText(chip, item?.tag?.textColor
                        ?: StateValue(ThemeColor.WHITE), minimumRatio = 6.5)
                }
            } else summaryChips.remove(row)?.let { (it.parent as? ViewGroup)?.removeView(it) }
            if (kmeer && badge != null) {
                val (badgeSurface, badgeText) = badgePigment(badge, item?.badge ?: model.components.badge,
                    badgeIsQuiet(badge), kmeer = true)
                if (badgeSurface != null && badgeText != null) {
                    styler.background(badge, Background.Color(ThemeColor(badgeSurface)), 9f)
                    styler.kmeerText(badge, StateValue(ThemeColor(badgeText)), minimumRatio = 5.2)
                }
            }
            if (time != null && themedTimeBackground) slots.bind(styler, time, "time-divider", styler.drawable(time, item?.timeDivider), QqSlotEdge.TEXT_START)
            if (!kmeer && tag == null && (isPinned || pinIcon != null)) {
                val spec = item?.tag.takeIf { isPinned }
                val label = spec?.text?.get() ?: if (spec != null) {
                    if (card.resources.configuration.locales[0].language == "zh") "置顶" else "Pinned"
                } else ""
                if (label.isNotBlank() || pinIcon != null) {
                    val chip = PinnedChip(card, label, spec?.textColor?.colorFor(card) ?: android.graphics.Color.WHITE,
                        styler.components.pinnedTagBackgroundDrawable(card), pinIcon)
                    val listener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> chip.position(view) }
                    pinOverlays[card] = PinOverlay(chip, listener)
                    card.addOnLayoutChangeListener(listener)
                    card.overlay.add(chip)
                    chip.position(card)
                }
            }
            children.filter { it.isType(QqFinders.SINGLE_LINE) }.forEach { single ->
                if (kmeer && ctx.features.allows(Feature.LAYOUT)) applySingleSize(single, module)
                applySingle(single)
                for (index in 0..1) applyTime(single, index)
                val bg = if (themedTimeBackground) styler.components.timeBackgroundDrawable(single) else null
                if (bg == null) timeBacks.remove(single) else timeBacks[single] = bg
                val divider = if (themedTimeBackground) styler.drawable(single, item?.timeDivider) else null
                if (divider == null) timeDividers.remove(single) else timeDividers[single] = divider
            }
        }
        if (kmeer && ctx.features.allows(Feature.LAYOUT)) {
            val homeModule = checkNotNull(module)
            geometry.apply(row, card, homeModule, avatars.firstOrNull(), title, content, time)
            if (homeModule in setOf("breeze", "rrine")) {
                val summaryWidget = content ?: children.firstOrNull { it.isType(QqFinders.SINGLE_LINE) && it.inQqSummary() }
                ctx.style(activity, Feature.COMPONENTS) {
                    authorClocks.apply(it, row, card, homeModule, time, rowTitle, summaryWidget,
                        badge ?: mutedText, item, rowInk(theme, item?.timeColor, "textTertiary", timeDefault))
                }
            }
        }
        ctx.style(activity, Feature.AVATAR) { styler ->
            if (kmeer) avatars.forEach(styler.avatar::restore) else avatars.forEach(styler.avatar::qqAvatar)
        }
        ctx.style(activity, Feature.ICONS) { styler ->
            for (image in children.filterIsInstance<ImageView>()) {
                val key = when (image.label()) {
                    "置顶", "Pinned" -> "list.pinned"
                    "未读", "消息盒子", "Unread", "Message box" ->
                        if (activeDot && "list.unreadDotActive" in model.icons) "list.unreadDotActive" else "list.unreadDot"
                    "免打扰", "Muted" -> "list.muted"
                    else -> null
                }
                key?.let { image.icon(it) }?.let { styler.icons.apply(it, model.icons) }
            }
        }
    }

    private fun attachSummaryChip(row: View, card: View, summary: View?, badge: View?, label: String): TextView? {
        val parent = (card as? ViewGroup)?.takeIf { it is FrameLayout || it is RelativeLayout }
            ?: summary?.parents()?.drop(1)?.takeWhile { it !== row }
                ?.filterIsInstance<ViewGroup>()?.lastOrNull { it is FrameLayout || it is RelativeLayout }
            ?: return null
        val chip = summaryChips[row]?.takeIf { it.parent === parent } ?: TextView(row.context).apply {
            setSingleLine()
            textSize = 10f
            gravity = Gravity.CENTER
            layoutDirection = row.layoutDirection
        }.also {
            summaryChips.put(row, it)?.let { old -> (old.parent as? ViewGroup)?.removeView(old) }
            parent.addView(it, when (parent) {
                is FrameLayout -> FrameLayout.LayoutParams(-2, row.dp(20), Gravity.TOP or Gravity.END)
                else -> RelativeLayout.LayoutParams(-2, row.dp(20)).apply {
                    addRule(RelativeLayout.ALIGN_PARENT_END)
                    addRule(RelativeLayout.ALIGN_PARENT_TOP)
                }
            })
        }
        if (chip.text.toString() != label) chip.text = label
        val trailing = row.dp(17) + (badge?.width?.coerceAtLeast(row.dp(18))?.plus(row.dp(5))
            ?.takeIf { badge.isShown } ?: 0)
        val params = chip.layoutParams as ViewGroup.MarginLayoutParams
        if (params.marginEnd != trailing || params.topMargin != row.dp(44)) {
            params.marginEnd = trailing
            params.topMargin = row.dp(44)
            chip.layoutParams = params
        }
        val chipWidth = kotlin.math.ceil(chip.paint.measureText(label)).toInt() + row.dp(18)
        summary?.let { geometry.reserveSummary(it, trailing + chipWidth + row.dp(5)) }
        return chip
    }

    private fun rowInk(theme: ThemeView, authored: StateValue<ThemeColor>?, token: String,
                       lightDefault: StateValue<ThemeColor>): StateValue<ThemeColor> =
        if (theme.dark) theme.model.tokens.colors[token] ?: authored
            ?: StateValue(ThemeColor(qqDefaultForeground(true)))
        else authored ?: lightDefault

    private fun applySingleSize(view: View, module: String?) {
        val defaultPx = (QqReflect.call(view, "getTextSize") as? Number)?.toFloat()
            ?: (QqReflect.read(view, "mTextPaint") as? Paint)?.textSize ?: return
        nativeSizes.putIfAbsent(view, defaultPx)
        val sp = if (view.inQqSummary()) 15f else qqHomeTitleSp(module)
        val target = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp,
            view.resources.displayMetrics)
        if (defaultPx != target) QqReflect.call(view, "setTextSize", sp)
        if (!view.inQqSummary()) {
            for (index in 0..1) applyExtendSize(view, index, qqHomeTimeSp(module))
        }
    }

    private val extendSizes = WeakHashMap<View, MutableMap<Int, Float>>()

    private fun applyExtendSize(view: View, index: Int, sp: Float) {
        val extend = (QqReflect.read(view, "mExtendTexts") as? Array<*>)?.getOrNull(index) ?: return
        val paint = QqReflect.read(extend, "mTextPaint") as? Paint ?: return
        extendSizes.getOrPut(view, ::mutableMapOf).putIfAbsent(index, paint.textSize)
        val size = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp,
            view.resources.displayMetrics)
        if (paint.textSize != size) QqReflect.call(view, "setExtendTextSize", sp, index)
    }

    private fun restoreSizes(view: View) {
        val spacing = view.resources.displayMetrics.scaledDensity
        nativeSizes.remove(view)?.let { QqReflect.call(view, "setTextSize", it / spacing) }
        extendSizes.remove(view)?.forEach { (index, size) -> QqReflect.call(view, "setExtendTextSize", size / spacing, index) }
    }

    private fun legacyFlanCard(view: View, background: Background): Drawable? {
        val image = background as? Background.Image ?: return null
        val path = image.src.normal?.takeIf { it.preferred == AssetTier.QHD }?.qhd ?: return null
        if (!path.endsWith(".9.png", true)) return null
        val assets = runtime.assets() ?: return null
        val cards = flanCards.getOrPut(assets) { mutableMapOf() }
        if (path !in cards) {
            val bitmap = assets.render.source.open(path)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false })
            }
            // Kmeer's page patch ends at the bitmap edge and includes an extra zero-area cell.
            // If its row patch is rejected, keep this tier's pixels instead of another tier's white card.
            val guides = bitmap?.ninePatchChunk?.let(io.github.kazewwk.kmeext.render.NinePatchFactory::parseChunk)
            cards[path] = bitmap?.takeIf { guides?.yDivs?.last() == it.height &&
                io.github.kazewwk.kmeext.render.NinePatchFactory.create(it) == null }
        }
        val bitmap = cards[path] ?: return null
        return BitmapDrawable(view.resources, bitmap).apply { gravity = android.view.Gravity.FILL }
    }

    private fun rowFill(view: View, background: Background?, model: ThemeModel): Background? {
        if (model.layout["main"]?.kmeerModule == null) return background
        val image = background as? Background.Image ?: return background
        val tiers = image.src.normal?.takeIf { it.preferred == AssetTier.QHD && it.qhd != null } ?: return background
        val inheritedRow = tiers.fhd ?: tiers.hd ?: return background
        val row = runtime.image(view, AssetRef(inheritedRow))?.bitmap ?: return background
        val override = runtime.image(view, AssetRef(checkNotNull(tiers.qhd)))?.bitmap ?: return background
        // Old imports put home_card_bg in the row slot. It is a page-width card with
        // much larger guides than the inherited row and can tint a whole set of rows.
        if (override.width < row.width * 3 || override.height < row.height * 2) return background
        return image.copy(src = image.src.copy(normal = AssetRef(inheritedRow)))
    }

    private fun restore(row: View) {
        authorClocks.remove(row)
        pinnedLabels.remove(row)
        rowSurfaces.remove(row)
        summaryChips.remove(row)?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val host = row.context.activity()
        row.tree().forEach { view ->
            native.restore(view)
            geometry.restore(view)
            restoreSizes(view)
            timeBacks.remove(view)
            timeDividers.remove(view)
            flanClocks.remove(view)
            restoreExtendPadding(view)
            activeBadges.remove(view)
            removePin(view)
            if (host != null) ctx.style(host, Feature.COMPONENTS) {
                it.components.restore(view)
                it.icons.restore(view)
                it.avatar.restore(view)
            }
        }
    }

    fun restoreCustom(activity: Activity) {
        authorClocks.remove(activity)
        native.restore(activity)
        geometry.restore(activity)
        nativeSizes.keys.toList().filter { it.context.activity() === activity }.forEach(::restoreSizes)
        summaryChips.keys.toList().filter { it.context.activity() === activity }.forEach { row ->
            summaryChips.remove(row)?.let { (it.parent as? ViewGroup)?.removeView(it) }
        }
        timeBacks.keys.toList().filter { it.context.activity() === activity }.forEach(timeBacks::remove)
        timeDividers.keys.toList().filter { it.context.activity() === activity }.forEach(timeDividers::remove)
        flanClocks.keys.toList().filter { it.context.activity() === activity }.forEach(flanClocks::remove)
        extendPaddings.keys.toList().filter { it.context.activity() === activity }.forEach(::restoreExtendPadding)
        pinOverlays.keys.toList().filter { it.context.activity() === activity }.forEach(::removePin)
    }

    private fun removePin(view: View) {
        val pin = pinOverlays.remove(view) ?: return
        view.removeOnLayoutChangeListener(pin.listener)
        view.overlay.remove(pin.chip)
    }

    private fun applySingle(view: View) {
        val theme = runtime.theme(view.context) ?: return
        val spec = theme.model.components.listItem ?: return
        val text = QqReflect.call(view, "getText") as? CharSequence
        val summary = view.inQqSummary()
        val color = when {
            summary && extra(view, text?.toString()) -> spec.extraColor ?: spec.contentColor
            summary -> spec.contentColor
            else -> spec.titleColor
        }
        val current = QqReflect.call(view, "getTextColor") as? ColorStateList ?: return
        val kmeer = theme.model.layout["main"]?.kmeerModule != null
        val rowSurface = rowOf(view)?.let(rowSurfaces::get)?.let { if (kmeer) composedRowColor(view, it) else it }
        val value = if (!kmeer) color else if (summary) rowInk(theme, color, "textSecondary", secondaryDefault)
            else rowInk(theme, color, "textPrimary", titleDefault)
        val original = native.original(view, -1, current)
        val states = if (rowSurface == null) value else qqReadableStates(value, original.defaultColor, rowSurface,
            if (summary) 5.1 else 5.6)
        native.override(view, -1, current, states?.stateColors(original.defaultColor))
    }

    private fun applyTime(view: View, index: Int) {
        val theme = runtime.theme(view.context) ?: return
        val spec = theme.model.components.listItem ?: return
        val current = QqReflect.call(view, "getExtendTextColor", index) as? ColorStateList ?: return
        val module = theme.model.layout["main"]?.kmeerModule
        val flan = module == "scarlet" && !view.inQqSummary()
        val base = if (flan) runtime.qqTitleSurfaceColor(view, flanTimeBackground(theme), theme.dark)
            else rowOf(view)?.let(rowSurfaces::get)?.let { if (module != null) composedRowColor(view, it) else it }
        val value = if (module != null)
            rowInk(theme, spec.timeColor, "textTertiary", if (flan) titleDefault else timeDefault)
        else spec.timeColor
        val original = native.original(view, index, current)
        val states = if (base == null) value else qqReadableStates(value, original.defaultColor, base, 4.7)
        native.override(view, index, current, states?.stateColors(original.defaultColor))
    }

    private fun composedRowColor(view: View, beforeLayout: Int): Int {
        val activity = view.context.activity() ?: return beforeLayout
        var surface = beforeLayout
        if (view.isLaidOut && view.isShown && !view.isLayoutRequested) {
            ctx.style(activity, Feature.COMPONENTS) { surface = it.paintedColor(view).argb }
        }
        return surface
    }

    private fun applyTextSummary(view: View) {
        val text = view as? TextView ?: return
        if (!text.inQqSummary()) return
        val theme = runtime.theme(view.context) ?: return
        val spec = theme.model.components.listItem ?: return
        val module = theme.model.layout["main"]?.kmeerModule
        val highlighted = extra(text)
        if (module == "scarlet" && theme.dark && !highlighted) {
            apply(text)
            return
        }
        val authored = if (highlighted) spec.extraColor ?: spec.contentColor else spec.contentColor
        if (module != null) {
            val activity = view.context.activity() ?: return
            ctx.style(activity, Feature.COMPONENTS) {
                it.kmeerText(text, rowInk(theme, authored, "textSecondary", secondaryDefault), minimumRatio = 5.1)
            }
        } else {
            val current = text.textColors
            val original = native.original(view, -1, current)
            val base = rowOf(view)?.let(rowSurfaces::get)
            val states = if (base == null) authored else qqReadableStates(authored, original.defaultColor, base)
            native.override(view, -1, current, states?.stateColors(original.defaultColor))
        }
    }

    private fun extra(view: View, title: String? = null): Boolean {
        val label = title ?: view.label()
        return label.startsWith("[草稿]") || label.startsWith("[有人@我]") || label.startsWith("[特别关心]") ||
            view.idName()?.contains("highlight", ignoreCase = true) == true
    }

    private fun drawBadge(view: View, next: () -> Any?): Any? {
        val model = runtime.theme(view.context)?.model ?: return next()
        val style = model.components.listItem?.badge ?: model.components.badge
        val kmeer = model.layout["main"]?.kmeerModule != null
        if (style == null && !kmeer) return next()
        val quiet = badgeIsQuiet(view)
        val (background, textColor) = badgePigment(view, style, quiet, kmeer)
        val paint = QqReflect.read(view, "mBgPaint") as? Paint
        val text = QqReflect.read(view, "mTextPaint") as? Paint
        return withPaintColors(paint, background, text, textColor, next)
    }

    private fun badgeIsQuiet(view: View) = muted[view] ?: (view.label() in setOf("免打扰", "Muted"))

    private fun badgePigment(view: View, style: BadgeStyle?, quiet: Boolean, kmeer: Boolean): Pair<Int?, Int?> {
        val fill = if (quiet) style?.mutedColor ?: style?.color.takeUnless { kmeer } else style?.color
        val bg = fill?.colorFor(view) ?: (if (quiet) 0xffadc9ff.toInt() else 0xfff69090.toInt()).takeIf { kmeer }
        val text = if (quiet) style?.mutedTextColor ?: style?.textColor.takeUnless { kmeer } else style?.textColor
        val ink = text?.colorFor(view)
        return bg to if (bg != null && kmeer) qqReadableColor(ink ?: Color.WHITE, bg) else ink
    }

    private data class PinOverlay(val chip: PinnedChip, val listener: View.OnLayoutChangeListener)

    private class PinnedChip(view: View, private val label: String, color: Int,
        private val background: Drawable?, private val icon: Drawable?) : Drawable() {
        private val density = view.resources.displayMetrics.density
        private val padding = (3f * density).toInt()
        private val iconSize = if (icon == null) 0 else (12f * density).toInt()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 10f * view.resources.displayMetrics.scaledDensity
        }

        fun position(view: View) {
            val width = ceil(paint.measureText(label)).toInt() + iconSize + padding * 3
            val height = maxOf(ceil(paint.descent() - paint.ascent()).toInt(), iconSize) + padding * 2
            val left = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                (view.width - width - padding).coerceAtLeast(0)
            } else padding
            setBounds(left, padding, left + width, padding + height)
        }

        override fun draw(canvas: Canvas) {
            background?.let { it.bounds = bounds; it.draw(canvas) }
            val iconTop = bounds.centerY() - iconSize / 2
            icon?.let {
                it.setBounds(bounds.left + padding, iconTop, bounds.left + padding + iconSize, iconTop + iconSize)
                it.draw(canvas)
            }
            canvas.drawText(label, (bounds.left + padding + iconSize).toFloat(), bounds.top + padding - paint.ascent(), paint)
        }

        override fun setAlpha(value: Int) { paint.alpha = value; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        @Deprecated("Translucent decoration")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun rowIcon(view: View, model: ThemeModel, key: String): Drawable? =
        (model.icons[key]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }

    private fun flanTimeBackground(theme: ThemeView): Background {
        if (theme.dark) {
            val panel = theme.qqHomePanelColor()
            return Background.Color(ThemeColor(qqRaisedDarkCardColor(panel, panel)))
        }
        return theme.model.components.listItem?.timeBackground?.forState(VisualState.NORMAL)
            ?.takeUnless { it == Background.None } ?: Background.Color(ThemeColor(0xfff0f0f0.toInt()))
    }

    private fun flanTimeDrawable(styler: WindowStylers, view: View, fill: Background): Drawable {
        if (fill !is Background.Color) styler.drawable(view, fill)?.let { return it }
        return GradientDrawable().apply {
            setColor((fill as? Background.Color)?.color?.argb ?: 0xfff0f0f0.toInt())
            cornerRadius = view.dp(12).toFloat()
            setStroke(view.dp(5), Color.TRANSPARENT)
        }
    }

    private fun reserveFlanTime(view: View, pinned: Boolean) {
        val extents = QqReflect.read(view, "mExtendTexts") as? Array<*> ?: return
        for (index in 0..1) {
            val extent = extents.getOrNull(index) ?: continue
            val padding = QqReflect.read(extent, "mPadding") as? Int ?: continue
            val original = extendPaddings.getOrPut(view, ::mutableMapOf).getOrPut(index) { padding }
            val target = original + view.dp(if (pinned) 48 else 24)
            if (padding != target) {
                QqReflect.call(view, "setExtendTextPadding", target, index)
                view.requestLayout()
            }
        }
    }

    private fun restoreExtendPadding(view: View) {
        extendPaddings.remove(view)?.forEach { (index, padding) ->
            QqReflect.call(view, "setExtendTextPadding", padding, index)
        }
    }

    private fun installTimeDraw() {
        val drawText = runtime.named(QqFinders.SINGLE_LINE, "drawText", Canvas::class.java)
        runtime.hook(drawText, Feature.COMPONENTS,
            HookCallbacks(replace = { call, next ->
                val view = (call.receiver as? View)?.takeIf { it in timeBacks || it in timeDividers || it in flanClocks || authorClocks.ownsExtent(it) }
                val previous = drawingTime.get()
                drawingTime.set(view)
                try { next() } finally { if (previous == null) drawingTime.remove() else drawingTime.set(previous) }
            }))
        val extend = "${QqFinders.SINGLE_LINE}\$ExtendText"
        for (name in listOf("draw", "drawWithBlendMode")) {
            val params = arrayOf(Canvas::class.java, IntArray::class.java, Float::class.javaPrimitiveType!!, Float::class.javaPrimitiveType!!)
            val member = if (name == "draw") runtime.named(extend, name, *params)
                else runtime.named(extend, name, *params, String::class.java)
            if (drawText != null && member != null) authorClocks.canReplaceExtents = true
            runtime.hook(member, Feature.COMPONENTS, HookCallbacks(replace = { call, next ->
                val view = drawingTime.get()
                if (view != null && authorClocks.suppresses(view, call.receiver)) null else next()
            }, before = { call ->
                val view = drawingTime.get() ?: return@HookCallbacks
                val extents = QqReflect.read(view, "mExtendTexts") as? Array<*> ?: return@HookCallbacks
                if (extents.take(2).none { it === call.receiver }) return@HookCallbacks
                val text = QqReflect.read(call.receiver, "mText") as? String ?: return@HookCallbacks
                if (text.isEmpty()) return@HookCallbacks
                val paint = QqReflect.read(call.receiver, "mTextPaint") as? Paint ?: return@HookCallbacks
                val x = call.args[2] as Float
                val y = call.args[3] as Float
                val flan = flanClocks[view]
                val pad = view.dp(if (flan == null) 2 else 12).toFloat()
                val metrics = paint.fontMetrics
                val start = floor(x - pad).toInt()
                val top = floor(y + metrics.ascent).toInt()
                val bottom = ceil(y + metrics.descent).toInt()
                val canvas = call.args[0] as Canvas
                (flan?.background ?: timeBacks[view])?.let { bg ->
                    val width = ceil(paint.measureText(text) + 2 * pad).toInt()
                    val left = start.coerceAtLeast(0).coerceAtMost((view.width - width).coerceAtLeast(0))
                    val topInset = if (flan == null) 0 else view.dp(2)
                    bg.setBounds(left, top - topInset, left + width, bottom + topInset)
                    bg.state = view.drawableState
                    bg.draw(canvas)
                    flan?.pinnedIcon?.let { art ->
                        val size = view.dp(20)
                        val end = left - view.dp(4)
                        val cy = (top + bottom) / 2
                        art.setBounds(end - size, cy - size / 2, end, cy + size / 2)
                        art.draw(canvas)
                    }
                }
                timeDividers[view]?.let { divider ->
                    val width = pad.roundToInt().coerceAtLeast(1)
                    divider.setBounds(start - width * 2, top, start - width, bottom)
                    divider.state = view.drawableState
                    divider.draw(canvas)
                }
            }))
        }
    }
}

private val nativePinLabels = setOf("置顶", "Pinned")
private val membershipLabels = setOf("会员", "qq会员", "超级会员", "qq超级会员", "vip", "svip", "大会员")

private fun View.isQqMembershipBadge(): Boolean = when {
    label().lowercase() in membershipLabels || (this as? TextView)?.text?.toString()?.trim()?.lowercase() in membershipLabels -> true
    else -> idName()?.lowercase()?.let {
        (it.contains("vip") || it.contains("svip")) && (it.contains("badge") || it.contains("icon") || it.contains("mark"))
    } == true || javaClass.simpleName.contains("VipIcon", ignoreCase = true)
}

private fun View.isQqRowDivider(card: View): Boolean {
    if (this === card || parent !== card || this is ViewGroup || this is TextView || this is ImageView) return false
    val id = idName().orEmpty()
    if ("divider" in id || "separator" in id) return true
    val bar = layoutParams?.height ?: return false
    val max = (2f * resources.displayMetrics.density).roundToInt()
    return javaClass == View::class.java && bar in 1..max && background != null &&
        (layoutParams as? android.widget.FrameLayout.LayoutParams)?.gravity?.and(android.view.Gravity.VERTICAL_GRAVITY_MASK) ==
        android.view.Gravity.BOTTOM
}

internal fun StateValue<ThemeColor>.stateColors(fallback: Int? = null): ColorStateList? {
    val base = normal?.argb ?: fallback ?: pressed?.argb ?: selected?.argb ?: disabled?.argb
        ?: focused?.argb ?: windowFocused?.argb ?: enabledFocused?.argb ?: return null
    return StateDrawableFactory.textColors(
        VisualStates(normal?.argb, pressed?.argb, selected?.argb, disabled?.argb,
            focused?.argb, windowFocused?.argb, enabledFocused?.argb),
        ColorStateList.valueOf(base),
    )
}

internal fun StateValue<ThemeColor>.colorFor(view: View): Int? = stateColors()?.let {
    it.getColorForState(view.drawableState, it.defaultColor)
}

internal fun <T> withPaintColors(first: Paint?, firstColor: Int?, second: Paint?, secondColor: Int?, block: () -> T): T {
    val foreground = first?.color
    val background = second?.color
    if (firstColor != null) first?.color = firstColor
    if (secondColor != null) second?.color = secondColor
    return try { block() } finally {
        if (foreground != null) first.color = foreground
        if (background != null) second.color = background
    }
}

internal class QqRowColors {
    private data class Color(val original: ColorStateList, val replacement: ColorStateList)
    private val records = WeakHashMap<View, MutableMap<Int, Color>>()

    fun original(view: View, slot: Int, current: ColorStateList): ColorStateList =
        records[view]?.get(slot)?.takeIf { it.replacement == current }?.original ?: current

    fun override(view: View, slot: Int, current: ColorStateList, replacement: ColorStateList?) {
        val slots = records[view]
        val previous = slots?.get(slot)
        if (replacement == null) {
            if (previous != null && current == previous.replacement) set(view, slot, previous.original)
            slots?.remove(slot)
            if (slots?.isEmpty() == true) records.remove(view)
            return
        }
        records.getOrPut(view, ::mutableMapOf)[slot] = Color(original(view, slot, current), replacement)
        if (current != replacement) set(view, slot, replacement)
    }

    fun restore(view: View) {
        val slots = records.remove(view) ?: return
        for ((slot, colors) in slots) {
            val current = when {
                slot >= 0 -> QqReflect.call(view, "getExtendTextColor", slot)
                view is TextView -> view.textColors
                else -> QqReflect.call(view, "getTextColor")
            }
            if (current == colors.replacement) set(view, slot, colors.original)
        }
    }

    fun restore(activity: Activity) = records.keys.toList().filter { it.context.activity() === activity }.forEach(::restore)

    private fun set(view: View, slot: Int, colors: ColorStateList) {
        when {
            slot >= 0 -> QqReflect.call(view, "setExtendTextColor", colors, slot)
            view is TextView -> view.setTextColor(colors)
            else -> QqReflect.call(view, "setTextColor", colors)
        }
    }
}


internal fun ThemeModel.hasQqTimeBackground(): Boolean = when (val fill = components.listItem?.timeBackground) {
    null, Background.None -> false
    // The shared glass base fills the timestamp with the palette surface. On QQ this is a rectangular chip.
    is Background.Color -> fill.color != color("surface")
    else -> true
}


internal fun View.inQqSummary(): Boolean = parents().any {
    it.isType("${QqFinders.NT}.chats.view.widget.SummaryLayout") ||
        it.isType("${QqFinders.NT}.chats.view.widget.GuildSummaryLayout")
}


internal fun View.isQqMessageBox(): Boolean =
    idName() in setOf("message_box", "msg_box") || javaClass.simpleName.endsWith("MessageBoxLayout") ||
        label() in setOf("消息盒子", "Message box") ||
        isType(QqFinders.SINGLE_LINE) && QqReflect.call(this, "getText")?.toString() == "消息盒子"
