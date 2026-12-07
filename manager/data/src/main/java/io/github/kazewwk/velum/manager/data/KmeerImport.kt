package io.github.kazewwk.velum.manager.data

import android.net.Uri
import io.github.kazewwk.velum.kmeer.ConversionReport as CoreReport
import io.github.kazewwk.velum.kmeer.KmeerFormatException
import io.github.kazewwk.velum.manager.api.ConversionReport
import io.github.kazewwk.velum.manager.api.ImportResult
import io.github.kazewwk.velum.manager.api.ThemeLibrary
import io.github.kazewwk.velum.manager.api.ValidationIssue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class ImportStage {
    RECOGNITION, DIRECTORY, CMO, MEDIA, VALIDATION, VERSION_CONFLICT, INSTALLATION,
}

data class ImportFailure(val stage: ImportStage, val summary: String, val detail: String)

private const val STAGE_PREFIX = "import:"
private const val DISTRIBUTION_ZIP_HINT = "请导入主题发行 ZIP 以获得完整素材"

val ImportResult.Failure.failure: ImportFailure?
    get() {
        val issue = issues.firstOrNull { it.location.startsWith(STAGE_PREFIX) } ?: return null
        val stage = ImportStage.entries.firstOrNull { it.name == issue.location.removePrefix(STAGE_PREFIX) }
            ?: return null
        return ImportFailure(stage, message, issue.message)
    }

val ConversionReport.needsDistributionZip: Boolean get() = DISTRIBUTION_ZIP_HINT in notes

/** The same-version conflict must be explicitly confirmed by the caller. */
suspend fun ThemeLibrary.replaceKmeerLibrary(source: Uri, onProgress: (Float) -> Unit = {}): ImportResult =
    if (this is DefaultThemeLibrary) importKmeerLibrary(source, onProgress, replaceSameVersion = true)
    else importFailure(ImportStage.INSTALLATION, "当前主题库不支持替换 Kmeer 底包", "")

internal fun importFailure(
    stage: ImportStage, summary: String, detail: String, issues: List<ValidationIssue> = emptyList(),
): ImportResult.Failure = ImportResult.Failure(
    summary, listOf(ValidationIssue(ValidationIssue.Severity.ERROR, "$STAGE_PREFIX${stage.name}", detail)) + issues,
)

internal fun Exception.toImportFailure(): ImportResult.Failure {
    val kmeer = this as? KmeerFormatException
    val stage = kmeer?.stage
    return importFailure(stage?.let { ImportStage.valueOf(it.name) } ?: ImportStage.INSTALLATION,
        stage?.summary ?: "导入主题失败", message ?: javaClass.simpleName)
}

internal fun CoreReport.toManagerReport(): ConversionReport = toJson().toKmeerReport()

internal fun JsonObject.toKmeerReport(): ConversionReport {
    val counts = objectAt("counts") ?: emptyJson
    val notes = buildList {
        addAll(strings("notices"))
        if (flag("needsDistributionZip") == true && DISTRIBUTION_ZIP_HINT !in this) add(DISTRIBUTION_ZIP_HINT)
        val entries = (get("entries") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        for ((status, label) in listOf("ignored" to "已忽略的条目", "unmapped" to "暂未映射的条目")) {
            val examples = entries.asSequence().filter { it.text("status") == status }
                .mapNotNull { it.text("id") }.take(5).joinToString("、")
            if (examples.isNotEmpty()) add("${label}示例：$examples")
        }
    }
    return ConversionReport(counts.number("mapped")?.toInt() ?: 0, counts.number("ignored")?.toInt() ?: 0,
        counts.number("unmapped")?.toInt() ?: 0, notes)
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

internal const val KMEER_REPORT = "conversion-report.json"
internal const val KMEER_REIMPORT = "此 Kmeer 主题仍使用旧底包，请重新导入主题发行 ZIP。"
