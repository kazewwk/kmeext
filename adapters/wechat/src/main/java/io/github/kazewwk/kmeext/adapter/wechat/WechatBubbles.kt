package io.github.kazewwk.kmeext.adapter.wechat

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.NinePatchDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.kazewwk.kmeext.engine.BubbleStyler
import io.github.kazewwk.kmeext.engine.FinderResults
import io.github.kazewwk.kmeext.engine.colorList
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

internal object WechatBubbleContrast {
    private const val MINIMUM = 4.5

    fun replacement(original: Int, background: Int, preferred: Int? = null): Int? {
        fun contrast(color: Int) = ColorUtils.calculateContrast(color, background)
        if (contrast(original) >= MINIMUM) return null
        if (preferred != null && contrast(preferred) >= MINIMUM) return preferred
        return if (contrast(Color.BLACK) >= contrast(Color.WHITE)) Color.BLACK else Color.WHITE
    }
}

internal class WechatBubbles(
    found: FinderResults,
    private val diagnose: (String) -> Unit = {},
) {
    private val message = found.field("chat.message")?.apply { isAccessible = true }
    private val wrapper = found.field("chat.message.wrapper")?.apply { isAccessible = true }
    private val direction = found.field("chat.direction")?.apply { isAccessible = true }
    private val renderedText = found.method("chat.renderedText")?.apply { isAccessible = true }
    private var bodyReported = false

    private class Binding(val self: Boolean) {
        var bubble: WeakReference<View>? = null
        var sharedBackground: WeakReference<View>? = null
        var quote: WeakReference<View>? = null
        var nativeContainer: WeakReference<View>? = null
        var text = emptyList<WeakReference<View>>()
        var voiceWave = emptyList<WeakReference<TextView>>()
        var installed: Drawable? = null
        var attempted = false
        var press: AutoCloseable? = null
        var owner: WeakReference<BubbleStyler>? = null
        var detach: View.OnAttachStateChangeListener? = null
    }

    private val bindings = WeakHashMap<View, Binding>()
    private class PressState(bubble: View) {
        private val target = WeakReference(bubble)
        private var original = bubble.isPressed
        private var applied: Boolean? = null

        fun sync(pressed: Boolean) {
            val bubble = target.get() ?: return
            if (bubble.isPressed == pressed) return
            if (bubble.isPressed != applied) original = bubble.isPressed
            applied = pressed
            bubble.isPressed = pressed
        }

        fun restore() {
            target.get()?.let { if (it.isPressed == applied) it.isPressed = original }
        }
    }

    private class TextState(val colors: ColorStateList, val setter: Method, var current: Int)

    private val pressTargets = WeakHashMap<View, PressState>()
    private val textStates = WeakHashMap<View, TextState>()
    private val samples = WeakHashMap<Drawable.ConstantState, Int>()
    private var sampledTheme: WeakReference<ThemeView>? = null
    private val patchSamples = arrayOfNulls<Int>(2)

    fun bind(row: View, item: Any?): Boolean? {
        restore(row, null)
        val envelope = runCatching {
            if (item != null && wrapper?.declaringClass?.isInstance(item) == true) wrapper.get(item) else item
        }.getOrNull()
        val msg = runCatching {
            if (envelope != null && message?.declaringClass?.isInstance(envelope) == true) message.get(envelope) else envelope
        }.getOrNull()
        val send = runCatching {
            if (msg != null && direction?.declaringClass?.isInstance(msg) == true) direction.getInt(msg) else null
        }.getOrNull()
        val self = when (send) {
            0 -> false
            1 -> true
            else -> {
                diagnose("field_isSend unavailable for message wrapper")
                return null
            }
        }
        val binding = Binding(self)
        val weakRow = WeakReference(row)
        val detach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {}
            override fun onViewDetachedFromWindow(view: View) {
                weakRow.get()?.takeIf { bindings[it] === binding }?.let { restore(it, null) }
            }
        }
        binding.detach = detach
        row.addOnAttachStateChangeListener(detach)
        bindings[row] = binding
        locate(row, binding)
        return self
    }

    private fun locate(row: View, binding: Binding): View? {
        // On 3220 the text holders return their MMNeat7extView itself. The base holder returns clickArea.
        val holder = row.tag
        val container = runCatching { holder?.javaClass?.getMethod("getMainContainerView")?.invoke(holder) }
            .getOrNull() as? View
        binding.nativeContainer = container?.takeIf { it.isShownWithin(row) }?.let(::WeakReference)
        val visible = row.tree().filter { it.isShownWithin(row) }.toList()
        val quoteLabel = visible.firstOrNull { it.id in QUOTE_LABELS }
        // Device 3220 (2026-12-09) never matched the numeric id; its text body dumps as MMNeat7extView id/bkl.
        val body = visible.firstOrNull { it.id == 0x7f0a168b && it.isHostType(NEAT_TEXT) }
            ?: visible.firstOrNull { it.isHostType(NEAT_TEXT) && it.entryName() == "bkl" }
        val alternative = visible.firstOrNull { it.id == 0x7f0a1659 && it is TextView }
        val file = visible.firstOrNull { it.id == 0x7f0a1677 }
        val voice = visible.filterIsInstance<TextView>().firstOrNull {
            it.id in VOICE_SKINS && it.background?.isNativePatch() == true &&
                (it.id == VOICE_BUBBLE || it.isHostType("com.tencent.mm.ui.base.AnimImageView"))
        }
        val voiceGroup = voice?.parent as? ViewGroup
        val duration = voiceGroup?.findViewById<TextView>(VOICE_DURATION)?.takeIf { it.isShownWithin(row) }
        val primary = body ?: alternative ?: duration
            ?: file?.tree()?.firstOrNull { it.id == 0x7f0a69bd && it.isShownWithin(file) }
        if (primary == null) {
            diagnose("no visible 3220 message body or file title in bound row")
            val texts = row.tree().filter { it.isHostType(NEAT_TEXT) || it is TextView }.toList()
            // Sticker and image rows have no shown text at all; only a row with shown text we failed to read is evidence.
            if (!bodyReported && texts.any { it.isShownWithin(row) }) {
                bodyReported = true
                // One-off evidence: which text views the row really has, and whether they were shown yet.
                diagnose("message text views in row: " + texts
                    .take(8).joinToString { "${it.javaClass.simpleName}/${it.entryName()}/0x${Integer.toHexString(it.id)}/" +
                        if (it.isShownWithin(row)) "shown" else "hidden" })
            }
            return null
        }
        val voiceRow = primary === duration
        val fileCard = body == null && alternative == null && !voiceRow
        fun hasSkin(view: View): Boolean {
            val background = view.background ?: return false
            return !fileCard || background.isNativePatch()
        }
        val native = voice.takeIf { voiceRow }
            ?: container?.takeIf { it.isShownWithin(row) && primary.isShownWithin(it) && hasSkin(it) }
            ?: generateSequence(primary) { it.parent as? View }.takeWhile { it !== row }.firstOrNull(::hasSkin)
        val shared = native?.takeIf { it !== primary && !fileCard && quoteLabel?.isShownWithin(it) == true }
        val bubble = if (shared != null) primary else native
        val quote = quoteLabel?.let { label ->
            generateSequence(label) { it.parent as? View }.takeWhile {
                it !== row && !(primary.isShownWithin(it))
            }.lastOrNull()
        }
        val detail = bubble?.tree()?.filter { label ->
            label !== primary && label.isShownWithin(bubble) &&
                (label.isHostType(NEAT_TEXT) || label is TextView && label.id in MESSAGE_DETAILS)
        }.orEmpty().toList()
        binding.text = (listOf(primary) + detail).map(::WeakReference)
        binding.voiceWave = if (voiceRow) voiceGroup.tree().filterIsInstance<TextView>()
            .filter { it.id in VOICE_SKINS }.map(::WeakReference).toList() else emptyList()
        binding.bubble = bubble?.let(::WeakReference)
        binding.sharedBackground = shared?.let(::WeakReference)
        binding.quote = quote?.let(::WeakReference)
        if (bubble == null) diagnose("no native bubble skin on message view or container")
        return bubble
    }

    fun messageText(row: View): CharSequence? {
        val binding = bindings[row] ?: return null
        if (binding.voiceWave.isNotEmpty()) return null
        val view = binding.text.firstOrNull()?.get() ?: return null
        return (view as? TextView)?.text
            ?: renderedText?.takeIf { it.declaringClass.isInstance(view) }?.invoke(view) as? CharSequence
    }

    fun visibleRows(root: View): Map<View, Boolean> = bindings.entries
        .filter { it.key.isShownWithin(root) }.associate { it.key to it.value.self }

    // A bound row owns the visual regions protected from list fading. Keep the content and
    // its background together, including native card types and replies with a split skin.
    fun fadeContent(list: ViewGroup): Sequence<View> = sequence {
        val top = IntArray(2)
        val at = IntArray(2)
        list.getLocationInWindow(top)
        for ((row, binding) in bindings) {
            if (!row.isShownWithin(list)) continue
            row.getLocationInWindow(at)
            if (at[1] + row.height < top[1] || at[1] > top[1] + list.height) continue
            binding.nativeContainer?.get()?.let { yield(it) }
                ?: yieldAll(binding.text.mapNotNull(WeakReference<View>::get))
            yieldAll(row.tree().filter { it is android.widget.ImageView })
        }
    }

    fun restyle(root: View, styler: BubbleStyler, theme: ThemeView, margin: KmeerLab.BubbleMargin? = null) {
        for (row in bindings.keys.toList()) if (row.isShownWithin(root)) apply(row, styler, theme, margin)
    }

    fun apply(row: View, styler: BubbleStyler, theme: ThemeView, margin: KmeerLab.BubbleMargin? = null) {
        val binding = bindings[row] ?: return diagnose("row has no message binding")
        val bubble = binding.bubble?.get()?.takeIf { it.isShownWithin(row) } ?: locate(row, binding) ?: return
        val labels = binding.text.mapNotNull(WeakReference<View>::get)
        val voice = binding.voiceWave.mapNotNull(WeakReference<TextView>::get)
        val shared = binding.sharedBackground?.get()
        val quote = binding.quote?.get()
        binding.attempted = true
        styler.restore(bubble, shared, quote, *(labels + voice).toTypedArray())

        val bubbles = theme.model.components.bubble ?: return diagnose("snapshot has no bubble component")
        val spec = (if (binding.self) bubbles.self else bubbles.peer) ?: return diagnose("snapshot has no bubble for direction")
        val original = bubble.background
        binding.owner = WeakReference(styler)
        val fill = spec.background?.forState(VisualState.NORMAL)
        val margins = margin.wechatInsets(spec.drawableInset) ?: Insets(0f, 0f, 0f, 0f)
        if (fill is Background.MaterialFill && spec.imageFor(VisualState.NORMAL) == null) {
            styler.applyInHostLayout(bubble, binding.self)
        } else {
            styler.applyKmeer(bubble, binding.self, margins, usePressed = true)
        }
        val drawable = bubble.background?.takeUnless { it === original }
        binding.installed = drawable
        if (drawable == null) {
            if (spec.imageFor(VisualState.NORMAL) != null || fill is Background.Image) {
                diagnose("NinePatch drawable unavailable")
            } else if (fill !is Background.MaterialFill) diagnose("bubble drawable unavailable")
            return
        }
        val duration = (labels.firstOrNull() as? TextView)?.takeIf { voice.isNotEmpty() }
        val padding = styler.symmetricKmeerPadding(shared ?: bubble, binding.self)
        if (shared != null) {
            styler.symmetricKmeerPadding(bubble, binding.self)
            styler.releaseSharedBubbleFill(shared)
        }
        val syncWave = duration?.let { voiceInk(bubble, voice, it, styler) }
        val alignVoice = duration?.takeIf { bubble in voice }?.let { label ->
            // The duration is a sibling of the waveform control. Keep their native separation
            // as the shared clearance moves the compound drawable in from its anchored edge.
            val originalX = label.translationX
            fun waveformPadding() = if (binding.self) bubble.paddingRight else bubble.paddingLeft
            val originalPadding = waveformPadding()
            styler.restoreWechatBubbleGeometry(label) { it.translationX = originalX }
            val direction = if (binding.self) -1 else 1
            val align: () -> Unit = { label.translationX = originalX + direction * (waveformPadding() - originalPadding) }
            align
        }
        fun includeNativePadding(skin: KmeerBubbleDrawable) {
            if (shared != null) skin.includeHostPadding(padding)
        }
        (drawable as? KmeerBubbleDrawable)?.let { skin ->
            includeNativePadding(skin)
            if (skin.paintsOutsideView) styler.allowKmeerOverflow(bubble, row)
        }
        val surface = theme.model.surface("chat").background?.forState(VisualState.NORMAL)
        val base = (surface as? Background.Color)?.color?.argb ?: theme.model.color("surface")?.argb
            ?: if (theme.dark) Color.BLACK else Color.WHITE
        val opaqueBase = ColorUtils.setAlphaComponent(base, 255)
        val patch = spec.imageFor(VisualState.NORMAL) != null || fill is Background.Image
        val sample = if (patch) {
            if (sampledTheme?.get() !== theme) {
                sampledTheme = WeakReference(theme)
                patchSamples.fill(null)
            }
            val side = if (binding.self) 1 else 0
            patchSamples[side] ?: (sample(drawable) ?: opaqueBase).also { patchSamples[side] = it }
        } else when (fill) {
            is Background.Color -> fill.color.argb
            is Background.MaterialFill -> fill.material.tint[VisualState.NORMAL]?.argb ?: 0
            is Background.Gradient -> fill.stops.minByOrNull { kotlin.math.abs(it.position - 0.5f) }?.color?.normal?.argb
            else -> sample(drawable)
        }
        val background = sample?.let { ColorUtils.compositeColors(it, opaqueBase) } ?: opaqueBase
        val align = quote?.let { alignQuote(row, bubble, it, binding.self, styler) }
        binding.installed = bubble.background
        if (bubble.background?.isStateful == true) bindPress(row, bubble, labels.firstOrNull(), binding, styler)
        val targets = bubbles.applyTo ?: setOf("text", "reply", "link")
        val guard = labels.mapIndexedNotNull { index, label ->
            val target = if (index == 0 || label.id == 0x7f0a65da) "text" else "reply"
            if (target in targets || label === duration) {
                recolor(label, background, spec.textColor, styler, bubble.takeIf { label === duration })
            } else null
        } + listOfNotNull(syncWave)
        syncWave?.invoke()
        if (margin != null || guard.isNotEmpty() || align != null) {
            protectPaintedText(row, bubble, drawable, labels + voice, guard, align, alignVoice, styler)
        }
        if ("link" in targets) labels.firstOrNull()?.let { links(it, spec.linkColor, styler) }
    }

    private fun voiceInk(
        bubble: View, waveforms: List<TextView>, duration: TextView, styler: BubbleStyler,
    ): () -> Unit {
        for (wave in waveforms) {
            val originalTint = wave.compoundDrawableTintList
            val backgroundTint = wave.backgroundTintList
            styler.rememberTextColor(wave) {
                (it as TextView).compoundDrawableTintList = originalTint
                it.backgroundTintList = backgroundTint
            }
            if (wave === bubble) wave.backgroundTintList = null
            else if (wave.background?.isNativePatch() == true) styler.releaseSharedBubbleFill(wave)
        }
        return {
            val colors = duration.textColors
            waveforms.forEach { if (it.compoundDrawableTintList != colors) it.compoundDrawableTintList = colors }
        }
    }

    private fun alignQuote(row: View, bubble: View, quote: View, self: Boolean, styler: BubbleStyler): () -> Unit {
        val original = quote.translationX
        val patchPosition = IntArray(2)
        val quotePosition = IntArray(2)
        val parentPosition = IntArray(2)
        styler.restoreWechatBubbleGeometry(quote) { it.translationX = original }
        return {
            if (bubble.isLaidOut && quote.isLaidOut && quote.isShownWithin(row)) {
                (bubble.background as? KmeerBubbleDrawable)?.let { skin ->
                    if (skin.bounds.width() != bubble.width || skin.bounds.height() != bubble.height) {
                        skin.setBounds(0, 0, bubble.width, bubble.height)
                    }
                    skin.paintedHorizontalEdges()?.let { edge ->
                        bubble.getLocationInWindow(patchPosition)
                        quote.getLocationInWindow(quotePosition)
                        val target = patchPosition[0] + if (self) edge.last - quote.width else edge.first
                        // A split reply may sit inside the original shared bubble. Keep its
                        // native content column even if the themed patch overhangs that column.
                        val parent = quote.parent as? View
                        val left = if (parent != null && bubble.isShownWithin(parent) && parent !== row) {
                            parent.getLocationInWindow(parentPosition)
                            val start = parentPosition[0] - parent.scrollX + parent.paddingLeft
                            val end = parentPosition[0] - parent.scrollX + parent.width - parent.paddingRight - quote.width
                            target.coerceIn(start, maxOf(start, end))
                        } else target
                        if (left != quotePosition[0]) quote.translationX += left - quotePosition[0]
                    }
                }
            }
        }
    }

    private fun protectPaintedText(
        row: View, bubble: View, drawable: Drawable, labels: List<View>, apply: List<() -> Unit>,
        align: (() -> Unit)?, alignVoice: (() -> Unit)?, styler: BubbleStyler,
    ) {
        val observer = row.viewTreeObserver
        val location = IntArray(2)
        var previous: Rect? = null
        var previousState = 0
        var previousBackdrop = styler.bubbleBackdropStamp()
        var inkLayoutChanged = true
        val inkLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> inkLayoutChanged = true }
        labels.forEach { it.addOnLayoutChangeListener(inkLayout) }
        val listener = ViewTreeObserver.OnPreDrawListener {
            if (bubble.background === drawable && bubble.isLaidOut && bubble.isShownWithin(row)) {
                alignVoice?.invoke()
                bubble.getLocationInWindow(location)
                val bounds = Rect(location[0], location[1], location[0] + bubble.width, location[1] + bubble.height)
                val state = drawable.state.contentHashCode()
                val backdrop = styler.bubbleBackdropStamp()
                val geometryChanged = inkLayoutChanged || bounds.width() != previous?.width() ||
                    bounds.height() != previous?.height() || state != previousState
                if (styler.avoidKmeerSticker(bubble, labels, remeasureInk = geometryChanged)) return@OnPreDrawListener false
                align?.invoke()
                if (geometryChanged || bounds != previous || backdrop != previousBackdrop) {
                    inkLayoutChanged = false
                    previous = bounds
                    previousState = state
                    previousBackdrop = backdrop
                    apply.forEach { it() }
                }
            }
            true
        }
        observer.addOnPreDrawListener(listener)
        styler.restoreWechatBubbleGeometry(bubble) {
            (if (observer.isAlive) observer else row.viewTreeObserver).removeOnPreDrawListener(listener)
            labels.forEach { it.removeOnLayoutChangeListener(inkLayout) }
        }
    }

    private fun bindPress(row: View, bubble: View, text: View?, binding: Binding, styler: BubbleStyler) {
        val chain = generateSequence(text ?: bubble) { if (it === row) null else it.parent as? View }.toList()
        val source = chain.firstOrNull(View::isLongClickable) ?: chain.firstOrNull(View::isClickable) ?: row
        if (source === bubble) return
        val press = PressState(bubble)
        val sourceRef = WeakReference(source)
        pressTargets[source] = press
        val cleanup = AutoCloseable {
            sourceRef.get()?.let { if (pressTargets[it] === press) pressTargets.remove(it) }
            press.restore()
        }
        binding.press = cleanup
        styler.onRestore(bubble) {
            if (binding.press === cleanup) {
                binding.press = null
                cleanup.close()
            }
        }
        updatePressed(source)
    }

    fun updatePressed(source: View) {
        pressTargets[source]?.sync(source.isPressed)
    }

    fun bindingToken(row: View): Any? = bindings[row]

    fun verifyAfterLayout(row: View, token: Any, styler: BubbleStyler, theme: ThemeView, margin: KmeerLab.BubbleMargin? = null) {
        val binding = bindings[row]?.takeIf { it === token } ?: return
        val bubble = binding.bubble?.get()
        val installed = binding.installed
        if (installed == null) {
            if (!binding.attempted || bubble == null) apply(row, styler, theme, margin)
        } else if (bubble != null && bubble.background !== installed) {
            diagnose("host replaced themed bubble before draw")
            styler.restoreHostBackground(bubble, bubble.background)
            apply(row, styler, theme, margin)
        }
    }

    fun restore(row: View, styler: BubbleStyler?) {
        val binding = bindings.remove(row) ?: return
        binding.detach?.let(row::removeOnAttachStateChangeListener)
        (binding.owner?.get() ?: styler)?.restore(binding.bubble?.get(), binding.sharedBackground?.get(),
            binding.quote?.get(), *(binding.text.mapNotNull(WeakReference<View>::get) +
                binding.voiceWave.mapNotNull(WeakReference<TextView>::get)).toTypedArray())
        binding.press?.close()
        binding.press = null
    }

    private fun recolor(
        view: View, background: Int, preferred: StateValue<ThemeColor>?, styler: BubbleStyler, siblingSkin: View? = null,
    ): (() -> Unit)? {
        val native = when (view) {
            is TextView -> view.currentTextColor
            else -> runCatching { view.javaClass.getMethod("getCurrentTextColor").invoke(view) as? Int }.getOrNull()
        } ?: run { diagnose("native message text color unavailable"); return null }
        val original = if (view is TextView) view.textColors else colorStateList(view, "getTextColors")
        val before = original ?: ColorStateList.valueOf(native)
        val requested = preferred ?: StateValue(ThemeColor(before.defaultColor))
        val preferredNormal = requested.normal?.argb ?: before.defaultColor
        val initial = WechatBubbleContrast.replacement(preferredNormal, background) ?: preferredNormal
        val listSetter = if (view is TextView || original == null) null else runCatching {
            view.javaClass.getMethod("setTextColor", ColorStateList::class.java)
        }.getOrNull()
        val intSetter = if (view is TextView || listSetter != null) null else runCatching {
            view.javaClass.getMethod("setTextColor", Int::class.javaPrimitiveType)
        }.getOrNull()
        if (view !is TextView && listSetter == null && intSetter == null) {
            diagnose("native message text setter unavailable")
            return null
        }
        var applied = before
        fun set(host: View, colors: ColorStateList) {
            if (colors == applied) return
            applied = colors
            when {
                host is TextView -> host.setTextColor(colors)
                listSetter != null -> listSetter.invoke(host, colors)
                intSetter != null -> if (colors === before || !colors.isStateful) {
                    textStates.remove(host)
                    intSetter.invoke(host, colors.defaultColor)
                } else {
                    textStates[host] = TextState(colors, intSetter, native)
                    updateTextState(host)
                }
            }
        }
        styler.rememberTextColor(view) { host -> set(host, before) }
        requested.copy(normal = ThemeColor(initial)).colorList(before)?.let { set(view, it) }
        return {
            val ink = runCatching { styler.paintedBubbleColors(view, requested, before, siblingSkin) }.getOrNull()
            ink?.let { set(view, it.colors) }
        }
    }

    fun updateTextState(view: View) {
        val state = textStates[view] ?: return
        val next = state.colors.getColorForState(view.drawableState, state.colors.defaultColor)
        if (next != state.current) {
            state.current = next
            state.setter.invoke(view, next)
        }
    }

    private fun links(view: View, color: StateValue<ThemeColor>?, styler: BubbleStyler) {
        if (color == null) return
        if (view is TextView) {
            styler.hostLink(view, color)
            return
        }
        val original = colorStateList(view, "getLinkTextColors") ?: return
        val next = color.colorList(original) ?: return
        val setter = runCatching { view.javaClass.getMethod("setLinkTextColor", ColorStateList::class.java) }.getOrNull() ?: return
        styler.rememberLinkColor(view) { setter.invoke(it, original) }
        setter.invoke(view, next)
    }

    private fun colorStateList(view: View, getter: String): ColorStateList? =
        runCatching { view.javaClass.getMethod(getter).invoke(view) as? ColorStateList }.getOrNull()

    private fun Drawable.isNativePatch(): Boolean = when (this) {
        is NinePatchDrawable -> true
        is LayerDrawable -> (0 until numberOfLayers).any { getDrawable(it).isNativePatch() }
        is DrawableContainer -> current.takeUnless { it === this }?.isNativePatch() == true
        is DrawableWrapper -> drawable?.isNativePatch() == true
        else -> false
    }

    private companion object {
        // 3220 xe/vv place the duration beside the idle and animated waveform TextViews.
        const val VOICE_BUBBLE = 0x7f0a10d2
        const val VOICE_DURATION = 0x7f0a0f7e
        val VOICE_SKINS = setOf(VOICE_BUBBLE, 0x7f0a10cc)
        // 3220 quote text, reply labels and file metadata within the message container.
        val QUOTE_LABELS = setOf(0x7f0a12c4, 0x7f0a12c3)
        val MESSAGE_DETAILS = QUOTE_LABELS + 0x7f0a65da
    }

    /** Sample a clone so reading NinePatch or stateful fills leaves the live drawable untouched. */
    private fun sample(drawable: Drawable): Int? {
        if (drawable is ColorDrawable) return drawable.color
        val state = drawable.constantState
        state?.let { samples[it] }?.let { return it }
        val sample = state?.newDrawable()?.mutate() ?: drawable
        val bounds = Rect(sample.bounds)
        val bitmap = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
        try {
            sample.setBounds(0, 0, bitmap.width, bitmap.height)
            sample.draw(Canvas(bitmap))
            return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2).also { if (state != null) samples[state] = it }
        } finally {
            sample.bounds = bounds
            bitmap.recycle()
        }
    }
}

internal class BubbleDiagnostics(
    private val verbose: () -> Boolean,
    private val log: (String) -> Unit,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {
    private val last = mutableMapOf<String, Long>()

    fun report(stage: String) {
        if (!verbose()) return
        val now = clock()
        if (last[stage]?.let { now - it < 10_000 } == true) return
        last[stage] = now
        log("Kmeext WeChat chat.bind: $stage")
    }
}
