package io.github.kazewwk.kmeext.theme.model

import io.github.kazewwk.kmeext.theme.AssetRefs
import io.github.kazewwk.kmeext.theme.asNumber
import kotlinx.serialization.json.JsonObject

internal fun ModelNode.background(): Background? {
    if (hasStates()) return states { it.background() }?.let(Background::Stateful)
    val shorthand = value.asStringOrNull()
    if (shorthand != null) {
        if (shorthand == "none") return Background.None
        ThemeColor.parseOrNull(shorthand)?.let { return Background.Color(it) }
        if (AssetRefs.isAssetRef(shorthand)) {
            return assets()?.let(::mediaBackground)
        }
        warn("无效的背景简写")
        return null
    }
    return obj {
        val o = value as JsonObject
        // A merged layer list can retain density keys from the base shorthand.
        if (o["type"].asStringOrNull() != "layers" && o.keys.any { it in setOf("hd", "fhd", "qhd") }) {
            return@obj assets()?.let(::mediaBackground)
        }
        val type = if ("type" !in o && "color" in o) "color"
            else this["type"].required().text() ?: return@obj null
        val motion = LayerMotion(
            enter = this["enter"].choice(LayerEnter.entries, LayerEnter::key) ?: LayerEnter.NONE,
            enterDuration = this["enterDuration"].nonNegativeLong(),
            visibility = this["visibility"].obj {
                LayerVisibility(this["show"].nonNegativeLong() ?: 800, this["hide"].nonNegativeLong() ?: 200)
            } ?: LayerVisibility(),
        )
        when (type) {
            "none", "frosted", "liquid" -> if (type == "none" && "tint" !in o) Background.None
                else material(this)?.let { Background.MaterialFill(it, motion) }
            "color" -> colorBackground(this["color"].required().colors(), motion)
            "gradient" -> gradient(this, motion)
            "image" -> this["src"].required().assets()?.let { src ->
                val blur = this["blur"]
                Background.Image(
                    src = src,
                    scale = scale(),
                    align = align(),
                    blur = if (blur.value is JsonObject) 0f else blur.float() ?: 0f,
                    dim = this["dim"].bounded(0f..1f) ?: 0f,
                    parallax = this["parallax"].bounded(0f..Background.MAX_PARALLAX) ?: 0f,
                    anchor = anchor(),
                    follow = this["follow"].bool() ?: false,
                    motion = motion,
                    shortImageAnchor = this["shortImageAnchor"].choice(ScrollAnchor.entries, ScrollAnchor::key),
                    blurMode = if (blur.value is JsonObject) {
                        blur["mode"].required().choice(BlurMode.entries, BlurMode::key) ?: BlurMode.DISPLAY
                    } else BlurMode.DISPLAY,
                    foreground = this["foreground"].bool() ?: false,
                    particles = this["particles"].obj {
                        this["mode"].required().choice("kmeer")?.let {
                            SpriteParticles(this["spriteScale"].bounded(.01f..16f) ?: 1f)
                        }
                    },
                )
            }
            "animated" -> this["src"].required().assets()?.let {
                Background.Animated(it, this["fps"].int(1..60), motion)
            }
            "video" -> this["src"].required().assets()?.let { src ->
                Background.Video(
                    src = src,
                    poster = this["poster"].assets(),
                    loop = this["loop"].bool() ?: true,
                    speed = this["speed"].float() ?: 1f,
                    scale = scale(),
                    align = align(),
                    volume = this["volume"].bounded(0f..1f) ?: this["volumeSwitch"]
                        .read("应为有限数字") { it.asNumber }?.let { if (it == 1.0) 1f else 0f } ?: 0f,
                    anchor = anchor(),
                    follow = this["follow"].bool() ?: false,
                    motion = motion,
                    geometry = this["geometry"].choice(VideoGeometry.entries, VideoGeometry::key) ?: VideoGeometry.STANDARD,
                )
            }
            "slideshow" -> slideshow(this, motion)
            "layers" -> this["layers"].required().items(Background.MAX_LAYERS)?.let { nodes ->
                val layers = nodes.mapNotNull { node ->
                    val background = node.background() ?: return@mapNotNull null
                    val z = node["z"].int() ?: 0
                    if (node["visible"].bool() == false) null else z to background
                }.sortedBy { it.first }.map { it.second }
                Background.Layers(layers, motion)
            }
            "material" -> this["ref"].required().obj(::material)?.let { Background.MaterialFill(it, motion) }
            else -> {
                this["type"].warn("未知的背景类型 $type")
                null
            }
        }
    }
}

private fun mediaBackground(asset: StateValue<AssetRef>): Background {
    val extensions = asset.variants
        .flatMap { it.paths }.map(AssetRefs::extension)
    return when {
        extensions.all { it == "mp4" || it == "webm" } -> Background.Video(asset)
        extensions.all { it == "gif" || it == "apng" } -> Background.Animated(asset)
        else -> Background.Image(asset)
    }
}

internal fun Background.forSurface(): Background = when (this) {
    is Background.MaterialFill -> colorBackground(material.tint, motion) ?: Background.None
    is Background.Layers -> copy(layers = layers.map(Background::forSurface))
    is Background.Stateful -> copy(states = states.map(Background::forSurface))
    else -> this
}

private fun colorBackground(colors: StateValue<ThemeColor>?, motion: LayerMotion): Background? {
    colors ?: return null
    val states = colors.map { Background.Color(it, motion) }
    return if (colors.hasVariants) Background.Stateful(states) else states.normal
}

private fun ModelNode.scale() = this["scale"].choice(ScaleMode.entries, ScaleMode::key) ?: ScaleMode.CROP
private fun ModelNode.align() = this["align"].read("未知的对齐方式") { it.asStringOrNull()?.let(Alignment::parse) }
    ?: Alignment.CENTER
private fun ModelNode.anchor() = this["anchor"].choice(ScrollAnchor.entries, ScrollAnchor::key) ?: ScrollAnchor.TOP

private fun gradient(n: ModelNode, motion: LayerMotion): Background.Gradient? {
    val stops = n["stops"].required().items()?.mapNotNull { stop ->
        val pair = stop.tuple(2) ?: return@mapNotNull null
        val color = pair[0].colors() ?: return@mapNotNull null
        val position = pair[1].bounded(0f..1f) ?: return@mapNotNull null
        GradientStop(color, position)
    } ?: return null
    if (stops.size < 2) {
        n["stops"].warn("渐变至少需要两个有效色标")
        return null
    }
    return Background.Gradient(
        kind = n["kind"].choice(GradientKind.entries, GradientKind::key) ?: GradientKind.LINEAR,
        angle = n["angle"].float() ?: 0f,
        stops = stops,
        animate = n["animate"].obj {
            this["mode"].required().choice(GradientAnimationMode.entries, GradientAnimationMode::key)?.let {
                GradientAnimation(it, this["period"].nonNegativeLong() ?: 8000)
            }
        },
        motion = motion,
    )
}

private fun slideshow(n: ModelNode, motion: LayerMotion): Background.Slideshow? {
    val items = n["items"].required().items()?.mapNotNull { it.assets() } ?: return null
    if (items.isEmpty()) {
        n["items"].warn("幻灯片至少需要一张图片")
        return null
    }
    return Background.Slideshow(
        items = items,
        advance = n["advance"].choice(SlideshowAdvance.entries, SlideshowAdvance::key) ?: SlideshowAdvance.INTERVAL,
        interval = n["interval"].nonNegativeLong() ?: 15000,
        transition = n["transition"].text() ?: "crossfade",
        order = n["order"].choice(SlideshowOrder.entries, SlideshowOrder::key) ?: SlideshowOrder.SEQUENTIAL,
        motion = motion,
    )
}

internal fun material(n: ModelNode): Material? {
    val type = n["type"].required().choice(MaterialType.entries, MaterialType::key) ?: return null
    return Material(
        type = type,
        blur = n["blur"].float() ?: 0f,
        tint = n["tint"].colors() ?: StateValue(ThemeColor.TRANSPARENT),
        saturation = n["saturation"].float() ?: 1f,
        refraction = n["refraction"].float() ?: 0f,
        dispersion = n["dispersion"].float() ?: 0f,
        highlight = n["highlight"].float() ?: 0f,
        edge = n["edge"].float() ?: 0f,
        noise = n["noise"].float() ?: 0f,
    )
}
