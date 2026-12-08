package io.github.kazewwk.kmeext.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperDarkeningTest {
    @Test fun alreadyDarkWallpaperNeedsNoScrim() {
        assertEquals(0, WallpaperDarkening.requiredAlpha(IntArray(200) { 0xff192031.toInt() }))
    }

    @Test fun brightWallpaperMeetsTheMeanAndAreaLimits() {
        val white = IntArray(1000) { -1 }
        val opacity = WallpaperDarkening.requiredAlpha(white)
        assertTrue(opacity > 153)
        val result = WallpaperDarkening.measure(white, opacity)
        assertTrue(result.mean <= 30)
        assertTrue(result.brightestArea <= 50)
        assertTrue(WallpaperDarkening.measure(white, opacity - 1).mean > 30)
    }

    @Test fun brightPatchIsLimitedEvenWhenTheRestIsDark() {
        val patch = IntArray(1000) { if (it < 20) -1 else 0xff181c21.toInt() }
        assertTrue(WallpaperDarkening.measure(patch).mean < 30)
        val opacity = WallpaperDarkening.requiredAlpha(patch)
        assertTrue(WallpaperDarkening.measure(patch, opacity).brightestArea <= 50)
        assertTrue(WallpaperDarkening.measure(patch, opacity - 1).brightestArea > 50)
    }

    @Test fun adjacentSurfaceLimitDarkensAnOtherwiseAcceptableWallpaper() {
        val gray = IntArray(1000) { 0xff464646.toInt() }
        val limits = WallpaperDarkening.Limits.ADJACENT_TO_DARK_SURFACE
        assertEquals(0, WallpaperDarkening.requiredAlpha(gray))
        val opacity = WallpaperDarkening.requiredAlpha(gray, limits = limits)
        assertTrue(WallpaperDarkening.measure(gray, opacity).within(limits))
        assertTrue(WallpaperDarkening.measure(gray, opacity - 1).mean > 22)
    }

    @Test fun theExposedOpeningHasItsOwnBrightestTwoPercentLimit() {
        val dark = 0xff181c21.toInt()
        val pixels = IntArray(10_000) { if (it < 10) -1 else dark }
        val opening = pixels.copyOf(1000)
        val limits = WallpaperDarkening.Limits.ADJACENT_TO_DARK_SURFACE
        assertEquals(0, WallpaperDarkening.requiredAlpha(pixels, limits = limits))
        val opacity = WallpaperDarkening.requiredAlpha(pixels, opening, limits)
        assertTrue(WallpaperDarkening.measure(opening, opacity).within(limits))
        assertTrue(WallpaperDarkening.measure(opening, opacity - 1).brightestArea > 40)
    }
    @Test fun themedVeilAdaptsToBrightAndNearBlackArtwork() {
        val panel = 0xff302430.toInt()
        val limits = WallpaperDarkening.Limits.THEMED
        val pale = IntArray(1000) { 0xfff1ceda.toInt() }
        val charcoal = IntArray(1000) { 0xff000000.toInt() }
        val alphas = listOf(pale, charcoal).map { image ->
            val alpha = WallpaperDarkening.requiredAlpha(image, limits = limits, tint = panel)
            val visible = WallpaperDarkening.measure(image, alpha, panel)
            assertTrue(visible.mean in 14.0..22.0)
            assertTrue(visible.brightestPixel <= 35)
            alpha
        }
        assertTrue(alphas.all { it in 1..255 })
        assertTrue(alphas[0] != alphas[1])
    }
}
