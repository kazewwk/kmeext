// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.Xml
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import io.github.kazewwk.kmeext.adapter.qq.QqTabDestination.CHANNEL
import io.github.kazewwk.kmeext.adapter.qq.QqTabDestination.CONTACTS
import io.github.kazewwk.kmeext.adapter.qq.QqTabDestination.MESSAGE
import io.github.kazewwk.kmeext.adapter.qq.QqTabDestination.SPACE
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import org.xmlpull.v1.XmlPullParser
import java.util.WeakHashMap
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
    private val openSpace: () -> Boolean,
    private val openSearch: () -> Unit,
    private val openAdd: (() -> Unit)?,
) : FrameLayout(context), QqNavigationLayer {
    private val density = resources.displayMetrics.density
    private val dark = theme.dark
    private val iconPlateHue = theme.darkPanelColor()
    private val paper = if (dark) qqSurfaceColor(null, true) else Color.WHITE
    private val accent = (theme.model.color("iconSelected") ?: theme.model.color("accent")
        ?: theme.model.color("primary"))?.argb ?: 0xff943650.toInt()
    private val primary = ThemeColor((theme.model.color("primary")?.argb ?: accent) or Color.BLACK)
    private val iris = qqReadableColor(accent, paper)
    private val unreadTargets = WeakHashMap<View, Pair<QqTabDestination, String>>()
    private val flying = mutableListOf<View>()
    private var launcher: View? = null
    private var railPicker: View? = null
    private var flanSheet: View? = null
    private var flanBackdrop: View? = null
    private val flanItems = mutableListOf<View>()
    private var expanded = false
    val menuExpanded get() = expanded
    val modalBackdrop get() = flanBackdrop?.takeIf { expanded && it.isShown && it.alpha == 1f }
    private var unread = emptyMap<QqTabDestination, Int>()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutDirection = LAYOUT_DIRECTION_LTR
    }

    fun build(): Boolean {
        if (fullWidth < dp(260) || fullHeight < dp(410)) return false
        if (listOf(MESSAGE, CONTACTS, SPACE).any { destinationArt(it) == null }) return false
        return when (module) {
            "hana", "ocha", "rrine" -> floating()
            "scarlet" -> flan()
            "usagi", "amai", "breeze" -> rail()
            else -> false
        }
    }

    fun setUnread(counts: Map<QqTabDestination, Int>) {
        if (unread == counts) return
        unread = counts
        unreadTargets.forEach { (view, label) -> updateUnreadLabel(view, label.first, label.second) }
    }

    private fun bindUnreadLabel(view: View, destination: QqTabDestination, label: String) {
        unreadTargets[view] = destination to label
        updateUnreadLabel(view, destination, label)
    }

    private fun updateUnreadLabel(view: View, destination: QqTabDestination, label: String) {
        val description = qqUnreadDescription(label, unread[destination] ?: 0)
        if (view.contentDescription != description) view.contentDescription = description
    }

    private fun floating(): Boolean {
        val ling = module == "rrine"
        val spec = theme.model.layout["main"]?.floatingTabButton
        val size = dp(spec?.size?.roundToInt() ?: if (ling) 80 else 76)
        val side = dp(spec?.end?.roundToInt() ?: if (module == "ocha") 25 else 40)
        val bottom = dp(spec?.bottom?.roundToInt() ?: 40)
        val stack = listOf(MESSAGE, CONTACTS, SPACE, CHANNEL)
        val padding = dp(4)
        val innerSize = size - 2 * padding
        val gap = dp(8)
        val neededWidth = side + size * (if (ling) 3 else 1)
        val neededHeight = bottom + if (ling) size * 2 else size * (stack.size + if (openAdd == null) 1 else 2) + gap
        if (innerSize <= 0 || fullWidth < neededWidth || fullHeight < neededHeight) return false
        val opener = asset("tab.expand") ?: return false
        launcher = icon(opener).apply {
            contentDescription = "展开快捷导航"
            isFocusable = true
            setOnClickListener { setExpanded(!expanded) }
        }.also { atBottom(it, size, size, side, bottom) }

        fun entry(view: View, end: Int, lift: Int) {
            view.setPadding(padding, padding, padding, padding)
            view.visibility = INVISIBLE
            atBottom(view, size, size, end, bottom + lift)
            flying += view
        }
        if (ling) {
            val switch = if (page == "contacts") MESSAGE else CONTACTS
            entry(button(switch), side + size, size)
            if (canSearch) {
                val art = asset("tab.search") ?: asset("titleBar.search") ?: SearchGlyph(iris, density)
                val search = icon(art).apply {
                    qqSupportOperationArt(theme.qqHomePanelColor(), iconPlateHue)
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
            // Rrine's original discs occupy a smaller fraction of their bitmap than Hana/Ocha's.
            val channelSize = (innerSize * .75f / .792f).roundToInt()
            entry(button(CHANNEL, channelDiscSize = channelSize), side + size * 2, 0)
            addControl(channelSize, onDisc = true)?.let { entry(it, side + size * 2, size) }
        } else {
            stack.forEachIndexed { index, item ->
                val control = if (item == CHANNEL) button(CHANNEL, channelDiscSize = innerSize) else button(item)
                entry(control, side, size * (stack.size - index) + gap)
            }
            addControl(innerSize, onDisc = true)?.let { entry(it, side, size * (stack.size + 1) + gap) }
        }
        return true
    }

    private fun flan(): Boolean {
        val size = dp(80)
        // The source's raised launcher covers the centered inactive-groups label in Contacts.
        val bottom = if (page == "contacts") 0 else dp(30)
        val opener = asset("tab.expandFlan") ?: asset("tab.expand") ?: return false
        launcher = icon(opener).apply {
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
        val background = custom ?: ColorDrawable(Color.argb(238, Color.red(paper), Color.green(paper), Color.blue(paper)))
        if (dark && custom != null) background.colorFilter = LightingColorFilter(paper, 0)
        flanBackdrop = View(context).also { backdrop ->
            backdrop.background = background
            backdrop.setOnClickListener { setExpanded(false) }
            backdrop.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            sheet.addView(backdrop, LayoutParams(-1, -1))
        }
        val textColor = menu?.textColor?.normal?.argb ?: if (dark) 0xfff3f1f6.toInt() else 0xff666666.toInt()
        fun menuRow(topFromBottom: Int, rowHeight: Int, buttonHeight: Int, entries: List<FlanItem>, equalWidth: Boolean) {
            val row = LinearLayout(context).apply {
                gravity = Gravity.TOP
                clipChildren = false
                setPadding(dp(10), 0, dp(10), 0)
            }
            sheet.addView(row, LayoutParams(-1, dp(rowHeight), Gravity.BOTTOM).apply {
                bottomMargin = dp(topFromBottom)
            })
            for ((index, entry) in entries.withIndex()) {
                if (!equalWidth) row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                val center = dp(10) + ((fullWidth - dp(20)) * (index + .5f) / entries.size).roundToInt()
                val labelY = fullHeight - dp(topFromBottom + rowHeight) + dp(110)
                val surface = background.colorAt(fullWidth, fullHeight, center, labelY,
                    if (dark) Color.WHITE else Color.BLACK)
                val requested = if (entry.selected) accent else textColor
                val readable = ColorContrast.adjust(ThemeColor(requested), surface, 4.5)?.argb
                    ?: qqReadableColor(requested, surface.argb)
                val item = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    val candidate = entry.art.apply {
                        val image = this as? ImageView ?: (this as? FrameLayout)?.getChildAt(0) as? ImageView
                        image?.qqSupportOperationArt(surface.argb, iconPlateHue)
                        isClickable = false
                        isFocusable = false
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    }
                    addView(candidate, LinearLayout.LayoutParams(dp(50), dp(50)))
                    addView(TextView(context).apply {
                        text = entry.caption
                        textSize = 12f
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setTextColor(readable)
                    }, LinearLayout.LayoutParams(-1, dp(30)))
                    isFocusable = true
                    isSelected = entry.selected
                    setOnClickListener { entry.open() }
                    val label = "QQ ${entry.label}"
                    if (entry.destination == null) contentDescription = label
                    else bindUnreadLabel(this, entry.destination, label)
                }
                val params = if (equalWidth) LinearLayout.LayoutParams(0, dp(buttonHeight), 1f)
                    else LinearLayout.LayoutParams(dp(50), dp(buttonHeight))
                row.addView(item, params)
                flanItems += item
            }
            if (!equalWidth) row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        }
        fun tab(destination: QqTabDestination) = FlanItem(destination.label,
            if (destination == SPACE) "空间" else destination.label, button(destination), destination.page == page,
            destination = destination, open = { deliver(destination) })
        fun shortcut(kind: QqFlanShortcut): FlanItem? {
            val activity = context as? Activity ?: return null
            val route = kind.route(activity) ?: return null
            val drawable = asset(kind.icon) ?: qqFlanBaseIcon(resources, kind.slot) ?: return null
            return FlanItem(kind.label, kind.label, icon(drawable), selected = false, open = {
                setExpanded(false)
                // The scanner uses this time to measure the transition into its activity.
                if (kind == QqFlanShortcut.SCAN) route.intent.putExtra("start_time", System.currentTimeMillis())
                route.open(activity)
            })
        }
        menuRow(290, 120, 90,
            listOfNotNull(shortcut(QqFlanShortcut.SCAN), tab(CHANNEL), shortcut(QqFlanShortcut.MODULE),
                shortcut(QqFlanShortcut.SETTINGS)), equalWidth = true)
        val bottom = listOf(MESSAGE, CONTACTS, SPACE).map(::tab)
        val add = addControl(dp(50), onDisc = false)?.let { control ->
            FlanItem("添加", "添加", control, selected = false, open = ::deliverAdd)
        }
        menuRow(10, 280, 80, bottom + listOfNotNull(add), equalWidth = false)
        return sheet
    }

    private data class FlanItem(
        val label: String, val caption: String, val art: View, val selected: Boolean,
        val destination: QqTabDestination? = null, val open: () -> Unit,
    )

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
                (drawable as? BitmapDrawable)?.bitmap?.let { NinePatchFactory.createFitted(it, autoNinePatch = true) } ?: drawable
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
        for ((index, destination) in stock.withIndex()) {
            val cell = FrameLayout(context)
            bar.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
            val control = button(destination).apply {
                tooltipText = if (openAdd == null) "长按显示 QQ 标签" else "长按显示 QQ 标签与快捷入口"
                setOnLongClickListener {
                    togglePicker(height + bottom)
                    true
                }
            }
            cell.addView(control, LayoutParams(size, size, Gravity.CENTER))
            val art = control.getChildAt(0) as ImageView
            val artwork = railArtwork(art.drawable, size)
            val x = padding + ((width - 2 * padding) * (index + .5f) / stock.size).toInt()
            val underlay = if (dark) Color.WHITE else Color.BLACK
            if (!dark) artwork.pigment?.let { pigment ->
                val surface = railSurface.colorAt(width, height, x, height / 2, underlay)
                if (ColorContrast.ratio(pigment, surface) < 3.0) {
                    val backing = qqReadableColor(surface.argb, pigment.argb, 3.4)
                    val margin = dp(6)
                    // Leave the selection dot below the artwork's supporting plate.
                    val bottom = maxOf(margin, size - artwork.bottom - dp(3))
                    control.background = android.graphics.drawable.InsetDrawable(rounded(backing, size),
                        margin, margin, margin, bottom)
                    control.setPadding(0, 0, 0, 0)
                }
            }
            if (control.isSelected) {
                val dotSize = dp(6)
                val requestedTop = (height - size) / 2 + artwork.bottom + dp(6)
                val dotTop = minOf(requestedTop, height - dotSize)
                control.translationY = (dotTop - requestedTop).toFloat()
                // Measure translucent rails over the backing that gives the dot the least contrast in this mode.
                val surface = railSurface.colorAt(width, height, x, dotTop + dotSize / 2, underlay)
                val color = railDotColor(artwork.pigment ?: primary, surface)
                cell.addView(View(context).apply {
                    tag = "qq-navigation-selected-dot"
                    background = rounded(color.argb, 3)
                }, LayoutParams(dotSize, dotSize, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                    topMargin = dotTop
                })
            }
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
            val entry = button(destination).apply {
                bindUnreadLabel(this, destination, "QQ 标签：${destination.label}")
                setOnClickListener { deliver(destination, nativeOnly = true) }
            }
            row.addView(entry, LinearLayout.LayoutParams(size, size))
        }
        addControl(size, onDisc = false)?.let { row.addView(it, LinearLayout.LayoutParams(size, size)) }
        addView(row, LayoutParams(row.childCount * size + dp(16), dp(56), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = baseline + dp(6)
        })
        railPicker = row
    }

    private fun closeMenu() {
        setExpanded(false)
        railPicker?.let(::removeView)
        railPicker = null
    }

    private fun deliver(destination: QqTabDestination, nativeOnly: Boolean = false) {
        closeMenu()
        if (!nativeOnly && destination == SPACE && openSpace()) return
        select(destination)
    }

    private fun deliverAdd() {
        closeMenu()
        openAdd?.invoke()
    }

    private fun addControl(size: Int, onDisc: Boolean): ImageView? = openAdd?.let {
        icon(qqHomeAddIcon(size, onDisc, flan = module == "scarlet", iconPlateHue)).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = "添加"
            isFocusable = true
            setOnClickListener { deliverAdd() }
        }
    }

    fun setExpanded(open: Boolean, animate: Boolean = true) {
        if (launcher == null || expanded == open) return
        expanded = open
        launcher?.contentDescription = if (open) "收起快捷导航" else "展开快捷导航"
        if (module == "scarlet") {
            showFlanMenu(open, animate)
            return
        }
        val source = launcher ?: return
        flying.forEachIndexed { index, entry ->
            entry.animate().cancel()
            val channel = entry.contentDescription?.toString()?.substringBefore('，') == CHANNEL.label
            val direction = if (module == "rrine" && !channel) -1 else 1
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
            if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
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

    private fun showFlanMenu(open: Boolean, animate: Boolean) {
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
            if (animate && ValueAnimator.areAnimatorsEnabled()) {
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
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            backdrop.animate().alpha(if (open) 1f else 0f).setDuration(300).start()
        } else {
            backdrop.alpha = if (open) 1f else 0f
            if (!open) sheet.visibility = INVISIBLE
        }
    }

    private fun button(destination: QqTabDestination, channelDiscSize: Int? = null): FrameLayout {
        val selected = page == destination.page
        val drawable = if (destination == CHANNEL) qqChannelIcon(channelDiscSize ?: dp(50), onDisc = channelDiscSize != null)
            else checkNotNull(destinationArt(destination))
        val art = icon(drawable).apply {
            if (destination == CHANNEL) scaleType = ImageView.ScaleType.CENTER_INSIDE
            else if (module in setOf("hana", "ocha", "rrine")) {
                qqSupportOperationArt(theme.qqHomePanelColor(), iconPlateHue)
            }
        }
        return FrameLayout(context).apply {
            bindUnreadLabel(this, destination, destination.label)
            isFocusable = true
            isSelected = selected
            addView(art, LayoutParams(-1, -1))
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

    private fun destinationArt(destination: QqTabDestination): Drawable? {
        val selected = page == destination.page
        val state = if (selected) VisualState.SELECTED else VisualState.NORMAL
        val fallback = if (selected) VisualState.NORMAL else VisualState.SELECTED
        return artKeys(destination).firstNotNullOfOrNull { key -> asset(key, state) ?: asset(key, fallback) }
    }

    private fun asset(key: String, state: VisualState = VisualState.NORMAL): Drawable? {
        val file = (theme.model.icons[key]?.forState(state) as? IconSpec.Image)?.src ?: return null
        return runtime.image(this, file)?.takeIf { it.bitmap.hasVisiblePixels() }
    }

    private fun backdrop(ref: io.github.kazewwk.kmeext.theme.model.AssetRef?): Drawable? {
        val value = ref ?: return null
        val assets = runtime.assets() ?: return null
        val path = assets.render.path(assets.resolve(value)) ?: return null
        val bitmap = assets.render.source.open(path)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false })
        } ?: return null
        return NinePatchFactory.createFitted(bitmap, autoNinePatch = true) ?: BitmapDrawable(resources, bitmap)
    }

    private data class RailArtwork(val bottom: Int, val pigment: ThemeColor?)

    private fun railArtwork(drawable: Drawable, size: Int): RailArtwork {
        val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        val scale = size.toFloat() / maxOf(width, height)
        val left = ((size - width * scale) / 2).roundToInt()
        val top = ((size - height * scale) / 2).roundToInt()
        return try {
            drawable.paintAt(Canvas(image), Rect(left, top, size - left, size - top))
            val row = IntArray(size)
            val pigments = mutableMapOf<Int, Int>()
            var bottom = 0
            for (y in 0 until size) {
                image.getPixels(row, 0, size, 0, y, size, 1)
                for (pixel in row) {
                    val alpha = Color.alpha(pixel)
                    if (alpha >= 128) bottom = y + 1
                    if (alpha < 220) continue
                    val red = Color.red(pixel)
                    val green = Color.green(pixel)
                    val blue = Color.blue(pixel)
                    if (maxOf(red, green, blue) - minOf(red, green, blue) < 16) continue
                    // Ignore nearly neutral plates and shadows when choosing the icon's pigment.
                    val opaque = pixel or Color.BLACK
                    pigments[opaque] = (pigments[opaque] ?: 0) + 1
                }
            }
            RailArtwork(if (bottom == 0) size else bottom, pigments.maxByOrNull { it.value }?.key?.let(::ThemeColor))
        } finally {
            image.recycle()
        }
    }

    private fun railDotColor(pigment: ThemeColor, surface: ThemeColor): ThemeColor {
        // A translucent rail blends with different wallpaper pixels across the dot.
        val minimum = 3.2
        if (ColorContrast.ratio(pigment, surface) >= minimum) return pigment
        val preferred = if (dark) Color.WHITE else Color.BLACK
        val endpoint = if (ColorContrast.ratio(ThemeColor(preferred), surface) >= minimum) preferred
            else if (dark) Color.BLACK else Color.WHITE
        var low = 0f
        var high = 1f
        repeat(12) {
            val fraction = (low + high) / 2f
            val candidate = ThemeColor(ColorUtils.blendARGB(pigment.argb, endpoint, fraction))
            if (ColorContrast.ratio(candidate, surface) >= minimum) high = fraction else low = fraction
        }
        // Blending with black or white shifts brightness while preserving the pigment's hue.
        return ThemeColor(ColorUtils.blendARGB(pigment.argb, endpoint, high))
    }

    private fun Drawable.colorAt(width: Int, height: Int, x: Int, y: Int, underlay: Int): ThemeColor {
        val sample = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        return try {
            sample.eraseColor(underlay)
            val canvas = Canvas(sample).apply { translate(-x.toFloat(), -y.toFloat()) }
            paintAt(canvas, Rect(0, 0, width, height))
            ThemeColor(sample.getPixel(0, 0))
        } finally {
            sample.recycle()
        }
    }

    private fun Drawable.paintAt(canvas: Canvas, area: Rect) {
        val previousBounds = copyBounds()
        bounds = area
        try {
            draw(canvas)
        } finally {
            bounds = previousBounds
        }
    }

    private fun icon(drawable: Drawable) = ImageView(context).apply {
        setImageDrawable(drawable.qqReadableOperationPlate(resources, iconPlateHue))
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * density).roundToInt()

    private fun atBottom(view: View, width: Int, height: Int, side: Int, bottom: Int) {
        addView(view, LayoutParams(width, height, Gravity.RIGHT or Gravity.BOTTOM).apply {
            rightMargin = side
            bottomMargin = bottom
        })
    }

    private class SearchGlyph(color: Int, private val density: Float) : Drawable() {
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
            val center = 2.7f * density
            canvas.drawCircle(x - center, y - center, 5.5f * density, paint)
            canvas.drawLine(x + center, y + center, x + 8 * density, y + 8 * density, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated by Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}

internal fun qqFlanBaseIcon(resources: Resources, slot: String): Drawable? =
    QqKmeerNavigationView::class.java.getResourceAsStream("/kmeext-qq-home/home_popmenu_ico_$slot.qhd.png")
        ?.use { BitmapFactory.decodeStream(it) }?.let { BitmapDrawable(resources, it) }

private val qqChannelPaths by lazy {
    qqFilledSvgPaths("/kmeext-qq-home/home_popmenu_ico_channel.svg")
}

internal fun qqFilledSvgPaths(resource: String): List<Pair<Path, Int>> =
    checkNotNull(QqKmeerNavigationView::class.java.getResourceAsStream(resource)) { resource }.use {
        val parser = Xml.newPullParser().apply { setInput(it, "UTF-8") }
        buildList {
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "path") {
                    val path = checkNotNull(PathParser.createPathFromPathData(parser.getAttributeValue(null, "d")))
                    val color = Color.parseColor(parser.getAttributeValue(null, "fill"))
                    val alpha = parser.getAttributeValue(null, "fill-opacity")?.toFloat() ?: 1f
                    add(path to ((color and 0x00ffffff) or ((Color.alpha(color) * alpha).roundToInt() shl 24)))
                }
            }
        }
    }

internal fun qqChannelIcon(size: Int, onDisc: Boolean = false): Drawable =
    navigationGlyph(size, onDisc, qqChannelPaths.withReadableFill())

private val qqHomeAddPaths = listOf(
    checkNotNull(PathParser.createPathFromPathData(
        "M22 12 Q22 10 25 10 Q28 10 28 12 V22 H38 Q40 22 40 25 Q40 28 38 28 H28 V38 Q28 40 25 40 Q22 40 22 38 V28 H12 Q10 28 10 25 Q10 22 12 22 H22 Z"
    )) to 0xffed9ab4.toInt(),
)

private val qqFlanAddPaths: List<Pair<Path, Int>> by lazy {
    val background = checkNotNull(PathParser.createPathFromPathData(
        "M16 8 Q13 8 11 11 L5 21 Q3 25 5 29 L11 39 Q13 42 16 42 H34 Q37 42 39 39 L45 29 Q47 25 45 21 L39 11 Q37 8 34 8 Z"
    ))
    val mark = Path(qqHomeAddPaths.single().first).apply {
        transform(android.graphics.Matrix().apply { setScale(.65f, .65f, 25f, 25f) })
    }
    listOf(background to 0xffed9ab4.toInt(), mark to Color.WHITE)
}

private fun List<Pair<Path, Int>>.withReadableFill(): List<Pair<Path, Int>> =
    mapIndexed { index, (path, color) -> path to if (index == 0) qqReadableColor(color, Color.WHITE, 3.6) else color }

private fun qqHomeAddIcon(size: Int, onDisc: Boolean, flan: Boolean, panel: Int): Drawable {
    val paths = if (flan) qqFlanAddPaths.withReadableFill() else qqHomeAddPaths
    val disc = qqReadableColor(panel, qqHomeAddPaths.single().second, 3.6)
    return navigationGlyph(size, onDisc, paths, disc)
}

internal fun navigationGlyph(
    size: Int, onDisc: Boolean, paths: List<Pair<Path, Int>>, discColor: Int = Color.WHITE,
): Drawable = object : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    // The floating tab bitmaps have a white disc and a soft black shadow inside their transparent margins.
    private val discShadow = if (onDisc) Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(25f, 25f, 25f, intArrayOf(0x0a000000, 0x0a000000, 0x02000000, Color.TRANSPARENT),
            floatArrayOf(0f, .79f, .92f, 1f), Shader.TileMode.CLAMP)
    } else null
    private var opacity = 255

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size

    override fun draw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 50f, bounds.height() / 50f)
        if (discShadow != null) {
            discShadow.alpha = opacity
            canvas.drawCircle(25f, 25f, 25f, discShadow)
            paint.color = discColor
            paint.alpha = opacity
            canvas.drawCircle(25f, 25f, 19.8f, paint)
            canvas.scale(.54f, .54f, 25f, 25f)
        }
        for ((path, color) in paths) {
            paint.color = color
            paint.alpha = (Color.alpha(color) * opacity + 127) / 255
            canvas.drawPath(path, paint)
        }
        canvas.restoreToCount(saved)
    }

    override fun setAlpha(alpha: Int) {
        opacity = alpha
        invalidateSelf()
    }
    override fun getColorFilter(): ColorFilter? = paint.colorFilter

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        discShadow?.colorFilter = colorFilter
        invalidateSelf()
    }
    @Deprecated("Deprecated by Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
