package io.github.kazewwk.kmeext.visuallint

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.NinePatch
import android.graphics.Shader
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.NinePatchDrawable
import android.view.View
import android.widget.ImageView
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.render.BackgroundSpec
import io.github.kazewwk.kmeext.render.BlurMode
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.render.NinePatchGuides
import io.github.kazewwk.kmeext.render.KmeerAuthorBubblePatch
import kotlin.math.abs

internal data class Placement(
    val view: View, val source: Any, val width: Float, val height: Float, val drawn: RectF,
    val resolutionExemption: String? = null,
    val minimumCoverScale: Double? = null,
    val shapeBitmap: Bitmap? = source as? Bitmap,
) {
    val resolution: Double get() = minOf(width / drawn.width(), height / drawn.height()).toDouble()
    val distortion: Double get() = abs(drawn.width() * height / (drawn.height() * width) - 1).toDouble()
    fun failsResolution() = resolutionExemption == null && resolution < .75 &&
        (minimumCoverScale == null || 1.0 / resolution > minimumCoverScale + 0.0001)
}

// The adapter bench runs against the actual renderer. Read the destination written by ImagePlacement
// on the final draw, plus the decode's original source dimensions. No production observer is needed.
internal fun rendererPlacements(scene: VisualScene, views: List<View>, geometry: ViewGeometry): List<Placement> = buildList {
    fun coverScale(view: View, width: Float, height: Float): Double =
        RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()).let { viewport ->
            geometry.matrix(view).mapRect(viewport)
            maxOf(viewport.width() / width, viewport.height() / height).toDouble()
        }
    for (wallpaper in views.filterIsInstance<BackgroundLayerView>()) {
        for (layer in wallpaper.walk()) {
            if (geometry.visible(layer).isEmpty || !layer.javaClass.name.endsWith("\$Layer")) continue
            val spec = layer.field("spec")
            val animated = layer.field("animation").takeIf { layer.field("playingAnimation") == true }
            val picture = layer.field("image")
            val size = when {
                animated != null -> sourceSize(animated, "getWidth", "getHeight")
                picture != null -> (picture.field("sourceWidth") as Float) to (picture.field("sourceHeight") as Float)
                else -> continue
            }
            val source = when (spec) {
                is BackgroundSpec.Image -> spec.asset
                is BackgroundSpec.Animated -> spec.asset
                else -> picture ?: animated ?: continue
            }
            val destination = RectF(layer.field("dest") as RectF)
            geometry.matrix(layer).mapRect(destination)
            val image = spec as? BackgroundSpec.Image
            val blur = (image?.blurDp ?: 0f).coerceIn(0f, 128f) * layer.resources.displayMetrics.density
            val exemption = when {
                picture?.field("tile") != null -> "tiled source"
                image?.blurMode == BlurMode.KMEER -> "Kmeer blur"
                blur >= 8f -> "display blur ≥ 8px"
                else -> null
            }
            if (!destination.isEmpty) {
                val original = (picture?.field("bitmap") as? Bitmap)?.takeIf {
                    blur == 0f && animated == null && it.width.toFloat() == size.first && it.height.toFloat() == size.second
                }
                add(Placement(layer, source, size.first, size.second, destination, exemption,
                    coverScale(layer, size.first, size.second), original))
            }
        }
    }
    for (view in views) {
        if (geometry.visible(view).isEmpty) continue
        var image = view.background as? BitmapDrawable
        if (image == null && view is ImageView && (view.width >= geometry.box(views.first()).width() / 2 ||
                view.javaClass.simpleName.contains("BGView"))) image = view.drawable as? BitmapDrawable
        if (image == null && view === scene.wallpaper?.backdrop && view is ImageView) {
            image = view.drawable?.chain()?.filterIsInstance<BitmapDrawable>()?.firstOrNull()
        }
        if (image == null) continue
        val pattern = listOf(image.tileModeX, image.tileModeY).any { it == Shader.TileMode.REPEAT || it == Shader.TileMode.MIRROR }
        val imageDrawable = (view as? ImageView)?.drawable
        val drawsImage = imageDrawable?.chain()?.any { it === image } == true
        val drawn = if (pattern) RectF(0f, 0f, image.intrinsicWidth.toFloat(), image.intrinsicHeight.toFloat())
            else RectF(image.bounds)
        if (view is ImageView && drawsImage) {
            view.imageMatrix.mapRect(drawn)
            drawn.offset(view.paddingLeft.toFloat(), view.paddingTop.toFloat())
        }
        geometry.matrix(view).mapRect(drawn)
        if (!drawn.isEmpty) {
            val bitmap = image.bitmap
            val width = bitmap.width.toFloat()
            val height = bitmap.height.toFloat()
            val cover = if (view === scene.wallpaper?.backdrop) coverScale(view, width, height) else null
            add(Placement(view, bitmap, width, height, drawn, if (pattern) "bitmap pattern" else null, cover))
        }
    }
}

/** A solid or monotonic gradient fill with a rectangular or rounded outline. */
internal fun Bitmap.isSimpleShape(): Boolean {
    if (config == Bitmap.Config.HARDWARE) return false
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    fun isFill(horizontal: Boolean): Boolean {
        val across = if (horizontal) width else height
        val along = if (horizontal) height else width
        val middle = across / 2
        fun pixel(x: Int, y: Int) = pixels[if (horizontal) y * width + x else x * width + y]
        val colors = (0 until along).map { pixel(middle, it) }
        val first = colors.indexOfFirst { Color.alpha(it) > 0 }
        val last = colors.indexOfLast { Color.alpha(it) > 0 }
        val channels = intArrayOf(16, 8, 0)
        for (y in 0 until along) {
            val center = colors[y]
            val opacity = Color.alpha(center)
            if (opacity == 0 && y in first..last) return false
            for (x in 0 until across) {
                val value = pixel(x, y)
                val alpha = Color.alpha(value)
                val next = if (x < middle) pixel(x + 1, y) else if (x > middle) pixel(x - 1, y) else center
                // The only cross-axis variation allowed is antialiasing at the outline.
                if (alpha > Color.alpha(next)) return false
                if (alpha == 0) continue
                if (channels.any { shift ->
                    abs((value shr shift and 255) - (center shr shift and 255)) * alpha > 3 * 255
                }) return false
            }
        }
        if (first < 0) return true
        // Stripes and other repeating artwork must still be checked for stretch.
        val alpha = (first..last).map { Color.alpha(colors[it]) }
        val peak = alpha.indexOf(alpha.max())
        if (alpha.take(peak + 1).zipWithNext().any { (a, b) -> b < a } ||
            alpha.drop(peak).zipWithNext().any { (a, b) -> b > a }) return false
        return channels.all { shift ->
            val profile = (first..last).map { colors[it] shr shift and 255 }
            profile.zipWithNext().all { (a, b) -> b >= a - 1 } || profile.zipWithNext().all { (a, b) -> b <= a + 1 }
        }
    }
    return isFill(true) || isFill(false)
}

private fun sourceSize(source: Any, width: String, height: String): Pair<Float, Float> =
    (source.javaClass.getMethod(width).apply { isAccessible = true }.invoke(source) as Int).toFloat() to
        (source.javaClass.getMethod(height).apply { isAccessible = true }.invoke(source) as Int).toFloat()

private fun Any.field(name: String): Any? = javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)

internal fun Drawable.patches(): Sequence<NinePatchDrawable> = when (this) {
    is android.graphics.drawable.DrawableContainer -> current.takeUnless { it === this }?.patches() ?: emptySequence()
    is NinePatchDrawable -> sequenceOf(this)
    is DrawableWrapper -> drawable?.patches() ?: emptySequence()
    is LayerDrawable -> (0 until numberOfLayers).asSequence().flatMap { getDrawable(it).patches() }
    else -> emptySequence()
}

internal fun patchContent(drawable: Drawable, width: Int, height: Int): Rect? {
    if (drawable.patches().none()) return null
    val padding = Rect()
    drawable.getPadding(padding)
    return Rect(padding.left, padding.top, width - padding.right, height - padding.bottom)
}

internal fun visibleBackground(view: View): Rect? {
    val drawable = view.background ?: return null
    patchContent(drawable, view.width, view.height)?.let { return it }
    return paintedBackground(view)
}

internal fun paintedBackground(view: View): Rect? {
    val drawable = view.background ?: return null
    if (drawable.bounds.isEmpty) drawable.setBounds(0, 0, view.width, view.height)
    return Mask.draw(Rect(drawable.bounds), drawable::draw).ink().takeUnless(Rect::isEmpty)
}

internal fun paintedBackground(view: View, geometry: ViewGeometry, drawable: Drawable): Mask =
    Mask.draw(geometry.box(view, drawable.bounds)) { canvas ->
        canvas.concat(geometry.matrix(view))
        drawable.draw(canvas)
    }

fun referenceBubbleEdges(bubbles: List<Bubble>, root: View): List<Rect?> {
    val g = ViewGeometry(root)
    return bubbles.map { bubble ->
        if (bubble.view.background?.patches()?.none() != false) return@map null
        paintedBackground(bubble.view)?.let {
            val row = g.box(bubble.row)
            g.box(bubble.view, it).apply { offset(-row.left, -row.top) }
        }
    }
}

internal fun Drawable.authorPatch(): NinePatchDrawable? = when (this) {
    is KmeerAuthorBubblePatch -> drawable as? NinePatchDrawable
    is DrawableWrapper -> drawable?.authorPatch()
    is android.graphics.drawable.DrawableContainer -> current.takeUnless { it === this }?.authorPatch()
    is LayerDrawable -> (0 until numberOfLayers).firstNotNullOfOrNull { getDrawable(it).authorPatch() }
    else -> null
}

internal fun NinePatchDrawable.guides(): NinePatchGuides? {
    val chunk = nativePatch()?.let(VisualNinePatchShadow::chunk) ?: sourceBitmap()?.ninePatchChunk
    return chunk?.let(NinePatchFactory::parseChunk)
}

internal fun NinePatchDrawable.targetDensity(): Int = field("mTargetDensity") as Int

/** Compare the size of the fixed artwork after Android's target-density conversion. */
internal fun NinePatchDrawable.fixedAspectError(transform: Matrix): Double? {
    val bitmap = sourceBitmap() ?: return null
    val guides = guides() ?: return null
    fun fixedSize(size: Int, divs: IntArray) =
        size - divs.indices.step(2).sumOf { divs[it + 1] - divs[it] }
    val width = fixedSize(bitmap.width, guides.xDivs)
    val height = fixedSize(bitmap.height, guides.yDivs)
    if (width == 0 || height == 0 || bounds.isEmpty) return null
    val scale = if (bitmap.density == Bitmap.DENSITY_NONE) 1f else targetDensity().toFloat() / bitmap.density
    val displayedWidth = minOf(width * scale, bounds.width().toFloat())
    val displayedHeight = minOf(height * scale, bounds.height().toFloat())
    val axes = floatArrayOf(displayedWidth, 0f, 0f, displayedHeight)
    transform.mapVectors(axes)
    val ratioX = kotlin.math.hypot(axes[0], axes[1]) / width
    val ratioY = kotlin.math.hypot(axes[2], axes[3]) / height
    return if (ratioY > 0) abs(ratioX / ratioY - 1).toDouble() else null
}

private fun NinePatchDrawable.nativePatch() = field("mNinePatchState")?.field("mNinePatch") as? NinePatch
internal fun NinePatchDrawable.sourceBitmap(): Bitmap? = nativePatch()?.field("mBitmap") as? Bitmap

// Repeatable guide check. Within a stretch band, adjacent slices should be the same artwork
// (uniform or translationally invariant). A sharp internal change in both channels/coverage
// across a substantial part of a slice means a fixed motif will be stretched.
internal fun stretchCrossesArtwork(bitmap: Bitmap, x: IntArray, y: IntArray): Boolean {
    fun crosses(guides: IntArray, horizontal: Boolean): Boolean {
        val span = if (horizontal) bitmap.height else bitmap.width
        for ((start, end) in guides.toList().chunked(2).filter { it.size == 2 }) {
            for (position in start + 1 until end) {
                var different = 0
                for (cross in 0 until span) {
                    val a = if (horizontal) bitmap.getPixel(position - 1, cross) else bitmap.getPixel(cross, position - 1)
                    val b = if (horizontal) bitmap.getPixel(position, cross) else bitmap.getPixel(cross, position)
                    if (abs(Color.alpha(a) - Color.alpha(b)) >= 64 ||
                        (Color.alpha(a) >= 64 && Color.alpha(b) >= 64 && abs(lightness(a) - lightness(b)) >= 20)
                    ) different++
                }
                if (different >= maxOf(2, span / 10)) return true
            }
        }
        return false
    }
    return crosses(x, true) || crosses(y, false)
}

internal fun NinePatchDrawable.stretchCrossesArtwork(): Boolean {
    val bitmap = sourceBitmap() ?: return false
    val guides = guides() ?: return false
    return stretchCrossesArtwork(bitmap, guides.xDivs, guides.yDivs)
}

internal fun imageCoverage(scene: VisualScene, order: List<View>, g: ViewGeometry, final: Pixels, placements: List<Placement>): BooleanArray {
    val hiddenViews = order.filter { view ->
        !g.visible(view).isEmpty && (view in scene.avatars ||
            view is BackgroundLayerView && placements.any { it.view.isInside(view) })
    }.associateWith { it.alpha }
    val hiddenDrawables = order.asSequence().filter { it !in hiddenViews && !g.visible(it).isEmpty }.flatMap { view ->
        sequenceOf(view.background, (view as? ImageView)?.drawable).filterNotNull()
            .filter { drawable -> drawable.chain().any { it is BitmapDrawable } }
    }.distinct().associateWith { it.alpha }
    if (hiddenViews.isEmpty() && hiddenDrawables.isEmpty()) return BooleanArray(final.data.size)

    // Isolate the image contribution while retaining any chrome painted in front of it.
    val backing = try {
        hiddenViews.keys.forEach { it.alpha = 0f }
        hiddenDrawables.keys.forEach { it.alpha = 0 }
        val bitmap = screenshot(scene.root)
        try { Pixels(bitmap) } finally { bitmap.recycle() }
    } finally {
        hiddenViews.forEach { (view, alpha) -> view.alpha = alpha }
        hiddenDrawables.forEach { (drawable, alpha) -> drawable.alpha = alpha }
    }
    return BooleanArray(final.data.size) { final.data[it] != backing.data[it] }
}
