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

fun StateValue<ThemeColor>.colorList(fallback: ColorStateList? = null): ColorStateList? {
    val base = normal?.argb ?: fallback?.defaultColor ?: return null
    return StateDrawableFactory.textColors(
        VisualStates(normal?.argb, pressed?.argb, selected?.argb, disabled?.argb,
            focused?.argb, windowFocused?.argb, enabledFocused?.argb),
        fallback ?: ColorStateList.valueOf(base),
    )
}

/** Reports a replacement background that is currently installed on this exact view. */
object InstalledVisualBackground {
    private const val TAG = 0x76656c02

    fun isInstalled(view: View): Boolean = view.getTag(TAG)?.let { it === view.background } == true

    internal fun mark(view: View, drawable: Drawable) = view.setTag(TAG, drawable)

    internal fun clear(view: View, drawable: Drawable) {
        if (view.getTag(TAG) === drawable) view.setTag(TAG, null)
    }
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
        val next = color.colorList(original) ?: return
        remember(view, "textColor") { (it as TextView).setTextColor(original) }
        view.setTextColor(next)
    }

    fun link(view: TextView?, color: StateValue<ThemeColor>?) {
        if (view == null || color == null) return
        val original = view.linkTextColors
        val next = color.colorList(original) ?: return
        remember(view, "linkColor") { (it as TextView).setLinkTextColor(original) }
        view.setLinkTextColor(next)
    }

    fun hint(view: TextView?, color: StateValue<ThemeColor>?, text: CharSequence? = null) {
        if (view == null) return
        if (color != null) {
            val original = view.hintTextColors
            color.colorList(original)?.let { next ->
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
        setDrawable(view, inset?.let { InsetCardDrawable(drawable, it) } ?: drawable,
            replacesNative = effective != Background.None)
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

    private fun restoreBackground(view: View) {
        changes[view]?.remove("background")?.invoke(view)
    }

    private fun trackBackground(view: View, drawable: Drawable, cleanup: ((View) -> Unit)?) {
        restoreBackground(view)
        val original = view.background
        remember(view, "background") {
            cleanup?.invoke(it)
            InstalledVisualBackground.clear(it, drawable)
            if (it.background === drawable) TransparencyController.setVisualBackground(it, original)
        }
    }

    private fun applyBackground(view: View, drawable: Drawable, replacesNative: Boolean = true) {
        TransparencyController.setVisualBackground(view, drawable)
        if (replacesNative && view.background === drawable) InstalledVisualBackground.mark(view, drawable)
    }

    fun setDrawable(view: View, drawable: Drawable, replacesNative: Boolean = true, cleanup: ((View) -> Unit)? = null) {
        trackBackground(view, drawable, cleanup)
        applyBackground(view, drawable, replacesNative)
    }

    fun bubble(view: View, spec: BubbleSpec, preserveHostPadding: Boolean = false) {
        val current = budget ?: return
        val result = factory.create(view, spec, wallpaper(), current.glassTier) ?: return
        bubbles += result
        result.applyBudget(current)
        val physicalPadding = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        val relativePadding = if (view.isPaddingRelative) view.paddingStart to view.paddingEnd else null
        setDrawable(view, result.drawable) { bubbles.remove(result); result.close() }
        if (preserveHostPadding) return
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
        val sizing = View.OnLayoutChangeListener { changed, _, _, _, _, _, _, _, _ ->
            glass.setBounds(0, 0, changed.width, changed.height)
        }
        fun detach(target: View) {
            target.overlay.remove(glass)
            target.removeOnLayoutChangeListener(sizing)
        }
        trackBackground(view, glass) {
            detach(it)
            glasses.remove(glass)
            glass.close()
        }
        fun install() {
            try {
                detach(view)
                applyBackground(view, glass)
                if (view.background !== glass) restoreBackground(view)
            } catch (error: Exception) {
                restoreBackground(view)
                failed(error)
            }
        }
        try {
            glasses[glass] = maxTier
            glass.applyBudget(value)
            if (value.glassTier == GlassTier.L0) {
                install()
                return
            }
            glass.setBounds(0, 0, view.width, view.height)
            view.addOnLayoutChangeListener(sizing)
            view.overlay.add(glass)
            glass.startHandshake(::install) { restoreBackground(view) }
        } catch (error: Exception) {
            restoreBackground(view)
            failed(error)
        }
    }
}
