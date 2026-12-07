package io.github.kazewwk.kmeext.render

data class Insets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    internal fun px(density: Float) = android.graphics.Rect(
        (left * density).toInt(), (top * density).toInt(), (right * density).toInt(), (bottom * density).toInt(),
    )
}

enum class MaterialKind { NONE, FROSTED, LIQUID }

data class MaterialSpec(
    val kind: MaterialKind = MaterialKind.FROSTED,
    val tint: Int = 0x66ffffff,
    val blurDp: Float = 4f,
    val saturation: Float = 1.5f,
    val refraction: Float = .6f,
    val dispersion: Float = .15f,
    val highlight: Float = .8f,
    val edgeDp: Float = 1f,
    val noise: Float = 0f,
    val captureFill: Int = 0xfff7f7f7.toInt(),
)

data class CornerRadii(
    val topLeft: Float,
    val topRight: Float = topLeft,
    val bottomRight: Float = topLeft,
    val bottomLeft: Float = topLeft,
)
