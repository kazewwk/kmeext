package io.github.kazewwk.velum.theme.model

data class LayoutSpec(
    val headerHeight: Float? = null,
    val listInset: Float? = null,
    val listOffset: Float? = null,
    val preset: Int? = null,
    val listTopFade: Float? = null,
    val headerClipTop: Float? = null,
    val avatarVisible: Boolean? = null,
) {
    companion object {
        val HEADER_HEIGHT = 0f..320f
        val LIST_INSET = 0f..24f
        val LIST_OFFSET = -48f..48f
        val TOP_EFFECT_HEIGHT = 0f..320f
    }
}

data class Decoration(
    val src: StateValue<AssetRef>,
    val anchor: Alignment = Alignment.TOP,
    val width: Float? = null,
    val height: Float? = null,
    val inset: Insets? = null,
    val scale: ScaleMode = ScaleMode.CROP,
    val layer: ParticleLayer = ParticleLayer.BACK,
    val fadeOnScroll: Boolean = false,
    val enter: LayerEnter = LayerEnter.NONE,
) {
    companion object {
        const val MAX_PER_PAGE = 8
    }
}
