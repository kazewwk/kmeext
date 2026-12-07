/*
 * Staleness rules adapted from WeChat-LiquidGlass LiquidGlassPanel.java.
 *
 * MIT License
 *
 * Copyright (c) 2026 liuran001
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package io.github.kazewwk.kmeext.render

/** The capture tracks the last successful position and whether the current draw was requested by glass. */
internal class BackdropRefresh {
    private var captured = false
    private var lastCaptureNs = 0L
    private var x = 0
    private var y = 0
    private var sx = 1f
    private var sy = 1f
    var dirty = true
        private set

    fun markDirty() { dirty = true }

    fun reset() {
        captured = false
        dirty = true
        lastCaptureNs = 0L
    }

    fun stale(visible: Boolean, sourceDirty: Boolean, selfRequested: Boolean, x: Int, y: Int, sx: Float, sy: Float): Boolean {
        if (!visible) {
            reset()
            return false
        }
        if (!captured || sourceDirty || !selfRequested || x != this.x || y != this.y || sx != this.sx || sy != this.sy) {
            dirty = true
        }
        return dirty
    }

    fun waitNanos(now: Long, quality: RenderQuality, scrolling: Boolean, fps: Int): Long {
        if (quality == RenderQuality.LOW && scrolling) return Long.MAX_VALUE
        if (!captured) return 0
        val cap = if (quality <= RenderQuality.MEDIUM) minOf(fps, 30) else fps
        return maxOf(0L, 1_000_000_000L / cap.coerceAtLeast(1) - (now - lastCaptureNs))
    }

    fun captured(now: Long, x: Int, y: Int, sx: Float, sy: Float) {
        captured = true
        dirty = false
        lastCaptureNs = now
        this.x = x
        this.y = y
        this.sx = sx
        this.sy = sy
    }
}
