package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs

/** Recolor the connected body of a NinePatch while retaining its alpha and independent ornament pixels. */
internal fun darkBubblePatch(image: Bitmap, guides: NinePatchGuides, tone: Int): Bitmap {
    val w = image.width
    val h = image.height
    val pixels = IntArray(w * h)
    image.getPixels(pixels, 0, w, 0, 0, w, h)
    val padding = guides.padding
    val area = Rect(padding.left, padding.top, w - padding.right, h - padding.bottom)
    if (area.isEmpty) return image
    val center = area.centerY() * w + area.centerX()
    val body = pixels[center]
    if (Color.alpha(body) < 32) return image
    val queue = IntArray(pixels.size)
    val visited = BooleanArray(pixels.size)
    var tail = 0
    fun add(index: Int) {
        if (visited[index]) return
        visited[index] = true
        val p = pixels[index]
        if (Color.alpha(p) == 0 || abs(Color.red(p) - Color.red(body)) > 48 ||
            abs(Color.green(p) - Color.green(body)) > 48 || abs(Color.blue(p) - Color.blue(body)) > 48) return
        queue[tail++] = index
    }
    add(center)
    var head = 0
    while (head < tail) {
        val index = queue[head++]
        val p = pixels[index]
        val detail = ((Color.red(p) - Color.red(body) + Color.green(p) - Color.green(body) +
            Color.blue(p) - Color.blue(body)) / 9).coerceIn(-16, 16)
        pixels[index] = Color.argb(Color.alpha(p), (Color.red(tone) + detail).coerceIn(0, 255),
            (Color.green(tone) + detail).coerceIn(0, 255), (Color.blue(tone) + detail).coerceIn(0, 255))
        if (index % w > 0) add(index - 1)
        if (index % w < w - 1) add(index + 1)
        if (index >= w) add(index - w)
        if (index < pixels.size - w) add(index + w)
    }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).also { it.density = image.density }
}
