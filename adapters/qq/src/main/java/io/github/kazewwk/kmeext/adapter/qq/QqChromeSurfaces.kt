package io.github.kazewwk.kmeext.adapter.qq

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.MaterialType
import io.github.kazewwk.kmeext.theme.model.SearchBarStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class QqChromeSurfaces(private val runtime: QqRuntime) {
    private val overlays = QqSlotOverlays()
    private val titleImages = QqDrawableOverrides()
    private val flowerTitleDefaults = mutableMapOf<String, Bitmap?>()
    private val homeLaunchers = WeakHashMap<FrameLayout, WeakReference<ImageView>>()
    private val flanLauncher by lazy {
        javaClass.getResourceAsStream("/kmeext-qq-home/home_popmenu_ico_open.qhd.png")
            ?.use { BitmapFactory.decodeStream(it) }
    }

    fun tab(styler: WindowStylers, bar: ViewGroup, theme: ThemeView) {
        val spec = theme.model.components.tabBar
        val surface = qqChromeTint(theme)
        val glass = (spec?.background?.forState(VisualState.NORMAL) as? Background.MaterialFill)
            ?.takeIf { it.material.type != MaterialType.NONE }
        val transparent = Background.Color(ThemeColor.TRANSPARENT)

        styler.bars.restore(bar)
        val backing = bar.qqNativeTabBacking()
        val edgeHeight = (16f * bar.resources.displayMetrics.density).roundToInt()
        if (backing != null) styler.background(backing, transparent)
        if (glass == null) {
            styler.backgroundDrawable(bar, QqTabFade(surface, edgeHeight))
        } else {
            val layer = backing ?: bar
            if (backing != null) styler.background(bar, transparent)
            styler.background(layer, glass, insets = Insets(0f, 16f, 0f, 0f))
            // Keep the fringe behind the controls on 17090's dedicated backing view.
            if (backing != null) {
                val edge = QqTabFade(glass.material.tint.normal?.argb ?: surface, edgeHeight)
                overlays.bind(styler, backing, "tab-glass-edge", edge) { view, drawable ->
                    drawable.setBounds(0, 0, view.width, minOf(edgeHeight, view.height))
                }
            }
        }

        val underlay = qqSurfaceColor(glass ?: Background.Color(ThemeColor(surface)), theme.dark)
        val ink = qqReadableColor(theme.model.color("textPrimary")?.argb ?: qqDefaultForeground(theme.dark), underlay)
        val labels = bar.tree().filterIsInstance<TextView>().filter { QqPages.tab(it.label()) != null }
        for (label in labels) {
            styler.qqReadableText(label, spec?.labelColor, underlay)
            val icon = (label.parent as? ViewGroup)?.tree()?.filterIsInstance<ImageView>()
                ?.filter { it.drawable != null }?.singleOrNull()
            icon?.let { styler.tint(it, ColorStateList.valueOf(ink)) }
        }
    }

    fun search(styler: WindowStylers, search: ViewGroup, theme: ThemeView) {
        val skin = theme.model.components.searchBar
        val (left, center, right) = qqSearchParts(search)
        val field = center ?: search.tree().filterIsInstance<TextView>().firstOrNull { it !== search && it.isShown }
            ?: search
        val fallback = Background.Color(ThemeColor(qqChromeTint(theme)))
        val fill = skin?.center ?: fallback
        val base = runtime.qqTitleSurfaceColor(field, fill, theme.dark)
        if (field !== search && search.background != null) {
            // Some native search layouts draw both an outer shell and a center fill.
            styler.background(search, Background.None)
        }
        styler.searchBar(search, SearchBarStyle(skin?.left, fill, skin?.right))
        if (center == null) styler.background(field, fill, radius = 12f)
        if (left != null && skin?.left == null && left.background != null) styler.background(left, Background.None)
        if (right != null && skin?.right == null && right.background != null) styler.background(right, Background.None)

        for (text in search.tree().filterIsInstance<TextView>()) {
            styler.qqReadableText(text, theme.model.tokens.colors["textSecondary"], base)
            if (text is EditText) styler.hint(text, qqReadableStates(theme.model.tokens.colors["textSecondary"],
                text.currentHintTextColor, base))
            if (text.compoundDrawables.any { it != null }) {
                styler.tint(text, ColorStateList.valueOf(qqReadableColor(text.currentTextColor, base)))
            }
        }
        val ink = qqReadableColor(theme.model.color("textSecondary")?.argb ?: qqDefaultForeground(theme.dark), base)
        search.tree().filterIsInstance<ImageView>().filter { it.drawable != null }
            .forEach { styler.tint(it, ColorStateList.valueOf(ink)) }
    }

    fun homeLauncher(styler: WindowStylers, signals: QqViewSignals, theme: ThemeView) {
        val bar = signals.tab ?: return
        val mount = bar.parent as? FrameLayout ?: signals.content as? FrameLayout ?: return
        val layout = theme.model.layout["main"]
        val spec = layout?.floatingTabButton ?: when (layout?.kmeerModule) {
            "hana" -> io.github.kazewwk.kmeext.theme.model.FloatingTabButtonSpec(76f, 40f, 40f)
            "ocha" -> io.github.kazewwk.kmeext.theme.model.FloatingTabButtonSpec(76f, 40f, 25f)
            "rrine" -> io.github.kazewwk.kmeext.theme.model.FloatingTabButtonSpec(80f, 40f, 40f)
            "scarlet" -> io.github.kazewwk.kmeext.theme.model.FloatingTabButtonSpec(80f, 30f)
            else -> null
        }
        val previous = homeLaunchers[mount]?.get()
        if (signals.twoLevelOpen || spec == null) {
            previous?.visibility = View.INVISIBLE
            return
        }
        val icon = (theme.model.icons["tab.expand"]?.forState(VisualState.NORMAL) as? IconSpec.Image)
            ?.src?.let { runtime.image(mount, it) }
            ?: if (layout?.kmeerModule == "scarlet") flanLauncher?.let { BitmapDrawable(mount.resources, it) } else null
        if (icon == null) {
            previous?.visibility = View.INVISIBLE
            return
        }
        val density = mount.resources.displayMetrics.density
        val size = (spec.size * density).roundToInt()
        val side = ((spec.end ?: 0f) * density).roundToInt()
        val gravity = Gravity.BOTTOM or if (spec.end == null) Gravity.CENTER_HORIZONTAL else Gravity.END
        val launcher = previous ?: ImageView(mount.context).apply {
            id = View.NO_ID
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
            isLongClickable = false
            isFocusable = false
            scaleType = ImageView.ScaleType.FIT_CENTER
        }.also { view ->
            mount.addView(view, FrameLayout.LayoutParams(size, size, gravity))
            homeLaunchers[mount] = WeakReference(view)
            styler.onVisualRestore(mount, "qq:home-launcher") { host ->
                (host as FrameLayout).removeView(view)
                homeLaunchers.remove(host)
            }
        }
        val params = launcher.layoutParams as FrameLayout.LayoutParams
        val bottom = maxOf((spec.bottom * density).roundToInt(),
            bar.height.takeIf { it > 0 } ?: (54 * density).roundToInt())
        if (params.width != size || params.height != size || params.gravity != gravity ||
            params.marginEnd != side || params.bottomMargin != bottom) {
            params.width = size
            params.height = size
            params.gravity = gravity
            params.marginEnd = side
            params.bottomMargin = bottom
            launcher.layoutParams = params
        }
        if ((launcher.drawable as? BitmapDrawable)?.bitmap !== icon.bitmap) launcher.setImageDrawable(icon)
        launcher.visibility = View.VISIBLE
    }

    fun chatActions(styler: WindowStylers, bar: ViewGroup, theme: ThemeView) {
        val module = theme.model.layout["chat"]?.kmeerModule ?: theme.model.layout["main"]?.kmeerModule ?: return
        val tint = (theme.model.components.titleBar?.iconTint as? io.github.kazewwk.kmeext.theme.model.Tint.Color)
            ?.color?.normal ?: theme.model.color("textPrimary")
        for (view in bar.tree()) {
            val key = QqIcons.chatAction(view) ?: continue
            val icon = theme.model.icons[key]?.forState(VisualState.NORMAL) as? IconSpec.Image
            val image = view as? ImageView
            if (image == null) {
                val target = view.icon(key)
                if (icon != null && target != null &&
                    styler.icons.apply(target, theme.model.icons, preserveArtworkColors = true)) continue
                if (view is TextView && view.compoundDrawables.filterNotNull().let {
                    it.isNotEmpty() && it.all { drawable -> drawable.isMonochrome() }
                }) styleNativeChatAction(styler, view, theme.dark, tint)
                continue
            }
            titleImages.restore(image)
            val themed = icon?.src?.let { runtime.image(image, it)?.bitmap }
            val bitmap = if (module == "hana" && themed != null && isLegacyFlowerGlyph(themed)) {
                flowerTitleDefault(key)
            } else themed
            val visible = bitmap?.visibleGlyph()
            val bounds = nativeGlyphBounds(image)
            if (visible != null && !bounds.isEmpty) {
                val artwork = BitmapDrawable(image.resources, visible)
                val originalTint = image.imageTintList
                val originalFilter = image.colorFilter
                image.imageTintList = null
                image.clearColorFilter()
                titleImages.override(image, QqGlyphDrawable(artwork, minOf(bounds.width(), bounds.height())), true)
                styler.onVisualRestore(image, "qq:chat-action") {
                    titleImages.restore(it)
                    val restored = it as ImageView
                    restored.imageTintList = originalTint
                    restored.colorFilter = originalFilter
                }
            } else if (image.drawable?.isMonochrome() == true) {
                styleNativeChatAction(styler, image, theme.dark, tint)
            }
        }
    }

    // C1942 reads Flower's embedded artwork. Older conversions used the loose monochrome files.
    private fun flowerTitleDefault(key: String): Bitmap? = flowerTitleDefaults.getOrPut(key) {
        val slot = if (key == "titleBar.backUnread") "backun" else key.substringAfterLast('.')
        javaClass.getResourceAsStream("/kmeext-qq-input/hana/chat_titlebar_ico_$slot.qhd.png")
            ?.use(BitmapFactory::decodeStream)
    }

    private fun styleNativeChatAction(styler: WindowStylers, view: View, dark: Boolean, tint: ThemeColor?) {
        val surface = styler.paintedColor(view).argb
        val ink = qqReadableColor(tint?.argb ?: qqDefaultForeground(dark), surface, minimum = 3.0)
        styler.tint(view, ColorStateList.valueOf(ink))
    }

    private fun Bitmap.visibleGlyph(): Bitmap? {
        val step = maxOf(1, maxOf(width, height) / 96)
        val bounds = Rect(width, height, 0, 0)
        var opaque = 0
        for (y in 0 until height step step) for (x in 0 until width step step) {
            val pixel = getPixel(x, y)
            if (Color.alpha(pixel) < 128) continue
            bounds.set(minOf(bounds.left, x), minOf(bounds.top, y), maxOf(bounds.right, x + step), maxOf(bounds.bottom, y + step))
            opaque++
        }
        if (opaque == 0) return null
        bounds.intersect(0, 0, width, height)
        return Bitmap.createBitmap(this, bounds.left, bounds.top, bounds.width(), bounds.height())
    }

    /** 16dp vertical fade at the start of the native tab bar. The overlay has no hit target. */
    private class QqTabFade(private val color: Int, private val edgeHeight: Int) :
        android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint()

        override fun onBoundsChange(bounds: android.graphics.Rect) {
            if (bounds.isEmpty) return
            val span = minOf(edgeHeight, bounds.height())
            paint.shader = android.graphics.LinearGradient(0f, bounds.top.toFloat(), 0f, (bounds.top + span).toFloat(),
                color and 0x00ffffff, color, android.graphics.Shader.TileMode.CLAMP)
        }

        override fun draw(canvas: android.graphics.Canvas) { canvas.drawRect(bounds, paint) }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Translucent surface")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
}

/** 17090 ek2 places the native blur backing at the same bottom edge as QQTabLayout. */
internal fun ViewGroup.qqNativeTabBacking() = (parent as? ViewGroup)?.let { host ->
    (0 until host.childCount).asSequence().map(host::getChildAt).firstOrNull {
        it.isType(QqFinders.BLUR) && (it.idName() == "kmr" ||
            width > 0 && it.width == width && it.height == height && it.bottom == bottom)
    }
}

internal fun qqChromeTint(theme: ThemeView): Int {
    val color = theme.model.color("surface")?.argb ?: qqSurfaceColor(null, theme.dark)
    val strength = if (theme.dark && Color.luminance(color) > .3f) .2f else 1f
    val alpha = if (theme.dark) 184 else 204
    return Color.argb(alpha, (Color.red(color) * strength).roundToInt(),
        (Color.green(color) * strength).roundToInt(), (Color.blue(color) * strength).roundToInt())
}

private fun qqDefaultForeground(dark: Boolean) = if (dark) Color.WHITE else 0xff202124.toInt()
