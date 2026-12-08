// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ReservedIdPolicy
import io.github.kazewwk.kmeext.theme.ThemeExporter
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.ThemeRepository
import io.github.kazewwk.kmeext.theme.ThemeValidator
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.kmeer.ConversionStatus.*
import io.github.kazewwk.kmeext.kmeer.KmeerSlots.Kind.*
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

class KmeerConverter(
    private val pngReader: KmeerPngReader,
    private val budget: KmeerReadBudget = KmeerReadBudget(),
) {
    constructor() : this(DesktopKmeerPngReader)

    companion object {
        // The origin version stays the adaptation version; this orders revisions of the conversion.
        const val CONVERSION_REVISION = 7L
        private const val LIBRARY_CONVERSION_REVISION = 9L

        fun compatibilityBase(host: String): String? =
            KmeerSlots.module(host)?.let { "kmeer.compat.$it" }
    }

    fun convert(input: Path, output: Path, baseDir: Path? = null): ConversionReport =
        withKmeerStaging { staging ->
            convert(atStage(KmeerImportStage.CMO) { KmeerTheme.read(input, staging) }, output, baseDir)
        }

    /** Identifies a distribution ZIP by its entries while preserving native Kmeext archives. */
    fun isThemeArchive(input: Path): Boolean = try {
        KmeerThemeArchive.openOrNull(input)?.use { true } ?: false
    } catch (_: KmeerFormatException) {
        false
    }

    /** Manager entry point. A native Kmeext archive is left to the native installer. */
    fun convertImport(input: Path, output: Path, bases: ThemeRepository? = null): Map<String, ConversionReport>? {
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
        if (PngStructure.matches(header)) return withKmeerStaging { staging ->
            mapOf(input.fileName.toString() to convert(
                atStage(KmeerImportStage.CMO) { KmeerTheme.read(input, staging, budget) }, output, null, baseRepository = bases,
            ))
        }
        if (header.size < 4 || header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) {
            throw KmeerFormatException("Expected ZIP or CMO PNG", stage = KmeerImportStage.RECOGNITION)
        }
        return KmeerThemeArchive.openOrNull(input, budget)?.use { convertArchive(it, output, null, bases) }
    }

    fun convertArchive(input: Path, output: Path, baseDir: Path? = null): Map<String, ConversionReport> =
        KmeerThemeArchive.open(input, budget).use { convertArchive(it, output, baseDir) }

    private fun convertArchive(
        archive: KmeerThemeArchive, output: Path, baseDir: Path?, baseRepository: ThemeRepository? = null,
    ): Map<String, ConversionReport> {
        fun convertMember(member: String, theme: KmeerTheme, target: Path, id: String): ConversionReport =
            atStage(KmeerImportStage.MEDIA, archive.entryOrdinal(member), member) {
                convert(theme, target, baseDir, id, distributionZip = true, baseRepository = baseRepository)
            }

        if (archive.members.size == 1) {
            val member = archive.members.single()
            val theme = archive.read(member)
            return mapOf(member to convertMember(member, theme, output, kmeerThemeId(theme.info)))
        }
        checkFormat(!output.fileName.toString().endsWith(".kxtheme")) {
            "A ZIP with multiple Kmeer variants needs an output directory"
        }
        return withOutput(output, allowPack = false) { root ->
            val usedIds = mutableSetOf<String>()
            archive.members.associateWith { member ->
                val theme = archive.read(member)
                val defaultId = kmeerThemeId(theme.info)
                val id = if (usedIds.add(defaultId)) defaultId
                    else "$defaultId.${KmeerAssets.hash(member.toByteArray()).take(12)}"
                convertMember(member, theme, root.resolve(id), id)
            }
        }
    }

    fun convert(theme: KmeerTheme, output: Path, baseDir: Path? = null): ConversionReport =
        atStage(KmeerImportStage.MEDIA) { convert(theme, output, baseDir, kmeerThemeId(theme.info)) }

    private fun convert(
        theme: KmeerTheme, output: Path, baseDir: Path?, id: String = kmeerThemeId(theme.info), distributionZip: Boolean = false,
        baseRepository: ThemeRepository? = null,
    ): ConversionReport {
        val base = KmeerSlots.baseId(theme.info.hostModule)
        return withOutput(output) { stage ->
            if (baseDir == null) write(theme, stage, id, base, distributionZip = distributionZip, bases = baseRepository)
            else withBases(baseDir) { repository ->
                checkFormat(repository.find(base) != null) { "Compatible base $base is missing from $baseDir" }
                val report = write(theme, stage, id, base, distributionZip = distributionZip, bases = repository)
                val result = ThemeValidator(repository, ReservedIdPolicy.REJECT).validate(stage)
                checkFormat(result.isValid) { "Converted theme failed validation: ${result.errors.joinToString()}" }
                report
            }
        }
    }

    internal fun writeBase(
        theme: KmeerTheme, directory: Path, module: String, source: KmeerLibrarySource,
        originals: Map<String, KmeerResource>, skipped: List<ConversionEntry>,
    ): ConversionReport = write(theme, directory, "kmeer.compat.$module", null, source, originals, skipped)

    private fun write(
        theme: KmeerTheme, directory: Path, id: String, base: String?, source: KmeerLibrarySource? = null,
        originals: Map<String, KmeerResource> = emptyMap(), skipped: List<ConversionEntry> = emptyList(),
        distributionZip: Boolean = false, bases: ThemeRepository? = null,
    ): ConversionReport {
        budget.checkpoint()
        theme.cover?.let(budget::checkImage)
        theme.resources.values.forEach { resource -> resource.variants.values.forEach(budget::checkImage) }
        theme.looseMedia.values.forEach { budget.checkImage(it.bytes) }
        val assets = KmeerAssets(directory, pngReader)
        if (source != null) {
            writeJson(directory.resolve("kmeer-resources.json"), assets.preserve(originals, theme.resources))
        }
        val conversion = StyleConversion(theme, assets, defaultLibrary = source != null)
        val authored = conversion.convert()
        val qq = if (source == null) withKmeerTabColors(authored, conversion.tabAccent()) else authored
        val homeModule = KmeerDisplayDefaults.forHost(theme.info.hostOverrides["main"] ?: theme.info.hostModule)
        val homeMode = theme.settings["home_main_bg_1.mode"]?.trim()?.toIntOrNull() ?: homeModule.defaultHomeMode
        val wechat = wechatStyle(qq, homeMode)
        val hue = conversion.darkHue()
        val wallpaperColors = conversion.darkWallpaperColors()
        fun modes(light: JsonObject) = JsonObject(light + ("dark" to kmeerDarkStyle(light, conversion.darkMasks, hue, wallpaperColors)))
        val style = buildJsonObject {
            put("apps", buildJsonObject {
                put("qq", modes(qq))
                put("wechat", modes(wechat))
            })
        }
        val cover = theme.cover?.let(assets::cover)
        if (source == null) assets.preserveSource(theme, cover)
        val manifest = buildJsonObject {
            put("format", 1)
            put("id", id)
            put("name", theme.info.name)
            put("version", source?.version ?: "1.0.0")
            put("versionCode", if (source == null) CONVERSION_REVISION else LIBRARY_CONVERSION_REVISION)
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
            addAll(theme.notices)
            if (base != null && KmeerSlots.module(theme.info.hostModule) == null) {
                add("未知 Kmeer 宿主模块 ${theme.info.hostModule}，使用 kmeer.compat.usagi。")
            }
            for ((section, host) in theme.info.hostOverrides) {
                if (KmeerSlots.module(host) == null) add("未知 Kmeer 分区宿主 $section=$host，该分区使用全局宿主。")
            }
            val accountRows = skipped.count { it.reasonCode == KmeerLibraryAccess.ACCOUNT_LINKED.reasonCode }
            if (accountRows > 0) add("已跳过 $accountRows 条账户关联行。")
        }
        val report = conversion.report(id, notices, skipped, originals, base != null && !distributionZip,
            bases?.let { KmeerBaseCoverage(it, theme.info) })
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

    private fun <T> withBases(path: Path, action: (ThemeRepository) -> T): T {
        checkFormat(Files.isDirectory(path)) { "--base-dir is not a directory: $path" }
        val candidates = if (Files.isRegularFile(path.resolve("manifest.json"))) listOf(path)
        else Files.list(path).use { children ->
            children.filter { Files.isRegularFile(it.resolve("manifest.json")) }.collect(Collectors.toList())
        }
        val opened = mutableListOf<LoadedTheme>()
        try {
            for (candidate in candidates) opened += LoadedTheme.load(candidate)
            return action(InMemoryThemeRepository(opened))
        } finally {
            opened.forEach { it.source.close() }
        }
    }

}

internal fun kmeerThemeId(info: KmeerThemeInfo): String {
    val material = listOf(info.name, info.author.orEmpty(), info.hostModule.orEmpty()).joinToString("\u0000")
    return "kmeer.sub." + KmeerAssets.hash(material.toByteArray()).take(24)
}

private fun withKmeerTabColors(style: JsonObject, accent: ThemeColor?): JsonObject {
    if (accent == null) return style
    val components = (style["components"] as? JsonObject).orEmpty()
    val tab = (components["tabBar"] as? JsonObject).orEmpty()
    val selected = JsonObject(mapOf("selected" to JsonPrimitive(accent.toHex())))
    val colors = mapOf("labelColor" to selected, "iconTint" to selected)
    return JsonObject(style + ("components" to JsonObject(components + ("tabBar" to JsonObject(colors + tab)))))
}

private fun wechatStyle(qq: JsonObject, homeMode: Int): JsonObject = buildJsonObject {
    val surfaces = (qq["surfaces"] as? JsonObject).orEmpty()
    val backgrounds = surfaces.filterKeys { it == "main" || it == "chat" }.mapNotNull { (name, style) ->
        val common = (style as? JsonObject).orEmpty().filterKeys {
            it in setOf("background", "transparent", "backgroundVisible", "special", "specialEnabled", "specialImagePatch",
                "specialTrigger", "specialReverse")
        }
        if (common.isEmpty()) null else {
            val original = common.toMutableMap()
            if (name == "main") {
                val background = common["background"] as? JsonObject
                val layers = background?.get("layers") as? JsonArray
                if (layers != null) original["background"] = JsonObject(background + ("layers" to JsonArray(
                    layers.mapNotNull { element ->
                        val layer = element as? JsonObject ?: return@mapNotNull element
                        when ((layer["z"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0) {
                            -1 -> null
                            0 -> JsonObject(layer - setOf("follow", "enter", "enterDuration") + KmeerValues.staticMode(homeMode))
                            20 -> JsonObject(layer - setOf("follow", "enter", "enterDuration", "anchor", "shortImageAnchor") +
                                ("scale" to JsonPrimitive("stretch")))
                            else -> layer
                        }
                    } + listOfNotNull(((qq["decorations"] as? JsonObject)?.get("main") as? JsonArray).orEmpty()
                        .filterIsInstance<JsonObject>().firstOrNull { it["kmeerHomeCard"] == JsonPrimitive("foreground") }
                        ?.get("src")?.let { src -> buildJsonObject {
                            put("type", "image")
                            put("src", src)
                            put("scale", "stretch")
                            put("foreground", true)
                            put("z", 21)
                            put("visible", true)
                        } })
                )))
            }
            name to JsonObject(original)
        }
    }.toMap()
    if (backgrounds.isNotEmpty()) put("surfaces", JsonObject(backgrounds))

    val components = (qq["components"] as? JsonObject).orEmpty()
    val common = components.filterKeys { it in setOf("bubble", "avatar", "chatTitle", "titleBar") }.toMutableMap()
    val qqList = (components["listItem"] as? JsonObject).orEmpty()
    val listText = qqList.filterKeys {
        it in setOf("card", "background", "titleColor", "timeColor", "contentColor", "extraColor", "tag")
    }.toMutableMap()
    if ((listText["card"] as? JsonObject)?.get("background") == null) {
        val pageCard = (((qq["decorations"] as? JsonObject)?.get("main") as? JsonArray).orEmpty())
            .filterIsInstance<JsonObject>().firstOrNull { it["kmeerHomeCard"] == JsonPrimitive("page") }?.get("src")
        val mainLayout = ((qq["layout"] as? JsonObject)?.get("main") as? JsonObject).orEmpty()
        val module = (mainLayout["kmeerModule"] as? JsonPrimitive)?.content
        // Preserve the row artwork projected to WeChat by the previous QQ slot aliases.
        val pinned = qqList["pinnedBackground"]
        val sharedCard = pinned.takeIf { module in setOf("hana", "scarlet", "amai") } ?: qqList["messageBoxBackground"]
        (sharedCard ?: pageCard ?: pinned)?.let { listText["card"] = JsonObject(mapOf("background" to it)) }
    }
    if (listText.isNotEmpty()) common["listItem"] = JsonObject(listText)
    val tabColors = (components["tabBar"] as? JsonObject).orEmpty().filterKeys { it in setOf("labelColor", "iconTint") }
    if (tabColors.isNotEmpty()) common["tabBar"] = JsonObject(tabColors)
    if (common.isNotEmpty()) put("components", JsonObject(common))
    qq["tokens"]?.let { put("tokens", it) }

    val chatDecorations = (qq["decorations"] as? JsonObject)?.get("chat")
    if (chatDecorations != null) put("decorations", JsonObject(mapOf("chat" to chatDecorations)))
    val touch = (qq["effects"] as? JsonObject)?.get("touch")
    if (touch != null) put("effects", buildJsonObject { put("touch", touch) })
    val layout = (qq["layout"] as? JsonObject).orEmpty().filterKeys { it in setOf("main", "chat") }
        .mapValues { (_, page) ->
            JsonObject((page as JsonObject).filterKeys {
                it in setOf("listTopFade", "listBottomFade", "fadeUnit", "avatarVisible",
                    "selfAvatarVisible", "peerAvatarVisible")
            })
        }.filterValues { it.isNotEmpty() }
    if (layout.isNotEmpty()) put("layout", JsonObject(layout))
}

internal fun writeJson(path: Path, value: JsonObject, comments: List<String> = emptyList()) {
    val prefix = comments.flatMap { it.lineSequence().toList() }.joinToString("", transform = { "// $it\n" })
    val pretty = (prefix + ThemeJson.format(value)).toByteArray()
    val compact = if (pretty.size <= ThemeJson.MAX_JSON_BYTES) pretty else (prefix + ThemeJson.compact(value)).toByteArray()
    checkFormat(compact.size <= ThemeJson.MAX_JSON_BYTES) { "${path.fileName} exceeds the Kmeext 1 MiB JSON limit" }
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
        if (allowPack && target.fileName.toString().endsWith(".kxtheme")) {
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
    val darkMasks = mutableMapOf<String, Double>()
    private val imageSamples = mutableMapOf<String, KmeerImageSample?>()
    private var missingLooseMedia = false
    private val forceQhd = raw("auto_9_patch")?.trim()?.let { it.isNotEmpty() && it != "0" } == true
    private fun defaults(surface: String) = KmeerDisplayDefaults.forHost(
        theme.info.hostOverrides[surface] ?: theme.info.hostModule,
    )

    private fun detail(
        id: String, source: String, status: ConversionStatus, reason: String, path: String?, code: String?,
    ) {
        val key = source to id
        if (id in (if (source == "setting") theme.settings else theme.resources)) {
            val category = code ?: "kmeer_new_host_slot".takeIf { status == MAPPED && id in KmeerSlots.newSlotIds }
            entries.putIfAbsent(key, ConversionEntry(id, source, status, reason, path, category))
        }
    }

    private fun setting(id: String, status: ConversionStatus, reason: String, path: String? = null, code: String? = null) =
        detail(id, "setting", status, reason, path, code)

    private fun resource(id: String, status: ConversionStatus, reason: String, path: String? = null, code: String? = null) =
        detail(id, "resource", status, reason, path, code)

    private fun covered(id: String, path: String) {
        val reason = "同一槽位已有更高优先级的 Kmeer 素材或设置"
        resource(id, IGNORED, reason, path, "slot_priority")
        setting(id, IGNORED, reason, path, "slot_priority")
    }

    private fun missing(id: String, path: String?, value: String? = raw(id)) {
        val file = value?.trim()?.takeIf(KmeerThemeArchive::isMediaFilename)
        if (file != null) missingLooseMedia = true
        val reason = if (file == null) "发行样本缺少 $id 对应的素材文件，底包有对应槽位时沿用底包"
            else "发行样本缺少所引用的素材文件 $file，底包有对应槽位时沿用底包"
        setting(id, UNMAPPED, reason, path, "missing_sample_media")
    }

    private fun raw(id: String): String? = theme.settings[id]

    private fun hasMedia(id: String): Boolean = id in theme.resources || id in theme.looseMedia

    fun report(
        id: String, notices: List<String>, skipped: List<ConversionEntry>,
        originals: Map<String, KmeerResource>, singleFile: Boolean, base: KmeerBaseCoverage?,
    ): ConversionReport {
        val items = entries.values.map { entry ->
            val inherited = entry.status == UNMAPPED && entry.reasonCode == "missing_sample_media" &&
                base?.provides(entry.id, entry.target) == true
            if (inherited) {
                entry.copy(status = BASE, reason = entry.reason.substringBefore("，") + "，由底包补齐", reasonCode = "base_fallback")
            } else if (entry.source == "resource" && entry.id in originals && entry.status != MAPPED) {
                entry.copy(reason = "${entry.reason}; original retained in kmeer-resources.json",
                    reasonCode = entry.reasonCode ?: "kmeer_preserved")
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
        convertAudioAndBurst()

        convertHomeHeaderArt()

        val order = (listOf("home_item_bg_untop", "home_card_bg", "home_item_bg_top", "home_msgbox_bg") +
            KmeerSlots.rules.keys + theme.resources.keys + theme.settings.keys).distinct()
        for (id in order) {
            val rule = KmeerSlots.rule(id) ?: continue
            val path = rule.path
            when (rule.kind) {
                CUSTOM -> Unit
                OMIT -> {
                    val exclusion = KmeerSlots.unmappedResource(id)
                    resource(id, IGNORED, exclusion.reason, path.takeIf(String::isNotEmpty), exclusion.code)
                    setting(id, IGNORED, exclusion.reason, path.takeIf(String::isNotEmpty), exclusion.code)
                }
                DP -> raw(id)?.let { text ->
                    val range = when (id) {
                        "home_lr_margin" -> 0.0..24.0
                        "flan_home_list_h_fix", "ccon_home_list_h_fix" -> -48.0..48.0
                        else -> 0.0..320.0
                    }
                    val number = text.toDoubleOrNull()?.takeIf(Double::isFinite)
                    val bounded = number?.coerceIn(range)
                    scalar(id, path, bounded?.let(::JsonPrimitive),
                        if (number == bounded) "Converted to dp" else "Clamped to the safe Kmeext dp range")
                }
                COLOR -> if (id !in setOf("nick_text_color", "ex_nick_text_color")) raw(id)?.let {
                    val color = KmeerValues.color(it)
                    val stateful = path.startsWith("components.bubble.") || path.startsWith("components.chatTitle.")
                    scalar(id, path, color?.let { rgb ->
                        if (stateful) KmeerValues.stateColor(rgb) else JsonPrimitive(rgb)
                    }, "Converted ARGB color and Kmeer focus states")
                } else Unit
                TEXT -> raw(id)?.let { scalar(id, path, JsonPrimitive(it), "Preserved text") }
                IMAGE, FILL, ICON -> direct(id, rule)
            }
        }
        completeCommonStyles()
        KmeerValues.switch(raw("cx_show"))?.let {
            if (!it) put(listOf("icons", "input.camera"), JsonPrimitive("none"))
            setting("cx_show", MAPPED, "Converted camera button visibility", "icons.input.camera")
        }
        raw("chat_bar_font_color")?.let { value ->
            scalar("chat_bar_font_color", "surfaces.chat.statusBar.icons",
                JsonPrimitive(if (value.trim() == "1") "dark" else "light"), "Converted chat status icon contrast")
        }
        val status = raw("other_bar_font_color")
        if (status != null) {
            scalar("other_bar_font_color", "surfaces.other.statusBar.icons", when (status.trim()) {
                "0" -> JsonPrimitive("dark")
                "1" -> JsonPrimitive("light")
                else -> null
            }, "Converted Kmeer system icon contrast")
        }
        get(listOf("surfaces", "other", "statusBar"))?.let { put("surfaces.secondary.statusBar", it) }
        for ((id, value) in theme.settings) {
            if (id.startsWith('#')) {
                val comment = if (value.isBlank()) id else "$id=$value"
                comments += comment
                setting(id, MAPPED, comment, "theme.json comments")
            } else {
                if (("setting" to id) in entries) continue
                val rule = KmeerSlots.rule(id)
                if (rule != null && KmeerThemeArchive.isMediaFilename(value)) {
                    missing(id, rule.path, value)
                } else {
                    val exclusion = KmeerSlots.unmappedResource(id)
                    setting(id, UNMAPPED, exclusion.reason, rule?.path, exclusion.code)
                }
            }
        }
        for (id in theme.resources.keys) {
            val exclusion = KmeerSlots.unmappedResource(id)
            resource(id, UNMAPPED, exclusion.reason, KmeerSlots.rule(id)?.path, exclusion.code)
        }
        return JsonObject(design)
    }

    private fun completeCommonStyles() {
        val id = "nick_text_color"
        val path = "components.chatTitle.nickname"
        val explicit = raw(id)?.let(KmeerValues::color)
        val nickname = explicit?.let(KmeerValues::stateColor)
            ?: KmeerValues.stateColor("#E6666666", "#FF666666")
        put(path, nickname)
        setting(id, MAPPED, "Converted Kmeer nickname states", path)
        val link = raw("ex_nick_text_color")?.let(KmeerValues::color) ?: "#FFF57882"
        put("components.chatTitle.linkColor", KmeerValues.stateColor(link))
        setting("ex_nick_text_color", MAPPED, "Converted clickable span color", "components.chatTitle.linkColor")
        val bubbleDefaults = defaults("chat")
        val sides = listOf("peer" to "bubble", "self" to "bubble_my")
        val useCustomSkin = sides.all { (side, slot) ->
            raw(slot)?.let(KmeerValues::color) != null || get(listOf("components", "bubble", side, "image")) != null
        }
        for ((side, id) in sides) {
            val target = "components.bubble.$side"
            val color = raw(id)?.let(KmeerValues::color).takeIf { useCustomSkin }
            if (!useCustomSkin) {
                val local = get(listOf("components", "bubble", side)) as? JsonObject
                if (local != null) put(target, JsonObject(local - setOf("image", "pressedImage", "insets")))
            }
            if (color != null) {
                put("$target.image", JsonNull)
                if (get("$target.pressedImage".split('.')) == null) put("$target.pressedImage", JsonNull)
            }
            if (color != null || defaultLibrary) {
                put("$target.background", JsonPrimitive(color ?: bubbleDefaults.bubbleColor))
                put("$target.radius", JsonPrimitive(20))
            }
            if (defaultLibrary && get("$target.textColor".split('.')) == null) {
                put("$target.textColor", KmeerValues.stateColor(bubbleDefaults.bubbleText, bubbleDefaults.bubblePressedText))
            }
            put("$target.linkColor", KmeerValues.stateColor(link))
            if (raw("auto_9_patch") != null) put("$target.autoNinePatch", JsonPrimitive(forceQhd))
            val margins = listOf("left", "top", "right", "bottom").map { edge ->
                raw("bubble_margin_$edge")?.trim()?.toIntOrNull()?.takeIf { it in -5..5 }
            }
            if (defaultLibrary || margins.any { it != null }) {
                put("$target.drawableInset", JsonArray(margins.map { JsonPrimitive(it ?: 3) }))
            }
        }
        if (raw("auto_9_patch") != null) setting("auto_9_patch", MAPPED, "Converted Kmeer NinePatch mode and density preference",
            "components.bubble")
        for (edge in listOf("left", "top", "right", "bottom")) {
            if (raw("bubble_margin_$edge") != null) setting("bubble_margin_$edge", MAPPED,
                "Converted the drawable-only inset in dp with Kmeer’s 3 dp default", "components.bubble.*.drawableInset")
        }

        val accent = raw("home_item_tipsbg_sl")?.let(KmeerValues::color)
        val text = raw("home_item_title_textcolor")?.let(KmeerValues::color)
        accent?.let { put("tokens.color.accent", JsonPrimitive(it)) }
        text?.let { put("tokens.color.textPrimary", JsonPrimitive(it)) }
    }

    private fun convertHomeHeaderArt() {
        for ((name, key) in listOf(
            "home_head_fg" to "avatarForeground",
            "home_top_card_bg" to "profileCard", "home_msgbox_bg" to "messageBoxCard",
            "home_topmenu_bg_ccon" to "controlsCard",
        )) {
            val path = "icons.homeHeader.$key"
            media(name, path)?.let { put(listOf("icons", "homeHeader.$key"), it.json) }
        }
        raw("home_topmenu_bg_ccon")?.let(KmeerValues::color)?.let {
            put("tokens.color.qqHomeControls", JsonPrimitive(it))
        }
    }

    private fun direct(id: String, rule: KmeerSlots.Rule) {
        if (id !in theme.resources && id !in theme.settings) return
        val path = if (rule.kind == ICON) "icons." + rule.path else rule.path
        val parts = if (rule.kind == ICON) {
            val state = rule.path.removePrefix("input.send.")
            if (rule.path.startsWith("input.send.")) listOf("icons", "input.send", state) else listOf("icons", rule.path)
        } else path.split('.')

        val existing = get(parts)
        if (path == "components.listItem.card.background" && existing != null) {
            val reason = "列表复用同一行底，置顶与消息盒状态使用标记"
            resource(id, IGNORED, reason, path, "shared_row_background")
            setting(id, IGNORED, reason, path, "shared_row_background")
            return
        }
        val combinedTitleBar = id == "chat_title_bg" && existing != null
        if (existing != null && !combinedTitleBar) {
            covered(id, path)
            return
        }
        val bubbleColor = path.startsWith("components.bubble.") && path.endsWith(".image") &&
            raw(id)?.let(KmeerValues::color) != null
        if (bubbleColor) {
            val target = path.removeSuffix(".image") + ".background"
            setting(id, MAPPED, "Kmeer solid bubble color takes precedence over image media", target)
            resource(id, IGNORED, "Kmeer solid bubble color takes precedence over image media", target, "slot_priority")
            return
        }
        val image = media(id, path)
        if (image != null) {
            put(parts, image.json)
            if (!forceQhd && image.plainImage && path.startsWith("components.bubble.") &&
                (path.endsWith(".image") || path.endsWith(".pressedImage"))) {
                put(path.substringBeforeLast('.') + ".insets", JsonArray(List(4) { JsonPrimitive(0) }))
            }
        } else if (rule.kind == FILL && raw(id) != null) {
            val color = raw(id)?.let(KmeerValues::color)?.let(::JsonPrimitive)
            if (color != null) {
                put(parts, if (combinedTitleBar) layers(color, existing) else color)
                setting(id, MAPPED, "Normalized ARGB background color", path)
            }
        }
    }

    private fun media(id: String, path: String, kind: MediaKind = MediaKind.IMAGE): KmeerAssets.Reference? {
        val loose = theme.looseMedia[id].takeUnless { id in theme.resources }
        val input = theme.resources[id] ?: loose?.let { KmeerResource.fromAssets(mapOf(KmeerDensity.QHD to it.asset)) } ?: return null
        val converted = atStage(KmeerImportStage.MEDIA, loose?.ordinal, loose?.member) {
            val usable = if (path == "components.avatar.frame") {
                KmeerResource.fromAssets(input.assets.filterValues { it.media() == Media.PNG && assets.isAvatarFrame(it.bytes()) })
            } else input
            if (usable.assets.isEmpty() && path == "components.avatar.frame") {
                val reason = "中心区域有不透明像素或缺少有效外圈，避免遮盖宿主头像"
                resource(id, IGNORED, reason, path, "unsafe_avatar_frame")
                setting(id, IGNORED, reason, path, "unsafe_avatar_frame")
                return null
            }
            assets.write(usable, kind, forceQhd)
        }
        if (loose != null) {
            if (converted == null) missing(id, path)
            else setting(id, MAPPED, "Imported loose ZIP media: ${loose.member}", path)
        } else if (converted == null) resource(id, UNMAPPED, "样本缺少该槽位所需格式的 $id 素材", path, "missing_sample_media")
        else {
            val reason = when {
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
        if (value == null) setting(id, IGNORED, "该值无效，沿用底包值", path, "slot_priority")
        else if (get(path.split('.')) != null) covered(id, path)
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
            val blur = KmeerValues.switch(raw("blur_bg_$prefix"))
            val visible = true
            val layers = buildList {
                val staticMedia = media(static, "$path.layers[0]")
                if (staticMedia != null) {
                    if (surface == "main") add(layer(buildJsonObject { put("type", "color"); put("color", "#FFFFFFFF") }, -1, true))
                    val preset = defaults(surface)
                    val defaultMode = when (surface) {
                        "main" -> preset.defaultHomeMode
                        "chat" -> preset.defaultChatMode
                        "drawer" -> preset.defaultDrawerMode
                        else -> 2
                    }
                    add(layer(staticImage(static, staticMedia.json, "$path.layers[0]", defaultMode, blur), 0, visible))
                } else if (raw("$static.mode") != null || blur != null) {
                    add(layer(staticPatch(static, "$path.layers[0]", blur), 0, visible))
                }
                if (prefix != "other") {
                    val videoPath = "$path.layers[10]"
                    val video = media(animated, videoPath, MediaKind.VIDEO)
                    val modeText = raw("$animated.mode")
                    val volumeText = raw("${animated}_vol")
                    if (video != null || modeText != null || volumeText != null) {
                        val videoLayer = buildJsonObject {
                            if (video != null) {
                                put("type", "video")
                                put("src", video.json)
                                put("loop", true)
                                put("enter", "rise")
                            }
                            if (video != null || modeText != null) {
                                KmeerValues.videoMode(modeText?.trim()?.toIntOrNull()).forEach { (key, value) -> put(key, value) }
                            }
                            if (video != null || volumeText != null) put("volumeSwitch", KmeerValues.volume(volumeText))
                        }
                        add(layer(videoLayer, 10, visible))
                        setting("$animated.mode", MAPPED,
                            "Converted video geometry and alignment for an embedded or inherited video", videoPath)
                        setting("${animated}_vol", MAPPED,
                            "Converted the 1/on switch for an embedded or inherited video", "$videoPath.volumeSwitch")
                    }
                }
                for ((index, id) in KmeerSlots.foregrounds[prefix].orEmpty().withIndex()) {
                    val z = 20 + index
                    media(id, "$path.layers[$z]")?.let {
                        val foreground = if (id == "home_main_bg_2")
                            JsonObject(image(it.json, "scroll") + KmeerValues.staticMode(1) +
                                mapOf("follow" to JsonPrimitive(false), "enter" to JsonPrimitive("fade"),
                                    "enterDuration" to JsonPrimitive(222), "foreground" to JsonPrimitive(true)))
                        else JsonObject(image(it.json, "stretch") + ("foreground" to JsonPrimitive(true)))
                        add(layer(foreground, z, visible))
                    }
                }
                media("${prefix}_float_img", "$path.layers[30]")?.let { sprite ->
                    add(layer(buildJsonObject {
                        put("type", "image")
                        put("src", sprite.json)
                        put("particles", buildJsonObject { put("mode", "kmeer"); put("spriteScale", 1) })
                    }, 30, visible))
                }
            }
            if (layers.isNotEmpty()) {
                put(path, JsonObject(mapOf("type" to JsonPrimitive("layers"), "layers" to JsonArray(layers))))
                if (surface == "chat" || surface == "main") put("surfaces.$surface.transparent", JsonPrimitive(true))
                darkMasks[surface] = maskFor(static)
            }
            if (blur != null) setting("blur_bg_$prefix", MAPPED, "Converted the static and secret image blur switch", path)
        }
    }

    private fun preferredAsset(id: String): KmeerAsset? =
        theme.resources[id]?.preferredAsset(KmeerDensity.QHD) ?: theme.looseMedia[id]?.asset

    private fun imageSample(id: String): KmeerImageSample? {
        if (id !in imageSamples) {
            imageSamples[id] = preferredAsset(id)?.takeIf { it.media()?.kind == MediaKind.IMAGE }?.bytes()?.let(assets::sample)
        }
        return imageSamples[id]
    }

    private fun authoredColor(id: String): ThemeColor? = raw(id)?.let(KmeerValues::color)
        ?.let(ThemeColor::parseOrNull)?.takeIf { it.alpha > 0 && (it.red != it.green || it.red != it.blue) }

    private fun authoredHue(): ThemeColor? = listOf("home_item_tipsbg_sl", "home_item_topico_bg", "ex_nick_text_color",
        "home_item_title_textcolor", "chat_title_text_color", "nick_text_color", "chat_title_bg", "chat_titlebar_bg")
        .firstNotNullOfOrNull(::authoredColor)

    fun tabAccent(): ThemeColor? = listOf("home_tab_bg", "home_tab_bg_ccon", "home_tab_bg_sweet")
        .firstNotNullOfOrNull(::authoredColor)
        ?: authoredHue().takeIf { listOf("home_tab_ico_xx", "home_tab_ico_lxr", "home_tab_ico_kj").any(::hasMedia) }

    fun darkHue(): ThemeColor {
        val backgroundIds = KmeerSlots.backgrounds.keys.map { "${it}_main_bg_1" }
        return authoredHue() ?: backgroundIds.firstNotNullOfOrNull { id ->
            imageSample(id)?.meanColor?.takeIf { it.alpha > 0 && (it.red != it.green || it.red != it.blue) }
        } ?: ThemeColor.parse("#526487")
    }

    fun darkWallpaperColors(): List<ThemeColor> = KmeerSlots.backgrounds.mapNotNull { (prefix, page) ->
        val mean = imageSample("${prefix}_main_bg_1")?.meanColor ?: return@mapNotNull null
        val alpha = ((darkMasks[page] ?: .40) * 255).toInt()
        ColorContrast.composite(ThemeColor.argb(alpha, 0, 0, 0), mean)
    }

    private fun maskFor(id: String): Double {
        val luminance = imageSample(id)?.luminance ?: return .40
        return (30 + 25 * luminance).toInt().coerceIn(30, 55) / 100.0
    }

    private fun image(src: JsonElement, scale: String): JsonObject = buildJsonObject {
        put("type", "image")
        put("src", src)
        put("scale", scale)
    }

    private fun layer(background: JsonObject, z: Int, visible: Boolean) =
        JsonObject(background + mapOf("z" to JsonPrimitive(z), "visible" to JsonPrimitive(visible)))

    private fun staticImage(
        id: String, image: JsonElement, path: String, defaultMode: Int, blur: Boolean? = null,
    ): JsonObject = buildJsonObject {
        val mode = raw("$id.mode")?.trim()?.toIntOrNull() ?: defaultMode
        put("type", "image")
        put("src", image)
        KmeerValues.staticMode(mode, follow = !id.startsWith("chat_")).forEach { (key, value) -> put(key, value) }
        if (id == "home_main_bg_1") homeWallpaperMotion(mode)
        if (blur == true) put("blur", buildJsonObject { put("mode", "kmeer") })
        setting("$id.mode", MAPPED, "Converted Kmeer static image mode and short-image anchor", path)
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.homeWallpaperMotion(mode: Int) {
        put("follow", false)
        if (mode == 0 || mode == 4) put("shortImageAnchor", "bottom")
        put("enter", "fade")
        put("enterDuration", 222)
    }

    private fun staticPatch(id: String, path: String, blur: Boolean?): JsonObject = buildJsonObject {
        raw("$id.mode")?.trim()?.toIntOrNull()?.let { mode ->
            KmeerValues.staticMode(mode, follow = !id.startsWith("chat_")).forEach { (key, value) -> put(key, value) }
            if (id == "home_main_bg_1") homeWallpaperMotion(mode)
            setting("$id.mode", MAPPED, "Converted mode for the inherited Kmeer static image", path)
        }
        if (blur != null) {
            if (blur) put("blur", buildJsonObject { put("mode", "kmeer") })
            else put("blur", JsonPrimitive(0))
        }
    }

    private fun convertEasterEgg() {
        val id = "chat_main_bg_sp"
        val path = "surfaces.chat.special"
        val backgroundVisible = KmeerValues.switch(raw("cb_show"))
        if (backgroundVisible != null) put("surfaces.chat.backgroundVisible", JsonPrimitive(backgroundVisible))
        val enabled = KmeerValues.switch(raw("is_on_spbg_mode"))
        if (enabled != null || backgroundVisible != null) {
            put("surfaces.chat.specialEnabled", JsonPrimitive(enabled != false && backgroundVisible != false))
            setting("cb_show", MAPPED, "Converted the chat background and special-layer visibility", "surfaces.chat.specialEnabled")
            setting("is_on_spbg_mode", MAPPED, "Converted the input-trigger enable switch", "surfaces.chat.specialEnabled")
        }
        val sourceKeywords = KmeerValues.keywords(raw("chat_sp_bg_key").orEmpty())
        val customKeywords = KmeerValues.keywords(raw("diy_spbg_str").orEmpty())
        val keywords = customKeywords.ifEmpty { sourceKeywords }.ifEmpty { KmeerDisplayDefaults.specialKeywords }
        val groups = keywords.take(128).chunked(8).map { JsonArray(it.map(::JsonPrimitive)) }
        val blur = KmeerValues.switch(raw("blur_bg_chat"))
        val media = media(id, path)
        if (media != null) darkMasks["special"] = maskFor(id)
        if (media == null) {
            val patch = staticPatch(id, path, blur)
            if (patch.isNotEmpty()) put("surfaces.chat.specialImagePatch", patch)
            if (sourceKeywords.isNotEmpty() || customKeywords.isNotEmpty()) {
                put("surfaces.chat.specialTrigger", JsonArray(groups))
            }
        } else {
            val image = staticImage(id, media.json, path, defaults("chat").defaultChatMode, blur)
            put(path, JsonArray(groups.map { group ->
                buildJsonObject {
                    put("keywords", group)
                    put("match", "contains")
                    put("scope", "input")
                    put("caseSensitive", true)
                    put("duration", 0)
                    put("display", "swap")
                    put("background", image)
                }
            }))
        }
        KmeerValues.switch(raw("is_ex_spbg_mode"))?.let {
            put("surfaces.chat.specialReverse", JsonPrimitive(it))
            setting("is_ex_spbg_mode", MAPPED, "Converted the Kmeer normal/secret background order", path)
        }
        setting("chat_sp_bg_key", MAPPED, "Converted case-sensitive input triggers", path)
        setting("diy_spbg_str", MAPPED, "Converted user override of secret background keywords", path)
    }

    private fun convertAudioAndBurst() {
        val audio = KmeerSlots.audioIds.mapNotNull { id ->
            val event = "ring.${id.substringAfter('_')}"
            media(id, "effects.audio.$event", MediaKind.AUDIO)?.let { event to it.json }
        }.toMap()
        if (audio.isNotEmpty()) put("effects.audio", JsonObject(audio))
        val sprites = (1..5).mapNotNull { media("float_heart_$it", "effects.touch.burst.sprites")?.json }
        if (sprites.isNotEmpty()) put("effects.touch.burst", buildJsonObject {
            put("sprites", JsonArray(sprites))
            put("surfaces", JsonArray(listOf(JsonPrimitive("chat"))))
            put("trigger", "send")
            put("count", 5)
        })
    }

    private fun convertLayout() {
        val home = defaults("main")
        val chat = defaults("chat")
        val drawer = defaults("drawer")
        val homeMode = raw("home_layout_mode")?.trim()?.toIntOrNull()
        val drawerMode = raw("side_layout_mode")?.trim()?.toIntOrNull()
        val simpleDefault = 0
        if (defaultLibrary) for ((page, preset) in listOf("main" to home, "chat" to chat, "drawer" to drawer)) {
            put("layout.$page.kmeerModule", JsonPrimitive(preset.module))
        }
        if (homeMode != null || defaultLibrary) put("layout.main.preset", JsonPrimitive(homeMode ?: simpleDefault))
        if (drawerMode != null || defaultLibrary) put("layout.drawer.preset", JsonPrimitive(drawerMode ?: 0))
        setting("home_layout_mode", MAPPED, "Preserved the Kmeer home preset integer", "layout.main.preset")
        setting("side_layout_mode", MAPPED, "Preserved the Kmeer drawer preset integer", "layout.drawer.preset")

        fun header(setting: String, surface: String, defaults: KmeerDisplayDefaults, start: Int?, fixed: Int = 0) {
            val scaleKey = defaults.preferenceSuffix?.let { "top_h_size_$it" }
            val percent = scaleKey?.let { raw(it)?.trim()?.toIntOrNull() } ?: 100
            val requested = raw(setting)?.trim()?.toIntOrNull()
            val path = "layout.$surface.headerHeight"
            if (requested != null || defaultLibrary || (scaleKey != null && raw(scaleKey) != null)) {
                val base = (requested ?: start ?: 0).coerceIn(0, 320)
                val amount = KmeerDisplayDefaults.scaledHeight(base, percent.coerceIn(0, 150))
                put(path, JsonPrimitive((amount + fixed).coerceIn(0, 320)))
                if (requested != null || defaultLibrary) put("layout.$surface.kmeerTopHeight", JsonPrimitive(base))
                setting(setting, MAPPED, "Preserved the Kmeer spacer base in dp", "layout.$surface.kmeerTopHeight")
                if (scaleKey != null && raw(scaleKey) != null) {
                    put("layout.$surface.kmeerTopScale", JsonPrimitive(percent.coerceIn(0, 150)))
                    setting(scaleKey, MAPPED, "Preserved the Kmeer module header percentage", "layout.$surface.kmeerTopScale")
                }
            }
        }
        val fades = listOf(Triple("home", "main", listOf(40, if (home == KmeerDisplayDefaults.RRINE) 40 else 120)), Triple("chat", "chat", listOf(160, 120)))
        for ((prefix, surface, lengths) in fades) {
            for ((index, edge) in listOf("top", "bottom").withIndex()) {
                val id = "fad_${prefix}_$edge"
                val value = raw(id)?.trim()?.toIntOrNull() ?: lengths[index].takeIf { defaultLibrary }
                val slot = if (edge == "top") "listTopFade" else "listBottomFade"
                if (value != null) {
                    put("layout.$surface.fadeUnit", JsonPrimitive("px"))
                    scalar(id, "layout.$surface.$slot", JsonPrimitive(value.coerceIn(0, 320)),
                        "Kmeer FadingEdgeLayout receives physical pixels")
                }
            }
        }
        val rows = raw("cut_size")?.trim()?.toIntOrNull()
        if (rows != null) {
            val strip = if (home == KmeerDisplayDefaults.OCHA) 40 else 0
            scalar("cut_size", "layout.main.collapsedListHeight",
                JsonPrimitive(KmeerDisplayDefaults.collapsedHeight(rows.coerceIn(0, 51)) + strip),
                "Kmeer NT folded rows plus the module's control strip")
            put("layout.main.foldControlHeight", JsonPrimitive(strip))
        } else if (defaultLibrary && home.collapsedList) {
            // Same-version bundled bases must remain reproducible. QQ supplies the legacy Tea strip at binding time.
            scalar("cut_size", "layout.main.collapsedListHeight",
                JsonPrimitive(KmeerDisplayDefaults.collapsedHeight(5)), "Kmeer collapsible list height in dp")
        }
        KmeerValues.switch(raw("h_fold"))?.let {
            scalar("h_fold", "layout.main.foldedByDefault", JsonPrimitive(it), "Initial Kmeer home fold state")
        }
        val layoutInChild = !defaultLibrary && KmeerSlots.module(theme.info.hostModule) != null
        if (layoutInChild) {
            put("layout.contacts.contactRowHeight", JsonPrimitive(80))
            put("layout.contacts.contactGroupInset", JsonPrimitive(20))
            val cardInset = when (home) {
                KmeerDisplayDefaults.USAGI, KmeerDisplayDefaults.OCHA, KmeerDisplayDefaults.BREEZE, KmeerDisplayDefaults.RRINE -> 15
                else -> 0
            }
            put("layout.contacts.contactCardInset", JsonPrimitive(cardInset))
        }
        raw("header_clip_top")?.trim()?.toIntOrNull()?.let {
            scalar("header_clip_top", "layout.main.headerClipTop", JsonPrimitive(it.coerceIn(0, 320)), "Explicit header clip in dp")
        }
        val self = KmeerValues.switch(raw("hide_my_head"))
        val peer = KmeerValues.switch(raw("hide_you_head"))
        self?.let { scalar("hide_my_head", "layout.chat.selfAvatarVisible", JsonPrimitive(!it), "Kmeer own-message avatar visibility") }
        peer?.let { scalar("hide_you_head", "layout.chat.peerAvatarVisible", JsonPrimitive(!it), "Kmeer peer avatar visibility") }
        if (self != null && self == peer) put("layout.chat.avatarVisible", JsonPrimitive(!self))
        KmeerValues.switch(raw("home_top_menu_at_right"))?.let {
            scalar("home_top_menu_at_right", "layout.main.menuAtRight", JsonPrimitive(it), "Kmeer title menu gravity")
        }

        for ((key, edge) in listOf("home_list_top_margin" to "Top", "home_list_bottom_margin" to "Bottom")) {
            raw(key)?.trim()?.toIntOrNull()?.let { amount ->
                scalar(key, "layout.main.kmeerList${edge}Margin", JsonPrimitive(amount.coerceIn(-320, 320)),
                    "Preserved the native home viewport margin")
            }
        }

        val homeCards = listOf("home_top_bg_card" to "top", "home_card_bg" to "page", "home_card_fg" to "foreground")
            .filter { (_, role) -> when (role) {
                "page" -> home in setOf(KmeerDisplayDefaults.HANA, KmeerDisplayDefaults.SCARLET,
                    KmeerDisplayDefaults.AMAI, KmeerDisplayDefaults.RRINE)
                "top" -> home == KmeerDisplayDefaults.SCARLET
                else -> home == KmeerDisplayDefaults.AMAI
            } }
            .mapNotNull { (key, role) ->
                val art = media(key, "decorations.main") ?: return@mapNotNull null
                buildJsonObject {
                    val tiers = art.json as? JsonObject
                    put("src", if (tiers?.containsKey("qhd") == true)
                        JsonObject(tiers + ("preferred" to JsonPrimitive("qhd"))) else art.json)
                    put("anchor", "top")
                    put("scale", "stretch")
                    put("layer", "back")
                    put("kmeerHomeCard", role)
                }
            }
        if (homeCards.isNotEmpty()) put("decorations.main", JsonArray(homeCards))
        val sideArt = listOf("side_top_bg_card" to "back", "side_head_fg" to "front")
            .filterNot { (key, _) -> key == "side_top_bg_card" &&
                drawer in setOf(KmeerDisplayDefaults.HANA, KmeerDisplayDefaults.SCARLET) }
            .mapNotNull { (key, layer) ->
            val art = media(key, "decorations.drawer") ?: return@mapNotNull null
            buildJsonObject {
                put("src", art.json)
                put("anchor", "top")
                put("scale", "stretch")
                put("layer", layer)
                if (drawer == KmeerDisplayDefaults.RRINE) put("height", 315)
                put("fadeOnScroll", false)
            }
        }
        if (sideArt.isNotEmpty()) put("decorations.drawer", JsonArray(sideArt))
        val chatForeground = listOf("chat_card_bg", "chat_card_fg", "chat_main_fg_1").mapNotNull { id ->
            val art = media(id, "decorations.chat") ?: return@mapNotNull null
            val inset = when (chat) {
                KmeerDisplayDefaults.AMAI -> listOf(5, if (id == "chat_card_bg") 0 else 66, 5, 5)
                KmeerDisplayDefaults.RRINE -> listOf(0, if (id == "chat_card_bg") 0 else 66, 0, 0)
                KmeerDisplayDefaults.OCHA -> listOf(17, 0, 17, 60)
                else -> listOf(0, 0, 0, 0)
            }
            buildJsonObject {
                put("src", art.json)
                put("anchor", "top")
                put("scale", if (chat == KmeerDisplayDefaults.OCHA) "crop" else "stretch")
                put("layer", if (id == "chat_main_fg_1") "front" else "back")
                put("inset", JsonArray(inset.map(::JsonPrimitive)))
            }
        }
        if (chatForeground.isNotEmpty()) put("decorations.chat", JsonArray(chatForeground))
        header("home_top_height", "main", home, home.homeHeight)
        header("chat_top_height", "chat", chat, chat.chatHeight, chat.chatOffset)

        if (layoutInChild || !defaultLibrary && hasMedia("home_tab_ico_open")) {
            val position = when (home) {
                KmeerDisplayDefaults.HANA -> Triple(76, 40, 40)
                KmeerDisplayDefaults.OCHA -> Triple(76, 40, 25)
                KmeerDisplayDefaults.RRINE -> Triple(80, 40, 40)
                KmeerDisplayDefaults.SCARLET -> Triple(80, 30, null)
                else -> null
            }
            position?.let { (size, bottom, end) ->
                put("layout.main.floatingTabButton", buildJsonObject {
                    put("size", size)
                    put("bottom", bottom)
                    end?.let { put("end", it) }
                })
            }
        }

        if (layoutInChild) when (home) {
            KmeerDisplayDefaults.USAGI -> put("layout.main.floatingTabBar", buildJsonObject {
                put("height", 80); put("side", 15); put("bottom", 20)
            })
            KmeerDisplayDefaults.AMAI -> put("layout.main.floatingTabBar", buildJsonObject {
                put("height", 60); put("side", 35); put("bottom", 35)
            })
            KmeerDisplayDefaults.BREEZE -> put("layout.main.floatingTabBar", buildJsonObject {
                put("height", 82); put("side", 25); put("bottom", 25); put("width", 180)
            })
            else -> Unit
        }

        media("home_tab_bg_sweet", "icons.tab.sweetBackground")?.let {
            put(listOf("icons", "tab.sweetBackground"), it.json)
        }
        raw("home_tab_bg_sweet")?.let(KmeerValues::color)?.let { color ->
            put("tokens.color.qqSweetTabSurface", JsonPrimitive(color))
            setting("home_tab_bg_sweet", MAPPED, "Normalized Kmeer Sweet tab surface color", "tokens.color.qqSweetTabSurface")
        }
        media("home_tab_ico_search", "icons.tab.search")?.let {
            put(listOf("icons", "tab.search"), it.json)
        }
        media("home_tab_ico_open", "icons.tab.expand")?.let {
            put(listOf("icons", "tab.expand"), it.json)
            put("components.tabBar.style", JsonPrimitive("floating"))
        }
    }

    private fun convertDrawerMenu() {
        val path = "components.drawerPanel.menuBackgrounds"
        if (defaults("drawer") == KmeerDisplayDefaults.SCARLET) {
            val header = "components.drawerPanel.profileCard"
            media("side_top_bg_card", header)?.let { put(header, it.json) }
        }
        for (i in 0..2) {
            val colorId = "side_menu_bg_$i"
            val target = "$path.$i"
            val color = raw(colorId)?.let(KmeerValues::color)?.let(::JsonPrimitive)
            val artIds = listOf(colorId, "side_card_bg_${i + 1}", "side_bar_card_${i + 1}")
            val selected = artIds.firstNotNullOfOrNull { id -> media(id, target)?.let { id to it.json } }
            val image = selected?.second
            if (selected != null) for (extra in artIds.filter { it != selected.first }) {
                if (hasMedia(extra)) covered(extra, target)
            }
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
