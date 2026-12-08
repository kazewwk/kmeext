package io.github.kazewwk.kmeext.ui.studio

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.manager.api.*
import io.github.kazewwk.kmeext.manager.api.KmeerExportCheck.Status.*
import io.github.kazewwk.kmeext.ui.components.ButtonStyle
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.components.Tone
import io.github.kazewwk.kmeext.ui.components.toneColor
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.Radius
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun KmeerExportSheet(scheme: Scheme, exporter: KmeerExporter, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val checks by produceState<List<KmeerExportCheck>?>(null, exporter, scheme) {
        value = exporter.check(scheme)
    }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var output by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    val filename = remember(scheme.name) {
        val reserved = charArrayOf('/', 92.toChar(), ':', '*', '?', 34.toChar(), '<', '>', '|')
        scheme.name.map { if (it in reserved) '_' else it }.joinToString("").take(96).ifBlank { "Kmeer 主题" } + ".cmo.png"
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            error = null
            progress = 0f
            try {
                exporter.export(scheme, uri) { progress = it.coerceIn(0f, 1f) }.fold({
                    val name = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                        }.getOrNull()
                    }
                    output = uri to (name ?: filename)
                }, { error = it.message ?: "无法导出主题" })
            } finally {
                progress = null
            }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (progress == null) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.m)
            .padding(bottom = Space.l), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                Text("导出为 Kmeer 主题", style = MaterialTheme.typography.titleLarge)
                Text("将保存为 $filename", style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary)
            }
            val finished = output
            val writing = progress
            when {
                finished != null -> {
                    val (uri, name) = finished
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        KmeextButton("分享", onClick = {
                            val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            runCatching { context.startActivity(Intent.createChooser(send, "分享 Kmeer 主题")) }
                                .onFailure { error = "无法分享文件" }
                        })
                        KmeextButton("在文件中查看", style = ButtonStyle.Outline, onClick = {
                            val view = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            runCatching { context.startActivity(view) }.onFailure { error = "无法打开文件" }
                        })
                    }
                }
                writing != null -> {
                    LinearProgressIndicator(progress = { writing }, modifier = Modifier.fillMaxWidth())
                    Text("正在写入主题数据", style = MaterialTheme.typography.bodyMedium)
                }
                else -> {
                    val checklist = checks
                    if (checklist == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Kmeext.colors.accent,
                        trackColor = Kmeext.colors.track)
                    else {
                        ExportSummary(checklist)
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.block)).background(Kmeext.colors.track)) {
                            checklist.forEachIndexed { index, check ->
                                if (index != 0) Divider(inset = 56.dp)
                                ExportCheckRow(check)
                            }
                        }
                        KmeextButton("导出 .cmo.png", modifier = Modifier.fillMaxWidth(),
                            enabled = exporter.canWrite && checklist.none { it.status == FAILED },
                            onClick = { picker.launch(filename) })
                    }
                }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.danger) }
        }
    }
}

@Composable
private fun ExportSummary(checks: List<KmeerExportCheck>) {
    val failed = checks.count { it.status == FAILED }
    val warned = checks.count { it.status == WARNING }
    val passed = checks.size - failed - warned
    val (text, tone) = when {
        failed > 0 -> "$failed 项未通过，修正后才能导出" to Tone.Danger
        warned > 0 -> "$passed 项通过，$warned 项需要留意" to Tone.Warning
        else -> "全部 ${checks.size} 项检查通过" to Tone.Success
    }
    Text(text, style = MaterialTheme.typography.labelLarge, color = toneColor(tone))
}

@Composable
private fun ExportCheckRow(check: KmeerExportCheck) {
    val (icon, label, tone) = when (check.status) {
        PASSED -> Triple(Icons.Outlined.CheckCircle, "通过", Tone.Success)
        WARNING -> Triple(Icons.Outlined.WarningAmber, "留意", Tone.Warning)
        FAILED -> Triple(Icons.Outlined.ErrorOutline, "未通过", Tone.Danger)
    }
    val color = toneColor(tone)
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(horizontal = Space.s, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(color.copy(alpha = if (Kmeext.colors.dark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(check.label, style = MaterialTheme.typography.bodyMedium)
            check.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary) }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}
