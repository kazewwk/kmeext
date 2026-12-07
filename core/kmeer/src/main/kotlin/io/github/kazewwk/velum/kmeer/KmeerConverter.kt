package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.InMemoryThemeRepository
import io.github.kazewwk.velum.theme.LoadedTheme
import io.github.kazewwk.velum.theme.ReservedIdPolicy
import io.github.kazewwk.velum.theme.ThemeExporter
import io.github.kazewwk.velum.theme.ThemeJson
import io.github.kazewwk.velum.theme.ThemeResolver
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

    companion object {
        fun compatibilityBase(host: String): String? =
            KmeerSlots.module(host)?.let { "kmeer.compat.$it" }
    }

    fun convert(input: Path, output: Path, baseDir: Path? = null): ConversionReport =
        convert(atStage(KmeerImportStage.CMO) { KmeerTheme.read(input) }, output, baseDir)

    /** Identifies a distribution ZIP by its entries while preserving native Velum archives. */
    fun isThemeArchive(input: Path): Boolean = try {
        KmeerThemeArchive.openOrNull(input)?.use { true } ?: false
    } catch (_: KmeerFormatException) {
        false
    }

    /** Manager entry point. A native Velum archive is left to the native installer. */
    fun convertImport(input: Path, output: Path): Map<String, ConversionReport>? {
        val header = atStage(KmeerImportStage.RECOGNITION) {
            Files.newInputStream(input).buffered().use { stream ->
                val bytes = ByteArray(8)
                var size = 0
                while (size < bytes.size) {
                    val count = stream.read(bytes, size, bytes.size - size)
                    if (count < 0) break
                    size += count
                }
                bytes.copyOf(size)
            }
        }
        if (PngStructure.matches(header)) return mapOf(input.fileName.toString() to convert(input, output))
        if (header.size < 4 || header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) {
            throw KmeerFormatException("Expected ZIP or CMO PNG", stage = KmeerImportStage.RECOGNITION)
        }
        return KmeerThemeArchive.openOrNull(input)?.use { convertArchive(it, output, null) }
    }

    fun convertArchive(input: Path, output: Path, baseDir: Path? = null): Map<String, ConversionReport> =
        KmeerThemeArchive.open(input).use { convertArchive(it, output, baseDir) }

    private fun convertArchive(
        archive: KmeerThemeArchive, output: Path, baseDir: Path?,
    ): Map<String, ConversionReport> {
        fun convertMember(member: String, theme: KmeerTheme, target: Path, id: String): ConversionReport =
            atStage(KmeerImportStage.MEDIA, archive.entryOrdinal(member), member) {
                convert(theme, target, baseDir, id, distributionZip = true)
            }

        if (archive.members.size == 1) {
            val member = archive.members.single()
            val theme = archive.read(member)
            return mapOf(member to convertMember(member, theme, output, themeId(theme)))
        }
        checkFormat(!output.fileName.toString().endsWith(".vtheme")) {
            "A ZIP with multiple Kmeer variants needs an output directory"
        }
        return withOutput(output, allowPack = false) { root ->
            val usedIds = mutableSetOf<String>()
            archive.members.associateWith { member ->
                val theme = archive.read(member)
                val defaultId = themeId(theme)
                val id = if (usedIds.add(defaultId)) defaultId
                    else "$defaultId.${KmeerAssets.hash(member.toByteArray()).take(12)}"
                convertMember(member, theme, root.resolve(id), id)
            }
        }
    }

    fun convert(theme: KmeerTheme, output: Path, baseDir: Path? = null): ConversionReport =
        atStage(KmeerImportStage.MEDIA) { convert(theme, output, baseDir, themeId(theme)) }

    private fun convert(
        theme: KmeerTheme, output: Path, baseDir: Path?, id: String, distributionZip: Boolean = false,
    ): ConversionReport {
        val base = KmeerSlots.baseId(theme.info.hostModule)
        return withOutput(output) { stage ->
            val report = write(theme, stage, id, base, distributionZip = distributionZip)
            baseDir?.let { validateAgainstBase(stage, it, base) }
            report
        }
    }

    internal fun writeBase(
        theme: KmeerTheme, directory: Path, module: String, source: KmeerLibrarySource,
        originals: Map<String, KmeerResource>, skipped: List<ConversionEntry>,
    ): ConversionReport = write(theme, directory, "kmeer.compat.$module", null, source, originals, skipped)

    private fun write(
        theme: KmeerTheme, directory: Path, id: String, base: String?, source: KmeerLibrarySource? = null,
        originals: Map<String, KmeerResource> = emptyMap(), skipped: List<ConversionEntry> = emptyList(),
        distributionZip: Boolean = false,
    ): ConversionReport {
        val assets = KmeerAssets(directory, pngReader)
        if (source != null) {
            writeJson(directory.resolve("kmeer-resources.json"), assets.preserve(originals, theme.resources))
        }
        val conversion = StyleConversion(theme, assets, defaultLibrary = source != null)
        val qq = conversion.convert()
        val style = buildJsonObject {
            put("apps", buildJsonObject {
                put("qq", qq)
                put("wechat", wechatStyle(qq))
            })
        }
        val cover = theme.cover?.let(assets::cover)
        val manifest = buildJsonObject {
            put("format", 1)
            put("id", id)
            put("name", theme.info.name)
            put("version", source?.version ?: "1.0.0")
            put("kind", if (base == null) "base" else "sub")
            if (base != null) put("extends", buildJsonObject { put("id", base); put("version", "*") })
            put("targets", JsonArray(listOf(JsonPrimitive("qq"), JsonPrimitive("wechat"))))
            theme.info.author?.let { put("author", buildJsonObject { put("name", it) }) }
            if (source != null) {
                put("license", "Kmeer 作者许可，见 NOTICE.md")
                val qqVersion = source.qq?.let { " / QQ $it" }.orEmpty()
                put("description", "Kmeer 适配 ${source.version}$qqVersion 默认资源库。assets/lolita SHA-256 ${source.fingerprint}")
            } else theme.info.description?.let { put("description", it) }
            cover?.let { put("cover", it) }
        }
        val notices = buildList {
            if (base != null && KmeerSlots.module(theme.info.hostModule) == null) {
                add("未知 Kmeer 宿主模块 ${theme.info.hostModule}，使用 kmeer.compat.usagi。")
            }
            for ((section, host) in theme.info.hostOverrides) {
                if (KmeerSlots.module(host) == null) add("未知 Kmeer 分区宿主 $section=$host，该分区使用全局宿主。")
            }
            val accountRows = skipped.count { it.reasonCode == KmeerLibraryAccess.ACCOUNT_LINKED.reasonCode }
            if (accountRows > 0) add("已跳过 $accountRows 条账户关联行。")
        }
        val report = conversion.report(id, notices, skipped, originals, base != null && !distributionZip)
        writeJson(directory.resolve("manifest.json"), manifest)
        writeJson(directory.resolve("theme.json"), style, conversion.comments)
        writeJson(directory.resolve("conversion-report.json"), report.toJson())
        if (base != null) {
            val parents = theme.info.hostOverrides.filterValues { KmeerSlots.module(it) != null }
                .mapValues { JsonPrimitive(KmeerSlots.baseId(it.value)) }.filterValues { it.content != base }
            if (parents.isNotEmpty()) writeJson(directory.resolve(ThemeResolver.SECTION_PARENTS), JsonObject(parents))
        }
        return report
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

private fun wechatStyle(qq: JsonObject): JsonObject = buildJsonObject {
    val surfaces = (qq["surfaces"] as? JsonObject).orEmpty()
    val backgrounds = surfaces.filterKeys { it == "main" || it == "chat" }.mapNotNull { (name, style) ->
        (style as? JsonObject)?.get("background")?.let { name to JsonObject(mapOf("background" to it)) }
    }.toMap()
    if (backgrounds.isNotEmpty()) put("surfaces", JsonObject(backgrounds))

    val components = (qq["components"] as? JsonObject).orEmpty()
    val common = components.filterKeys { it in setOf("bubble", "avatar", "chatTitle") }.toMutableMap()
    val listText = (components["listItem"] as? JsonObject).orEmpty().filterKeys {
        it in setOf("titleColor", "timeColor", "contentColor", "extraColor")
    }
    if (listText.isNotEmpty()) common["listItem"] = JsonObject(listText)
    if (common.isNotEmpty()) put("components", JsonObject(common))
    qq["tokens"]?.let { put("tokens", it) }

    val particles = ((qq["effects"] as? JsonObject)?.get("particles") as? JsonArray).orEmpty().filter { effect ->
        ((effect as JsonObject)["surfaces"] as JsonArray).any { it == JsonPrimitive("main") || it == JsonPrimitive("chat") }
    }
    if (particles.isNotEmpty()) put("effects", buildJsonObject { put("particles", JsonArray(particles)) })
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

private class StyleConversion(
    private val theme: KmeerTheme, private val assets: KmeerAssets, private val defaultLibrary: Boolean,
) {
    private val entries = linkedMapOf<Pair<String, String>, ConversionEntry>()
    private val design = linkedMapOf<String, JsonElement>()
    val comments = mutableListOf<String>()
    private var missingLooseMedia = false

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

    fun report(
        id: String, notices: List<String>, skipped: List<ConversionEntry>,
        originals: Map<String, KmeerResource>, singleFile: Boolean,
    ): ConversionReport {
        val items = entries.values.map { entry ->
            if (entry.source == "resource" && entry.id in originals && entry.status != MAPPED) {
                entry.copy(reason = "${entry.reason}; original retained in kmeer-resources.json",
                    reasonCode = "kmeer_preserved")
            } else entry
        }
        val recorded = entries.keys.filter { it.first == "resource" }.mapTo(hashSetOf()) { it.second }
        val segments = originals.keys.filter { it !in recorded }.map {
            ConversionEntry(it, "resource", IGNORED, "Original video segment retained in kmeer-resources.json",
                reasonCode = "kmeer_preserved")
        }
        val needsZip = singleFile && missingLooseMedia
        return ConversionReport(id, (items + segments + skipped).sortedWith(compareBy({ it.source }, { it.id })),
            notices + if (needsZip) listOf("请导入主题发行 ZIP 以获得完整素材") else emptyList(),
            needsZip, theme.info.hostModule, theme.info.hostOverrides)
    }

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

        val order = (listOf("home_item_bg_untop") + KmeerSlots.rules.keys + theme.resources.keys + theme.settings.keys).distinct()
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
                COLOR -> if (id != "nick_text_color") raw(id)?.let {
                    scalar(id, path, KmeerValues.color(it)?.let(::JsonPrimitive), "Normalized ARGB color")
                } else Unit
                TEXT -> raw(id)?.let { scalar(id, path, JsonPrimitive(it), "Preserved text") }
                IMAGE, FILL, ICON -> direct(id, rule)
            }
        }
        completeCommonStyles()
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
                    rule == null -> KmeerSlots.unmappedResource(id)
                    KmeerThemeArchive.isMediaFilename(value) -> {
                        if (("setting" to id) !in entries) {
                            missingLooseMedia = true
                        }
                        "No matching embedded or uniquely named loose media for ${value.trim()}; inherits the base slot if available"
                    }
                    else -> "No embedded asset or supported value for this setting"
                }
                setting(id, UNMAPPED, reason, rule?.path)
            }
        }
        for (id in theme.resources.keys) {
            resource(id, UNMAPPED, KmeerSlots.unmappedResource(id), KmeerSlots.rule(id)?.path)
        }
        return JsonObject(design)
    }

    private fun completeCommonStyles() {
        val id = "nick_text_color"
        val path = "components.chatTitle.nickname"
        val explicit = raw(id)?.let(KmeerValues::color)
        val titleColor = raw("chat_title_bg")?.let(KmeerValues::color)
            ?: raw("chat_titlebar_bg")?.let(KmeerValues::color)
        val artColor = listOf("chat_title_bg", "chat_titlebar_bg", "chat_title0_bg").firstNotNullOfOrNull { key ->
            val bytes = theme.resources[key]?.preferred(KmeerDensity.QHD) ?: theme.looseMedia[key]?.bytes
            bytes?.let(assets::titleBackgroundColor)
        }
        val readable = (artColor ?: titleColor)?.let(KmeerValues::contrastingText)
            ?: "#FF202124".takeIf { defaultLibrary }
        when {
            explicit != null -> scalar(id, path, JsonPrimitive(explicit), "Normalized ARGB color")
            readable != null -> {
                put(path, JsonPrimitive(readable))
                if (get(listOf("components", "chatTitle", "textColor")) == null) {
                    put("components.chatTitle.textColor", JsonPrimitive(readable))
                }
                setting(id, MAPPED, "Unset nickname color; chose WCAG contrast against the title background", path)
            }
            else -> setting(id, IGNORED, "Unset nickname color; inherited the compatibility base default", path)
        }

        (get(listOf("icons", "titleBar.avatarFrame")) ?: get(listOf("icons", "drawer.avatarFrame")))
            ?.let { put("components.avatar.frame", it) }
        val accent = raw("home_item_tipsbg_sl")?.let(KmeerValues::color)
        val text = raw("home_item_title_textcolor")?.let(KmeerValues::color)
        accent?.let { put("tokens.color.accent", JsonPrimitive(it)) }
        text?.let { put("tokens.color.textPrimary", JsonPrimitive(it)) }
    }

    private fun direct(id: String, rule: KmeerSlots.Rule) {
        if (id !in theme.resources && id !in theme.settings) return
        val path = when {
            rule.kind == ICON -> "icons.${rule.path}"
            id == "home_card_bg" -> "components.listItem.card.background"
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
            if (image.plainImage && path.startsWith("components.bubble.") &&
                (path.endsWith(".image") || path.endsWith(".pressedImage"))) {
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
        val converted = atStage(KmeerImportStage.MEDIA, loose?.ordinal, loose?.member) { assets.write(input, video) }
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
            val artId = when {
                id == "home" && !hasMedia("home_top_bg_card") -> "home_top_card_bg"
                else -> "${id}_top_bg_card"
            }
            val designs = listOf(artId to "back", "${id}_head_fg" to "front").mapNotNull { (resourceId, layer) ->
                val art = media(resourceId, decoration) ?: return@mapNotNull null
                buildJsonObject {
                    put("src", art.json)
                    put("anchor", "top")
                    put("layer", layer)
                    height?.let { put("height", it) }
                    put("fadeOnScroll", id == "home")
                }
            }
            if (designs.isNotEmpty()) put(decoration, JsonArray(designs))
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
            val artIds = listOf(listOf(colorId), listOf("side_center_bg_menu", colorId),
                listOf("side_bottom_bg_up", colorId))[i] + listOf("side_card_bg_${i + 1}", "side_bar_card_${i + 1}")
            val image = artIds.firstNotNullOfOrNull { media(it, target) }?.json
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
