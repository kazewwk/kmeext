package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

internal fun View.qqRenderedViews(): Sequence<View> = sequence {
    if (visibility != View.VISIBLE || alpha <= 0f) return@sequence
    yield(this@qqRenderedViews)
    if (this@qqRenderedViews is ViewGroup) {
        for (index in 0 until childCount) yieldAll(getChildAt(index).qqRenderedViews())
    }
}

/** Compares the photographed pane with the same frame drawn with only its text ink suppressed. */
internal fun auditQqText(file: File, pane: View, width: Int, scope: Iterable<View>) {
    val scale = width.toFloat() / pane.width
    val height = (pane.height * scale).toInt()
    val targets = scope.distinct().filterIsInstance<TextView>().filter { label ->
        label.visibleOnScreen() && label.current().first.isNotBlank() && Color.alpha(label.current().second) != 0
    }
    if (targets.isEmpty()) return
    val original = screenshotPixels(pane, width, height, scale)
    val textColors = targets.map { it.textColors to it.hintTextColors }
    val labelInk = targets.map { label ->
        val (value, color) = label.current()
        val opacity = label.parents().fold(1f) { alpha, parent -> alpha * parent.alpha }
        val alpha = (Color.alpha(color) * opacity).roundToInt().coerceIn(0, 255)
        value to ((color and 0xffffff) or (alpha shl 24))
    }
    val background = try {
        targets.forEach { label ->
            label.setTextColor(Color.TRANSPARENT)
            label.setHintTextColor(Color.TRANSPARENT)
        }
        screenshotPixels(pane, width, height, scale)
    } finally {
        targets.zip(textColors).forEach { (label, colors) ->
            label.setTextColor(colors.first)
            label.setHintTextColor(colors.second)
        }
    }
    val paneBounds = Rect()
    if (!pane.getGlobalVisibleRect(paneBounds)) return
    file.bufferedWriter().use { writer ->
        writer.appendLine("text\tsp\tcorePixels\tminimumRatio\tmissingGlyph\ttextLinesClipped")
        targets.zip(labelInk).forEach { (label, ink) ->
            val (value, color) = ink
            val visible = Rect()
            if (!label.getGlobalVisibleRect(visible)) return@forEach
            visible.offset(-paneBounds.left, -paneBounds.top)
            val area = Rect(
                (visible.left * scale).roundToInt(), (visible.top * scale).roundToInt(),
                (visible.right * scale).roundToInt(), (visible.bottom * scale).roundToInt(),
            )
            if (!area.intersect(0, 0, width, height)) return@forEach
            var count = 0
            var minimum = Double.POSITIVE_INFINITY
            for (y in area.top until area.bottom) for (x in area.left until area.right) {
                val index = y * width + x
                val before = background[index]
                val after = original[index]
                if (before == after) continue
                val expected = ColorContrast.composite(ThemeColor(color), ThemeColor(before)).argb
                if (!coreInk(after, before, expected)) continue
                count++
                minimum = minOf(minimum, ColorContrast.ratio(ThemeColor(after), ThemeColor(before)))
            }
            val missing = value.codePoints().toArray().any { code ->
                code == 0xfffd || code >= 0x2e80 && !label.paint.hasGlyph(String(Character.toChars(code)))
            }
            val layout = label.layout
            val clipped = layout != null && (layout.height > label.height -
                label.compoundPaddingTop - label.compoundPaddingBottom ||
                (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 })
            val text = value.replace('\n', ' ').replace('\t', ' ')
            val ratio = if (count > 0) "%.3f".format(Locale.ROOT, minimum) else "unobserved"
            writer.appendLine("$text\t${label.textSize / label.resources.displayMetrics.scaledDensity}\t$count\t$ratio\t$missing\t$clipped")
        }
    }
}

private fun TextView.current(): Pair<String, Int> =
    if (text.isNullOrBlank()) hint?.toString().orEmpty() to currentHintTextColor else text.toString() to currentTextColor

private fun screenshotPixels(view: View, width: Int, height: Int, scale: Float): IntArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF292D37.toInt())
        canvas.scale(scale, scale)
        view.draw(canvas)
        return IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
    } finally {
        bitmap.recycle()
    }
}

private fun coreInk(pixel: Int, background: Int, foreground: Int): Boolean {
    var projection = 0
    var length = 0
    for (shift in 0..16 step 8) {
        val back = (background shr shift) and 255
        val delta = ((foreground shr shift) and 255) - back
        projection += (((pixel shr shift) and 255) - back) * delta
        length += delta * delta
    }
    return length > 0 && projection.toDouble() / length in 0.96..1.04
}
