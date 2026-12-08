package io.github.kazewwk.kmeext.engine

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.render.BackgroundSpec
import io.github.kazewwk.kmeext.render.BubbleDrawableFactory
import io.github.kazewwk.kmeext.render.BubbleFill
import io.github.kazewwk.kmeext.render.BubbleSpec
import io.github.kazewwk.kmeext.render.CornerRadii
import io.github.kazewwk.kmeext.render.GlassDrawable
import io.github.kazewwk.kmeext.render.GlassTier
import io.github.kazewwk.kmeext.render.InsetCardDrawable
import io.github.kazewwk.kmeext.render.RenderAssets
import io.github.kazewwk.kmeext.render.RenderBudget
import io.github.kazewwk.kmeext.render.StateDrawableFactory
import io.github.kazewwk.kmeext.render.VisualStates
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.lang.ref.WeakReference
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
    var paintedBackdrop: () -> View? = { null }
    private val contrast = TextContrast(wallpaper) { paintedBackdrop() }
    private val textUpdates = WeakHashMap<View, MutableMap<String, (View) -> Unit>>()
    private var pictureListener: AutoCloseable? = null
    private val pendingGlass = WeakHashMap<View, GlassDrawable>()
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
        textUpdates.remove(view)
        changes.remove(view)?.values?.toList()?.asReversed()?.forEach { it(view) }
    }

    fun restoreAll() {
        changes.keys.toList().forEach(::restore)
        pictureListener?.close()
        pictureListener = null
    }

    fun surfaceColor(color: ThemeColor?) {
        contrast.themeSurface = color
    }

    fun paintedColor(view: View, excluding: View? = null): ThemeColor = contrast.paintedColor(view, excluding)

    fun readableColor(view: View, color: Int, original: Int): Int =
        contrast.color(view, color, original, pendingGlass::get)

    fun bubbleColors(view: View, requested: StateValue<ThemeColor>, original: ColorStateList, siblingSkin: View?): PaintedBubbleInk? =
        contrast.bubbleColors(view, requested, original, siblingSkin)

    private var paintedBackdropRevision = 0L

    fun paintedBackdropChanged() {
        paintedBackdropRevision++
        refreshTextContrast()
    }

    fun bubbleBackdropStamp(): Pair<BackgroundLayerView?, Long> {
        val layer = wallpaper()
        return layer to ((layer?.revision ?: 0L) + paintedBackdropRevision)
    }

    fun text(view: TextView?, color: StateValue<ThemeColor>?, tintedBackground: Int? = null) {
        if (view == null || color == null) return
        applyText(view, color, view.textColors, "textColor", tintedBackground) { host, next ->
            if (next != null) (host as TextView).setTextColor(next)
        }
    }

    private fun kmeerTextShadow(view: TextView, ink: ThemeColor?, opacity: Int) {
        if (ink == null) {
            changes[view]?.remove("kmeerShadow")?.invoke(view)
            return
        }
        val radius = view.shadowRadius
        val dx = view.shadowDx
        val dy = view.shadowDy
        val color = view.shadowColor
        remember(view, "kmeerShadow") { (it as TextView).setShadowLayer(radius, dx, dy, color) }
        view.setSoftContrastShadow(ink.argb, opacity)
    }

    private fun shadeTextRow(row: View, label: TextView, area: RectF?, fill: ThemeColor?) {
        if (area == null || fill == null) {
            changes[row]?.remove("kmeerRowShade")?.invoke(row)
            return
        }
        val gradient = (row.background as? KmeerRowShade) ?: KmeerRowShade(row.background).also { layer ->
            remember(row, "kmeerRowShade") {
                if (it.background === layer) TransparencyController.setVisualBackground(it, layer.drawable)
            }
            TransparencyController.setVisualBackground(row, layer)
        }
        gradient.update(row, label, area, fill)
    }

    fun kmeerText(view: TextView, color: StateValue<ThemeColor>, hint: Boolean, onBubble: Boolean = false,
                  minimumRatio: Double? = null, shadowOpacity: Int = SOFT_CONTRAST_SHADOW_OPACITY,
                  fallbackShade: Pair<View, ThemeColor>? = null) {
        val original = if (hint) view.hintTextColors else view.textColors
        applyText(view, color, original, if (hint) "hintColor" else "textColor", textured = true, onBubble = onBubble,
            minimumRatio = minimumRatio, shadowOpacity = shadowOpacity, fallbackShade = fallbackShade) { host, next ->
            val label = host as TextView
            if (hint) label.setHintTextColor(next) else if (next != null) label.setTextColor(next)
        }
    }

    fun customText(
        view: View, color: StateValue<ThemeColor>?, original: ColorStateList,
        setter: (View, ColorStateList) -> Unit, tintedBackground: Int? = null,
        minimumRatio: Double? = null, wallpaperOnly: Boolean = false,
    ) {
        applyText(view, color, original, "textColor", tintedBackground = tintedBackground,
            minimumRatio = minimumRatio, wallpaperOnly = wallpaperOnly) { host, next ->
            if (next != null) setter(host, next)
        }
    }

    fun link(view: TextView?, color: StateValue<ThemeColor>?) {
        if (view == null || color == null) return
        applyText(view, color, view.linkTextColors, "linkColor") { host, next -> (host as TextView).setLinkTextColor(next) }
    }

    fun hint(view: TextView?, color: StateValue<ThemeColor>?, text: CharSequence? = null, minimumRatio: Double? = null) {
        if (view == null) return
        if (text != null) {
            val original = view.hint
            remember(view, "hint") { (it as TextView).hint = original }
            view.hint = text
        }
        applyText(view, color, view.hintTextColors, "hintColor", minimumRatio = minimumRatio) { host, next ->
            (host as TextView).setHintTextColor(next)
        }
    }

    fun readableIconTint(
        view: ImageView, color: StateValue<ThemeColor>, sourceColor: ThemeColor? = null, backdrop: Int? = null,
    ) {
        val originalTint = view.imageTintList.takeIf { sourceColor == null }
        applyText(view, color, originalTint, "iconTint", tintedBackground = backdrop,
            minimumRatio = 3.0, sourceColor = sourceColor) { host, next ->
            (host as ImageView).imageTintList = next
        }
    }

    private fun applyText(
        view: View, color: StateValue<ThemeColor>?, original: ColorStateList?, key: String,
        tintedBackground: Int? = null, minimumRatio: Double? = null, textured: Boolean = false,
        onBubble: Boolean = false, sourceColor: ThemeColor? = null,
        wallpaperOnly: Boolean = false, shadowOpacity: Int = SOFT_CONTRAST_SHADOW_OPACITY,
        fallbackShade: Pair<View, ThemeColor>? = null,
        setter: (View, ColorStateList?) -> Unit,
    ) {
        color ?: return
        val changesForView = changes.getOrPut(view, ::linkedMapOf)
        changesForView.remove("$key.layout")?.invoke(view)
        val tint = tintedBackground?.let(::ColorDrawable)
        val hint = key == "hintColor"
        val shadeTarget = fallbackShade?.let { (row, color) -> WeakReference(row) to color }
        fun resolve(host: View): ColorStateList? {
            if (textured && host is TextView) {
                val shade = shadeTarget?.let { (target, tint) ->
                    target.get()?.let { row ->
                        TextContrast.RowShade(row, tint) { area, fill -> shadeTextRow(row, host, area, fill) }
                    }
                }
                return contrast.texturedColors(host, color, original, hint, onBubble, minimumRatio, pendingGlass::get, shade) { ink ->
                    if (host !is android.widget.EditText || hint == host.text.isNullOrEmpty()) {
                        kmeerTextShadow(host, ink, shadowOpacity)
                    }
                } ?: original
            }
            return contrast.colors(host, color, original, hint, minimumRatio, sourceColor, wallpaperOnly) {
                if (it === host && tint != null) tint else pendingGlass[it]
            } ?: original
        }
        remember(view, key) { setter(it, original) }
        setter(view, resolve(view))
        wallpaper()?.let { scene ->
            textUpdates.getOrPut(view, ::linkedMapOf)[key] = { host -> setter(host, resolve(host)) }
            if (pictureListener == null) pictureListener = scene.onPictureReady(::refreshTextContrast)
        }
        if (textured && view.isAttachedToWindow && view.isLayoutRequested) {
            val observer = view.viewTreeObserver
            val listener = object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (observer.isAlive) observer.removeOnPreDrawListener(this)
                    view.viewTreeObserver.removeOnPreDrawListener(this)
                    changes[view]?.remove("$key.layout")
                    setter(view, resolve(view))
                    return true
                }
            }
            observer.addOnPreDrawListener(listener)
            remember(view, "$key.layout") {
                if (observer.isAlive) observer.removeOnPreDrawListener(listener)
                it.viewTreeObserver.removeOnPreDrawListener(listener)
            }
        } else if (!view.isLaidOut) {
            val listener = object : View.OnLayoutChangeListener {
                override fun onLayoutChange(host: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    if (r <= l || b <= t) return
                    host.removeOnLayoutChangeListener(this)
                    changes[host]?.remove("$key.layout")
                    setter(host, resolve(host))
                }
            }
            remember(view, "$key.layout") { it.removeOnLayoutChangeListener(listener) }
            view.addOnLayoutChangeListener(listener)
        }
    }

    fun refreshTextContrast() {
        textUpdates.entries.toList().forEach { (view, updates) ->
            if (view.isAttachedToWindow) updates.values.toList().forEach { it(view) }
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

    fun background(view: View?, value: Background?, radius: Float = 0f, insets: Insets? = null,
                   includeHost: Boolean = false, behindContent: Boolean = false, fitFixedRegions: Boolean = false) {
        if (view == null || value == null) return
        val effective = value.forState(VisualState.NORMAL)
        val currentBudget = budget
        if (effective is Background.MaterialFill && value !is Background.Stateful && currentBudget != null) {
            val caps = mapper.material(effective.material, currentBudget.copy(glassTier = GlassTier.L3))
            val glass = mapper.material(effective.material, currentBudget)
            val drawable = GlassDrawable(view, wallpaper(), caps.spec, glass.tier, CornerRadii(radius),
                insets?.let(mapper::insets) ?: io.github.kazewwk.kmeext.render.Insets(), includeHost, failed)
            installGlass(view, drawable, currentBudget.copy(glassTier = glass.tier), caps.tier, behindContent)
            return
        }
        val drawable = drawable(view, value, radius, fitFixedRegions) ?: return
        val density = view.resources.displayMetrics.density
        val inset = insets?.let { Rect((it.left * density).roundToInt(), (it.top * density).roundToInt(),
            (it.right * density).roundToInt(), (it.bottom * density).roundToInt()) }
        setDrawable(view, inset?.let { InsetCardDrawable(drawable, it) } ?: drawable,
            replacesNative = effective != Background.None)
    }

    fun drawable(view: View, value: Background, radius: Float = 0f, fitFixedRegions: Boolean = false): Drawable? {
        fun create(state: VisualState): Drawable? = when (val spec = mapper.background(value, state).spec) {
            is BackgroundSpec.Color -> GradientDrawable().apply {
                setColor(spec.color)
                cornerRadius = radius * view.resources.displayMetrics.density
            }
            is BackgroundSpec.Gradient -> factory.create(view, BubbleSpec(BubbleFill.Gradient(spec), radius))?.drawable
            is BackgroundSpec.Image -> {
                val path = assets.path(spec.asset)
                val image = if (path?.endsWith(".9.png", true) == true) {
                    factory.create(view, BubbleSpec(BubbleFill.Patch(spec.asset, fitFixedRegions = fitFixedRegions), radius))?.drawable
                } else assets.bitmap(spec.asset)?.let { BitmapDrawable(view.resources, it) }
                image?.apply { dimImage(spec.dim) }
            }
            BackgroundSpec.None -> if (value.forState(state) == Background.None) GradientDrawable().apply { setColor(0) } else null
            is BackgroundSpec.Video -> spec.poster?.let { assets.bitmap(it) }?.let { BitmapDrawable(view.resources, it) }
            is BackgroundSpec.Animated -> assets.bitmap(spec.asset)?.let { BitmapDrawable(view.resources, it) }
            is BackgroundSpec.Slideshow -> spec.items.firstOrNull()?.let { assets.bitmap(it) }?.let { BitmapDrawable(view.resources, it) }
            is BackgroundSpec.Layers -> {
                val layers = (value.forState(state) as? Background.Layers)?.layers.orEmpty()
                android.graphics.drawable.LayerDrawable(layers.mapNotNull { drawable(view, it, radius, fitFixedRegions) }.toTypedArray())
            }
        }
        val normal = create(VisualState.NORMAL) ?: return null
        if (value !is Background.Stateful) return normal
        return StateDrawableFactory.drawables(VisualStates(normal, create(VisualState.PRESSED), create(VisualState.SELECTED),
            create(VisualState.DISABLED)))
    }

    private fun restoreBackground(view: View) {
        changes[view]?.remove("kmeerRowShade")?.invoke(view)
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

    fun bubble(view: View, spec: BubbleSpec, imageDim: Float = 0f, preserveHostPadding: Boolean = false): Boolean {
        val current = budget ?: return false
        val result = factory.create(view, spec.copy(imageDim = imageDim), wallpaper(), current.glassTier) ?: return false
        bubbles += result
        result.applyBudget(current)
        if (spec.fill is BubbleFill.Patch && spec.kmeerMargin == null) result.drawable.dimImage(imageDim)
        val physicalPadding = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        val relativePadding = if (view.isPaddingRelative) view.paddingStart to view.paddingEnd else null
        setDrawable(view, result.drawable) { bubbles.remove(result); result.close() }
        if (preserveHostPadding) return true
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
            with(result.padding) { view.setPadding(left, top, right, bottom) }
        }
        return true
    }

    private fun installGlass(view: View, glass: GlassDrawable, value: RenderBudget, maxTier: GlassTier, behindContent: Boolean) {
        val sizing = View.OnLayoutChangeListener { changed, _, _, _, _, _, _, _, _ ->
            glass.setBounds(0, 0, changed.width, changed.height)
        }
        fun detach(target: View) {
            pendingGlass.remove(target)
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
            if (behindContent || value.glassTier == GlassTier.L0) {
                install()
                return
            }
            glass.setBounds(0, 0, view.width, view.height)
            view.addOnLayoutChangeListener(sizing)
            view.overlay.add(glass)
            pendingGlass[view] = glass
            glass.startHandshake(::install) { restoreBackground(view) }
        } catch (error: Exception) {
            restoreBackground(view)
            failed(error)
        }
    }
}

/** Multiply the rendered image while retaining original transparency and NinePatch bytes. */
fun Drawable.dimImage(dim: Float) {
    if (dim <= 0f) return
    val channel = ((1f - dim) * 255).roundToInt().coerceIn(0, 255)
    colorFilter = LightingColorFilter(Color.rgb(channel, channel, channel), 0)
}


internal class KmeerRowShade(original: Drawable?) : DrawableWrapper(original) {
    private val paint = Paint()
    private val position = IntArray(2)

    fun update(row: View, label: TextView, area: RectF, fill: ThemeColor) {
        label.getLocationInWindow(position)
        val labelY = position[1]
        row.getLocationInWindow(position)
        val laneTop = (labelY - position[1]).toFloat()
        val laneBottom = laneTop + label.height
        val top = (laneTop + area.top).coerceIn(laneTop, laneBottom)
        val bottom = (laneTop + area.bottom).coerceIn(top, laneBottom)
        val height = laneBottom - laneTop
        if (height <= 0f) return
        val clear = fill.argb and 0x00ffffff
        paint.shader = LinearGradient(0f, laneTop, 0f, laneBottom,
            intArrayOf(clear, fill.argb, fill.argb, clear),
            floatArrayOf(0f, (top - laneTop) / height, (bottom - laneTop) / height, 1f), Shader.TileMode.CLAMP)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        canvas.drawRect(bounds, paint)
    }
}

internal const val SOFT_CONTRAST_SHADOW_OPACITY = 0x66

/** A glyph shadow applied only when changing the ink cannot clear the painted backdrop. */
fun TextView.setSoftContrastShadow(ink: Int, opacity: Int = SOFT_CONTRAST_SHADOW_OPACITY) {
    val density = resources.displayMetrics.density
    setShadowLayer(2f * density, 0f, density, (opacity shl 24) or (ink.inv() and 0x00ffffff))
}
