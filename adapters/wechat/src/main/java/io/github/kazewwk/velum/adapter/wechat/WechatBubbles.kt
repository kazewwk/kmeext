package io.github.kazewwk.velum.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.kazewwk.velum.engine.BubbleStyler
import io.github.kazewwk.velum.engine.FinderResults
import io.github.kazewwk.velum.theme.ThemeView
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.VisualState
import java.lang.ref.WeakReference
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

    private class Binding(val self: Boolean) {
        var bubble: WeakReference<View>? = null
        var text = emptyList<WeakReference<View>>()
        var installed: Drawable? = null
        var attempted = false
    }

    private val bindings = WeakHashMap<View, Binding>()
    private val samples = WeakHashMap<Drawable.ConstantState, Int>()

    fun bind(row: View, item: Any?): Boolean? {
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
        bindings[row] = binding
        locate(row, binding)
        return self
    }

    private fun locate(row: View, binding: Binding): View? {
        // On 3220 the text holders return their MMNeat7extView itself. The base holder returns clickArea.
        val holder = row.tag
        val container = runCatching { holder?.javaClass?.getMethod("getMainContainerView")?.invoke(holder) }
            .getOrNull() as? View
        val labels = row.tree().filter { it.isHostType(NEAT_TEXT) && it.isShownWithin(row) }.toList()
        val primary = labels.firstOrNull { container != null && it.isShownWithin(container) } ?: labels.firstOrNull()
        if (primary == null) {
            diagnose("no visible MMNeat7extView in bound row")
            return null
        }
        val bubble = container?.takeIf { it.isShownWithin(row) && primary.isShownWithin(it) && it.background != null }
            ?: generateSequence(primary) { it.parent as? View }
                .takeWhile { it !== row }.firstOrNull { it.background != null }
        binding.text = (listOf(primary) + labels.filter { it !== primary }.take(1)).map(::WeakReference)
        binding.bubble = bubble?.let(::WeakReference)
        if (bubble == null) diagnose("no background on message view or bubble container")
        return bubble
    }

    fun messageText(row: View): CharSequence? {
        val view = bindings[row]?.text?.firstOrNull()?.get() ?: return null
        return (view as? TextView)?.text
            ?: renderedText?.takeIf { it.declaringClass.isInstance(view) }?.invoke(view) as? CharSequence
    }

    fun restyle(root: View, styler: BubbleStyler, theme: ThemeView) {
        for (row in bindings.keys.toList()) if (row.isShownWithin(root)) apply(row, styler, theme)
    }

    fun apply(row: View, styler: BubbleStyler, theme: ThemeView) {
        val binding = bindings[row] ?: return diagnose("row has no message binding")
        val bubble = binding.bubble?.get()?.takeIf { it.isShownWithin(row) } ?: locate(row, binding) ?: return
        val labels = binding.text.mapNotNull(WeakReference<View>::get)
        binding.attempted = true
        styler.restore(bubble, *labels.toTypedArray())

        val bubbles = theme.model.components.bubble ?: return diagnose("snapshot has no bubble component")
        val spec = (if (binding.self) bubbles.self else bubbles.peer) ?: return diagnose("snapshot has no bubble for direction")
        val original = bubble.background
        styler.apply(bubble, binding.self)
        val drawable = bubble.background?.takeUnless { it === original }
        binding.installed = drawable
        if (drawable == null) {
            if (spec.imageFor(VisualState.NORMAL) != null || spec.background is Background.Image) {
                diagnose("NinePatch drawable unavailable")
            } else if (spec.background !is Background.MaterialFill) diagnose("bubble drawable unavailable")
            return
        }
        val surface = theme.model.surface("chat").background?.forState(VisualState.NORMAL)
        val base = (surface as? Background.Color)?.color?.argb ?: theme.model.color("surface")?.argb
            ?: if (theme.dark) Color.BLACK else Color.WHITE
        val opaqueBase = ColorUtils.setAlphaComponent(base, 255)
        val fill = spec.background?.forState(VisualState.NORMAL)
        val sample = if (spec.imageFor(VisualState.NORMAL) != null) sample(drawable) else when (fill) {
            is Background.Color -> fill.color.argb
            is Background.MaterialFill -> fill.material.tint[VisualState.NORMAL]?.argb ?: 0
            is Background.Gradient -> fill.stops.minByOrNull { kotlin.math.abs(it.position - 0.5f) }?.color?.normal?.argb
            else -> sample(drawable)
        }
        val background = sample?.let { ColorUtils.compositeColors(it, opaqueBase) } ?: opaqueBase
        val targets = bubbles.applyTo ?: setOf("text", "reply", "link")
        labels.forEachIndexed { index, label ->
            if ((if (index == 0) "text" else "reply") in targets) {
                recolor(label, background, spec.textColor?.normal?.argb, styler)
            }
        }
    }

    fun bindingToken(row: View): Any? = bindings[row]

    fun verifyAfterLayout(row: View, token: Any, styler: BubbleStyler, theme: ThemeView) {
        val binding = bindings[row]?.takeIf { it === token } ?: return
        val bubble = binding.bubble?.get()
        val installed = binding.installed
        if (installed == null) {
            if (!binding.attempted || bubble == null) apply(row, styler, theme)
        } else if (bubble != null && bubble.background !== installed) {
            diagnose("host replaced themed bubble before draw")
            styler.restoreHostBackground(bubble, bubble.background)
            apply(row, styler, theme)
        }
    }

    fun restore(row: View, styler: BubbleStyler?) {
        val binding = bindings.remove(row) ?: return
        styler?.restore(binding.bubble?.get(), *binding.text.mapNotNull(WeakReference<View>::get).toTypedArray())
    }

    private fun recolor(view: View, background: Int, preferred: Int?, styler: BubbleStyler) {
        if (view is TextView) {
            val original = view.textColors
            val color = WechatBubbleContrast.replacement(view.currentTextColor, background, preferred) ?: return
            styler.rememberTextColor(view) { (it as TextView).setTextColor(original) }
            view.setTextColor(color)
            return
        }
        val type = view.javaClass
        val read = runCatching { type.getMethod("getCurrentTextColor") }.getOrNull() ?: return
        val write = runCatching { type.getMethod("setTextColor", Int::class.javaPrimitiveType) }.getOrNull() ?: return
        val original = runCatching { read.invoke(view) as? Int }.getOrNull() ?: return
        val color = WechatBubbleContrast.replacement(original, background, preferred) ?: return
        styler.rememberTextColor(view) { write.invoke(it, original) }
        write.invoke(view, color)
    }

    /** Sample a clone so reading NinePatch or stateful fills leaves the live drawable untouched. */
    private fun sample(drawable: Drawable): Int? {
        if (drawable is ColorDrawable) return drawable.color
        val state = drawable.constantState ?: return null
        samples[state]?.let { return it }
        val copy = state.newDrawable().mutate()
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        try {
            copy.bounds = Rect(0, 0, 24, 24)
            copy.draw(Canvas(bitmap))
            return bitmap.getPixel(12, 12).also { samples[state] = it }
        } finally {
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
        log("Velum WeChat chat.bind: $stage")
    }
}
