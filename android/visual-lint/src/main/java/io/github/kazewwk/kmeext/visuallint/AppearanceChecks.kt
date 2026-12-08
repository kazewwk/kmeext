package io.github.kazewwk.kmeext.visuallint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.view.View
import android.widget.ImageView
import io.github.kazewwk.kmeext.render.ArtworkDrawable
import io.github.kazewwk.kmeext.render.dominantArtworkColor
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import kotlin.math.abs
import kotlin.math.sqrt

internal fun wallpaperFindings(
    scene: VisualScene, pixels: Pixels, geometry: ViewGeometry, placements: List<Placement>,
    measurements: MutableList<Finding>,
): List<Finding> {
    val wallpaper = scene.wallpaper?.takeIf { it.expected } ?: return emptyList()
    val area = Rect(wallpaper.box)
    if (!area.intersect(pixels.box) || area.width() < 16 || area.height() < 16) return emptyList()
    val (spread, uniform) = uniformWallTiles(pixels, area)
    val measured = "RGB σ ${number(spread)} (threshold 2.5), ${number(uniform * 100)}% of tiles σ < 1.5 (threshold 90%)"
    if (spread >= 2.5 || uniform < .90) {
        measurements += Finding(Rule.V14, scene.host.path(), area, measured)
        return emptyList()
    }
    val backdrop = wallpaper.backdrop
    if (backdrop != null && !geometry.visible(backdrop).isEmpty) {
        val artwork = placements.filter {
            it.view.isInside(backdrop) && RectF.intersects(it.drawn, RectF(area))
        }.map { it.view }.distinct()
        if (artwork.isNotEmpty()) {
            // Only grant the blank-margin exception when removing the loaded picture
            // changes the exposed pixels. An opaque replacement can hide a loaded image.
            val alphas = artwork.associateWith { it.alpha }
            val contribution = try {
                artwork.forEach { it.alpha = 0f }
                val bitmap = screenshot(scene.root)
                try {
                    val withoutArt = Pixels(bitmap)
                    val step = maxOf(2, minOf(area.width(), area.height()) / 48)
                    var changed = 0
                    var sampled = 0
                    for (y in area.top until area.bottom step step) for (x in area.left until area.right step step) {
                        sampled++
                        if (pixelsVisiblyDiffer(pixels[x, y], withoutArt[x, y])) changed++
                    }
                    changed.toDouble() / sampled
                } finally {
                    bitmap.recycle()
                }
            } finally {
                alphas.forEach { (view, alpha) -> view.alpha = alpha }
            }
            val proof = "$measured; image affects ${number(contribution * 100)}% of exposed samples (minimum 90%)"
            measurements += Finding(Rule.V14, scene.host.path(), area, proof)
            if (contribution >= .90) return emptyList()
            return listOf(Finding(Rule.V14, scene.host.path(), area, proof))
        }
    }
    return listOf(Finding(Rule.V14, scene.host.path(), area, "$measured; no contributing image"))
}

private fun uniformWallTiles(pixels: Pixels, area: Rect): Pair<Double, Double> {
    // Inspect tiles within the exposed area. A row of text or a status glyph must not
    // make an otherwise uniform replacement pass the check.
    val step = maxOf(2, minOf(area.width(), area.height()) / 48)
    val tile = maxOf(4 * step, minOf(area.width(), area.height()) / 4)
    fun deviation(sums: DoubleArray, squares: DoubleArray, count: Int): Double =
        sqrt(squares.indices.sumOf { squares[it] / count - (sums[it] / count) * (sums[it] / count) }
            .coerceAtLeast(0.0) / 3)

    val total = DoubleArray(3)
    val totalSquares = DoubleArray(3)
    var totalCount = 0
    var uniform = 0
    var tiles = 0
    for (top in area.top..area.bottom - tile step tile) for (left in area.left..area.right - tile step tile) {
        val sums = DoubleArray(3)
        val squares = DoubleArray(3)
        var count = 0
        for (y in top until top + tile step step) for (x in left until left + tile step step) {
            val color = pixels[x, y]
            for (channel in 0..2) {
                val value = color shr (channel * 8) and 255
                sums[channel] += value.toDouble()
                squares[channel] += (value * value).toDouble()
            }
            count++
        }
        if (deviation(sums, squares, count) < 1.5) uniform++
        tiles++
        for (channel in 0..2) {
            total[channel] += sums[channel]
            totalSquares[channel] += squares[channel]
        }
        totalCount += count
    }
    // A gentle gradient can have nearly uniform tiles while varying across the region.
    return if (tiles == 0) 0.0 to 0.0
        else deviation(total, totalSquares, totalCount) to uniform.toDouble() / tiles
}

internal fun Drawable.chain(): Sequence<Drawable> = generateSequence(this) {
    when {
        it is DrawableWrapper -> it.drawable
        it.current !== it -> it.current
        else -> null
    }
}

private fun ImageView.authoredBitmap(): BitmapDrawable? {
    val parts = drawable?.chain()?.toList().orEmpty()
    val art = parts.indexOfFirst { it is ArtworkDrawable }
    return if (art < 0) null else parts.drop(art + 1).filterIsInstance<BitmapDrawable>().lastOrNull()
}

internal fun artworkFindings(scene: VisualScene, g: ViewGeometry): List<Finding> = buildList {
    val checked = mutableMapOf<ImageView, Boolean>()
    for (group in scene.iconGroups) {
        val visible = group.entries.distinct().filter { it.drawable != null && !g.visible(it).isEmpty }
        val paintedAuthor = visible.filter { entry ->
            checked.getOrPut(entry) {
                val source = entry.authoredBitmap() ?: return@getOrPut false
                val bitmap = source.bitmap
                val palette = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(palette, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                val multicolor = dominantArtworkColor(palette) == null
                if (multicolor) {
                    val difference = iconColorDifference(entry, source)
                    if (difference > 3f) add(Finding(Rule.V18, entry.path(), g.visible(entry),
                        "author icon hue Δ ${number(difference.toDouble())}° or changed paint"))
                }
                multicolor
            }
        }
        val native = visible.filter { it.authoredBitmap() == null && it.drawable?.chain()?.none { part -> part is ArtworkDrawable } == true }
        if (paintedAuthor.isNotEmpty() && native.isNotEmpty()) {
            for (entry in native) add(Finding(Rule.V13, entry.path(), g.visible(entry),
                "${group.name} mixes author multicolor artwork with a native icon"))
        }
    }
}

private fun iconColorDifference(view: ImageView, source: BitmapDrawable): Float {
    val actual = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    val expected = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    val original = BitmapDrawable(view.resources, source.bitmap).apply {
        setFilterBitmap(source.paint.isFilterBitmap)
    }
    fun paint(target: Bitmap, drawable: Drawable) {
        val canvas = Canvas(target)
        canvas.translate(view.paddingLeft.toFloat(), view.paddingTop.toFloat())
        canvas.concat(view.imageMatrix)
        drawable.draw(canvas)
    }
    return try {
        paint(actual, view.drawable)
        original.bounds = source.copyBounds()
        paint(expected, original)
        val reference = Pixels(expected)
        val current = Pixels(actual)
        val a = FloatArray(3)
        val b = FloatArray(3)
        var largestDifference = 0f
        for (index in reference.data.indices) {
            val target = reference.data[index]
            if (Color.alpha(target) < 224) continue
            val observed = current.data[index]
            Color.colorToHSV(target, a)
            Color.colorToHSV(observed, b)
            val delta = abs(a[0] - b[0])
            val difference = when {
                Color.alpha(observed) < 200 || abs(a[1] - b[1]) > .08f || abs(a[2] - b[2]) > .08f -> 180f
                a[1] >= .18f && a[2] >= .12f -> minOf(delta, 360 - delta)
                else -> 0f
            }
            largestDifference = maxOf(largestDifference, difference)
        }
        largestDifference
    } finally {
        actual.recycle()
        expected.recycle()
    }
}

internal fun componentShapes(scene: VisualScene, g: ViewGeometry): Map<String, ShapeEdges> = buildMap {
    for (view in (scene.shapes + scene.bubbles.map(Bubble::view)).distinct()) {
        val drawable = view.background ?: continue
        val bounds = g.visible(view)
        if (bounds.isEmpty || !bounds.contains(g.box(view))) continue
        val mask = Mask.draw(bounds) { canvas ->
            canvas.concat(g.matrix(view))
            if (drawable is KmeerBubbleDrawable) drawable.drawBodyMask(canvas) else drawable.draw(canvas)
        }
        var maxAlpha = 0
        for (y in bounds.top until bounds.bottom) for (x in bounds.left until bounds.right) {
            maxAlpha = maxOf(maxAlpha, mask.alpha(x, y))
        }
        if (maxAlpha == 0) continue
        val threshold = maxOf(1, maxAlpha / 2)
        val outline = Rect()
        for (y in bounds.top until bounds.bottom) for (x in bounds.left until bounds.right) {
            if (mask.alpha(x, y) >= threshold) outline.union(x, y, x + 1, y + 1)
        }
        val rows = IntArray(outline.height() * 2) { -1 }
        val columns = IntArray(outline.width() * 2) { -1 }
        for (y in outline.top until outline.bottom) for (x in outline.left until outline.right) {
            if (mask.alpha(x, y) < threshold) continue
            val row = (y - outline.top) * 2
            val column = (x - outline.left) * 2
            if (rows[row] < 0) rows[row] = x
            if (columns[column] < 0) columns[column] = y
            rows[row + 1] = x
            columns[column + 1] = y
        }
        val key = view.path()
        put(key, ShapeEdges(ElementBox(key, outline), rows, columns))
    }
}

internal fun compareShapes(light: Map<String, ShapeEdges>, dark: Map<String, ShapeEdges>): List<Finding> = buildList {
    for (key in light.keys + dark.keys) {
        val a = light[key]
        val b = dark[key]
        if (a == null || b == null) {
            val shape = (a ?: checkNotNull(b)).element
            add(Finding(Rule.V17, key, shape.box, "component silhouette missing in ${if (a == null) "light" else "dark"} mode"))
            continue
        }
        // Permit a one-pixel shift normal to the outline as well as along it.
        fun distance(from: IntArray, to: IntArray, origin: Int, targetOrigin: Int): Int =
            from.indices.filter { from[it] >= 0 }.maxOfOrNull { index ->
                val offset = index / 2 + origin - targetOrigin
                (-1..1).mapNotNull { delta ->
                    to.getOrNull((offset + delta) * 2 + index % 2)?.takeIf { it >= 0 }?.let { abs(it - from[index]) }
                }.minOrNull() ?: 2
            } ?: 0
        val first = a.element.box
        val second = b.element.box
        val delta = maxOf(
            abs(first.left - second.left), abs(first.top - second.top),
            abs(first.right - second.right), abs(first.bottom - second.bottom),
            distance(a.rows, b.rows, first.top, second.top), distance(b.rows, a.rows, second.top, first.top),
            distance(a.columns, b.columns, first.left, second.left), distance(b.columns, a.columns, second.left, first.left),
        )
        if (delta > 1) add(Finding(Rule.V17, key, second, "component bounds or corner silhouette differ by ${delta}px (limit 1px)"))
    }
}
