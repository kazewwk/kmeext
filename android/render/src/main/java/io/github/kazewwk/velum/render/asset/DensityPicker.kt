package io.github.kazewwk.velum.render.asset

data class AssetRef(
    val path: String? = null,
    val hd: String? = null,
    val fhd: String? = null,
    val qhd: String? = null,
) {
    fun resolve(source: AssetSource, shortEdgePx: Int): String? =
        DensityPicker.pick(this, shortEdgePx, source::exists)
}

object DensityPicker {
    fun pick(ref: AssetRef, shortEdgePx: Int, exists: (String) -> Boolean): String? {
        val preferred = when {
            shortEdgePx >= 1440 -> ref.qhd
            shortEdgePx >= 1080 -> ref.fhd
            else -> ref.hd
        }
        if (preferred != null && exists(preferred)) return preferred
        for (path in arrayOf(ref.qhd, ref.fhd, ref.hd, ref.path)) {
            if (path != null && path != preferred && exists(path)) return path
        }
        return null
    }
}
