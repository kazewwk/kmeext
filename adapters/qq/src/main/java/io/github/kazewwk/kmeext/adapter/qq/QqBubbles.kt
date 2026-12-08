package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.Context
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.ColorMapper
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.engine.dimImage
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import io.github.kazewwk.kmeext.theme.model.BubbleSetStyle
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.pow

internal class QqBubbles(private val runtime: QqRuntime) {
    private data class HostBubble(val self: Boolean, val decorated: Boolean)
    private data class Rendered(val conversation: String?, val fingerprint: Int, val self: Boolean)
    private val ctx get() = runtime.ctx
    private val pressTargets = WeakHashMap<View, MutableSet<QqBubblePress>>()
    private val templates = WeakHashMap<View, QqBubbleTemplate>()
    private val boundSides = WeakHashMap<View, Boolean>()
    private val hostInfo = WeakHashMap<Any, HostBubble>()
    private val nativeSkinItems = WeakHashMap<Any, Boolean>()
    private val nativeSkinRows = WeakHashMap<View, Boolean>()
    private val attachmentRows = WeakHashMap<View, Boolean>()
    private val memberRows = WeakHashMap<View, Boolean>()
    private val memberVoice = WeakHashMap<View, Boolean>()
    private val formatted = WeakHashMap<View, Rendered>()
    private val typing = WeakHashMap<View, Boolean>()
    private val systemMargins = WeakHashMap<View, ViewGroup.MarginLayoutParams>()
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
            val item = call.args.getOrNull(1) ?: return@after
            val self = QqReflect.call(item, "isSelf") as? Boolean ?: return@after
            synchronized(hostInfo) {
                hostInfo[value] = HostBubble(self, qqHasMemberBubble(item))
                nativeSkinItems[item] = qqHasTextElements(item)
            }
        }

        for (template in QqBubbleTemplate.entries) {
            val key = "aio.template" + template.name.lowercase().replaceFirstChar(Char::uppercase)
            runtime.after(key, Feature.ADAPTATION) { _, result ->
                val root = result as? View ?: return@after
                templates[root] = template
                if (template == QqBubbleTemplate.TIPS) {
                    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) = systemTip(v)
                        override fun onViewDetachedFromWindow(v: View) = restore(v)
                    })
                }
            }
        }
        runtime.hook("bubble.bind", Feature.BUBBLE, HookCallbacks(
            before = { call ->
                (QqReflect.call(call.receiver, "getHostView") as? View)?.let {
                    boundSides.remove(it)
                    nativeSkinRows.remove(it)
                    attachmentRows.remove(it)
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
            val theme = runtime.theme(input.context) ?: return@HookCallbacks value
            val activity = input.context.activity()
            recolorMention(text) { original ->
                val target = theme.qqMentionColor(original) ?: return@recolorMention original
                var readable = target
                if (activity != null) ctx.style(activity, Feature.COMPONENTS) {
                    val model = theme.model
                    readable = if ((model.layout["chat"]?.kmeerModule ?: model.layout["main"]?.kmeerModule) != null) {
                        qqReadableColor(target, it.paintedColor(input).argb, minimum = 5.2)
                    } else it.bubble.readableColor(input, target, original)
                }
                readable
            }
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
            systemTip(root)
            return
        }
        val self = bubbleSide(marker, QqReflect.call(item, "isSelf") as? Boolean) ?: return
        boundSides[root] = self
        memberRows[root] = qqHasMemberBubble(item)
        nativeSkinRows[root] = synchronized(hostInfo) { nativeSkinItems[item] == true }
        attachmentRows[root] = qqHasAttachment(item)
        applyMessage(activity, root, self, notify = true)
    }

    fun rebindVisible(list: ViewGroup?) {
        val activity = list?.context?.activity() ?: return
        for (view in list.tree()) {
            val template = templates[view]
            val self = bubbleSide(template, boundSides[view])
            val voice = voiceSide[view]
            if (self == null && voice == null && template != QqBubbleTemplate.TIPS && view !in typing) continue
            if (!view.isShown) continue
            when {
                template == QqBubbleTemplate.TIPS -> systemTip(view)
                view in typing -> tip(view, typing[view] == true)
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
        val reply = views.filterIsInstance<TextView>().firstOrNull {
            it.idName()?.contains("reply") == true || it.javaClass.simpleName.contains("ReplyTextView")
        }
        if (bubble != null) {
            if (attachmentRows[root] == true) {
                styleNativeAttachment(activity, bubble)
            } else applyBubble(activity, root, bubble, self, message, reply)
        }
        val nickname = views.filterIsInstance<TextView>().firstOrNull { it.javaClass.simpleName == "AIONickTextView" }
        val extra = views.filterIsInstance<TextView>().firstOrNull { it.idName()?.let { id -> "level" in id || "honor" in id } == true }
        if (nickname != null || extra != null) ctx.style(activity, Feature.COMPONENTS) { styler ->
            val theme = ctx.theme(activity) ?: return@style
            val skin = theme.model.components.chatTitle
            val module = theme.model.layout["chat"]?.kmeerModule ?: theme.model.layout["main"]?.kmeerModule
            if (module != null) {
                // Scarlet uses the soft shadow only after the nickname's own color has been corrected.
                nickname?.let { styler.kmeerText(it, skin?.nickname ?: kmeerNickname, minimumRatio = 5.2) }
            } else styler.components.chatTitle(null, nickname, extra)
        }
        ctx.style(activity, Feature.AVATAR) { styler ->
            val model = ctx.theme(activity)?.model ?: return@style
            val layout = model.layout["chat"]
            val themeChat = KmeerLab.Chat(hidePeerAvatar = layout?.peerAvatarVisible?.not() ?: layout?.avatarVisible?.not(),
                hideSelfAvatar = layout?.selfAvatarVisible?.not() ?: layout?.avatarVisible?.not())
            val chat = ctx.kmeerLab.resolve(KmeerLab(chat = themeChat)).chat
            val hide = if (self) chat?.hideSelfAvatar else chat?.hidePeerAvatar
            val kmeer = (layout?.kmeerModule ?: model.layout["main"]?.kmeerModule) != null
            if (kmeer) {
                if (hide == true) views.filter { it.javaClass.simpleName.contains("AvatarContainer") }.map { container ->
                    val parent = container.parent as? FrameLayout
                    parent?.takeUnless { it === root || it.tree().any { child -> child === bubble } } ?: container
                }.distinct().forEach { styler.hideChatAvatar(it) }
            } else {
                views.filterIsInstance<android.widget.ImageView>().filter(View::isQqAvatarImage).forEach { avatar ->
                    styler.avatar.qqAvatar(avatar)
                    if (hide == true) styler.avatar.hide(avatar)
                }
            }
        }
        if (notify && message != null) rendered(message, self)
    }

    private fun styleNativeAttachment(activity: Activity, bubble: View) {
        val theme = ctx.theme(activity) ?: return
        val layout = theme.model.layout
        val module = layout["chat"]?.kmeerModule ?: layout["main"]?.kmeerModule ?: return
        ctx.style(activity, Feature.COMPONENTS) { styler ->
            val labels = bubble.tree().filterIsInstance<TextView>().toList()
            styler.components.restore(bubble, *labels.toTypedArray())
            val original = bubble.background
            if (theme.dark && original != null) {
                val luminance = ColorContrast.luminance(styler.paintedColor(bubble))
                val dim = if (module == "scarlet") {
                    val panel = ThemeColor(theme.darkPanelColor(ctx.themes.current?.light))
                    val limit = ColorContrast.luminance(panel) + .010
                    if (luminance > limit) (1 - (limit / luminance).pow(1 / 2.2)).toFloat().coerceAtMost(.60f) else 0f
                } else if (luminance > .179) .60f else 0f
                // The native background already has the window's density, including its corner radii.
                if (dim > 0f) original.constantState?.newDrawable()?.mutate()?.let { dimmed ->
                    dimmed.state = original.state
                    dimmed.level = original.level
                    dimmed.alpha = original.alpha
                    dimmed.dimImage(dim)
                    styler.backgroundDrawable(bubble, dimmed)
                }
            }
            labels.forEach { styler.kmeerText(it, StateValue(ThemeColor(it.currentTextColor)),
                onBubble = true, minimumRatio = 4.8) }
        }
    }

    private fun applyBubble(activity: Activity, row: View, bubble: View, self: Boolean, text: TextView?,
                            reply: TextView? = null, voice: Boolean = false) {
        val theme = ctx.theme(activity) ?: return
        val model = theme.model
        val set = model.components.bubble ?: return
        val module = model.layout["chat"]?.kmeerModule ?: model.layout["main"]?.kmeerModule
        val kmeer = module != null
        if (voice && "voice" !in (set.applyTo ?: BubbleSetStyle.APPLY_TARGETS)) return
        if (kmeer && (set.self == null || set.peer == null)) return
        val spec = (if (self) set.self else set.peer) ?: return
        ctx.style(activity, Feature.BUBBLE) { stylers ->
            stylers.bubble.restore(bubble, text, reply)
            if (memberVoice[bubble] == true || row.parents().any { memberRows[it] == true } ||
                bubble.tree().any(View::isQqMemberBubbleLayer)) return@style
            val sentinel = bubble.tree().firstOrNull { qqBubbleSentinel(it) != null }
            if (kmeer && !voice && (text == null ||
                    sentinel == null && row.parents().none { nativeSkinRows[it] == true })) return@style
            if (kmeer) {
                val nativeOwner = sentinel ?: bubble
                val owner = if (qqBubbleSentinel(nativeOwner) in setOf(88888, 33333)) {
                    nativeOwner.parent as? View ?: return@style
                } else nativeOwner
                val insets = spec.drawableInset
                val themeMargin = KmeerLab.BubbleMargin(
                    top = insets?.top.validMargin(), bottom = insets?.bottom.validMargin(),
                    left = insets?.left.validMargin(), right = insets?.right.validMargin(),
                )
                val margins = requireNotNull(ctx.kmeerLab.resolve(KmeerLab(bubbleMargin = themeMargin)).bubbleMargin)
                val paintMargins = Insets(margins.left!!.toFloat(), margins.top!!.toFloat(),
                    margins.right!!.toFloat(), margins.bottom!!.toFloat())
                val targets = set.applyTo ?: BubbleSetStyle.APPLY_TARGETS
                stylers.bubble.restore(owner, nativeOwner, text, reply)
                if (!stylers.bubble.applyKmeer(owner, self, paintMargins, fitPatch = true)) return@style
                val verticalReserve = if (module == "breeze" || module == "rrine") nativeOwner.dp(3) else 0
                stylers.symmetricQqPadding(nativeOwner, self, verticalReserve)
                val labels = listOfNotNull(text, reply).distinct()
                val darkImageInk = if (theme.dark && spec.image?.normal != null) model.color("textPrimary")?.let(::StateValue)
                    else null
                val textColors = labels.associateWith { darkImageInk ?: spec.textColor ?: StateValue(ThemeColor(it.currentTextColor)) }
                fun styleText() {
                    if (text != null && "text" in targets) {
                        stylers.kmeerText(text, textColors.getValue(text), onBubble = true, minimumRatio = 4.8)
                    }
                    if (reply != null && "reply" in targets) {
                        stylers.kmeerText(reply, textColors.getValue(reply), onBubble = true, minimumRatio = 4.8)
                    }
                    if (text != null && "link" in targets) {
                        stylers.linkSpans(text, spec.linkColor?.normal?.argb ?: 0xfff57882.toInt())
                    }
                }
                val voiceInk = if (voice) qqVoiceInk(text) else emptyList()
                stylers.layoutKmeerText(owner, nativeOwner, labels + voiceInk, ::styleText)
                if (listOf(paintMargins.left, paintMargins.top, paintMargins.right, paintMargins.bottom).any { it < 0f }) {
                    (owner.parent as? ViewGroup)?.takeIf { it.clipChildren }?.let { parent ->
                        parent.clipChildren = false
                        stylers.onVisualRestore(parent, "qq:bubbleOverflow") { (it as ViewGroup).clipChildren = true }
                    }
                }
                return@style
            }
            val nativeInsets = bubble.background?.opticalInsetsCompat(bubble.resources.displayMetrics.density)
            stylers.bubble.apply(bubble, self, text, reply, preserveHostPadding = true)
            stylers.clipBubble(bubble, 16f, spec.drawableInset ?: nativeInsets)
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

    private fun systemTip(view: View) {
        val activity = view.context.activity() ?: return
        val theme = ctx.theme(activity) ?: return
        val label = view.tree().filterIsInstance<TextView>().firstOrNull() ?: return
        ctx.style(activity, Feature.COMPONENTS) { styler ->
            val style = theme.model.components.chatTitle
            val color = style?.nickname ?: kmeerNickname
            if ((theme.model.layout["chat"]?.kmeerModule ?: theme.model.layout["main"]?.kmeerModule) != null) {
                styler.kmeerText(label, color, minimumRatio = 4.8)
            } else styler.text(label, color)
            styler.linkSpans(label, style?.linkColor?.normal?.argb ?: 0xfff57882.toInt())
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return@style
            if (systemMargins[view] === params) return@style
            val original = Rect(params.leftMargin, params.topMargin, params.rightMargin, params.bottomMargin)
            val inset = (20f * view.resources.displayMetrics.density).toInt()
            systemMargins[view] = params
            styler.onVisualRestore(view, "qq:grayTipMargins") {
                systemMargins.remove(it)
                if (it.layoutParams === params) {
                    params.setMargins(original.left, original.top, original.right, original.bottom)
                    it.layoutParams = params
                }
            }
            params.setMargins(original.left + inset, original.top, original.right + inset, original.bottom)
            view.layoutParams = params
        }
    }

    private fun tip(view: View, unread: Boolean) {
        val activity = view.context.activity() ?: return
        val label = view.tree().filterIsInstance<TextView>().firstOrNull()
        ctx.style(activity, Feature.COMPONENTS) { it.components.chatTip(view, unread, label) }
        val icon = view.tree().filterIsInstance<android.widget.ImageView>().firstOrNull() ?: return
        val key = if (unread) "chatTips.unread" else "chatTips.newMessage"
        val icons = ctx.theme(activity)?.model?.icons ?: return
        ctx.style(activity, Feature.ICONS) { it.icons.apply(io.github.kazewwk.kmeext.engine.IconTarget(key, icon), icons, preserveArtworkColors = true) }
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

private val kmeerNickname = StateValue(ThemeColor(0xe6666666.toInt()), pressed = ThemeColor(0xff666666.toInt()),
    focused = ThemeColor(0xff666666.toInt()), windowFocused = ThemeColor(0xff666666.toInt()),
    enabledFocused = ThemeColor(0xff666666.toInt()))

private fun WindowStylers.hideChatAvatar(view: View) {
    if (view.visibility != View.VISIBLE) return
    val alpha = view.alpha
    onVisualRestore(view, "qq:chatAvatar") {
        if (it.visibility == View.GONE) it.visibility = View.VISIBLE
        if (it.alpha == 0f) it.alpha = alpha
    }
    view.alpha = 0f
    view.visibility = View.GONE
}

private fun WindowStylers.linkSpans(view: TextView, color: Int) {
    val original = view.text as? Spanned ?: return
    val links = original.getSpans(0, original.length, ClickableSpan::class.java)
    if (links.isEmpty()) return
    val result = SpannableString(original)
    val colors = links.map { span ->
        ForegroundColorSpan(color).also {
            result.setSpan(it, original.getSpanStart(span), original.getSpanEnd(span), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    onVisualRestore(view, "qq:chatLinkSpans") {
        val label = it as TextView
        val current = label.text as? Spanned
        if (current != null && current.toString() == original.toString() && colors.all { current.getSpanStart(it) >= 0 }) {
            label.text = original
        }
    }
    view.text = result
}

private fun qqVoiceInk(duration: TextView?): List<View> {
    val player = duration?.parent as? ViewGroup ?: return emptyList()
    val waveform = "${QqFinders.AIO}.msglist.holder.component.ptt.PttAudioWaveView"
    val views = player.tree().toList()
    if (views.none { it.isType(waveform) }) return emptyList()
    return views.filter { it.isType(waveform) || it is android.widget.ImageView }
}

private fun WindowStylers.layoutKmeerText(
    owner: View, paddingOwner: View, labels: List<View>, styleText: () -> Unit,
) {
    val art = owner.background as? KmeerBubbleDrawable
    if (art == null || labels.isEmpty()) {
        styleText()
        return
    }

    val observer = owner.viewTreeObserver
    fun detach(listener: ViewTreeObserver.OnPreDrawListener) {
        if (observer.isAlive) observer.removeOnPreDrawListener(listener)
        owner.viewTreeObserver.removeOnPreDrawListener(listener)
    }
    val listener = object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            if (owner.background !== art) {
                detach(this)
                return true
            }
            if (!owner.isShown || owner.isLayoutRequested || labels.any { it.isLayoutRequested }) return true
            bubble.limitExtremeBubbleInsets(owner, labels)
            if (bubble.avoidKmeerSticker(owner, labels, paddingOwner)) return false
            // Clearance changes in earlier rows can move this label on the next layout pass.
            if (owner.parents().any(View::isLayoutRequested)) return true
            detach(this)
            styleText()
            return true
        }
    }
    observer.addOnPreDrawListener(listener)
    onVisualRestore(owner, "qq:kmeerSticker") { detach(listener) }
}

/** Ported from Kmeer (red.lolita.aoba) with the author's permission. */
private fun WindowStylers.symmetricQqPadding(view: View, self: Boolean, verticalReserve: Int) {
    val original = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
    val horizontal = if (self) original.left else original.right
    if (original.left == horizontal && original.right == horizontal && verticalReserve == 0) return
    val relative = if (view.isPaddingRelative) view.paddingStart to view.paddingEnd else null
    onVisualRestore(view, "qq:symmetricBubblePadding") {
        if (relative == null) it.setPadding(original.left, original.top, original.right, original.bottom)
        else it.setPaddingRelative(relative.first, original.top, relative.second, original.bottom)
    }
    view.setPadding(horizontal, original.top + verticalReserve, horizontal, original.bottom + verticalReserve)
}

private fun Float?.validMargin(): Int? = this?.takeIf { it in -5f..5f }?.toInt()

private fun qqBubbleSentinel(view: View): Int? =
    (view.background as? ColorDrawable)?.color?.takeIf { it in setOf(66666, 88888, 23333, 33333) }

private fun qqHasAttachment(item: Any?): Boolean {
    val elements = QqReflect.call(QqReflect.call(item, "getMsgRecord"), "getElements") as? List<*> ?: return false
    return elements.any { QqReflect.call(it, "getFileElement") != null || QqReflect.call(it, "getPicElement") != null }
}

private fun qqHasTextElements(item: Any): Boolean {
    val elements = QqReflect.call(QqReflect.call(item, "getMsgRecord"), "getElements") as? List<*> ?: return false
    return elements.isNotEmpty() && elements.all {
        QqReflect.call(it, "getTextElement") != null || QqReflect.call(it, "getReplyElement") != null ||
            QqReflect.call(it, "getFaceElement") != null
    }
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
