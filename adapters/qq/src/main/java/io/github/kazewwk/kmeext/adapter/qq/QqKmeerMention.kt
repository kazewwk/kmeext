// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Color
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun ThemeView.qqMentionColor(original: Int): Int? {
    val components = json["components"] as? JsonObject
    val input = components?.get("inputField") as? JsonObject
    val explicit = (input?.get("mentionColor") ?: input?.get("chat_edit_at_text_color")) as? JsonPrimitive
    return explicit?.content?.let(ThemeColor::parseOrNull)?.argb
        ?: model.components.inputField?.let { kmeerMentionAccent(original) }
        ?: model.color("link")?.argb
}

internal fun kmeerMentionAccent(color: Int): Int {
    val hsv = FloatArray(3)
    Color.colorToHSV(color, hsv)
    val (saturation, value) = when {
        hsv[2] > .8f -> .25f to .06f
        hsv[2] < .2f -> .15f to .15f
        else -> .10f to .20f
    }
    hsv[1] = (hsv[1] + saturation).coerceAtMost(1f)
    hsv[2] = (hsv[2] + value).coerceIn(0f, 1f)
    val alpha = Color.alpha(color).let { if (it < 200) it + 40 else it }
    return Color.HSVToColor(alpha, hsv)
}

internal fun recolorMention(text: SpannableString, color: Int): SpannableString = recolorMention(text) { color }

internal fun recolorMention(text: SpannableString, color: (Int) -> Int): SpannableString {
    val spans = text.getSpans(0, text.length, ForegroundColorSpan::class.java)
    if (spans.isEmpty()) return text
    val result = SpannableString(text)
    for (span in spans) {
        val start = result.getSpanStart(span)
        val end = result.getSpanEnd(span)
        val flags = result.getSpanFlags(span)
        result.removeSpan(span)
        result.setSpan(ForegroundColorSpan(color(span.foregroundColor)), start, end, flags)
    }
    return result
}
