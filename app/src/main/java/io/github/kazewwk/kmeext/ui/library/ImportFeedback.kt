package io.github.kazewwk.kmeext.ui.library

import android.content.ClipData
import android.content.ClipboardManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.ThemeLibrary
import io.github.kazewwk.kmeext.manager.data.ImportFailure
import io.github.kazewwk.kmeext.manager.data.ImportStage
import io.github.kazewwk.kmeext.manager.data.failure
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

internal fun ImportResult.Failure.diagnostic(defaultSummary: String, directorySummary: String): ImportFailure {
    val diagnostic = failure
    val detail = buildList {
        add(diagnostic?.detail?.takeIf { it.isNotBlank() } ?: message)
        val stageLocation = diagnostic?.let { "import:${it.stage.name}" }
        for (issue in issues) {
            if (issue.location != stageLocation) add("${issue.location}\n${issue.message}")
        }
    }.joinToString("\n\n")
    if (diagnostic != null) return diagnostic.copy(detail = detail)

    val legacyDirectoryError = "MalformedInputException" in message
    return ImportFailure(
        if (legacyDirectoryError) ImportStage.DIRECTORY else ImportStage.INSTALLATION,
        if (legacyDirectoryError) directorySummary
        else message.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() } ?: defaultSummary,
        detail,
    )
}

@StringRes
private fun ImportStage.title() = when (this) {
    ImportStage.RECOGNITION -> R.string.import_stage_recognition
    ImportStage.DIRECTORY -> R.string.import_stage_directory
    ImportStage.CMO -> R.string.import_stage_cmo
    ImportStage.MEDIA -> R.string.import_stage_media
    ImportStage.VALIDATION -> R.string.import_stage_validation
    ImportStage.VERSION_CONFLICT -> R.string.import_stage_conflict
    ImportStage.INSTALLATION -> R.string.import_stage_installation
    ImportStage.UNREADABLE -> R.string.import_stage_unreadable
    ImportStage.TOO_LARGE -> R.string.import_stage_too_large
}

@Composable
internal fun ImportFailureDialog(failure: ImportFailure, onDismiss: () -> Unit) {
    var expanded by rememberSaveable(failure) { mutableStateOf(false) }
    val title = stringResource(failure.stage.title())
    val copyLabel = stringResource(R.string.import_copy_error)
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(failure.summary, style = MaterialTheme.typography.bodyMedium)
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(Space.xxs))
                    Text(stringResource(if (expanded) R.string.import_hide_detail else R.string.import_show_detail))
                }
                if (expanded) {
                    SelectionContainer {
                        Text(
                            failure.detail,
                            Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { clipboard.setPrimaryClip(ClipData.newPlainText(copyLabel, "$title\n${failure.summary}\n\n${failure.detail}")) },
                modifier = Modifier.sizeIn(minHeight = 48.dp),
            ) { Text(copyLabel, color = MaterialTheme.colorScheme.onSurface) }
        },
        dismissButton = {
            TextButton(onDismiss, Modifier.sizeIn(minHeight = 48.dp)) {
                Text(stringResource(R.string.action_close), color = MaterialTheme.colorScheme.onSurface)
            }
        },
    )
}

/** The conversion report retains the individual missing entries and the single-file ZIP hint. */
internal suspend fun ThemeLibrary.missingLooseMedia(themeId: String, singleFile: Boolean): Int = withContext(Dispatchers.IO) {
    val report = runCatching {
        openImage(ImageRef.ThemeAsset(themeId, "conversion-report.json"))?.use {
            ThemeJson.parseObject(it.readBytes(), "conversion-report.json")
        }
    }.getOrNull() ?: return@withContext 0
    countMissingLooseMedia(report, singleFile)
}

internal fun countMissingLooseMedia(report: JsonObject, singleFile: Boolean): Int {
    if (!singleFile && (report["needsDistributionZip"] as? JsonPrimitive)?.booleanOrNull != true) return 0
    val reasonPrefix = "No matching embedded or uniquely named loose media"
    return (report["entries"] as? JsonArray).orEmpty().mapIndexedNotNull { index, entry ->
        val row = entry as? JsonObject ?: return@mapIndexedNotNull null
        val status = (row["status"] as? JsonPrimitive)?.contentOrNull
        val reason = (row["reason"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (status !in setOf("unmapped", "base")) return@mapIndexedNotNull null
        if (reason.startsWith("发行样本缺少所引用的素材文件 ")) {
            return@mapIndexedNotNull reason.removePrefix("发行样本缺少所引用的素材文件 ").substringBefore("，")
        }
        if (!reason.startsWith(reasonPrefix)) return@mapIndexedNotNull null
        reason.removePrefix(reasonPrefix).substringBefore("; inherits").trim()
            .takeIf { it.startsWith("for ") && it != "for" }?.removePrefix("for ")?.lowercase() ?: index
    }.distinct().size
}
