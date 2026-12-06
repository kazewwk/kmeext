package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.InMemoryThemeRepository
import io.github.kazewwk.velum.theme.LoadedTheme
import io.github.kazewwk.velum.theme.ReservedIdPolicy
import io.github.kazewwk.velum.theme.ThemeExporter
import io.github.kazewwk.velum.theme.ThemeJson
import io.github.kazewwk.velum.theme.ThemeValidator
import io.github.kazewwk.velum.kmeer.ConversionStatus.*
import io.github.kazewwk.velum.kmeer.KmeerSlots.Kind.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.stream.Collectors
import kotlin.io.path.deleteRecursively
import kotlin.io.path.ExperimentalPathApi

class KmeerConverter(private val pngReader: KmeerPngReader) {
    constructor() : this(DesktopKmeerPngReader)

    fun convert(input: Path, output: Path, baseDir: Path? = null): ConversionReport =
        convert(KmeerTheme.read(input), output, baseDir)

    /** Identifies a distribution ZIP by its entries while preserving native Velum archives. */
    fun isThemeArchive(input: Path): Boolean = KmeerThemeArchive.recognizes(input)

    fun convertArchive(input: Path, output: Path, baseDir: Path? = null): Map<String, ConversionReport> =
        KmeerThemeArchive.open(input).use { archive ->
            if (archive.members.size == 1) {
                val member = archive.members.single()
                mapOf(member to convert(archive.read(member), output, baseDir))
            } else {
                checkFormat(!output.fileName.toString().endsWith(".vtheme")) {
                    "A ZIP with multiple Kmeer variants needs an output directory"
                }
                withOutput(output, allowPack = false) { root ->
                    val usedIds = mutableSetOf<String>()
                    archive.members.associateWith { member ->
                        val theme = archive.read(member)
                        val defaultId = themeId(theme)
                        val id = if (usedIds.add(defaultId)) defaultId
                            else "$defaultId.${KmeerAssets.hash(member.toByteArray()).take(12)}"
                        convert(theme, root.resolve(id), baseDir, id)
                    }
                }
            }
        }

    fun convert(theme: KmeerTheme, output: Path, baseDir: Path? = null): ConversionReport =
        convert(theme, output, baseDir, themeId(theme))

    private fun convert(theme: KmeerTheme, output: Path, baseDir: Path?, id: String): ConversionReport {
        val base = KmeerSlots.baseId(theme.info.hostModule)
        return withOutput(output) { stage ->
            val report = write(theme, stage, id, base)
            baseDir?.let { validateAgainstBase(stage, it, base) }
            report
        }
    }

    internal fun writeBase(
        theme: KmeerTheme, directory: Path, module: String, skipped: List<ConversionEntry>,
    ): ConversionReport = write(theme, directory, "kmeer.compat.$module", null, skipped)

    private fun write(
        theme: KmeerTheme, directory: Path, id: String, base: String?, skipped: List<ConversionEntry> = emptyList(),
    ): ConversionReport {
        val assets = KmeerAssets(directory, pngReader)
        val conversion = StyleConversion(theme, assets)
        val style = conversion.convert()
        val cover = theme.cover?.let(assets::cover)
        val manifest = buildJsonObject {
            put("format", 1)
            put("id", id)
            put("name", theme.info.name)
            put("version", "1.0.0")
            put("kind", if (base == null) "base" else "sub")
            if (base != null) put("extends", buildJsonObject { put("id", base); put("version", "*") })
            put("targets", JsonArray(listOf(JsonPrimitive("qq"))))
            theme.info.author?.let { put("author", buildJsonObject { put("name", it) }) }
            theme.info.description?.let { put("description", it) }
            cover?.let { put("cover", it) }
        }
        val suggestions = base?.let { mixSuggestions(theme.info, id, it) }?.takeIf { theme.info.hostOverrides.isNotEmpty() }
        val notices = buildList {
            if (base == "velum.base.glass") add("Unknown or unspecified Kmeer host module; using velum.base.glass")
            val accountRequired = skipped.filter { it.reasonCode == KmeerLibraryAccess.ACCOUNT_REQUIRED.reasonCode }
            if (accountRequired.isNotEmpty()) {
                add("已跳过 ${accountRequired.size} 项需要 Kmeer 账户授权的资源：${accountRequired.joinToString("、") { it.id }}")
            }
        }
        val report = conversion.report(id, notices, skipped)
        writeJson(directory.resolve("manifest.json"), manifest)
        writeJson(directory.resolve("theme.json"), style, conversion.comments)
        writeJson(directory.resolve("conversion-report.json"), report.toJson())
        suggestions?.let { writeJson(directory.resolve("mix-suggestions.json"), it) }
        return report
    }

    private fun mixSuggestions(info: KmeerThemeInfo, id: String, base: String): JsonObject = buildJsonObject {
        put("format", 1)
        put("name", info.name)
        put("base", base)
        info.hostModule?.let { put("hostModule", it) }
        put("subTheme", id)
        put("hostOverrides", JsonArray(info.hostOverrides.map { (surface, host) ->
            buildJsonObject {
                put("surface", surface)
                put("hostModule", host)
                put("theme", KmeerSlots.baseId(host))
                val paths = mutableListOf("surfaces.$surface", "layout.$surface", "decorations.$surface")
                paths += when (surface) {
                    "main" -> listOf("components.listItem", "components.tabBar", "components.popupMenu", "icons.tab.*", "icons.list.*", "icons.popup.*")
                    "chat" -> listOf("components.bubble", "components.chatTitle", "components.chatTips", "components.inputBar",
                        "components.inputField", "components.messageMenu", "components.morePanel", "icons.chatStatus.*",
                        "icons.input.*", "icons.panel.*", "icons.chatTips.*")
                    else -> listOf("components.drawerPanel", "icons.drawer.*")
                }
                put("include", JsonArray(paths.map(::JsonPrimitive)))
            }
        }))
    }

    private fun validateAgainstBase(theme: Path, path: Path, base: String) {
        checkFormat(Files.isDirectory(path)) { "--base-dir is not a directory: $path" }
        val candidates = if (Files.isRegularFile(path.resolve("manifest.json"))) listOf(path)
        else Files.list(path).use { children ->
            children.filter { Files.isRegularFile(it.resolve("manifest.json")) }.collect(Collectors.toList())
        }
        val opened = mutableListOf<LoadedTheme>()
        try {
            for (candidate in candidates) opened += LoadedTheme.load(candidate)
            val repository = InMemoryThemeRepository(opened)
            checkFormat(repository.find(base) != null) { "Compatible base $base is missing from $path" }
            val result = ThemeValidator(repository, ReservedIdPolicy.REJECT).validate(theme)
            checkFormat(result.isValid) { "Converted theme failed validation: ${result.errors.joinToString()}" }
        } finally {
            opened.forEach { it.source.close() }
        }
    }

    private fun themeId(theme: KmeerTheme): String {
        val material = listOf(theme.info.name, theme.info.author.orEmpty(), theme.info.hostModule.orEmpty())
            .joinToString("\u0000")
        return "kmeer.sub." + KmeerAssets.hash(material.toByteArray()).take(24)
    }
}

internal fun writeJson(path: Path, value: JsonObject, comments: List<String> = emptyList()) {
    val prefix = comments.flatMap { it.lineSequence().toList() }.joinToString("", transform = { "// $it\n" })
    val pretty = (prefix + ThemeJson.format(value)).toByteArray()
    val compact = if (pretty.size <= ThemeJson.MAX_JSON_BYTES) pretty else (prefix + ThemeJson.compact(value)).toByteArray()
    checkFormat(compact.size <= ThemeJson.MAX_JSON_BYTES) { "${path.fileName} exceeds the Velum 1 MiB JSON limit" }
    Files.write(path, compact)
}

@OptIn(ExperimentalPathApi::class)
internal fun <T> withOutput(output: Path, allowPack: Boolean = true, write: (Path) -> T): T {
    val target = output.toAbsolutePath().normalize()
    checkFormat(!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { "Output already exists: $target" }
    Files.createDirectories(target.parent)
    val temporary = Files.createTempDirectory(target.parent, ".kmeer-")
    try {
        val result = write(temporary)
        if (allowPack && target.fileName.toString().endsWith(".vtheme")) {
            val archive = Files.createTempFile(target.parent, ".kmeer-pack-", ".tmp")
            try {
                ThemeExporter.pack(temporary, archive)
                Files.move(archive, target)
            } finally {
                Files.deleteIfExists(archive)
            }
        } else {
            Files.move(temporary, target)
        }
        return result
    } finally {
        temporary.deleteRecursively()
    }
}

private class StyleConversion(private val theme: KmeerTheme, private val assets: KmeerAssets) {
    private val entries = linkedMapOf<Pair<String, String>, ConversionEntry>()
    private val design = linkedMapOf<String, JsonElement>()
    val comments = mutableListOf<String>()

    private fun detail(id: String, source: String, status: ConversionStatus, reason: String, path: String? = null) {
        val key = source to id
        if (id in (if (source == "setting") theme.settings else theme.resources)) {
            entries.putIfAbsent(key, ConversionEntry(id, source, status, reason, path))
        }
    }
    private fun setting(id: String, status: ConversionStatus, reason: String, path: String? = null) =
        detail(id, "setting", status, reason, path)

    private fun resource(id: String, status: ConversionStatus, reason: String, path: String? = null) =
        detail(id, "resource", status, reason, path)

    private fun raw(id: String): String? = theme.settings[id]

    private fun hasMedia(id: String): Boolean = id in theme.resources || id in theme.looseMedia

    fun report(id: String, notices: List<String>, skipped: List<ConversionEntry>): ConversionReport =
        ConversionReport(id, (entries.values + skipped).sortedWith(compareBy({ it.source }, { it.id })), notices)

    fun convert(): JsonObject {
        convertBackgrounds()
        convertEasterEgg()
        convertLayout()
        convertDrawerMenu()
        val particles = KmeerSlots.backgrounds.filterKeys { it != "other" }.mapNotNull { (prefix, surface) ->
            val sprite = media("${prefix}_float_img", "effects.particles") ?: return@mapNotNull null
            buildJsonObject {
                put("preset", "float")
                put("sensor", "gyro")
                put("surfaces", JsonArray(listOf(JsonPrimitive(surface))))
                put("sprites", JsonArray(listOf(sprite.json)))
            }
        }
        if (particles.isNotEmpty()) put("effects.particles", JsonArray(particles))

        val order = (KmeerSlots.rules.keys + theme.resources.keys + theme.settings.keys).distinct()
        for (id in order) {
            val rule = KmeerSlots.rule(id) ?: continue
            val path = rule.path
            when (rule.kind) {
                CUSTOM -> Unit
                OMIT -> {
                    resource(id, IGNORED, rule.reason, path.takeIf(String::isNotEmpty))
                    setting(id, IGNORED, rule.reason, path.takeIf(String::isNotEmpty))
                }
                DP -> raw(id)?.let { text ->
                    val range = when (id) {
                        "home_lr_margin" -> 0.0..24.0
                        "flan_home_list_h_fix" -> -48.0..48.0
                        else -> 0.0..320.0
                    }
                    val number = text.toDoubleOrNull()?.takeIf(Double::isFinite)
                    val bounded = number?.coerceIn(range)
                    scalar(id, path, bounded?.let(::JsonPrimitive),
                        if (number == bounded) "Converted to dp" else "Clamped to the safe Velum dp range")
                }
                COLOR -> raw(id)?.let {
                    scalar(id, path, KmeerValues.color(it)?.let(::JsonPrimitive), "Normalized ARGB color")
                }
                TEXT -> raw(id)?.let { scalar(id, path, JsonPrimitive(it), "Preserved text") }
                IMAGE, FILL, ICON -> direct(id, rule)
            }
        }
        val status = raw("other_bar_font_color")
        if (status != null) {
            scalar("other_bar_font_color", "surfaces.other.statusBar.icons", when (status.trim()) {
                "0" -> JsonPrimitive("light")
                "1" -> JsonPrimitive("dark")
                else -> null
            }, "Converted Kmeer system icon contrast")
        }
        for ((id, value) in theme.settings) {
            if (id.startsWith('#')) {
                val comment = if (value.isBlank()) id else "$id=$value"
                comments += comment
                setting(id, MAPPED, comment, "theme.json comments")
            } else {
                val rule = KmeerSlots.rule(id)
                val reason = when {
                    rule == null -> "No Velum slot for this Kmeer identifier"
                    KmeerThemeArchive.isMediaFilename(value) ->
                        "No matching embedded or uniquely named loose media was available"
                    else -> "No embedded asset or supported value for this setting"
                }
                setting(id, UNMAPPED, reason, rule?.path)
            }
        }
        for (id in theme.resources.keys) {
            resource(id, UNMAPPED, "No Velum asset slot for this Kmeer identifier", KmeerSlots.rule(id)?.path)
        }
        return JsonObject(design)
    }

    private fun direct(id: String, rule: KmeerSlots.Rule) {
        if (id !in theme.resources && id !in theme.settings) return
        val path = when {
            rule.kind == ICON -> "icons.${rule.path}"
            id == "home_card_bg" && hasMedia("chat_card_bg") -> "components.listItem.card.background"
            id == "chat_titlebar_bg" || id == "chat_title_bg" -> "apps.qq.${rule.path}"
            else -> rule.path
        }
        val parts = if (rule.kind == ICON) {
            val state = rule.path.removePrefix("input.send.")
            if (rule.path.startsWith("input.send.")) listOf("icons", "input.send", state) else listOf("icons", rule.path)
        } else path.split('.')

        val existing = get(parts)
        val combinedTitleBar = id == "chat_title_bg" && existing != null
        if (existing != null && !combinedTitleBar) {
            resource(id, IGNORED, "A higher-priority Kmeer slot already supplies this destination", path)
            setting(id, IGNORED, "A higher-priority Kmeer slot already supplies this destination", path)
            return
        }
        val image = media(id, path)
        if (image != null) {
            put(parts, image.json)
            if (image.plainImage && path.startsWith("components.bubble.") && path.endsWith(".image")) {
                put(path.substringBeforeLast('.') + ".insets", JsonArray(List(4) { JsonPrimitive(1) }))
            }
        } else if (rule.kind == FILL && raw(id) != null) {
            val color = raw(id)?.let(KmeerValues::color)?.let(::JsonPrimitive)
            if (color != null) {
                put(parts, if (combinedTitleBar) layers(color, existing) else color)
                setting(id, MAPPED, "Normalized ARGB background color", path)
            }
        }
    }

    private fun media(id: String, path: String, video: Boolean = false): KmeerAssets.Reference? {
        val loose = theme.looseMedia[id].takeUnless { id in theme.resources }
        val input = theme.resources[id] ?: loose?.let { KmeerResource(mapOf(KmeerDensity.QHD to it.bytes)) } ?: return null
        val converted = assets.write(input, video)
        if (loose != null) {
            if (converted == null) setting(id, UNMAPPED, "Unsupported loose media at this destination", path)
            else setting(id, MAPPED, "Imported loose ZIP media: ${loose.member}", path)
        } else if (converted == null) resource(id, UNMAPPED, "Unsupported media at this destination", path)
        else {
            val reason = when {
                id == "home_card_bg" && path == "components.listItem.card.background" ->
                    "Mapped home card to list cards to keep the separate chat card"
                converted.skippedDensities > 0 ->
                    "Wrote embedded media and skipped ${converted.skippedDensities} incompatible density variants"
                else -> "Wrote embedded media"
            }
            resource(id, MAPPED, reason, path)
            setting(id, IGNORED, "Embedded media takes precedence over the loose file reference", path)
        }
        return converted
    }

    private fun scalar(id: String, path: String, value: JsonElement?, reason: String) {
        if (value == null) setting(id, UNMAPPED, "Invalid or unsupported value", path)
        else if (get(path.split('.')) != null) setting(id, IGNORED, "A higher-priority Kmeer slot supplies this destination", path)
        else {
            put(path, value)
            setting(id, MAPPED, reason, path)
        }
    }

    private fun convertBackgrounds() {
        for ((prefix, surface) in KmeerSlots.backgrounds) {
            val path = "surfaces.$surface.background"
            val static = "${prefix}_main_bg_1"
            val animated = "${prefix}_anim_bg"
            val video = if (prefix == "other") null else media(animated, path, video = true)
            val image = media(static, if (video != null) "$path.poster" else path)
            when {
                video != null -> {
                    val mode = raw("$animated.mode")?.trim()?.toIntOrNull()
                    val volume = KmeerValues.volume(raw("${animated}_vol"))
                    put(path, buildJsonObject {
                        put("\$replace", true)
                        put("type", "video")
                        put("src", video.json)
                        image?.let { put("poster", it.json) }
                        put("loop", true)
                        KmeerValues.videoMode(mode).forEach { (key, value) -> put(key, value) }
                        put("volume", volume ?: 0)
                    })
                    if (mode != null && mode in 1..12) setting("$animated.mode", MAPPED, "Converted video scale and alignment", path)
                    else setting("$animated.mode", UNMAPPED, "Invalid video mode; used center crop", path)
                    if (volume != null) setting("${animated}_vol", MAPPED, "Converted video audio switch", "$path.volume")
                    else setting("${animated}_vol", UNMAPPED, "Invalid audio switch; used mute", "$path.volume")
                    setting("$static.mode", IGNORED, "Velum video posters use the video scaling", "$path.poster")
                }
                image != null -> put(path, staticImage(static, image.json, path))
            }
            if (video == null) {
                setting("$animated.mode", IGNORED, "No embedded video for this page", path)
                setting("${animated}_vol", IGNORED, "No embedded video for this page", path)
            }
        }
    }

    private fun staticImage(id: String, image: JsonElement, path: String): JsonObject = buildJsonObject {
        val mode = raw("$id.mode")?.trim()?.toIntOrNull()
        put("\$replace", true)
        put("type", "image")
        put("src", image)
        KmeerValues.staticMode(mode).forEach { (key, value) -> put(key, value) }
        if (mode != null) setting("$id.mode", MAPPED, "Converted static image mode", path)
        else setting("$id.mode", UNMAPPED, "Invalid static mode; used center crop", path)
    }

    private fun convertEasterEgg() {
        val id = "chat_main_bg_sp"
        val path = "surfaces.chat.special"
        val keywords = KmeerValues.keywords(raw("chat_sp_bg_key").orEmpty())
        if (keywords.isEmpty()) {
            val reason = "An explicit trigger keyword is required for the Velum Easter egg"
            resource(id, UNMAPPED, reason, path)
            if (id in theme.looseMedia) setting(id, UNMAPPED, reason, path)
            return
        }
        val image = media(id, path) ?: return
        val background = staticImage(id, image.json, path)
        put(path, JsonArray(keywords.take(128).chunked(8).map { group ->
            buildJsonObject {
                put("keywords", JsonArray(group.map(::JsonPrimitive)))
                put("match", "contains")
                put("scope", "input")
                put("caseSensitive", true)
                put("duration", 0)
                put("background", background)
            }
        }))
        setting("chat_sp_bg_key", MAPPED, if (keywords.size <= 128) "Converted case-sensitive, slash-separated input triggers"
            else "Converted the first 128 trigger keywords (Velum limit)", path)
    }

    private fun convertLayout() {
        for ((id, surface) in mapOf("home" to "main", "side" to "drawer")) {
            val mode = raw("${id}_layout_mode")?.trim()?.toIntOrNull()
            val explicit = raw("${id}_top_height")?.toDoubleOrNull()?.takeIf(Double::isFinite)?.coerceIn(0.0, 320.0)
            val defaultHeight = when {
                id == "home" && mode == 0 -> 119
                id == "home" && mode == 1 -> 110
                id == "side" && mode in listOf(0, 2) -> 80
                id == "side" && mode == 1 -> 110
                else -> null
            }
            val height = explicit ?: defaultHeight?.toDouble()
            val path = "layout.$surface.headerHeight"
            when {
                defaultHeight == null -> setting("${id}_layout_mode", UNMAPPED, "No safe layout approximation for this mode", path)
                explicit != null -> setting("${id}_layout_mode", IGNORED, "Explicit header height takes precedence over the mode", path)
                else -> {
                    put(path, JsonPrimitive(height!!))
                    setting("${id}_layout_mode", MAPPED, "Approximated the layout with visual header spacing", path)
                }
            }
            val decoration = "decorations.$surface"
            media("${id}_top_bg_card", decoration)?.let { art ->
                put(decoration, JsonArray(listOf(buildJsonObject {
                    put("src", art.json)
                    put("anchor", "top")
                    put("layer", "back")
                    height?.let { put("height", it) }
                    put("fadeOnScroll", id == "home")
                })))
            }
        }
        val tab = "home_tab_ico_open"
        if (hasMedia(tab)) {
            val path = "components.tabBar.style"
            put(path, JsonPrimitive("floating"))
            val explanation = "Enabled floating tab bar; its expand glyph has no Velum icon slot"
            resource(tab, MAPPED, explanation, path)
            if (tab in theme.looseMedia) setting(tab, MAPPED, explanation, path)
        }
    }

    private fun convertDrawerMenu() {
        val path = "components.drawerPanel.menuBackgrounds"
        for (i in 0..2) {
            val colorId = "side_menu_bg_$i"
            val target = "$path.$i"
            val color = raw(colorId)?.let(KmeerValues::color)?.let(::JsonPrimitive)
            val artId = listOf(colorId, "side_center_bg_menu", "side_bottom_bg_up")[i]
            val image = media(artId, target)?.json ?: if (artId != colorId) media(colorId, target)?.json else null
            if (color != null) setting(colorId, MAPPED, "Normalized drawer group color", target)
            val background = if (color != null && image != null) layers(color, image) else image ?: color
            if (background != null) put(target, background)
        }
    }

    private fun layers(bottom: JsonElement, top: JsonElement): JsonObject = buildJsonObject {
        put("type", "layers")
        put("layers", JsonArray(listOf(bottom, top)))
    }

    private fun get(parts: List<String>): JsonElement? {
        var current: JsonElement? = design[parts.first()]
        for (part in parts.drop(1)) {
            current = when (val parent = current) {
                is JsonObject -> parent[part]
                is JsonArray -> parent.getOrNull(part.toInt())
                else -> null
            }
        }
        return current?.takeUnless { it == JsonNull }
    }

    private fun put(path: String, value: JsonElement) = put(path.split('.'), value)

    private fun put(parts: List<String>, value: JsonElement) {
        fun assign(current: JsonElement?, index: Int): JsonElement {
            if (index == parts.size) return value
            val key = parts[index]
            val position = key.toIntOrNull()
            if (position != null) {
                val array = (current as? JsonArray)?.toMutableList() ?: mutableListOf()
                while (array.size <= position) array.add(JsonNull)
                array[position] = assign(array[position], index + 1)
                return JsonArray(array)
            }
            val obj = (current as? JsonObject)?.toMutableMap() ?: linkedMapOf()
            obj[key] = assign(obj[key], index + 1)
            return JsonObject(obj)
        }
        val root = parts.first()
        design[root] = assign(design[root], 1)
    }
}
