package io.github.kazewwk.velum.adapter.qq

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.velum.engine.ConversationViews
import io.github.kazewwk.velum.engine.Feature
import io.github.kazewwk.velum.engine.HookCallbacks
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.ThemeModel
import io.github.kazewwk.velum.theme.model.StateValue
import io.github.kazewwk.velum.theme.model.VisualState
import io.github.kazewwk.velum.theme.model.ThemeColor
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.floor

internal class QqRows(private val runtime: QqRuntime) {
    private val ctx get() = runtime.ctx
    private val pinned = WeakHashMap<View, Boolean>()
    private val muted = WeakHashMap<View, Boolean>()
    private val installed = WeakHashMap<View, Boolean>()
    private val native = QqRowColors()
    private val drawingTime = ThreadLocal<View?>()
    private val timeBacks = WeakHashMap<View, Drawable>()
    private val pinOverlays = WeakHashMap<View, PinOverlay>()

    fun install() {
        runtime.after("list.itemLayout", Feature.COMPONENTS) { _, result ->
            val row = result as? View ?: return@after
            apply(row)
        }
        runtime.hook("list.holderBind", Feature.COMPONENTS, HookCallbacks(
            before = { holderView(it.receiver)?.let(::restore) },
            after = { call, result -> holderView(call.receiver)?.let(::apply); result },
        ))
        runtime.hook("list.recycle", Feature.COMPONENTS, HookCallbacks(before = { call ->
            holderView(call.receiver)?.let { row ->
                restore(row)
                pinned.remove(row)
            }
        }))
        runtime.after("list.itemBgPart", Feature.COMPONENTS) { call, _ ->
            val row = holderView(call.args.getOrNull(1)) ?: return@after
            pinned[row] = runtime.method("list.pinned")?.invoke(call.args[0]) == true
            apply(row)
        }
        runtime.after("list.itemBgInject", Feature.COMPONENTS) { call, _ ->
            val background = call.args.getOrNull(1) as? View ?: return@after
            rowOf(background)?.let(::apply)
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
                    view.invalidate()
                }
            }
        }
        installTimeDraw()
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
        val model = ctx.theme(activity)?.model ?: return
        if (model.components.listItem == null && model.components.avatar == null && model.icons.isEmpty()) return
        val children = row.tree().toList()
        val texts = children.filterIsInstance<TextView>()
        val card = children.firstOrNull { it.idName() == "aua" } ?: row
        val summary = texts.firstOrNull { it.hasParent("${QqFinders.NT}.chats.view.widget.SummaryLayout") && !extra(it) }
        val highlight = texts.firstOrNull { it.hasParent("${QqFinders.NT}.chats.view.widget.SummaryLayout") && extra(it) }
        val time = texts.firstOrNull { it.idName()?.contains("time") == true }
        val title = texts.firstOrNull { it.idName()?.contains("title") == true && it !== summary }
        val tag = texts.firstOrNull { it.label() in setOf("置顶", "Pinned") && it.parents().any { parent -> parent === card } }
        val badge = texts.firstOrNull { it.javaClass.simpleName.contains("Badge") }
        val avatars = children.filter { it is ImageView && (it.javaClass.simpleName.contains("Avatar") ||
            it.parents().any { p -> p.javaClass.simpleName.endsWith("RecentAvatarViewWrapper") }) }
        val themedTimeBackground = model.hasQqTimeBackground()
        val rowViews = ConversationViews(card, title = title, time = time.takeIf { themedTimeBackground },
            content = summary, extra = highlight, badge = badge,
            pinnedTag = tag, delete = texts.firstOrNull { it.label() in setOf("删除", "Delete") },
            markUnread = texts.firstOrNull { it.label() in setOf("标为未读", "标记未读", "未读", "Mark unread") },
            pin = texts.firstOrNull { it.label() in setOf("置顶", "取消置顶", "Pin", "Unpin") && it !== tag })
        val isPinned = pinned[row] == true || tag != null
        removePin(card)
        val hostPinIcon = children.filterIsInstance<ImageView>().any { it.label() in setOf("置顶", "Pinned") }
        val pinIcon = if (!hostPinIcon && ctx.features.allows(Feature.ICONS)) {
            (model.icons["list.pinned"]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(card, it) }
        } else null
        ctx.style(activity, Feature.COMPONENTS) { styler ->
            styler.components.conversation(rowViews, badge != null && muted[badge] == true, isPinned)
            if (time != null && !themedTimeBackground) {
                styler.components.restore(time)
                styler.components.customText(time, model.components.listItem?.timeColor, time.textColors) { label, colors ->
                    (label as TextView).setTextColor(colors)
                }
            }
            if (isPinned && tag == null) {
                val spec = model.components.listItem?.tag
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
            }
        }
        ctx.style(activity, Feature.AVATAR) { styler -> avatars.forEach(styler.avatar::apply) }
        ctx.style(activity, Feature.ICONS) { styler ->
            for (image in children.filterIsInstance<ImageView>()) {
                val key = when (image.label()) {
                    "置顶", "Pinned" -> "list.pinned"
                    "未读", "消息盒子", "Unread" -> "list.unreadDot"
                    "免打扰", "Muted" -> "list.muted"
                    else -> null
                }
                key?.let { image.icon(it) }?.let { styler.icons.apply(it, model.icons) }
            }
        }
    }

    private fun restore(row: View) {
        val host = row.context.activity()
        row.tree().forEach { view ->
            native.restore(view)
            timeBacks.remove(view)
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
        val summary = view.hasParent("${QqFinders.NT}.chats.core.adapter.holder.RecentContactItemRightLayout") ||
            view.hasParent("${QqFinders.NT}.chats.view.widget.SummaryLayout")
        val color = when {
            summary && extra(view, text?.toString()) -> spec.extraColor ?: spec.contentColor
            summary -> spec.contentColor
            else -> spec.titleColor
        }
        val current = QqReflect.call(view, "getTextColor") as? ColorStateList ?: return
        native.override(view, -1, current, color?.stateColors(current.defaultColor))
    }

    private fun applyTime(view: View, index: Int) {
        val spec = runtime.theme(view.context)?.model?.components?.listItem ?: return
        val current = QqReflect.call(view, "getExtendTextColor", index) as? ColorStateList ?: return
        native.override(view, index, current, spec.timeColor?.stateColors(current.defaultColor))
    }

    private fun applyTextSummary(view: View) {
        val text = view as? TextView ?: return
        if (!text.hasParent("${QqFinders.NT}.chats.view.widget.SummaryLayout")) return
        val spec = runtime.theme(view.context)?.model?.components?.listItem ?: return
        val value = if (extra(text)) spec.extraColor ?: spec.contentColor else spec.contentColor
        val current = text.textColors
        native.override(view, -1, current, value?.stateColors(current.defaultColor))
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
                val view = (call.receiver as? View)?.takeIf { it in timeBacks }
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
                val bg = timeBacks[view] ?: return@HookCallbacks
                bg.setBounds(floor(x - pad).toInt(), floor(y + metrics.ascent).toInt(),
                    ceil(x + paint.measureText(text) + pad).toInt(), ceil(y + metrics.descent).toInt())
                bg.state = view.drawableState
                bg.draw(call.args[0] as Canvas)
            }))
        }
    }
}

internal fun StateValue<ThemeColor>.stateColors(fallback: Int? = null): ColorStateList? {
    val base = normal?.argb ?: fallback ?: pressed?.argb ?: selected?.argb ?: disabled?.argb ?: return null
    return ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_pressed),
            intArrayOf(android.R.attr.state_selected), intArrayOf()),
        intArrayOf(disabled?.argb ?: base, pressed?.argb ?: base, selected?.argb ?: base, base),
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
