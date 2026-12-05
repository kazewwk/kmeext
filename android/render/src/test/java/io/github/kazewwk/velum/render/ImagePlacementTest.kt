package io.github.kazewwk.velum.render

import android.graphics.Matrix
import android.graphics.RectF
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImagePlacementTest {
    private val box = RectF()
    private fun place(mode: ScaleMode, sw: Float, sh: Float, align: Alignment = Alignment.CENTER, anchor: ScrollAnchor = ScrollAnchor.TOP,
        follow: Boolean = false, scroll: Float = 0f) {
        ImagePlacement.bounds(box, sw, sh, 100f, 100f, Placement(mode, align, anchor, follow), scroll)
    }

    @Test fun insideKeepsSmallImageAndAlignsBottomRight() {
        place(ScaleMode.INSIDE, 20f, 40f, Alignment.BOTTOM_RIGHT)
        assertEquals(RectF(80f, 60f, 100f, 100f), box)
    }

    @Test fun insideShrinksLargerImageAtTopLeft() {
        place(ScaleMode.INSIDE, 200f, 300f, Alignment.TOP_LEFT)
        assertEquals(0f, box.left, .001f)
        assertEquals(0f, box.top, .001f)
        assertEquals(66.667f, box.width(), .001f)
        assertEquals(100f, box.height(), .001f)
    }

    @Test fun fitCanUpscale() {
        place(ScaleMode.FIT, 20f, 40f, Alignment.RIGHT)
        assertEquals(RectF(50f, 0f, 100f, 100f), box)
    }

    @Test fun cropLeftAndRightAlignExcessWidth() {
        place(ScaleMode.CROP, 200f, 100f, Alignment.LEFT)
        assertEquals(RectF(0f, 0f, 200f, 100f), box)
        place(ScaleMode.CROP, 200f, 100f, Alignment.RIGHT)
        assertEquals(RectF(-100f, 0f, 100f, 100f), box)
    }

    @Test fun stretchUsesIndependentAxes() {
        place(ScaleMode.STRETCH, 20f, 40f, Alignment.TOP_LEFT)
        assertEquals(RectF(0f, 0f, 100f, 100f), box)
    }

    @Test fun scrollTopAnchorShowsTopAtRest() {
        place(ScaleMode.SCROLL, 50f, 150f, anchor = ScrollAnchor.TOP)
        assertEquals(RectF(0f, 0f, 100f, 300f), box)
    }

    @Test fun scrollBottomAnchorShowsBottomAtRest() {
        place(ScaleMode.SCROLL, 50f, 150f, anchor = ScrollAnchor.BOTTOM)
        assertEquals(RectF(0f, -200f, 100f, 100f), box)
    }

    @Test fun scrollFollowCrossesEntireRangeFromTop() {
        place(ScaleMode.SCROLL, 50f, 150f, follow = true, scroll = 1f)
        assertEquals(RectF(0f, -200f, 100f, 100f), box)
    }

    @Test fun scrollFollowReversesFromBottom() {
        place(ScaleMode.SCROLL, 50f, 150f, anchor = ScrollAnchor.BOTTOM, follow = true, scroll = .75f)
        assertEquals(RectF(0f, -50f, 100f, 250f), box)
    }

    @Test fun scrollWithoutFollowIgnoresProgress() {
        place(ScaleMode.SCROLL, 50f, 150f, anchor = ScrollAnchor.BOTTOM, scroll = 1f)
        assertEquals(-200f, box.top, 0f)
    }

    @Test fun scrollShortImageKeepsAnchorDespiteFollow() {
        place(ScaleMode.SCROLL, 100f, 50f, anchor = ScrollAnchor.BOTTOM, follow = true, scroll = 1f)
        assertEquals(RectF(0f, 50f, 100f, 100f), box)
    }

    @Test fun matrixMapsDownsampledPixelsToInsidePlacement() {
        place(ScaleMode.INSIDE, 40f, 20f, Alignment.BOTTOM_RIGHT)
        val points = floatArrayOf(0f, 0f, 20f, 10f)
        val matrix = Matrix()
        ImagePlacement.matrix(matrix, box, 20, 10)
        matrix.mapPoints(points)
        assertArrayEquals(floatArrayOf(60f, 80f, 100f, 100f), points, .001f)
    }

    @Test fun matrixMapsScrollPlacement() {
        place(ScaleMode.SCROLL, 100f, 300f, follow = true, scroll = .5f)
        val points = floatArrayOf(0f, 0f, 50f, 150f)
        val matrix = Matrix()
        ImagePlacement.matrix(matrix, box, 50, 150)
        matrix.mapPoints(points)
        assertArrayEquals(floatArrayOf(0f, -100f, 100f, 200f), points, .001f)
    }
}
