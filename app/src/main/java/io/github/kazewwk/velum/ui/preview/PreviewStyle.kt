package io.github.kazewwk.velum.ui.preview

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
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
    val titleBar: BarStyle,
    val tabBar: BarStyle,
    val tabFloating: Boolean,
    val tabRadius: Float,
    val tabLabel: Color,
    val tabLabelSelected: Color,
    val inputBar: BarStyle,
    val inputField: Color,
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
    val headerDecoration: PreviewFill?,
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
data class SplashStyle(val background: PreviewFill?, val logo: String?)

@Immutable
sealed interface PreviewFill {
    data class Solid(val color: Color) : PreviewFill
    data class Gradient(val angle: Float, val stops: List<Pair<Float, Color>>) : PreviewFill
    data class Image(val path: String, val dim: Float, val blur: Float) : PreviewFill
    data class Video(val poster: String?) : PreviewFill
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
data class BubbleStyle(val fill: PreviewFill, val text: Color, val radius: Float, val ninePatch: String?)

enum class AvatarShape { CIRCLE, SQUIRCLE, ROUNDED, SQUARE }

enum class ParticlePreset { SNOW, SAKURA, RAIN, BUBBLES, STARS, FIREFLIES, CONFETTI, CUSTOM }

fun parsePreviewStyle(theme: JsonObject): PreviewStyle {
    val tokens = theme.obj("tokens")
    val colors = tokens.obj("color")
    val materials = tokens.obj("material")
    val components = theme.obj("components")

    fun token(name: String, fallback: Color) = colors[name].color(colors, 0) ?: fallback

    val primary = token("primary", Color(0xFF7C6CF2))
    val textPrimary = token("textPrimary", Color(0xFF1F1F1F))
    val textSecondary = token("textSecondary", Color(0x99000000))
    val surface = token("surface", Color(0xCCFFFFFF))

    fun fill(e: JsonElement?, fallback: PreviewFill): PreviewFill = e.fill(colors, materials) ?: fallback

    val title = components.obj("titleBar")
    val tab = components.obj("tabBar")
    val input = components.obj("inputBar")
    val bubble = components.obj("bubble")
    val avatar = components.obj("avatar")
    val list = components.obj("listItem")
    val tabLabel = tab.obj("labelColor")
    val particles = (theme.obj("effects")["particles"] as? JsonArray)?.firstOrNull() as? JsonObject

    fun bubbleStyle(side: JsonObject, defaultFill: PreviewFill, defaultText: Color) = BubbleStyle(
        fill = fill(side["background"], defaultFill),
        text = side["textColor"].color(colors, 0) ?: defaultText,
        radius = side["radius"].float(tokens) ?: tokens.obj("radius")["bubble"].float(tokens) ?: 18f,
        ninePatch = side["image"].string(),
    )

    val listItem = components.obj("listItem")
    val tagObj = listItem.obj("tag")
    val layoutMain = theme.obj("layout").obj("main")
    val deco = (theme.obj("decorations")["main"] as? JsonArray)?.firstOrNull() as? JsonObject
    val inputField = components.obj("inputField")
    val chatTitle = components.obj("chatTitle")
    val unreadTip = components.obj("chatTips").obj("unread")
    val drawerPanel = components.obj("drawerPanel")
    val splashObj = theme.obj("surfaces").obj("splash")
    val listDetail = ListDetail(
        card = listItem.obj("card")["background"]?.let { fill(it, PreviewFill.None) }?.takeIf { it != PreviewFill.None },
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
        headerDecoration = deco?.let { d -> d["src"].fill(colors, materials) },
        inputHint = inputField["hintText"].let { h -> h.string() ?: (h as? JsonObject)?.let { o -> o["zh"].string() ?: o.values.firstOrNull().string() } } ?: "",
        inputHintColor = inputField["hintColor"].color(colors, 0) ?: textSecondary,
        chatTitleColor = chatTitle["textColor"].color(colors, 0) ?: (title["textColor"].color(colors, 0) ?: textPrimary),
        chatTip = if (unreadTip.isEmpty()) null else TipStyle(
            fill(unreadTip["background"], PreviewFill.Solid(surface)),
            unreadTip["textColor"].color(colors, 0) ?: textPrimary,
        ),
        drawerMenuText = drawerPanel["menuTextColor"].color(colors, 0) ?: textPrimary,
        drawerNameText = drawerPanel["nameTextColor"].color(colors, 0) ?: textPrimary,
        splash = SplashStyle(splashObj["background"].fill(colors, materials), splashObj["logo"].string()),
        primary = primary,
        onPrimary = token("onPrimary", Color.White),
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        divider = token("divider", Color(0x14000000)),
        badge = components.obj("listItem").obj("badge")["color"].color(colors, 0)
            ?: components.obj("badge")["color"].color(colors, 0) ?: token("badge", Color(0xFFFF3B30)),
        icon = token("icon", textPrimary),
        background = theme.obj("surfaces").obj("global")["background"].fill(colors, materials)
            ?: PreviewFill.Solid(token("background", Color(0xFFF5F5F7))),
        titleBar = BarStyle(fill(title["background"], PreviewFill.Solid(surface)), title["textColor"].color(colors, 0) ?: textPrimary),
        tabBar = BarStyle(fill(tab["background"], PreviewFill.Solid(surface)), textSecondary),
        tabFloating = tab["style"].string() == "floating",
        tabRadius = tab["radius"].float(tokens) ?: 0f,
        tabLabel = tabLabel["normal"].color(colors, 0) ?: textSecondary,
        tabLabelSelected = tabLabel["selected"].color(colors, 0) ?: primary,
        inputBar = BarStyle(fill(input["background"], PreviewFill.Solid(surface)), input["textColor"].color(colors, 0) ?: textPrimary),
        inputField = input["fieldBackground"].color(colors, 0) ?: Color(0x66FFFFFF),
        inputFieldRadius = input["fieldRadius"].float(tokens) ?: 18f,
        bubbleSelf = bubbleStyle(bubble.obj("self"), PreviewFill.Solid(primary), token("textOnBubbleSelf", Color.White)),
        bubblePeer = bubbleStyle(bubble.obj("peer"), PreviewFill.Solid(surface), textPrimary),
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
        particles = particles?.get("preset").string()?.let { p -> ParticlePreset.entries.firstOrNull { it.name.equals(p, true) } },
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

private fun JsonElement?.fill(colors: JsonObject, materials: JsonObject): PreviewFill? {
    when (this) {
        null -> return null
        is JsonPrimitive -> {
            val s = string() ?: return null
            if (s.startsWith("@material/")) return materials[s.removePrefix("@material/")].material(colors)?.let { PreviewFill.Glass(it) }
            if (s == "none") return PreviewFill.None
            color(colors, 0)?.let { return PreviewFill.Solid(it) }
            if (s.startsWith("a/") || s.startsWith("assets/") || s.startsWith("user-assets/") || s.contains(':')) {
                return if (s.endsWith(".mp4") || s.endsWith(".webm")) PreviewFill.Video(null) else PreviewFill.Image(s, 0f, 0f)
            }
            return null
        }
        is JsonObject -> {
            if (this["type"] == null && (this["qhd"] != null || this["fhd"] != null || this["hd"] != null)) {
                val path = (this["qhd"] ?: this["fhd"] ?: this["hd"]).string() ?: return null
                return PreviewFill.Image(path, 0f, 0f)
            }
            return when (this["type"].string()) {
                "color" -> this["color"].color(colors, 0)?.let { PreviewFill.Solid(it) }
                "gradient" -> {
                    val stops = (this["stops"] as? JsonArray)?.mapNotNull { stop ->
                        val arr = stop as? JsonArray ?: return@mapNotNull null
                        val c = arr.getOrNull(0).color(colors, 0) ?: return@mapNotNull null
                        val pos = (arr.getOrNull(1) as? JsonPrimitive)?.doubleOrNull?.toFloat() ?: 0f
                        pos.coerceIn(0f, 1f) to c
                    }.orEmpty()
                    if (stops.size >= 2) PreviewFill.Gradient((this["angle"] as? JsonPrimitive)?.floatOrNull ?: 180f, stops) else null
                }
                "image", "animated" -> this["src"].string()?.let {
                    PreviewFill.Image(
                        it,
                        (this["dim"] as? JsonPrimitive)?.floatOrNull ?: 0f,
                        (this["blur"] as? JsonPrimitive)?.floatOrNull ?: 0f,
                    )
                }
                "video" -> PreviewFill.Video(this["poster"].string())
                "material" -> {
                    val ref = this["ref"].string().orEmpty().removePrefix("@material/")
                    materials[ref].material(colors)?.let { PreviewFill.Glass(it) }
                }
                "slideshow" -> (this["items"] as? JsonArray)?.firstOrNull().fill(colors, materials)
                "layers" -> (this["layers"] as? JsonArray)?.firstOrNull().fill(colors, materials)
                "none" -> PreviewFill.None
                else -> null
            }
        }
        else -> return null
    }
}

private fun JsonElement?.material(colors: JsonObject): MaterialStyle? {
    val o = this as? JsonObject ?: return null
    fun f(key: String, def: Float) = (o[key] as? JsonPrimitive)?.floatOrNull ?: def
    return MaterialStyle(
        type = o["type"].string() ?: "frosted",
        blur = f("blur", 24f),
        tint = o["tint"].color(colors, 0) ?: Color(0x66FFFFFF),
        refraction = f("refraction", 0.5f),
        highlight = f("highlight", 0.6f),
    )
}
