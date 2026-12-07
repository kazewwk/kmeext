package io.github.kazewwk.kmeext.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.theme.AssetRefs
import io.github.kazewwk.kmeext.theme.JsonMerge
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.theme.DarkMode
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.preview.color
import io.github.kazewwk.kmeext.ui.preview.obj
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Everything a panel needs: the edit session, the effective theme and an asset picker. */
class PanelContext(
    val state: StudioState,
    /** Effective theme for the previewed app and mode, references expanded. */
    val effective: JsonObject,
    val app: HostApp,
    val pickAsset: (UserAssetKind, (String) -> Unit) -> Unit,
    val pickColor: (title: String, initial: Color, (Color) -> Unit) -> Unit,
    internal val glassDefaults: Map<String, List<JsonElement>> = emptyMap(),
    internal val assetReference: (String) -> String? = { null },
) {
    fun value(p: String) = effective.at(path(p))
    fun float(p: String, def: Float) = value(p).asFloat() ?: def
    fun string(p: String) = value(p).asString()
    fun bool(p: String, def: Boolean) = value(p).asBool() ?: def
    fun color(p: String): Color? = value(p).color(effective.obj("tokens").obj("color"), 0)
    internal fun backgroundColor(p: String): Color? = color(p) ?: color("$p.color")
    internal fun setColor(p: String, color: Color) = set(p, json(hex(color)))

    internal fun setBubbleFill(side: String, fill: JsonElement) {
        val bubble = "components.bubble.$side"
        state.setAll(mapOf(path("$bubble.image") to null, path("$bubble.background") to fill))
    }

    internal fun setSurfaceMedia(p: String, type: String, src: String) =
        set(p, jsonObject(JsonMerge.REPLACE to json(true), "type" to json(type), "src" to json(src)))

    internal fun setSurfaceOption(p: String, type: String, key: String, value: JsonElement, gesture: String? = null) {
        val background = this.value(p)
        val shorthand = background.asString()
        val draft = state.overrides.at(path(p)) as? JsonObject
        if (shorthand != null && draft?.get("src") == null) {
            val src = assetReference(shorthand) ?: shorthand.takeIf { AssetRefs.isUser(it) || AssetRefs.isQualified(it) }
                ?: return
            set(p, JsonObject(draft.orEmpty() + mapOf("type" to json(type), "src" to json(src), key to value)), gesture)
        } else {
            state.setAll(mapOf(path("$p.type") to json(type), path("$p.$key") to value), gesture)
        }
    }

    fun overridden(p: String) = state.isOverridden(path(p))
    fun set(p: String, v: kotlinx.serialization.json.JsonElement?, gesture: String? = null) = state.set(path(p), v, gesture)
    fun reset(p: String) = state.reset(path(p))
}

@Composable
fun PanelColumn(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.m)) { content() }
}

// ---------------------------------------------------------------------------------------------
// Colors

private val ColorTokens = listOf(
    "primary" to R.string.token_primary,
    "onPrimary" to R.string.token_on_primary,
    "surface" to R.string.token_surface,
    "textPrimary" to R.string.token_text_primary,
    "textSecondary" to R.string.token_text_secondary,
    "textOnBubbleSelf" to R.string.token_text_bubble_self,
    "link" to R.string.token_link,
    "icon" to R.string.token_icon,
    "badge" to R.string.token_badge,
    "divider" to R.string.token_divider,
    "background" to R.string.token_background,
)

@Composable
fun ColorsPanel(ctx: PanelContext) = PanelColumn {
    val modePath = path("darkMode")
    val selected = DarkMode.fromKey(ctx.state.overrides.at(modePath).asString() ?: ctx.string("darkMode"))
        ?: DarkMode.AUTOMATIC
    ControlGroup(stringResource(R.string.studio_dark_mode)) {
        SegmentedRow(
            null,
            listOf(
                Choice(DarkMode.AUTOMATIC, stringResource(R.string.studio_dark_auto)),
                Choice(DarkMode.SAME_AS_LIGHT, stringResource(R.string.studio_dark_same)),
                Choice(DarkMode.BACKGROUND_ONLY, stringResource(R.string.studio_dark_background)),
            ),
            selected,
            onSelect = { ctx.state.set(modePath, json(it.key)) },
            overridden = ctx.state.isOverridden(modePath),
            onReset = { ctx.state.reset(modePath) },
        )
        Text(
            stringResource(
                when (selected) {
                    DarkMode.AUTOMATIC -> R.string.studio_dark_auto_desc
                    DarkMode.SAME_AS_LIGHT -> R.string.studio_dark_same_desc
                    DarkMode.BACKGROUND_ONLY -> R.string.studio_dark_background_desc
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = Space.xs),
        )
    }
    ControlGroup(stringResource(R.string.studio_group_tokens)) {
        ColorTokens.forEachIndexed { i, (key, label) ->
            if (i > 0) Divider(inset = 0.dp)
            val p = "tokens.color.$key"
            val title = stringResource(label)
            ColorRow(
                title,
                ctx.color(p),
                onClick = { ctx.pickColor(title, ctx.color(p) ?: Color.White) { ctx.set(p, json(hex(it))) } },
                overridden = ctx.overridden(p),
                onReset = { ctx.reset(p) },
            )
        }
    }
}


// ---------------------------------------------------------------------------------------------
// Background

private val Surfaces = listOf("global", "main", "chat", "contacts", "drawer", "settings", "profile", "secondary", "other")

private enum class BgType(val json: String, val label: Int) {
    COLOR("color", R.string.bg_color), GRADIENT("gradient", R.string.bg_gradient), IMAGE("image", R.string.bg_image),
    ANIMATED("animated", R.string.bg_animated), VIDEO("video", R.string.bg_video), NONE("none", R.string.bg_none),
}

private fun BgType.assetKind() = when (this) {
    BgType.VIDEO -> UserAssetKind.VIDEO
    BgType.ANIMATED -> UserAssetKind.ANIMATED
    else -> UserAssetKind.IMAGE
}

@Composable
fun BackgroundPanel(ctx: PanelContext) = PanelColumn {
    var surface by rememberSaveable { mutableStateOf("global") }
    val base = "surfaces.$surface"
    val bgPath = "$base.background"
    val bg = ctx.value(bgPath)
    val type = when {
        bg is JsonObject -> BgType.entries.firstOrNull { it.json == bg["type"].asString() } ?: BgType.COLOR
        bg.asString() == "none" -> BgType.NONE
        ctx.backgroundColor(bgPath) != null -> BgType.COLOR
        else -> when (AssetRefs.extension(bg.asString().orEmpty())) {
            "mp4", "webm" -> BgType.VIDEO
            "gif", "apng" -> BgType.ANIMATED
            "" -> BgType.NONE
            else -> BgType.IMAGE
        }
    }
    val surfaceLabels = mapOf(
        "global" to stringResource(R.string.surface_global), "main" to stringResource(R.string.surface_main),
        "chat" to stringResource(R.string.surface_chat), "contacts" to stringResource(R.string.surface_contacts),
        "settings" to stringResource(R.string.surface_settings), "profile" to stringResource(R.string.surface_profile),
        "drawer" to stringResource(R.string.page_drawer), "secondary" to stringResource(R.string.surface_secondary),
        "other" to stringResource(R.string.surface_other),
    )

    ControlGroup(stringResource(R.string.studio_group_page)) {
        SegmentedRow(null, Surfaces.filter { it != "drawer" || ctx.app == HostApp.QQ }.map { Choice(it, surfaceLabels.getValue(it)) }, surface, { surface = it })
        Divider(inset = 0.dp)
        SwitchRow(
            stringResource(R.string.bg_transparent),
            ctx.bool("$base.transparent", ctx.bool("surfaces.global.transparent", true)),
            { ctx.set("$base.transparent", json(it)) },
            summary = stringResource(R.string.bg_transparent_summary),
            overridden = ctx.overridden("$base.transparent"),
            onReset = { ctx.reset("$base.transparent") },
        )
    }

    ControlGroup(stringResource(R.string.studio_group_type)) {
        SegmentedRow(
            null,
            BgType.entries.map { Choice(it, stringResource(it.label)) },
            type,
            { t ->
                when (t) {
                    BgType.COLOR -> ctx.setColor(bgPath, ctx.color("tokens.color.background") ?: Color(0xFFF5F5F7))
                    BgType.GRADIENT -> ctx.set(bgPath, jsonObject(
                        JsonMerge.REPLACE to json(true), "type" to json("gradient"), "kind" to json("linear"), "angle" to json(160),
                        "stops" to JsonArray(listOf(JsonArray(listOf(json("#FFFFE3EC"), json(0))), JsonArray(listOf(json("#FFE3F1FF"), json(1))))),
                    ))
                    BgType.NONE -> ctx.set(bgPath, json("none"))
                    else -> ctx.pickAsset(t.assetKind()) { src -> ctx.setSurfaceMedia(bgPath, t.json, src) }
                }
            },
            overridden = ctx.overridden(bgPath),
            onReset = { ctx.reset(bgPath) },
        )
    }

    when (type) {
        BgType.COLOR -> ControlGroup {
            val color = ctx.backgroundColor(bgPath)
            val title = stringResource(R.string.bg_color)
            ColorRow(title, color, { ctx.pickColor(title, color ?: Color.White) { ctx.setColor(bgPath, it) } })
        }
        BgType.GRADIENT -> ControlGroup {
            val stops = (ctx.value("$bgPath.stops") as? JsonArray).orEmpty()
            stops.forEachIndexed { i, stop ->
                val c = (stop as? JsonArray)?.getOrNull(0).color(ctx.effective.obj("tokens").obj("color"), 0)
                val title = stringResource(R.string.bg_stop, i + 1)
                ColorRow(title, c, {
                    ctx.pickColor(title, c ?: Color.White) { picked ->
                        val updated = JsonArray(stops.mapIndexed { j, s -> if (j == i) JsonArray(listOf(json(hex(picked)), (s as JsonArray)[1])) else s })
                        ctx.setSurfaceOption(bgPath, type.json, "stops", updated)
                    }
                })
                Divider(inset = 0.dp)
            }
            SliderRow(stringResource(R.string.bg_angle), ctx.float("$bgPath.angle", 180f), 0f..360f, { ctx.setSurfaceOption(bgPath, type.json, "angle", json(it.toInt()), "angle") })
        }
        BgType.IMAGE, BgType.ANIMATED, BgType.VIDEO -> ControlGroup {
            AssetRow(
                stringResource(type.label),
                ctx.string("$bgPath.src") ?: bg.asString(),
                onPick = { ctx.pickAsset(type.assetKind()) { src ->
                    if (bg is JsonObject) ctx.setSurfaceOption(bgPath, type.json, "src", json(src))
                    else ctx.setSurfaceMedia(bgPath, type.json, src)
                } },
                onClear = { ctx.reset(bgPath) },
                overridden = ctx.overridden(bgPath),
            )
            Divider(inset = 0.dp)
            val scale = ctx.string("$bgPath.scale") ?: "crop"
            SegmentedRow(
                stringResource(R.string.bg_scale),
                buildList {
                    add(Choice("crop", stringResource(R.string.scale_crop)))
                    add(Choice("fit", stringResource(R.string.scale_fit)))
                    add(Choice("inside", stringResource(R.string.scale_inside)))
                    add(Choice("stretch", stringResource(R.string.scale_stretch)))
                    if (type == BgType.IMAGE) add(Choice("scroll", stringResource(R.string.scale_scroll)))
                },
                scale,
                { ctx.setSurfaceOption(bgPath, type.json, "scale", json(it)) },
                overridden = ctx.overridden("$bgPath.scale"),
                onReset = { ctx.reset("$bgPath.scale") },
            )
            if (scale == "scroll") {
                SegmentedRow(
                    stringResource(R.string.bg_anchor),
                    listOf(Choice("top", stringResource(R.string.anchor_top)), Choice("bottom", stringResource(R.string.anchor_bottom))),
                    ctx.string("$bgPath.anchor") ?: "top",
                    { ctx.setSurfaceOption(bgPath, type.json, "anchor", json(it)) },
                )
                SwitchRow(stringResource(R.string.bg_follow), ctx.bool("$bgPath.follow", false), { ctx.setSurfaceOption(bgPath, type.json, "follow", json(it)) }, summary = stringResource(R.string.bg_follow_summary))
            } else if (scale != "stretch") {
                SegmentedRow(
                    stringResource(R.string.bg_align),
                    listOf(
                        Choice("center", stringResource(R.string.align_center)), Choice("top", stringResource(R.string.anchor_top)),
                        Choice("bottom", stringResource(R.string.anchor_bottom)), Choice("left", stringResource(R.string.align_left)),
                        Choice("right", stringResource(R.string.align_right)),
                    ),
                    ctx.string("$bgPath.align") ?: "center",
                    { ctx.setSurfaceOption(bgPath, type.json, "align", json(it)) },
                )
            }
            if (type == BgType.IMAGE) {
                Divider(inset = 0.dp)
                SliderRow(stringResource(R.string.bg_blur), ctx.float("$bgPath.blur", 0f), 0f..40f, { ctx.setSurfaceOption(bgPath, type.json, "blur", json(it.toInt()), "blur") })
                SliderRow(stringResource(R.string.bg_parallax), ctx.float("$bgPath.parallax", 0f), 0f..0.15f, { ctx.setSurfaceOption(bgPath, type.json, "parallax", json(it), "parallax") })
            }
            if (type == BgType.VIDEO) {
                Divider(inset = 0.dp)
                SliderRow(stringResource(R.string.bg_speed), ctx.float("$bgPath.speed", 1f), 0.25f..2f, { ctx.setSurfaceOption(bgPath, type.json, "speed", json(it), "speed") })
                SliderRow(
                    stringResource(R.string.bg_volume),
                    ctx.float("$bgPath.volume", 0f),
                    0f..1f,
                    { ctx.setSurfaceOption(bgPath, type.json, "volume", json(it), "volume") },
                    format = { if (it <= 0.001f) "静音" else "${(it * 100).toInt()}%" },
                )
            }
            SliderRow(stringResource(R.string.bg_dim), ctx.float("$bgPath.dim", 0f), 0f..0.8f, { ctx.setSurfaceOption(bgPath, type.json, "dim", json(it), "dim") })
            SegmentedRow(
                stringResource(R.string.bg_enter),
                listOf(Choice("none", stringResource(R.string.fx_none)), Choice("fade", stringResource(R.string.tr_fade)), Choice("rise", stringResource(R.string.enter_rise))),
                ctx.string("$bgPath.enter") ?: "none",
                { ctx.setSurfaceOption(bgPath, type.json, "enter", json(it)) },
            )
        }
        BgType.NONE -> Unit
    }
}

// ---------------------------------------------------------------------------------------------
// Material (glass)

internal val GlassTargets = listOf(
    "components.titleBar.background" to R.string.part_title_bar,
    "components.tabBar.background" to R.string.part_tab_bar,
    "components.inputBar.background" to R.string.part_input_bar,
    "components.bubble.peer.background" to R.string.part_bubble_peer,
    "components.card.background" to R.string.part_card,
)

@Composable
fun MaterialPanel(ctx: PanelContext) = PanelColumn {
    val selected = ctx.glassDefaults["components.inputBar.background"]?.firstOrNull { it.isGlassFill() }
        ?: ctx.value("components.inputBar.background")
    val materialName = glassMaterialName(ctx.effective, selected)
    val m = "tokens.material.$materialName"
    val type = ctx.string("$m.type") ?: "frosted"
    if (materialName != null) ControlGroup(stringResource(R.string.studio_group_material)) {
        SegmentedRow(
            null,
            listOf(Choice("none", stringResource(R.string.material_none)), Choice("frosted", stringResource(R.string.material_frosted)), Choice("liquid", stringResource(R.string.material_liquid))),
            type,
            { ctx.set("$m.type", json(it)) },
            overridden = ctx.overridden("$m.type"),
            onReset = { ctx.reset("$m.type") },
        )
        if (type != "none") {
            Divider(inset = 0.dp)
            SliderRow(stringResource(R.string.material_blur), ctx.float("$m.blur", 24f), 0f..60f, { ctx.set("$m.blur", json(it.toInt()), "m-blur") }, overridden = ctx.overridden("$m.blur"), onReset = { ctx.reset("$m.blur") })
            SliderRow(stringResource(R.string.material_saturation), ctx.float("$m.saturation", 1.2f), 0.5f..2f, { ctx.set("$m.saturation", json(it), "m-sat") })
            val tintTitle = stringResource(R.string.material_tint)
            ColorRow(tintTitle, ctx.color("$m.tint"), { ctx.pickColor(tintTitle, ctx.color("$m.tint") ?: Color(0x40FFFFFF)) { ctx.set("$m.tint", json(hex(it))) } }, overridden = ctx.overridden("$m.tint"), onReset = { ctx.reset("$m.tint") })
        }
        if (type == "liquid") {
            Divider(inset = 0.dp)
            SliderRow(stringResource(R.string.material_refraction), ctx.float("$m.refraction", 0.6f), 0f..1f, { ctx.set("$m.refraction", json(it), "m-ref") })
            SliderRow(stringResource(R.string.material_dispersion), ctx.float("$m.dispersion", 0.15f), 0f..1f, { ctx.set("$m.dispersion", json(it), "m-disp") })
            SliderRow(stringResource(R.string.material_highlight), ctx.float("$m.highlight", 0.8f), 0f..1f, { ctx.set("$m.highlight", json(it), "m-hl") })
        }
    }
    ControlGroup(stringResource(R.string.studio_group_material_targets)) {
        GlassTargets.forEachIndexed { i, (p, label) ->
            if (i > 0) Divider(inset = 0.dp)
            val defaults = ctx.glassDefaults[p].orEmpty()
            val values = glassTargetValues(path(p), ctx.effective, defaults)
            val local = ctx.state.overrides.at(path(p))
            val isGlass = (local ?: ctx.value(p)).isGlassFill()
            SwitchRow(
                stringResource(label),
                isGlass,
                { on -> ctx.set(p, if (on) values.on else values.off) },
                overridden = ctx.overridden(p),
                enabled = isGlass || values.on != null,
                onReset = { ctx.reset(p) },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Bubble

@Composable
fun BubblePanel(ctx: PanelContext, onEditNinePatch: (side: String, path: String) -> Unit) = PanelColumn {
    var side by rememberSaveable { mutableStateOf("self") }
    val b = "components.bubble.$side"
    val fill = ctx.value("$b.background")
    val image = ctx.string("$b.image") ?: ctx.string("$b.image.normal")
    val mode = when {
        image != null -> "image"
        fill.isGlassFill() -> "glass"
        (fill as? JsonObject)?.get("type").asString() == "gradient" -> "gradient"
        else -> "color"
    }
    ControlGroup(stringResource(R.string.studio_group_bubble_side)) {
        SegmentedRow(null, listOf(Choice("self", stringResource(R.string.bubble_self)), Choice("peer", stringResource(R.string.bubble_peer))), side, { side = it })
    }
    ControlGroup(stringResource(R.string.studio_group_bubble_style)) {
        SegmentedRow(
            null,
            listOf(
                Choice("color", stringResource(R.string.bg_color)), Choice("gradient", stringResource(R.string.bg_gradient)),
                Choice("glass", stringResource(R.string.material_glass)), Choice("image", stringResource(R.string.bubble_image)),
            ),
            mode,
            { m ->
                when (m) {
                    "color" -> ctx.setBubbleFill(side, json(hex(ctx.color("tokens.color.primary") ?: Color.Gray)))
                    "gradient" -> ctx.setBubbleFill(side, jsonObject(
                        JsonMerge.REPLACE to json(true), "type" to json("gradient"), "kind" to json("linear"),
                        "angle" to json(135), "stops" to JsonArray(listOf(
                            JsonArray(listOf(json("#FFFF8FB1"), json(0))), JsonArray(listOf(json("#FFE86A92"), json(1))),
                        )),
                    ))
                    "glass" -> ctx.setBubbleFill(side, glassMaterialName(ctx.effective)?.let { json("@material/$it") }
                        ?: jsonObject(JsonMerge.REPLACE to json(true), "type" to json("frosted"), "tint" to json("#FFF0F4")))
                    "image" -> ctx.pickAsset(UserAssetKind.NINE_PATCH) { p -> ctx.set("$b.image", json(p)); onEditNinePatch(side, p) }
                }
            },
        )
        Divider(inset = 0.dp)
        when (mode) {
            "color" -> {
                val t = stringResource(R.string.bg_color)
                val color = ctx.backgroundColor("$b.background")
                ColorRow(t, color, { ctx.pickColor(t, color ?: Color.White) { ctx.setBubbleFill(side, json(hex(it))) } })
            }
            "image" -> AssetRow(
                stringResource(R.string.bubble_image),
                image,
                onPick = { ctx.pickAsset(UserAssetKind.NINE_PATCH) { p -> ctx.set("$b.image", json(p)); onEditNinePatch(side, p) } },
                onClear = { ctx.set("$b.image", null) },
            )
            else -> Unit
        }
        if (mode != "image") {
            SliderRow(stringResource(R.string.bubble_radius), ctx.float("$b.radius", 18f), 0f..28f, { ctx.set("$b.radius", json(it.toInt()), "b-radius-$side") }, overridden = ctx.overridden("$b.radius"), onReset = { ctx.reset("$b.radius") })
        }
        val textTitle = stringResource(R.string.bubble_text_color)
        ColorRow(textTitle, ctx.color("$b.textColor"), { ctx.pickColor(textTitle, ctx.color("$b.textColor") ?: Color.Black) { ctx.set("$b.textColor", json(hex(it))) } }, overridden = ctx.overridden("$b.textColor"), onReset = { ctx.reset("$b.textColor") })
    }
}

// ---------------------------------------------------------------------------------------------
// Avatar

@Composable
fun AvatarPanel(ctx: PanelContext) = PanelColumn {
    val a = "components.avatar"
    val shape = ctx.string("$a.shape") ?: "circle"
    ControlGroup(stringResource(R.string.studio_group_avatar_shape)) {
        SegmentedRow(
            null,
            listOf(
                Choice("circle", stringResource(R.string.avatar_circle)), Choice("squircle", stringResource(R.string.avatar_squircle)),
                Choice("rounded", stringResource(R.string.avatar_rounded)), Choice("square", stringResource(R.string.avatar_square)),
            ),
            shape,
            { ctx.set("$a.shape", json(it)) },
            overridden = ctx.overridden("$a.shape"),
            onReset = { ctx.reset("$a.shape") },
        )
        if (shape == "rounded") {
            SliderRow(stringResource(R.string.avatar_radius), ctx.float("$a.radius", 12f), 0f..24f, { ctx.set("$a.radius", json(it.toInt()), "a-radius") })
        }
    }
    ControlGroup(stringResource(R.string.studio_group_avatar_border)) {
        SliderRow(stringResource(R.string.avatar_border_width), ctx.float("$a.border.width", 0f), 0f..4f, { ctx.set("$a.border.width", json(it), "a-bw") })
        val t = stringResource(R.string.avatar_border_color)
        ColorRow(t, ctx.color("$a.border.color"), { ctx.pickColor(t, ctx.color("$a.border.color") ?: Color.White) { ctx.set("$a.border.color", json(hex(it))) } })
        Divider(inset = 0.dp)
        AssetRow(stringResource(R.string.avatar_frame), ctx.string("$a.frame"), onPick = { ctx.pickAsset(UserAssetKind.IMAGE) { p -> ctx.set("$a.frame", json(p)) } }, onClear = { ctx.reset("$a.frame") })
    }
}

// ---------------------------------------------------------------------------------------------
// Bars

@Composable
fun BarsPanel(ctx: PanelContext) = PanelColumn {
    var bar by rememberSaveable { mutableStateOf("tabBar") }
    val c = "components.$bar"
    ControlGroup(stringResource(R.string.studio_group_bar)) {
        SegmentedRow(
            null,
            listOf(Choice("titleBar", stringResource(R.string.part_title_bar)), Choice("tabBar", stringResource(R.string.part_tab_bar)), Choice("inputBar", stringResource(R.string.part_input_bar))),
            bar,
            { bar = it },
        )
    }
    ControlGroup(stringResource(R.string.studio_group_bar_style)) {
        if (bar == "tabBar") {
            SegmentedRow(
                stringResource(R.string.bar_tab_style),
                listOf(Choice("docked", stringResource(R.string.bar_docked)), Choice("floating", stringResource(R.string.bar_floating))),
                ctx.string("$c.style") ?: "docked",
                { ctx.set("$c.style", json(it)) },
                overridden = ctx.overridden("$c.style"),
                onReset = { ctx.reset("$c.style") },
            )
            if (ctx.string("$c.style") == "floating") {
                SliderRow(stringResource(R.string.bar_radius), ctx.float("$c.radius", 24f), 8f..32f, { ctx.set("$c.radius", json(it.toInt()), "bar-radius") })
            }
            Divider(inset = 0.dp)
            val sel = stringResource(R.string.bar_label_selected)
            val nor = stringResource(R.string.bar_label_normal)
            ColorRow(sel, ctx.color("$c.labelColor.selected"), { ctx.pickColor(sel, ctx.color("$c.labelColor.selected") ?: Color.Black) { ctx.set("$c.labelColor.selected", json(hex(it))) } })
            ColorRow(nor, ctx.color("$c.labelColor.normal"), { ctx.pickColor(nor, ctx.color("$c.labelColor.normal") ?: Color.Gray) { ctx.set("$c.labelColor.normal", json(hex(it))) } })
        }
        if (bar == "titleBar") {
            val t = stringResource(R.string.bar_text_color)
            ColorRow(t, ctx.color("$c.textColor"), { ctx.pickColor(t, ctx.color("$c.textColor") ?: Color.Black) { ctx.set("$c.textColor", json(hex(it))) } }, overridden = ctx.overridden("$c.textColor"), onReset = { ctx.reset("$c.textColor") })
            SwitchRow(stringResource(R.string.bar_divider), ctx.bool("$c.divider", false), { ctx.set("$c.divider", json(it)) })
        }
        if (bar == "inputBar") {
            val f = stringResource(R.string.bar_field_color)
            ColorRow(f, ctx.color("$c.fieldBackground"), { ctx.pickColor(f, ctx.color("$c.fieldBackground") ?: Color.White) { ctx.set("$c.fieldBackground", json(hex(it))) } })
            SliderRow(stringResource(R.string.bar_field_radius), ctx.float("$c.fieldRadius", 18f), 0f..24f, { ctx.set("$c.fieldRadius", json(it.toInt()), "field-radius") })
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Effects

private val Presets = listOf("none", "float", "sakura", "snow", "rain", "bubbles", "stars", "fireflies", "confetti")

@Composable
fun EffectsPanel(ctx: PanelContext) = PanelColumn {
    val particles = ctx.value("effects.particles") as? JsonArray
    val first = particles?.firstOrNull() as? JsonObject
    val preset = first?.get("preset").asString() ?: "none"
    val presetLabels = mapOf(
        "none" to stringResource(R.string.fx_none), "float" to stringResource(R.string.fx_float), "sakura" to stringResource(R.string.fx_sakura), "snow" to stringResource(R.string.fx_snow),
        "rain" to stringResource(R.string.fx_rain), "bubbles" to stringResource(R.string.fx_bubbles), "stars" to stringResource(R.string.fx_stars),
        "fireflies" to stringResource(R.string.fx_fireflies), "confetti" to stringResource(R.string.fx_confetti),
    )
    fun writeParticle(update: (JsonObject) -> JsonObject) {
        val base = first ?: jsonObject("preset" to json("sakura"), "surfaces" to jsonArray(listOf("main", "chat")), "count" to json(20))
        ctx.set("effects.particles", JsonArray(listOf(update(base))))
    }
    ControlGroup(stringResource(R.string.studio_group_particles)) {
        SegmentedRow(null, Presets.map { Choice(it, presetLabels.getValue(it)) }, preset, { p ->
            if (p == "none") ctx.set("effects.particles", JsonArray(emptyList())) else writeParticle { JsonObject(it + ("preset" to json(p))) }
        })
        if (preset != "none") {
            Divider(inset = 0.dp)
            SliderRow(stringResource(R.string.fx_count), first?.get("count").asFloat() ?: 20f, 4f..60f, { v -> writeParticle { JsonObject(it + ("count" to json(v.toInt()))) } })
            SliderRow(stringResource(R.string.fx_wind), first?.get("wind").asFloat() ?: 0.2f, -1f..1f, { v -> writeParticle { JsonObject(it + ("wind" to json(v))) } })
            SwitchRow(
                stringResource(R.string.fx_gyro),
                first?.get("sensor").asString() == "gyro",
                { on -> writeParticle { JsonObject(it + ("sensor" to json(if (on) "gyro" else "none"))) } },
            )
            AssetRow(
                stringResource(R.string.fx_sprite),
                first?.get("sprites").asStringList().firstOrNull(),
                onPick = { ctx.pickAsset(UserAssetKind.IMAGE) { p -> writeParticle { JsonObject(it + ("sprites" to jsonArray(listOf(p)))) } } },
                onClear = { writeParticle { JsonObject(it - "sprites") } },
            )
            val surfaces = first?.get("surfaces").asStringList().toSet()
            ChipsRow(
                stringResource(R.string.fx_surfaces),
                listOf(Choice("main", stringResource(R.string.surface_main)), Choice("chat", stringResource(R.string.surface_chat)), Choice("contacts", stringResource(R.string.surface_contacts)), Choice("drawer", stringResource(R.string.page_drawer)), Choice("profile", stringResource(R.string.surface_profile))),
                surfaces,
                { s -> writeParticle { JsonObject(it + ("surfaces" to jsonArray((if (s in surfaces) surfaces - s else surfaces + s).toList()))) } },
            )
        }
    }
    ControlGroup(stringResource(R.string.studio_group_touch)) {
        val rt = stringResource(R.string.fx_ripple)
        ColorRow(rt, ctx.color("effects.touch.ripple"), { ctx.pickColor(rt, ctx.color("effects.touch.ripple") ?: Color.White) { ctx.set("effects.touch.ripple", json(hex(it))) } })
        SwitchRow(stringResource(R.string.fx_press_scale), ctx.value("effects.touch.press") != null, { on -> if (on) ctx.set("effects.touch.press", jsonObject("scale" to json(0.97), "duration" to json(120))) else ctx.set("effects.touch.press", null) })
        SwitchRow(stringResource(R.string.fx_burst), ctx.value("effects.touch.burst") != null, { on ->
            if (on) ctx.set("effects.touch.burst", jsonObject("count" to json(8), "surfaces" to jsonArray(listOf("chat")), "trigger" to json("tap"))) else ctx.set("effects.touch.burst", null)
        }, summary = stringResource(R.string.fx_burst_summary))
    }
    ControlGroup(stringResource(R.string.studio_group_transition)) {
        SegmentedRow(
            null,
            listOf("none", "fade", "slide", "zoom", "blurReveal").map { Choice(it, stringResource(TransitionLabels.getValue(it))) },
            ctx.string("effects.transition.enter") ?: "none",
            { ctx.set("effects.transition.enter", json(it)) },
        )
        SliderRow(stringResource(R.string.fx_duration), ctx.float("effects.transition.duration", 280f), 120f..600f, { ctx.set("effects.transition.duration", json(it.toInt()), "tr-dur") })
    }
}

private val TransitionLabels = mapOf(
    "none" to R.string.fx_none, "fade" to R.string.tr_fade, "slide" to R.string.tr_slide, "zoom" to R.string.tr_zoom, "blurReveal" to R.string.tr_blur,
)

// ---------------------------------------------------------------------------------------------
// Font

@Composable
fun FontPanel(ctx: PanelContext) = PanelColumn {
    ControlGroup(stringResource(R.string.studio_group_font)) {
        AssetRow(stringResource(R.string.font_default), ctx.string("tokens.font.default"), onPick = { ctx.pickAsset(UserAssetKind.FONT) { p -> ctx.set("tokens.font.default", json(p)) } }, onClear = { ctx.reset("tokens.font.default") }, overridden = ctx.overridden("tokens.font.default"))
        Divider(inset = 0.dp)
        AssetRow(stringResource(R.string.font_title), ctx.string("tokens.font.title"), onPick = { ctx.pickAsset(UserAssetKind.FONT) { p -> ctx.set("tokens.font.title", json(p)) } }, onClear = { ctx.reset("tokens.font.title") }, overridden = ctx.overridden("tokens.font.title"))
        Divider(inset = 0.dp)
        SliderRow(stringResource(R.string.font_scale), ctx.float("tokens.font.scale", 1f), 0.85f..1.3f, { ctx.set("tokens.font.scale", json(it), "font-scale") })
        val applyTo = ctx.value("tokens.font.applyTo").asStringList().ifEmpty { listOf("chat", "list", "title", "input") }.toSet()
        ChipsRow(
            stringResource(R.string.font_apply_to),
            listOf(Choice("chat", stringResource(R.string.font_scope_chat)), Choice("list", stringResource(R.string.font_scope_list)), Choice("title", stringResource(R.string.font_scope_title)), Choice("input", stringResource(R.string.font_scope_input))),
            applyTo,
            { s -> ctx.set("tokens.font.applyTo", jsonArray((if (s in applyTo) applyTo - s else applyTo + s).toList())) },
        )
    }
}
