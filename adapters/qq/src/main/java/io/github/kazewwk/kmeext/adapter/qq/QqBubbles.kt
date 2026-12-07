package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.Context
import android.graphics.Paint
import android.text.SpannableString
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.ColorMapper
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.theme.model.BubbleSetStyle
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class QqBubbles(private val runtime: QqRuntime) {
    private data class HostBubble(val self: Boolean, val decorated: Boolean)
    private data class Rendered(val conversation: String?, val fingerprint: Int, val self: Boolean)
    private val ctx get() = runtime.ctx
    private val pressTargets = WeakHashMap<View, MutableSet<QqBubblePress>>()
    private val templates = WeakHashMap<View, QqBubbleTemplate>()
    private val boundSides = WeakHashMap<View, Boolean>()
    private val hostInfo = WeakHashMap<Any, HostBubble>()
    private val memberRows = WeakHashMap<View, Boolean>()
    private val memberVoice = WeakHashMap<View, Boolean>()
    private val formatted = WeakHashMap<View, Rendered>()
    private val typing = WeakHashMap<View, Boolean>()
    private val voiceSide = WeakHashMap<View, Boolean>()

    fun install() {
        val setPressed = View::class.java.getMethod("setPressed", Boolean::class.javaPrimitiveType)
        runtime.hook(setPressed, Feature.BUBBLE, HookCallbacks(after = { call, result ->
            val source = call.receiver as View
            pressTargets[source]?.forEach { it.sync(source.isPressed) }
            result
        }))
        runtime.after("bubble.skinInfo", Feature.BUBBLE) { call, value ->
            if (value == null) return@after
            val item = call.args.getOrNull(1)
            val self = QqReflect.call(item, "isSelf") as? Boolean ?: return@after
            synchronized(hostInfo) { hostInfo[value] = HostBubble(self, qqHasMemberBubble(item)) }
        }

        for (template in QqBubbleTemplate.entries) {
            val key = "aio.template" + template.name.lowercase().replaceFirstChar(Char::uppercase)
            runtime.after(key, Feature.ADAPTATION) { _, result ->
                val root = result as? View ?: return@after
                templates[root] = template
                if (template == QqBubbleTemplate.TIPS) {
                    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) = tip(v, false)
                        override fun onViewDetachedFromWindow(v: View) = restore(v)
                    })
                }
            }
        }
        runtime.hook("bubble.bind", Feature.BUBBLE, HookCallbacks(
            before = { call ->
                (QqReflect.call(call.receiver, "getHostView") as? View)?.let {
                    boundSides.remove(it)
                    memberRows.remove(it)
                    restore(it)
                }
            },
            after = { call, value ->
                val root = QqReflect.call(call.receiver, "getHostView") as? View
                if (root != null) bind(root, runtime.method("bubble.item")?.invoke(call.receiver))
                value
            },
        ))
        runtime.after("bubble.ptt", Feature.BUBBLE) { call, _ ->
            val root = call.receiver?.let { runtime.method("bubble.pttView")?.invoke(it) } as? View ?: return@after
            val info = synchronized(hostInfo) { hostInfo[call.args.firstOrNull()] }
            val self = info?.self
                ?: bubbleSide(template(root), root.parents().firstNotNullOfOrNull { boundSides[it] }) ?: return@after
            val holder = root.parent as? View ?: root
            voiceSide[holder] = self
            memberVoice[holder] = info?.decorated == true
            val time = root.tree().filterIsInstance<TextView>().firstOrNull { it.text.any(Char::isDigit) }
            val activity = root.context.activity() ?: return@after
            applyBubble(activity, holder, holder, self, time, voice = true)
        }
        runtime.after("bubble.pttText", Feature.BUBBLE) { call, _ ->
            val root = call.receiver?.let { runtime.method("bubble.pttView")?.invoke(it) } as? View ?: return@after
            val parent = root.parent as? View ?: return@after
            val translation = parent.tree().firstOrNull { it.javaClass.simpleName == "SelectableLinearLayout" } ?: return@after
            val activity = root.context.activity() ?: return@after
            val self = bubbleSide(template(parent), voiceSide[parent]) ?: return@after
            val text = translation.tree().filterIsInstance<TextView>().firstOrNull()
            voiceSide[translation] = self
            memberVoice[translation] = memberVoice[parent] == true
            applyBubble(activity, parent, translation, self, text, voice = true)
        }
        runtime.after("aio.navTip", Feature.COMPONENTS) { call, _ ->
            val root = call.receiver as? View ?: return@after
            val unread = (call.args.firstOrNull() as? Enum<*>)?.name == "STRONG" ||
                (call.args.getOrNull(1) as? String)?.contains("未读") == true
            typing[root] = unread
            tip(root, unread)
        }
        runtime.after("aio.navText", Feature.COMPONENTS) { call, _ ->
            val root = call.receiver as? View ?: return@after
            tip(root, typing[root] ?: ((call.args.firstOrNull() as? String)?.contains("未读") == true))
        }
        runtime.hook("aio.navDraw", Feature.COMPONENTS, HookCallbacks(replace = { call, next ->
            val view = call.receiver as? View ?: return@HookCallbacks next()
            val tips = runtime.theme(view.context)?.model?.components?.chatTips ?: return@HookCallbacks next()
            val spec = (if (typing[view] == true) tips.unread else tips.newMessage) ?: return@HookCallbacks next()
            fun paint(key: String) = runtime.field("aio.$key")?.get(view) as? Paint
            val color = spec.textColor?.colorFor(view)
            withPaintColors(paint("navPaint"), color, paint("navTransitionPaint"), color) {
                if (spec.background == null || view.background == null) {
                    next()
                } else {
                    // Keep QQ's animated text, icon and hit area, while revealing the themed background.
                    val invisible = android.graphics.Color.TRANSPARENT
                    withPaintColors(paint("navShadowPaint"), invisible, paint("navFillPaint"), invisible) {
                        withPaintColors(paint("navTransitionFillPaint"), invisible, null, null, next)
                    }
                }
            }
        }))
        runtime.hook("aio.navIcons", Feature.ICONS, HookCallbacks(before = { call ->
            val view = call.receiver as? View ?: return@HookCallbacks
            val icons = runtime.theme(view.context)?.model?.icons ?: return@HookCallbacks
            for ((index, key) in listOf("chatTips.unread", "chatTips.newMessage").withIndex()) {
                val src = (icons[key]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src ?: continue
                runtime.image(view, src)?.let { call.args[index] = it }
            }
        }))
        runtime.hook("aio.mention", Feature.COMPONENTS, HookCallbacks(after = { call, value ->
            val text = value as? SpannableString ?: return@HookCallbacks value
            val input = call.args.getOrNull(5) as? TextView ?: return@HookCallbacks value
            val rgb = runtime.theme(input.context)?.qqMentionColor(input.paint.color) ?: return@HookCallbacks value
            recolorMention(text, rgb)
        }))
        val messageText = "${QqFinders.NT}.aio.widget.AIOMsgTextView"
        runtime.hook(runtime.named(messageText, "setText", CharSequence::class.java, TextView.BufferType::class.java),
            Feature.BACKGROUND, HookCallbacks(after = { call, result ->
                val view = call.receiver as? TextView
                if (view != null) bubbleSide(template(view), null)?.let { rendered(view, it) }
                result
            }))
        val wave = "${QqFinders.AIO}.msglist.holder.component.ptt.PttAudioWaveView"
        runtime.hook(runtime.named(wave, "setProgressColor", Int::class.javaPrimitiveType!!), Feature.BUBBLE,
            HookCallbacks(before = { call ->
                val view = call.receiver as? View ?: return@HookCallbacks
                if (view.parents().any { memberVoice[it] == true || memberRows[it] == true }) return@HookCallbacks
                val self = bubbleSide(template(view), view.parents().firstNotNullOfOrNull { voiceSide[it] }) ?: return@HookCallbacks
                val bubble = runtime.theme(view.context)?.model?.components?.bubble
                val rgb = (if (self) bubble?.self else bubble?.peer)?.textColor?.colorFor(view) ?: return@HookCallbacks
                call.args[0] = ColorMapper.replaceRgb(call.args[0] as Int, rgb)
            }))
    }

    private fun template(view: View): QqBubbleTemplate? = view.parents().firstNotNullOfOrNull { templates[it] }

    private fun bind(root: View, item: Any?) {
        val activity = root.context.activity() ?: return
        if (ctx.pages.page(activity).key != "chat") return
        val marker = template(root)
        if (marker == QqBubbleTemplate.TIPS) {
            tip(root, false)
            return
        }
        val self = bubbleSide(marker, QqReflect.call(item, "isSelf") as? Boolean) ?: return
        boundSides[root] = self
        memberRows[root] = qqHasMemberBubble(item)
        applyMessage(activity, root, self, notify = true)
    }

    fun rebindVisible(list: ViewGroup?) {
        val activity = list?.context?.activity() ?: return
        for (view in list.tree()) {
            val template = templates[view]
            val self = bubbleSide(template, boundSides[view])
            val voice = voiceSide[view]
            if (self == null && voice == null && template != QqBubbleTemplate.TIPS && view !in typing) continue
            if (!view.visibleOnScreen()) continue
            when {
                template == QqBubbleTemplate.TIPS || view in typing -> tip(view, typing[view] == true)
                self != null -> applyMessage(activity, view, self, notify = false)
            }
            if (voice != null) {
                val text = view.tree().filterIsInstance<TextView>().firstOrNull {
                    view.javaClass.simpleName == "SelectableLinearLayout" || it.text.any(Char::isDigit)
                }
                applyBubble(activity, view.parent as? View ?: view, view, voice, text, voice = true)
            }
        }
        // Scroll-to-unread/new-message controls sit outside the message list.
        typing.keys.toList().filter { it.context.activity() === activity &&
            it.visibleOnScreen() && it.parents().none { parent -> parent === list }
        }.forEach { tip(it, typing[it] == true) }
    }

    private fun applyMessage(activity: Activity, root: View, self: Boolean, notify: Boolean) {
        val views = root.tree().toList()
        val bubble = views.firstOrNull { it.javaClass.simpleName == "BubbleLayoutCompatPress" }
        val message = views.filterIsInstance<TextView>().firstOrNull { it.javaClass.simpleName == "AIOMsgTextView" }
        val reply = views.filterIsInstance<TextView>().firstOrNull { it.idName()?.contains("reply") == true }
        if (bubble != null) applyBubble(activity, root, bubble, self, message, reply)
        val nickname = views.filterIsInstance<TextView>().firstOrNull { it.javaClass.simpleName == "AIONickTextView" }
        val extra = views.filterIsInstance<TextView>().firstOrNull { it.idName()?.let { id -> "level" in id || "honor" in id } == true }
        if (nickname != null || extra != null) ctx.style(activity, Feature.COMPONENTS) { styler ->
            val theme = ctx.theme(activity) ?: return@style
            styler.components.chatTitle(null, nickname, extra)
            val skin = theme.model.components.chatTitle
            val base = qqSurfaceColor(theme.model.surface("chat").background, theme.dark)
            nickname?.let { styler.qqReadableText(it, skin?.nickname, base) }
            extra?.let { styler.qqReadableText(it, skin?.nicknameExtra, base) }
        }
        ctx.style(activity, Feature.AVATAR) { styler ->
            val layout = ctx.theme(activity)?.model?.layout?.get("chat")
            val visible = (if (self) layout?.selfAvatarVisible else layout?.peerAvatarVisible) ?: layout?.avatarVisible
            val containers = views.filter { it.javaClass.simpleName.contains("AvatarContainer") }
            val avatars = views.filterIsInstance<android.widget.ImageView>().filter {
                it.isQqAvatarImage() || (it.label() in setOf("头像", "avatar") &&
                    it.parents().any { parent -> parent in containers })
            }
            avatars.forEach { avatar ->
                styler.avatar.qqAvatar(avatar)
                if (visible == false) styler.avatar.hide(avatar)
            }
        }
        if (notify && message != null) rendered(message, self)
    }

    private fun applyBubble(activity: Activity, row: View, bubble: View, self: Boolean, text: TextView?,
                            reply: TextView? = null, voice: Boolean = false) {
        val set = ctx.theme(activity)?.model?.components?.bubble ?: return
        if (voice && "voice" !in (set.applyTo ?: BubbleSetStyle.APPLY_TARGETS)) return
        val spec = (if (self) set.self else set.peer) ?: return
        ctx.style(activity, Feature.BUBBLE) { stylers ->
            stylers.bubble.restore(bubble, text, reply)
            if (memberVoice[bubble] == true || row.parents().any { memberRows[it] == true } ||
                bubble.tree().any(View::isQqMemberBubbleLayer)) return@style
            val nativeInsets = bubble.background?.opticalInsetsCompat(bubble.resources.displayMetrics.density)
            // 17090 r/i/93.xml and 9v.xml let BubbleLayoutCompatPress grow
            // around the content. A fixed-height host slot must keep its measured padding.
            val fixedHeight = bubble.layoutParams?.height != ViewGroup.LayoutParams.WRAP_CONTENT
            stylers.bubble.apply(bubble, self, text, reply, preserveHostPadding = fixedHeight)
            val radius = if (ctx.theme(activity)?.model?.layout?.get("main")?.kmeerModule == null) 16f else null
            val insets = spec.drawableInset ?: nativeInsets
            if (!fixedHeight && insets != null) stylers.offsetQqBubbleContent(bubble, insets)
            if (radius != null) stylers.clipBubble(bubble, radius, insets)
            else insets?.let { stylers.insetBubble(bubble, it) }
            if (spec.pressedImage != null || spec.image?.pressed != null) {
                val source = bubblePressSource(row, bubble, text)
                if (source !== bubble) {
                    val press = QqBubblePress(bubble)
                    val sourceRef = WeakReference(source)
                    pressTargets.getOrPut(source, ::linkedSetOf).add(press)
                    stylers.bubble.onRestore(bubble) {
                        sourceRef.get()?.let { view ->
                            pressTargets[view]?.let { states ->
                                states.remove(press)
                                if (states.isEmpty()) pressTargets.remove(view)
                            }
                        }
                        press.restore()
                    }
                    press.sync(source.isPressed)
                }
            }
        }
    }

    private fun tip(view: View, unread: Boolean) {
        val activity = view.context.activity() ?: return
        val label = view.tree().filterIsInstance<TextView>().firstOrNull()
        ctx.style(activity, Feature.COMPONENTS) { it.components.chatTip(view, unread, label) }
        val icon = view.tree().filterIsInstance<android.widget.ImageView>().firstOrNull() ?: return
        val key = if (unread) "chatTips.unread" else "chatTips.newMessage"
        val icons = ctx.theme(activity)?.model?.icons ?: return
        ctx.style(activity, Feature.ICONS) { it.icons.apply(io.github.kazewwk.kmeext.engine.IconTarget(key, icon), icons) }
    }

    private fun rendered(view: TextView, self: Boolean) {
        val activity = view.context.activity() ?: return
        val page = ctx.pages.page(activity)
        if (page.key != "chat" || page.conversation == null || view.text.isNullOrEmpty()) return
        val content = view.text
        val rendered = Rendered(page.conversation, content.toString().hashCode(), self)
        if (formatted.put(view, rendered) != rendered) ctx.message(activity, content, received = !self)
    }

    private fun restore(root: View) {
        val activity = root.context.activity() ?: return
        ctx.style(activity, Feature.BUBBLE) { styler ->
            root.tree().forEach { view ->
                voiceSide.remove(view)
                memberVoice.remove(view)
                styler.bubble.restore(view)
                styler.icons.restore(view)
                styler.avatar.restore(view)
            }
        }
    }

}

private fun io.github.kazewwk.kmeext.engine.WindowStylers.offsetQqBubbleContent(
    bubble: View, inset: io.github.kazewwk.kmeext.theme.model.Insets,
) {
    val authored = android.graphics.Rect()
    if (bubble.background?.getPadding(authored) != true || authored == android.graphics.Rect()) return
    val previous = android.graphics.Rect(bubble.paddingLeft, bubble.paddingTop, bubble.paddingRight, bubble.paddingBottom)
    val relative = if (bubble.isPaddingRelative) bubble.paddingStart to bubble.paddingEnd else null
    onVisualRestore(bubble, "qq:bubble-content-inset") { view ->
        if (relative == null) view.setPadding(previous.left, previous.top, previous.right, previous.bottom)
        else view.setPaddingRelative(relative.first, previous.top, relative.second, previous.bottom)
    }
    val density = bubble.resources.displayMetrics.density
    fun add(value: Int, dp: Float) = (value + (dp * density).roundToInt()).coerceAtLeast(0)
    // Drawable insets move the visible patch. Its content padding is measured from
    // those bounds, so move the text with the patch as well.
    bubble.setPadding(add(previous.left, inset.left), add(previous.top, inset.top),
        add(previous.right, inset.right), add(previous.bottom, inset.bottom))
}

// 17090's native message record exposes the VAS attributes independently of the
// drawable, which may arrive after the row bind.
internal fun qqHasMemberBubble(item: Any?): Boolean {
    val record = QqReflect.call(item, "getMsgRecord") ?: return false
    val attributes = QqReflect.read(record, "msgAttrs") as? Map<*, *> ?: return false
    val vas = QqReflect.read(attributes[1], "vasMsgInfo")
    val bubble = QqReflect.read(vas, "bubbleInfo")
    return listOf("bubbleId", "subBubbleId", "bubbleDiyTextId").any { key ->
        (QqReflect.read(bubble, key) as? Number)?.toInt()?.let { it > 0 } == true
    }
}

private fun View.isQqMemberBubbleLayer(): Boolean {
    if (!isShown) return false
    val name = javaClass.simpleName
    return name.contains("VipBubble", true) || name.contains("BubblePendant", true) ||
        idName()?.let { it.contains("vip_bubble", true) || it.contains("bubble_pendant", true) } == true
}

private fun android.graphics.drawable.Drawable.opticalInsetsCompat(density: Float): io.github.kazewwk.kmeext.theme.model.Insets? {
    if (android.os.Build.VERSION.SDK_INT < 29) return null
    val value = opticalInsets
    if (value.top == 0 && value.bottom == 0 && value.left == 0 && value.right == 0) return null
    return io.github.kazewwk.kmeext.theme.model.Insets(value.left / density, value.top / density,
        value.right / density, value.bottom / density)
}

internal enum class QqBubbleTemplate { PEER, SELF, TIPS }

internal fun bubbleSide(template: QqBubbleTemplate?, hostSide: Boolean?): Boolean? = when (template) {
    QqBubbleTemplate.TIPS -> null
    QqBubbleTemplate.SELF -> hostSide ?: true
    QqBubbleTemplate.PEER -> hostSide ?: false
    null -> hostSide
}


internal fun bubblePressSource(row: View, bubble: View, text: View?): View {
    val chain = (text ?: bubble).parents().takeWhile { it !== row }.toList() + row
    return chain.firstOrNull(View::isLongClickable) ?: chain.firstOrNull(View::isClickable) ?: bubble
}

internal class QqBubblePress(bubble: View) {
    private val target = WeakReference(bubble)
    private var original = bubble.isPressed
    private var applied: Boolean? = null

    fun sync(value: Boolean) {
        val view = target.get() ?: return
        if (view.isPressed == value) return
        if (view.isPressed != applied) original = view.isPressed
        applied = value
        view.isPressed = value
    }

    fun restore() {
        target.get()?.let { if (it.isPressed == applied) it.isPressed = original }
    }
}
