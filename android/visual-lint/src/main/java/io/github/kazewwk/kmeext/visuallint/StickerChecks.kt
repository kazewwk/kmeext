package io.github.kazewwk.kmeext.visuallint

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.NinePatchDrawable
import android.view.View
import io.github.kazewwk.kmeext.render.NinePatchFactory
import kotlin.math.abs

/**
 * Same fixed-corner/body split as the engine's Kmeer sticker layout. The lab-contract
 * renderer predates the engine's sticker mask, so derive it from the installed patch.
 */
internal fun stickerPatch(patch: NinePatchDrawable): NinePatchDrawable? {
    val image = patch.sourceBitmap() ?: return null
    val guides = patch.guides() ?: return null
    val width = image.width
    val height = image.height
    val pixels = Pixels(image).data
    val padding = guides.padding
    val content = Rect(padding.left, padding.top, width - padding.right, height - padding.bottom)
    if (content.isEmpty) return null
    val center = content.centerY() * width + content.centerX()
    val color = pixels[center]
    if (color ushr 24 < 32) return null
    val body = BooleanArray(pixels.size)
    val queue = IntArray(pixels.size)
    var tail = 0
    val shifts = intArrayOf(0, 8, 16)
    fun add(index: Int) {
        if (body[index]) return
        val pixel = pixels[index]
        if (pixel ushr 24 == 0 || shifts.any { shift ->
                abs((pixel ushr shift and 255) - (color ushr shift and 255)) > 24
            }) return
        body[index] = true
        queue[tail++] = index
    }
    add(center)
    var head = 0
    while (head < tail) {
        val index = queue[head++]
        if (index % width > 0) add(index - 1)
        if (index % width < width - 1) add(index + 1)
        if (index >= width) add(index - width)
        if (index < pixels.size - width) add(index + width)
    }
    val mask = IntArray(pixels.size)
    var hasSticker = false
    // Use the outer fixed corners. Internal fixed spacers between stretch bands are not corners.
    for (y in 0 until height) {
        if (y in guides.yDivs.first() until guides.yDivs.last()) continue
        for (x in 0 until width) {
            if (x in guides.xDivs.first() until guides.xDivs.last()) continue
            val index = y * width + x
            val alpha = pixels[index] ushr 24
            if (body[index] || alpha < 128) continue
            mask[index] = (alpha shl 24) or 0xffffff
            hasSticker = true
        }
    }
    if (!hasSticker) return null
    val bitmap = Bitmap.createBitmap(mask, width, height, Bitmap.Config.ARGB_8888).apply {
        density = image.density
    }
    val chunk = NinePatchFactory.buildChunk(width, height, guides)
    return NinePatchDrawable(null, bitmap, chunk, guides.padding, null).apply {
        setTargetDensity(patch.targetDensity())
        bounds = patch.bounds
    }
}

internal fun stickerOverlap(
    view: View, sticker: NinePatchDrawable, geometry: ViewGeometry, glyphBoxes: List<Rect>,
): Pair<Rect, Int> {
    val area = geometry.box(view, sticker.bounds)
    val glyphArea = Rect()
    glyphBoxes.forEach(glyphArea::union)
    if (!area.intersect(glyphArea)) return Rect() to 0
    val mask = Mask.draw(area) { canvas ->
        canvas.concat(geometry.matrix(view))
        sticker.draw(canvas)
    }
    val overlap = Rect()
    var count = 0
    for (y in area.top until area.bottom) for (x in area.left until area.right) {
        if (mask.alpha(x, y) < 128 || glyphBoxes.none { it.contains(x, y) }) continue
        overlap.union(x, y, x + 1, y + 1)
        count++
    }
    return overlap to count
}
