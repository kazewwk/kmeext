package io.github.kazewwk.kmeext.visuallint

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import java.util.Locale
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import io.github.kazewwk.kmeext.render.KmeerBubbleEdges
import io.github.kazewwk.kmeext.render.ListFadeGeometry
import kotlin.math.abs

// The Visual QA list plus reproducible charset round trips, e.g. "测试" UTF-8 as GBK
// produces 娴嬭瘯, and "你好" GBK as UTF-8 produces ���. See docs/VISUAL_QA.md and
// https://lab.cs.tsinghua.edu.cn/rust/slides/03-stdlib.pdf (中文乱码 table).
internal val MOJIBAKE = setOf("锟斤拷", "烫烫", "Ã", "â€", "ï¼", "娴嬭瘯", "涓枃", "浣犲ソ", "���", "�й�")

class VisualLint(private val scene: VisualScene, screenshot: Bitmap, private val nativeControls: Map<String, NativeControl> = emptyMap()) {
    private val pixels = Pixels(screenshot)
    private val g = ViewGeometry(scene.root)
    private val density = scene.root.resources.displayMetrics.density
    private val order = g.drawingOrder()
    private val stacking = order.withIndex().associate { it.value to it.index }
    private val findings = mutableListOf<Finding>()
    private val measurements = mutableListOf<Finding>()
    private val shadowContrast = mutableListOf<ShadowContrast>()
    private val textBoxes = mutableMapOf<View, Rect>()
    private val bubbleText = scene.bubbles.flatMapTo(mutableSetOf()) { it.content }
    private val bodyInk = mutableMapOf<View, Rect>()
    private val glyphLines = mutableMapOf<View, List<Rect>>()
    private val bubbleEdges = KmeerBubbleEdges()
    private val authoredGlyphMasks = mutableMapOf<View, Mask>()
    private val authorText = scene.bubbles.filter { it.view.background?.authorPatch() != null }
        .flatMap { it.content }.toSet()
    private val textRuns = (scene.host.walk().filterIsInstance<TextView>().mapNotNull { view ->
        view.displayLayout()?.let(view::hostText)
    }.toList() + scene.hostText()).associateBy { it.view }

    private data class FadeBand(val box: Rect, val rows: List<View>) {
        fun containsScrollingContent(view: View) = rows.any(view::isInside)
    }

    private data class ListFade(
        val view: View, val tag: Int, val effect: ListFadeGeometry, val viewport: Rect,
        val scrollable: Boolean, val bands: List<FadeBand>,
    )

    private val fixedControls = scene.controls.mapTo(linkedSetOf()) { it.view }
    private val fixedFadeTargets = scene.chrome + fixedControls
    private val listFades = order.flatMap { view ->
        listOf(ListFadeGeometry.ENGINE_TAG, ListFadeGeometry.QQ_TAG).mapNotNull { tag ->
            val effect = view.getTag(tag) as? ListFadeGeometry ?: return@mapNotNull null
            val visible = g.visible(view)
            val viewport = Rect(visible)
            scene.viewport?.let { if (!viewport.intersect(g.visible(it))) viewport.setEmpty() }
            val scrollable = view is ViewGroup &&
                (view.canScrollVertically(1) || view.canScrollVertically(-1) ||
                    view is android.widget.AbsListView || view is android.widget.ScrollView)
            val rows = if (scrollable) scrollingRows(view) else emptyList()
            val padded = g.box(view, Rect(view.paddingLeft, view.paddingTop,
                view.width - view.paddingRight, view.height - view.paddingBottom))
            val bands = effect.bands(view).mapNotNull { bounds ->
                val box = g.box(view, bounds)
                if (!box.intersect(visible)) return@mapNotNull null
                val atEdge = box.top == viewport.top || box.bottom == viewport.bottom ||
                    box.top == padded.top || box.bottom == padded.bottom
                val overlapping = if (atEdge && viewport.contains(box)) {
                    rows.filter { Rect.intersects(g.visible(it), box) }
                } else emptyList()
                FadeBand(box, overlapping.takeIf { it.all { row -> box.height() <= g.box(row).height() } }.orEmpty())
            }
            ListFade(view, tag, effect, viewport, scrollable, bands).takeIf { bands.isNotEmpty() }
        }
    }

    private val fadeBands = listFades.flatMap { it.bands }

    private fun scrollingRows(list: ViewGroup): List<View> {
        val stack = list.getChildAt(0)
        val parent = if (list.childCount == 1 && stack is android.widget.LinearLayout &&
            stack.orientation == android.widget.LinearLayout.VERTICAL) stack else list
        return (0 until parent.childCount).map(parent::getChildAt)
    }

    private fun fail(rule: Rule, view: View, measured: String, location: Rect = g.visible(view)) {
        val box = if (!location.isEmpty) Rect(location) else g.box(view)
        findings += Finding(rule, view.path(), box, measured)
    }

    fun inspect(): Frame {
        val placements = rendererPlacements(scene, order, g)
        text()
        icons()
        val decoration = decorations()
        val withoutDecor by lazy { withoutDecorations(decoration.keys) }
        controls(decoration) { withoutDecor }
        overlap(decoration) { withoutDecor }
        columns()
        bubbles()
        seams(placements)
        if (scene.dark) lightRegions(pixels, imageCoverage(scene, order, g, pixels, placements)).forEach { (box, fraction) ->
            fail(Rule.V10, scene.host, "L* > 85, area ${number(fraction * 100)}% ≥ 2%", box)
        }
        images(placements)
        findings += artworkFindings(scene, g)
        findings += wallpaperFindings(scene, pixels, g, placements, measurements)
        findings += SceneSurfaceChecks.findings(scene, g, textRuns.values.filter { !visibleText(it.view).isEmpty() })
        return Frame(findings.toList(), identityGeometry(), controlGeometry(scene), pixels, density,
            shadowContrast.toList(), componentShapes(scene, g), measurements.toList())
    }

    private fun visibleText(view: View): Rect {
        val box = Rect(g.visible(view))
        val viewport = scene.viewport
        val position = stacking[view] ?: return box
        for (occluder in scene.occluders) {
            if (view.isInside(occluder) || (stacking[occluder] ?: -1) <= position) continue
            val overlay = g.visible(occluder)
            if (overlay.left > box.left || overlay.right < box.right) continue
            if (overlay.top <= box.top && overlay.bottom > box.top) {
                box.top = minOf(box.bottom, overlay.bottom)
            } else if (overlay.bottom >= box.bottom && overlay.top < box.bottom) {
                box.bottom = maxOf(box.top, overlay.top)
            }
        }
        if (viewport == null || box.isEmpty || !view.isInside(viewport)) return box
        val viewportBox = g.visible(viewport)
        if (!box.intersect(viewportBox)) return Rect()
        // Native title and bottom chrome may share the scrolling viewport at its edges.
        val bars = scene.chrome.filter { !view.isInside(it) && (stacking[it] ?: -1) > position }.map(g::visible)
            .filter { !it.isEmpty && it.left <= viewportBox.left && it.right >= viewportBox.right }
            .sortedBy { it.top }
        var top = viewportBox.top
        var bottom = viewportBox.bottom
        for (bar in bars) if (bar.top <= top && bar.bottom > top) top = bar.bottom
        for (bar in bars.asReversed()) if (bar.top < bottom && bar.bottom >= bottom) bottom = bar.top
        box.top = maxOf(box.top, top)
        box.bottom = minOf(box.bottom, bottom)
        return box
    }

    private fun text() {
        val controlMasks = mutableMapOf<View, Mask>()
        val coverViews = fixedControls.flatMapTo(linkedSetOf()) { control ->
            generateSequence(control) { it.parent as? View }.takeWhile { it !== scene.root }
                .filter { it === control || it.background != null || it.foreground != null }
        }
        val backdrop by lazy { textBackdrop(scene.root, textRuns.values) }
        for ((view, run) in textRuns) {
            val box = visibleText(view)
            val layout = run.layout
            val widget = view as? TextView
            val content = layout.text
            if (box.isEmpty || content.isBlank()) continue
            val masks = textMasks(run, g)
            val mask = masks.glyph
            val ink = mask.ink(box)
            if (!ink.isEmpty) textBoxes[view] = ink
            if (view in bubbleText) bodyInk[view] = mask.ink(box, minAlpha = 96)
            if (view in authorText) {
                authoredGlyphMasks[view] = mask
                glyphLines[view] = (0 until layout.lineCount).mapNotNull { line ->
                    val lineBox = g.box(view, run.localLineBox(line))
                    if (lineBox.intersect(box)) mask.ink(lineBox).takeUnless(Rect::isEmpty) else null
                }
            }
            val sp = TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, layout.paint.textSize, view.resources.displayMetrics)
            val large = sp >= 18f - .01f || sp >= 14f - .01f &&
                (layout.paint.typeface?.isBold == true || layout.paint.isFakeBoldText)
            val limit = if (large) 3.0 else 4.5
            val replacement = scene.controls.any { it.view == view && it.iconUsesBackground } ||
                widget?.background is io.github.kazewwk.kmeext.render.ArtworkDrawable &&
                android.graphics.Color.alpha(widget.currentTextColor) == 0
            if (!replacement) {
                val position = stacking[view] ?: -1
                val covers = coverViews.filter { control ->
                    (stacking[control] ?: -1) > position && !control.isInside(view) && !view.isInside(control) &&
                        Rect.intersects(g.visible(control), ink) &&
                        generateSequence(control) { it.parent as? View }.all { it.alpha == 1f }
                }.map { control ->
                    controlMasks.getOrPut(control) {
                        Mask.draw(g.visible(control)) { canvas ->
                            canvas.concat(g.matrix(control))
                            canvas.translate(-control.scrollX.toFloat(), -control.scrollY.toFloat())
                            control.draw(canvas)
                        }
                    }
                }
                val visibleInk = masks.contrastInk.withoutOpaqueCover(covers)
                for (line in 0 until layout.lineCount) {
                    val fullLine = g.box(view, run.localLineBox(line))
                    val lineBox = Rect(fullLine)
                    if (!lineBox.intersect(box)) continue
                    for (band in fadeBands) {
                        if (fixedFadeTargets.any(view::isInside) || !band.containsScrollingContent(view) || !Rect.intersects(band.box, lineBox)) continue
                        if (band.box.left > lineBox.left || band.box.right < lineBox.right) continue
                        if (band.box.top <= lineBox.top) lineBox.top = maxOf(lineBox.top, band.box.bottom)
                        else if (band.box.bottom >= lineBox.bottom) lineBox.bottom = minOf(lineBox.bottom, band.box.top)
                    }
                    val glyph = visibleInk.ink(lineBox)
                    if (glyph.isEmpty) continue
                    if (visibleInk !== masks.contrastInk || lineBox.top != fullLine.top || lineBox.bottom != fullLine.bottom) {
                        val fullGlyph = masks.contrastInk.ink(fullLine)
                        if (glyph.height() * 2 < fullGlyph.height()) continue
                    }
                    val outside = contrastOnBackdrop(pixels, backdrop, visibleInk, lineBox)
                    if (masks.halo == null) {
                        if (outside != null) {
                            measurements += Finding(Rule.V1, view.path(), glyph,
                                "line ${line + 1}: ${number(outside)}:1, minimum $limit:1")
                            if (outside < limit) fail(Rule.V1, view, "line ${line + 1}: ${number(outside)}:1 < $limit:1", glyph)
                        }
                    } else {
                        val halo = localContrast(pixels, visibleInk, lineBox, masks.reach, searchPastGap = false) { x, y ->
                            mask.alpha(x, y) == 0 && masks.halo.alpha(x, y) >= 4
                        }
                        shadowContrast += ShadowContrast(view.path(), glyph, line + 1, halo, outside, limit)
                        val contrast = halo ?: outside
                        if (contrast != null && contrast < limit) {
                            val sample = if (halo != null) "halo" else "outside (halo unavailable)"
                            val note = outside?.let { ", outside shadow ${number(it)}:1" }.orEmpty()
                            fail(Rule.V1, view, "line ${line + 1}: $sample ${number(contrast)}:1 < $limit:1$note", glyph)
                        }
                    }
                }
            }
            val original = widget?.text?.takeUnless { it.isEmpty() } ?: widget?.hint ?: content
            glyphs(view, layout.paint, widget?.transformationMethod?.getTransformation(original, view) ?: original)
            val available = view.height - (widget?.compoundPaddingTop ?: view.paddingTop) -
                (widget?.compoundPaddingBottom ?: view.paddingBottom)
            val ellipsized = (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }
            val requiredHeight = run.fallbackHeight(ellipsized)
            val last = layout.lineCount - 1
            val end = if (last >= 0) layout.getLineEnd(last) else 0
            val missingLine = end < content.length || content.endsWith('\n') &&
                (last < 0 || layout.getLineStart(last) != content.length)
            // Line width includes the trailing separator consumed at a soft wrap.
            val widest = (0 until layout.lineCount).maxOfOrNull(layout::getLineMax) ?: 0f
            val availableWidth = view.width - (widget?.compoundPaddingLeft ?: view.paddingLeft) -
                (widget?.compoundPaddingRight ?: view.paddingRight)
            if (ellipsized && widget !in scene.ellipsisAllowed) {
                fail(Rule.V4, view, "ellipsis outside native nickname/preview/title")
            } else if ((!ellipsized && (requiredHeight > available || missingLine ||
                    view !is EditText && widest > availableWidth + 1f)) ||
                ellipsized && requiredHeight > available) {
                fail(Rule.V4, view, "needs ${number(widest.toDouble())}×${requiredHeight}px with fallback, available " +
                    "${availableWidth}×${available}px, ${layout.lineCount} lines, laid out $end/${content.length} UTF-16 units")
            }
        }
    }

    private fun glyphs(view: View, effectivePaint: Paint, text: CharSequence) {
        val problems = linkedSetOf<String>()
        val string = text.toString()
        for (segment in MOJIBAKE) if (segment in string) problems += "mojibake ${segment}"
        val paint = Paint(effectivePaint).apply { typeface = effectivePaint.typeface ?: Typeface.DEFAULT }
        string.codePoints().forEach { cp ->
            val code = "U+" + cp.toString(16).uppercase(Locale.ROOT).padStart(4, '0')
            // Explicit line breaks and shaping/variation controls do not have standalone glyphs.
            if (cp in layoutControls || cp in 0xfe00..0xfe0f || cp in 0xe0100..0xe01ef) return@forEach
            if (cp == 0xfffd || Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT.toInt()) {
                problems += "unexpected $code"
            } else if (!paint.hasGlyph(String(Character.toChars(cp)))) {
                problems += "missing $code"
            }
        }
        if (problems.isNotEmpty()) fail(Rule.V3, view, problems.joinToString())
    }

    private fun icons() {
        for (control in scene.controls.filter { it.operationIcon }) {
            val icon = control.icon ?: continue
            val box = Rect(g.visible(icon))
            if (box.isEmpty) continue
            val layout = if (!control.iconUsesBackground && icon is TextView) icon.displayLayout() else null
            val mask = when {
                control.iconUsesBackground -> icon.background?.let { drawableMask(icon, it, g) }
                layout != null && icon is TextView -> {
                    if (control.iconTextLength > 0) {
                        val end = layout.getPrimaryHorizontal(control.iconTextLength.coerceAtMost(layout.text.length)).toInt()
                        val line = icon.hostText(layout).localLineBox(0)
                        line.right = icon.compoundPaddingLeft + end
                        box.intersect(g.box(icon, line))
                    }
                    textMask(icon.hostText(layout), g)
                }
                icon is ImageView -> drawnImageMask(icon, g)
                else -> null
            }
            val drawable = if (control.iconUsesBackground) icon.background else (icon as? ImageView)?.drawable
            val author = control.authorArtwork || drawable?.chain()?.any { it is io.github.kazewwk.kmeext.render.ArtworkDrawable } == true
            val inset = mask?.strokesOnPlate()
            val stroke = inset ?: mask
            val plate: ((Int, Int) -> Boolean)? = if (mask == null || inset == null) null else { x, y -> mask.alpha(x, y) >= 224 }
            val contrast = stroke?.let { localContrast(pixels, it, box, 12, eligible = plate) }
            val chromatic = author && stroke?.hasChromaticStrokes() == true
            val chroma = if (chromatic) localContrast(pixels, stroke, box, 12, ::chromaDistance, eligible = plate) else null
            val measured = buildString {
                append(if (contrast == null) "no measurable icon strokes" else "${number(contrast)}:1 (minimum 3:1)")
                if (chroma != null) append(", Δab ${number(chroma)} (minimum 30)")
                if (inset != null) append(" against the icon plate")
            }
            measurements += Finding(Rule.V2, icon.path(), box, measured)
            if ((contrast == null || contrast < 3.0) && (chroma == null || chroma < 30.0)) {
                fail(Rule.V2, icon, measured)
            }
        }
    }

    private fun decorations(): Map<View, Mask> = order.filter {
        it.getTag(DECORATION_TAG) == true && !g.visible(it).isEmpty
    }.associateWith { view ->
        Mask.draw(g.visible(view)) { canvas ->
            canvas.concat(g.matrix(view))
            view.draw(canvas)
        }
    }

    private fun controls(decoration: Map<View, Mask>, withoutDecor: () -> Pixels) {
        val targets = scene.controls.map { it.view }.toSet()
        for (control in scene.controls) {
            val view = control.view
            val baseline = nativeControls[control.role]
            // A source control outside a native modal/viewport has no touch target in this scene.
            if (baseline?.box?.isEmpty == true) continue
            val full = g.box(view)
            val box = g.visible(view)
            if (box.isEmpty || !box.contains(full.centerX(), full.centerY())) {
                fail(Rule.V5, view, "${control.role}: hidden or center clipped")
                continue
            }
            val x = full.centerX()
            val y = full.centerY()
            val hit = order.asReversed().firstOrNull { candidate ->
                g.visible(candidate).contains(x, y) &&
                    (candidate in targets || candidate.isEnabled && (candidate.isClickable || candidate.isLongClickable) ||
                        (decoration[candidate]?.alpha(x, y) ?: 0) > 0 &&
                        pixelsVisiblyDiffer(pixels[x, y], withoutDecor()[x, y]))
            }
            measurements += Finding(Rule.V5, view.path(), Rect(box),
                "${control.role}: center ($x,$y) hit ${hit?.path() ?: "nothing"}")
            if (hit == null || !hit.isInside(view)) {
                fail(Rule.V5, view, "${control.role}: center ($x,$y) hit ${hit?.path() ?: "nothing"}")
            }
            if (baseline == null) continue
            if (baseline.enabled && !view.isEnabled || baseline.clickable && !view.isClickable) {
                fail(Rule.V5, view, "${control.role}: enabled=${view.isEnabled}, clickable=${view.isClickable} " +
                    "(native enabled=${baseline.enabled}, clickable=${baseline.clickable})")
            }
            if (box.width() < baseline.box.width() || box.height() < baseline.box.height()) {
                fail(Rule.V5, view, "${control.role}: touch ${box.width()}×${box.height()}px " +
                    "< native ${baseline.box.width()}×${baseline.box.height()}px")
            }
        }
    }

    private fun withoutDecorations(decorations: Set<View>): Pixels {
        val alphas = decorations.associateWith { it.alpha }
        return try {
            decorations.forEach { it.alpha = 0f }
            val bitmap = screenshot(scene.root)
            try { Pixels(bitmap) } finally { bitmap.recycle() }
        } finally {
            alphas.forEach { (view, alpha) -> view.alpha = alpha }
        }
    }

    private fun overlap(decorations: Map<View, Mask>, withoutDecor: () -> Pixels) {
        fun protectedBox(view: View): Rect {
            return when {
                view.contentDescription == "unread" -> Rect(g.visible(view))
                view in textRuns -> textBoxes[view]?.let(::Rect) ?: Rect()
                else -> Rect(g.visible(view))
            }
        }
        val protected = scene.protected + scene.bubbles.flatMap { it.content } + scene.controls
            .map { it.view }.filterIsInstance<EditText>()
        fun changed(reference: Pixels, x: Int, y: Int) =
            pixelsVisiblyDiffer(pixels[x, y], reference[x, y], tolerance = 4)
        for ((decoration, mask) in decorations) {
            for (target in protected) {
                if (stacking.getValue(decoration) <= (stacking[target] ?: continue)) continue
                val box = protectedBox(target)
                if (!box.intersect(mask.bounds)) continue
                val ink = mask.ink(box)
                if (ink.isEmpty) continue
                val reference = withoutDecor()
                val count = (ink.top until ink.bottom).sumOf { y ->
                    (ink.left until ink.right).count { x -> mask.alpha(x, y) > 0 && changed(reference, x, y) }
                }
                if (count > 0) fail(Rule.V6, target, "$count px² overlap with ${decoration.path()}", ink)
            }
        }
        val fadeInk = mutableMapOf<View, Mask>()
        for ((view, tag, fade, viewport, scrollable, bands) in listFades) {
            val reference by lazy {
                try {
                    view.setTag(tag, null)
                    val bitmap = screenshot(scene.root)
                    try { Pixels(bitmap) } finally { bitmap.recycle() }
                } finally {
                    view.setTag(tag, fade)
                }
            }
            for ((band, rows) in bands) {
                fun painted(where: Rect, eligible: (Int, Int) -> Boolean) = (where.top until where.bottom).any { y ->
                    (where.left until where.right).any { x -> eligible(x, y) && changed(reference, x, y) }
                }
                if (!viewport.contains(band) && painted(band) { x, y -> !viewport.contains(x, y) }) {
                    fail(Rule.V6, view, "list fade extends outside list content", band)
                } else if (scrollable && rows.isEmpty() && painted(band) { _, _ -> true }) {
                    fail(Rule.V6, view, "list fade is not confined to a single row at the list edge", band)
                } else {
                    val targets = fixedFadeTargets + protected
                    for (target in targets) {
                        val inside = target.isInside(view)
                        val chrome = scene.chrome.any(target::isInside)
                        if (!inside && !chrome && (stacking[target] ?: continue) > stacking.getValue(view)) continue
                        if (rows.any(target::isInside) && fixedFadeTargets.none(target::isInside)) continue
                        val box = protectedBox(target)
                        if (!box.intersect(band)) continue
                        val ink = textRuns[target]?.let { fadeInk.getOrPut(target) { textMask(it, g) } }
                        val count = (box.top until box.bottom).sumOf { y ->
                            (box.left until box.right).count { x ->
                                (ink == null || ink.alpha(x, y) >= 96) && changed(reference, x, y)
                            }
                        }
                        if (count > 0) fail(Rule.V6, target, "list fade overlaps $count px²", box)
                    }
                }
            }
        }
    }

    private fun columns() {
        for ((_, members) in scene.columns.filter { !g.visible(it.view).isEmpty }.groupBy { it.list to it.role }) {
            fun edge(column: Column) = g.box(column.view).let { if (column.right) it.right else it.left }
            val positions = members.map(::edge).sorted()
            val median = positions[positions.size / 2]
            for (element in members) {
                val delta = abs(edge(element) - median) / density
                val spread = (positions.last() - positions.first()) / density
                if (delta > 1f || spread > 1f && positions.first() == edge(element) && delta > 0f) {
                    fail(Rule.V7, element.view, "${element.list}/${element.role}: ${number(delta.toDouble())}dp from column, " +
                        "edge spread ${number(spread.toDouble())}dp")
                }
            }
        }
    }

    private fun bubbles() {
        val margins = mutableListOf<Pair<Bubble, Double>>()
        for (bubble in scene.bubbles) {
            val view = bubble.view
            if (g.visible(view).isEmpty) continue
            val drawable = view.background
            val kmeer = drawable as? KmeerBubbleDrawable
            if (scene.checkNativePadding && kmeer != null && kmeer.stickerPaddingLimit() == null && bubble.role == "text") {
                val difference = abs(view.paddingLeft - view.paddingRight) / density.toDouble()
                if (difference > 2) fail(Rule.V8, view, "host horizontal padding Δ ${number(difference)}dp")
            }
            val full = g.box(view)
            val author = drawable?.authorPatch()
            val art = if (author != null) paintedBackground(view, g, drawable) else null
            val region = art?.ink()?.takeUnless(Rect::isEmpty) ?: visibleBackground(view)?.let { g.box(view, it) } ?: full
            val row = g.box(bubble.row)
            if (kmeer != null && !bubble.checkNativeCard && g.visible(view).contains(full)) {
                val ink = Rect()
                bubble.content.mapNotNull(bodyInk::get).forEach(ink::union)
                if (!ink.isEmpty) {
                    val localInk = android.graphics.RectF(ink)
                    val inverse = Matrix()
                    if (g.matrix(view).invert(inverse)) {
                        inverse.mapRect(localInk)
                        val local = Rect().also(localInk::roundOut)
                        bubbleEdges.measure(kmeer, local)?.let { body ->
                            val x = minOf(local.left - body.left, body.right - local.right) / density
                            val y = minOf(local.top - body.top, body.bottom - local.bottom) / density
                            if (x < 10f || y < 7f) fail(Rule.V8c, view,
                                "glyph clearance x=${number(x.toDouble())}dp, y=${number(y.toDouble())}dp; minimum 10dp / 7dp", ink)
                        }
                    }
                }
            }
            if (author != null) {
                val lines = bubble.content.flatMap { glyphLines[it].orEmpty() }
                if (lines.isNotEmpty()) stickerPatch(author)?.let { sticker ->
                    val (box, count) = stickerOverlap(view, sticker, g, lines)
                    if (count != 0) fail(Rule.V8b, view, "${bubble.role}: fixed-corner sticker overlaps glyph bounds by $count px²", box)
                }
                val expected = bubble.reference
                if (expected != null) {
                    val actual = Rect(region).apply { offset(-row.left, -row.top) }
                    val delta = maxOf(abs(actual.left - expected.left), abs(actual.right - expected.right),
                        abs(actual.top - expected.top), abs(actual.bottom - expected.bottom)) / density
                    if (delta > 2) fail(Rule.V8, view, "${bubble.role} reference edge Δ ${number(delta.toDouble())}dp " +
                        "(actual ${actual.toShortString()}, reference ${expected.toShortString()})")
                } else {
                    for (content in bubble.content) {
                        val glyphs = authoredGlyphMasks[content] ?: continue
                        val outside = Rect()
                        for (line in glyphLines[content].orEmpty()) {
                            for (y in line.top until line.bottom) for (x in line.left until line.right) {
                                if (glyphs.alpha(x, y) >= 128 && art?.alpha(x, y) == 0) outside.union(x, y, x + 1, y + 1)
                            }
                        }
                        if (!outside.isEmpty) fail(Rule.V8, content,
                            "glyphs outside visible ${bubble.role} artwork ${region.toShortString()}", outside)
                    }
                    val margin = if (bubble.self) row.right - region.right else region.left - row.left
                    if (!bubble.checkNativeCard) margins += bubble to margin / density.toDouble()
                }
                continue
            }
            val patch = drawable?.let { patchContent(it, view.width, view.height) }
            val allowed = if (patch != null) region else Rect(full).apply {
                inset(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
                if (!intersect(region)) setEmpty()
            }
            val margin = if (bubble.self) row.right - region.right else region.left - row.left
            if (!bubble.checkNativeCard) margins += bubble to margin / density.toDouble()
            val contentBox = Rect()
            for (content in bubble.content) {
                val run = textRuns[content]
                val box = if (run == null) g.box(content) else {
                    val label = content as? TextView
                    // Compare the area available to the text, independently of ragged line endings.
                    val left = label?.compoundPaddingLeft ?: content.paddingLeft
                    val right = label?.compoundPaddingRight ?: content.paddingRight
                    g.box(content, Rect(left, run.top, content.width - right, run.top + run.layout.height))
                }
                if (box.isEmpty) continue
                val ink = bodyInk[content]?.takeUnless(Rect::isEmpty) ?: box
                if (!allowed.contains(ink)) fail(Rule.V4, content, "content ${ink.toShortString()} outside " +
                    "${bubble.role} content ${allowed.toShortString()}", ink)
                contentBox.union(box)
            }
            if (contentBox.isEmpty || bubble.checkNativeCard || kmeer != null) continue
            val horizontal = abs((contentBox.left - region.left) - (region.right - contentBox.right)) / density
            val vertical = abs((contentBox.top - region.top) - (region.bottom - contentBox.bottom)) / density
            if (horizontal > 2 || vertical > 2) fail(Rule.V8, view, "${bubble.role} inset Δ x=${number(horizontal.toDouble())}dp, " +
                "y=${number(vertical.toDouble())}dp, allowed 2dp")
        }
        val allOpposite = margins.filter { !it.first.self }
        for ((bubble, value) in margins.filter { it.first.self }) {
            val opposite = allOpposite.filter { it.first.role == bubble.role }.ifEmpty { allOpposite }
            if (opposite.isEmpty()) continue
            val values = opposite.map { it.second }.sorted()
            val reference = values[values.size / 2]
            val delta = abs(value - reference)
            if (delta > 2) fail(Rule.V8, bubble.view, "${bubble.role} mirrored outer margin Δ ${number(delta)}dp " +
                "(self ${number(value)}dp / peer ${number(reference)}dp)")
        }
    }

    private fun seams(placements: List<Placement>) {
        for ((upper, lower, divider) in scene.seams) {
            val above = g.visible(upper)
            val below = g.visible(lower)
            if (above.isEmpty || below.isEmpty) continue
            if (abs(above.bottom - below.top) > 2) continue
            val at = below.top
            if (!divider) {
                val sharpest = (at - 2..at + 2).map { it to fullWidthStep(pixels, it) }.maxBy { it.second }
                if (sharpest.second >= 12) fail(Rule.V9, lower, "full-width ΔL* ${number(sharpest.second)} at y=${sharpest.first}",
                    Rect(0, sharpest.first - 1, pixels.width, sharpest.first + 1))
            }
            val first = placements.filter { it.view.isInside(upper) }
            val second = placements.filter { it.view.isInside(lower) }
            for (a in first) for (b in second) {
                if (a.source != b.source) continue
                val jump = maxOf(abs(a.drawn.left - b.drawn.left), abs(a.drawn.top - b.drawn.top),
                    abs(a.drawn.width() - b.drawn.width()), abs(a.drawn.height() - b.drawn.height()))
                if (jump > .5f) fail(Rule.V9, lower, "shared wallpaper placement discontinuity ${number(jump.toDouble())}px",
                    Rect(0, at - 1, pixels.width, at + 1))
            }
        }
    }

    private fun images(placements: List<Placement>) {
        val simpleShapes = mutableMapOf<Bitmap, Boolean>()
        for (placement in placements) {
            val bitmap = placement.shapeBitmap
            val distorted = placement.distortion > .01 && (bitmap == null ||
                !simpleShapes.getOrPut(bitmap, bitmap::isSimpleShape))
            if (distorted || placement.failsResolution()) {
                val ratioNote = placement.resolutionExemption?.let { " (exempt: $it)" }.orEmpty()
                fail(Rule.V11, placement.view, "source/display ${number(placement.resolution)}$ratioNote, " +
                    "aspect error ${number(placement.distortion * 100)}%; source ${placement.width}×${placement.height}px, " +
                    "placement ${placement.drawn.toShortString()}")
            }
        }
        val patchResults = mutableMapOf<Bitmap, Boolean>()
        for (view in order.filter { !g.visible(it).isEmpty }) {
            val drawables = listOfNotNull(view.background, (view as? ImageView)?.drawable)
            val patches = drawables.flatMap { it.patches().toList() }
            if (patches.any { patch ->
                    val bitmap = patch.sourceBitmap() ?: return@any false
                    patchResults.getOrPut(bitmap, patch::stretchCrossesArtwork)
                }) {
                fail(Rule.V11, view, "9-patch stretch band crosses source artwork")
            }
            val distortion = drawables.flatMap { drawable ->
                val transform = if (view is ImageView && drawable === view.drawable) {
                    Matrix(g.matrix(view)).apply { preConcat(view.imageMatrix) }
                } else g.matrix(view)
                drawable.patches().mapNotNull { it.fixedAspectError(transform) }.toList()
            }.maxOrNull()
            if (distortion != null && distortion > .01) {
                fail(Rule.V11, view, "9-patch fixed-region aspect error ${number(distortion * 100)}% > 1%")
            }
        }
    }

    private fun identityGeometry(): Map<String, ElementBox> = buildMap {
        val identified = mutableSetOf<View>()
        fun element(key: String, view: View) {
            if (!identified.add(view)) return
            val box = g.visible(view)
            if (!box.isEmpty) put(key, ElementBox(view.path(), Rect(box)))
        }
        val counts = mutableMapOf<Int, Int>()
        for (view in scene.host.walk().filter { it.id != View.NO_ID }) {
            val index = counts.getOrDefault(view.id, 0)
            counts[view.id] = index + 1
            element("id=0x${view.id.toUInt().toString(16)}[$index]", view)
        }
        for ((index, column) in scene.columns.withIndex()) element("${column.list}/${column.role}[$index]", column.view)
        for ((index, bubble) in scene.bubbles.withIndex()) element("bubble[$index]", bubble.view)
        for (control in scene.controls) element("control/${control.role}", control.view)
        for (view in scene.chrome + textBoxes.keys) element(view.path(), view)
    }

    companion object {
        private val layoutControls = setOf(9, 10, 13, 0x200b, 0x200c, 0x200d, 0x200e, 0x200f)

        fun rejectedTap(root: View, control: View, message: String): Finding =
            Finding(Rule.V5, control.path(), ViewGeometry(root).box(control), message)

        fun controlGeometry(scene: VisualScene): Map<String, NativeControl> {
            val geometry = ViewGeometry(scene.root)
            return scene.controls.associate { control ->
                val box = geometry.visible(control.view)
                val full = geometry.box(control.view)
                val bounds = if (box.contains(full.centerX(), full.centerY())) Rect(box) else Rect()
                control.role to NativeControl(bounds, control.view.isEnabled, control.view.isClickable)
            }
        }

        fun compareModes(light: Frame, dark: Frame): List<Finding> = buildList {
            addAll(compareShapes(light.shapes, dark.shapes))
            for (key in light.geometry.keys + dark.geometry.keys) {
                val first = light.geometry[key]
                val second = dark.geometry[key]
                if (first == null || second == null) {
                    val present = checkNotNull(first ?: second)
                    add(Finding(Rule.V10, present.path, present.box, "missing in ${if (first == null) "light" else "dark"} mode"))
                    continue
                }
                val before = first.box
                val after = second.box
                val dp = maxOf(abs(before.left - after.left), abs(before.top - after.top),
                    abs(before.right - after.right), abs(before.bottom - after.bottom)) / dark.density
                if (dp > 1f) add(Finding(Rule.V10, second.path, after, "${number(dp.toDouble())}dp bounds difference " +
                    "(light ${before.toShortString()}, dark ${after.toShortString()})"))
            }
        }

        fun compareReuse(expected: Frame, actual: Frame, transition: String, changedContent: List<Rect> = emptyList()): List<Finding> {
            val before = expected.findings.groupingBy { it.rule to it.element }.eachCount()
            val after = actual.findings.groupingBy { it.rule to it.element }.eachCount()
            val outcome = (before.keys + after.keys).filter { before[it] != after[it] }
            val bounds = Rect()
            var count = 0
            val pixels = actual.pixels
            val other = expected.pixels
            if (pixels.width != other.width || pixels.height != other.height) {
                return listOf(Finding(Rule.V12, transition, pixels.box, "frame size changed"))
            }
            for (i in pixels.data.indices) {
                if (!pixelsVisiblyDiffer(pixels.data[i], other.data[i])) continue
                val x = i % pixels.width
                val y = i / pixels.width
                if (changedContent.any { it.contains(x, y) }) continue
                count++
                bounds.union(x, y, x + 1, y + 1)
            }
            return buildList {
                for ((rule, element) in outcome) {
                    val issue = (actual.findings + expected.findings).first { it.rule == rule && it.element == element }
                    add(Finding(Rule.V12, element, issue.box, "$transition: $rule changed " +
                        "(${before[rule to element] ?: 0} → ${after[rule to element] ?: 0} findings)"))
                }
                if (count != 0) add(Finding(Rule.V12, transition, bounds, "$count pixels changed outside changed content"))
            }
        }
    }
}

internal fun number(value: Double): String = String.format(Locale.ROOT, "%.2f", value)
