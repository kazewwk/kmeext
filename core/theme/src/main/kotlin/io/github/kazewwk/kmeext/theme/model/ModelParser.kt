package io.github.kazewwk.kmeext.theme.model

import io.github.kazewwk.kmeext.theme.DECORATION_ORIGIN
import io.github.kazewwk.kmeext.theme.IssueCollector
import io.github.kazewwk.kmeext.theme.asString
import kotlinx.serialization.json.JsonObject

internal class ModelParser(
    private val issues: IssueCollector,
    private val file: String,
    private val strictLimits: Boolean = false,
) {
    fun model(json: JsonObject): ThemeModel = ModelNode(json, "$file:", issues, strictLimits).run {
        ThemeModel(
            tokens = this["tokens"].obj(::tokens) ?: Tokens(),
            surfaces = this["surfaces"].mapValuesNotNull { it.obj(::surface) },
            components = this["components"].obj(::components) ?: Components(),
            effects = this["effects"].obj(::effects) ?: Effects(),
            icons = this["icons"].entries().mapNotNull { (key, node) ->
                if (!IconKeys.isKnown(key)) {
                    node.warn("未知的图标键 $key")
                    null
                } else node.icon()?.let { key to it }
            }.toMap(),
            layout = this["layout"].mapValuesNotNull { it.obj(::layout) },
            decorations = this["decorations"].mapValuesNotNull { node ->
                node.items(Decoration.MAX_PER_PAGE)?.mapNotNull { it.obj(::decoration) }
            },
            perConversation = this["perConversation"].mapValuesNotNull { it.obj(::surface) },
        )
    }

    fun surface(json: JsonObject, path: String): SurfaceStyle =
        surface(ModelNode(json, "$file:$path", issues, strictLimits))

    private fun tokens(n: ModelNode) = Tokens(
        colors = n["color"].mapValuesNotNull(ModelNode::colors),
        radius = n["radius"].mapValuesNotNull(ModelNode::float),
        font = n["font"].obj {
            FontSpec(
                faces = entries().filterKeys { it !in FONT_FIELDS }.mapNotNull { (key, node) ->
                    node.asset()?.let { key to it }
                }.toMap(),
                scale = this["scale"].float() ?: 1f,
                applyTo = this["applyTo"].strings(FontSpec.APPLY_TARGETS).orEmpty(),
            )
        },
        materials = n["material"].mapValuesNotNull { it.obj(::material) },
    )

    private fun surface(n: ModelNode) = SurfaceStyle(
        background = if (n["backgroundVisible"].bool() == false) Background.None else n["background"].background()?.forSurface(),
        transparent = n["transparent"].bool(),
        dim = n["dim"].bounded(0f..1f),
        perConversation = n["perConversation"].bool(),
        statusBar = n["statusBar"].obj {
            SurfaceStatusBar(this["color"].colors(), this["icons"].choice(BarStyle.entries, BarStyle::key))
        },
        logo = n["logo"].assets(),
        loginButton = n["loginButton"].assets(),
        special = n["special"].items(SpecialBackground.MAX_GROUPS).orEmpty().mapNotNull { it.obj(::special) },
        specialEnabled = n["specialEnabled"].bool() ?: true,
        liveWallpaper = n["liveWallpaper"].bool(),
    )

    private fun special(n: ModelNode): SpecialBackground? {
        val scope = n["scope"].choice(MessageScope.entries, MessageScope::key) ?: MessageScope.ANY
        val caseSensitive = n["caseSensitive"].bool() ?: false
        val keywords = n["keywords"].required().items(SpecialBackground.MAX_KEYWORDS)?.mapNotNull {
            it.read("关键词须为非空字符串") { value -> value.asString?.takeIf(String::isNotBlank) }
        } ?: return null
        if (keywords.isEmpty()) {
            n["keywords"].warn("至少需要一个有效关键词")
            return null
        }
        return SpecialBackground(
            keywords = keywords,
            background = n["background"].required().background()?.forSurface() ?: return null,
            match = n["match"].choice("contains") ?: "contains",
            duration = n["duration"].nonNegativeLong() ?: 0,
            scope = scope,
            caseSensitive = caseSensitive,
            display = n["display"].choice(SpecialDisplay.entries, SpecialDisplay::key) ?: SpecialDisplay.SWAP,
            dim = n["dim"].bounded(0f..1f),
        )
    }

    private fun layout(n: ModelNode) = LayoutSpec(
        headerHeight = n["headerHeight"].bounded(LayoutSpec.HEADER_HEIGHT, clamp = true),
        listInset = n["listInset"].bounded(LayoutSpec.LIST_INSET, clamp = true),
        listOffset = n["listOffset"].bounded(LayoutSpec.LIST_OFFSET, clamp = true),
        preset = n["preset"].int(),
        listTopFade = n["listTopFade"].bounded(LayoutSpec.TOP_EFFECT_HEIGHT, clamp = true),
        headerClipTop = n["headerClipTop"].bounded(LayoutSpec.TOP_EFFECT_HEIGHT, clamp = true),
        avatarVisible = n["avatarVisible"].bool(),
        listBottomFade = n["listBottomFade"].bounded(LayoutSpec.TOP_EFFECT_HEIGHT, clamp = true),
        fadeUnit = n["fadeUnit"].choice(FadeUnit.entries, FadeUnit::key) ?: FadeUnit.DP,
        collapsedListHeight = n["collapsedListHeight"].bounded(0f..4096f, clamp = true),
        selfAvatarVisible = n["selfAvatarVisible"].bool(),
        peerAvatarVisible = n["peerAvatarVisible"].bool(),
        menuAtRight = n["menuAtRight"].bool(),
        kmeerModule = n["kmeerModule"].choice("usagi", "hana", "amai", "ocha", "scarlet", "breeze", "rrine"),
        foldControlHeight = n["foldControlHeight"].bounded(0f..80f, clamp = true),
        foldedByDefault = n["foldedByDefault"].bool(),
        contactRowHeight = n["contactRowHeight"].bounded(40f..160f, clamp = true),
        contactCardInset = n["contactCardInset"].bounded(0f..40f, clamp = true),
        contactGroupInset = n["contactGroupInset"].bounded(0f..40f, clamp = true),
        kmeerTopHeight = n["kmeerTopHeight"].int()?.coerceIn(0, 320),
        kmeerTopScale = n["kmeerTopScale"].int()?.coerceIn(0, 150),
        kmeerListTopMargin = n["kmeerListTopMargin"].int()?.coerceIn(-320, 320) ?: 0,
        kmeerListBottomMargin = n["kmeerListBottomMargin"].int()?.coerceIn(-320, 320) ?: 0,
        floatingTabButton = n["floatingTabButton"].obj {
            val size = this["size"].required().bounded(36f..100f, clamp = true) ?: return@obj null
            val bottom = this["bottom"].bounded(0f..120f, clamp = true) ?: 0f
            FloatingTabButtonSpec(size, bottom, this["end"].bounded(0f..120f, clamp = true))
        },
        floatingTabBar = n["floatingTabBar"].obj {
            val height = this["height"].required().bounded(44f..100f, clamp = true) ?: return@obj null
            val bottom = this["bottom"].bounded(0f..120f, clamp = true) ?: 0f
            val side = this["side"].bounded(0f..120f, clamp = true) ?: 0f
            FloatingTabBarSpec(height, bottom, side, this["width"].bounded(120f..600f, clamp = true))
        },
    )

    private fun decoration(n: ModelNode): Decoration? {
        val src = n["src"].required().assets() ?: return null
        return Decoration(
            src = src,
            anchor = n["anchor"].choice(DECORATION_ANCHORS, Alignment::key) ?: Alignment.TOP,
            width = n["width"].float(),
            height = n["height"].float(),
            inset = n["inset"].insets(),
            scale = n["scale"].choice(ScaleMode.entries, ScaleMode::key) ?: ScaleMode.CROP,
            layer = n["layer"].choice(ParticleLayer.entries, ParticleLayer::key) ?: ParticleLayer.BACK,
            fadeOnScroll = n["fadeOnScroll"].bool() ?: false,
            enter = n["enter"].choice(LayerEnter.entries, LayerEnter::key) ?: LayerEnter.NONE,
            topInsetWidthRatio = n["topInsetWidthRatio"].bounded(0f..1f) ?: 0f,
            yieldTo = n["yieldTo"].choice(DecorationYield.entries, DecorationYield::key),
            origin = n[DECORATION_ORIGIN].long() ?: 0,
            kmeerHomeCard = n["kmeerHomeCard"].choice(KmeerHomeCard.entries, KmeerHomeCard::key),
        )

    }

    private fun ModelNode.icon(): IconSpec? {
        if (hasStates()) return states { it.icon() }?.let(IconSpec::States)
        if (value.asStringOrNull() == "none") return IconSpec.None
        if (value is JsonObject && "tint" in value) return this["tint"].colors()?.let(IconSpec::Tint)
        val tintable = if (value is JsonObject) this["tintable"].bool() == true else false
        return asset()?.let { IconSpec.Image(it, tintable) }
    }

    companion object {
        private val FONT_FIELDS = setOf("scale", "applyTo")
        private val DECORATION_ANCHORS = Alignment.entries.filter { it != Alignment.LEFT && it != Alignment.RIGHT }
    }
}

internal fun kotlinx.serialization.json.JsonElement?.asStringOrNull(): String? = this?.asString

internal fun <T> ModelNode.mapValuesNotNull(parse: (ModelNode) -> T?): Map<String, T> =
    entries().mapNotNull { (key, node) -> parse(node)?.let { key to it } }.toMap()
