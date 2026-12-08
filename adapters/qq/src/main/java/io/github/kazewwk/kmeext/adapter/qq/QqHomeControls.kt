// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.view.animation.AnticipateInterpolator
import android.view.animation.OvershootInterpolator
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.util.WeakHashMap
import kotlin.math.pow
import kotlin.math.roundToInt

internal class QqFoldPreference(prefs: SharedPreferences, module: String?, scope: String? = null) {
    private val prefs = prefs
    private val key = listOfNotNull(module ?: "qq", scope).joinToString(":")
    fun folded(default: Boolean) = prefs.getBoolean(key, default)
    fun setFolded(value: Boolean) { prefs.edit().putBoolean(key, value).apply() }
}

internal fun foldedHeightDp(layout: LayoutSpec): Float? = layout.collapsedListHeight?.let {
    // Old Ocha bases saved the row portion only. New imports include the 40 dp strip.
    it + if (layout.kmeerModule == "ocha" && layout.foldControlHeight == null) 40f else 0f
}

// The NT home controller reads h_fold with a true default for rabbit, tea and ling.
internal fun LayoutSpec?.qqFoldedByDefault(): Boolean =
    this?.foldedByDefault ?: (this?.kmeerModule in setOf("usagi", "ocha", "rrine"))

internal fun String?.qqHasKmeerFold() = this in setOf("usagi", "ocha", "rrine")

internal class QqHomeControls(private val runtime: QqRuntime) {
    private class HomeFold(
        val control: ImageView, val host: FrameLayout, val list: View, val module: String,
    ) {
        var folded = true
        var icon: IconSpec? = null
        var theme: ThemeView? = null
        var artwork: Drawable? = null
        var motion: FoldMotion? = null
    }

    private class FoldMotion(val start: Int, val end: Int, val beginsAt: Long, val easing: TimeInterpolator) {
        val finishesAt = beginsAt + 330
        fun height(now: Long): Int {
            val progress = ((now - beginsAt) / 330f).coerceIn(0f, 1f)
            return (start + (end - start) * easing.getInterpolation(progress)).roundToInt()
        }
    }

    private val homeFolds = WeakHashMap<Activity, HomeFold>()

    fun kmeerFoldedHeight(
        activity: Activity, signals: QqViewSignals, theme: ThemeView, module: String, rows: Int,
        initial: Boolean, initialOverride: Boolean?, viewportTop: Int, viewportBottom: Int,
    ): Int? {
        val host = signals.content as? FrameLayout ?: return null
        val list = signals.homeList ?: return null
        removeLegacyFold(activity)
        if (!runtime.allowsWallpaper(activity) || signals.twoLevelOpen || !list.isShown ||
            viewportBottom <= viewportTop || host.width == 0) {
            removeHomeFold(activity)
            return null
        }
        fun dp(value: Int) = dp(host, value.toFloat())
        val preference = QqFoldPreference(runtime.ctx.app.getSharedPreferences("kmeext_qq_home_fold", 0),
            module, initialOverride?.toString())
        val folded = preference.folded(initial)
        val icons = theme.model.icons
        val icon = when (module) {
            "ocha" -> icons[if (folded) "list.expand" else "list.collapse"]
            "rrine" -> icons["list.expandBottom"]
            else -> icons["homeHeader.fold"]
        }
        val existing = homeFolds[activity]
        val matches = existing?.let { it.host === host && it.list === list && it.module == module } == true
        val artwork = if (matches && existing.icon == icon && existing.theme == theme) existing.artwork
            else asset(host, icon)?.let { if (theme.dark) it else readableFoldArt(host, it) }
        if (artwork == null) {
            removeHomeFold(activity)
            return null
        }

        val fold = if (matches) checkNotNull(existing) else {
            removeHomeFold(activity)
            HomeFold(ImageView(host.context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                isFocusable = true
                tag = "kmeext.qq.home.fold"
            }, host, list, module).also {
                host.addView(it.control, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT))
                homeFolds[activity] = it
            }
        }
        fold.folded = folded
        if (fold.artwork !== artwork) {
            fold.control.setImageDrawable(artwork)
            fold.icon = icon
            fold.theme = theme
            fold.artwork = artwork
        }
        fold.control.contentDescription = if (folded) "展开会话列表" else "折叠会话列表"
        val height = dp(when (module) { "ocha" -> 40; "rrine" -> 30; else -> qqRabbitFoldWidth(host.width / host.resources.displayMetrics.density) })
        val width = when (module) {
            "ocha" -> (height * artwork.intrinsicWidth.toFloat() / artwork.intrinsicHeight.coerceAtLeast(1))
                .roundToInt().coerceIn(dp(42), dp(130))
            "rrine" -> dp(100)
            else -> height
        }
        val strip = if (module == "ocha") height else 0
        val reserved = if (module == "rrine") height + dp(16) else 0
        val expanded = (viewportBottom - viewportTop - strip - reserved).coerceAtLeast(1)
        // Some QQ layouts put the retained search control inside the scrolling child.
        val inlineSearch = signals.homeSearch?.takeIf { it.parents().any { parent -> parent === list } }
            ?.height ?: 0
        val collapsed = minOf(kmeerCollapsedHeight(rows, host.resources.displayMetrics.density) + inlineSearch, expanded)
        val liveHeight = fold.motion?.height(SystemClock.uptimeMillis())?.coerceIn(1, expanded)
            ?: if (folded) collapsed else expanded
        val inset = ((theme.model.layout["main"]?.listInset ?: 0f) * host.resources.displayMetrics.density).roundToInt()
        val left = when (module) {
            "ocha" -> host.width - width - dp(15) - inset
            "rrine" -> (host.width - width) / 2
            else -> host.width - width - dp(15) - dp(50) - 2 * dp(3) - dp(60)
        }
        val top = when (module) {
            "ocha" -> viewportTop
            "rrine" -> {
                val planned = viewportTop + liveHeight
                if (list.height > 0) minOf(planned, list.qqWindowY() - host.qqWindowY() + list.height) else planned
            }
            else -> host.qqStatusBarHeight() + dp(10)
        }
        val placement = fold.control.layoutParams
        if (placement.width != width || placement.height != height) {
            placement.width = width
            placement.height = height
            fold.control.layoutParams = placement
        }
        fold.control.translationX = left.toFloat()
        fold.control.translationY = (top + if (module == "usagi") (dp(60) - height) / 2 else 0).toFloat()
        if (module == "usagi") fold.control.setOnTouchListener { view, event ->
            val scale = when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> .8f
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> 1f
                else -> return@setOnTouchListener false
            }
            view.animate().scaleX(scale).scaleY(scale).setDuration(200).start()
            false
        }
        // Ling's switch moves below the list. Keep its hit target above the home
        // and navigation overlays while the viewport is being resized.
        if (module == "rrine" && host.getChildAt(host.childCount - 1) !== fold.control) fold.control.bringToFront()
        fold.control.setOnClickListener {
            if (fold.motion != null) return@setOnClickListener
            val next = !fold.folded
            preference.setFolded(next)
            val end = if (next) collapsed else expanded
            if (ValueAnimator.areAnimatorsEnabled() && liveHeight != end) animate(activity, fold, liveHeight, end, next)
            runtime.schedule(activity)
        }
        return liveHeight
    }

    private fun animate(activity: Activity, fold: HomeFold, start: Int, end: Int, closing: Boolean) {
        val motion = FoldMotion(start, end, SystemClock.uptimeMillis() + 330,
            if (closing) OvershootInterpolator() else AnticipateInterpolator())
        fold.motion = motion
        fold.control.postDelayed(object : Runnable {
            override fun run() {
                if (fold.motion !== motion) return
                val left = motion.finishesAt - SystemClock.uptimeMillis()
                if (left <= 0) fold.motion = null
                runtime.schedule(activity)
                if (left > 0) fold.control.postDelayed(this, minOf(left, 16))
            }
        }, 330)
    }

    /** Keep the authored alpha and near-neutral paper, with legible colored marks on light pages. */
    private fun readableFoldArt(view: View, drawable: Drawable): Drawable {
        if (drawable !is BitmapDrawable) return drawable
        val bitmap = drawable.bitmap
        val scale = minOf(1f, 400f / maxOf(bitmap.width, bitmap.height))
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val image = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, 0, 0, width, height)
        if (image !== bitmap) image.recycle()
        var changed = false
        for (index in pixels.indices) {
            val color = pixels[index]
            val alpha = Color.alpha(color)
            val red = Color.red(color)
            val green = Color.green(color)
            val blue = Color.blue(color)
            if (alpha == 0 || maxOf(red, green, blue) - minOf(red, green, blue) < 24) continue
            val luminance = Color.luminance(color)
            if (luminance <= .20f) continue
            val gain = (.20f / luminance).pow(1f / 2.2f)
            pixels[index] = Color.argb(alpha, (red * gain).roundToInt(), (green * gain).roundToInt(),
                (blue * gain).roundToInt())
            changed = true
        }
        if (!changed) return drawable
        val painted = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        painted.density = bitmap.density
        return BitmapDrawable(view.resources, painted)
    }

    private fun removeHomeFold(activity: Activity) {
        homeFolds.remove(activity)?.let {
            it.motion = null
            it.host.removeView(it.control)
        }
    }
    private class Fold(val button: Button, val host: FrameLayout, val list: View, val centered: Boolean)
    private data class CapsuleStyle(val surface: Int, val accent: Int, val folded: Boolean, val icon: IconSpec?)
    private data class RowBounds(val top: Int, val bottom: Int)
    private val folds = WeakHashMap<Activity, Fold>()

    fun foldedHeight(
        activity: Activity, signals: QqViewSignals, theme: ThemeView, height: Int?, initial: Boolean,
        initialOverride: Boolean?, secondary: Boolean,
    ): Int? {
        removeHomeFold(activity)
        val host = signals.content as? FrameLayout
        val list = if (secondary) signals.secondaryList else signals.homeList
        if (host == null || list == null || height == null || height <= 0) {
            removeFold(activity)
            return null
        }
        val layout = theme.model.layout["main"]
        val scope = listOfNotNull("secondary".takeIf { secondary }, initialOverride?.toString()).joinToString(":")
        val preference = QqFoldPreference(runtime.ctx.app.getSharedPreferences("kmeext_qq_home_fold", 0),
            layout?.kmeerModule, scope.takeIf(String::isNotEmpty))
        val centered = secondary || layout?.kmeerModule == "rrine"
        val fold = folds[activity]?.takeIf { it.host === host && it.list === list && it.centered == centered } ?: run {
            removeFold(activity)
            Fold(Button(activity).apply {
                isAllCaps = false
                setSingleLine()
                setPadding(dp(host, if (centered) 18f else 12f), 0, dp(host, if (centered) 18f else 12f), 0)
                compoundDrawablePadding = dp(host, 6f)
                minWidth = if (centered) dp(host, 120f) else 0
                minHeight = 0
                minimumHeight = 0
            }, host, list, centered).also {
                host.addView(it.button, if (centered) {
                    FrameLayout.LayoutParams(-2, dp(host, 48f), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                } else FrameLayout.LayoutParams(-2, dp(host, 40f), Gravity.TOP or Gravity.END))
                folds[activity] = it
            }
        }
        val folded = preference.folded(initial)
        val noun = if (secondary) "群助手" else "会话"
        val label = if (folded) "展开$noun" else "收起$noun"
        if (fold.button.text != label) fold.button.text = label
        val surface = qqChromeTint(theme) or 0xff000000.toInt()
        val accent = qqReadableColor(theme.model.color("accent")?.argb ?: 0xff9e3656.toInt(), surface)
        val iconName = if (folded) "list.expand" else "list.collapse"
        val bottomIcon = theme.model.icons["list.expandBottom"].takeIf { folded && (layout?.foldControlHeight ?: 0f) == 0f }
        val icon = if (centered) null else bottomIcon ?: theme.model.icons[iconName]
        val style = CapsuleStyle(surface, accent, folded, icon)
        if (fold.button.tag != style) {
            fold.button.tag = style
            fold.button.setTextColor(accent)
            fold.button.background = GradientDrawable().apply {
                cornerRadius = dp(host, if (centered) 24f else 20f).toFloat()
                setColor(surface)
            }
            val padding = dp(host, if (centered) 18f else 12f)
            fold.button.setPadding(padding, 0, padding, 0)
            val arrow = (asset(fold.button, icon) ?: FoldArrow(accent, folded)).apply {
                setBounds(0, 0, dp(host, 14f), dp(host, 14f))
            }
            fold.button.setCompoundDrawablesRelative(null, null, arrow, null)
        }
        fold.button.setOnClickListener {
            preference.setFolded(!folded)
            runtime.schedule(activity)
        }
        val local = IntArray(2)
        val origin = IntArray(2)
        list.getLocationInWindow(local)
        host.getLocationInWindow(origin)
        val top = local[1] - origin[1]
        val left = (local[0] - origin[0]).coerceIn(0, host.width)
        val end = (left + list.width).coerceIn(0, host.width)
        val tabTop = signals.tab?.takeIf { it.visibleOnScreen() || QqRetainedTabs.isRetained(it) }?.let { bar ->
            val barLocation = IntArray(2)
            bar.getLocationInWindow(barLocation)
            barLocation[1] - origin[1]
        } ?: host.height
        val buttonHeight = dp(host, if (centered) 48f else 40f)
        val strip = layout?.foldControlHeight ?: if (layout?.kmeerModule == "ocha") 40f else 0f
        val topStrip = !centered && strip > 0f
        val gap = dp(host, 6f)
        val reserve = if (topStrip) 0 else buttonHeight + gap
        val space = (tabTop - top - reserve).coerceAtLeast(0)
        if (space == 0) {
            fold.button.visibility = View.INVISIBLE
            return height.takeIf { folded }
        }
        val heightLimit = if (folded) wholeRowHeight(list, local[1], height, space)
            else space.takeUnless { topStrip }
        val buttonTop = if (topStrip) top else top + checkNotNull(heightLimit) + gap
        fold.button.translationY = buttonTop.coerceIn(0, (tabTop - buttonHeight).coerceAtLeast(0)).toFloat()
        val margin = dp(host, 15f)
        fold.button.translationX = when {
            centered -> 0f
            host.layoutDirection == View.LAYOUT_DIRECTION_RTL -> (left + margin).toFloat()
            else -> (end - host.width - margin).toFloat()
        }
        fold.button.visibility = if (signals.twoLevelOpen || !list.visibleOnScreen()) View.INVISIBLE else View.VISIBLE
        return heightLimit
    }

    private fun wholeRowHeight(list: ViewGroup, listY: Int, preferred: Int, available: Int): Int {
        val position = IntArray(2)
        val rows = list.tree { it.isQqFoldRow() }.filter { it.isQqFoldRow() && it.height > 0 }.map { row ->
            row.getLocationInWindow(position)
            val top = position[1] - listY
            RowBounds(top, top + row.height)
        }.toList()
        // QQ's title and search may be inside the viewport. Kmeer's row budget starts below them.
        val firstRow = rows.minOfOrNull { it.top }?.coerceAtLeast(0) ?: 0
        val limit = minOf(preferred + firstRow, available)
        // Let the RecyclerView attach further rows when growing, then snap a partial trailing row.
        return rows.asSequence().filter { it.top > firstRow && it.top < limit && it.bottom > limit }
            .minOfOrNull { it.top } ?: limit
    }

    private fun View.isQqFoldRow() = isType(QqFinders.SWIPE) ||
        javaClass.simpleName.endsWith("RecentContactItemLayout")

    fun hasHomeFold(activity: Activity) = homeFolds[activity]?.control?.isAttachedToWindow == true

    fun removeFold(activity: Activity) {
        removeHomeFold(activity)
        removeLegacyFold(activity)
    }

    private fun removeLegacyFold(activity: Activity) {
        folds.remove(activity)?.let { it.host.removeView(it.button) }
    }

    private fun asset(view: View, spec: IconSpec?): Drawable? =
        (spec?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }

    private class FoldArrow(color: Int, private val down: Boolean) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeCap = Paint.Cap.ROUND
        }

        override fun draw(canvas: Canvas) {
            val width = bounds.width()
            val x = bounds.exactCenterX()
            val y = bounds.exactCenterY()
            val rise = width * if (down) .16f else -.16f
            paint.strokeWidth = width * .13f
            canvas.drawLine(x - width * .3f, y - rise, x, y + rise, paint)
            canvas.drawLine(x, y + rise, x + width * .3f, y - rise, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Android drawable opacity")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun dp(view: View, value: Float) = (value * view.resources.displayMetrics.density).roundToInt()
}
