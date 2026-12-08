package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.JsonMerge
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path

data class KmeerExportOmission(val path: String, val reason: String)

data class KmeerExportChecklist(
    val resourceIds: Set<String>,
    val settingIds: Set<String>,
    val omissions: List<KmeerExportOmission>,
)

data class KmeerExportMapping(
    val theme: KmeerTheme,
    val checklist: KmeerExportChecklist,
    val hostRepairs: List<String> = emptyList(),
) {
    fun forCmoVideos(): KmeerExportMapping {
        val downgraded = mutableListOf<KmeerExportOmission>()
        val resources = theme.resources.mapValues { (id, resource) ->
            val counts = resource.assets.values.map { KmeerVideoParts.count(it.size) }.toSet()
            if (!id.endsWith("_anim_bg") || counts.size <= 1) resource else {
                // m3920 selects a count by device tier. m3915 can then independently force QHD.
                val tier = KmeerDensity.entries.last { it in resource.assets }
                downgraded += KmeerExportOmission(id, "各档视频分片数量不同，已统一使用 ${tier.name} 视频")
                KmeerResource.fromAssets(mapOf(KmeerDensity.QHD to resource.assets.getValue(tier)))
            }
        }
        return copy(theme = theme.copy(resources = resources),
            checklist = checklist.copy(omissions = checklist.omissions + downgraded))
    }

    companion object {
        /** Staged asset files are owned by the caller's export workspace. */
        fun from(theme: LoadedTheme, staging: Path): KmeerExportMapping = ThemeMapping(theme, staging).build()
    }
}

private class ThemeMapping(private val input: LoadedTheme, private val staging: Path) {
    private val source = input.source
    private val manifest = input.manifest
    private val staged = mutableMapOf<String, KmeerAsset>()
    private var stagingBytes = 0L
    private val resources = linkedMapOf<String, KmeerResource>()
    private val settings = linkedMapOf<String, String>()
    private val omissions = linkedMapOf<String, String>()
    private val consumed = hashSetOf<String>()

    fun build(): KmeerExportMapping {
        val provenance = readJson(KMEER_SOURCE)
        val infoIni = if (source.exists(KMEER_SOURCE_INFO)) source.read(KMEER_SOURCE_INFO) else null
        val report = readJson("conversion-report.json")
        val original = infoIni?.kmeerText()
        val reportHost = report?.get("hostModule").text()
        val reportSections = report?.get("hostOverrides").obj().orEmpty().mapNotNull { (key, value) ->
            value.text()?.let { key to it }
        }.toMap()
        val sectionParents = ThemeResolver.sectionParents(input).mapValues { it.value.removePrefix("kmeer.compat.") }
        val knownBase = hostFor(manifest.extends?.id ?: manifest.id)
        val hostRepairs = mutableListOf<String>()
        if (original?.damaged == true) hostRepairs += "原始主题信息含损坏编码，将重新生成"
        val info = (original?.text?.let(KmeerThemeInfo::parse) ?: KmeerThemeInfo(
            name = manifest.name(),
            author = manifest.author?.name,
            hostModule = reportHost ?: knownBase,
            hostOverrides = reportSections,
            description = manifest.description(),
        )).exportHosts(knownBase ?: reportHost, reportSections + sectionParents, hostRepairs)
        if (original != null && hostRepairs.isEmpty() && !info.hasExactHostFields(original.text)) {
            hostRepairs += "原始宿主字段格式已规范，导出将重新生成"
        }
        if (provenance != null) {
            for ((id, refs) in provenance["resources"].obj().orEmpty()) {
                media(id, id, refs, kind = null)
            }
            for ((id, value) in provenance["settings"].obj().orEmpty()) {
                value.text()?.let { settings[id] = it }
            }
        } else {
            // Previous imports still have their conversion targets, including original aliases.
            val originals = readJson("kmeer-resources.json")
            for ((id, refs) in originals.orEmpty()) {
                val densities = refs.obj().orEmpty().mapValues { (_, value) -> value.obj()?.get("file") ?: JsonNull }
                media(id, id, JsonObject(densities), kind = null)
            }
            reverseStyle(report)
        }
        val cover = manifest.cover?.takeIf(source::exists)?.let { stagedAsset(it, 16 * MIB).bytes() }
        val preview = provenance?.get("preview").text()?.takeIf(source::exists)?.let { stagedAsset(it, 16 * MIB).bytes() }
            ?: cover?.takeIf { PngStructure.matches(it) }
        return KmeerExportMapping(
            KmeerTheme(4, info, resources, settings, cover, preview = preview, infoIni = infoIni),
            KmeerExportChecklist(resources.keys.toSet(), settings.keys.toSet(),
                omissions.map { (path, reason) -> KmeerExportOmission(path, reason) }),
            hostRepairs,
        )
    }

    private fun stagedAsset(ref: String, limit: Int = MAX_ASSET): KmeerAsset {
        fun checkSize(size: Long) {
            checkFormat(size in 0..limit.toLong()) {
                if (limit == MAX_ASSET) "素材 $ref 超过 Kmeext 64 MiB 单条目上限（Kmeer 构建器允许视频至 160 MiB）"
                else "预览或封面 $ref 超过 Kmeext 16 MiB 读取上限"
            }
        }
        staged[ref]?.let { checkSize(it.size); return it }
        source.size(ref)?.let {
            checkSize(it)
            checkFormat(it <= MAX_INPUT - stagingBytes) { "导出素材总量超过 256 MiB" }
        }
        Files.createDirectories(staging)
        val path = Files.createTempFile(staging, "media-", ".tmp")
        try {
            Files.newOutputStream(path).use { file ->
                source.copyTo(ref, object : OutputStream() {
                    var size = 0L
                    fun charge(length: Int) {
                        size += length
                        checkSize(size)
                        checkFormat(length <= MAX_INPUT - stagingBytes) { "导出素材总量超过 256 MiB" }
                        stagingBytes += length
                    }
                    override fun write(byte: Int) {
                        charge(1)
                        file.write(byte)
                    }
                    override fun write(buffer: ByteArray, offset: Int, length: Int) {
                        charge(length)
                        file.write(buffer, offset, length)
                    }
                })
            }
        } catch (failure: Throwable) {
            Files.deleteIfExists(path)
            throw failure
        }
        return KmeerAsset(path).also { staged[ref] = it }
    }

    private fun hostFor(id: String): String? = KmeerSlots.modules.entries.firstOrNull {
        id == "kmeer.compat.${it.value}"
    }?.key

    private fun readJson(path: String): JsonObject? =
        if (source.exists(path)) Json.parseToJsonElement(source.read(path).utf8()).obj() else null

    private fun reverseStyle(report: JsonObject?) {
        val apps = input.theme["apps"].obj()
        val root = JsonObject(input.theme - "apps" - "dark")
        val qq = apps?.get("qq").obj().orEmpty()
        val design = JsonMerge.merge(root, JsonObject(qq - "dark"))
        val previous = (report?.get("entries") as? JsonArray).orEmpty().mapNotNull { it.obj() }
        val recorded = previous.filter { it["status"].text() == "mapped" }
            .groupBy { it["target"].text() }
        for (entry in previous.filter { it["status"].text() in setOf("ignored", "unmapped") }) {
            val id = entry["id"].text() ?: continue
            if (id !in resources) omissions[id] = "旧版导入只记录了此 Kmeer ID，未保留原值"
        }
        if (report != null) omissions["kmeer/source"] = "旧版导入缺少原始索引，建议重新导入以恢复全部原值"
        if (input.rules.isNotEmpty()) omissions["rules.json"] = "Kmeer 主题没有 Kmeext 会话规则"
        if (input.theme["dark"] != null || qq["dark"] != null) omissions["dark"] = "Kmeer 主题只保存一套外观"
        if (HostTarget.QQ !in manifest.targets || (apps?.get("wechat") != null && report == null)) {
            omissions["apps.wechat"] = "Kmeer 主题没有微信专用外观"
        }

        val candidates = KmeerSlots.rules.entries.filter { it.value.kind !in setOf(KmeerSlots.Kind.OMIT, KmeerSlots.Kind.CUSTOM) }
            .groupBy { (id, rule) ->
                when {
                    rule.kind == KmeerSlots.Kind.ICON -> "icons.${rule.path}"
                    id == "home_card_bg" -> "components.listItem.card.background"
                    id == "ex_nick_text_color" -> "components.chatTitle.linkColor"
                    else -> rule.path
                }
            }
        for ((path, aliases) in candidates) {
            val value = design.at(path) ?: continue
            val ordered = aliases.sortedBy { (id, _) -> if (recorded[path].orEmpty().any { it["id"].text() == id }) 0 else 1 }
            val (id, rule) = ordered.first()
            when (rule.kind) {
                KmeerSlots.Kind.IMAGE, KmeerSlots.Kind.ICON -> media(id, path, value)
                KmeerSlots.Kind.FILL -> if (!color(id, path, value)) media(id, path, value)
                KmeerSlots.Kind.COLOR -> color(id, path, value)
                KmeerSlots.Kind.DP -> value.text()?.toDoubleOrNull()?.takeIf(Double::isFinite)?.let {
                    // Kmeer reads these settings as integral dp.
                    setting(id, path, it.toInt().toString())
                    if (it != it.toInt().toDouble()) omissions[path] = "Kmeer 设置仅支持整数 dp"
                }
                KmeerSlots.Kind.TEXT -> value.text()?.let { setting(id, path, it) }
                else -> Unit
            }
        }
        for ((which, id) in mapOf("peer" to "bubble", "self" to "bubble_my")) {
            val path = "components.bubble.$which.background"
            if (id !in resources) design.at(path)?.let { color(id, path, it) }
        }
        for ((id, rule) in KmeerSlots.rules) {
            if (!rule.path.startsWith("layout.") || rule.kind != KmeerSlots.Kind.CUSTOM) continue
            val value = design.at(rule.path) as? JsonPrimitive ?: continue
            when (id) {
                "h_fold", "home_top_menu_at_right", "hide_my_head", "hide_you_head" ->
                    value.booleanOrNull?.let {
                        val enabled = if (id.startsWith("hide_")) !it else it
                        setting(id, rule.path, if (enabled) "1" else "0")
                    }
                "header_clip_top" -> value.intOrNull?.let { setting(id, rule.path, it.toString()) }
            }
        }
        for ((id, path) in mapOf(
            "cb_show" to "surfaces.chat.backgroundVisible",
            "is_on_spbg_mode" to "surfaces.chat.specialEnabled",
            "is_ex_spbg_mode" to "surfaces.chat.specialReverse",
        )) {
            (design.at(path) as? JsonPrimitive)?.booleanOrNull?.let { setting(id, path, if (it) "1" else "0") }
        }
        val statusIcons = "surfaces.other.statusBar.icons"
        when (design.at(statusIcons).text()) {
            "light" -> setting("other_bar_font_color", statusIcons, "0")
            "dark" -> setting("other_bar_font_color", statusIcons, "1")
        }
        for ((prefix, surface) in KmeerSlots.backgrounds) {
            val path = "surfaces.$surface.background"
            val background = design.at(path) ?: continue
            val layers = background.obj()?.get("layers") as? JsonArray
            val values = layers?.mapIndexed { i, item -> "$path.layers[$i]" to item } ?: listOf(path to background)
            for ((layerPath, layer) in values) {
                val obj = layer.obj()
                val z = (obj?.get("z") as? JsonPrimitive)?.intOrNull
                val video = obj?.get("type").text() == "video"
                val slot = when {
                    video && prefix != "other" -> "${prefix}_anim_bg"
                    obj?.get("particles").obj()?.get("mode").text() == "kmeer" && prefix != "other" -> "${prefix}_float_img"
                    z != null && z >= 20 -> KmeerSlots.foregrounds[prefix]?.getOrNull(z - 20)
                    obj?.get("foreground") != null -> KmeerSlots.foregrounds[prefix]?.firstOrNull()
                    z == null || z == 0 -> "${prefix}_main_bg_1"
                    else -> null
                }
                val ref = obj?.get("src") ?: layer
                val refPath = if (obj?.containsKey("src") == true) "$layerPath.src" else layerPath
                if (slot != null && slot !in resources && media(slot, refPath, ref, if (video) MediaKind.VIDEO else MediaKind.IMAGE)) {
                    if (obj != null) {
                        consumed += listOf("$layerPath.type", "$layerPath.z", "$layerPath.foreground")
                        val mode = (if (video) 1..12 else 0..4).firstOrNull { mode ->
                            val fields = if (video) KmeerValues.videoMode(mode) else KmeerValues.staticMode(mode)
                            val specified = fields.filterKeys { it in obj }
                            specified.isNotEmpty() && specified.all { (key, value) -> obj[key] == value }
                        }
                        if (mode != null && (slot.endsWith("_anim_bg") || slot.endsWith("_main_bg_1"))) {
                            val fields = if (video) KmeerValues.videoMode(mode) else KmeerValues.staticMode(mode)
                            settings["$slot.mode"] = mode.toString()
                            consumed += fields.keys.map { "$layerPath.$it" }
                        }
                        if (obj["visible"]?.text() != "false") consumed += "$layerPath.visible"
                        val volume = (obj["volumeSwitch"] as? JsonPrimitive)?.intOrNull
                        if (video && volume in 0..1) setting("${slot}_vol", "$layerPath.volumeSwitch", volume.toString())
                    }
                }
            }
            if (layers != null && background.obj()?.get("type").text() == "layers") consumed += "$path.type"
        }
        for (id in KmeerSlots.audioIds) {
            val path = "effects.audio.ring.${id.substringAfter('_')}"
            design.at(path)?.let { media(id, path, it, MediaKind.AUDIO) }
        }
        collectOmissions(design, "")
    }

    private fun color(id: String, path: String, value: JsonElement): Boolean {
        val normal = value.obj()?.get("normal") ?: value
        val color = normal.text()?.let(ThemeColor::parseOrNull) ?: return false
        setting(id, if (normal === value) path else "$path.normal", color.toHex())
        return true
    }

    private fun setting(id: String, path: String, value: String) {
        if (value.isEmpty()) return
        settings.putIfAbsent(id, value)
        consumed += path
    }

    private fun media(id: String, path: String, value: JsonElement?, kind: MediaKind? = MediaKind.IMAGE): Boolean {
        val primitive = value.text()?.takeIf { value is JsonPrimitive && value.isString }
        val refs = value.obj()?.let { it["src"].obj() ?: it } ?: emptyMap()
        val variants = buildMap {
            for (density in KmeerDensity.entries) {
                val ref = refs[density.field].text() ?: (primitive ?: refs["src"].text()).takeIf { density == KmeerDensity.QHD }
                if (ref == null) continue
                val asset = if (source.exists(ref)) stagedAsset(ref) else null
                if (asset == null) {
                    omissions[path] = "找不到素材 $ref"
                    continue
                }
                val format = asset.media()
                if ((kind != null && kind != format?.kind && !(kind == MediaKind.AUDIO && format == Media.MP4)) ||
                    (asset.size > MAX_REALM_VALUE && !id.endsWith("_anim_bg"))) {
                    omissions[path] = "Kmeer 槽位不支持素材 $ref 的格式或大小"
                    continue
                }
                put(density, asset)
                if (primitive != null) consumed += path
                else if (refs["src"] != null) consumed += "$path.src"
                else consumed += "$path.${density.field}"
            }
        }
        if (variants.isEmpty()) return false
        resources.putIfAbsent(id, KmeerResource.fromAssets(variants))
        if (refs["preferred"] != null) omissions["$path.preferred"] = "Kmeer 按设备选择资源分辨率"
        return true
    }

    private fun collectOmissions(value: JsonElement, path: String) {
        if (path in consumed) return
        when (value) {
            is JsonObject -> value.forEach { (key, child) ->
                collectOmissions(child, if (path.isEmpty()) key else "$path.$key")
            }
            is JsonArray -> value.forEachIndexed { n, child -> collectOmissions(child, "$path[$n]") }
            else -> omissions.putIfAbsent(path, "没有对应的 Kmeer 资源 ID 或设置键")
        }
    }
}

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeUnless { it == JsonNull }?.content
private fun JsonElement?.obj(): JsonObject? = this as? JsonObject

/** Icon, audio and registry keys may contain dots in the actual JSON key. */
private fun JsonObject.at(path: String): JsonElement? {
    get(path)?.let { return it }
    for (separator in path.indices.reversed().filter { path[it] == '.' }) {
        val child = get(path.substring(0, separator)).obj() ?: continue
        child.at(path.substring(separator + 1))?.let { return it }
    }
    return null
}

// The SDK limits a single binary value to just under 16 MiB.
internal const val MAX_REALM_VALUE = 0xFFFFF8
