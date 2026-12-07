package io.github.kazewwk.kmeext.render

import android.view.Choreographer

/** One scheduled callback per layer, regardless of its particle count. */
internal class FrameLoop(private val advance: (Float) -> Boolean) : Choreographer.FrameCallback {
    private val clock = FrameClock()
    private var posted = false
    private var fps = 0

    fun setFps(value: Int) {
        fps = value
        if (value <= 0) stop()
    }

    fun start() {
        if (posted || fps <= 0) return
        posted = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        if (posted) Choreographer.getInstance().removeFrameCallback(this)
        posted = false
        clock.reset()
    }

    override fun doFrame(frameTimeNanos: Long) {
        posted = false
        val elapsed = clock.tick(frameTimeNanos, fps)
        if (elapsed == 0f || advance(elapsed)) start() else clock.reset()
    }
}
