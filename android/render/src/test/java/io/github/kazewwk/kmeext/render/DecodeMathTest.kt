package io.github.kazewwk.kmeext.render

import io.github.kazewwk.kmeext.render.bitmap.DecodeMath
import io.github.kazewwk.kmeext.render.bitmap.FitMode
import org.junit.Assert.*
import org.junit.Test

class DecodeMathTest {
    private fun target(w: Int, h: Int, rw: Int, rh: Int, mode: FitMode, cap: Long = 99_000_000L): List<Int> {
        val size = DecodeMath.targetSize(w, h, rw, rh, mode, cap)
        return listOf(DecodeMath.width(size), DecodeMath.height(size))
    }

    @Test fun capUsesScreenPixelsAndAHalf() = assertEquals(3_110_400L, DecodeMath.maxPixels(1080, 1920))
    @Test fun cacheUsesOneEighthOfHeap() = assertEquals(32 * 1024 * 1024, DecodeMath.cacheBudgetBytes(256))
    @Test fun cropPreservesResolutionForFill() = assertEquals(listOf(1000, 500), target(4000, 2000, 500, 500, FitMode.FILL))
    @Test fun fitShrinksToContainingBox() = assertEquals(listOf(500, 250), target(4000, 2000, 500, 500, FitMode.FIT))
    @Test fun nativeIgnoresTargetSize() = assertEquals(listOf(400, 200), target(400, 200, 10, 10, FitMode.NATIVE))
    @Test fun widthModeKeepsLongWallpaperTall() = assertEquals(listOf(500, 2000), target(1000, 4000, 500, 400, FitMode.WIDTH))
    @Test fun decoderNeverUpscales() = assertEquals(listOf(12, 20), target(12, 20, 1000, 1000, FitMode.FILL))
    @Test fun pixelCapPreservesAspectRatio() = assertEquals(listOf(100, 200), target(1000, 2000, 0, 0, FitMode.NATIVE, 20_000))
    @Test fun extremelyThinImageStillObeysCap() = assertEquals(listOf(1, 100), target(1, 10_000, 0, 0, FitMode.NATIVE, 100))
    @Test fun invalidSourceProducesSafeDimensions() = assertEquals(listOf(1, 1), target(0, 200, 1, 1, FitMode.FIT))
    @Test fun sampleSizeIsPowerOfTwo() = assertEquals(4, DecodeMath.sampleSize(1000, 1000, 200, 200, FitMode.FIT, 100_000))
    @Test fun sampleRoundsUpOddPixelCountsAgainstCap() = assertEquals(4, DecodeMath.sampleSize(17, 13, 0, 0, FitMode.NATIVE, 50))
    @Test fun blurDownsamplingGoesUpWithRadius() {
        assertEquals(1, DecodeMath.blurDownscale(0f))
        assertEquals(2, DecodeMath.blurDownscale(4f))
        assertEquals(4, DecodeMath.blurDownscale(16f))
        assertEquals(8, DecodeMath.blurDownscale(30f))
    }
}
