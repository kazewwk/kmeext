package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import io.github.kazewwk.kmeext.render.asset.AssetTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KmeerBubbleGeometryTest {
    @Test fun wrapperOnlyAdjustsThePaintedBounds() {
        val art = ColorDrawable(Color.RED)
        val margin = Insets(-5f, 0f, 5f, 3f)
        val wrapper = KmeerBubbleDrawable(art, 2f, margin)
        wrapper.setBounds(0, 0, 100, 50)
        assertEquals(Rect(-11, 3, 91, 41), art.bounds)
        assertEquals(-1, wrapper.intrinsicWidth)
        assertEquals(-1, wrapper.intrinsicHeight)
        assertFalse(wrapper.getPadding(Rect()))
        wrapper.alpha = 0
        assertEquals(255, art.alpha)
    }

    @Test fun solidPatchKeepsItsTransparentBorder() {
        val patch = kmeerSolidBubble(2f, Color.RED)
        val bitmap = Bitmap.createBitmap(88, 88, Bitmap.Config.ARGB_8888)
        patch.setBounds(0, 0, 88, 88)
        patch.draw(Canvas(bitmap))
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(44, 13))
        assertEquals(Color.RED, bitmap.getPixel(44, 14))
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(14, 14))
        assertFalse(patch.getPadding(Rect()))
        bitmap.recycle()
    }

    @Test fun solidContrastFallbackSupportsTheTextAtThePaintBounds() {
        val patch = kmeerSolidBubble(2f, Color.RED, coverPaintBounds = true)
        val bitmap = Bitmap.createBitmap(100, 40, Bitmap.Config.ARGB_8888)
        try {
            patch.setBounds(0, 0, 100, 40)
            patch.draw(Canvas(bitmap))
            assertEquals(Color.RED, bitmap.getPixel(50, 0))
            assertEquals(Color.RED, bitmap.getPixel(50, 39))
            assertFalse(patch.getPadding(Rect()))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun densityUsesTheKmeerWidthRanges() {
        assertEquals(AssetTier.HD, kmeerBubbleTier(720))
        assertEquals(AssetTier.HD, kmeerBubbleTier(800))
        assertEquals(AssetTier.FHD, kmeerBubbleTier(801))
        assertEquals(AssetTier.FHD, kmeerBubbleTier(1080))
        assertEquals(AssetTier.QHD, kmeerBubbleTier(1440))
        assertEquals(AssetTier.QHD, kmeerBubbleTier(2400))
        assertEquals(AssetTier.FHD, kmeerBubbleTier(2401))
    }
}
