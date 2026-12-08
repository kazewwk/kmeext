// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.withKmeerChatBackground
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.model.ScaleMode
import io.github.kazewwk.kmeext.theme.model.ScrollAnchor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Reads the resolved view while the importer and typed layout fields are being integrated. */
internal fun ThemeView.layoutFields(page: String): JsonObject? =
    (json["layout"] as? JsonObject)?.get(page) as? JsonObject

internal fun ThemeView.qqLayoutPreset(page: String): Int? {
    if (page != "main" && page != "contacts") return null
    fun read(surface: String): Int? {
        val fields = layoutFields(surface)
        val mode = (fields?.get("preset") ?: fields?.get("home_layout_mode")) as? JsonPrimitive
        return mode?.intOrNull?.takeIf { it in 0..1 }
    }
    return read(page) ?: read("main").takeIf { page == "contacts" }
}

/** The standalone compatibility bases omit transparency flags. Respect explicit page or global values. */
internal fun SurfaceStyle.qqChatBackground(theme: ThemeView, lab: KmeerLab): SurfaceStyle {
    val module = theme.model.layout["chat"]?.kmeerModule ?: theme.model.layout["main"]?.kmeerModule
    val pages = theme.json["surfaces"] as? JsonObject
    val chat = pages?.get("chat") as? JsonObject
    val themeOff = (chat?.get("backgroundVisible") as? JsonPrimitive)?.booleanOrNull == false
    val source = if (module != null && themeOff) {
        val visible = JsonObject(pages + ("chat" to JsonObject(chat - "backgroundVisible")))
        ThemeModel.parse(JsonObject(mapOf("surfaces" to visible))).surface("chat")
    } else this
    val display = lab.display ?: KmeerLab.Display()
    // A small uniform dim gives Scarlet's white captions enough contrast over the brightest wallpaper details.
    val backdrop = if (theme.dark && module == "scarlet") source.copy(dim = maxOf(source.dim ?: 0f, .41f)) else source
    return backdrop.withKmeerChatBackground(lab.copy(display = display.copy(
        chatBackground = display.chatBackground ?: !themeOff,
    )), module != null)
}

internal fun ThemeView.qqDefaultTransparency(page: String, surface: SurfaceStyle): SurfaceStyle {
    if (surface.transparent != null || surface.background == null || surface.background == Background.None) return surface
    val kmeer = model.layout[page]?.kmeerModule != null ||
        page in setOf("chat", "contacts", "discover", "channel", "secondary", "splash") &&
        model.layout["main"]?.kmeerModule != null
    return if (kmeer) surface.copy(transparent = true) else surface
}

internal fun ThemeView.qqWallpaperGeometry(surface: SurfaceStyle): SurfaceStyle {
    if (model.layout["main"]?.kmeerModule == null) return surface
    fun position(value: Background): Background = when (value) {
        is Background.Layers -> value.copy(layers = value.layers.map(::position))
        // Static mode 0 inverts both viewport and content. A short image rests at
        // the bottom of the inverted viewport as well as a long image's first frame.
        is Background.Image -> if (value.scale == ScaleMode.SCROLL && value.anchor == ScrollAnchor.BOTTOM)
            value.copy(shortImageAnchor = ScrollAnchor.BOTTOM) else value
        else -> value
    }
    return surface.copy(
        background = surface.background?.let(::position),
        special = surface.special.map { it.copy(background = position(it.background)) },
    )
}

internal fun ThemeView.qqContactsSurface(): SurfaceStyle {
    val contacts = model.surface("contacts")
    if (qqLayoutPreset("contacts") == null) return contacts
    val configured = model.surfaces["contacts"]?.background
    val paletteDefault = configured is Background.Color && configured.color == model.color("background")
    if (configured != null && !paletteDefault) return contacts
    val home = model.surface("main")
    return if (home.background == null || home.background == Background.None) contacts
    else contacts.copy(background = home.background, dim = home.dim ?: contacts.dim)
}

internal fun ThemeView.qqChannelSurface(): SurfaceStyle {
    val channel = model.surface("channel")
    if (model.surfaces["channel"]?.background != null) return channel
    val discover = model.surface("discover")
    if (model.surfaces["discover"]?.background != null || model.layout["main"]?.kmeerModule == null) return discover
    val backdrop = if (model.surfaces["other"]?.background != null) model.surface("other") else model.surface("main")
    return channel.copy(background = backdrop.background, dim = backdrop.dim ?: channel.dim)
}

internal fun ThemeView.qqSecondarySurface(): SurfaceStyle {
    val base = model.surface("secondary")
    if (model.surfaces["secondary"]?.background != null) return base
    if (model.surfaces["other"]?.background == null) return base
    val other = model.surface("other")
    return base.copy(background = other.background, dim = other.dim ?: base.dim)
}

internal data class QqKmeerLayoutSpec(
    val collapsedHeightPx: Int?,
    val topFade: Float,
    val bottomFade: Float,
    val clipTop: Float,
    val hideAvatar: Boolean,
    val notificationInsets: List<Float>?,
) {
    companion object {
        fun from(fields: JsonObject?, page: String, density: Float): QqKmeerLayoutSpec {
            fun number(key: String) = (fields?.get(key) as? JsonPrimitive)?.floatOrNull?.takeIf(Float::isFinite)
            fun integer(key: String) = (fields?.get(key) as? JsonPrimitive)?.intOrNull
            fun fade(normalized: String, edge: String): Float {
                val factor = if ((fields?.get("fadeUnit") as? JsonPrimitive)?.content == "px") 1f else density
                number(normalized)?.let { return it.coerceIn(0f, 320f) * factor }
                val kmeerPage = if (page == "chat") "chat" else "home"
                return (number("fad_${kmeerPage}_$edge") ?: 0f).coerceIn(0f, 320f * density)
            }
            val insets = (fields?.get("notificationInsets") as? JsonArray)?.takeIf { it.size == 4 }?.mapNotNull {
                (it as? JsonPrimitive)?.floatOrNull?.takeIf { inset -> inset.isFinite() && inset in 0f..120f }
            }?.takeIf { it.size == 4 }
            val collapsedHeight = if (page == "main") {
                number("collapsedListHeight")?.let { (it.coerceIn(0f, 4096f) * density).roundToInt() }
                    ?: (integer("collapsedRows") ?: integer("cut_size"))?.takeIf { it in 1..30 }
                        ?.let { kmeerCollapsedHeight(it, density) }
            } else null
            return QqKmeerLayoutSpec(
                collapsedHeight,
                fade("listTopFade", "top"), fade("listBottomFade", "bottom"),
                (number("headerClipTop") ?: 0f).coerceIn(0f, 320f) * density,
                (fields?.get("avatarVisible") as? JsonPrimitive)?.booleanOrNull == false,
                insets,
            )
        }
    }
}

/** Existing host lists keep their children, scrolling, refresh listeners and accessibility. */
internal class QqKmeerLayout(private val runtime: QqRuntime) {
    private val layouts = WeakHashMap<View, QqViewGeometry>()
    private val controls = QqHomeControls(runtime)
    private val fades = WeakHashMap<View, QqListFade>()

    fun install() {
        val drawers = android.widget.ScrollView::class.java.getMethod("draw", Canvas::class.java)
        for (member in listOfNotNull(runtime.method("list.draw"), runtime.method("contacts.listDraw"), drawers)) {
            runtime.hook(member, Feature.LAYOUT, HookCallbacks(replace = { call, next ->
                val view = call.receiver as? View
                val canvas = call.args.firstOrNull() as? Canvas
                val fade = fades[view]
                if (view == null || canvas == null || fade == null) next()
                else fade.draw(canvas, view.width, view.height, next)
            }))
        }
    }

    fun apply(activity: Activity, page: String, signals: QqViewSignals, theme: ThemeView?) {
        val density = activity.resources.displayMetrics.density
        val layout = QqKmeerLayoutSpec.from(theme?.layoutFields(page), page, density)
        val typed = theme?.model?.layout?.get(page)
        val kmeerChat = page == "chat" &&
            (typed?.kmeerModule ?: theme?.model?.layout?.get("main")?.kmeerModule) != null
        val enabled = theme != null && runtime.ctx.features.allows(Feature.LAYOUT)
        val collapsedHeight = if (enabled && page == "main") {
            val height = typed?.let(::foldedHeightDp)?.let { (it * density).roundToInt() } ?: layout.collapsedHeightPx
            controls.foldedHeight(activity, signals, theme, height)
        } else {
            controls.removeFold(activity)
            null
        }
        val list = if (enabled) when (page) {
            "main" -> signals.homeList
            "contacts" -> signals.contactsPager ?: signals.contactsList
            "chat" -> signals.chatList
            "drawer" -> signals.drawerList
            "secondary" -> signals.secondaryList
            else -> null
        } else null
        val module = typed?.kmeerModule ?: theme?.model?.layout?.get("main")?.kmeerModule
        val notificationInsets = layout.notificationInsets ?: if (kmeerChat) qqTodoInsets(module) else null
        val notification = signals.notificationContainer.takeIf { enabled && page == "chat" && notificationInsets != null }
        val preset = theme?.qqLayoutPreset(page).takeIf { enabled }
        val spacer = if (preset != null && page == "contacts") signals.contactsHeader ?: list else list
        val kept = listOfNotNull(list, spacer, notification).toSet()
        layouts.keys.toList().filter { it.context.activity() === activity && it !in kept }.forEach(::restore)
        fades.keys.toList().filter { it.context.activity() === activity && it !== list }.forEach { view ->
            fades.remove(view)
            view.invalidate()
        }
        if (notification != null) {
            val padding = checkNotNull(notificationInsets).map { (it * density).roundToInt() }
            layouts.getOrPut(notification) { QqViewGeometry(notification) }.padding(notification,
                Rect(padding[0], padding[1], padding[2], padding[3]))
        }
        if (list == null) return
        if (page == "main" && spacer != null && typed != null && spacer.width > 0) {
            val view = checkNotNull(theme)
            val titleHeight = signals.homeTitle?.height?.takeIf { it > 0 } ?: (60f * density).roundToInt()
            val top = qqHomeContentTop(typed, spacer.width, density)
            val gap = if (runtime.hasHomeArtwork(activity) && runtime.homeArtReachesTop(spacer, view.model.surface("main").background)) {
                (top - titleHeight).coerceAtLeast(0)
            } else 0
            val adjust = ((typed.listOffset ?: 0f) * density).roundToInt()
            val binding = layouts.getOrPut(spacer) { QqViewGeometry(spacer) }
            binding.listPadding(spacer, (gap + adjust).coerceAtLeast(0), ((typed.listInset ?: 0f) * density).roundToInt())
        } else if (preset != null && spacer != null && spacer.width > 0) {
            val spec = theme?.model?.layout?.get(page)
            val width = signals.content?.width?.takeIf { it > 0 } ?: spacer.width
            val offset = spec?.listOffset ?: 0f
            val explicit = spec?.headerHeight?.takeUnless {
                // The old importer encoded the two presets as these approximate header heights.
                page == "main" && it == if (preset == 0) 119f else 110f
            }
            val module = theme?.model?.layout?.get("main")?.kmeerModule
            val space = if (page == "contacts") qqContactHeaderSpace(module, preset, width, density)
                else kmeerHeaderSpace(preset, page, width, density)
            val top = (explicit?.times(density) ?: space) + offset * density
            val root = signals.content
            val topInRoot = if (root != null) {
                val origin = IntArray(2)
                val target = IntArray(2)
                root.getLocationInWindow(origin)
                spacer.getLocationInWindow(target)
                target[1] - origin[1]
            } else 0
            layouts.getOrPut(spacer) { QqViewGeometry(spacer) }.listPadding(
                spacer, top.roundToInt() - topInRoot, ((spec?.listInset ?: 0f) * density).roundToInt(),
            )
        }
        val hideScrollBar = page == "secondary" && signals.isGroupAssistant
        if (kmeerChat) {
            val decor = activity.window.decorView
            val insets = list.rootWindowInsets
            val height = qqChatContentTop(module,
                (theme?.layoutFields("chat")?.get("chat_top_height") as? JsonPrimitive)?.intOrNull,
                typed?.headerHeight, runtime.ctx.kmeerLab.topScale, density,
                insets.qqStatusBarHeight(), insets.qqImeVisible())
            val origin = IntArray(2).also(decor::getLocationInWindow)
            val viewport = IntArray(2).also(list::getLocationInWindow)
            val notificationBottom = notification?.takeIf { it.isShown && it.height > 0 }?.let { todo ->
                val position = IntArray(2).also(todo::getLocationInWindow)
                position[1] + todo.height - origin[1]
            } ?: 0
            val edge = maxOf(height, notificationBottom)
            val gap = (edge - (viewport[1] - origin[1])).coerceAtLeast(0)
            layouts.getOrPut(list) { QqViewGeometry(list) }.chatEdges(list,
                (20f * density).toInt() + gap, (10f * density).toInt())
        } else if (collapsedHeight != null || layouts[list] != null || hideScrollBar || spacer === list && preset != null) {
            val binding = layouts.getOrPut(list) { QqViewGeometry(list) }
            if (preset == null && !(page == "main" && typed != null)) binding.restorePadding(list)
            binding.collapse(list, collapsedHeight)
            binding.scrollBar(list, hide = hideScrollBar)
        } else restore(list)
        val lab = runtime.ctx.kmeerLab
        val chatFade = if (kmeerChat || page == "chat" && lab.overrides.fade?.let {
                it.chatTop != null || it.chatBottom != null
            } == true) lab.resolve(KmeerLab(fade = KmeerLab.Fade(
                chatTop = layout.topFade.toInt().takeIf { typed?.listTopFade != null },
                chatBottom = layout.bottomFade.toInt().takeIf { typed?.listBottomFade != null },
            ))).fade else null
        val top = chatFade?.chatTop?.toFloat() ?: layout.topFade
        val bottom = chatFade?.chatBottom?.toFloat() ?: layout.bottomFade
        val hasFade = top > 0f || bottom > 0f
        val current = fades[list]
        if (hasFade && (current?.top != top || current.bottom != bottom || current.kmeer != kmeerChat)) {
            fades[list] = QqListFade(top, bottom, kmeerChat)
            list.invalidate()
        } else if (!hasFade && current != null) {
            fades.remove(list)
            list.invalidate()
        }
    }

    fun restore(activity: Activity, releaseControls: Boolean = false) {
        if (releaseControls) controls.removeFold(activity)
        layouts.keys.toList().filter { it.context.activity() === activity }.forEach(::restore)
        fades.keys.toList().filter { it.context.activity() === activity }.forEach {
            fades.remove(it)
            it.invalidate()
        }
    }

    private fun restore(view: View) {
        layouts.remove(view)?.restore(view)
    }
}

// Number of standard-height rows plus the folded container's tail.
internal fun kmeerCollapsedHeight(rows: Int, density: Float): Int = (5f * density).roundToInt() +
    rows * (80f * density).roundToInt()

/** Flan's two arrangements use either a screen-width offset or a fixed spacer. */
internal fun kmeerHeaderSpace(preset: Int, page: String, width: Int, density: Float): Float =
    if (page == "contacts") {
        if (preset == 0) 80f * density + width / 2.5f else 168f * density
    } else {
        if (preset == 0) 50f * density + width / 2.5f else 185f * density
    }

/** HomeMarginTop contributes the themed spacer; the NT controller supplies the page offset. */
internal fun qqHomeContentTop(layout: io.github.kazewwk.kmeext.theme.model.LayoutSpec, width: Int, density: Float): Int {
    val height = layout.headerHeight
    val mode = layout.preset ?: 0
    val dp = when (layout.kmeerModule) {
        "hana" -> 80f + (height ?: 160f)
        "amai" -> 90f + (height ?: 190f)
        "breeze" -> 65f + (height ?: 10f)
        "scarlet" -> {
            val top = if (mode == 0) 60f + width / density / 2.5f else 185f
            top + (height?.takeUnless { it == if (mode == 0) 119f else 110f } ?: 60f)
        }
        else -> height ?: 0f
    }
    return (dp * density).roundToInt()
}

private fun QqRuntime.homeArtReachesTop(view: View, fill: Background?): Boolean =
    when (val bg = fill?.forState(io.github.kazewwk.kmeext.theme.model.VisualState.NORMAL)) {
        is Background.Layers -> bg.layers.asReversed().takeWhile { layer ->
            layer !is Background.Color || layer.color.argb ushr 24 < 255
        }.any { homeArtReachesTop(view, it) }
        is Background.Image -> bg.src.normal?.let { image(view, it)?.bitmap }?.let { bitmap ->
            if (bg.scale == ScaleMode.SCROLL && bg.anchor == ScrollAnchor.BOTTOM) {
                val hostHeight = (view.rootView.height).coerceAtLeast(view.height)
                bitmap.height * view.width.toLong() >= bitmap.width * hostHeight.toLong()
            } else true
        } == true
        is Background.Video -> bg.src.normal?.let { ref -> assets()?.let { it.render.path(it.resolve(ref)) } } != null
        is Background.Animated -> bg.src.normal?.let { image(view, it) } != null
        is Background.Slideshow -> bg.items.any { it.normal?.let { frame -> image(view, frame) } != null }
        else -> false
    }

/** ChatMarginTop's absolute window Y. The adapter reuses any top space already occupied by QQ. */
internal fun qqChatContentTop(
    module: String?, rawHeight: Int?, legacyHeaderHeight: Float?, scale: Int, density: Float,
    statusBarPx: Int, imeVisible: Boolean,
): Int {
    if (imeVisible) return 0
    // ChatMarginTop:59/63/75. These modules have a fixed spacer independent of topScale.
    val fixed = when (module) {
        "usagi" -> 70
        "ocha" -> 60
        "scarlet" -> 53
        else -> null
    }
    if (fixed != null) return (fixed * density).toInt() + statusBarPx
    val (offset, defaultHeight) = when (module) {
        "hana" -> 70 to 160
        "amai" -> 0 to 190
        "breeze" -> 61 to 0
        "rrine" -> 0 to 140
        else -> return 0
    }
    // Older bundles put the combined height here, or wrote 56 when header art was absent.
    val legacyHeight = legacyHeaderHeight?.takeUnless { it == 56f }?.toInt()?.minus(offset)
    val base = rawHeight ?: legacyHeight ?: defaultHeight
    val scaled = ((base / 100f) * scale).toInt()
    return ((offset * density).toInt() + statusBarPx + (scaled * density).toInt()).coerceAtLeast(0)
}

@Suppress("DEPRECATION")
private fun WindowInsets?.qqStatusBarHeight(): Int = when {
    this == null -> 0
    Build.VERSION.SDK_INT >= 30 -> getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
    else -> stableInsetTop
}

@Suppress("DEPRECATION")
internal fun WindowInsets?.qqImeVisible(): Boolean = when {
    this == null -> false
    Build.VERSION.SDK_INT >= 30 -> isVisible(WindowInsets.Type.ime())
    else -> systemWindowInsetBottom > stableInsetBottom
}

internal fun qqTodoInsets(module: String?): List<Float> = when (module) {
    "hana" -> listOf(15f, 15f, 15f, 0f)
    "amai" -> listOf(15f, 80f, 15f, 0f)
    "ocha" -> listOf(20f, 10f, 20f, 0f)
    "scarlet" -> listOf(15f, 18f, 15f, 0f)
    "breeze" -> listOf(20f, 15f, 20f, 0f)
    "rrine" -> listOf(10f, 85f, 10f, 0f)
    else -> listOf(15f, 12f, 15f, 0f)
}

internal fun qqContactHeaderSpace(module: String?, preset: Int, width: Int, density: Float): Float =
    when (module) {
        "hana" -> 90f * density
        "amai" -> 105f * density
        "rrine" -> 120f * density
        "usagi", "ocha", "breeze" -> 80f * density
        else -> kmeerHeaderSpace(preset, "contacts", width, density)
    }

internal class QqViewGeometry(view: View) {
    private val originalPadding = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
    private val originalRelative = (view.paddingStart to view.paddingEnd).takeIf { view.isPaddingRelative }
    private val originalClip = view.clipBounds
    private val originalClipToPadding = (view as? ViewGroup)?.clipToPadding
    private val originalScrollBar = view.isVerticalScrollBarEnabled
    private val originalVisibility = view.visibility
    private val layoutParams = view.layoutParams
    private val originalHeight = layoutParams?.height
    private var ownedHeight: Int? = null
    private var paddingOwned = false
    private var clipOwned = false
    private var scrollBarOwned = false
    private var visibilityOwned = false

    fun padding(view: View, padding: Rect) {
        if (view.paddingLeft != padding.left || view.paddingTop != padding.top ||
            view.paddingRight != padding.right || view.paddingBottom != padding.bottom
        ) view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
        paddingOwned = true
    }

    fun listPadding(view: View, top: Int, side: Int) {
        padding(view, Rect(originalPadding.left + side, maxOf(originalPadding.top, top),
            originalPadding.right + side, originalPadding.bottom))
        (view as? ViewGroup)?.clipToPadding = false
    }

    fun chatEdges(view: ViewGroup, top: Int, bottom: Int) {
        padding(view, Rect(originalPadding.left, originalPadding.top + top,
            originalPadding.right, originalPadding.bottom + bottom))
        view.clipToPadding = false
    }

    fun restorePadding(view: View) {
        if (!paddingOwned) return
        if (originalRelative == null) {
            view.setPadding(originalPadding.left, originalPadding.top, originalPadding.right, originalPadding.bottom)
        } else {
            view.setPaddingRelative(originalRelative.first, originalPadding.top, originalRelative.second, originalPadding.bottom)
        }
        if (view is ViewGroup && originalClipToPadding != null) view.clipToPadding = originalClipToPadding
        paddingOwned = false
    }

    fun clipTop(view: View, pixels: Int) {
        if (view.width <= 0 || view.height <= 0) return
        val crop = originalClip?.let(::Rect) ?: Rect(0, 0, view.width, view.height)
        crop.top = maxOf(crop.top, pixels).coerceAtMost(crop.bottom)
        if (view.clipBounds != crop) view.clipBounds = crop
        clipOwned = true
    }

    fun collapse(view: View, height: Int?) {
        if (view.layoutParams !== layoutParams || layoutParams == null || originalHeight == null) return
        val parentHeight = (view.parent as? View)?.height ?: 0
        val limit = if (originalHeight > 0) originalHeight else parentHeight
        val target = if (height == null || limit <= 0) originalHeight else minOf(height, limit)
        if (height == null && ownedHeight == null || layoutParams.height == target) return
        layoutParams.height = target
        ownedHeight = target.takeIf { it != originalHeight }
        view.layoutParams = layoutParams
    }

    fun scrollBar(view: View, hide: Boolean) {
        if (hide) {
            view.isVerticalScrollBarEnabled = false
            scrollBarOwned = true
        } else if (scrollBarOwned) {
            view.isVerticalScrollBarEnabled = originalScrollBar
            scrollBarOwned = false
        }
    }

    fun hide(view: View) {
        if (view.visibility != View.VISIBLE) return
        view.visibility = View.INVISIBLE
        visibilityOwned = true
    }

    fun restore(view: View) {
        restorePadding(view)
        if (clipOwned) view.clipBounds = originalClip
        if (visibilityOwned && view.visibility == View.INVISIBLE) view.visibility = originalVisibility
        scrollBar(view, false)
        if (ownedHeight != null && layoutParams?.height == ownedHeight) collapse(view, null)
    }
}

/** FadingEdgeLayout's alpha mask applied to a single bound viewport draw. */
internal class QqListFade(val top: Float, val bottom: Float, val kmeer: Boolean = false) {
    private val mask = PorterDuffXfermode(if (kmeer) PorterDuff.Mode.DST_IN else PorterDuff.Mode.DST_OUT)
    private val topPaint = Paint().apply { xfermode = mask }
    private val bottomPaint = Paint().apply { xfermode = mask }
    private var size = -1

    fun <T> draw(canvas: Canvas, width: Int, height: Int, content: () -> T): T {
        if (width <= 0 || height <= 0 || top <= 0f && bottom <= 0f) return content()
        val topHeight = top.coerceIn(0f, height.toFloat())
        val bottomHeight = bottom.coerceIn(0f, height.toFloat())
        val edge = height - bottomHeight
        if (height != size) {
            val outside = if (kmeer) Color.TRANSPARENT else Color.BLACK
            val inside = if (kmeer) Color.WHITE else Color.TRANSPARENT
            if (topHeight > 0f) topPaint.shader =
                LinearGradient(0f, 0f, 0f, topHeight, outside, inside, Shader.TileMode.CLAMP)
            if (bottomHeight > 0f) bottomPaint.shader =
                LinearGradient(0f, edge, 0f, height.toFloat(), inside, outside, Shader.TileMode.CLAMP)
            size = height
        }
        val saved = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        return try {
            val result = content()
            if (topHeight > 0f) canvas.drawRect(0f, 0f, width.toFloat(), if (kmeer) height.toFloat() else topHeight, topPaint)
            if (bottomHeight > 0f) canvas.drawRect(0f, if (kmeer) 0f else edge, width.toFloat(), height.toFloat(), bottomPaint)
            result
        } finally {
            canvas.restoreToCount(saved)
        }
    }
}
