package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.roundToInt

/** The connected body and the independent ink authored in the fixed NinePatch corners. */
internal class BubbleArtwork private constructor(
    val body: BooleanArray, val bodyColor: Int, val stickerMask: Bitmap?, val transparentCrop: Rect? = null,
    val bodyMask: Bitmap? = null,
) {
    companion object {
        fun analyze(image: Bitmap, guides: NinePatchGuides): BubbleArtwork {
            val w = image.width
            val h = image.height
            val pixels = IntArray(w * h)
            image.getPixels(pixels, 0, w, 0, 0, w, h)
            val padding = guides.padding
            val area = Rect(padding.left, padding.top, w - padding.right, h - padding.bottom)
            val body = BooleanArray(pixels.size)
            if (area.isEmpty) return BubbleArtwork(body, Color.TRANSPARENT, null)
            val center = area.centerY() * w + area.centerX()
            val fill = pixels[center]
            if (Color.alpha(fill) < 32) return BubbleArtwork(body, fill, null)

            val queue = IntArray(pixels.size)
            var tail = 0
            fun add(index: Int) {
                if (body[index]) return
                val p = pixels[index]
                if (Color.alpha(p) == 0 || abs(Color.red(p) - Color.red(fill)) > 24 ||
                    abs(Color.green(p) - Color.green(fill)) > 24 || abs(Color.blue(p) - Color.blue(fill)) > 24) return
                body[index] = true
                queue[tail++] = index
            }
            add(center)
            var head = 0
            while (head < tail) {
                val i = queue[head++]
                if (i % w > 0) add(i - 1)
                if (i % w < w - 1) add(i + 1)
                if (i >= w) add(i - w)
                if (i < pixels.size - w) add(i + w)
            }
            val corners = IntArray(pixels.size)
            var ink = false
            for (y in 0 until h) {
                val verticalEdge = when {
                    y < guides.yDivs.first() -> 0x00ff0000
                    y >= guides.yDivs.last() -> 0x000000ff
                    else -> 0
                }
                for (x in 0 until w) {
                    val horizontalEdge = when {
                        x < guides.xDivs.first() -> 0x0000ff00
                        x >= guides.xDivs.last() -> 0
                        else -> 0x00008000
                    }
                    if (verticalEdge == 0 && horizontalEdge == 0x00008000) continue
                    val i = y * w + x
                    val alpha = Color.alpha(pixels[i])
                    if (body[i] || alpha < 96) continue
                    // Encode which fixed edges own the ink. Thin trim that runs along an
                    // edge stays protected even when it stretches along the other axis.
                    corners[i] = alpha shl 24 or verticalEdge or horizontalEdge
                    ink = true
                }
            }
            val mask = if (ink) Bitmap.createBitmap(corners, w, h, Bitmap.Config.ARGB_8888).apply {
                density = image.density
            } else null
            // Decorative patches may carry a large invisible envelope around both the
            // bubble and its sticker. Keep every painted pixel and every stretch guide.
            val crop = run {
                var left = guides.xDivs.first()
                var right = guides.xDivs.last()
                var top = guides.yDivs.first()
                var bottom = guides.yDivs.last()
                for (i in pixels.indices) {
                    if (Color.alpha(pixels[i]) == 0) continue
                    val x = i % w
                    val y = i / w
                    left = minOf(left, x)
                    right = maxOf(right, x + 1)
                    top = minOf(top, y)
                    bottom = maxOf(bottom, y + 1)
                }
                Rect(left, top, right, bottom).takeUnless { it == Rect(0, 0, w, h) }
            }
            val visible = IntArray(pixels.size) { i ->
                if (body[i] && Color.alpha(pixels[i]) >= 128) Color.WHITE else Color.TRANSPARENT
            }
            val bodyMask = if (visible.any { it != Color.TRANSPARENT }) {
                Bitmap.createBitmap(visible, w, h, Bitmap.Config.ARGB_8888).apply { density = image.density }
            } else null
            return BubbleArtwork(body, fill, mask, crop, bodyMask)
        }
    }
}

/** Recolor the connected body over a solid, alpha-masked base. The ornament pixels are copied unchanged. */
internal fun darkBubblePatch(
    image: Bitmap, guides: NinePatchGuides, tone: Int, artwork: BubbleArtwork = BubbleArtwork.analyze(image, guides),
): Bitmap {
    val referenceAlpha = Color.alpha(artwork.bodyColor)
    if (referenceAlpha < 32) return image
    val w = image.width
    val h = image.height
    val pixels = IntArray(w * h)
    image.getPixels(pixels, 0, w, 0, 0, w, h)
    val color = artwork.bodyColor
    for (i in pixels.indices) {
        if (!artwork.body[i]) continue
        val p = pixels[i]
        val alpha = Color.alpha(p)
        // Normalize the author's fill opacity to coverage. Interior pixels become opaque,
        // and the edge retains its original antialiased silhouette.
        val coverage = ((alpha * 255 + referenceAlpha / 2) / referenceAlpha).coerceAtMost(255)
        val combined = alpha + ((255 - alpha) * coverage + 127) / 255
        val variation = ((Color.red(p) - Color.red(color) + Color.green(p) - Color.green(color) +
            Color.blue(p) - Color.blue(color)) / 9f).coerceIn(-16f, 16f)
        val detail = (variation * alpha / combined).roundToInt()
        pixels[i] = Color.argb(combined, (Color.red(tone) + detail).coerceIn(0, 255),
            (Color.green(tone) + detail).coerceIn(0, 255), (Color.blue(tone) + detail).coerceIn(0, 255))
    }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).also { it.density = image.density }
}
