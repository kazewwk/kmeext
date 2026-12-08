// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.MaterialType
import io.github.kazewwk.kmeext.theme.model.SearchBarStyle
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class QqChromeSurfaces(private val runtime: QqRuntime) {
    private val overlays = QqSlotOverlays()
    private val titleImages = QqDrawableOverrides()
    private val flowerTitleDefaults = mutableMapOf<String, Bitmap?>()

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

    fun refresh(styler: WindowStylers, signals: QqViewSignals, theme: ThemeView) {
        val ink = theme.model.components.listItem?.titleColor
        val fill = Background.Color(ThemeColor(qqChromeTint(theme)))
        val cardBase = qqSurfaceColor(fill, theme.dark)
        val radius = theme.model.tokens.radius["card"]?.takeIf { it > 0f } ?: 16f
        val kmeer = theme.model.layout["main"]?.kmeerModule != null
        val accent = theme.model.color("accent")?.argb ?: qqDefaultForeground(theme.dark)
        for (header in signals.refreshHeaders.takeUnless { kmeer }.orEmpty()) {
            val wallpaper = runtime.qqTitleSurfaceColor(header, theme.model.surface("main").background, theme.dark)
            for (view in header.tree()) when {
                view is TextView && view.text.isNotBlank() -> styler.qqWallpaperCaption(view, ink, theme)
                view is ImageView && view.drawable != null -> styler.tint(view, ColorStateList.valueOf(qqReadableColor(accent, wallpaper)))
                view is android.widget.ProgressBar || view.isType("com.tencent.biz.qui.dragrefresh.QUIDragRefreshView") -> {
                    // QQ's animated indicator paints its own bitmap. Tint its output without replacing its state machine.
                    if (view.layerType != View.LAYER_TYPE_NONE) continue
                    val paint = Paint().apply { colorFilter = PorterDuffColorFilter(qqReadableColor(accent, wallpaper), PorterDuff.Mode.SRC_IN) }
                    styler.onVisualRestore(view, "qq:refresh-indicator") {
                        if (it.layerType == View.LAYER_TYPE_HARDWARE) it.setLayerType(View.LAYER_TYPE_NONE, null)
                    }
                    view.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
                }
            }
        }
        val panel = signals.twoLevel ?: return
        val labels = panel.tree().filterIsInstance<TextView>().filter { it.text.isNotBlank() &&
            signals.refreshHeaders.none { header -> it.parents().any { parent -> parent === header } } }.toList()
        val headings = setOf("小程序", "最近使用", "下滑查看全部", "下滑查看更多", "Mini Apps", "Recently Used")
        val cards = labels.filter { label -> label.label() !in headings }.mapNotNull { label ->
            label.parents().drop(1).takeWhile { it !== panel }.firstOrNull { candidate ->
                candidate is ViewGroup && candidate.tree().any { it is ImageView } &&
                    labels.count { it.parents().any { parent -> parent === candidate } } == 1
            }
        }.distinct()
        cards.forEach { styler.background(it, if (kmeer) Background.None else fill, if (kmeer) 0f else radius) }
        val wallpaper = runtime.qqTitleSurfaceColor(panel, theme.model.surface("main").background, theme.dark)
        val pullHints = setOf("下滑查看全部", "下滑查看更多")
        val captions = setOf("最近使用", "Recently Used")
        labels.forEach { label ->
            val card = label.parents().any { it in cards }
            val caption = label.label()
            when {
                caption in pullHints -> styler.qqMiniAppsPullHint(label, ink)
                caption in captions || kmeer && signals.twoLevelOpen -> styler.qqWallpaperCaption(label, ink, theme)
                else -> styler.qqReadableText(label, ink, if (!kmeer && card) cardBase else wallpaper)
            }
        }
    }

    fun drawerActions(styler: WindowStylers, root: ViewGroup, menu: ViewGroup?, theme: ThemeView) {
        val activity = root.context.activity() ?: return
        val module = theme.model.layout["drawer"]?.kmeerModule
            ?: theme.model.layout["main"]?.kmeerModule ?: return
        val skin = theme.model.components.drawerPanel
        val roles = mapOf(
            "profile" to setOf("个人资料", "查看个人资料", "我的资料"),
            "account" to setOf("切换账号", "切换帐号", "账号切换", "账号管理"),
            "signature" to setOf("编辑签名", "编辑个性签名", "个性签名", "添加个性签名"),
            "checkIn" to setOf("打卡", "签到", "去打卡", "已打卡", "已签到"),
            "scan" to setOf("扫一扫", "扫码", "扫二维码"),
            "groups" to setOf("我的群聊", "群聊", "发起群聊", "创建群聊", "建群"),
            "wallet" to setOf("我的钱包", "QQ钱包", "钱包"),
            "files" to setOf("我的文件", "文件管理", "文件"),
            "favorites" to setOf("我的收藏", "消息收藏", "收藏"),
        )
        val native = roles.mapValues { (role, names) ->
            root.qqNativeAction { it.label() in names || (it as? TextView)?.text?.toString()?.trim() in names }
                ?: when (role) {
                    "profile" -> root.qqNativeAction(View::isQqAvatarImage)
                    "account" -> root.qqNativeAction { it.idName() in setOf("switch_account", "account_switch") }
                    "signature" -> root.qqNativeAction { it.idName() in setOf("signature", "signature_text", "signature_layout") }
                    else -> null
                }
        }
        for ((role, target) in native) {
            target ?: continue
            if (runtime.ctx.features.allows(io.github.kazewwk.kmeext.engine.Feature.ICONS)) {
                val glyph = target.tree().filterIsInstance<ImageView>()
                    .firstOrNull { it.drawable != null && !it.isQqAvatarImage() }
                glyph?.icon("drawer.$role")?.let { styler.icons.apply(it, theme.model.icons) }
            }
        }
        val column = (menu as? LinearLayout)?.takeIf {
            it.orientation == LinearLayout.VERTICAL && it.layoutParams?.height == ViewGroup.LayoutParams.WRAP_CONTENT
        } ?: return
        val groups = when (module) {
            "breeze", "rrine", "amai" -> listOf(listOf("scan", "groups"), listOf("wallet", "files", "favorites"))
            else -> listOf(listOf("scan"), listOf("groups", "wallet", "files", "favorites"))
        }.map { group -> group.mapNotNull { role ->
            if (native[role] != null) null else activity.qqDrawerRoute(role)?.let { role to it }
        } }.filter { it.isNotEmpty() }
        if (groups.isEmpty()) return
        if ((0 until column.childCount).any { column.getChildAt(it) is QqNavigationLayer }) return
        val tail = object : LinearLayout(activity), QqNavigationLayer {}.apply { orientation = LinearLayout.VERTICAL }
        val publicLabels = mapOf("scan" to "扫一扫", "groups" to "发起群聊", "wallet" to "我的钱包",
            "files" to "我的文件", "favorites" to "我的收藏")
        for (group in groups) {
            val row = LinearLayout(activity)
            tail.addView(row, LinearLayout.LayoutParams(-1, -2))
            for ((role, action) in group) {
                val entry = TextView(activity).apply {
                    text = publicLabels.getValue(role)
                    textSize = 16f
                    gravity = android.view.Gravity.CENTER
                    minHeight = (52 * resources.displayMetrics.density).roundToInt()
                    isFocusable = true
                    setOnClickListener { action.open(activity) }
                }
                row.addView(entry, LinearLayout.LayoutParams(0, -2, 1f))
                val spec = skin?.actions?.get(role)
                val fill = spec?.background
                if (fill != null) styler.background(entry, fill)
                styler.qqReadableText(entry, spec?.textColor ?: skin?.menuTextColor,
                    runtime.qqTitleSurfaceColor(entry, fill, theme.dark))
                if (runtime.ctx.features.allows(io.github.kazewwk.kmeext.engine.Feature.ICONS)) {
                    val icon = theme.model.icons["drawer.$role"]?.forState(VisualState.NORMAL) as? IconSpec.Image
                    val image = icon?.let { runtime.image(entry, it.src) }
                    val size = (24 * entry.resources.displayMetrics.density).roundToInt()
                    image?.setBounds(0, 0, size, size)
                    entry.setCompoundDrawablesRelative(null, image, null, null)
                }
            }
        }
        // Append to the existing scroll range, leaving the original rows and footer in place.
        column.addView(tail, LinearLayout.LayoutParams(-1, -2))
        styler.onVisualRestore(column, "qq:drawer-shortcuts") { (it as LinearLayout).removeView(tail) }
    }

    fun groupTodo(styler: WindowStylers, panel: ViewGroup, theme: ThemeView) {
        val fill = Background.Color(ThemeColor(qqChromeTint(theme)))
        val base = qqSurfaceColor(fill, theme.dark)
        styler.background(panel, Background.None)
        panel.tree().filterIsInstance<TextView>().filter { it.text.isNotBlank() }.forEach {
            styler.qqReadableText(it, theme.model.components.listItem?.titleColor, base)
        }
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

internal fun WindowStylers.qqWallpaperCaption(
    label: TextView, ink: StateValue<ThemeColor>?, theme: ThemeView,
) {
    val fill = qqChromeTint(theme) or 0xff000000.toInt()
    backgroundDrawable(label, QqCaptionSurface(label, fill))
    val requested = ink?.normal ?: ThemeColor(label.currentTextColor)
    val readable = ColorContrast.adjust(requested, ThemeColor(fill), 4.8)
        ?: ThemeColor(qqReadableColor(requested.argb, fill))
    qqReadableText(label, (ink ?: StateValue()).copy(normal = readable), fill)
}

internal class QqCaptionSurface(private val label: TextView, color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val area = RectF()

    override fun draw(canvas: Canvas) {
        val layout = label.layout ?: return
        val density = label.resources.displayMetrics.density
        val slack = (bounds.height() - label.extendedPaddingTop - label.extendedPaddingBottom - layout.height).coerceAtLeast(0)
        val offset = when (label.gravity and Gravity.VERTICAL_GRAVITY_MASK) {
            Gravity.BOTTOM -> slack
            Gravity.CENTER_VERTICAL -> slack / 2f
            else -> 0f
        }.toFloat()
        val x = bounds.left + label.compoundPaddingLeft - label.scrollX
        val y = bounds.top + label.extendedPaddingTop + offset - label.scrollY
        val lines = 0 until layout.lineCount
        if (lines.isEmpty()) return
        area.set(
            x + lines.minOf(layout::getLineLeft) - 6f * density,
            y - 2f * density,
            x + lines.maxOf(layout::getLineRight) + 6f * density,
            y + layout.height + 2f * density,
        )
        if (area.intersect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())) {
            canvas.drawRoundRect(area, 6f * density, 6f * density, paint)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Android drawable opacity")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun WindowStylers.qqTintedShape(view: View, shape: Background.Image, color: Int): Drawable? =
    drawable(view, shape)?.mutate()?.apply {
        setTint(color)
        setTintMode(PorterDuff.Mode.SRC_IN)
    }

internal fun qqChromeTint(theme: ThemeView): Int {
    val color = theme.model.color("surface")?.argb ?: qqSurfaceColor(null, theme.dark)
    val strength = if (theme.dark && Color.luminance(color) > .3f) .2f else 1f
    val alpha = if (theme.dark) 184 else 204
    return Color.argb(alpha, (Color.red(color) * strength).roundToInt(),
        (Color.green(color) * strength).roundToInt(), (Color.blue(color) * strength).roundToInt())
}

private fun qqDefaultForeground(dark: Boolean) = if (dark) Color.WHITE else 0xff202124.toInt()
