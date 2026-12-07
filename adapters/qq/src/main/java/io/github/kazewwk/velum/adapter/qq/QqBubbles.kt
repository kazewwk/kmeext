package io.github.kazewwk.velum.adapter.qq

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Paint
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.kazewwk.velum.engine.ColorMapper
import io.github.kazewwk.velum.engine.Feature
import io.github.kazewwk.velum.engine.HookCallbacks
import io.github.kazewwk.velum.theme.model.BubbleSetStyle
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.VisualState
import java.util.WeakHashMap

internal class QqBubbles(private val runtime: QqRuntime) {
    private enum class Template { PEER, SELF, TIPS }
    private data class Rendered(val conversation: String?, val fingerprint: Int, val self: Boolean)
    private val ctx get() = runtime.ctx
    private val templates = WeakHashMap<View, Template>()
    private val boundSides = WeakHashMap<View, Boolean>()
    private val defaultInfo = WeakHashMap<Any, Boolean>()
    private val formatted = WeakHashMap<View, Rendered>()
    private val typing = WeakHashMap<View, Boolean>()
    private val voiceSide = WeakHashMap<View, Boolean>()

    fun install() {
        runtime.after("bubble.skinInfo", Feature.BUBBLE) { call, value ->
            if (value == null) return@after
            val context = call.args.firstOrNull() as? Context ?: return@after
            val activity = runtime.activity(context) ?: return@after
            val self = QqReflect.call(call.args.getOrNull(1), "isSelf") as? Boolean ?: return@after
            val bubble = ctx.theme(activity)?.model?.components?.bubble ?: return@after
            val spec = (if (self) bubble.self else bubble.peer) ?: return@after
            synchronized(defaultInfo) { defaultInfo[value] = self }
            val target = activity.window.decorView
            ctx.style(activity, Feature.BUBBLE) { styler ->
                val member = runtime.method("bubble.background")
                val setter = runtime.method("bubble.backgroundSetter")
                val host = member?.invoke(value)
                if (host != null && setter != null) {
                    styler.bubble.staticDrawable(target, self)?.let { setter.invoke(host, it) }
                }
            }
            if ("text" in (bubble.applyTo ?: BubbleSetStyle.APPLY_TARGETS)) {
                val colors = runtime.method("bubble.colors")?.invoke(value)
                if (colors != null) {
                    val state = spec.textColor
                    if (state != null) {
                        for (field in colors.javaClass.declaredFields.filter { it.type == ColorStateList::class.java }) {
                            field.isAccessible = true
                            val current = field.get(colors) as? ColorStateList ?: continue
                            val updated = state.stateColors(current.defaultColor) ?: continue
                            field.set(colors, updated)
                        }
                    }
                }
            }
        }

        for (template in Template.entries) {
            val key = "aio.template" + template.name.lowercase().replaceFirstChar(Char::uppercase)
            runtime.after(key, Feature.ADAPTATION) { _, result ->
                val root = result as? View ?: return@after
                templates[root] = template
                if (template == Template.TIPS) {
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
            val self = synchronized(defaultInfo) { defaultInfo[call.args.firstOrNull()] }
                ?: template(root)?.let { it == Template.SELF } ?: return@after
            val holder = root.parent as? View ?: root
            voiceSide[holder] = self
            val time = root.tree().filterIsInstance<TextView>().firstOrNull { it.text.any(Char::isDigit) }
            val activity = root.context.activity() ?: return@after
            ctx.style(activity, Feature.BUBBLE) { it.bubble.apply(holder, self, time) }
        }
        runtime.after("bubble.pttText", Feature.BUBBLE) { call, _ ->
            val root = call.receiver?.let { runtime.method("bubble.pttView")?.invoke(it) } as? View ?: return@after
            val parent = root.parent as? View ?: return@after
            val translation = parent.tree().firstOrNull { it.javaClass.simpleName == "SelectableLinearLayout" } ?: return@after
            val activity = root.context.activity() ?: return@after
            val self = template(parent)?.let { it == Template.SELF } ?: voiceSide[parent] ?: return@after
            val text = translation.tree().filterIsInstance<TextView>().firstOrNull()
            voiceSide[translation] = self
            ctx.style(activity, Feature.BUBBLE) { it.bubble.apply(translation, self, text) }
        }
        runtime.hook("bubble.textColor", Feature.BUBBLE, HookCallbacks(after = { _, value ->
            if (value !is Int) return@HookCallbacks value
            val model = runtime.colorTheme() ?: return@HookCallbacks value
            val color = model.components.bubble?.peer?.textColor?.normal ?: model.color("textOnBubblePeer")
            color?.argb?.let { ColorMapper.replaceRgb(value, it) } ?: value
        }))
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
            val rgb = runtime.theme(input.context)?.model?.color("link")?.argb ?: return@HookCallbacks value
            asMention(text, rgb)
        }))
        val messageText = "${QqFinders.NT}.aio.widget.AIOMsgTextView"
        runtime.hook(runtime.named(messageText, "setText", CharSequence::class.java, TextView.BufferType::class.java),
            Feature.BACKGROUND, HookCallbacks(after = { call, result ->
                val view = call.receiver as? TextView
                if (view != null && template(view) != null) rendered(view, template(view) == Template.SELF)
                result
            }))
        val wave = "${QqFinders.AIO}.msglist.holder.component.ptt.PttAudioWaveView"
        runtime.hook(runtime.named(wave, "setProgressColor", Int::class.javaPrimitiveType!!), Feature.BUBBLE,
            HookCallbacks(before = { call ->
                val view = call.receiver as? View ?: return@HookCallbacks
                val self = template(view)?.let { it == Template.SELF }
                    ?: view.parents().firstNotNullOfOrNull { voiceSide[it] } ?: return@HookCallbacks
                val bubble = runtime.theme(view.context)?.model?.components?.bubble
                val rgb = (if (self) bubble?.self else bubble?.peer)?.textColor?.colorFor(view) ?: return@HookCallbacks
                call.args[0] = ColorMapper.replaceRgb(call.args[0] as Int, rgb)
            }))
    }

    private fun template(view: View): Template? = view.parents().firstNotNullOfOrNull { templates[it] }

    private fun bind(root: View, item: Any?) {
        val activity = root.context.activity() ?: return
        if (ctx.pages.page(activity).key != "chat") return
        val marker = template(root)
        if (marker == Template.TIPS) {
            tip(root, false)
            return
        }
        val self = QqReflect.call(item, "isSelf") as? Boolean ?: marker?.let { it == Template.SELF } ?: return
        boundSides[root] = self
        applyMessage(activity, root, self, notify = true)
    }

    fun rebindVisible(list: ViewGroup?) {
        val activity = list?.context?.activity() ?: return
        for (view in list.tree()) {
            val template = templates[view]
            val self = boundSides[view] ?: template?.let { it == Template.SELF }
            val voice = voiceSide[view]
            if (self == null && voice == null && view !in typing) continue
            if (!view.visibleOnScreen()) continue
            when {
                template == Template.TIPS || view in typing -> tip(view, typing[view] == true)
                self != null -> applyMessage(activity, view, self, notify = false)
            }
            if (voice != null) {
                val text = view.tree().filterIsInstance<TextView>().firstOrNull {
                    view.javaClass.simpleName == "SelectableLinearLayout" || it.text.any(Char::isDigit)
                }
                ctx.style(activity, Feature.BUBBLE) { it.bubble.apply(view, voice, text) }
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
        if (bubble != null) ctx.style(activity, Feature.BUBBLE) { it.bubble.apply(bubble, self, message, reply) }
        val nickname = views.filterIsInstance<TextView>().firstOrNull { it.javaClass.simpleName == "AIONickTextView" }
        val extra = views.filterIsInstance<TextView>().firstOrNull { it.idName()?.let { id -> "level" in id || "honor" in id } == true }
        if (nickname != null || extra != null) ctx.style(activity, Feature.COMPONENTS) { it.components.chatTitle(null, nickname, extra) }
        ctx.style(activity, Feature.AVATAR) { styler ->
            views.filter { it.javaClass.simpleName.contains("AvatarContainer") }.forEach(styler.avatar::apply)
        }
        if (notify && message != null) rendered(message, self)
    }

    private fun tip(view: View, unread: Boolean) {
        val activity = view.context.activity() ?: return
        val label = view.tree().filterIsInstance<TextView>().firstOrNull()
        ctx.style(activity, Feature.COMPONENTS) { it.components.chatTip(view, unread, label) }
        val icon = view.tree().filterIsInstance<android.widget.ImageView>().firstOrNull() ?: return
        val key = if (unread) "chatTips.unread" else "chatTips.newMessage"
        val icons = ctx.theme(activity)?.model?.icons ?: return
        ctx.style(activity, Feature.ICONS) { it.icons.apply(io.github.kazewwk.velum.engine.IconTarget(key, icon), icons) }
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
                styler.bubble.restore(view)
                styler.icons.restore(view)
                styler.avatar.restore(view)
            }
        }
    }

    private fun asMention(text: SpannableString, color: Int): SpannableString {
        val result = SpannableString(text)
        val spans = result.getSpans(0, result.length, ForegroundColorSpan::class.java)
        for (span in spans) {
            val start = result.getSpanStart(span)
            val end = result.getSpanEnd(span)
            val flags = result.getSpanFlags(span)
            result.removeSpan(span)
            result.setSpan(ForegroundColorSpan(ColorMapper.replaceRgb(span.foregroundColor, color)), start, end, flags)
        }
        return result
    }
}
