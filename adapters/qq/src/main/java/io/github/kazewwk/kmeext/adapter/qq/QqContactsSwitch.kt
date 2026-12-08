package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import java.util.WeakHashMap

internal class QqContactsSwitch {
    private val watches = WeakHashMap<Activity, Watch>()

    fun mountedBar(activity: Activity, header: View): HorizontalScrollView? =
        watches[activity]?.takeIf { it.header === header }?.bar

    fun apply(
        activity: Activity, header: View, root: FrameLayout?, bar: HorizontalScrollView?, theme: ThemeView, card: View?,
    ) {
        val existing = watches[activity]
        if (existing != null && existing.bar === bar && existing.theme == theme && existing.card === card &&
            existing.header === header && existing.root === root
        ) {
            existing.sync()
            return
        }
        restore(activity)
        if (bar != null && bar.isAttachedToWindow) watches[activity] = Watch(header, root, bar, theme, card)
    }

    fun restore(activity: Activity) {
        watches.remove(activity)?.restore()
    }

    private class Watch(
        val header: View, val root: FrameLayout?, val bar: HorizontalScrollView, val theme: ThemeView, val card: View?,
    ) {
        private var binding: Binding? = null
        private var cardInset: Int? = null
        private val observer = bar.viewTreeObserver
        private val refresh = ViewTreeObserver.OnPreDrawListener {
            sync()
            true
        }

        init {
            sync()
            observer.addOnPreDrawListener(refresh)
        }

        fun sync() {
            if (binding?.sync() == true) {
                binding?.align(root, card, findCardInset())
                return
            }
            binding?.restore()
            binding = null
            // QQ can rebuild its tab children after measuring or changing available pages.
            if (!bar.isAttachedToWindow || bar.childCount != 1) return
            val wrapper = bar.parent as? FrameLayout ?: return
            if (wrapper.childCount != 1 || wrapper.layoutParams?.height != WRAP_CONTENT) return
            val row = bar.getChildAt(0) as? LinearLayout ?: return
            if (row.orientation != LinearLayout.HORIZONTAL || row.childCount != 2) return
            val labels = (0 until row.childCount).map { row.getChildAt(it) as? TextView ?: return }
            if (!labels.isContactsPair()) return
            val selected = bar.currentContactTab() ?: return
            binding = Binding(bar, wrapper, row, labels, theme, selected).apply { align(root, card, findCardInset()) }
        }

        private fun findCardInset(): Int {
            if (cardInset == null && card != null && card.width > 0 && card.height > 0) {
                cardInset = card.paintedCardInset()
            }
            return cardInset ?: 0
        }

        fun restore() {
            (if (observer.isAlive) observer else bar.viewTreeObserver).removeOnPreDrawListener(refresh)
            binding?.restore()
        }
    }

    private class Binding(
        private val bar: HorizontalScrollView,
        private val wrapper: FrameLayout,
        private val row: LinearLayout,
        private val labels: List<TextView>,
        theme: ThemeView,
        selected: Int,
    ) {
        private val hostParent = wrapper.parent as? ViewGroup
        private val hostIndex = hostParent?.indexOfChild(wrapper) ?: -1
        private val hostLayout = wrapper.layoutParams
        private var hiddenOnScroll = false
        private val floatingLayout = FrameLayout.LayoutParams(MATCH_PARENT, bar.dp(32))
        private val barLayout = bar.layoutParams
        private val rowLayout = row.layoutParams
        private val barBackground = bar.background
        private val barWasUndrawn = bar.willNotDraw()
        private val scrollbar = bar.isHorizontalScrollBarEnabled
        private val barGeometry = QqViewGeometry(bar)
        private val images = QqDrawableOverrides()
        private val ink = QqRowColors()
        private val palette = Palette(theme)
        private val segments = labels.map { Segment(it, palette.highlight) }
        private val compactBar = FrameLayout.LayoutParams(MATCH_PARENT, bar.dp(32)).apply {
            bottomMargin = bar.dp(8)
        }
        private val compactRow = FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
        init {
            images.override(wrapper, ColorDrawable(Color.TRANSPARENT), image = false)
            images.override(row, row.roundedFill(palette.surface, 16), image = false)
            bar.background = null
            bar.setWillNotDraw(true) // QQ paints its divider and underline in onDraw.
            bar.isHorizontalScrollBarEnabled = false
            bar.layoutParams = compactBar
            row.layoutParams = compactRow
            segments.forEach { it.install() }
            show(selected)
        }

        fun align(root: FrameLayout?, card: View?, cardInset: Int) {
            val edge = bar.dp(15)
            val start = edge + cardInset
            if (bar.paddingLeft != start || bar.paddingRight != edge) {
                barGeometry.padding(bar, Rect(start, 0, edge, 0))
            }
            if (root == null || card == null || card.height <= 0 || root.height <= 0 ||
                hostParent == null || hostIndex < 0 || !hostParent.isAttachedToWindow
            ) return
            val top = card.qqWindowY() - root.qqWindowY() - bar.dp(40)
            if (top < root.qqStatusBarHeight() || top + floatingLayout.height > root.height) {
                if (wrapper.parent === root && wrapper.visibility == View.VISIBLE) {
                    wrapper.visibility = View.INVISIBLE
                    hiddenOnScroll = true
                }
                return
            }
            if (hiddenOnScroll) {
                wrapper.visibility = View.VISIBLE
                hiddenOnScroll = false
            }
            if (wrapper.parent === hostParent) {
                hostParent.removeView(wrapper)
                floatingLayout.topMargin = top
                root.addView(wrapper, floatingLayout)
            } else if (wrapper.parent === root && floatingLayout.topMargin != top) {
                floatingLayout.topMargin = top
                wrapper.layoutParams = floatingLayout
            }
        }

        private fun restorePlacement() {
            if (wrapper.layoutParams !== floatingLayout || hostParent == null) return
            (wrapper.parent as? ViewGroup)?.removeView(wrapper)
            hostParent.addView(wrapper, hostIndex.coerceIn(0, hostParent.childCount), hostLayout)
            if (hiddenOnScroll) wrapper.visibility = View.VISIBLE
            hiddenOnScroll = false
        }

        fun sync(): Boolean {
            if (!bar.isAttachedToWindow || bar.parent !== wrapper || wrapper.childCount != 1 ||
                bar.childCount != 1 || bar.getChildAt(0) !== row || row.childCount != labels.size ||
                bar.layoutParams !== compactBar || row.layoutParams !== compactRow || segments.any { !it.installed } ||
                labels.indices.any { row.getChildAt(it) !== labels[it] } || !labels.isContactsPair()
            ) return false
            val position = bar.currentContactTab() ?: return false
            show(position)
            return true
        }

        private fun show(position: Int) {
            segments.forEachIndexed { index, segment ->
                val selected = index == position
                val fill = if (selected) segment.highlight else segment.clear
                if (segment.label.background !== fill) images.override(segment.label, fill, image = false)
                val colors = if (selected) palette.active else palette.inactive
                if (segment.label.textColors != colors) ink.override(segment.label, -1, segment.label.textColors, colors)
                segment.styleTypeface(if (selected) MEDIUM else Typeface.DEFAULT)
            }
        }

        fun restore() {
            restorePlacement()
            segments.forEach { segment ->
                images.restore(segment.label)
                ink.restore(segment.label)
                segment.restore()
            }
            images.restore(row)
            images.restore(wrapper)
            if (bar.background == null) bar.background = barBackground
            if (bar.willNotDraw()) bar.setWillNotDraw(barWasUndrawn)
            bar.isHorizontalScrollBarEnabled = scrollbar
            barGeometry.restorePadding(bar)
            if (bar.layoutParams === compactBar) bar.layoutParams = barLayout
            if (row.layoutParams === compactRow) row.layoutParams = rowLayout
        }
    }

    private class Segment(val label: TextView, highlightColor: ThemeColor) {
        val clear = ColorDrawable(Color.TRANSPARENT)
        val highlight = InsetDrawable(label.roundedFill(highlightColor, 14), label.dp(2))
        private val geometry = QqViewGeometry(label)
        private val layout = label.layoutParams
        private val compactLayout = LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
        private val originalTextSize = label.textSize
        private var originalTypeface = label.typeface
        private var styledTypeface: Typeface? = null
        val installed get() = label.layoutParams === compactLayout

        fun install() {
            label.layoutParams = compactLayout
            val inset = label.dp(16)
            geometry.padding(label, Rect(inset, 0, inset, 0))
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }

        fun styleTypeface(value: Typeface) {
            if (label.typeface != styledTypeface) originalTypeface = label.typeface
            styledTypeface = value
            if (label.typeface != value) label.typeface = value
        }

        fun restore() {
            if (label.typeface == styledTypeface) label.typeface = originalTypeface
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, originalTextSize)
            geometry.restorePadding(label)
            if (installed) label.layoutParams = layout
        }
    }

    private class Palette(theme: ThemeView) {
        private val model = theme.model
        val surface = if (theme.dark) ThemeColor(theme.darkPanelColor())
            else ThemeColor(0xb8ffffff.toInt())
        private val primary = model.color("primary") ?: model.color("accent") ?: model.color("iconSelected")
            ?: ThemeColor(when (model.layout["main"]?.kmeerModule) {
                "ocha", "usagi" -> if (theme.dark) 0xfff3c49c.toInt() else 0xff785643.toInt()
                "breeze" -> if (theme.dark) 0xffa8d7ea.toInt() else 0xff276b87.toInt()
                "rrine" -> if (theme.dark) 0xffedb3cf.toInt() else 0xff864369.toInt()
                else -> if (theme.dark) 0xfff2a0b7.toInt() else 0xffa33254.toInt()
            })
        val highlight = ThemeColor.argb(41, primary.red, primary.green, primary.blue)

        // Bound the wallpaper contribution for the translucent paper and the 16% accent above it.
        private val paper = ColorContrast.composite(surface, if (theme.dark) ThemeColor.WHITE else ThemeColor.BLACK)
        val active = readable(ThemeColor(primary.argb or Color.BLACK), ColorContrast.composite(highlight, paper))
        val inactive = readable(
            model.color("textSecondary") ?: ThemeColor(if (theme.dark) 0xffc9c4d2.toInt() else 0xff56545b.toInt()), paper,
        )

        private fun readable(color: ThemeColor, background: ThemeColor): ColorStateList =
            ColorStateList.valueOf(ColorContrast.adjust(color, background, 4.7)?.argb
                ?: qqReadableColor(color.argb, background.argb))
    }

    companion object {
        private val MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        private fun List<TextView>.isContactsPair(): Boolean =
            all { it.visibility == View.VISIBLE && it.isEnabled && it.hasOnClickListeners() } &&
                count { it.text.toString().trim() == "分组" } == 1 && count { it.text.toString().trim() == "群聊" } == 1

        private fun HorizontalScrollView.currentContactTab(): Int? =
            (QqReflect.call(this, "getCurrentPosition") as? Int)?.takeIf { it in 0..1 }

        private fun View.roundedFill(color: ThemeColor, radius: Int): Drawable = GradientDrawable().apply {
            setColor(color.argb)
            cornerRadius = dp(radius).toFloat()
        }

        private fun View.paintedCardInset(): Int {
            val fill = background ?: return 0
            // The card's NinePatch can include a transparent border and a faint shadow.
            val sampleY = height / 2
            val strip = Bitmap.createBitmap(minOf(width, dp(40)), 1, Bitmap.Config.ARGB_8888)
            val saved = Rect(fill.bounds)
            try {
                fill.setBounds(0, 0, width, height)
                val canvas = Canvas(strip)
                canvas.translate(0f, -sampleY.toFloat())
                fill.draw(canvas)
                return (0 until strip.width).firstOrNull { Color.alpha(strip.getPixel(it, 0)) >= 64 } ?: 0
            } finally {
                fill.bounds = saved
                strip.recycle()
            }
        }
    }
}
