// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.os.Build
import android.view.View
import android.view.WindowInsets
import io.github.kazewwk.kmeext.theme.KmeerTopSpacer
import io.github.kazewwk.kmeext.theme.model.Decoration
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.KmeerHomeCard
import io.github.kazewwk.kmeext.theme.model.LayoutSpec

internal class QqKmeerHomeGeometry(
    private val layout: LayoutSpec,
    private val width: Int,
    private val density: Float,
    private val statusBar: Int,
    percent: Int?,
    imeVisible: Boolean,
) {
    private fun dp(value: Int) = (value * density).toInt()
    private val module = layout.kmeerModule
    private val wideFlan = layout.preset != 1
    val spacer = dp(KmeerTopSpacer.heightDp(layout, "main", percent, imeVisible))
    private val topMargin = dp(layout.kmeerListTopMargin)
    private val bottomMargin = dp(layout.kmeerListBottomMargin)
    private val flanExtra = dp(25) + offset()
    private fun offset() = ((layout.listOffset ?: 0f) * density).toInt()

    val viewportTop = statusBar + dp(10) + spacer + when (module) {
        "hana" -> dp(70) + topMargin + offset()
        "usagi" -> dp(55) + offset()
        "ocha" -> dp(70) + offset()
        "breeze" -> dp(55) + offset()
        "scarlet" -> if (wideFlan) dp(15) + flanExtra + topMargin + (width / 2.5f).toInt()
            else dp(150) + flanExtra + topMargin
        "rrine" -> dp(95) + offset()
        "amai" -> dp(80) + topMargin + offset()
        else -> offset()
    }
    val wideTopCardBottom = (dp(120) + spacer + (width / 2.5f).toInt()).takeIf { module == "scarlet" && wideFlan }

    val bottomReserve = dp(94) + when (module) {
        "hana" -> bottomMargin
        "usagi" -> dp(90)
        "ocha" -> -dp(40)
        "scarlet" -> bottomMargin + if (wideFlan) 0 else dp(10)
        "rrine" -> dp(110)
        "amai" -> bottomMargin + dp(60)
        else -> 0
    }
    val firstItem = dp(when (module) {
        "hana" -> 10
        "usagi", "rrine" -> 5
        "scarlet" -> if (wideFlan) 20 else 2
        "amai" -> 8
        else -> 2
    })
    val lastItem = dp(when (module) {
        "hana" -> 120
        "usagi", "rrine" -> 20
        "ocha" -> 160
        "amai" -> 50
        else -> 110
    })

    /** Retained native header follows modules whose Kmeer header is below HomeMarginTop. */
    val headerShift = if (module == "scarlet" || module == "amai") spacer else 0

    fun card(
        decoration: Decoration, parentY: Int, listBottom: Int?, homeBottom: Int,
    ): Decoration? {
        val role = decoration.kmeerHomeCard ?: return null
        val start = when (role) {
            KmeerHomeCard.TOP -> if (module == "scarlet") dp(if (wideFlan) 120 else 110) + spacer
                else return null
            KmeerHomeCard.FOREGROUND -> if (module == "amai") statusBar + spacer + dp(80) else return null
            KmeerHomeCard.PAGE -> when (module) {
                "hana" -> statusBar + dp(70) + spacer
                "scarlet" -> (if (wideFlan) dp(119) + width / 8 else dp(180)) + spacer
                "amai" -> statusBar + spacer
                "rrine" -> 0
                else -> return null
            }
        }
        val inset = if (module == "amai") dp(5) else 0
        val bottom = if (module == "rrine" && listBottom != null) minOf(homeBottom, listBottom + dp(46))
            else homeBottom - inset
        val top = (start - parentY).coerceAtLeast(0)
        val available = bottom - parentY - top
        val height = if (role == KmeerHomeCard.TOP && wideFlan) minOf(available, (width / 2.5f).toInt())
            else available
        if (height <= 0) return null
        // C1967's wide Flan backing belongs above NTHomeBG's lower sheet.
        val order = if (module == "scarlet" && wideFlan && role == KmeerHomeCard.PAGE) -1 else 0
        return decoration.copy(height = height / density,
            inset = Insets(inset / density, top / density, inset / density, 0f), paintOrder = order)
    }
}

internal fun View.qqWindowY(): Int = IntArray(2).also(::getLocationInWindow)[1]

@Suppress("DEPRECATION")
internal fun View.qqStatusBarHeight(): Int {
    val insets = rootWindowInsets
    val current = if (Build.VERSION.SDK_INT >= 30) insets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top
        else insets?.stableInsetTop
    if (current != null && current > 0) return current
    val height = resources.getIdentifier("status_bar_height", "dimen", "android")
    return if (height == 0) 0 else resources.getDimensionPixelSize(height)
}

@Suppress("DEPRECATION")
internal fun View.qqImeVisible(): Boolean {
    val insets = rootWindowInsets ?: return false
    return if (Build.VERSION.SDK_INT >= 30) insets.isVisible(WindowInsets.Type.ime())
    else insets.systemWindowInsetBottom > insets.stableInsetBottom
}
