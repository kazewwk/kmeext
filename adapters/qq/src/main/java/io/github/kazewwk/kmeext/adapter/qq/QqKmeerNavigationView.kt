// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.adapter.qq.QqTabDestination.CHANNEL
import io.github.kazewwk.kmeext.adapter.qq.QqTabDestination.CONTACTS
import io.github.kazewwk.kmeext.adapter.qq.QqTabDestination.MESSAGE
import io.github.kazewwk.kmeext.adapter.qq.QqTabDestination.SPACE
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlin.math.roundToInt

internal class QqKmeerNavigationView(
    context: Context,
    private val runtime: QqRuntime,
    private val theme: ThemeView,
    private val module: String,
    private val page: String,
    private val fullWidth: Int,
    private val fullHeight: Int,
    private val canSearch: Boolean,
    private val select: (QqTabDestination) -> Unit,
    private val openSearch: () -> Unit,
) : FrameLayout(context), QqNavigationLayer {
    private val density = resources.displayMetrics.density
    private val dark = theme.dark
    private val paper = if (dark) qqSurfaceColor(null, true) else Color.WHITE
    private val accent = (theme.model.color("iconSelected") ?: theme.model.color("accent")
        ?: theme.model.color("primary"))?.argb ?: 0xff943650.toInt()
    private val iris = qqReadableColor(accent, paper)
    private val messageBadges = mutableListOf<TextView>()
    private val flying = mutableListOf<View>()
    private var launcher: View? = null
    private var railPicker: View? = null
    private var flanSheet: View? = null
    private var flanBackdrop: View? = null
    private val flanItems = mutableListOf<View>()
    private var expanded = false
    private var unread = -1

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutDirection = LAYOUT_DIRECTION_LTR
    }

    fun build(): Boolean {
        if (fullWidth < dp(260) || fullHeight < dp(410)) return false
        if (listOf(MESSAGE, CONTACTS, SPACE).any {
                available(artKeys(it)).not()
            }) return false
        return when (module) {
            "hana", "ocha", "rrine" -> floating()
            "scarlet" -> flan()
            "usagi", "amai", "breeze" -> rail()
            else -> false
        }
    }

    fun setUnread(count: Int) {
        if (unread == count) return
        unread = count
        messageBadges.forEach(::updateBadge)
    }

    private fun updateBadge(badge: TextView) {
        badge.text = if (unread >= 100) "99+" else unread.coerceAtLeast(0).toString()
        badge.visibility = if (unread > 0) VISIBLE else GONE
    }

    private fun floating(): Boolean {
        val ling = module == "rrine"
        val spec = theme.model.layout["main"]?.floatingTabButton
        val size = dp(spec?.size?.roundToInt() ?: if (ling) 80 else 76)
        val side = dp(spec?.end?.roundToInt() ?: if (module == "ocha") 25 else 40)
        val bottom = dp(spec?.bottom?.roundToInt() ?: 40)
        val neededWidth = side + size * (if (ling) 2 else 1) + dp(62)
        if (fullWidth < neededWidth || fullHeight < bottom + size * 4 + dp(12)) return false
        val opener = asset("tab.expand") ?: return false
        launcher = icon(if (module == "hana") contrastInk(opener, selected = true, darkPlate = dark) else opener).apply {
            contentDescription = "展开快捷导航"
            isFocusable = true
            setOnClickListener { setExpanded(!expanded) }
        }.also { atBottom(it, size, size, side, bottom) }

        fun entry(view: View, end: Int, lift: Int, edge: Int = size, padding: Int = dp(4)) {
            view.setPadding(padding, padding, padding, padding)
            view.visibility = INVISIBLE
            atBottom(view, edge, edge, end, bottom + lift)
            flying += view
        }
        if (ling) {
            val switch = if (page == "contacts") MESSAGE else CONTACTS
            entry(button(switch), side + size, size)
            if (canSearch) {
                val art = asset("tab.search") ?: asset("titleBar.search") ?: NavigationGlyph("search", iris, density)
                val search = icon(toned(art, selected = false)).apply {
                    contentDescription = "搜索"
                    isFocusable = true
                    setOnClickListener {
                        setExpanded(false)
                        openSearch()
                    }
                }
                entry(search, side, size)
            }
            entry(button(SPACE), side + size, 0)
            entry(button(CHANNEL, supplemental = true), side + size * 2 + dp(6), dp(12), dp(56), dp(0))
        } else {
            // The stock stack ends at y=304; animated destinations settle at y=68/144/220.
            val entries = listOf(MESSAGE, CONTACTS, SPACE)
            entries.forEachIndexed { index, item ->
                entry(button(item), side, (size * (3 - index)) + dp(8))
            }
            entry(button(CHANNEL, supplemental = true), side + size + dp(6),
                size + dp(18), dp(56), dp(0))
        }
        return true
    }

    private fun flan(): Boolean {
        val size = dp(80)
        val bottom = dp(30)
        val opener = asset("tab.expandFlan") ?: asset("tab.expand") ?: return false
        launcher = icon(contrastInk(opener, selected = true, darkPlate = dark)).apply {
            contentDescription = "展开快捷导航"
            isFocusable = true
            setOnClickListener { setExpanded(!expanded) }
        }.also {
            addView(it, LayoutParams(size, size, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = bottom
            })
        }
        return true
    }

    private fun flanMenu(): View {
        val menu = theme.model.components.popupMenu
        val fill = menu?.background?.forState(VisualState.NORMAL)
        val custom = when (fill) {
            is Background.Color -> ColorDrawable(fill.color.argb)
            is Background.Image -> fill.src.normal?.let { backdrop(it) }
            else -> null
        }
        val sheet = FrameLayout(context).apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        flanBackdrop = View(context).also { backdrop ->
            backdrop.background = custom ?: ColorDrawable(Color.argb(238, Color.red(paper), Color.green(paper), Color.blue(paper)))
            if (dark && custom != null) backdrop.background.colorFilter = LightingColorFilter(paper, 0)
            backdrop.setOnClickListener { setExpanded(false) }
            backdrop.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            sheet.addView(backdrop, LayoutParams(-1, -1))
        }
        val textColor = menu?.textColor?.normal?.argb ?: if (dark) 0xfff3f1f6.toInt() else 0xff666666.toInt()
        fun menuRow(topFromBottom: Int, rowHeight: Int, buttonWidth: Int, buttonHeight: Int,
                    entries: List<QqTabDestination>) {
            val row = LinearLayout(context).apply {
                gravity = Gravity.TOP
                clipChildren = false
                setPadding(dp(10), 0, dp(10), 0)
            }
            sheet.addView(row, LayoutParams(-1, dp(rowHeight), Gravity.BOTTOM).apply {
                bottomMargin = dp(topFromBottom)
            })
            for (destination in entries) {
                row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                val item = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    val candidate = button(destination, supplemental = destination == CHANNEL).apply {
                        isClickable = false
                        isFocusable = false
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    }
                    addView(candidate, LinearLayout.LayoutParams(dp(50), dp(50)))
                    addView(TextView(context).apply {
                        text = if (destination == SPACE) "空间" else destination.label
                        textSize = 12f
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setTextColor(qqReadableColor(if (destination.page == page) accent else textColor, paper))
                    }, LinearLayout.LayoutParams(-1, dp(30)))
                    isFocusable = true
                    isSelected = destination.page == page
                    setOnClickListener { deliver(destination) }
                    contentDescription = "QQ ${destination.label}"
                }
                row.addView(item, LinearLayout.LayoutParams(dp(buttonWidth), dp(buttonHeight)))
                flanItems += item
            }
            row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        }
        // The original top row contains Kmeer-only entries. The extra QQ destination occupies it here.
        menuRow(290, 120, 60, 90, listOf(CHANNEL))
        menuRow(10, 280, 50, 80, listOf(MESSAGE, CONTACTS, SPACE))
        return sheet
    }

    private fun rail(): Boolean {
        val sweet = module == "amai"
        val breeze = module == "breeze"
        val spec = theme.model.layout["main"]?.floatingTabBar
        val height = dp(spec?.height?.roundToInt() ?: if (breeze) 82 else if (sweet) 60 else 80)
        val side = dp(spec?.side?.roundToInt() ?: if (breeze) 25 else if (sweet) 35 else 15)
        val bottom = dp(spec?.bottom?.roundToInt() ?: if (breeze) 25 else if (sweet) 35 else 20)
        val width = spec?.width?.roundToInt()?.let(::dp) ?: if (breeze) dp(180) else fullWidth - 2 * side
        val padding = dp(if (breeze) 30 else 25)
        val size = dp(if (breeze) 60 else 50)
        val stock = if (breeze) listOf(if (page == "contacts") MESSAGE else CONTACTS, SPACE)
            else listOf(MESSAGE, CONTACTS, SPACE)
        if (width - 2 * padding < stock.size * size || width + side > fullWidth) return false
        val railSurface = if (sweet) {
            asset("tab.sweetBackground")?.let { drawable ->
                (drawable as? BitmapDrawable)?.bitmap?.let { NinePatchFactory.create(it, autoNinePatch = true) } ?: drawable
            } ?: rounded(if (dark) paper else theme.model.color("qqSweetTabSurface")?.argb ?: 0xeffff5f6.toInt(), 30)
        } else {
            val background = theme.model.components.tabBar?.background?.forState(VisualState.NORMAL)
            when (background) {
                is Background.Image -> backdrop(background.src.normal)
                is Background.Color -> rounded(if (dark) paper else background.color.argb, 40)
                else -> null
            } ?: return false
        }
        if (dark && !(railSurface is GradientDrawable)) railSurface.colorFilter = LightingColorFilter(paper, 0)
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = railSurface
            setPadding(padding, 0, padding, 0)
        }
        for (destination in stock) {
            val cell = FrameLayout(context)
            bar.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
            val control = button(destination).apply {
                tooltipText = "长按显示 QQ 标签"
                setOnLongClickListener {
                    togglePicker(height + bottom)
                    true
                }
            }
            cell.addView(control, LayoutParams(size, size, Gravity.CENTER))
        }
        atBottom(bar, width, height, side, bottom)
        return true
    }

    private fun togglePicker(baseline: Int) {
        railPicker?.let {
            removeView(it)
            railPicker = null
            return
        }
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = rounded(paper, 24)
            setPadding(dp(8), 0, dp(8), 0)
        }
        val size = dp(48)
        for (destination in QqTabDestination.entries) {
            val entry = button(destination, supplemental = destination == CHANNEL).apply {
                contentDescription = "QQ 标签：${destination.label}"
            }
            row.addView(entry, LinearLayout.LayoutParams(size, size))
        }
        addView(row, LayoutParams(4 * size + dp(16), dp(56), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = baseline + dp(6)
        })
        railPicker = row
    }

    private fun deliver(destination: QqTabDestination) {
        setExpanded(false)
        railPicker?.let(::removeView)
        railPicker = null
        select(destination)
    }

    private fun setExpanded(open: Boolean) {
        if (launcher == null || expanded == open) return
        expanded = open
        launcher?.contentDescription = if (open) "收起快捷导航" else "展开快捷导航"
        if (module == "scarlet") {
            showFlanMenu(open)
            return
        }
        val source = launcher ?: return
        flying.forEachIndexed { index, entry ->
            entry.animate().cancel()
            val direction = if (module == "rrine" && index < flying.lastIndex) -1 else 1
            val deltaX = direction * ((source.left + source.width / 2f) - (entry.left + entry.width / 2f))
            val deltaY = direction * ((source.top + source.height / 2f) - (entry.top + entry.height / 2f))
            if (open && entry.visibility != VISIBLE) {
                entry.alpha = 0f
                entry.translationX = deltaX
                entry.translationY = deltaY
                entry.visibility = VISIBLE
            }
            entry.isClickable = open
            entry.isFocusable = open
            if (!ValueAnimator.areAnimatorsEnabled()) {
                entry.alpha = if (open) 1f else 0f
                entry.translationX = 0f
                entry.translationY = 0f
                entry.visibility = if (open) VISIBLE else INVISIBLE
            } else {
                val duration = when {
                    open -> maxOf(300L, 500L - 50L * index)
                    module == "rrine" -> maxOf(180L, 300L - 40L * index)
                    else -> maxOf(230L, 400L - 50L * index)
                }
                entry.animate().alpha(if (open) 1f else 0f)
                    .translationX(if (open) 0f else deltaX).translationY(if (open) 0f else deltaY)
                    .setDuration(duration)
                    .setInterpolator(if (open) OvershootInterpolator() else AccelerateDecelerateInterpolator())
                    .withEndAction { if (!expanded) entry.visibility = INVISIBLE }.start()
            }
        }
    }

    private fun showFlanMenu(open: Boolean) {
        if (open && flanSheet == null) {
            flanSheet = flanMenu().apply { visibility = INVISIBLE }.also { addView(it, 0, LayoutParams(-1, -1)) }
        }
        val sheet = flanSheet ?: return
        val backdrop = flanBackdrop ?: return
        val entering = open && sheet.visibility != VISIBLE
        if (open) sheet.visibility = VISIBLE
        backdrop.animate().cancel()
        backdrop.isClickable = open
        if (entering) backdrop.alpha = 0f
        flanItems.forEachIndexed { index, item ->
            item.animate().cancel()
            item.isClickable = open
            if (entering || item.height == 0) {
                item.alpha = 0f
                item.translationY = dp(100).toFloat()
            }
            val duration = if (index == 0) (if (open) 250L else 150L)
                else (if (open) 350L else 250L) + 50L * index
            val destination = dp(if (open) 45 else 100).toFloat()
            val opacity = if (open) 1f else 0f
            if (ValueAnimator.areAnimatorsEnabled()) {
                item.animate().alpha(opacity).translationY(destination).setDuration(duration)
                    .setInterpolator(if (open) OvershootInterpolator() else AccelerateDecelerateInterpolator())
                    .withEndAction {
                        if (!expanded && index == flanItems.lastIndex) sheet.visibility = INVISIBLE
                    }.start()
            } else {
                item.alpha = opacity
                item.translationY = destination
            }
        }
        if (ValueAnimator.areAnimatorsEnabled()) backdrop.animate().alpha(if (open) 1f else 0f).setDuration(300).start()
        else {
            backdrop.alpha = if (open) 1f else 0f
            if (!open) sheet.visibility = INVISIBLE
        }
    }

    private fun button(destination: QqTabDestination, supplemental: Boolean = false): FrameLayout {
        val selected = page == destination.page
        val drawable = artKeys(destination).firstNotNullOfOrNull { asset(it, selected) }
            ?: NavigationGlyph(destination.page, qqReadableColor(if (selected) accent else inkColor(), paper), density)
        val art = icon(toned(drawable, selected)).apply {
            if (supplemental) {
                background = rounded(paper, 25)
                scaleType = ImageView.ScaleType.CENTER
            }
        }
        return FrameLayout(context).apply {
            contentDescription = destination.label
            isFocusable = true
            isSelected = selected
            addView(art, LayoutParams(-1, -1))
            if (destination == MESSAGE) {
                val palette = theme.model.components.listItem?.badge ?: theme.model.components.badge
                val tint = (palette?.color?.normal?.argb ?: accent) or 0xff000000.toInt()
                val badge = TextView(context).apply {
                    textSize = 10f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    background = rounded(tint, 9)
                    setTextColor(qqReadableColor(palette?.textColor?.normal?.argb ?: Color.WHITE, tint))
                    minWidth = dp(16)
                    setPadding(dp(3), 0, dp(3), 0)
                    visibility = GONE
                }
                addView(badge, LayoutParams(-2, dp(16), Gravity.TOP or Gravity.END))
                messageBadges += badge
                updateBadge(badge)
            }
            setOnClickListener { deliver(destination) }
        }
    }

    private fun artKeys(destination: QqTabDestination): List<String> {
        val original = if (module != "scarlet") null else when (destination) {
            MESSAGE -> "tab.flanMessage"
            CONTACTS -> "tab.flanContacts"
            SPACE -> "tab.flanDiscover"
            CHANNEL -> null
        }
        return listOfNotNull(original, destination.icon)
    }

    private fun available(keys: List<String>) = keys.any { asset(it) != null }

    private fun asset(key: String, selected: Boolean = false): Drawable? {
        val state = if (selected) VisualState.SELECTED else VisualState.NORMAL
        val spec = theme.model.icons[key]
        val file = (spec?.forState(state) as? IconSpec.Image)?.src
            ?: (spec?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src ?: return null
        return runtime.image(this, file)
    }

    private fun backdrop(ref: io.github.kazewwk.kmeext.theme.model.AssetRef?): Drawable? {
        val value = ref ?: return null
        val assets = runtime.assets() ?: return null
        val path = assets.render.path(assets.resolve(value)) ?: return null
        val bitmap = assets.render.source.open(path)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false })
        } ?: return null
        return NinePatchFactory.create(bitmap, autoNinePatch = true) ?: BitmapDrawable(resources, bitmap)
    }

    private fun toned(drawable: Drawable, selected: Boolean): Drawable {
        if (!dark) return contrastInk(drawable, selected)
        if (drawable !is BitmapDrawable) return drawable
        val matrix = ColorMatrix().apply {
            setSaturation(if (selected) 1f else .72f)
            val gain = if (selected) 1.13f else 1.01f
            postConcat(ColorMatrix().apply { setScale(gain, gain, gain, 1f) })
        }
        drawable.colorFilter = ColorMatrixColorFilter(matrix)
        return drawable
    }

    /** Preserve transparent edges and pale button plates while adjusting the colored artwork. */
    private fun contrastInk(drawable: Drawable, selected: Boolean, darkPlate: Boolean = false): Drawable {
        if (drawable !is BitmapDrawable) return drawable
        val original = drawable.bitmap
        val scale = minOf(1f, maxOf(320, dp(100)).toFloat() / maxOf(original.width, original.height))
        val width = (original.width * scale).roundToInt().coerceAtLeast(1)
        val height = (original.height * scale).roundToInt().coerceAtLeast(1)
        val image = Bitmap.createScaledBitmap(original, width, height, true)
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, 0, 0, width, height)
        if (image !== original) image.recycle()
        if (darkPlate) applyDarkPlate(pixels)
        else if (!applyLightInk(pixels, selected)) return drawable
        val painted = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        painted.density = original.density
        return BitmapDrawable(resources, painted)
    }

    private fun applyDarkPlate(pixels: IntArray) {
        val surface = theme.model.color("surface")?.argb ?: paper
        for (i in pixels.indices) {
            val color = pixels[i]
            val weight = (1f - (chroma(color) - 8) / 16f).coerceIn(0f, 1f)
            if (Color.alpha(color) == 0 || weight == 0f) continue
            fun channel(value: Int, base: Int): Int {
                val elevated = (base + (255 - base) * .12f) / 255f
                return (value * (1f - weight + elevated * weight)).roundToInt()
            }
            pixels[i] = Color.argb(Color.alpha(color), channel(Color.red(color), Color.red(surface)),
                channel(Color.green(color), Color.green(surface)), channel(Color.blue(color), Color.blue(surface)))
        }
    }

    private fun applyLightInk(pixels: IntArray, selected: Boolean): Boolean {
        val sample = pixels.asSequence().filterIndexed { index, _ -> index % 31 == 0 }
            .filter { Color.alpha(it) >= 220 && chroma(it) >= 24 }
            .sortedBy { Color.luminance(it) }.toList()
        if (sample.isEmpty()) return false
        val pigment = sample[sample.size / 4]
        val target = if (selected) .235f else .22f
        val saturation = if (selected) 1f else .72f
        var gain = 1f
        while (gain > .55f && Color.luminance(shadePigment(pigment, gain, saturation)) > target) {
            gain -= .025f
        }
        if (gain == 1f && selected) return false
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val weight = ((chroma(pixel) - 8) / 16f).coerceIn(0f, 1f)
            if (Color.alpha(pixel) != 0 && weight > 0f) {
                pixels[i] = shadePigment(pixel, 1f - (1f - gain) * weight, 1f - (1f - saturation) * weight)
            }
        }
        return true
    }

    private fun chroma(color: Int): Int {
        val red = Color.red(color)
        val green = Color.green(color)
        val blue = Color.blue(color)
        return maxOf(red, green, blue) - minOf(red, green, blue)
    }

    private fun shadePigment(color: Int, gain: Float, saturation: Float): Int {
        val gray = .213f * Color.red(color) + .715f * Color.green(color) + .072f * Color.blue(color)
        fun channel(value: Int): Int = ((gray + (value - gray) * saturation) * gain).roundToInt()
        return Color.argb(Color.alpha(color), channel(Color.red(color)), channel(Color.green(color)), channel(Color.blue(color)))
    }

    private fun icon(drawable: Drawable) = ImageView(context).apply {
        setImageDrawable(drawable)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun inkColor() = theme.model.color("textSecondary")?.argb
        ?: if (dark) 0xffd9d4e0.toInt() else 0xff66616f.toInt()

    private fun dp(value: Int) = (value * density).roundToInt()

    private fun atBottom(view: View, width: Int, height: Int, side: Int, bottom: Int) {
        addView(view, LayoutParams(width, height, Gravity.RIGHT or Gravity.BOTTOM).apply {
            rightMargin = side
            bottomMargin = bottom
        })
    }

    /** QQ-only destinations do not have a Kmeer asset. */
    private class NavigationGlyph(private val kind: String, color: Int, private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 1.8f * density
        }

        override fun getIntrinsicWidth() = (24 * density).roundToInt()
        override fun getIntrinsicHeight() = intrinsicWidth

        override fun draw(canvas: Canvas) {
            val x = bounds.exactCenterX()
            val y = bounds.exactCenterY()
            if (kind == "search") {
                val center = 2.7f * density
                canvas.drawCircle(x - center, y - center, 5.5f * density, paint)
                canvas.drawLine(x + center, y + center, x + 8 * density, y + 8 * density, paint)
            } else {
                for (horizontal in listOf(-1, 1)) for (vertical in listOf(-1, 1)) {
                    val dx = x + horizontal * 4.5f * density
                    val dy = y + vertical * 4.5f * density
                    val radius = 2.8f * density
                    canvas.drawRoundRect(dx - radius, dy - radius, dx + radius, dy + radius,
                        density, density, paint)
                }
            }
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated by Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
