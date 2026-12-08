/*
 * Ported from WeChat-LiquidGlass (src/io/github/liuran001/mmliquidglass/StackBlur.java).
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
 *
 * Kmeext changes: Kotlin; the pixel buffers are kept between calls (glass.md 2.5 notes the original
 * allocated two int[w*h] per call); the pixel loop works on an IntArray so it can be unit-tested.
 */
package io.github.kazewwk.kmeext.render.bitmap

import android.graphics.Bitmap

/**
 * Three passes of a separable box blur (approximates a Gaussian). Used on small, already downsampled
 * bitmaps only: background pre-blur and the L1 glass backdrop. Not thread-safe; one instance per thread.
 */
class StackBlur {
    private var pixels = IntArray(0)
    private var temp = IntArray(0)

    fun blur(bmp: Bitmap, radius: Int) = blur(bmp, radius, clampToImage = true)

    fun blurKmeer(bmp: Bitmap) = blur(bmp, 25, clampToImage = false)

    internal fun blur(bmp: Bitmap, radius: Int, clampToImage: Boolean) {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0 || radius < 1 || !bmp.isMutable) return
        val n = w * h
        if (pixels.size < n) {
            pixels = IntArray(n)
            temp = IntArray(n)
        }
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        blurWithRadius(pixels, temp, w, h, if (clampToImage) minOf(radius, maxOf(w, h)) else radius)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    companion object {
        /** Blurs [pixels] (ARGB, row-major, w*h) in place; [temp] must hold at least w*h. */
        @JvmStatic
        fun blurPixels(pixels: IntArray, temp: IntArray, w: Int, h: Int, radius: Int) =
            blurWithRadius(pixels, temp, w, h, minOf(radius, maxOf(w, h)))

        private fun blurWithRadius(pixels: IntArray, temp: IntArray, w: Int, h: Int, r: Int) {
            if (w <= 0 || h <= 0 || r < 1) return
            val div = r + r + 1
            for (pass in 0 until 3) {
                boxBlurH(pixels, temp, w, h, r, w - 1, div)
                boxBlurV(temp, pixels, w, h, r, h - 1, div)
            }
        }

        private fun boxBlurH(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, wm: Int, div: Int) {
            for (y in 0 until h) {
                val rowStart = y * w
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (i in -radius..radius) {
                    val p = src[rowStart + minOf(wm, maxOf(0, i))]
                    aSum += (p ushr 24) and 0xFF
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (x in 0 until w) {
                    dst[rowStart + x] = ((aSum / div) shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val pOut = src[rowStart + maxOf(x - radius, 0)]
                    val pIn = src[rowStart + minOf(x + radius + 1, wm)]
                    aSum += ((pIn ushr 24) and 0xFF) - ((pOut ushr 24) and 0xFF)
                    rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                    gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                    bSum += (pIn and 0xFF) - (pOut and 0xFF)
                }
            }
        }

        private fun boxBlurV(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, hm: Int, div: Int) {
            for (x in 0 until w) {
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (i in -radius..radius) {
                    val p = src[minOf(hm, maxOf(0, i)) * w + x]
                    aSum += (p ushr 24) and 0xFF
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (y in 0 until h) {
                    dst[y * w + x] = ((aSum / div) shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val pOut = src[maxOf(y - radius, 0) * w + x]
                    val pIn = src[minOf(y + radius + 1, hm) * w + x]
                    aSum += ((pIn ushr 24) and 0xFF) - ((pOut ushr 24) and 0xFF)
                    rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                    gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                    bSum += (pIn and 0xFF) - (pOut and 0xFF)
                }
            }
        }
    }
}
