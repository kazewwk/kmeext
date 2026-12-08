package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.Color
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.engine.raisedDarkPanelColor
import io.github.kazewwk.kmeext.theme.ThemeView

internal fun ThemeView.qqHomePanelColor(): Int = if (dark) darkPanelColor()
    else model.color("surface")?.argb?.or(Color.BLACK) ?: qqSurfaceColor(null, false)

internal fun qqRaisedDarkCardColor(light: Int, panel: Int): Int =
    raisedDarkPanelColor(light, panel)
