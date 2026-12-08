package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.ConversationViews
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.render.StateDrawableFactory
import io.github.kazewwk.kmeext.render.VisualStates
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.AssetTier
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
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
    private val drawingTime = ThreadLocal<View?>()
    private val timeBacks = WeakHashMap<View, Drawable>()
    private val timeDividers = WeakHashMap<View, Drawable>()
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
            if (rowOf(view) != null && index in 0..1) applyTime(view, index)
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
        if (model.components.listItem == null && model.components.avatar == null && model.icons.isEmpty()) return
        val children = row.tree().toList()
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
        val tag = texts.firstOrNull {
            it.label() in setOf("置顶", "Pinned") && it.parents().any { parent -> parent === card }
        } ?: pinnedLabels[row]?.get()?.takeIf { it in texts && it.parents().any { parent -> parent === card } }
        if (tag != null) pinnedLabels[row] = WeakReference(tag) else pinnedLabels.remove(row)
        val badge = texts.firstOrNull { it.javaClass.simpleName.contains("Badge") }
        val avatars = children.filter { it is ImageView && (it.javaClass.simpleName.contains("Avatar") ||
            it.parents().any { p -> p.javaClass.simpleName.endsWith("RecentAvatarViewWrapper") }) }
        val legacyFlanTime = model.layout["main"]?.kmeerModule == "scarlet" &&
            (item?.timeBackground?.forState(VisualState.NORMAL) as? Background.Color)?.color?.argb == 0xfffde0a8.toInt()
        val themedTimeBackground = !legacyFlanTime && model.hasQqTimeBackground()
        val rowViews = ConversationViews(card, title = title, time = time.takeIf { themedTimeBackground },
            content = content, extra = highlight, badge = badge,
            pinnedTag = tag, delete = texts.firstOrNull { it.label() in setOf("删除", "Delete") },
            markUnread = texts.firstOrNull { it.label() in setOf("标为未读", "标记未读", "未读", "Mark unread") },
            pin = texts.firstOrNull { it.label() in setOf("置顶", "取消置顶", "Pin", "Unpin") && it !== tag })
        val isPinned = pinned[row] ?: (tag?.isShown == true)
        removePin(card)
        val hostPinIcon = children.filterIsInstance<ImageView>().any { it.label() in setOf("置顶", "Pinned") }
        val pinKey = if (isPinned) "list.pinned" else "list.unpinned"
        // Kmeer's ling row has a bound marker; do not synthesize that asset at the avatar edge.
        val standaloneMark = model.layout["main"]?.kmeerModule != "rrine"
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
        val replacement = if (pageCard != null) Background.None else rowBackground(item)
        val darkFill = replacement?.forState(VisualState.NORMAL) as? Background.Color
        val lightItem = if (theme.dark && darkFill != null && model.layout["main"]?.kmeerModule != null) {
            runtime.assets()?.snapshot?.light?.model?.components?.listItem
        } else null
        val lightShape = rowBackground(lightItem)?.forState(VisualState.NORMAL) as? Background.Image
        val inset = if (lightItem?.card != null) lightItem.card?.inset else item?.card?.inset
        val rowSurface = (pageCard ?: replacement?.takeUnless { it == Background.None })?.let {
            val material = if (pageCard != null && theme.dark) model.color("surface")?.let { color -> Background.Color(color) } else it
            runtime.qqTitleSurfaceColor(card, material, theme.dark).also { color -> rowSurfaces[row] = color }
        }
        if (rowSurface == null) rowSurfaces.remove(row)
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
                    fun colored(color: Int) = styler.qqTintedShape(card, lightShape, color)
                    colored(darkFill.color.argb)?.let { normal ->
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
                } else styler.background(card, fill, model.tokens.radius["card"] ?: 0f, item?.card?.inset)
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
            val timeInk = if (theme.dark && model.layout["main"]?.kmeerModule != null)
                model.tokens.colors["textPrimary"] ?: item?.timeColor
            else item?.timeColor
            if (time != null && !themedTimeBackground) {
                styler.components.restore(time)
                if (legacyFlanTime) styler.background(time, Background.None)
                styler.components.customText(time, timeInk, time.textColors) { label, colors ->
                    (label as TextView).setTextColor(colors)
                }
            }
            if (tag != null && isPinned) {
                val tagSurface = runtime.qqTitleSurfaceColor(tag, item?.tag?.background, theme.dark)
                styler.qqReadableText(tag, item?.tag?.textColor, tagSurface)
            }
            if (rowSurface != null) {
                title?.let { styler.qqReadableText(it, item?.titleColor, rowSurface) }
                content?.let { styler.qqReadableText(it, item?.contentColor, rowSurface) }
                highlight?.let { styler.qqReadableText(it, item?.extraColor, rowSurface) }
                time?.takeUnless { themedTimeBackground }?.let { styler.qqReadableText(it, timeInk, rowSurface) }
            }
            if (time != null && themedTimeBackground) slots.bind(styler, time, "time-divider", styler.drawable(time, item?.timeDivider), QqSlotEdge.TEXT_START)
            if (tag == null && (isPinned || pinIcon != null)) {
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
                applySingle(single)
                for (index in 0..1) applyTime(single, index)
                val bg = if (themedTimeBackground) styler.components.timeBackgroundDrawable(single) else null
                if (bg == null) timeBacks.remove(single) else timeBacks[single] = bg
                val divider = if (themedTimeBackground) styler.drawable(single, item?.timeDivider) else null
                if (divider == null) timeDividers.remove(single) else timeDividers[single] = divider
            }
        }
        ctx.style(activity, Feature.AVATAR) { styler -> avatars.forEach(styler.avatar::qqAvatar) }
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
        pinnedLabels.remove(row)
        rowSurfaces.remove(row)
        val host = row.context.activity()
        row.tree().forEach { view ->
            native.restore(view)
            timeBacks.remove(view)
            timeDividers.remove(view)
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
        native.restore(activity)
        timeBacks.keys.toList().filter { it.context.activity() === activity }.forEach(timeBacks::remove)
        timeDividers.keys.toList().filter { it.context.activity() === activity }.forEach(timeDividers::remove)
        pinOverlays.keys.toList().filter { it.context.activity() === activity }.forEach(::removePin)
    }

    private fun removePin(view: View) {
        val pin = pinOverlays.remove(view) ?: return
        view.removeOnLayoutChangeListener(pin.listener)
        view.overlay.remove(pin.chip)
    }

    private fun applySingle(view: View) {
        val spec = runtime.theme(view.context)?.model?.components?.listItem ?: return
        val text = QqReflect.call(view, "getText") as? CharSequence
        val summary = view.inQqSummary()
        val color = when {
            summary && extra(view, text?.toString()) -> spec.extraColor ?: spec.contentColor
            summary -> spec.contentColor
            else -> spec.titleColor
        }
        val current = QqReflect.call(view, "getTextColor") as? ColorStateList ?: return
        val rowSurface = rowOf(view)?.let(rowSurfaces::get)
        val states = if (rowSurface == null) color else qqReadableStates(color, current.defaultColor, rowSurface)
        native.override(view, -1, current, states?.stateColors(current.defaultColor))
    }

    private fun applyTime(view: View, index: Int) {
        val theme = runtime.theme(view.context) ?: return
        val spec = theme.model.components.listItem ?: return
        val current = QqReflect.call(view, "getExtendTextColor", index) as? ColorStateList ?: return
        val base = rowOf(view)?.let(rowSurfaces::get)
        val ink = if (theme.dark && base != null && theme.model.layout["main"]?.kmeerModule != null &&
            !theme.model.hasQqTimeBackground())
            theme.model.tokens.colors["textPrimary"] ?: spec.timeColor
        else spec.timeColor
        val states = if (base == null) ink else qqReadableStates(ink, current.defaultColor, base)
        native.override(view, index, current, states?.stateColors(current.defaultColor))
    }

    private fun applyTextSummary(view: View) {
        val text = view as? TextView ?: return
        if (!text.inQqSummary()) return
        val spec = runtime.theme(view.context)?.model?.components?.listItem ?: return
        val value = if (extra(text)) spec.extraColor ?: spec.contentColor else spec.contentColor
        val current = text.textColors
        val base = rowOf(view)?.let(rowSurfaces::get)
        val states = if (base == null) value else qqReadableStates(value, current.defaultColor, base)
        native.override(view, -1, current, states?.stateColors(current.defaultColor))
    }

    private fun extra(view: View, title: String? = null): Boolean {
        val label = title ?: view.label()
        return label.startsWith("[草稿]") || label.startsWith("[有人@我]") || label.startsWith("[特别关心]") ||
            view.idName()?.contains("highlight", ignoreCase = true) == true
    }

    private fun drawBadge(view: View, next: () -> Any?): Any? {
        val model = runtime.theme(view.context)?.model ?: return next()
        val style = model.components.listItem?.badge ?: model.components.badge ?: return next()
        val quiet = muted[view] == true
        val bg = if (quiet) style.mutedColor ?: style.color else style.color
        val fg = if (quiet) style.mutedTextColor ?: style.textColor else style.textColor
        val paint = QqReflect.read(view, "mBgPaint") as? Paint
        val text = QqReflect.read(view, "mTextPaint") as? Paint
        return withPaintColors(paint, bg?.colorFor(view), text, fg?.colorFor(view), next)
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

    private fun installTimeDraw() {
        runtime.hook(runtime.named(QqFinders.SINGLE_LINE, "drawText", Canvas::class.java), Feature.COMPONENTS,
            HookCallbacks(replace = { call, next ->
                val view = (call.receiver as? View)?.takeIf { it in timeBacks || it in timeDividers }
                val previous = drawingTime.get()
                drawingTime.set(view)
                try { next() } finally { if (previous == null) drawingTime.remove() else drawingTime.set(previous) }
            }))
        val extend = "${QqFinders.SINGLE_LINE}\$ExtendText"
        for (name in listOf("draw", "drawWithBlendMode")) {
            val params = arrayOf(Canvas::class.java, IntArray::class.java, Float::class.javaPrimitiveType!!, Float::class.javaPrimitiveType!!)
            val member = if (name == "draw") runtime.named(extend, name, *params)
                else runtime.named(extend, name, *params, String::class.java)
            runtime.hook(member, Feature.COMPONENTS, HookCallbacks(before = { call ->
                val view = drawingTime.get() ?: return@HookCallbacks
                val extents = QqReflect.read(view, "mExtendTexts") as? Array<*> ?: return@HookCallbacks
                if (extents.take(2).none { it === call.receiver }) return@HookCallbacks
                val text = QqReflect.read(call.receiver, "mText") as? String ?: return@HookCallbacks
                if (text.isEmpty()) return@HookCallbacks
                val paint = QqReflect.read(call.receiver, "mTextPaint") as? Paint ?: return@HookCallbacks
                val x = call.args[2] as Float
                val y = call.args[3] as Float
                val pad = view.resources.displayMetrics.density * 2f
                val metrics = paint.fontMetrics
                val start = floor(x - pad).toInt()
                val top = floor(y + metrics.ascent).toInt()
                val bottom = ceil(y + metrics.descent).toInt()
                val canvas = call.args[0] as Canvas
                timeBacks[view]?.let { bg ->
                    bg.setBounds(start, top, ceil(x + paint.measureText(text) + pad).toInt(), bottom)
                    bg.state = view.drawableState
                    bg.draw(canvas)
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

    fun override(view: View, slot: Int, current: ColorStateList, replacement: ColorStateList?) {
        val slots = records[view]
        val previous = slots?.get(slot)
        if (replacement == null) {
            if (previous != null && current == previous.replacement) set(view, slot, previous.original)
            slots?.remove(slot)
            if (slots?.isEmpty() == true) records.remove(view)
            return
        }
        val original = if (previous != null && current == previous.replacement) previous.original else current
        records.getOrPut(view, ::mutableMapOf)[slot] = Color(original, replacement)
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
