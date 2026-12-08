package io.github.kazewwk.kmeext.render

import android.graphics.Color
import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KmeerBubbleEdgesTest {
    @Test fun firstContinuousInnerStrokeSuppliesAllFourEdges() {
        val size = 96
        val pixels = IntArray(size * size) { index ->
            val x = index % size
            val y = index / size
            if (x in 14..81 && y in 16..79) Color.rgb(129, 153, 223) else Color.BLACK
        }
        val body = Rect(0, 0, size, size)
        KmeerBubbleEdges.innerEdges(body, Rect(30, 29, 64, 65), pixels, size)
        assertEquals(Rect(14, 16, 82, 80), body)
    }

    @Test fun alphaStepCountsAndSparseTextureDoesNot() {
        val size = 64
        val color = Color.rgb(129, 153, 223)
        val pixels = IntArray(size * size) { index ->
            val x = index % size
            val y = index / size
            when {
                y < 12 -> color
                x == 19 && y % 4 == 0 -> Color.BLACK
                else -> (color and 0xffffff) or (163 shl 24)
            }
        }
        val body = Rect(0, 0, size, size)
        KmeerBubbleEdges.innerEdges(body, Rect(22, 22, 44, 44), pixels, size)
        assertEquals(Rect(0, 12, size, size), body)
    }
}
