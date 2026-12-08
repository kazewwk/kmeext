package io.github.kazewwk.kmeext.engine

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.render.ArtworkDrawable
import io.github.kazewwk.kmeext.render.RenderAssets
import io.github.kazewwk.kmeext.render.StateDrawableFactory
import io.github.kazewwk.kmeext.render.VisualStates
import io.github.kazewwk.kmeext.theme.model.IconKeys
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.util.WeakHashMap
import kotlin.math.roundToInt

enum class CompoundIcon { START, TOP, END, BOTTOM }
data class IconTarget(
    val key: String,
    val view: View,
    val compound: CompoundIcon? = null,
    val background: Boolean = false,
    val fitOriginal: Boolean = false,
)

class IconStyler(private val assets: RenderAssets) {
    private val originals = WeakHashMap<View, MutableMap<CompoundIcon?, (View) -> Unit>>()

    fun apply(target: IconTarget, mapping: Map<String, IconSpec>, preserveArtworkColors: Boolean = false): Boolean {
        val (key, view, slot) = target
        restore(target)
        val spec = mapping[key]?.takeIf { IconKeys.isKnown(key) } ?: return false
        val original = when {
            target.background -> view.background
            view is ImageView && slot == null -> view.drawable
            view is TextView && slot != null -> view.compoundDrawablesRelative[slot.ordinal]
            else -> return false
        }
        if (spec == IconSpec.None) return false
        if (spec is IconSpec.Tint && view is ImageView && !target.background) {
            val tint = view.imageTintList
            val next = spec.color.colorList(tint) ?: return false
            save(view, slot) { (it as ImageView).imageTintList = tint }
            view.imageTintList = next
            return true
        }
        fun variant(state: VisualState): Drawable? = when (val value = spec.forState(state)) {
            is IconSpec.Image -> image(view, value)?.let { image ->
                val fitted = if (target.fitOriginal && original != null) fitOriginal(image, original) else image
                if (preserveArtworkColors) ArtworkDrawable(fitted) else fitted
            }
            is IconSpec.Tint -> copy(original, view)?.apply { value.color[state]?.let { setTint(it.argb) } }
            IconSpec.None, null -> copy(original, view)
            is IconSpec.States -> null
        }
        val normal = variant(VisualState.NORMAL) ?: copy(original, view) ?: return false
        val selected = if (spec is IconSpec.States) StateDrawableFactory.drawables(
            VisualStates(normal, variant(VisualState.PRESSED), variant(VisualState.SELECTED), variant(VisualState.DISABLED)),
        ) else normal
        if (target.background) {
            save(view, slot) { TransparencyController.setVisualBackground(it, original) }
            TransparencyController.setVisualBackground(view, selected)
        } else if (view is ImageView) {
            val tint = view.imageTintList
            save(view, slot) { host ->
                (host as ImageView).setImageDrawable(original)
                host.imageTintList = tint
            }
            view.imageTintList = null
            view.setImageDrawable(selected)
        } else if (view is TextView && slot != null) {
            val previous = original?.bounds?.let { android.graphics.Rect(it) }
            if (previous != null && !previous.isEmpty) selected.bounds = previous
            else selected.setBounds(0, 0, selected.intrinsicWidth.coerceAtLeast(0), selected.intrinsicHeight.coerceAtLeast(0))
            save(view, slot) { setCompound(it as TextView, slot, original) }
            setCompound(view, slot, selected)
        }
        return true
    }

    private fun fitOriginal(image: Drawable, original: Drawable): Drawable {
        if (minOf(image.intrinsicWidth, image.intrinsicHeight, original.intrinsicWidth, original.intrinsicHeight) <= 0) {
            return image
        }
        val scale = minOf(1f, original.intrinsicWidth.toFloat() / image.intrinsicWidth,
            original.intrinsicHeight.toFloat() / image.intrinsicHeight)
        if (scale == 1f) return image
        val width = (image.intrinsicWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (image.intrinsicHeight * scale).roundToInt().coerceAtLeast(1)
        return object : DrawableWrapper(image) {
            override fun getIntrinsicWidth() = width
            override fun getIntrinsicHeight() = height
            override fun getCurrent() = image.current
        }
    }

    /** Resolve a replacement for host widgets that perform their own drawing. */
    fun image(view: View, spec: IconSpec.Image): Drawable? =
        assets.bitmap(AssetResolver.forContext(view.context, assets.source)(spec.src))?.let { BitmapDrawable(view.resources, it) }

    fun isApplied(view: View): Boolean = originals[view]?.containsKey(null) == true

    fun restore(target: IconTarget) {
        val slots = originals[target.view] ?: return
        slots.remove(target.compound)?.invoke(target.view)
        if (slots.isEmpty()) originals.remove(target.view)
    }

    fun restore(view: View) {
        originals.remove(view)?.values?.forEach { it(view) }
    }

    fun restoreAll() = originals.keys.toList().forEach(::restore)

    private fun save(view: View, slot: CompoundIcon?, action: (View) -> Unit) {
        originals.getOrPut(view, ::linkedMapOf)[slot] = action
    }

    private fun copy(drawable: Drawable?, view: View) =
        drawable?.constantState?.newDrawable(view.resources)?.mutate()

    private fun setCompound(view: TextView, slot: CompoundIcon, drawable: Drawable?) {
        val drawables = view.compoundDrawablesRelative
        drawables[slot.ordinal] = drawable
        view.setCompoundDrawablesRelative(drawables[0], drawables[1], drawables[2], drawables[3])
    }
    companion object {
        fun mapping(model: ThemeModel): Map<String, IconSpec> =
            model.components.tabBar?.icons.orEmpty().mapKeys { "tab.${it.key.key}" }.mapValues { (_, value) ->
                IconSpec.States(StateValue(value.normal?.let(IconSpec::Image), value.pressed?.let(IconSpec::Image),
                    value.selected?.let(IconSpec::Image), value.disabled?.let(IconSpec::Image)))
            } + model.icons
    }
}
