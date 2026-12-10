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
import io.github.kazewwk.kmeext.engine.darkPanelColor
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.withKmeerChatBackground
import io.github.kazewwk.kmeext.render.ListFadeGeometry
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.BarStyle
import io.github.kazewwk.kmeext.theme.model.GradientStop
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.Decoration
import io.github.kazewwk.kmeext.theme.model.KmeerHomeCard
import io.github.kazewwk.kmeext.theme.model.LayerEnter
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.BlurMode
import io.github.kazewwk.kmeext.theme.model.SurfaceStatusBar
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.model.ScaleMode
import io.github.kazewwk.kmeext.theme.model.ScrollAnchor
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import java.util.WeakHashMap
import kotlin.math.ceil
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
    val prepared = source.withKmeerChatBackground(lab.copy(display = display.copy(
        chatBackground = display.chatBackground ?: !themeOff,
    )), module != null)
    if (module != "scarlet" || theme.dark) return prepared
    val layers = when (val wallpaper = prepared.background) {
        is Background.Layers -> wallpaper.layers
        null -> return prepared
        else -> listOf(wallpaper)
    }
    val images = layers.filterIsInstance<Background.Image>().filterNot { it.foreground }
    if (images.isEmpty()) return prepared
    val fullBleed = images.any { it.scale == ScaleMode.CROP }
    // A full-bleed Scarlet wallpaper can place both bright and dark detail under one name.
    // Use a light gradient at the leading edge and retain the rest of the illustration.
    val surface = theme.model.color("surface") ?: ThemeColor.WHITE
    fun stop(position: Float, alpha: Int) = GradientStop(
        StateValue(ThemeColor.argb(alpha, surface.red, surface.green, surface.blue)), position)
    val alpha = if (fullBleed) 146 else 104
    val wash = Background.Gradient(angle = 90f, stops = listOf(stop(0f, alpha), stop(.24f, alpha), stop(.62f, 0)))
    return prepared.copy(background = Background.Layers(layers + wash))
}

internal fun ThemeView.qqDefaultTransparency(page: String, surface: SurfaceStyle): SurfaceStyle {
    if (surface.transparent != null || surface.background == null || surface.background == Background.None) return surface
    val kmeer = model.layout[page]?.kmeerModule != null ||
        page in setOf("chat", "contacts", "discover", "channel", "secondary", "splash", "login") &&
        model.layout["main"]?.kmeerModule != null
    return if (kmeer) surface.copy(transparent = true) else surface
}

internal fun ThemeView.qqWallpaperGeometry(surface: SurfaceStyle, page: String = "main"): SurfaceStyle {
    val module = model.layout["main"]?.kmeerModule ?: return surface
    fun position(value: Background): Background = when (value) {
        is Background.Layers -> value.copy(layers = value.layers.map(::position))
        is Background.Image -> when {
            page == "main" || page == "contacts" -> {
                val teaOverlay = module == "ocha" && value.foreground
                value.copy(
                    scale = if (teaOverlay) ScaleMode.SCROLL else value.scale,
                    follow = false,
                    anchor = if (teaOverlay) ScrollAnchor.TOP else value.anchor,
                    shortImageAnchor = if (teaOverlay) ScrollAnchor.TOP
                        else if (value.scale == ScaleMode.SCROLL) value.anchor else value.shortImageAnchor,
                    blur = if (teaOverlay) 0f else value.blur,
                    motion = value.motion.copy(enter = LayerEnter.FADE, enterDuration = 222),
                )
            }
            value.scale == ScaleMode.SCROLL && value.anchor == ScrollAnchor.BOTTOM ->
                value.copy(shortImageAnchor = ScrollAnchor.BOTTOM)
            else -> value
        }
        else -> value
    }
    val fill = surface.background?.let(::position)
    val layers = when (fill) {
        is Background.Layers -> fill.layers
        null -> emptyList()
        else -> listOf(fill)
    }
    val white = Background.Color(ThemeColor.WHITE)
    val backing = page in setOf("main", "contacts") && layers.any { it is Background.Image && !it.aboveWallpaperMask } &&
        layers.firstOrNull() != white
    return surface.copy(
        background = if (!backing) fill else if (fill is Background.Layers) fill.copy(layers = listOf(white) + layers)
            else Background.Layers(listOf(white) + layers),
        special = surface.special.map { it.copy(background = position(it.background)) },
    )
}

internal fun QqRuntime.positionHomeDecoration(
    activity: Activity, theme: ThemeView, parent: View, decoration: Decoration,
): Decoration? {
    val spec = theme.model.layout["main"] ?: return null
    if (!ctx.features.allows(Feature.LAYOUT) || !allowsWallpaper(activity)) return null
    val signals = signals(activity)
    val root = signals.content ?: parent
    val geometry = QqKmeerHomeGeometry(spec, root.width, root.resources.displayMetrics.density,
        root.qqStatusBarHeight(), ctx.kmeerLab.overrides.topScale, root.qqImeVisible())
    val origin = root.qqWindowY()
    val listBottom = signals.homeList?.takeIf { it.height > 0 }?.let { it.qqWindowY() - origin + it.height }
    val tone = if (theme.dark) ThemeColor(theme.darkPanelColor(ctx.themes.current?.light)) else null
    val top = parent.qqWindowY() - origin
    return geometry.card(decoration, top, listBottom, top + parent.height)?.copy(colorMultiplier = tone)
}

internal fun QqRuntime.homePageCard(view: View, theme: ThemeView): Background.Image? {
    val activity = view.context.activity() ?: return null
    if (!ctx.features.allows(Feature.DECORATIONS) || !ctx.features.allows(Feature.LAYOUT) ||
        !hasHomeArtwork(activity)) return null
    val card = theme.model.decorationsFor("main").firstOrNull { it.kmeerHomeCard == KmeerHomeCard.PAGE } ?: return null
    val asset = card.src.normal ?: return null
    val assets = assets() ?: return null
    if (assets.render.path(assets.resolve(asset)) == null) return null
    return Background.Image(card.src, scale = ScaleMode.STRETCH)
}

internal fun ThemeView.qqContactsSurface(): SurfaceStyle {
    val contacts = model.surface("contacts")
    val configured = model.surfaces["contacts"]?.background
    val paletteDefault = configured is Background.Color && configured.color == model.color("background")
    val home = model.surface("main")
    val selected = if (qqLayoutPreset("contacts") != null && (configured == null || paletteDefault) &&
        home.background != null && home.background != Background.None) {
        contacts.copy(background = home.background, dim = home.dim ?: contacts.dim)
    } else contacts
    return selected
}

internal fun ThemeView.qqChannelSurface(): SurfaceStyle {
    val channel = model.surface("channel")
    if (model.surfaces["channel"]?.background != null) return channel
    return model.surface("discover")
}

internal fun ThemeView.qqLoginSurface(): SurfaceStyle {
    model.surfaces["login"]?.let { return it }
    val splash = model.surface("splash")
    if (model.layout["main"]?.kmeerModule == null) return splash
    val other = model.surface("other")
    fun staticArtwork(background: Background?): Background.Image? = when (val layer = background?.forState(VisualState.NORMAL)) {
        is Background.Image -> layer.takeUnless { it.aboveWallpaperMask }
        is Background.Layers -> layer.layers.firstNotNullOfOrNull(::staticArtwork)
        else -> null
    }
    val artwork = staticArtwork(other.background) ?: return splash
    // LoginBG uses the other-page still image, aligned to the bottom of its inverted viewport.
    return splash.copy(background = artwork.copy(scale = ScaleMode.SCROLL, anchor = ScrollAnchor.BOTTOM,
        follow = false, shortImageAnchor = ScrollAnchor.BOTTOM), dim = other.dim ?: splash.dim)
}

internal fun ThemeView.qqSecondarySurface(): SurfaceStyle {
    val base = model.surface("secondary")
    val other = model.surface("other")
    val explicit = model.surfaces["secondary"]
    val statusBar = model.surfaces["other"]?.statusBar?.let { inherited ->
        SurfaceStatusBar(
            color = explicit?.statusBar?.color ?: inherited.color ?: base.statusBar?.color,
            icons = explicit?.statusBar?.icons ?: inherited.icons ?: base.statusBar?.icons,
        )
    } ?: base.statusBar
    val useOtherBackground = explicit?.background == null && model.surfaces["other"]?.background != null
    return if (useOtherBackground) base.copy(background = other.background, dim = other.dim ?: base.dim, statusBar = statusBar)
    else base.copy(statusBar = statusBar)
}

internal fun ThemeView.qqQzsStatusBar(surface: SurfaceStyle): SurfaceStyle {
    if (dark) return surface.copy(statusBar = SurfaceStatusBar(
        StateValue(ThemeColor(darkPanelColor())), BarStyle.LIGHT,
    ))
    val current = surface.statusBar
    val icons = current?.icons ?: BarStyle.DARK
    val useWhiteInk = icons == BarStyle.LIGHT
    val ink = if (useWhiteInk) Color.WHITE else Color.BLACK
    val fallback = if (useWhiteInk) 0xff191c1e.toInt() else Color.WHITE
    val color = current?.color?.normal?.argb
    val fill = color?.takeIf { Color.alpha(it) == 255 && qqReadableColor(ink, it) == ink } ?: fallback
    return surface.copy(statusBar = SurfaceStatusBar(
        StateValue(ThemeColor(fill)), icons,
    ))
}

internal fun SurfaceStyle.qqLabBlur(
    page: String, lab: KmeerLab.Blur?, qzsPage: Boolean = false, kmeer: Boolean = false,
    defaultOtherBlur: Boolean? = null,
): SurfaceStyle {
    val enabled = when (page) {
        "main", "contacts" -> lab?.home
        "chat" -> lab?.chat
        "drawer" -> lab?.side
        "secondary" -> if (qzsPage) lab?.other ?: defaultOtherBlur else false.takeIf { kmeer }
        // Old conversions stored the Kmeer "other" switch on the shared artwork.
        "other", "discover", "profile", "settings" -> false.takeIf { kmeer }
        else -> null
    } ?: return this
    fun apply(layer: Background): Background = when (layer) {
        is Background.Image -> if (layer.aboveWallpaperMask) layer else when {
            enabled -> layer.copy(blur = 25f, blurMode = BlurMode.KMEER)
            layer.blurMode == BlurMode.KMEER -> layer.copy(blur = 0f, blurMode = BlurMode.DISPLAY)
            else -> layer
        }
        is Background.Layers -> layer.copy(layers = layer.layers.map(::apply))
        is Background.Stateful -> layer.states.let { states ->
            layer.copy(states = states.copy(normal = states.normal?.let(::apply),
                pressed = states.pressed?.let(::apply), selected = states.selected?.let(::apply),
                disabled = states.disabled?.let(::apply), focused = states.focused?.let(::apply),
                windowFocused = states.windowFocused?.let(::apply), enabledFocused = states.enabledFocused?.let(::apply)))
        }
        else -> layer
    }
    return copy(background = background?.let(::apply), special = special.map { it.copy(background = apply(it.background)) })
}

internal data class QqKmeerLayoutSpec(
    val collapsedHeightPx: Int?,
    val topFade: Float?,
    val bottomFade: Float?,
    val clipTop: Float,
    val hideAvatar: Boolean,
    val notificationInsets: List<Float>?,
) {
    companion object {
        fun from(fields: JsonObject?, page: String, density: Float): QqKmeerLayoutSpec {
            fun number(key: String) = (fields?.get(key) as? JsonPrimitive)?.floatOrNull?.takeIf(Float::isFinite)
            fun integer(key: String) = (fields?.get(key) as? JsonPrimitive)?.intOrNull
            fun fade(normalized: String, edge: String): Float? {
                val factor = if ((fields?.get("fadeUnit") as? JsonPrimitive)?.content == "px") 1f else density
                number(normalized)?.let { return it.coerceIn(0f, 320f) * factor }
                val kmeerPage = if (page == "chat") "chat" else "home"
                return number("fad_${kmeerPage}_$edge")?.coerceIn(0f, 320f)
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
    private val homeOffsets = QqHomeItemOffsets(runtime)
    private val secondaryHeader = QqSecondaryHeader(runtime)
    private data class FadeBinding(val effect: QqListFade, val originalWillNotDraw: Boolean, val edges: QqNavFadeEdges?)
    private val fades = WeakHashMap<View, FadeBinding>()

    fun hasHomeFold(activity: Activity) = controls.hasHomeFold(activity)

    fun searchChanged(list: ViewGroup, search: View?) = homeOffsets.searchChanged(list, search)

    fun install() {
        homeOffsets.install()
        val drawers = android.widget.ScrollView::class.java.getMethod("draw", Canvas::class.java)
        for (member in listOfNotNull(runtime.method("list.draw"), runtime.method("contacts.listDraw"), drawers)) {
            runtime.hook(member, Feature.LAYOUT, HookCallbacks(replace = { call, next ->
                val view = call.receiver as? View
                val canvas = call.args.firstOrNull() as? Canvas
                val fade = fades[view]
                if (view == null || canvas == null || fade == null) next()
                else if (fade.edges != null) {
                    fade.edges.draw(view, canvas, fade.effect, view.getTag(ListFadeGeometry.QQ_TAG) != null, next)
                }
                else if (view.getTag(ListFadeGeometry.QQ_TAG) == null) next()
                else if (fade.effect.kmeer && view is ViewGroup) {
                    var top = view.paddingTop
                    var bottom = view.paddingBottom
                    for (index in 0 until view.childCount) {
                        val child = view.getChildAt(index)
                        if (child.visibility != View.VISIBLE || child.height == 0) continue
                        val y = child.y.toInt() - view.scrollY
                        top = minOf(top, y.coerceAtLeast(0))
                        bottom = minOf(bottom, (view.height - y - child.height).coerceAtLeast(0))
                    }
                    fade.effect.draw(canvas, view.width, view.height,
                        minOf(fade.effect.top, top.toFloat()), minOf(fade.effect.bottom, bottom.toFloat()),
                        view.scrollX, view.scrollY, next)
                } else fade.effect.draw(canvas, view.width, view.height,
                    scrollX = view.scrollX, scrollY = view.scrollY, content = next)
            }))
        }
    }

    fun apply(activity: Activity, page: String, signals: QqViewSignals, theme: ThemeView?) {
        val density = activity.resources.displayMetrics.density
        val layout = QqKmeerLayoutSpec.from(theme?.layoutFields(page), page, density)
        val lab = runtime.ctx.kmeerLab.overrides
        val secondary = page == "secondary" && runtime.isGroupAssistant(activity)
        val forward = page == "secondary" && activity.javaClass.name == QqPages.FORWARD_HISTORY &&
            theme?.model?.layout?.get("main")?.kmeerModule != null && runtime.allowsWallpaper(activity)
        val typed = theme?.model?.layout?.get(page)
        val kmeerChat = page == "chat" &&
            (typed?.kmeerModule ?: theme?.model?.layout?.get("main")?.kmeerModule) != null
        val enabled = theme != null && runtime.ctx.features.allows(Feature.LAYOUT)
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
        val home = typed?.takeIf { enabled && page == "main" && it.kmeerModule != null && list != null }
        val kmeerContacts = enabled && page == "contacts" && theme?.model?.layout?.get("main")?.kmeerModule != null &&
            runtime.allowsWallpaper(activity)
        val header = signals.homeTitle.takeIf { home != null }
        // QQ keeps the home list laid out, hidden, under its other tabs and the drawer. Restored there, it came back in
        // QQ's own place for a frame (device, 2026-12-10), and the home card was refitted to it and decoded again.
        val retainedHome = signals.homeList?.takeIf {
            enabled && page != "main" && page in RETAINED_HOME_PAGES && layouts.containsKey(it) &&
                theme?.model?.layout?.get("main")?.kmeerModule != null
        }
        val retainedHeader = signals.homeTitle?.takeIf { retainedHome != null && layouts.containsKey(it) }
        val kept = listOfNotNull(list, spacer, notification, header, retainedHome, retainedHeader).toSet()
        homeOffsets.keep(activity, list.takeIf { home != null && !signals.twoLevelOpen } ?: retainedHome)
        layouts.keys.toList().filter { it.context.activity() === activity && it !in kept }.forEach(::restore)
        fades.keys.toList().filter { it.context.activity() === activity && it !== list && it !== retainedHome }
            .forEach(::restoreFade)
        if (notification != null) {
            val padding = checkNotNull(notificationInsets).map { (it * density).roundToInt() }
            layouts.getOrPut(notification) { QqViewGeometry(notification) }.padding(notification,
                Rect(padding[0], padding[1], padding[2], padding[3]))
        }
        if (list == null) {
            controls.removeFold(activity)
            secondaryHeader.restore(activity)
            return
        }
        var kmeerHeight: Int? = null
        if (home != null) {
            val root = signals.content ?: activity.window.decorView
            val geometry = QqKmeerHomeGeometry(home, root.width.takeIf { it > 0 } ?: list.width, density,
                root.qqStatusBarHeight(), lab.topScale, root.qqImeVisible())
            val binding = layouts.getOrPut(list) { QqViewGeometry(list) }
            val module = home.kmeerModule
            val viewportTop = geometry.viewportTop
            val bottom = root.height - geometry.bottomReserve
            if (module.qqHasKmeerFold()) {
                val rows = lab.fold?.cutSize ?: home.collapsedListHeight?.let { ((it - 5f) / 80f).toInt() } ?: 5
                kmeerHeight = controls.kmeerFoldedHeight(activity, signals, checkNotNull(theme), checkNotNull(module),
                    rows.coerceIn(3, 6), lab.fold?.initialFold ?: home.qqFoldedByDefault(), lab.fold?.initialFold,
                    viewportTop, bottom)
            } else controls.removeFold(activity)
            val teaStrip = if (module == "ocha" && kmeerHeight != null) (40f * density).roundToInt() else 0
            if (signals.twoLevelOpen) {
                binding.restoreViewport(list)
            } else if (binding.viewport(list, root.qqWindowY() + viewportTop + teaStrip + signals.refreshHeaderOffset,
                    root.qqWindowY() + bottom,
                    ((home.listInset ?: 0f) * density).roundToInt())) {
                homeOffsets.apply(list, geometry.firstItem, geometry.lastItem)
                binding.fadeIn(list)
            }
            if (header != null) {
                val headerGeometry = layouts.getOrPut(header) { QqViewGeometry(header) }
                headerGeometry.shiftHeader(header, if (signals.twoLevelOpen) 0 else geometry.headerShift)
                headerGeometry.clipTop(header, if (signals.twoLevelOpen) 0 else layout.clipTop.roundToInt())
            }
        } else if (page == "main" && spacer != null && typed != null && spacer.width > 0) {
            val view = checkNotNull(theme)
            val titleHeight = signals.homeTitle?.height?.takeIf { it > 0 } ?: (60f * density).roundToInt()
            val top = ((typed.headerHeight ?: 0f) * density * runtime.ctx.kmeerLab.topScale / 100f).roundToInt()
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
            val statusInset = if (kmeerContacts && root != null) {
                root.qqStatusBarHeight()
            } else 0
            layouts.getOrPut(spacer) { QqViewGeometry(spacer) }.listPadding(
                spacer, top.roundToInt() + statusInset - topInRoot, ((spec?.listInset ?: 0f) * density).roundToInt(),
            )
        }
        val qzsFolded = if (secondary && enabled && theme != null && runtime.allowsWallpaper(activity) &&
            theme.model.layout["main"]?.kmeerModule != null) {
            secondaryHeader.bind(activity, signals, theme, lab.fold?.secondaryFold)
        } else null
        if (qzsFolded == null) secondaryHeader.restore(activity)
        val qzsViewport = qzsFolded != null
        if (qzsViewport) signals.content?.let { parent ->
            layouts.getOrPut(list) { QqViewGeometry(list) }.viewport(list,
                parent.qqWindowY() + parent.dp(QQ_GROUP_ASSISTANT_LIST_TOP_DP), parent.qqWindowY() + parent.height, 0)
        } else if (secondary) layouts[list]?.restoreViewport(list)
        if (forward) layouts.getOrPut(list) { QqViewGeometry(list) }.padding(list, Rect(list.dp(15), 0, 0, 0))
        val collapsedHeight = if (qzsViewport) {
            controls.removeFold(activity)
            if (qzsFolded == true) list.dp(80) * (lab.fold?.cutSize ?: 5) else null
        } else if (home != null) kmeerHeight else if (enabled && (page == "main" || secondary)) {
            val themeHeight = typed?.let(::foldedHeightDp)?.let { (it * density).roundToInt() } ?: layout.collapsedHeightPx
            val height = if (secondary) {
                (80f * density * (lab.fold?.cutSize ?: KmeerLab.DEFAULTS.fold?.cutSize ?: 5)).roundToInt()
            } else themeHeight
            val secondaryOverride = lab.fold?.secondaryFold.takeIf { secondary }
            val initial = if (secondary) secondaryOverride ?: true else typed.qqFoldedByDefault()
            controls.foldedHeight(activity, signals, theme, height, initial,
                initialOverride = secondaryOverride,
                secondary = secondary)
        } else {
            controls.removeFold(activity)
            null
        }
        val hideScrollBar = secondary || forward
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
            if (!kmeerContacts && !qzsViewport && !forward && preset == null && !(page == "main" && typed != null)) binding.restorePadding(list)
            binding.collapse(list, collapsedHeight.takeUnless { page == "main" && signals.twoLevelOpen })
            binding.scrollBar(list, hide = hideScrollBar)
        } else restore(list)
        if (kmeerContacts) layouts.getOrPut(list) { QqViewGeometry(list) }.contactBottomReserve(list, (50 * density).roundToInt())
        val fade = lab.fade
        val useChatFade = page == "chat" &&
            (kmeerChat || fade?.let { it.chatTop != null || it.chatBottom != null } == true)
        val chatFade = if (useChatFade) runtime.ctx.kmeerLab.resolve(KmeerLab(fade = KmeerLab.Fade(
            chatTop = layout.topFade?.roundToInt(), chatBottom = layout.bottomFade?.roundToInt(),
        ))).fade else null
        val secondaryLayout = if (secondary) QqKmeerLayoutSpec.from(theme?.layoutFields("main"), "main", density) else layout
        val resolvedHome = home?.let {
            runtime.ctx.kmeerLab.resolve(KmeerLab(fade = KmeerLab.Fade(
                homeTop = layout.topFade?.roundToInt(),
                homeBottom = layout.bottomFade?.roundToInt() ?: 40.takeIf { home.kmeerModule == "rrine" },
            ))).fade
        }
        val top = when {
            home != null -> resolvedHome?.homeTop?.toFloat() ?: 0f
            page == "chat" -> chatFade?.chatTop?.toFloat() ?: layout.topFade ?: 0f
            kmeerContacts -> layout.topFade ?: 0f
            page == "contacts" || secondary -> fade?.homeTop?.toFloat() ?: secondaryLayout.topFade ?: 0f
            else -> layout.topFade ?: 0f
        }
        val bottom = when {
            home != null -> resolvedHome?.homeBottom?.toFloat() ?: 0f
            page == "chat" -> chatFade?.chatBottom?.toFloat() ?: layout.bottomFade ?: 0f
            kmeerContacts -> layout.bottomFade ?: 0f
            page == "contacts" || secondary -> fade?.homeBottom?.toFloat() ?: secondaryLayout.bottomFade ?: 0f
            else -> layout.bottomFade ?: 0f
        }
        val miniAppsOpen = home != null && signals.twoLevelOpen
        val fadeTop = if (miniAppsOpen) 0f else top
        val fadeBottom = if (miniAppsOpen) 0f else bottom
        val hasFade = fadeTop > 0f || fadeBottom > 0f
        val current = fades[list]
        val protectText = home == null && page in setOf("main", "contacts", "secondary")
        if (hasFade && (current?.effect?.top != fadeTop || current.effect.bottom != fadeBottom ||
                current.effect.kmeer != kmeerChat || (current.edges != null) != protectText)) {
            val effect = QqListFade(fadeTop, fadeBottom, kmeerChat)
            fades[list] = FadeBinding(effect,
                current?.originalWillNotDraw ?: list.willNotDraw(), QqNavFadeEdges().takeIf { protectText })
            list.setTag(ListFadeGeometry.QQ_TAG, effect)
            // A transparent QQ list can skip View.draw and go straight to dispatchDraw.
            list.setWillNotDraw(false)
            list.invalidate()
        } else if (!hasFade) restoreFade(list)
    }

    /**
     * The window moves from [from] to [to]; [from] is null when the theme changed too. Between [RETAINED_HOME_PAGES]
     * the home list and title keep their layout, which [apply] then keeps as well.
     */
    fun pageChanged(activity: Activity, from: String?, to: String, signals: QqViewSignals) {
        val home = signals.homeList?.takeIf { from in RETAINED_HOME_PAGES && to in RETAINED_HOME_PAGES }
        restore(activity, home = home, title = signals.homeTitle.takeIf { home != null })
    }

    fun restore(activity: Activity, releaseControls: Boolean = false, home: ViewGroup? = null, title: View? = null) {
        val keep = setOfNotNull(home, title)
        if (releaseControls) {
            controls.removeFold(activity)
            secondaryHeader.restore(activity)
        }
        homeOffsets.keep(activity, home)
        layouts.keys.toList().filter { it.context.activity() === activity && it !in keep }.forEach(::restore)
        fades.keys.toList().filter { it.context.activity() === activity && it !in keep }.forEach(::restoreFade)
    }

    private fun restoreFade(view: View) {
        val binding = fades.remove(view) ?: return
        view.setTag(ListFadeGeometry.QQ_TAG, null)
        view.setWillNotDraw(binding.originalWillNotDraw)
        view.invalidate()
    }

    private fun restore(view: View) {
        layouts.remove(view)?.restore(view)
    }
}

// Number of standard-height rows plus the folded container's tail.
internal fun kmeerCollapsedHeight(rows: Int, density: Float): Int = (5f * density).roundToInt() +
    rows * (80f * density).roundToInt() + (2f * density).roundToInt()

/** Flan's two arrangements use either a screen-width offset or a fixed spacer. */
internal fun kmeerHeaderSpace(preset: Int, page: String, width: Int, density: Float): Float =
    if (page == "contacts") {
        if (preset == 0) 80f * density + width / 2.5f else 168f * density
    } else {
        if (preset == 0) 50f * density + width / 2.5f else 185f * density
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

/** Pages of the home window that keep the home list's Kmeer layout while it is hidden behind them. */
private val RETAINED_HOME_PAGES = HOME_TABS + "drawer"

private val enteredLists = java.util.Collections.newSetFromMap(java.util.WeakHashMap<View, Boolean>())

/** True the first time [view] enters. */
private fun firstEntrance(view: View): Boolean = enteredLists.add(view)

internal class QqViewGeometry(view: View) {
    private val originalPadding = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
    private val originalRelative = (view.paddingStart to view.paddingEnd).takeIf { view.isPaddingRelative }
    private val originalClip = view.clipBounds
    private val originalClipToPadding = (view as? ViewGroup)?.clipToPadding
    private val originalScrollBar = view.isVerticalScrollBarEnabled
    private val originalVisibility = view.visibility
    private val layoutParams = view.layoutParams
    private val originalHeight = layoutParams?.height
    private val margins = (layoutParams as? ViewGroup.MarginLayoutParams)?.let {
        Rect(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin)
    }
    private var viewportOffsets: Pair<Int, Int>? = null
    private var nativeTranslation = view.translationY
    private val nativeAlpha = view.alpha
    private var ownedMargins: Rect? = null
    private var shiftedTo: Float? = null
    private var entered = false
    private var animating = false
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

    fun contactBottomReserve(view: View, bottom: Int) {
        padding(view, Rect(view.paddingLeft, view.paddingTop, view.paddingRight, originalPadding.bottom + bottom))
        if (view is ViewGroup) view.clipToPadding = true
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

    fun viewport(view: View, windowTop: Int, windowBottom: Int, side: Int): Boolean {
        val parent = view.parent as? View ?: return false
        val params = layoutParams as? ViewGroup.MarginLayoutParams ?: return false
        val original = margins ?: return false
        if (view.layoutParams !== params || view.width == 0 || parent.height == 0) return false
        val (nativeTop, nativeBottom) = viewportOffsets ?: run {
            // Measured and requested margins must belong to the same layout pass.
            if (view.isLayoutRequested || parent.isLayoutRequested) return false
            ((view.top - params.topMargin).coerceAtLeast(0) to
                (parent.height - view.bottom - params.bottomMargin).coerceAtLeast(0)).also { viewportOffsets = it }
        }
        val parentY = parent.qqWindowY()
        val target = Rect(original.left + side, (windowTop - parentY - nativeTop).coerceAtLeast(0),
            original.right + side, maxOf(original.bottom, parentY + parent.height - nativeBottom - windowBottom))
        if (target.top + target.bottom >= parent.height) {
            restoreViewport(view)
            return false
        }
        if (ownedMargins != target) {
            params.setMargins(target.left, target.top, target.right, target.bottom)
            view.layoutParams = params
            ownedMargins = target
        }
        padding(view, Rect())
        if (view is ViewGroup) view.clipToPadding = true
        return true
    }

    fun restoreViewport(view: View) {
        val owned = ownedMargins ?: return
        val params = layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val original = margins ?: return
        if (view.layoutParams === params) {
            if (params.leftMargin == owned.left) params.leftMargin = original.left
            if (params.topMargin == owned.top) params.topMargin = original.top
            if (params.rightMargin == owned.right) params.rightMargin = original.right
            if (params.bottomMargin == owned.bottom) params.bottomMargin = original.bottom
            view.layoutParams = params
        }
        restorePadding(view)
        ownedMargins = null
        viewportOffsets = null
    }

    fun shiftHeader(view: View, pixels: Int) {
        if (pixels == 0 && shiftedTo == null) return
        if (view.translationY != shiftedTo) nativeTranslation = view.translationY
        val target = nativeTranslation + pixels
        if (view.translationY != target) view.translationY = target
        shiftedTo = target.takeIf { pixels != 0 }
    }

    fun fadeIn(view: View) {
        if (entered || !view.isShown) return
        entered = true
        // Each tab switch restores the list and records it again with a new binding. Fading it in every time blanked
        // the conversation rows for half a second, so a list enters once.
        if (!firstEntrance(view)) return
        animating = true
        view.alpha = 0f
        view.animate().alpha(nativeAlpha).setDuration(550).withEndAction { animating = false }.start()
    }

    fun clipTop(view: View, pixels: Int) {
        if (pixels <= 0) {
            if (clipOwned) view.clipBounds = originalClip
            clipOwned = false
            return
        }
        if (view.width <= 0 || view.height <= 0) return
        val crop = originalClip?.let(::Rect) ?: Rect(0, 0, view.width, view.height)
        crop.top = maxOf(crop.top, pixels).coerceAtMost(crop.bottom)
        if (view.clipBounds != crop) view.clipBounds = crop
        clipOwned = true
    }

    fun collapse(view: View, height: Int?) {
        if (view.layoutParams !== layoutParams || layoutParams == null || originalHeight == null) return
        val parentHeight = (view.parent as? View)?.height ?: 0
        val reserved = ownedMargins?.let { it.top + it.bottom } ?: 0
        val limit = if (originalHeight > 0) originalHeight else parentHeight - reserved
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
        restoreViewport(view)
        shiftHeader(view, 0)
        if (animating) {
            view.animate().cancel()
            view.alpha = nativeAlpha
            animating = false
        }
        restorePadding(view)
        if (clipOwned) view.clipBounds = originalClip
        if (visibilityOwned && view.visibility == View.INVISIBLE) view.visibility = originalVisibility
        scrollBar(view, false)
        if (ownedHeight != null && layoutParams?.height == ownedHeight) collapse(view, null)
    }
}

/** Leave complete navigation labels readable and trim partial lines at the viewport edges. */
private class QqNavFadeEdges {
    fun <T> draw(view: View, canvas: Canvas, fade: QqListFade, paintFade: Boolean, content: () -> T): T {
        fade.viewportClip = null
        val extent = Rect(0, 0, view.width, view.height)
        val visible = Rect()
        val offset = android.graphics.Point()
        if (!view.getGlobalVisibleRect(visible, offset)) return content()
        // The global offset includes the view's scroll, while the fade and clip bounds use viewport coordinates.
        visible.offset(-offset.x - view.scrollX, -offset.y - view.scrollY)
        if (!extent.intersect(visible)) return content()
        val origin = view.qqWindowY()
        var firstLine = extent.bottom
        var lastLine = extent.top
        var clipTop = extent.top
        var clipBottom = extent.bottom
        val gap = view.dp(1)
        for (label in view.tree().filterIsInstance<android.widget.TextView>()) {
            val layout = label.layout ?: continue
            if (!label.isShown || layout.text.isBlank()) continue
            val y = label.qqWindowY() - origin + label.totalPaddingTop - label.scrollY
            for (line in 0 until layout.lineCount) {
                val top = y + layout.getLineTop(line)
                val bottom = y + layout.getLineBottom(line)
                if (bottom <= extent.top || top >= extent.bottom) continue
                when {
                    top < extent.top -> clipTop = maxOf(clipTop, bottom)
                    bottom > extent.bottom -> clipBottom = minOf(clipBottom, top)
                    else -> {
                        firstLine = minOf(firstLine, top - gap)
                        lastLine = maxOf(lastLine, bottom + gap)
                    }
                }
            }
        }
        // Two adjacent columns can have different baselines. Keep every complete line.
        extent.top = minOf(clipTop, firstLine + gap).coerceAtLeast(extent.top)
        extent.bottom = maxOf(clipBottom, lastLine - gap).coerceAtMost(extent.bottom)

        fade.viewportClip = extent
        val saved = canvas.save()
        return try {
            canvas.clipRect(extent.left + view.scrollX, extent.top + view.scrollY,
                extent.right + view.scrollX, extent.bottom + view.scrollY)
            if (!paintFade) content() else fade.draw(canvas, view.width, view.height,
                minOf(fade.top, firstLine.coerceAtLeast(0).toFloat()),
                minOf(fade.bottom, (view.height - lastLine).coerceAtLeast(0).toFloat()),
                view.scrollX, view.scrollY, content)
        } finally {
            canvas.restoreToCount(saved)
        }
    }
}

/** FadingEdgeLayout's alpha mask applied to a single bound viewport draw. */
internal class QqListFade(val top: Float, val bottom: Float, val kmeer: Boolean = false) : ListFadeGeometry {
    private val mask = PorterDuffXfermode(if (kmeer) PorterDuff.Mode.DST_IN else PorterDuff.Mode.DST_OUT)
    private val topPaint = Paint().apply { xfermode = mask }
    private val bottomPaint = Paint().apply { xfermode = mask }
    private var heights = Triple(-1, -1f, -1f)
    private var painted = false
    override var viewportClip: Rect? = null

    override fun bands(view: View): List<Rect> {
        val (height, upper, lower) = heights
        if (!painted || height != view.height) return emptyList()
        val upperEnd = ceil(upper).toInt()
        return buildList {
            if (upperEnd > 0) add(Rect(0, 0, view.width, upperEnd))
            val start = maxOf(upperEnd, height - ceil(lower).toInt())
            if (start < height) add(Rect(0, start, view.width, height))
        }
    }

    fun <T> draw(
        canvas: Canvas, width: Int, height: Int, topLimit: Float = top, bottomLimit: Float = bottom,
        scrollX: Int = 0, scrollY: Int = 0, content: () -> T,
    ): T {
        painted = false
        if (width <= 0 || height <= 0 || topLimit <= 0f && bottomLimit <= 0f) return content()
        val topHeight = topLimit.coerceIn(0f, height.toFloat())
        val maxBottom = if (kmeer) height - topHeight else height.toFloat()
        val bottomHeight = bottomLimit.coerceIn(0f, maxBottom)
        if (topHeight == 0f && bottomHeight == 0f) return content()
        painted = true
        val edge = height - bottomHeight
        val shape = Triple(height, topHeight, bottomHeight)
        if (shape != heights) {
            val outside = if (kmeer) Color.TRANSPARENT else Color.BLACK
            val inside = if (kmeer) Color.WHITE else Color.TRANSPARENT
            if (topHeight > 0f) topPaint.shader =
                LinearGradient(0f, 0f, 0f, topHeight, outside, inside, Shader.TileMode.CLAMP)
            if (bottomHeight > 0f) bottomPaint.shader =
                LinearGradient(0f, edge, 0f, height.toFloat(), inside, outside, Shader.TileMode.CLAMP)
            heights = shape
        }
        val x = scrollX.toFloat()
        val y = scrollY.toFloat()
        val saved = canvas.saveLayer(x, y, x + width, y + height, null)
        return try {
            val result = content()
            // View.draw receives content coordinates, but the gradient follows the viewport.
            canvas.translate(x, y)
            if (topHeight > 0f) canvas.drawRect(0f, 0f, width.toFloat(), if (kmeer) height.toFloat() else topHeight, topPaint)
            if (bottomHeight > 0f) canvas.drawRect(0f, if (kmeer) 0f else edge, width.toFloat(), height.toFloat(), bottomPaint)
            result
        } finally {
            canvas.restoreToCount(saved)
        }
    }
}
