package io.github.kazewwk.velum.manager.data

import io.github.kazewwk.velum.kmeer.ConversionReport as CoreReport
import io.github.kazewwk.velum.kmeer.ConversionStatus
import io.github.kazewwk.velum.manager.api.ConversionReport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

enum class ImportStage {
    RECOGNITION, DIRECTORY, CMO, MEDIA, VALIDATION, VERSION_CONFLICT, INSTALLATION,
}

data class ImportFailure(val stage: ImportStage, val summary: String, val detail: String)

internal fun prepareKmeerTheme(output: File, report: CoreReport, hasBase: (String) -> Boolean): ConversionReport {
    val manifestFile = File(output, "manifest.json")
    val manifest = checkNotNull(manifestFile.readJson())
    val parent = checkNotNull(manifest.objectAt("extends")?.text("id"))
    val suggestionsFile = File(output, "mix-suggestions.json")
    val notes = buildList {
        if (parent == DEFAULT_THEME) {
            add("Kmeer 宿主模块缺失或无法识别，已继承 $DEFAULT_THEME。")
        } else if (!hasBase(parent)) {
            manifestFile.writeJson(JsonObject(manifest + ("extends" to buildJsonObject {
                put("id", DEFAULT_THEME)
                put("version", "*")
            })))
            add("未安装 Kmeer 兼容底包 $parent，已改为继承 $DEFAULT_THEME。")
        }
        val suggestions = suggestionsFile.readJson()
        val hostModule = suggestions?.text("hostModule")
        val overrides = suggestions?.get("hostOverrides") as? JsonArray
        val sections = mapOf("main" to "主页", "chat" to "聊天", "drawer" to "侧栏")
        for (entry in overrides.orEmpty()) {
            val override = entry as JsonObject
            val section = sections.getValue(checkNotNull(override.text("surface")))
            val base = override.text("theme")
            val module = override.text("hostModule")
            if (base != parent || (base == DEFAULT_THEME && module != hostModule)) {
                if (base == DEFAULT_THEME) {
                    add("混搭建议：${section}指定了 $module，但该模块没有对应的 Kmeer 兼容底包。")
                } else {
                    add("混搭建议：在方案的${section}分区使用 $base（Kmeer 模块 $module）。")
                }
            }
        }
    }
    if (suggestionsFile.exists()) check(suggestionsFile.delete())
    val converted = report.copy(notices = notes)
    if (notes.isNotEmpty()) File(output, "conversion-report.json").writeJson(converted.toJson())
    return converted.toManagerReport()
}

internal fun CoreReport.toManagerReport(): ConversionReport {
    val counts = counts
    val notes = buildList {
        addAll(notices)
        for ((status, label) in listOf(ConversionStatus.IGNORED to "已忽略的条目", ConversionStatus.UNMAPPED to "暂未映射的条目")) {
            val examples = entries.asSequence().filter { it.status == status }.take(5).joinToString("、") { it.id }
            if (examples.isNotEmpty()) add("${label}示例：$examples")
        }
    }
    return ConversionReport(counts.getValue(ConversionStatus.MAPPED), counts.getValue(ConversionStatus.IGNORED),
        counts.getValue(ConversionStatus.UNMAPPED), notes)
}

internal fun ConversionReport.toJson() = buildJsonObject {
    put("mapped", mapped)
    put("ignored", ignored)
    put("unmapped", unmapped)
    put("notes", jsonStrings(notes))
}

internal fun JsonObject.toConversionReport() = ConversionReport(
    number("mapped")?.toInt() ?: 0,
    number("ignored")?.toInt() ?: 0,
    number("unmapped")?.toInt() ?: 0,
    strings("notes"),
)
