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
}
