package io.github.kazewwk.kmeext.ui.preview

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import io.github.kazewwk.kmeext.render.Alignment as RenderAlignment
import io.github.kazewwk.kmeext.render.Placement
import io.github.kazewwk.kmeext.render.ScaleMode as RenderScale
import io.github.kazewwk.kmeext.render.ScrollAnchor as RenderAnchor
import io.github.kazewwk.kmeext.theme.IssueCollector
import io.github.kazewwk.kmeext.theme.ReferenceExpander
import io.github.kazewwk.kmeext.theme.model.Alignment as ThemeAlignment
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.Decoration
import io.github.kazewwk.kmeext.theme.model.GradientKind
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.Insets
import io.github.kazewwk.kmeext.theme.model.MaterialType
import io.github.kazewwk.kmeext.theme.model.ParticleEffect
import io.github.kazewwk.kmeext.theme.model.ScaleMode
import io.github.kazewwk.kmeext.theme.model.ScrollAnchor
import io.github.kazewwk.kmeext.theme.model.TabIcon
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull

/**
 * The subset of a resolved theme the editor preview draws, read leniently from theme.json.
 * Unknown or invalid values fall back to defaults so a half-edited theme still previews.
 */
@Immutable
data class PreviewStyle(
    val primary: Color,
    val onPrimary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val badge: Color,
    val icon: Color,
    val background: PreviewFill,
    val canvasColor: Color,
    val pages: Map<PreviewPage, PreviewFill>,
    val decorations: Map<String, List<Decoration>>,
    val sprites: List<ParticleEffect>,
    val icons: Map<String, IconSpec>,
    val tabIcons: Map<TabIcon, io.github.kazewwk.kmeext.theme.model.StateValue<AssetRef>>,
    val avatarFrame: AssetRef?,
    val avatarFrameInset: Float,
    val titleBar: BarStyle,
    val tabBar: BarStyle,
    val tabFloating: Boolean,
    val tabRadius: Float,
    val tabLabel: Color,
    val tabLabelSelected: Color,
    val inputBar: BarStyle,
    val inputField: Color,
    val inputFieldFill: PreviewFill,
    val sendButton: BarStyle,
    val inputFieldRadius: Float,
    val bubbleSelf: BubbleStyle,
    val bubblePeer: BubbleStyle,
    val avatarShape: AvatarShape,
    val avatarRadius: Float,
    val avatarBorderWidth: Float,
    val avatarBorder: Color,
    val listTitle: Color,
    val listSubtitle: Color,
    val particles: ParticlePreset?,
    val particleCount: Int,
    val list: ListDetail,
    val headerHeight: Float,
    val listInset: Float,
    val inputHint: String,
    val inputHintColor: Color,
    val chatTitleColor: Color,
    val chatTip: TipStyle?,
    val drawerMenuText: Color,
    val drawerNameText: Color,
    val splash: SplashStyle,
)

@Immutable
data class ListDetail(
    val hasHeaderDecoration: Boolean,
    val card: PreviewFill?,
    val cardInset: Float,
    val timeColor: Color?,
    val timeBackground: Color?,
    val extraColor: Color?,
    val badgeText: Color,
    val tag: TagStyle?,
)

@Immutable
data class TagStyle(val text: String, val textColor: Color, val background: Color)

@Immutable
data class TipStyle(val fill: PreviewFill, val textColor: Color)

@Immutable
data class SplashStyle(val logo: AssetRef?)

@Immutable
sealed interface PreviewFill {
    data class Solid(val color: Color) : PreviewFill
    data class Gradient(val angle: Float, val stops: List<Pair<Float, Color>>, val kind: GradientKind = GradientKind.LINEAR) : PreviewFill
    data class Image(val asset: AssetRef, val placement: Placement = Placement(), val dim: Float = 0f, val blur: Float = 0f) : PreviewFill
    data class Video(val asset: AssetRef, val poster: AssetRef?, val placement: Placement) : PreviewFill
    data class Layers(val layers: List<PreviewFill>) : PreviewFill
    data class Glass(val material: MaterialStyle) : PreviewFill
    data object None : PreviewFill
}

@Immutable
data class MaterialStyle(
    val type: String,
    val blur: Float,
    val tint: Color,
    val refraction: Float,
    val highlight: Float,
)

@Immutable
data class BarStyle(val fill: PreviewFill, val content: Color)

@Immutable
data class BubbleStyle(
    val fill: PreviewFill,
    val text: Color,
    val radius: Float,
    val image: AssetRef?,
    val insets: Insets?,
    val padding: Insets?,
)

enum class AvatarShape { CIRCLE, SQUIRCLE, ROUNDED, SQUARE }

enum class ParticlePreset { SNOW, SAKURA, RAIN, BUBBLES, STARS, FIREFLIES, CONFETTI, CUSTOM }

fun parsePreviewStyle(theme: JsonObject): PreviewStyle {
    val model = ThemeModel.parse(ReferenceExpander.expand(theme, IssueCollector()))
    val tokens = theme.obj("tokens")
    val colors = tokens.obj("color")
    val components = theme.obj("components")

    fun token(name: String, fallback: Color) = colors[name].color(colors, 0) ?: fallback

    val primary = token("primary", Color(0xFF7C6CF2))
    val textPrimary = token("textPrimary", Color(0xFF1F1F1F))
    val textSecondary = token("textSecondary", Color(0x99000000))
    val surface = token("surface", Color(0xCCFFFFFF))

    val title = components.obj("titleBar")
    val tab = components.obj("tabBar")
    val input = components.obj("inputBar")
    val bubble = components.obj("bubble")
    val avatar = components.obj("avatar")
    val list = components.obj("listItem")
    val tabLabel = tab.obj("labelColor")
    val particles = (theme.obj("effects")["particles"] as? JsonArray)?.firstOrNull() as? JsonObject

    val modelComponents = model.components

    fun bubbleStyle(side: JsonObject, spec: io.github.kazewwk.kmeext.theme.model.BubbleStyle?, defaultFill: PreviewFill, defaultText: Color) = BubbleStyle(
        fill = spec?.background.toPreviewFill() ?: defaultFill,
        text = spec?.textColor?.normal?.let { Color(it.argb) } ?: defaultText,
        radius = side["radius"].float(tokens) ?: tokens.obj("radius")["bubble"].float(tokens) ?: 18f,
        image = spec?.image?.normal,
        insets = spec?.insets,
        padding = spec?.padding,
    )

    val listItem = components.obj("listItem")
    val tagObj = listItem.obj("tag")
    val layoutMain = theme.obj("layout").obj("main")
    val inputField = components.obj("inputField")
    val chatTitle = components.obj("chatTitle")
    val unreadTip = components.obj("chatTips").obj("unread")
    val drawerPanel = components.obj("drawerPanel")
    val listDetail = ListDetail(
        hasHeaderDecoration = !model.decorations["main"].isNullOrEmpty(),
        card = modelComponents.listItem?.card?.background.toPreviewFill()?.takeIf { it != PreviewFill.None },
        cardInset = listItem.obj("card").let { c -> ((c["inset"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.floatOrNull } ?: 0f,
        timeColor = listItem["timeColor"].color(colors, 0),
        timeBackground = listItem["timeBackground"].color(colors, 0),
        extraColor = listItem["extraColor"].color(colors, 0),
        badgeText = listItem.obj("badge")["textColor"].color(colors, 0) ?: Color.White,
        tag = tagObj["text"].string()?.let { t ->
            TagStyle(t, tagObj["textColor"].color(colors, 0) ?: Color.White, tagObj["background"].color(colors, 0) ?: primary)
        },
    )

    return PreviewStyle(
        list = listDetail,
        headerHeight = layoutMain["headerHeight"].float(tokens)?.coerceIn(0f, 320f) ?: 0f,
        listInset = layoutMain["listInset"].float(tokens)?.coerceIn(0f, 24f) ?: 0f,
        inputHint = inputField["hintText"].let { h -> h.string() ?: (h as? JsonObject)?.let { o -> o["zh"].string() ?: o.values.firstOrNull().string() } } ?: "",
        inputHintColor = inputField["hintColor"].color(colors, 0) ?: textSecondary,
        chatTitleColor = chatTitle["textColor"].color(colors, 0) ?: (title["textColor"].color(colors, 0) ?: textPrimary),
        chatTip = if (unreadTip.isEmpty()) null else TipStyle(
            modelComponents.chatTips?.unread?.background.toPreviewFill() ?: PreviewFill.Solid(surface),
            unreadTip["textColor"].color(colors, 0) ?: textPrimary,
        ),
        drawerMenuText = drawerPanel["menuTextColor"].color(colors, 0) ?: textPrimary,
        drawerNameText = drawerPanel["nameTextColor"].color(colors, 0) ?: textPrimary,
        splash = SplashStyle(model.surface("splash").logo?.normal),
        primary = primary,
        onPrimary = token("onPrimary", Color.White),
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        divider = token("divider", Color(0x14000000)),
        badge = components.obj("listItem").obj("badge")["color"].color(colors, 0)
            ?: components.obj("badge")["color"].color(colors, 0) ?: token("badge", Color(0xFFFF3B30)),
        icon = token("icon", textPrimary),
        canvasColor = token("background", Color(0xFFF5F5F7)),
        background = model.global?.background.toPreviewFill()
            ?: PreviewFill.Solid(token("background", Color(0xFFF5F5F7))),
        pages = PreviewPage.entries.mapNotNull { page ->
            val pageSurface = model.surface(page.themeKey)
            pageSurface.background.toPreviewFill(pageSurface.dim ?: 0f)?.let { page to it }
        }.toMap(),
        decorations = PreviewPage.entries.associate { it.themeKey to model.decorationsFor(it.themeKey) },
        sprites = model.effects.particles.filter { it.sprites.isNotEmpty() },
        icons = model.icons,
        tabIcons = modelComponents.tabBar?.icons.orEmpty(),
        avatarFrame = modelComponents.avatar?.frame?.normal,
        avatarFrameInset = modelComponents.avatar?.frameInset ?: 0f,
        titleBar = BarStyle(modelComponents.titleBar?.background.toPreviewFill() ?: PreviewFill.Solid(surface),
            title["textColor"].color(colors, 0) ?: textPrimary),
        tabBar = BarStyle(modelComponents.tabBar?.background.toPreviewFill() ?: PreviewFill.Solid(surface), textSecondary),
        tabFloating = tab["style"].string() == "floating",
        tabRadius = tab["radius"].float(tokens) ?: 0f,
        tabLabel = tabLabel["normal"].color(colors, 0) ?: textSecondary,
        tabLabelSelected = tabLabel["selected"].color(colors, 0) ?: primary,
        inputBar = BarStyle(modelComponents.inputBar?.background.toPreviewFill() ?: PreviewFill.Solid(surface),
            input["textColor"].color(colors, 0) ?: textPrimary),
        inputField = input["fieldBackground"].color(colors, 0) ?: Color(0x66FFFFFF),
        inputFieldFill = modelComponents.inputField?.background.toPreviewFill()
            ?: modelComponents.inputBar?.fieldBackground.toPreviewFill()
            ?: PreviewFill.Solid(Color(0x66FFFFFF)),
        sendButton = BarStyle(modelComponents.inputBar?.sendButton?.background.toPreviewFill() ?: PreviewFill.Solid(primary),
            modelComponents.inputBar?.sendButton?.textColor?.normal?.let { Color(it.argb) } ?: token("onPrimary", Color.White)),
        inputFieldRadius = input["fieldRadius"].float(tokens) ?: 18f,
        bubbleSelf = bubbleStyle(bubble.obj("self"), modelComponents.bubble?.self, PreviewFill.Solid(primary), token("textOnBubbleSelf", Color.White)),
        bubblePeer = bubbleStyle(bubble.obj("peer"), modelComponents.bubble?.peer, PreviewFill.Solid(surface), textPrimary),
        avatarShape = when (avatar["shape"].string()) {
            "square" -> AvatarShape.SQUARE
            "rounded" -> AvatarShape.ROUNDED
            "squircle" -> AvatarShape.SQUIRCLE
            else -> AvatarShape.CIRCLE
        },
        avatarRadius = avatar["radius"].float(tokens) ?: 12f,
        avatarBorderWidth = avatar.obj("border")["width"].float(tokens) ?: 0f,
        avatarBorder = avatar.obj("border")["color"].color(colors, 0) ?: Color.White,
        listTitle = list["titleColor"].color(colors, 0) ?: textPrimary,
        listSubtitle = list["subtitleColor"].color(colors, 0) ?: textSecondary,
        particles = particles?.takeIf { (it["sprites"] as? JsonArray).isNullOrEmpty() }?.get("preset").string()?.let { p -> ParticlePreset.entries.firstOrNull { it.name.equals(p, true) } },
        particleCount = particles?.get("count").float(tokens)?.toInt()?.coerceIn(0, 60) ?: 20,
    )
}

// ---------------------------------------------------------------------------------------------
// Lenient JSON helpers

internal fun JsonObject?.obj(key: String): JsonObject = (this?.get(key) as? JsonObject) ?: EmptyObject

private val EmptyObject = JsonObject(emptyMap())

internal fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonElement?.float(tokens: JsonObject): Float? {
    val p = this as? JsonPrimitive ?: return null
    if (!p.isString) return p.floatOrNull
    val ref = p.content
    if (ref.startsWith("@radius/")) return tokens.obj("radius")[ref.removePrefix("@radius/")].float(tokens)
    return ref.toFloatOrNull()
}

/** Parses a color literal or follows "@color/name" references (depth-limited). */
internal fun JsonElement?.color(colors: JsonObject, depth: Int): Color? {
    val s = string() ?: return null
    if (s.startsWith("@color/")) {
        if (depth > 8) return null
        return colors[s.removePrefix("@color/")].color(colors, depth + 1)
    }
    return parseColor(s)
}

internal fun parseColor(raw: String): Color? {
    val s = raw.trim()
    if (s.startsWith("#")) {
        val hex = s.substring(1)
        val v = hex.toLongOrNull(16) ?: return null
        return when (hex.length) {
            3 -> {
                val r = (v shr 8 and 0xF) * 17; val g = (v shr 4 and 0xF) * 17; val b = (v and 0xF) * 17
                Color(r.toInt(), g.toInt(), b.toInt())
            }
            4 -> {
                val a = (v shr 12 and 0xF) * 17; val r = (v shr 8 and 0xF) * 17; val g = (v shr 4 and 0xF) * 17; val b = (v and 0xF) * 17
                Color(r.toInt(), g.toInt(), b.toInt(), a.toInt())
            }
            6 -> Color(0xFF000000 or v)
            8 -> Color(v)
            else -> null
        }
    }
    val m = Regex("""rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*([\d.]+)\s*)?\)""").matchEntire(s) ?: return null
    val (r, g, b) = m.destructured
    val a = m.groupValues[4].toFloatOrNull() ?: 1f
    return Color(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255), (a * 255).toInt().coerceIn(0, 255))
}

internal fun placement(
    scale: ScaleMode,
    align: ThemeAlignment = ThemeAlignment.CENTER,
    anchor: ScrollAnchor = ScrollAnchor.TOP,
    follow: Boolean = false,
) = Placement(RenderScale.valueOf(scale.name), RenderAlignment.valueOf(align.name), RenderAnchor.valueOf(anchor.name), follow)

private fun Background?.toPreviewFill(dim: Float): PreviewFill? {
    val fill = toPreviewFill() ?: return null
    if (dim <= 0f || this is Background.Image && aboveWallpaperMask) return fill
    val mask = PreviewFill.Solid(Color.Black.copy(alpha = dim))
    if (this !is Background.Layers) return PreviewFill.Layers(listOf(fill, mask))

    val index = layers.indexOfFirst { it is Background.Image && it.aboveWallpaperMask }
        .takeIf { it >= 0 } ?: layers.size
    return PreviewFill.Layers(layers.take(index).mapNotNull { it.toPreviewFill() } + mask +
        layers.drop(index).mapNotNull { it.toPreviewFill() })
}

private fun Background?.toPreviewFill(): PreviewFill? = when (this) {
    null -> null
    Background.None -> PreviewFill.None
    is Background.Color -> PreviewFill.Solid(Color(color.argb))
    is Background.Gradient -> PreviewFill.Gradient(
        angle,
        stops.mapNotNull { stop -> stop.color.normal?.let { stop.position to Color(it.argb) } },
        kind,
    ).takeIf { it.stops.size >= 2 }
    is Background.Image -> src.normal?.let { PreviewFill.Image(it, placement(scale, align, anchor, follow), dim.takeUnless { aboveWallpaperMask } ?: 0f, blur) }
    is Background.Animated -> src.normal?.let { PreviewFill.Image(it) }
    is Background.Video -> src.normal?.let { PreviewFill.Video(it, poster?.normal, placement(scale, align, anchor, follow)) }
    is Background.Layers -> PreviewFill.Layers(layers.mapNotNull { it.toPreviewFill() })
    is Background.Slideshow -> items.firstNotNullOfOrNull { it.normal }?.let { PreviewFill.Image(it) }
    is Background.Stateful -> forState(VisualState.NORMAL).toPreviewFill()
    is Background.MaterialFill -> {
        val tint = Color(material.tint.normal?.argb ?: 0)
        if (material.type == MaterialType.NONE) PreviewFill.Solid(tint)
        else PreviewFill.Glass(MaterialStyle(
            material.type.key, material.blur, tint, material.refraction, material.highlight,
        ))
    }
}

internal val PreviewPage.themeKey: String
    get() = when (this) {
        PreviewPage.LIST -> "main"
        PreviewPage.CHAT -> "chat"
        PreviewPage.CONTACTS -> "contacts"
        PreviewPage.ME -> "me"
        PreviewPage.DRAWER -> "drawer"
        PreviewPage.SPLASH -> "splash"
    }
