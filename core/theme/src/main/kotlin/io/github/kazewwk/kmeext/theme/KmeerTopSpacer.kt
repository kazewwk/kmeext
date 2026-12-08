// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.LayoutSpec

/** HomeMarginTop and ChatMarginTop keep their upper edge fixed while changing spacer height. */
object KmeerTopSpacer {
    fun baseDp(module: String?, page: String): Int? = when (page) {
        "main" -> when (module) {
            "hana" -> 160
            "amai" -> 190
            "scarlet" -> 60
            "breeze" -> 10
            else -> null
        }
        "chat" -> when (module) {
            "hana" -> 160
            "amai" -> 190
            "breeze" -> 0
            "rrine" -> 140
            else -> null
        }
        else -> null
    }

    fun heightDp(layout: LayoutSpec, page: String, percent: Int? = null, imeVisible: Boolean = false): Int {
        val default = baseDp(layout.kmeerModule, page) ?: return 0
        if (imeVisible) return 0
        val base = layout.kmeerTopHeight ?: default
        return (base.coerceAtLeast(0) / 100f * (percent ?: layout.kmeerTopScale ?: 100).coerceIn(0, 150)).toInt()
    }
}
