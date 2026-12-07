package io.github.kazewwk.kmeext.render

import kotlin.random.Random

/** Drives slideshow indexing independently of the view, clock, and decode completion. */
class SlideshowState(
    private val count: Int,
    private val advance: SlideAdvance,
    private val intervalMs: Long,
    private val randomOrder: Boolean = false,
    private val random: Random = Random.Default,
) {
    var index = 0
        private set
    private var opened = false
    private var deadline = Long.MAX_VALUE

    fun open(nowMs: Long): Boolean {
        deadline = nowMs + intervalMs.coerceAtLeast(1)
        val changed = opened && advance == SlideAdvance.OPEN && step(1)
        opened = true
        return changed
    }

    fun interval(nowMs: Long): Boolean {
        if (!opened || advance != SlideAdvance.INTERVAL || nowMs < deadline) return false
        deadline = nowMs + intervalMs.coerceAtLeast(1)
        return step(1)
    }

    fun swipe(direction: Int): Boolean =
        opened && advance == SlideAdvance.SWIPE && direction != 0 && step(if (direction < 0) -1 else 1)

    private fun step(direction: Int): Boolean {
        if (count <= 1) return false
        index = if (randomOrder) (index + random.nextInt(1, count)) % count else (index + direction + count) % count
        return true
    }
}
