package io.github.kazewwk.kmeext.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.Feature
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.LogEntry
import io.github.kazewwk.kmeext.manager.api.PageDiagnostic
import io.github.kazewwk.kmeext.manager.api.Quality
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.EmptyState
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.components.Pill
import io.github.kazewwk.kmeext.ui.components.Tone
import io.github.kazewwk.kmeext.ui.screenPadding
import io.github.kazewwk.kmeext.ui.studio.Choice
import io.github.kazewwk.kmeext.ui.studio.ControlGroup
import io.github.kazewwk.kmeext.ui.studio.SegmentedRow
import io.github.kazewwk.kmeext.ui.studio.SwitchRow
import io.github.kazewwk.kmeext.ui.theme.GlassLevel
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.glass
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val FeatureLabels = mapOf(
    Feature.BACKGROUND to R.string.feature_background,
    Feature.TRANSPARENCY to R.string.feature_transparency,
    Feature.GLASS to R.string.feature_glass,
    Feature.BUBBLE to R.string.feature_bubble,
    Feature.FONT to R.string.feature_font,
    Feature.ICON to R.string.feature_icon,
    Feature.AVATAR to R.string.feature_avatar,
    Feature.PARTICLES to R.string.feature_particles,
    Feature.TRANSITIONS to R.string.feature_transitions,
    Feature.TOUCH to R.string.feature_touch,
)

@Composable
fun SettingsScreen(onOpenLogs: () -> Unit, onOpenLab: () -> Unit = {}) {
    val manager = LocalManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val settings by manager.settings.settings.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val versionName = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    val msgCleared = stringResource(R.string.settings_cache_cleared)
    val msgImported = stringResource(R.string.settings_override_imported)
    val msgFailed = stringResource(R.string.settings_failed)
    val msgCleanup = stringResource(R.string.settings_host_cleanup_sent)
    val msgReset = stringResource(R.string.settings_safe_mode_reset_sent)
    var confirmCleanup by remember { mutableStateOf(false) }

    val overridePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            snackbar.showSnackbar(if (manager.settings.importAdaptationOverride(u).isSuccess) msgImported else msgFailed)
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = screenPadding(top = Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = Space.xxs, vertical = Space.xs))
        }
        item {
            ControlGroup(stringResource(R.string.settings_render), Modifier.widthIn(max = 640.dp)) {
                SegmentedRow(
                    stringResource(R.string.settings_quality),
                    listOf(
                        Choice(Quality.AUTO, stringResource(R.string.quality_auto)), Choice(Quality.HIGH, stringResource(R.string.quality_high)),
                        Choice(Quality.MEDIUM, stringResource(R.string.quality_medium)), Choice(Quality.LOW, stringResource(R.string.quality_low)),
                    ),
                    settings.quality,
                    { q -> scope.launch { manager.settings.update { it.copy(quality = q) } } },
                )
                Divider(inset = 0.dp)
                SegmentedRow(
                    stringResource(R.string.settings_fps),
                    listOf(Choice(30, "30"), Choice(60, "60")),
                    settings.fpsCap,
                    { f -> scope.launch { manager.settings.update { it.copy(fpsCap = f) } } },
                )
                Divider(inset = 0.dp)
                SwitchRow(
                    stringResource(R.string.settings_pause_power_save),
                    settings.pauseOnPowerSave,
                    { v -> scope.launch { manager.settings.update { it.copy(pauseOnPowerSave = v) } } },
                    summary = stringResource(R.string.settings_pause_power_save_summary),
                )
            }
        }
        item {
            ControlGroup(stringResource(R.string.settings_features), Modifier.widthIn(max = 640.dp)) {
                Feature.entries.forEachIndexed { i, f ->
                    if (i > 0) Divider(inset = 0.dp)
                    SwitchRow(
                        stringResource(FeatureLabels.getValue(f)),
                        settings.features[f] != false,
                        { v -> scope.launch { manager.settings.update { it.copy(features = it.features + (f to v)) } } },
                    )
                }
            }
        }
        item {
            ControlGroup(modifier = Modifier.widthIn(max = 640.dp)) {
                ListRow("Kmeer 实验室", onClick = onOpenLab, contentPadding = PaddingValues(vertical = Space.xs),
                    trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = Kmeext.colors.textTertiary) })
            }
        }
        item {
            ControlGroup(stringResource(R.string.settings_adaptation), Modifier.widthIn(max = 640.dp)) {
                ListRow(
                    stringResource(R.string.settings_clear_cache),
                    summary = stringResource(R.string.settings_clear_cache_summary),
                    icon = Icons.Outlined.CleaningServices,
                    onClick = { scope.launch { snackbar.showSnackbar(if (manager.settings.clearAdaptationCache(null).isSuccess) msgCleared else msgFailed) } },
                    contentPadding = PaddingValues(vertical = Space.xs),
                )
                Divider(inset = 48.dp)
                ListRow(
                    stringResource(R.string.settings_import_override),
                    summary = stringResource(R.string.settings_import_override_summary),
                    icon = Icons.Outlined.UploadFile,
                    onClick = { overridePicker.launch(arrayOf("application/json", "*/*")) },
                    contentPadding = PaddingValues(vertical = Space.xs),
                )
            }
        }
        item {
            ControlGroup(stringResource(R.string.settings_diagnostics), Modifier.widthIn(max = 640.dp)) {
                ListRow(
                    stringResource(R.string.host_reset_safe_mode),
                    icon = Icons.Outlined.HealthAndSafety,
                    onClick = {
                        scope.launch {
                            val result = manager.settings.resetSafeMode()
                            snackbar.showSnackbar(if (result.isSuccess) msgReset else msgFailed)
                        }
                    },
                    contentPadding = PaddingValues(vertical = Space.xs),
                )
                Divider(inset = 48.dp)
                ListRow(
                    stringResource(R.string.settings_host_cleanup),
                    summary = stringResource(R.string.settings_host_cleanup_summary),
                    icon = Icons.Outlined.CleaningServices,
                    onClick = { confirmCleanup = true },
                    contentPadding = PaddingValues(vertical = Space.xs),
                )
                Divider(inset = 48.dp)
                ListRow(
                    stringResource(R.string.settings_logs),
                    summary = stringResource(R.string.settings_logs_summary),
                    icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                    onClick = onOpenLogs,
                    contentPadding = PaddingValues(vertical = Space.xs),
                    trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = Kmeext.colors.textTertiary) },
                )
                Divider(inset = 48.dp)
                SwitchRow(
                    stringResource(R.string.settings_verbose),
                    settings.verboseLog,
                    { v -> scope.launch { manager.settings.update { it.copy(verboseLog = v) } } },
                )
                Divider(inset = 48.dp)
                SwitchRow(
                    stringResource(R.string.settings_host_query),
                    settings.hostQueryEnabled,
                    { v -> scope.launch { manager.settings.update { it.copy(hostQueryEnabled = v) } } },
                    summary = stringResource(R.string.settings_host_query_summary),
                )
                if (manager.legacy) {
                    Text(
                        stringResource(R.string.settings_legacy_hma),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(Space.s),
                    )
                }
            }
        }
        item {
            ControlGroup(stringResource(R.string.settings_about), Modifier.widthIn(max = 640.dp)) {
                ListRow("Kmeext", summary = stringResource(R.string.settings_version, versionName), icon = Icons.Outlined.Info, contentPadding = PaddingValues(vertical = Space.xs))
                Divider(inset = 48.dp)
                ListRow(
                    stringResource(R.string.settings_source),
                    summary = "github.com/kazewwk/velum",
                    icon = Icons.Outlined.Code,
                    onClick = { uri.openUri("https://github.com/kazewwk/velum") },
                    contentPadding = PaddingValues(vertical = Space.xs),
                )
                Divider(inset = 48.dp)
                ListRow(
                    stringResource(R.string.settings_licenses),
                    summary = stringResource(R.string.settings_licenses_summary),
                    icon = Icons.Outlined.Gavel,
                    onClick = { uri.openUri("https://github.com/kazewwk/velum/blob/main/NOTICE.md") },
                    contentPadding = PaddingValues(vertical = Space.xs),
                )
            }
        }
    }
    if (confirmCleanup) {
        AlertDialog(
            onDismissRequest = { confirmCleanup = false },
            title = { Text(stringResource(R.string.settings_host_cleanup)) },
            text = { Text(stringResource(R.string.settings_host_cleanup_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmCleanup = false
                    scope.launch {
                        val result = manager.cleanupHosts()
                        snackbar.showSnackbar(if (result.isSuccess) msgCleanup else msgFailed)
                    }
                }) { Text(stringResource(R.string.settings_host_cleanup_action), color = Kmeext.colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCleanup = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}


@Composable
fun LogsScreen(onBack: () -> Unit) {
    val manager = LocalManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf<HostApp?>(null) }
    var entries by remember { mutableStateOf<List<LogEntry>?>(null) }
    val diagnostics by manager.logs.diagnostics.collectAsStateWithLifecycle(initialValue = emptyMap())
    val msgExported = stringResource(R.string.logs_exported)
    var refreshed by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            manager.hosts.queryStatus()
            refreshed++
        }
    }
    LaunchedEffect(filter, refreshed) { entries = manager.logs.recent(filter) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { u ->
        if (u != null) scope.launch { if (manager.logs.export(u).isSuccess) snackbar.showSnackbar(msgExported) }
    }
    val time = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(Space.s), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).glass(Kmeext.colors, CircleShape, GlassLevel.Strong).clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = Kmeext.colors.textPrimary) }
            Text(stringResource(R.string.settings_logs), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(horizontal = Space.s))
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { exporter.launch("kmeext-log.txt") },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.FileDownload, stringResource(R.string.action_export), tint = Kmeext.colors.textPrimary) }
        }
        SegmentedRow(
            null,
            listOf(Choice<HostApp?>(null, stringResource(R.string.library_all)), Choice<HostApp?>(HostApp.QQ, stringResource(R.string.host_qq)), Choice<HostApp?>(HostApp.WECHAT, stringResource(R.string.host_wechat))),
            filter,
            { filter = it },
            Modifier.padding(horizontal = Space.m),
        )
        val list = entries
        val pages = diagnostics.filterKeys { filter == null || it == filter }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            if (pages.isNotEmpty()) {
                item { Text(stringResource(R.string.logs_current_page), style = MaterialTheme.typography.titleMedium) }
                for ((app, page) in pages) {
                    item(key = app.packageName) { PageDiagnosticCard(app, page) }
                }
            }
            if (list != null && list.isEmpty()) {
                item {
                    EmptyState(Icons.AutoMirrored.Outlined.ReceiptLong, stringResource(R.string.logs_empty_title),
                        stringResource(R.string.logs_empty_body))
                }
            }
            items(list.orEmpty()) { e ->
                Column(Modifier.fillMaxWidth().glass(Kmeext.colors, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(Space.s), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Pill(e.level.name, tone = when (e.level) {
                            LogEntry.Level.ERROR -> Tone.Danger
                            LogEntry.Level.WARN -> Tone.Warning
                            LogEntry.Level.INFO -> Tone.Accent
                            LogEntry.Level.DEBUG -> Tone.Neutral
                        })
                        Text(e.tag, style = MaterialTheme.typography.labelMedium)
                        Text(e.app?.let { if (it == HostApp.QQ) "QQ" else "微信" } ?: "", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        Text(time.format(Date(e.atMillis)), style = MaterialTheme.typography.labelSmall)
                    }
                    Text(e.message, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = Kmeext.colors.textPrimary))
                }
            }
        }
    }
}

@Composable
private fun PageDiagnosticCard(host: HostApp, diagnostic: PageDiagnostic) {
    val colors = Kmeext.colors
    val hostName = stringResource(if (host == HostApp.QQ) R.string.host_qq else R.string.host_wechat)
    val mode = diagnostic.snapshotView?.name?.lowercase(Locale.ROOT) ?: stringResource(R.string.logs_no_snapshot)
    Column(
        Modifier.fillMaxWidth().glass(colors, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(Space.s),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.logs_page_details, hostName, diagnostic.page, mode),
            style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
        if (!diagnostic.foreground) {
            Text(stringResource(R.string.logs_last_foreground), style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary)
        }
        for (pair in diagnostic.layers.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                for (layer in pair) {
                    val name = when (layer.key) {
                        "overlay" -> stringResource(R.string.logs_layer_overlay)
                        "background" -> stringResource(R.string.logs_layer_background)
                        "wallpaper" -> stringResource(R.string.logs_layer_wallpaper)
                        "particles" -> stringResource(R.string.logs_layer_particles)
                        "decorations" -> stringResource(R.string.logs_layer_decorations)
                        "touch" -> stringResource(R.string.logs_layer_touch)
                        else -> layer.key
                    }
                    val state = if (layer.mounted) stringResource(R.string.logs_layer_dimensions, layer.width, layer.height)
                        else stringResource(R.string.logs_layer_unmounted)
                    Text("$name · $state", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                }
            }
        }
        if (diagnostic.skippedStyles.isNotEmpty()) {
            Text(stringResource(R.string.logs_skipped_styles), style = MaterialTheme.typography.labelMedium, color = colors.textPrimary)
            for (reason in diagnostic.skippedStyles) {
                Text(reason, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
    }
}
