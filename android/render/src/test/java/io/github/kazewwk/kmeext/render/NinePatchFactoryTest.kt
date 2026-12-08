package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.NinePatch
import android.graphics.Rect
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NinePatchFactoryTest {
    private fun source(contentX: Boolean = true, contentY: Boolean = true): Bitmap =
        Bitmap.createBitmap(12, 10, Bitmap.Config.ARGB_8888).apply {
            for (x in 1..10) for (y in 1..8) setPixel(x, y, Color.MAGENTA)
            for (x in 2..4) setPixel(x, 0, Color.BLACK)
            for (x in 7..9) setPixel(x, 0, Color.BLACK)
            for (y in 3..6) setPixel(0, y, Color.BLACK)
            if (contentX) for (x in 4..9) setPixel(x, 9, Color.BLACK)
            if (contentY) for (y in 2..5) setPixel(11, y, Color.BLACK)
        }

    @Test fun fittedArtworkKeepsFixedCornersSquareWhenTheSlotIsShort() {
        val source = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
            density = Bitmap.DENSITY_NONE
            eraseColor(Color.MAGENTA)
            for (y in 0 until 12) for (x in 0 until 12) setPixel(x, y, Color.CYAN)
        }
        val patch = checkNotNull(NinePatchFactory.createFitted(source, insets = Rect(18, 18, 18, 18)))
        val output = Bitmap.createBitmap(96, 48, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(output)
            patch.setBounds(0, 0, 96, 18)
            patch.draw(canvas)
            assertEquals(6, (0 until 96).count { output.getPixel(it, 1) == Color.CYAN })
            assertEquals(6, (0 until 18).count { output.getPixel(1, it) == Color.CYAN })
            assertEquals(Color.MAGENTA, output.getPixel(95, 17))
            output.eraseColor(Color.TRANSPARENT)
            patch.setBounds(0, 0, 96, 48)
            patch.draw(canvas)
            assertEquals(12, (0 until 96).count { output.getPixel(it, 1) == Color.CYAN })
            assertEquals(12, (0 until 48).count { output.getPixel(1, it) == Color.CYAN })
        } finally {
            output.recycle()
            source.recycle()
        }
    }

    @Test fun darkBodyRecolorsConnectedArtworkWithoutPaintingOverTheOrnament() {
        val image = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        image.eraseColor(0x99e6eff8.toInt())
        for (y in 1..3) for (x in 8..10) image.setPixel(x, y, 0xff17ac9a.toInt())
        image.setPixel(9, 2, 0xffe6eff8.toInt()) // A pale detail inside the coloured ornament.
        image.setPixel(0, 0, 0)
        val tone = 0xff252b42.toInt()
        val patch = darkBubblePatch(image, NinePatchGuides(intArrayOf(5, 7), intArrayOf(5, 7),
            Rect(2, 2, 2, 2)), tone)
        try {
            assertEquals(tone, patch.getPixel(6, 6))
            assertEquals(255, Color.alpha(patch.getPixel(6, 6)))
            assertEquals(image.getPixel(8, 1), patch.getPixel(8, 1))
            assertEquals(image.getPixel(9, 2), patch.getPixel(9, 2))
            assertEquals(0, patch.getPixel(0, 0))
        } finally {
            image.recycle()
            patch.recycle()
        }
    }

    @Test fun zeroInsetClosedFrameKeepsItsHueWithReadableDarkTrim() {
        val image = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        val border = Color.rgb(50, 200, 250)
        image.eraseColor(border)
        for (y in 4..15) for (x in 4..15) image.setPixel(x, y, 0xd97a91e0.toInt())
        val guides = NinePatchGuides(intArrayOf(7, 13), intArrayOf(7, 13), Rect())
        val tone = Color.rgb(32, 35, 43)
        val dark = darkBubblePatch(image, guides, tone)
        try {
            assertEquals(border, image.getPixel(0, 10))
            assertEquals(Color.rgb(20, 83, 104), dark.getPixel(0, 10))
            assertEquals(tone, dark.getPixel(10, 10))
        } finally {
            dark.recycle()
            image.recycle()
        }
    }

    @Test fun transparentGutterCarriesNoStickerPixels() {
        val image = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        for (y in 8..17) for (x in 2..17) image.setPixel(x, y, 0xade6eff8.toInt())
        for (y in 4..9) for (x in 14..16) image.setPixel(x, y, Color.MAGENTA)
        val guides = NinePatchGuides(intArrayOf(6, 13), intArrayOf(10, 14), Rect(4, 10, 4, 4))
        val art = BubbleArtwork.analyze(image, guides)
        val crop = Rect(2, 4, 18, 18)
        assertEquals(crop, art.transparentCrop)
        assertNotNull(art.stickerMask)
        val drawable = NinePatchFactory.stickerMask(art.stickerMask!!, guides, 1f, crop)
        val output = Bitmap.createBitmap(crop.width(), crop.height(), Bitmap.Config.ARGB_8888)
        try {
            drawable.setBounds(0, 0, output.width, output.height)
            drawable.draw(Canvas(output))
            assertEquals(255, Color.alpha(output.getPixel(14 - crop.left, 4 - crop.top)))
            assertEquals(0, Color.alpha(output.getPixel(6 - crop.left, 12 - crop.top)))
        } finally {
            output.recycle()
            image.recycle()
        }
    }

    @Test fun convertsBorderCoordinatesToExclusiveDivs() {
        val result = NinePatchFactory.readBorder(source())!!
        assertArrayEquals(intArrayOf(1, 4, 6, 9), result.xDivs)
        assertArrayEquals(intArrayOf(2, 6), result.yDivs)
    }

    @Test fun readsAsymmetricExplicitPadding() =
        assertEquals(Rect(3, 1, 1, 3), NinePatchFactory.readBorder(source())!!.padding)

    @Test fun defaultsPaddingToFirstStretchRunPerAxis() =
        assertEquals(Rect(1, 2, 6, 2), NinePatchFactory.readBorder(source(false, false))!!.padding)

    @Test fun defaultsOnlyMissingAxis() =
        assertEquals(Rect(3, 2, 1, 2), NinePatchFactory.readBorder(source(contentY = false))!!.padding)

    @Test fun chunkStoresPaddingInNativeResPngOrder() {
        val guides = NinePatchFactory.readBorder(source())!!
        val chunk = NinePatchFactory.buildChunk(10, 8, guides)
        val bytes = ByteBuffer.wrap(chunk).order(ByteOrder.nativeOrder())
        assertEquals(1, chunk[0].toInt())
        assertEquals(15, chunk[3].toInt())
        assertEquals(3, bytes.getInt(12))
        assertEquals(1, bytes.getInt(16))
        assertEquals(1, bytes.getInt(20))
        assertEquals(3, bytes.getInt(24))
    }

    @Test fun parsePreservesAllStretchRunsAndPadding() {
        val guides = NinePatchFactory.readBorder(source())!!
        val roundtrip = NinePatchFactory.parseChunk(NinePatchFactory.buildChunk(10, 8, guides))!!
        assertArrayEquals(guides.xDivs, roundtrip.xDivs)
        assertArrayEquals(guides.yDivs, roundtrip.yDivs)
        assertEquals(guides.padding, roundtrip.padding)
    }

    @Test fun endpointsDoNotCountEmptyColorRegions() {
        val guides = NinePatchGuides(intArrayOf(0, 10), intArrayOf(0, 8), Rect())
        assertEquals(1, NinePatchFactory.buildChunk(10, 8, guides)[3].toInt())
    }

    @Test fun createsNativeDrawableAndDrawsBorderlessImage() {
        val drawable = NinePatchFactory.create(source(), uncompiled = true)!!
        val padding = Rect()
        assertTrue(drawable.getPadding(padding))
        assertEquals(Rect(3, 1, 1, 3), padding)
        val output = Bitmap.createBitmap(30, 24, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 30, 24)
        drawable.draw(Canvas(output))
        assertEquals(Color.MAGENTA, output.getPixel(2, 2))
        assertEquals(Color.MAGENTA, output.getPixel(29, 23))
    }

    @Test fun acceptsPlainBitmapWithFixedInsets() {
        val image = Bitmap.createBitmap(10, 8, Bitmap.Config.ARGB_8888)
        val insets = Rect(1, 2, 3, 1)
        val drawable = NinePatchFactory.create(image, insets = insets)!!
        val actual = Rect()
        assertTrue(drawable.getPadding(actual))
        assertEquals(insets, actual)
    }

    @Test fun rejectsMissingBorderTicksAndTooSmallInputs() {
        assertNull(NinePatchFactory.readBorder(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)))
        assertNull(NinePatchFactory.readBorder(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)))
    }

    @Test fun rejectsTruncatedChunk() {
        val chunk = NinePatchFactory.buildChunk(10, 8, NinePatchFactory.readBorder(source())!!)
        assertTrue(NinePatch.isNinePatchChunk(chunk))
        assertNull(NinePatchFactory.parseChunk(chunk.copyOf(chunk.size - 4)))
    }

    @Test fun rejectsReversedAndOutOfRangeDivs() {
        assertThrows(IllegalArgumentException::class.java) {
            NinePatchFactory.buildChunk(10, 8, NinePatchGuides(intArrayOf(7, 6), intArrayOf(1, 9), Rect()))
        }
    }
}
