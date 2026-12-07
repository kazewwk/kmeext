package io.github.kazewwk.kmeext.render

import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.asset.DensityPicker
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class BackgroundLogicTest {
    private val ref = AssetRef("base", "hd", "fhd", "qhd")

    @Test fun usesHdForShortEdgeBelow1080() = assertEquals("hd", DensityPicker.pick(ref, 1079) { true })
    @Test fun usesFhdAt1080() = assertEquals("fhd", DensityPicker.pick(ref, 1080) { true })
    @Test fun usesQhdAt1440() = assertEquals("qhd", DensityPicker.pick(ref, 1440) { true })
    @Test fun missingPreferredFallsBackHighestFirst() = assertEquals("qhd", DensityPicker.pick(ref, 1080) { it != "fhd" })
    @Test fun missingQhdFallsBackToFhd() = assertEquals("fhd", DensityPicker.pick(ref, 1440) { it != "qhd" })
    @Test fun missingAllDensitiesFallsBackToBase() = assertEquals("base", DensityPicker.pick(ref, 1440) { it == "base" })
    @Test fun unavailableAssetReturnsNull() = assertNull(DensityPicker.pick(ref, 1440) { false })

    @Test fun firstOpenStartsAtFirstSlide() {
        val slides = SlideshowState(3, SlideAdvance.OPEN, 75)
        assertFalse(slides.open(0))
        assertEquals(0, slides.index)
    }

    @Test fun reopeningAdvancesAndWraps() {
        val slides = SlideshowState(2, SlideAdvance.OPEN, 75)
        slides.open(0)
        assertTrue(slides.open(100))
        assertEquals(1, slides.index)
        assertTrue(slides.open(200))
        assertEquals(0, slides.index)
    }

    @Test fun intervalStartsAtDeadline() {
        val slides = SlideshowState(3, SlideAdvance.INTERVAL, 75)
        slides.open(25)
        assertFalse(slides.interval(99))
        assertTrue(slides.interval(100))
        assertEquals(1, slides.index)
        assertFalse(slides.interval(174))
    }

    @Test fun lateIntervalAdvancesOnce() {
        val slides = SlideshowState(5, SlideAdvance.INTERVAL, 100)
        slides.open(0)
        assertTrue(slides.interval(10_000))
        assertEquals(1, slides.index)
        assertFalse(slides.interval(10_001))
    }

    @Test fun reopenRestartsIntervalClock() {
        val slides = SlideshowState(5, SlideAdvance.INTERVAL, 100)
        slides.open(0)
        slides.open(50)
        assertFalse(slides.interval(100))
        assertTrue(slides.interval(150))
    }

    @Test fun swipeWrapsInBothDirections() {
        val slides = SlideshowState(3, SlideAdvance.SWIPE, 100)
        slides.open(0)
        assertTrue(slides.swipe(-1))
        assertEquals(2, slides.index)
        assertTrue(slides.swipe(1))
        assertEquals(0, slides.index)
    }

    @Test fun controlsFromOtherModesAreIgnored() {
        val slides = SlideshowState(3, SlideAdvance.OPEN, 100)
        slides.open(0)
        assertFalse(slides.interval(1000))
        assertFalse(slides.swipe(1))
    }

    @Test fun swipeBeforeOpeningAndZeroDirectionAreIgnored() {
        val slides = SlideshowState(3, SlideAdvance.SWIPE, 100)
        assertFalse(slides.swipe(1))
        slides.open(0)
        assertFalse(slides.swipe(0))
    }

    @Test fun emptyAndSingleSlideNeverAdvance() {
        val empty = SlideshowState(0, SlideAdvance.INTERVAL, 100)
        empty.open(0)
        assertFalse(empty.interval(100))
        val single = SlideshowState(1, SlideAdvance.SWIPE, 100)
        single.open(0)
        assertFalse(single.swipe(1))
    }

    @Test fun randomDoesNotRepeatCurrentSlide() {
        val slides = SlideshowState(5, SlideAdvance.SWIPE, 100, true, Random(88))
        slides.open(0)
        repeat(30) {
            val current = slides.index
            assertTrue(slides.swipe(1))
            assertNotEquals(current, slides.index)
            assertTrue(slides.index in 0..4)
        }
    }
}
