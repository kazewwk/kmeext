package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import org.junit.Assert.assertTrue
import kotlin.math.abs

/** Compare solid stroke pixels against a matching render without those strokes. */
internal object WechatChromeRenderCheck {
    data class Contrast(val minimum: Double, val maximum: Double)

    fun verify(
        scene: Wechat3220Scene, decor: View, foreground: Bitmap, iconInk: Map<View, Int> = emptyMap(),
    ): Map<View, Contrast> {
        val views = WechatViews { null }
        val targets = linkedMapOf<View, Double>()
        val field = if (scene.page == "chat") views.footer(decor)?.let { footer ->
            for (icon in views.inputIcons(footer)) targets[icon.view] = 3.0
            views.edit(footer)?.also { targets[it] = 4.5 }
        } else {
            for (item in views.tabItems(scene.tabs)) {
                targets[item.icon] = 3.0
                item.label?.let { targets[it] = 4.5 }
            }
            null
        }
        assertTrue("No footer/tab controls found", targets.isNotEmpty())
        val clean = Bitmap.createBitmap(foreground.width, foreground.height, Bitmap.Config.ARGB_8888)
        val alphas = targets.keys.filterNot { it is EditText }.associateWith(View::getAlpha)
        val textColors = field?.textColors
        val hintColors = field?.hintTextColors
        try {
            alphas.keys.forEach { it.alpha = 0f }
            field?.setTextColor(Color.TRANSPARENT)
            field?.setHintTextColor(Color.TRANSPARENT)
            decor.draw(Canvas(clean))
        } finally {
            alphas.forEach { (view, alpha) -> view.alpha = alpha }
            if (textColors != null) field.setTextColor(textColors)
            if (hintColors != null) field.setHintTextColor(hintColors)
        }
        val measured = linkedMapOf<View, Contrast>()
        try {
            for ((view, minimum) in targets) {
                val point = IntArray(2).also(view::getLocationInWindow)
                val left = point[0].coerceIn(0, foreground.width)
                val top = point[1].coerceIn(0, foreground.height)
                val right = (point[0] + view.width).coerceIn(left, foreground.width)
                val bottom = (point[1] + view.height).coerceIn(top, foreground.height)
                val strokes = mutableMapOf<Int, Int>()
                for (y in top until bottom) for (x in left until right) {
                    val ink = foreground.getPixel(x, y)
                    val background = clean.getPixel(x, y)
                    if (difference(ink, background) > 36) strokes.merge(ink, 1, Int::plus)
                }
                val solid = (view as? TextView)?.let {
                    if (it is EditText && it.text.isEmpty()) it.currentHintTextColor else it.currentTextColor
                } ?: iconInk[view] ?: strokes.maxByOrNull { it.value }?.key
                val label = (view as? TextView)?.let { it.text.ifBlank { (it as? EditText)?.hint ?: "" } }
                    ?: view.contentDescription ?: view.javaClass.simpleName
                assertTrue("No drawn strokes for $label", solid != null)
                var count = 0
                var ratio = Double.POSITIVE_INFINITY
                var strongest = 0.0
                var sample = ""
                for (y in top until bottom) for (x in left until right) {
                    val ink = foreground.getPixel(x, y)
                    val background = clean.getPixel(x, y)
                    if (difference(ink, solid!!) <= 5 && difference(ink, background) > 36) {
                        val value = ColorUtils.calculateContrast(ink, background)
                        strongest = maxOf(strongest, value)
                        if (value < ratio) {
                            ratio = value
                            sample = "at ($x,$y), ink=#${ink.toUInt().toString(16)}, backdrop=#${background.toUInt().toString(16)}"
                        }
                        count++
                    }
                }
                assertTrue("Too few solid stroke pixels for $label: $count, expected #${solid!!.toUInt().toString(16)}, " +
                    "observed ${strokes.entries.sortedByDescending { it.value }.take(3).map { it.key.toUInt().toString(16) }}",
                    count >= 3)
                println("$label rendered at $ratio:1 (required $minimum:1)")
                assertTrue("$label rendered at $ratio:1 $sample, expected $minimum:1", ratio >= minimum)
                measured[view] = Contrast(ratio, strongest)
            }
        } finally {
            clean.recycle()
        }
        return measured
    }

    private fun difference(a: Int, b: Int): Int = maxOf(
        abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)),
    )
}
