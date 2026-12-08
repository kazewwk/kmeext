package io.github.kazewwk.kmeext.visuallint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.kazewwk.kmeext.render.ListFadeGeometry
import kotlin.math.ceil
import kotlin.math.floor

enum class Rule { V1, V2, V3, V4, V5, V6, V7, V8, V8b, V8c, V9, V10, V11, V12, V13, V14, V15, V16, V17, V18 }

data class Finding(val rule: Rule, val element: String, val box: Rect, val measured: String)

data class Control(
    val view: View, val role: String, val icon: View? = null, val iconUsesBackground: Boolean = false,
    val iconTextLength: Int = 0, val authorArtwork: Boolean = false,
    /** V2 applies to the host’s tintable chrome actions and bottom navigation icons. */
    val operationIcon: Boolean = false,
)
data class Column(val list: String, val role: String, val view: View, val right: Boolean = false)
data class Bubble(
    val row: View, val view: View, val content: List<View>, val self: Boolean, val role: String = "text",
    /** Reference artwork edges relative to its row, in capture pixels at the same density. */
    val reference: Rect? = null,
    val checkNativeCard: Boolean = false,
)
data class Seam(val upper: View, val lower: View, val designedDivider: Boolean = false)

/** Text drawn by a host widget with its own Layout and Paint. */
data class HostText(val view: View, val layout: Layout, val left: Int, val top: Int,
    val suppressInk: ((Boolean) -> Unit)? = null,
)

/** Entries that share an interaction area, such as a title bar's trailing actions. */
data class IconGroup(val name: String, val entries: List<android.widget.ImageView>)

/** Exposed wallpaper area in root coordinates, when the resolved theme calls for image artwork. */
data class WallpaperArea(val box: Rect, val expected: Boolean = true, val backdrop: View? = null)

data class VisualScene(
    val root: View,
    val host: View = root,
    val controls: List<Control> = emptyList(),
    val columns: List<Column> = emptyList(),
    val bubbles: List<Bubble> = emptyList(),
    val seams: List<Seam> = emptyList(),
    val ellipsisAllowed: Set<TextView> = emptySet(),
    val protected: Set<View> = emptySet(),
    val chrome: Set<View> = emptySet(),
    val viewport: View? = null,
    val dark: Boolean = false,
    val hostText: () -> List<HostText> = { emptyList() },
    val checkNativePadding: Boolean = false,
    val occluders: Set<View> = emptySet(),
    val iconGroups: List<IconGroup> = emptyList(),
    val wallpaper: WallpaperArea? = null,
    val shapes: List<View> = emptyList(),
    val textBackingComponents: Set<View> = emptySet(),
    /** Avatars form image regions even when the host renders them with a placeholder drawable. */
    val avatars: Set<View> = emptySet(),
)

data class NativeControl(val box: Rect, val enabled: Boolean, val clickable: Boolean)

data class ElementBox(val path: String, val box: Rect)

data class ShadowContrast(
    val path: String, val box: Rect, val line: Int, val halo: Double?, val outside: Double?, val threshold: Double,
)

data class Frame(
    val findings: List<Finding>,
    val geometry: Map<String, ElementBox>,
    val controls: Map<String, NativeControl>,
    val pixels: Pixels,
    val density: Float,
    val shadowContrast: List<ShadowContrast> = emptyList(),
    val shapes: Map<String, ShapeEdges> = emptyMap(),
    val measurements: List<Finding> = emptyList(),
)

data class ShapeEdges(val element: ElementBox, val rows: IntArray, val columns: IntArray)

class Pixels(val width: Int, val height: Int, val data: IntArray) {
    constructor(bitmap: Bitmap) : this(bitmap.width, bitmap.height, IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    })

    operator fun get(x: Int, y: Int): Int = data[y * width + x]
    val box get() = Rect(0, 0, width, height)
}

fun screenshot(root: View): Bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also {
    root.draw(Canvas(it))
}

internal fun View.walk(): Sequence<View> = sequence {
    yield(this@walk)
    if (this@walk is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).walk())
}

internal fun View.isInside(parent: View): Boolean =
    generateSequence(this) { it.parent as? View }.any { it === parent }

internal fun View.path(): String = generateSequence(this) { it.parent as? View }.toList()
    .asReversed().joinToString("/") { view ->
        val group = view.parent as? ViewGroup
        val name = view.javaClass.simpleName.ifEmpty { "View" }
        val ordinal = group?.let { parent ->
            (0 until parent.indexOfChild(view)).count { parent.getChildAt(it).javaClass == view.javaClass }
        } ?: 0
        val idName = if (view.id == View.NO_ID) "" else "#0x${view.id.toUInt().toString(16)}"
        val description = view.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { "[$it]" }.orEmpty()
        "$name$idName[$ordinal]$description"
    }

internal class ViewGeometry(private val root: View) {
    private val listFadeTags = intArrayOf(ListFadeGeometry.ENGINE_TAG, ListFadeGeometry.QQ_TAG)
    private val transforms = mutableMapOf<View, Matrix>()
    private val visible = mutableMapOf<View, Rect>()

    fun matrix(view: View): Matrix = transforms.getOrPut(view) {
        Matrix().apply {
            if (view === root) return@apply
            val parent = view.parent as? View ?: return@apply
            set(matrix(parent))
            preTranslate((view.left - parent.scrollX).toFloat(), (view.top - parent.scrollY).toFloat())
            preConcat(view.matrix)
        }
    }

    fun box(view: View, local: Rect = Rect(0, 0, view.width, view.height)): Rect {
        val mapped = RectF(local)
        matrix(view).mapRect(mapped)
        return Rect(floor(mapped.left).toInt(), floor(mapped.top).toInt(), ceil(mapped.right).toInt(), ceil(mapped.bottom).toInt())
    }

    fun visible(view: View): Rect = visible.getOrPut(view) {
        val result = box(view)
        fun intersect(next: Rect) {
            if (!result.intersect(next)) result.setEmpty()
        }
        for (ancestor in generateSequence(view) { it.parent as? View }.takeWhile { it.isInside(root) }) {
            if (ancestor.visibility != View.VISIBLE || ancestor.alpha <= 0f) {
                result.setEmpty()
                break
            }
            ancestor.clipBounds?.let { bounds ->
                bounds.offset(-ancestor.scrollX, -ancestor.scrollY)
                intersect(box(ancestor, bounds))
            }
            for (tag in listFadeTags) {
                val fade = ancestor.getTag(tag) as? ListFadeGeometry
                fade?.viewportClip?.let { intersect(box(ancestor, it)) }
            }
            if (ancestor is ViewGroup && ancestor !== view) {
                if (ancestor.clipChildren) intersect(box(ancestor))
                if (ancestor.clipToPadding && (ancestor.paddingLeft + ancestor.paddingTop +
                        ancestor.paddingRight + ancestor.paddingBottom > 0)) {
                    intersect(box(ancestor, Rect(ancestor.paddingLeft, ancestor.paddingTop,
                        ancestor.width - ancestor.paddingRight, ancestor.height - ancestor.paddingBottom)))
                }
            }
        }
        intersect(box(root))
        result
    }

    fun drawingOrder(): List<View> = buildList {
        fun visit(view: View) {
            add(view)
            if (view !is ViewGroup) return
            val children = view.childrenInDrawingOrder()
            children.sortedBy { it.z }.forEach(::visit)
        }
        visit(root)
    }

    // Custom child draw order is protected on API 27. The public single-index overload is API 29.
    private fun ViewGroup.childrenInDrawingOrder(): List<View> =
        (0 until childCount).map { getChildAt(getChildDrawingOrder(it)) }
}

const val DECORATION_TAG = 0x76656c0a
