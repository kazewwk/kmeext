package io.github.kazewwk.kmeext.render.asset

enum class AssetTier { HD, FHD, QHD }

data class AssetRef(
    val path: String? = null,
    val hd: String? = null,
    val fhd: String? = null,
    val qhd: String? = null,
    val preferred: AssetTier? = null,
) {
    fun resolve(source: AssetSource, shortEdgePx: Int): String? =
        DensityPicker.pick(this, shortEdgePx, source::exists)
}

object DensityPicker {
    fun pick(ref: AssetRef, shortEdgePx: Int, exists: (String) -> Boolean): String? =
        candidates(ref, shortEdgePx).firstOrNull(exists)

    fun candidates(ref: AssetRef, shortEdgePx: Int): List<String> {
        val tier = ref.preferred ?: when {
            shortEdgePx >= 1440 -> AssetTier.QHD
            shortEdgePx >= 1080 -> AssetTier.FHD
            else -> AssetTier.HD
        }
        val preferred = when (tier) {
            AssetTier.HD -> ref.hd
            AssetTier.FHD -> ref.fhd
            AssetTier.QHD -> ref.qhd
        }
        return listOfNotNull(preferred, ref.qhd, ref.fhd, ref.hd, ref.path).distinct()
    }
}
