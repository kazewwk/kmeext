package io.github.kazewwk.kmeext.adapter.wechat

import android.widget.TextView
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor

internal fun WindowStylers.styleWechatNotice(label: TextView, theme: ThemeView) {
    background(label, Background.None)
    val preferred = theme.model.tokens.colors["textSecondary"] ?: StateValue(ThemeColor(label.currentTextColor))
    kmeerText(label, preferred, minimumRatio = 4.7)
}
