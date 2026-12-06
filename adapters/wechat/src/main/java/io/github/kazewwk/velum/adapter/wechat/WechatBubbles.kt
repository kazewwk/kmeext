package io.github.kazewwk.velum.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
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

internal class WechatBubbles(found: FinderResults) {
    private val message = found.field("chat.message")?.apply { isAccessible = true }
    private val wrapper = found.field("chat.message.wrapper")?.apply { isAccessible = true }
    private val direction = found.field("chat.direction")?.apply { isAccessible = true }
    private val renderedText = found.method("chat.renderedText")?.apply { isAccessible = true }

    private data class Binding(val bubble: WeakReference<View>?, val text: List<WeakReference<View>>, val self: Boolean)
    private val bindings = WeakHashMap<View, Binding>()
    private val samples = WeakHashMap<Drawable.ConstantState, Int>()

    fun bind(row: View, item: Any?): Boolean? {
        val envelope = if (item != null && wrapper?.declaringClass?.isInstance(item) == true) wrapper.get(item) else item
        val msg = if (envelope != null && message?.declaringClass?.isInstance(envelope) == true) message.get(envelope) else envelope
        val send = if (msg != null && direction?.declaringClass?.isInstance(msg) == true) direction.getInt(msg) else null
        val self = when (send) {
            0 -> false
            1 -> true
            else -> return null
        }
        val labels = row.tree().filter { it.isHostType(NEAT_TEXT) && it.isShownWithin(row) }.take(2).toList()
        val primary = labels.firstOrNull() ?: return null
        val holder = row.tag
        val container = runCatching { holder?.javaClass?.getMethod("getMainContainerView")?.invoke(holder) }.getOrNull() as? View
        val bubble = container?.takeIf { it !== row && primary.isShownWithin(it) && it.background != null }
            ?: generateSequence(primary) { it.parent as? View }
                .takeWhile { it !== row }.firstOrNull { it.background != null }
        bindings[row] = Binding(bubble?.let(::WeakReference), labels.map(::WeakReference), self)
        return self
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
        val binding = bindings[row] ?: return
        val bubble = binding.bubble?.get() ?: return
        val labels = binding.text.mapNotNull(WeakReference<View>::get)
        styler.restore(bubble, *labels.toTypedArray())

        val bubbles = theme.model.components.bubble ?: return
        val spec = (if (binding.self) bubbles.self else bubbles.peer) ?: return
        val original = bubble.background
        styler.apply(bubble, binding.self)
        val drawable = bubble.background?.takeUnless { it === original } ?: return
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
        val background = sample?.let { ColorUtils.compositeColors(it, opaqueBase) } ?: return
        val targets = bubbles.applyTo ?: setOf("text", "reply", "link")
        labels.forEachIndexed { index, label ->
            if ((if (index == 0) "text" else "reply") in targets) {
                recolor(label, background, spec.textColor?.normal?.argb, styler)
            }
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
        val read = type.getMethod("getCurrentTextColor")
        val write = type.getMethod("setTextColor", Int::class.javaPrimitiveType)
        val original = read.invoke(view) as Int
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
