package io.github.kazewwk.velum.engine

import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.velum.render.BackgroundLayerView
import io.github.kazewwk.velum.render.BackgroundSpec
import io.github.kazewwk.velum.render.BubbleDrawableFactory
import io.github.kazewwk.velum.render.BubbleFill
import io.github.kazewwk.velum.render.BubbleSpec
import io.github.kazewwk.velum.render.CornerRadii
import io.github.kazewwk.velum.render.GlassDrawable
import io.github.kazewwk.velum.render.GlassTier
import io.github.kazewwk.velum.render.InsetCardDrawable
import io.github.kazewwk.velum.render.RenderAssets
import io.github.kazewwk.velum.render.RenderBudget
import io.github.kazewwk.velum.render.StateDrawableFactory
import io.github.kazewwk.velum.render.VisualStates
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.Insets
import io.github.kazewwk.velum.theme.model.StateValue
import io.github.kazewwk.velum.theme.model.ThemeColor
import io.github.kazewwk.velum.theme.model.VisualState
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal fun StateValue<ThemeColor>.colorList(fallback: Int? = null): ColorStateList? {
    val base = normal?.argb ?: fallback ?: return null
    return StateDrawableFactory.colors(VisualStates(base, pressed?.argb, selected?.argb, disabled?.argb))
}

/** Records only properties that a styler owns. A new binding first restores the previous binding. */
internal class VisualStyles(
    val assets: RenderAssets,
    val mapper: SpecMapper,
    private val wallpaper: () -> BackgroundLayerView?,
    private val failed: (Throwable) -> Unit,
) {
    private val changes = WeakHashMap<View, MutableMap<String, (View) -> Unit>>()
    private val glasses = linkedMapOf<GlassDrawable, GlassTier>()
    private val bubbles = mutableListOf<BubbleDrawableFactory.Result>()
    private val factory = BubbleDrawableFactory(assets)
    var budget: RenderBudget? = null
        set(value) {
            field = value
            if (value != null) {
                glasses.forEach { (drawable, maximum) -> drawable.applyBudget(value.copy(glassTier = minOf(value.glassTier, maximum))) }
                bubbles.forEach { it.applyBudget(value) }
            }
        }

    fun remember(view: View, key: String, restore: (View) -> Unit) {
        changes.getOrPut(view, ::linkedMapOf).putIfAbsent(key, restore)
    }

    fun restore(view: View) {
        changes.remove(view)?.values?.toList()?.asReversed()?.forEach { it(view) }
    }

    fun restoreAll() = changes.keys.toList().forEach(::restore)

    fun text(view: TextView?, color: StateValue<ThemeColor>?) {
        if (view == null || color == null) return
        val original = view.textColors
        val next = color.colorList(original.defaultColor) ?: return
        remember(view, "textColor") { (it as TextView).setTextColor(original) }
        view.setTextColor(next)
    }

    fun link(view: TextView?, color: StateValue<ThemeColor>?) {
        if (view == null || color == null) return
        val original = view.linkTextColors
        val next = color.colorList(original?.defaultColor) ?: return
        remember(view, "linkColor") { (it as TextView).setLinkTextColor(original) }
        view.setLinkTextColor(next)
    }

    fun hint(view: TextView?, color: StateValue<ThemeColor>?, text: CharSequence? = null) {
        if (view == null) return
        if (color != null) {
            val original = view.hintTextColors
            color.colorList(original?.defaultColor)?.let { next ->
                remember(view, "hintColor") { (it as TextView).setHintTextColor(original) }
                view.setHintTextColor(next)
            }
        }
        if (text != null) {
            val original = view.hint
            remember(view, "hint") { (it as TextView).hint = original }
            view.hint = text
        }
    }

    fun tint(view: View, colors: ColorStateList) {
        when (view) {
            is ImageView -> {
                val original = view.imageTintList
                remember(view, "tint") { (it as ImageView).imageTintList = original }
                view.imageTintList = colors
            }
            is TextView -> {
                val original = view.compoundDrawableTintList
                remember(view, "tint") { (it as TextView).compoundDrawableTintList = original }
                view.compoundDrawableTintList = colors
            }
            else -> {
                val original = view.backgroundTintList
                remember(view, "tint") { it.backgroundTintList = original }
                view.backgroundTintList = colors
            }
        }
    }

    fun background(view: View?, value: Background?, radius: Float = 0f, insets: Insets? = null, includeHost: Boolean = false) {
        if (view == null || value == null) return
        val effective = value.forState(VisualState.NORMAL)
        val currentBudget = budget
        if (effective is Background.MaterialFill && value !is Background.Stateful && currentBudget != null) {
            val caps = mapper.material(effective.material, currentBudget.copy(glassTier = GlassTier.L3))
            val glass = mapper.material(effective.material, currentBudget)
            val drawable = GlassDrawable(view, wallpaper(), caps.spec, glass.tier, CornerRadii(radius),
                insets?.let(mapper::insets) ?: io.github.kazewwk.velum.render.Insets(), includeHost, failed)
            installGlass(view, drawable, currentBudget.copy(glassTier = glass.tier), caps.tier)
            return
        }
        val drawable = drawable(view, value, radius) ?: return
        val density = view.resources.displayMetrics.density
        val inset = insets?.let { Rect((it.left * density).roundToInt(), (it.top * density).roundToInt(),
            (it.right * density).roundToInt(), (it.bottom * density).roundToInt()) }
        setDrawable(view, inset?.let { InsetCardDrawable(drawable, it) } ?: drawable)
    }

    fun drawable(view: View, value: Background, radius: Float = 0f): Drawable? {
        fun create(state: VisualState): Drawable? = when (val spec = mapper.background(value, state).spec) {
            is BackgroundSpec.Color -> GradientDrawable().apply {
                setColor(spec.color)
                cornerRadius = radius * view.resources.displayMetrics.density
            }
            is BackgroundSpec.Gradient -> factory.create(view, BubbleSpec(BubbleFill.Gradient(spec), radius))?.drawable
            is BackgroundSpec.Image -> {
                val path = assets.path(spec.asset)
                if (path?.endsWith(".9.png", true) == true) {
                    factory.create(view, BubbleSpec(BubbleFill.Patch(spec.asset), radius))?.drawable
                } else assets.bitmap(spec.asset)?.let { BitmapDrawable(view.resources, it) }
            }
            BackgroundSpec.None -> if (value.forState(state) == Background.None) GradientDrawable().apply { setColor(0) } else null
            is BackgroundSpec.Video -> spec.poster?.let { assets.bitmap(it) }?.let { BitmapDrawable(view.resources, it) }
            is BackgroundSpec.Animated -> assets.bitmap(spec.asset)?.let { BitmapDrawable(view.resources, it) }
            is BackgroundSpec.Slideshow -> spec.items.firstOrNull()?.let { assets.bitmap(it) }?.let { BitmapDrawable(view.resources, it) }
            is BackgroundSpec.Layers -> {
                val layers = (value.forState(state) as? Background.Layers)?.layers.orEmpty()
                android.graphics.drawable.LayerDrawable(layers.mapNotNull { drawable(view, it, radius) }.toTypedArray())
            }
        }
        val normal = create(VisualState.NORMAL) ?: return null
        if (value !is Background.Stateful) return normal
        return StateDrawableFactory.drawables(VisualStates(normal, create(VisualState.PRESSED), create(VisualState.SELECTED),
            create(VisualState.DISABLED)))
    }

    fun setDrawable(view: View, drawable: Drawable, cleanup: ((View) -> Unit)? = null) {
        val original = view.background
        remember(view, "background") {
            cleanup?.invoke(it)
            TransparencyController.setVisualBackground(it, original)
        }
        TransparencyController.setVisualBackground(view, drawable)
    }

    fun bubble(view: View, spec: BubbleSpec) {
        val current = budget ?: return
        val result = factory.create(view, spec, wallpaper(), current.glassTier) ?: return
        bubbles += result
        result.applyBudget(current)
        val physicalPadding = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        val relativePadding = if (view.isPaddingRelative) view.paddingStart to view.paddingEnd else null
        setDrawable(view, result.drawable) { bubbles.remove(result); result.close() }
        with(result.padding) {
            if (spec.paddingDp != null || left != 0 || top != 0 || right != 0 || bottom != 0) {
                if (physicalPadding != this) {
                    remember(view, "padding") { host ->
                        if (relativePadding != null) host.setPaddingRelative(
                            relativePadding.first, physicalPadding.top, relativePadding.second, physicalPadding.bottom,
                        ) else host.setPadding(physicalPadding.left, physicalPadding.top, physicalPadding.right, physicalPadding.bottom)
                    }
                    view.setPadding(left, top, right, bottom)
                }
            }
        }
    }

    private fun installGlass(view: View, glass: GlassDrawable, value: RenderBudget, maxTier: GlassTier) {
        glasses[glass] = maxTier
        glass.applyBudget(value)
        val original = view.background
        val sizing = View.OnLayoutChangeListener { changed, _, _, _, _, _, _, _, _ ->
            glass.setBounds(0, 0, changed.width, changed.height)
        }
        fun detach(target: View) {
            target.overlay.remove(glass)
            target.removeOnLayoutChangeListener(sizing)
        }
        remember(view, "background") {
            detach(it)
            glasses.remove(glass)
            glass.close()
            TransparencyController.setVisualBackground(it, original)
        }
        if (value.glassTier == GlassTier.L0) {
            TransparencyController.setVisualBackground(view, glass)
            return
        }
        glass.setBounds(0, 0, view.width, view.height)
        view.addOnLayoutChangeListener(sizing)
        view.overlay.add(glass)
        fun install() {
            detach(view)
            TransparencyController.setVisualBackground(view, glass)
        }
        glass.startHandshake(::install) {
            glasses[glass] = GlassTier.L0
            glass.applyBudget(value.copy(glassTier = GlassTier.L0))
        }
    }
}
