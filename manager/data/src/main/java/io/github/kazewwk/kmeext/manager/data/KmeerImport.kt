package io.github.kazewwk.kmeext.manager.data

import android.net.Uri
import io.github.kazewwk.kmeext.kmeer.ConversionReport as CoreReport
import io.github.kazewwk.kmeext.kmeer.KmeerFormatException
import io.github.kazewwk.kmeext.kmeer.KmeerSizeException
import io.github.kazewwk.kmeext.manager.api.KmeerScanEntry
import java.io.IOException
import io.github.kazewwk.kmeext.theme.ThemeKind
import io.github.kazewwk.kmeext.theme.ThemeRepository
import io.github.kazewwk.kmeext.theme.VersionRange
import io.github.kazewwk.kmeext.manager.api.ConversionCategory
import io.github.kazewwk.kmeext.manager.api.ConversionReport
import io.github.kazewwk.kmeext.manager.api.ConversionReportEntry
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.ThemeLibrary
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class ImportStage {
    RECOGNITION, DIRECTORY, CMO, MEDIA, VALIDATION, VERSION_CONFLICT, INSTALLATION, UNREADABLE, TOO_LARGE,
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

internal class UnreadableKmeerSource(cause: Exception) : IOException("无法读取", cause)

fun ImportResult.scanStatus(): KmeerScanEntry.Status = when (this) {
    is ImportResult.Success -> KmeerScanEntry.Status.INSTALLED
    is ImportResult.MissingParent -> KmeerScanEntry.Status.MISSING_PARENT
    is ImportResult.Failure -> when (failure?.stage) {
        ImportStage.UNREADABLE -> KmeerScanEntry.Status.UNREADABLE
        ImportStage.VERSION_CONFLICT -> KmeerScanEntry.Status.CONFLICT
        ImportStage.TOO_LARGE -> KmeerScanEntry.Status.TOO_LARGE
        else -> KmeerScanEntry.Status.DAMAGED
    }
}

internal fun Exception.toImportFailure(): ImportResult.Failure {
    if (this is UnreadableKmeerSource) return importFailure(ImportStage.UNREADABLE, "无法读取", cause?.message.orEmpty())
    if (this is KmeerSizeException) return importFailure(ImportStage.TOO_LARGE, "文件过大", message.orEmpty())
    val kmeer = this as? KmeerFormatException
    val stage = kmeer?.stage
    return importFailure(stage?.let { ImportStage.valueOf(it.name) } ?: ImportStage.INSTALLATION,
        stage?.summary ?: "导入主题失败", message ?: javaClass.simpleName)
}

internal fun CoreReport.toManagerReport(): ConversionReport = toJson().toKmeerReport()

internal fun JsonObject.toKmeerReport(): ConversionReport {
    val counts = objectAt("counts") ?: emptyJson
    val entries = (get("entries") as? JsonArray).orEmpty().mapNotNull { value ->
        val entry = value as? JsonObject ?: return@mapNotNull null
        val id = entry.text("id") ?: return@mapNotNull null
        val status = entry.text("status") ?: return@mapNotNull null
        val category = ConversionCategory.entries.firstOrNull { it.name.equals(status, ignoreCase = true) }
            ?: return@mapNotNull null
        ConversionReportEntry(id, category, entry.text("reason").orEmpty())
    }
    val notes = buildList {
        addAll(strings("notices"))
        if (flag("needsDistributionZip") == true && DISTRIBUTION_ZIP_HINT !in this) add(DISTRIBUTION_ZIP_HINT)
    }
    return ConversionReport(counts.number("mapped")?.toInt() ?: 0, counts.number("ignored")?.toInt() ?: 0,
        counts.number("unmapped")?.toInt() ?: 0, notes, counts.number("base")?.toInt() ?: 0, entries)
}

internal fun ConversionReport.toJson() = buildJsonObject {
    put("mapped", mapped)
    put("base", baseFallback)
    put("ignored", ignored)
    put("unmapped", unmapped)
    put("notes", jsonStrings(notes))
}

internal fun JsonObject.toConversionReport() = ConversionReport(
    number("mapped")?.toInt() ?: 0,
    number("ignored")?.toInt() ?: 0,
    number("unmapped")?.toInt() ?: 0,
    strings("notes"),
    number("base")?.toInt() ?: 0,
)

internal const val KMEER_REPORT = "conversion-report.json"
internal const val KMEER_REIMPORT = "此 Kmeer 主题仍使用旧底包，请重新导入主题发行 ZIP。"

/** Android and desktop decoders can round a sampled dark palette and its masks differently. */
internal fun JsonElement.withoutSampledKmeerColors(): JsonElement {
    val root = this as? JsonObject ?: return this
    val apps = root.objectAt("apps") ?: return this
    return JsonObject(root + ("apps" to JsonObject(apps.mapValues { (_, app) ->
        val style = app as? JsonObject ?: return@mapValues app
        val dark = style.objectAt("dark") ?: return@mapValues style
        val surfaces = dark.objectAt("surfaces") ?: return@mapValues style
        val shared = JsonObject(surfaces.mapValues page@{ (_, value) ->
            val page = value as? JsonObject ?: return@page value
            val special = (page["special"] as? JsonArray)?.map { node ->
                val rule = node as? JsonObject ?: return@map node
                JsonObject(rule - "dim")
            }
            JsonObject((page - "dim") + if (special == null) emptyMap() else mapOf("special" to JsonArray(special)))
        })
        val darkStyle = dark + ("surfaces" to shared)
        val tokens = dark.objectAt("tokens")
        val colors = tokens?.objectAt("color")
        val normalized = if (colors == null) darkStyle else {
            val sampled = setOf("background", "surface", "surfaceVariant", "chrome", "divider")
            darkStyle + ("tokens" to JsonObject(tokens + ("color" to JsonObject(colors - sampled))))
        }
        JsonObject(style + ("dark" to JsonObject(normalized)))
    })))
}

internal fun missingThemeParent(
    repo: ThemeRepository,
    parents: Collection<Pair<String, VersionRange?>>,
): ImportResult.MissingParent? {
    for ((id, version) in parents) {
        if (version != null && repo.find(id, version) == null) return ImportResult.MissingParent(id, version.text)
        if (version == null && repo.find(id)?.manifest?.kind != ThemeKind.BASE) return ImportResult.MissingParent(id, "*")
    }
    return null
}
