// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

/** Pixel bounds of the static Kmeer home preview, independent of the converted theme geometry. */
internal class KmeerHomeReferenceGeometry(
    val module: String,
    val preset: Int,
    val width: Int,
    val statusBar: Int,
    private val density: Float,
    setting: (String) -> String?,
) {
    private fun dp(value: Int) = (value * density).toInt()

    val spacer = when (module) {
        "hana" -> 160 to "f"
        "amai" -> 190 to "s"
        "scarlet" -> 60 to "fl"
        "breeze" -> 10 to "b"
        else -> 0 to ""
    }.let { (base, suffix) ->
        val percent = setting("top_h_size_$suffix")?.toIntOrNull() ?: 100
        val override = setting("home_top_height")?.toIntOrNull()?.takeIf { suffix.isNotEmpty() }
        dp(((override ?: base) / 100f * percent).toInt().coerceAtLeast(0))
    }
    private val topMargin = dp(setting("home_list_top_margin")?.toIntOrNull() ?: 0)
    private val bottomMargin = dp(setting("home_list_bottom_margin")?.toIntOrNull() ?: 0)
    private val flanExtra = dp(25 + (setting("flan_home_list_h_fix")?.toIntOrNull() ?: 0))

    // C1967.setHomeData / m4123 and the first/last item decoration from C1971.
    val viewportTop = statusBar + dp(10) + spacer + when (module) {
        "hana" -> dp(70) + topMargin
        "usagi" -> dp(55)
        "ocha" -> dp(70)
        "breeze" -> dp(30) + dp(25 + (setting("ccon_home_list_h_fix")?.toIntOrNull() ?: 0))
        "scarlet" -> if (preset == 1) dp(150) + flanExtra + topMargin
            else dp(15) + flanExtra + topMargin + (width / 2.5f).toInt()
        "rrine" -> dp(95)
        "amai" -> dp(80) + topMargin
        else -> 0
    }
    val viewportInset = dp(setting("home_lr_margin")?.toIntOrNull() ?: 0)
    val viewportBottom = dp(94) + when (module) {
        "hana" -> bottomMargin
        "usagi" -> dp(90)
        "ocha" -> -dp(40)
        "scarlet" -> bottomMargin + if (preset == 1) dp(10) else 0
        "rrine" -> dp(110)
        "amai" -> bottomMargin + dp(60)
        else -> 0
    }
    val firstItemTop = dp(when (module) {
        "hana" -> 10
        "usagi", "rrine" -> 5
        "scarlet" -> if (preset == 1) 2 else 20
        "amai" -> 8
        else -> 2
    })
    val lastItemBottom = dp(when (module) {
        "hana" -> 120
        "usagi", "rrine" -> 20
        "ocha" -> 160
        "amai" -> 50
        else -> 110
    })
    val fadeTop = setting("fad_home_top")?.toFloatOrNull() ?: 40f
    val fadeBottom = setting("fad_home_bottom")?.toFloatOrNull() ?: if (module == "rrine") 40f else 120f

    val folded = module in setOf("usagi", "ocha", "rrine") && setting("h_fold") !in setOf("false", "0")
    val cutSize = setting("cut_size")?.toIntOrNull()?.takeIf { it in 3..6 } ?: 5
    val controlStrip = if (module == "ocha") dp(40) else 0
    val foldedHeight = dp(5) + cutSize * dp(80) + dp(2) + controlStrip

    // NTHomeBG: the top card, page card and foreground occupy separate layers.
    val topCardTop = if (module == "scarlet" && preset == 1) dp(110) + spacer else null
    val pageCardTop = when (module) {
        "hana" -> statusBar + dp(70) + spacer
        "scarlet" -> topCardTop?.plus(dp(70)) ?: (dp(119) + width / 8 + spacer)
        "amai" -> statusBar + spacer
        "rrine" -> 0
        else -> null
    }
    val pageCardInset = if (module == "amai") dp(5) else 0
    val pageForegroundTop = if (module == "amai") pageCardTop?.plus(dp(80)) else null
    val flanHeaderTop = dp(if (preset == 1) 127 else 120) + spacer
}
