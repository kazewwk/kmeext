package io.github.kazewwk.kmeext.visuallint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.AbsListView
import android.widget.ScrollView
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.render.WallpaperDarkening
import kotlin.math.hypot
import kotlin.math.pow

/** Shared QQ and WeChat assertions for adapter-rendered scenes. */
object SceneSurfaceChecks {
    private val componentDrawables = setOf("KmeerBubbleDrawable", "InsetCardDrawable", "QqDrawerPanelColor", "QqGlyphDrawable", "KmeerAuthorBubblePatch")
    private val componentIds = setOf("read_item", "top_tag", "time_capsule", "search_bar", "chat_input_area")
    // WeChat 3220 message containers retain their native quote and file-card artwork.
    private val wechatComponentIds = setOf(0x7f0a12c4, 0x7f0a1677)
    private val componentTags = setOf("qq-kmeer-conversation-clock", "kmeer-time", "kmeext-time", "kmeext-drawer-profile", "kmeext-drawer-illustration",
        "kmeext-contact-entry-friends", "kmeext-contact-entry-groups")
    private val regionTypes = setOf(
        "QQTabLayout", "TitleAreaHeadLayout", "AIOTitleRelativeLayout", "AIOInputPanel", "AIOInputRoot", "MMTabView",
        "ActionBarContainer", "LauncherUIBottomTabView", "ChatFooter", "TaskBarContainer", "WeUIBounceViewV2",
        "ConversationListView", "GuildMainFrameLayout",
    )

    private fun id(view: View): String? = if (view.id == View.NO_ID) null else
        runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    private fun isComponent(view: View): Boolean {
        val tag = view.tag as? String
        return view is EditText || view.javaClass.simpleName in setOf("BubbleLayoutCompatPress", "AIOInputSendBtn") ||
            view.background?.javaClass?.simpleName in componentDrawables || isQqSegment(view) ||
            view is TextView && view.text.toString() == "TOP" && view.width <= 80 * view.resources.displayMetrics.density ||
            id(view) in componentIds || view.id in wechatComponentIds || tag in componentTags ||
            tag?.startsWith("kmeext-drawer-group-") == true ||
            tag?.startsWith("kmeext-drawer:") == true && view.hasOnClickListeners() && view !is TextView
    }

    private fun isQqSegment(view: View) = generateSequence(view) { it.parent as? View }
        .any { it.javaClass.simpleName == "QUIPageTabBar" }

    private fun isRegion(view: View, scene: VisualScene): Boolean =
        view === scene.root || view === scene.host || view === scene.viewport || view in scene.chrome ||
        view is AbsListView || view is ScrollView ||
        view.javaClass.simpleName in regionTypes || view.tag == "kmeext-drawer" ||
        view is ViewGroup && (0 until view.childCount).any { view.getChildAt(it) is EditText } &&
            (0 until view.childCount).any { view.getChildAt(it).javaClass.simpleName == "AIOInputSendBtn" }

    fun inspect(root: View, dark: Boolean): List<String> {
        val scene = VisualScene(root, dark = dark)
        val runs = visibleViews(root).filterIsInstance<TextView>().mapNotNull { view ->
            view.displayLayout()?.takeUnless { it.text.isBlank() }?.let(view::hostText)
        }.toList()
        return findings(scene, ViewGeometry(root), runs).map(Finding::measured)
    }

    internal fun findings(scene: VisualScene, geometry: ViewGeometry, text: Collection<HostText>): List<Finding> {
        val runs = text.filter { !it.layout.text.isBlank() }
        val views = visibleViews(scene.root).toList()
        val violations = mutableListOf<Finding>()
        val backgrounds = mutableMapOf<View, Rect>()
        val allowance = kotlin.math.ceil(12 * scene.root.resources.displayMetrics.density).toInt()
        val reported = mutableSetOf<View>()
        for (run in runs) {
            val (label, layout) = run
            val textBox = Rect()
            for (line in 0 until layout.lineCount) textBox.union(run.localLineBox(line))
            if (textBox.isEmpty) continue
            val nearText = geometry.box(label, textBox).apply { inset(-allowance, -allowance) }
            for (view in generateSequence(label) { it.parent as? View }) {
                if (view in scene.textBackingComponents || isComponent(view) || isRegion(view, scene)) break
                val background = view.background ?: continue
                val painted = backgrounds.getOrPut(view) {
                    if (background is ColorDrawable) {
                        if (Color.alpha(background.color) == 0) Rect() else geometry.box(view)
                    } else {
                        paintedBackground(view)?.let { geometry.box(view, it) } ?: Rect()
                    }
                }
                if (!painted.isEmpty && nearText.contains(painted) && reported.add(view)) {
                    violations += Finding(Rule.V15, view.path(), geometry.visible(view),
                        "background under «${layout.text}» on ${view.javaClass.simpleName}" +
                            "[${id(view) ?: view.tag ?: ""}]/${background.javaClass.simpleName}")
                }
            }
        }
        if (scene.dark) {
            val paintedText = runs.filter { run ->
                val widget = run.view as? TextView
                widget == null || Color.alpha(if (widget.text.isNullOrEmpty()) widget.currentHintTextColor else widget.currentTextColor) > 0
            }
            violations += darkViolations(scene.root, views, paintedText).map {
                Finding(Rule.V16, scene.host.path(), geometry.visible(scene.host), it)
            }
        }
        return violations
    }

    private fun visibleViews(view: View): Sequence<View> = sequence {
        if (view.visibility != View.VISIBLE || view.alpha < .01f || !view.getGlobalVisibleRect(Rect())) return@sequence
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(visibleViews(view.getChildAt(index)))
    }

    private fun darkViolations(root: View, views: List<View>, runs: List<HostText>): List<String> {
        val labels = runs.mapNotNull { it.view as? TextView }
        val width = 240
        val scale = width.toFloat() / root.width
        val height = (root.height * scale).toInt()
        val position = IntArray(2).also(root::getLocationOnScreen)
        fun bounds(view: View): Rect? {
            val rect = Rect()
            if (!view.getGlobalVisibleRect(rect)) return null
            rect.offset(-position[0], -position[1])
            return Rect((rect.left * scale).toInt(), (rect.top * scale).toInt(),
                (rect.right * scale).toInt(), (rect.bottom * scale).toInt())
                .takeIf { it.intersect(0, 0, width, height) }
        }
        val images = views.filter { view ->
            view is ImageView && view.drawable != null ||
                (view.tag as? String) in setOf("kmeext-drawer-illustration", "kmeext-drawer-lower-artwork")
        }.mapNotNull(::bounds)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { scale(scale, scale) }
        val inks = labels.associateWith { it.textColors }
        val hints = labels.associateWith { it.hintTextColors }
        val result = mutableListOf<String>()
        try {
            root.draw(canvas)
            val raw = IntArray(width * height)
            bitmap.getPixels(raw, 0, width, 0, 0, width, height)
            val colors = mutableMapOf<Int, Boolean>()
            val graySwatches = mutableMapOf<Int, Int>()
            var gray = 0
            var eligible = 0
            for (index in raw.indices) {
                val color = raw[index]
                val x = index % width
                val y = index / width
                if (Color.alpha(color) == 0 || images.any { it.contains(x, y) }) continue
                eligible++
                if (colors.getOrPut(color) { isMidGray(color) }) {
                    gray++
                    val group = color and 0xf8f8f8
                    graySwatches[group] = (graySwatches[group] ?: 0) + 1
                }
            }
            if (gray > eligible * .05) {
                val swatches = graySwatches.entries.sortedByDescending { it.value }.take(3)
                    .joinToString { "#%06x".format(it.key) }
                result += "low-chroma L* 30–60 covers %.1f%% of the non-image scene ($swatches)".format(100.0 * gray / eligible)
            }
            labels.forEach {
                it.setTextColor(Color.TRANSPARENT)
                it.setHintTextColor(Color.TRANSPARENT)
            }
            runs.forEach { it.suppressInk?.invoke(true) }
            // Erase glyphs while leaving the window wallpaper, panels and authored bubbles in place.
            bitmap.eraseColor(Color.TRANSPARENT)
            root.draw(canvas)
            bitmap.getPixels(raw, 0, width, 0, 0, width, height)
            val underText = runs.flatMap { run ->
                val label = run.view
                val rect = bounds(label) ?: return@flatMap emptyList()
                val layout = run.layout
                if (layout.lineCount == 0) return@flatMap emptyList()
                val xy = IntArray(2).also(label::getLocationOnScreen)
                val originX = xy[0] - position[0] + run.left
                val originY = xy[1] - position[1] + run.top
                val ink = Rect(((originX + (0 until layout.lineCount).minOf(layout::getLineLeft)) * scale).toInt(),
                    (originY * scale).toInt(), ((originX + (0 until layout.lineCount).maxOf(layout::getLineRight)) * scale).toInt(),
                    ((originY + layout.height) * scale).toInt())
                if (!rect.intersect(ink)) return@flatMap emptyList()
                (rect.top until rect.bottom step 2).flatMap { y ->
                    (rect.left until rect.right step 2).mapNotNull { x ->
                        raw[y * width + x].takeIf { Color.alpha(it) > 0 && images.none { image -> image.contains(x, y) } }
                    }
                }
            }.toIntArray()
            if (underText.isNotEmpty()) {
                val mean = WallpaperDarkening.measure(underText).mean
                if (mean > 22) result += "mean L* under visible text is %.1f".format(mean)
            }
        } finally {
            runs.forEach { it.suppressInk?.invoke(false) }
            for (label in labels) {
                label.setTextColor(inks.getValue(label))
                label.setHintTextColor(hints.getValue(label))
            }
            bitmap.recycle()
        }
        return result
    }

    private fun isMidGray(color: Int): Boolean {
        fun linear(value: Int): Double {
            val srgb = value / 255.0
            return if (srgb <= .04045) srgb / 12.92 else ((srgb + .055) / 1.055).pow(2.4)
        }
        fun f(value: Double) = if (value > .008856) Math.cbrt(value) else 7.787 * value + 16.0 / 116
        val r = linear(Color.red(color))
        val g = linear(Color.green(color))
        val b = linear(Color.blue(color))
        val y = f(.2126 * r + .7152 * g + .0722 * b)
        if (116 * y - 16 !in 30.0..60.0) return false
        val x = f((.4124 * r + .3576 * g + .1805 * b) / .95047)
        val z = f((.0193 * r + .1192 * g + .9505 * b) / 1.08883)
        return hypot(500 * (x - y), 200 * (y - z)) < 10
    }
}
