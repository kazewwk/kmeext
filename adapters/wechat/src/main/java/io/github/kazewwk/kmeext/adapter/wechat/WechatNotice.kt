package io.github.kazewwk.kmeext.adapter.wechat

import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.engine.setSoftContrastShadow
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor

internal fun WindowStylers.styleWechatNotice(label: TextView, theme: ThemeView) {
    background(label, Background.None)
    val preferred = theme.model.tokens.colors["textSecondary"] ?: StateValue(ThemeColor(label.currentTextColor))
    if (theme.dark) {
        kmeerText(label, preferred, minimumRatio = 5.3)
        return
    }

    // Keep light notices readable while the illustrated chat surface is mounting.
    val surface = theme.model.color("surface") ?: theme.model.color("background") ?: ThemeColor.WHITE
    val request = preferred.normal ?: ThemeColor(label.currentTextColor)
    val opaque = ThemeColor(request.argb or (0xff shl 24))
    val ink = ColorContrast.adjust(opaque, surface, 7.0) ?: ThemeColor.BLACK
    chromeForeground(label, ink.argb)
    if (ColorContrast.ratio(ink, paintedColor(label)) < 4.7) {
        val radius = label.shadowRadius
        val dx = label.shadowDx
        val dy = label.shadowDy
        val color = label.shadowColor
        onVisualRestore(label, "wechatNoticeShadow") { (it as TextView).setShadowLayer(radius, dx, dy, color) }
        label.setSoftContrastShadow(ink.argb)
    }
}
