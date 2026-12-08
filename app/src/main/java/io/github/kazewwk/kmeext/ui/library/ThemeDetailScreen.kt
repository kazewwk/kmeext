package io.github.kazewwk.kmeext.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.ConversionCategory
import io.github.kazewwk.kmeext.manager.api.ConversionReport
import io.github.kazewwk.kmeext.manager.api.ConversionReportEntry
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.ThemeDetails
import io.github.kazewwk.kmeext.manager.api.ThemeKind
import io.github.kazewwk.kmeext.manager.api.ThemeSummary
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.ButtonStyle
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.EmptyState
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.components.Pill
import io.github.kazewwk.kmeext.ui.components.SectionHeader
import io.github.kazewwk.kmeext.ui.components.Skeleton
import io.github.kazewwk.kmeext.ui.components.Tone
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.components.scrollEdgeFade
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.theme.GlassLevel
import io.github.kazewwk.kmeext.ui.theme.Radius
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.glass
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun ThemeDetailScreen(
    themeId: String,
    onBack: () -> Unit,
    onOpenStudio: () -> Unit,
    onOpenKmeerImport: () -> Unit,
) {
    val manager = LocalManager.current
    val themes by manager.themes.themes.collectAsStateWithLifecycle()
    val details by produceState<ThemeDetails?>(null, themeId, themes) { value = manager.themes.details(themeId) }
    val loaded = details
    val scroll = rememberScrollState()

    Box(Modifier.fillMaxSize()) {
        when {
            loaded == null && themes.none { it.id == themeId } -> EmptyState(
                icon = Icons.Outlined.Layers,
                title = stringResource(R.string.detail_missing_title),
                body = stringResource(R.string.detail_missing_body),
                action = stringResource(R.string.action_back),
                onAction = onBack,
                modifier = Modifier.align(Alignment.Center),
            )
            loaded == null -> DetailSkeleton()
            else -> DetailContent(loaded, themes, scroll, onBack, onOpenStudio, onOpenKmeerImport)
        }
        BackButton(onBack, Modifier.statusBarsPadding().padding(Space.s))
    }
}

@Composable
internal fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Kmeext.colors
    Box(
        modifier
            .size(48.dp)
            .glass(colors, CircleShape, GlassLevel.Strong)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.action_back), onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = colors.textPrimary)
    }
}

@Composable
private fun DetailSkeleton() {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Spacer(Modifier.height(56.dp))
        Skeleton(Modifier.fillMaxWidth().aspectRatio(4f / 3f), RoundedCornerShape(24.dp))
        Skeleton(Modifier.width(180.dp).height(28.dp))
        Skeleton(Modifier.fillMaxWidth().height(96.dp), RoundedCornerShape(24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    details: ThemeDetails,
    themes: List<ThemeSummary>,
    scroll: ScrollState,
    onBack: () -> Unit,
    onOpenStudio: () -> Unit,
    onOpenKmeerImport: () -> Unit,
) {
    val manager = LocalManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val scheme by manager.scheme.active.collectAsStateWithLifecycle()
    val theme = details.summary
    val inUse = scheme.baseId == theme.id || scheme.layers.any { it.themeId == theme.id }
    val inMix = scheme.layers.any { it.themeId == theme.id }
    var confirmDelete by remember { mutableStateOf(false) }

    val msgUsing = stringResource(R.string.detail_now_using, theme.name)
    val msgMixed = stringResource(R.string.detail_added_to_mix, theme.name)
    val msgExported = stringResource(R.string.detail_exported)
    val msgDeleteFailed = stringResource(R.string.detail_delete_failed)

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val r = manager.themes.export(theme.id, uri)
            snackbar.showSnackbar(if (r.isSuccess) msgExported else r.exceptionOrNull()?.message.orEmpty())
        }
    }

    val headerHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp
    Column(
        Modifier.fillMaxSize()
            .scrollEdgeFade(progress = { (scroll.value / 360f).coerceIn(0f, 1f) }, height = headerHeight)
            .verticalScroll(scroll).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().aspectRatio(4f / 3.4f)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            ThemeCover(theme, Modifier.fillMaxSize())
        }
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = Space.m).padding(top = 0.dp, bottom = Space.xxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                    Pill(stringResource(if (theme.kind == ThemeKind.BASE) R.string.library_base_single else R.string.library_sub_single), tone = Tone.Accent)
                    if (inUse) Pill(stringResource(R.string.library_in_use), tone = Tone.Success, icon = Icons.Rounded.Check)
                    if (theme.builtIn) Pill(stringResource(R.string.detail_builtin))
                    OriginBadge(theme.origin)
                }
                Text(theme.name, style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(R.string.detail_byline, theme.author ?: "—", theme.version, formatSize(theme.sizeBytes)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                KmeextButton(
                    stringResource(if (inUse) R.string.detail_edit_in_studio else R.string.action_use),
                    onClick = {
                        if (inUse) onOpenStudio() else scope.launch {
                            if (manager.scheme.useTheme(theme.id).isSuccess) snackbar.showSnackbar(msgUsing)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                if (theme.kind == ThemeKind.SUB) {
                    KmeextButton(
                        stringResource(R.string.action_add_to_mix),
                        onClick = {
                            scope.launch {
                                manager.scheme.update { s -> s.copy(layers = s.layers + MixLayer(theme.id), updatedAtMillis = System.currentTimeMillis()) }
                                snackbar.showSnackbar(msgMixed)
                            }
                        },
                        style = ButtonStyle.Tonal,
                        enabled = !inMix,
                        icon = Icons.Outlined.Layers,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            details.baseStatus(themes)?.let { status ->
                BaseStatusCard(status, onOpenKmeerImport)
            }

            details.description?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = Kmeext.colors.textSecondary)
            }

            if (theme.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    theme.tags.forEach { Pill("# $it") }
                }
            }

            if (details.chain.size > 1) {
                SectionHeader(stringResource(R.string.detail_chain))
                GlassCard(Modifier.fillMaxWidth()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs), itemVerticalAlignment = Alignment.CenterVertically) {
                        details.chain.forEachIndexed { i, t ->
                            if (i > 0) Icon(Icons.Rounded.ArrowForward, null, tint = Kmeext.colors.textTertiary, modifier = Modifier.size(16.dp))
                            Pill(t.name, tone = if (t.id == theme.id) Tone.Accent else Tone.Neutral)
                        }
                    }
                }
            }

            details.conversion?.let { c ->
                SectionHeader(stringResource(R.string.detail_conversion))
                ConversionCard(c)
            }

            if (details.issues.isNotEmpty()) {
                SectionHeader(stringResource(R.string.detail_issues))
                GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = Space.xxs)) {
                    details.issues.forEachIndexed { i, issue ->
                        if (i > 0) Divider(inset = 64.dp)
                        ListRow(
                            title = issue.message,
                            summary = issue.location,
                            icon = Icons.Outlined.WarningAmber,
                            iconTint = if (issue.severity == ValidationIssue.Severity.ERROR) Kmeext.colors.danger else Kmeext.colors.warning,
                        )
                    }
                }
            }

            SectionHeader(stringResource(R.string.detail_info))
            GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = Space.xxs)) {
                InfoRow(stringResource(R.string.detail_id), theme.id)
                Divider()
                InfoRow(stringResource(R.string.detail_license), details.license ?: "—")
                Divider()
                InfoRow(stringResource(R.string.detail_targets), theme.targets.joinToString(" · ") { if (it.name == "QQ") "QQ" else "微信" })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                KmeextButton(
                    stringResource(R.string.action_export),
                    onClick = { exporter.launch("${theme.id}-${theme.version}.kxtheme") },
                    style = ButtonStyle.Outline,
                    icon = Icons.Outlined.FileUpload,
                    modifier = Modifier.weight(1f),
                )
                if (!theme.builtIn) {
                    KmeextButton(
                        stringResource(R.string.action_delete),
                        onClick = { confirmDelete = true },
                        style = ButtonStyle.Danger,
                        icon = Icons.Outlined.Delete,
                        enabled = !inUse,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.detail_delete_title, theme.name)) },
            text = { Text(stringResource(R.string.detail_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        val r = manager.themes.delete(theme.id)
                        if (r.isSuccess) onBack() else snackbar.showSnackbar(r.exceptionOrNull()?.message ?: msgDeleteFailed)
                    }
                }) { Text(stringResource(R.string.action_delete), color = Kmeext.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

internal data class ThemeBaseStatus(val name: String, val state: State) {
    enum class State { BUILT_IN, INSTALLED, MISSING }
}

private data class ReportRow(val category: ConversionCategory, val label: Int, val description: Int, val count: Int)

@Composable
private fun ConversionCard(report: ConversionReport) {
    val rows = listOf(
        ReportRow(ConversionCategory.MAPPED, R.string.report_mapped, R.string.report_mapped_desc, report.mapped),
        ReportRow(ConversionCategory.BASE, R.string.report_base, R.string.report_base_desc, report.baseFallback),
        ReportRow(ConversionCategory.IGNORED, R.string.report_ignored, R.string.report_ignored_desc, report.ignored),
        ReportRow(ConversionCategory.UNMAPPED, R.string.report_unmapped, R.string.report_unmapped_desc, report.unmapped),
    )
    val total = rows.sumOf { it.count }.coerceAtLeast(1)
    GlassCard(Modifier.fillMaxWidth()) {
        ReportBar(rows, total)
        rows.forEachIndexed { index, row ->
            if (index > 0) Divider(inset = 0.dp)
            val reasons = remember(report, row.category) {
                report.entries.filter { it.category == row.category }.distinct()
            }
            val canExpand = reasons.isNotEmpty() &&
                row.category in setOf(ConversionCategory.IGNORED, ConversionCategory.UNMAPPED)
            ReportCategory(row, reasons.takeIf { canExpand }.orEmpty())
        }
        if (report.notes.isNotEmpty()) {
            Divider(inset = 0.dp)
            Column(Modifier.padding(vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                report.notes.take(8).forEach { note ->
                    Text(note, style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary)
                }
            }
        }
    }
}

/** One proportional bar so the four counts read as parts of the same whole. */
@Composable
private fun ReportBar(rows: List<ReportRow>, total: Int) {
    Row(
        Modifier.fillMaxWidth().padding(top = Space.xs, bottom = Space.s).height(6.dp).clip(CircleShape)
            .background(Kmeext.colors.track),
    ) {
        rows.filter { it.count > 0 }.forEach { row ->
            Box(Modifier.weight(row.count.toFloat() / total).fillMaxSize().background(row.category.tint()))
        }
    }
}

@Composable
private fun ConversionCategory.tint(): Color = when (this) {
    ConversionCategory.MAPPED -> Kmeext.colors.success
    ConversionCategory.BASE -> Kmeext.colors.accent
    ConversionCategory.IGNORED -> Kmeext.colors.textTertiary
    ConversionCategory.UNMAPPED -> Kmeext.colors.warning
}

@Composable
private fun ReportCategory(row: ReportRow, reasons: List<ConversionReportEntry>) {
    var expanded by rememberSaveable(row.category) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = Space.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(row.category.tint()))
            Spacer(Modifier.width(Space.s))
            Column(Modifier.weight(1f)) {
                Text(stringResource(row.label), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(row.description), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(Space.s))
            Text(
                row.count.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = if (row.category == ConversionCategory.UNMAPPED && row.count > 0) Kmeext.colors.warning
                else Kmeext.colors.textPrimary,
            )
        }
        if (reasons.isNotEmpty()) {
            Row(
                Modifier.padding(start = 20.dp, top = Space.xxs).heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.control))
                    .clickable(role = Role.Button) { expanded = !expanded }.padding(horizontal = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) stringResource(R.string.report_hide_reasons)
                    else stringResource(R.string.report_show_reasons, reasons.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = Kmeext.colors.accent,
                )
                Spacer(Modifier.width(Space.xxs))
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = Kmeext.colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (expanded) {
                Column(
                    Modifier.padding(start = 20.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                        .background(Kmeext.colors.track).padding(horizontal = Space.s, vertical = Space.xs),
                ) {
                    reasons.forEachIndexed { i, entry ->
                        if (i > 0) Divider(inset = 0.dp)
                        Column(Modifier.padding(vertical = Space.xs)) {
                            Text(entry.id, style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace))
                            Text(entry.reason, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/** Older imports can still extend Kmeext after Kmeer conversion fell back to the default base. */
private val LegacyKmeerBase = Regex("未安装 Kmeer 兼容底包 (kmeer\\.compat\\.[a-z0-9._-]+)")

internal fun ThemeDetails.baseStatus(themes: List<ThemeSummary>): ThemeBaseStatus? {
    val originalBase = conversion?.notes.orEmpty().firstNotNullOfOrNull {
        LegacyKmeerBase.find(it)?.groupValues?.get(1)
    }
    val available = chain + themes
    val missingBase = originalBase?.takeUnless { id -> available.any { it.id == id } }
    val parentId = missingBase ?: summary.parentId ?: return null
    val parent = available.firstOrNull { it.id == parentId }
    return ThemeBaseStatus(
        parent?.name ?: parentId,
        when (parent?.builtIn) {
            true -> ThemeBaseStatus.State.BUILT_IN
            false -> ThemeBaseStatus.State.INSTALLED
            null -> ThemeBaseStatus.State.MISSING
        },
    )
}

@Composable
private fun BaseStatusCard(status: ThemeBaseStatus, onOpenKmeerImport: () -> Unit) {
    val label = when (status.state) {
        ThemeBaseStatus.State.BUILT_IN -> R.string.detail_base_builtin
        ThemeBaseStatus.State.INSTALLED -> R.string.detail_base_installed
        ThemeBaseStatus.State.MISSING -> R.string.detail_base_missing
    }
    SectionHeader(stringResource(R.string.library_base_single))
    GlassCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(status.name, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.textSecondary)
            if (status.state == ThemeBaseStatus.State.MISSING) {
                KmeextButton(stringResource(R.string.import_kmeer_library), onOpenKmeerImport, style = ButtonStyle.Outline)
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.textSecondary, modifier = Modifier.width(88.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1_000.0)
    else -> "$bytes B"
}
