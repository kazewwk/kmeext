// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.model.ListItemStyle
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import java.util.WeakHashMap

/** The two clock arrangements that differ from the ordinary trailing time label. */
internal class QqHomeClocks(private val geometry: QqConversationRowGeometry) {
    private data class Time(val text: String, val native: TextView? = null, val extent: Any? = null)
    private data class Clock(
        val view: View, val time: Time, val title: View?, val indentedSummary: View?, val badge: View?,
    )
    private val clocks = WeakHashMap<View, Clock>()
    private val extentOwners = WeakHashMap<View, Clock>()
    var canReplaceExtents = false

    fun ownsExtent(view: View) = extentOwners.containsKey(view)
    fun suppresses(view: View, extent: Any?) = extentOwners[view]?.let { it.time.extent === extent } == true

    fun apply(
        styler: WindowStylers, row: View, card: View, module: String, nativeTime: TextView?,
        title: View?, summary: View?, badge: View?, style: ListItemStyle?, ink: StateValue<ThemeColor>,
    ) {
        if (module != "breeze" && module != "rrine") return
        val host = card as? ViewGroup ?: return
        if (host !is FrameLayout && host !is RelativeLayout) return
        if (module == "breeze" && summary == null) return
        val time = nativeTime?.text?.toString()?.takeIf(String::isNotBlank)?.let { Time(it, native = nativeTime) }
            ?: if (canReplaceExtents) extentTime(title) else null
        val parts = if (module == "rrine") time?.text?.let(::lingTime) else null
        if (time == null || module == "rrine" && parts == null) {
            remove(row)
            return
        }

        val split = module == "rrine"
        val trailingBadge = badge?.takeIf { split && it.parent === host && it.isShown }
        val old = clocks[row]
        if (old != null && old.time == time && old.view.parent === host && old.badge === trailingBadge) {
            if (time.native != null) geometry.hide(time.native)
            return
        }
        remove(row)
        val clock = LinearLayout(host.context).apply {
            tag = "qq-kmeer-conversation-clock"
            importantForAccessibility = if (time.native != null) View.IMPORTANT_FOR_ACCESSIBILITY_YES
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            if (time.native != null) contentDescription = time.native.contentDescription ?: time.text
            gravity = Gravity.CENTER
            orientation = if (split) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        fun caption(text: String, height: Int): TextView = TextView(host.context).apply {
            this.text = text
            textSize = if (split) 13f else 15f
            gravity = Gravity.CENTER
            maxLines = 1
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            // Give the layout its original ink while the shared contrast handler binds the view.
            setTextColor(ink.normal?.argb ?: ThemeColor.BLACK.argb)
            clock.addView(this, LinearLayout.LayoutParams(-2, height))
        }
        if (parts != null) {
            val bg = style?.timeBackground
            if (bg != null) styler.background(clock, bg, fitFixedRegions = true)
            for ((index, part) in parts.withIndex()) {
                if (index == 1) clock.addView(View(host.context).apply {
                    background = styler.drawable(this, style?.timeDivider)
                    setPadding(0, 0, 0, 0)
                }, LinearLayout.LayoutParams(-1, row.dp(3)))
                val text = caption(part, row.dp(23))
                (text.layoutParams as LinearLayout.LayoutParams).apply {
                    val margin = (4.5f * row.resources.displayMetrics.density).toInt()
                    if (index == 0) topMargin = margin else bottomMargin = margin
                }
            }
        } else {
            val text = caption(time.text, -1)
            (text.layoutParams as LinearLayout.LayoutParams).marginEnd = row.dp(2)
            clock.addView(View(host.context).apply {
                background = GradientDrawable().apply {
                    setColor(text.currentTextColor)
                    cornerRadius = row.dp(7).toFloat()
                }
            }, LinearLayout.LayoutParams(row.dp(14), row.dp(14)))
            val metrics = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            clock.measure(metrics, View.MeasureSpec.makeMeasureSpec(row.dp(28), View.MeasureSpec.EXACTLY))
            geometry.prependIcon(checkNotNull(summary), clock.measuredWidth)
        }
        val height = row.dp(if (split) 58 else 28)
        val width = if (split) row.dp(30) else ViewGroup.LayoutParams.WRAP_CONTENT
        val params = when (host) {
            is FrameLayout -> FrameLayout.LayoutParams(width, height).apply {
                gravity = if (split) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.START or Gravity.TOP
                if (split) marginEnd = row.dp(24) else {
                    topMargin = row.dp(40)
                    marginStart = row.dp(82)
                }
            }
            else -> RelativeLayout.LayoutParams(width, height).apply {
                if (split) {
                    addRule(RelativeLayout.ALIGN_PARENT_END)
                    addRule(RelativeLayout.CENTER_VERTICAL)
                    marginEnd = row.dp(24)
                } else {
                    addRule(RelativeLayout.ALIGN_PARENT_START)
                    addRule(RelativeLayout.ALIGN_PARENT_TOP)
                    topMargin = row.dp(40)
                    marginStart = row.dp(82)
                }
            }
        }
        host.addView(clock, params)
        clock.tree().filterIsInstance<TextView>().forEach { styler.kmeerText(it, ink, minimumRatio = 4.7) }
        time.native?.let(geometry::hide)
        if (split) {
            title?.let { geometry.reserveSummary(it, row.dp(54)) }
            val end = trailingBadge?.let { geometry.moveTrailingBadge(it, row.dp(58)) } ?: row.dp(54)
            summary?.let { geometry.reserveSummary(it, end + if (trailingBadge != null) row.dp(4) else 0) }
        }
        val binding = Clock(clock, time, title, summary.takeUnless { split }, trailingBadge)
        clocks[row] = binding
        if (time.extent != null && title != null) extentOwners[title] = binding
        styler.onVisualRestore(clock, "qq:author-clock") { if (clocks[row] === binding) remove(row) }
    }

    fun remove(row: View) {
        val clock = clocks.remove(row) ?: return
        clock.time.native?.let(geometry::restore)
        clock.badge?.let(geometry::restore)
        clock.indentedSummary?.let { geometry.prependIcon(it, 0) }
        clock.title?.let(extentOwners::remove)
        (clock.view.parent as? ViewGroup)?.removeView(clock.view)
    }

    fun remove(activity: Activity) =
        clocks.keys.toList().filter { it.context.activity() === activity }.forEach(::remove)

    private fun extentTime(title: View?): Time? =
        (QqReflect.read(title, "mExtendTexts") as? Array<*>)?.take(2)?.firstNotNullOfOrNull { entry ->
            (QqReflect.read(entry, "mText") as? String)?.takeIf { lingTime(it) != null }?.let { Time(it, extent = entry) }
        }

    private fun lingTime(text: String): List<String>? = when {
        text.startsWith("昨天") -> listOf("昨", "天")
        slashDate.matches(text) -> listOf("昔", "日")
        text.startsWith("星期") -> "日一二三四五六".indexOf(text.getOrNull(2) ?: ' ').takeIf { it >= 0 }
            ?.let { listOf("日月火水木金土"[it].toString(), "曜") }
        else -> timePattern.matchEntire(text.trim())?.let {
            listOf(it.groupValues[1].padStart(2, '0'), it.groupValues[2])
        }
    }

    private companion object {
        val timePattern = Regex("([0-9]{1,2}):([0-9]{2})")
        val slashDate = Regex("[0-9]{1,4}/[0-9]{1,2}(/[0-9]{1,2})?")
    }
}
