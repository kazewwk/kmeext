package io.github.kazewwk.kmeext.theme.model

data class LayoutSpec(
    val headerHeight: Float? = null,
    val listInset: Float? = null,
    val listOffset: Float? = null,
    /** A host layout mode ID, with no length unit. */
    val preset: Int? = null,
    /** Length in [fadeUnit], measured inward from the list's top content edge. */
    val listTopFade: Float? = null,
    /** A top clip in dp on the bound header, independent of the list's folded height. */
    val headerClipTop: Float? = null,
    val avatarVisible: Boolean? = null,
    val listBottomFade: Float? = null,
    val fadeUnit: FadeUnit = FadeUnit.DP,
    val collapsedListHeight: Float? = null,
    val selfAvatarVisible: Boolean? = null,
    val peerAvatarVisible: Boolean? = null,
    val menuAtRight: Boolean? = null,
    val kmeerModule: String? = null,
    /** Fold-control strip height already included in collapsedListHeight. */
    val foldControlHeight: Float? = null,
    val foldedByDefault: Boolean? = null,
    val contactRowHeight: Float? = null,
    val contactCardInset: Float? = null,
    val contactGroupInset: Float? = null,
    val floatingTabButton: FloatingTabButtonSpec? = null,
    val floatingTabBar: FloatingTabBarSpec? = null,
    val kmeerTopHeight: Int? = null,
    val kmeerTopScale: Int? = null,
    val kmeerListTopMargin: Int = 0,
    val kmeerListBottomMargin: Int = 0,
) {
    companion object {
        val HEADER_HEIGHT = 0f..320f
        val LIST_INSET = 0f..24f
        val LIST_OFFSET = -48f..48f
        val TOP_EFFECT_HEIGHT = 0f..320f

        /** Convert Kmeer's raw fade length before writing it into a dp-based layout. */
        fun fadeDpFromKmeerPixels(pixels: Int, sourceDensity: Float): Float {
            require(sourceDensity.isFinite() && sourceDensity > 0f)
            return (pixels / sourceDensity).coerceIn(TOP_EFFECT_HEIGHT)
        }
    }
}

/** A floating expand button above the navigation safe area. Null [end] means centered. */
data class FloatingTabButtonSpec(val size: Float, val bottom: Float, val end: Float? = null)

data class FloatingTabBarSpec(
    val height: Float,
    val bottom: Float,
    val side: Float,
    /** With a fixed width the strip is anchored to the right. */
    val width: Float? = null,
)

enum class FadeUnit(val key: String) { DP("dp"), PX("px") }

enum class DecorationYield(val key: String) { PAGE_BACKGROUND("pageBackground") }

enum class KmeerHomeCard(val key: String) { PAGE("page"), TOP("top"), FOREGROUND("foreground") }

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
    val topInsetWidthRatio: Float = 0f,
    val yieldTo: DecorationYield? = null,
    internal val origin: Long = 0,
    val kmeerHomeCard: KmeerHomeCard? = null,
    /** Host-provided multiplication for the artwork; it preserves the source mask. */
    val colorMultiplier: ThemeColor? = null,
    val paintOrder: Int = 0,
) {
    companion object {
        const val MAX_PER_PAGE = 8
    }
}
