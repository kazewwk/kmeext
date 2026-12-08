package io.github.kazewwk.kmeext.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.FrameworkState
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.HostState
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.manager.api.SafeModeState
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.ButtonStyle
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.components.Pill
import io.github.kazewwk.kmeext.ui.components.ProgressRing
import io.github.kazewwk.kmeext.ui.components.SectionHeader
import io.github.kazewwk.kmeext.ui.components.TextAction
import io.github.kazewwk.kmeext.ui.components.Tone
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.preview.MiniPreview
import io.github.kazewwk.kmeext.ui.screenPadding
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(onOpenStudio: () -> Unit, onOpenLibrary: () -> Unit, onOpenLogs: () -> Unit) {
    val manager = LocalManager.current
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { manager.hosts.queryStatus() } }
    val scopeCleared by manager.frameworkScopeCleared.collectAsStateWithLifecycle()
    val framework by manager.framework.state.collectAsStateWithLifecycle()
    val hosts by manager.hosts.hosts.collectAsStateWithLifecycle()
    val settings by manager.settings.settings.collectAsStateWithLifecycle()
    val scheme by manager.scheme.active.collectAsStateWithLifecycle()
    val publish by manager.scheme.publish.collectAsStateWithLifecycle()
    val themes by manager.themes.themes.collectAsStateWithLifecycle()

    val baseName = themes.firstOrNull { it.id == scheme.baseId }?.name ?: scheme.baseId
    val alerts = hosts.flatMap { host -> hostAlerts(host) }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = screenPadding(top = Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item { Header(framework) }
        if (scopeCleared) {
            item { ScopeRecoveryCard(Modifier.widthIn(max = 640.dp)) }
        } else if (framework is FrameworkState.Inactive) {
            item { InactiveGuide(Modifier.widthIn(max = 640.dp)) }
        }
        item {
            SchemeCard(
                name = scheme.name,
                baseName = baseName,
                publish = if (scopeCleared && publish is PublishState.Published) PublishState.Idle else publish,
                onEdit = onOpenStudio,
                onSwitch = onOpenLibrary,
                modifier = Modifier.widthIn(max = 640.dp),
            )
        }
        item {
            Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SectionHeader(stringResource(R.string.home_hosts), Modifier.weight(1f))
                    if (settings.hostQueryEnabled) {
                        TextAction(stringResource(R.string.home_view_logs), onOpenLogs, tone = Tone.Neutral)
                    }
                }
                if (hosts.any { it.installed && it.inScope && it.lastSeenMillis == null }) {
                    Text(
                        stringResource(R.string.host_no_report),
                        modifier = Modifier.padding(horizontal = Space.xxs),
                        style = MaterialTheme.typography.bodySmall,
                        color = Kmeext.colors.textSecondary,
                    )
                }
            }
        }
        items(hosts.size) { i -> HostCard(hosts[i], Modifier.widthIn(max = 640.dp)) }
        if (alerts.isNotEmpty()) {
            item {
                SectionHeader(
                    stringResource(R.string.home_alerts),
                    Modifier.widthIn(max = 640.dp),
                    action = if (!settings.hostQueryEnabled) stringResource(R.string.home_view_logs) else null,
                    onAction = onOpenLogs,
                )
            }
            item {
                GlassCard(Modifier.widthIn(max = 640.dp).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Space.xxs)) {
                    alerts.forEachIndexed { index, alert ->
                        if (index > 0) Divider(inset = 64.dp)
                        ListRow(
                            title = alert.title,
                            summary = alert.body,
                            icon = alert.icon,
                            iconTint = alert.tint(),
                            onClick = onOpenLogs,
                            trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = Kmeext.colors.textTertiary) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(framework: FrameworkState) {
    Row(
        Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = Space.xxs, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Kmeext", style = MaterialTheme.typography.displaySmall)
            Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.bodySmall)
        }
        when (framework) {
            is FrameworkState.Active -> Pill(
                stringResource(R.string.framework_active, framework.name, framework.apiVersion),
                tone = Tone.Success,
                dot = true,
            )
            FrameworkState.Inactive -> Pill(stringResource(R.string.framework_inactive), tone = Tone.Warning, dot = true)
            FrameworkState.Checking -> Pill(stringResource(R.string.framework_checking), tone = Tone.Neutral, dot = true)
        }
    }
}

@Composable
private fun InactiveGuide(modifier: Modifier = Modifier) {
    GlassCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Icon(Icons.Outlined.WarningAmber, null, tint = Kmeext.colors.warning, modifier = Modifier.size(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                Text(stringResource(R.string.inactive_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.inactive_body), style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.textSecondary)
            }
        }
    }
}

@Composable
private fun ScopeRecoveryCard(modifier: Modifier = Modifier) {
    val manager = LocalManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val failure = stringResource(R.string.framework_restore_failed)
    var restoring by remember { mutableStateOf(false) }
    GlassCard(modifier.fillMaxWidth()) {
        Text(stringResource(R.string.framework_scope_cleared), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.framework_scope_cleared_body),
            modifier = Modifier.padding(top = Space.xxs),
            style = MaterialTheme.typography.bodyMedium,
            color = Kmeext.colors.textSecondary,
        )
        Spacer(Modifier.height(Space.s))
        KmeextButton(
            stringResource(R.string.framework_restore),
            icon = Icons.Outlined.Refresh,
            loading = restoring,
            onClick = {
                restoring = true
                scope.launch {
                    val result = manager.restoreScopeAndTheme()
                    restoring = false
                    result.exceptionOrNull()?.let { snackbar.showSnackbar(it.message ?: failure) }
                }
            },
        )
    }
}

@Composable
private fun SchemeCard(
    name: String,
    baseName: String,
    publish: PublishState,
    onEdit: () -> Unit,
    onSwitch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(Space.s)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            MiniPreview(
                Modifier
                    .width(112.dp)
                    .aspectRatio(9f / 17f)
                    .clip(RoundedCornerShape(18.dp)),
            )
            Column(Modifier.weight(1f).padding(vertical = Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                Text(stringResource(R.string.home_current_scheme), style = MaterialTheme.typography.labelSmall)
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.home_based_on, baseName), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(Space.xxs))
                PublishLine(publish)
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    KmeextButton(stringResource(R.string.action_edit), onEdit, icon = Icons.Rounded.Edit, modifier = Modifier.weight(1f))
                    KmeextButton(stringResource(R.string.action_switch), onSwitch, style = ButtonStyle.Tonal, icon = Icons.Rounded.SwapHoriz, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PublishLine(publish: PublishState) {
    when (publish) {
        PublishState.Idle -> Pill(stringResource(R.string.publish_idle))
        PublishState.Building -> Pill(stringResource(R.string.publish_building), tone = Tone.Accent, icon = Icons.Outlined.Sync)
        is PublishState.Published -> Pill(stringResource(R.string.publish_done, publish.bundleVersion), tone = Tone.Success, dot = true)
        is PublishState.Failed -> Pill(stringResource(R.string.publish_failed), tone = Tone.Danger, icon = Icons.Outlined.ErrorOutline)
    }
}

@Composable
private fun HostCard(host: HostState, modifier: Modifier = Modifier) {
    val manager = LocalManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val readaptDone = stringResource(R.string.host_readapt_done)
    val readaptFailed = stringResource(R.string.host_readapt_failed)

    GlassCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            HostBadge(host.app)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(host.label ?: hostName(host.app), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (host.installed) stringResource(R.string.host_version, host.versionName.orEmpty(), host.versionCode ?: 0L)
                    else stringResource(R.string.host_not_installed),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (host.installed && host.adaptation.total > 0) {
                ProgressRing(
                    progress = host.adaptation.located.toFloat() / host.adaptation.total,
                    tone = if (host.adaptation.status == Adaptation.Status.READY) Tone.Success else Tone.Warning,
                    label = "${host.adaptation.located}/${host.adaptation.total}",
                    size = 52.dp,
                )
            }
        }
        if (host.installed) {
            Spacer(Modifier.height(Space.s))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                HostStatusPill(host)
                if (host.adaptation.missing.isNotEmpty()) {
                    Pill(
                        pluralStringResource(R.plurals.host_missing, host.adaptation.missing.size, host.adaptation.missing.size),
                        tone = Tone.Warning,
                    )
                }
            }
            Spacer(Modifier.height(Space.s))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                KmeextButton(
                    stringResource(R.string.host_readapt),
                    onClick = {
                        busy = true
                        scope.launch {
                            val r = manager.hosts.readapt(host.app)
                            busy = false
                            snackbar.showSnackbar(if (r.isSuccess) readaptDone else readaptFailed)
                        }
                    },
                    style = ButtonStyle.Tonal,
                    icon = Icons.Outlined.Refresh,
                    loading = busy,
                    modifier = Modifier.weight(1f),
                )
                if (host.safeMode.level != SafeModeState.Level.NORMAL) {
                    KmeextButton(
                        stringResource(R.string.host_reset_safe_mode),
                        onClick = { scope.launch { manager.hosts.resetSafeMode(host.app) } },
                        style = ButtonStyle.Danger,
                        icon = Icons.Outlined.HealthAndSafety,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    KmeextButton(
                        stringResource(R.string.host_reload),
                        onClick = { scope.launch { manager.hosts.reload(host.app) } },
                        style = ButtonStyle.Outline,
                        icon = Icons.Outlined.Sync,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HostStatusPill(host: HostState) {
    when {
        !host.inScope -> Pill(stringResource(R.string.host_not_in_scope), tone = Tone.Warning, dot = true)
        host.lastSeenMillis == null -> Pill(stringResource(R.string.host_never_seen), dot = true)
        host.safeMode.level == SafeModeState.Level.DISABLED -> Pill(stringResource(R.string.host_safe_disabled), tone = Tone.Danger, dot = true)
        host.safeMode.level == SafeModeState.Level.REDUCED -> Pill(stringResource(R.string.host_safe_reduced), tone = Tone.Warning, dot = true)
        host.transparencyDisabled -> Pill(stringResource(R.string.host_transparency_paused), tone = Tone.Warning, icon = Icons.Outlined.Layers)
        else -> Pill(stringResource(R.string.host_working), tone = Tone.Success, dot = true)
    }
}

@Composable
private fun HostBadge(app: HostApp) {
    val colors = Kmeext.colors
    val gradient = when (app) {
        HostApp.QQ -> listOf(colors.accent, colors.aurora[2].copy(alpha = 1f))
        HostApp.WECHAT -> listOf(colors.success, colors.aurora[2].copy(alpha = 1f))
    }
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(gradient)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (app == HostApp.QQ) Icons.Outlined.ChatBubbleOutline else Icons.Outlined.Forum,
            contentDescription = null,
            tint = colors.onAccent,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun hostName(app: HostApp): String = when (app) {
    HostApp.QQ -> stringResource(R.string.host_qq)
    HostApp.WECHAT -> stringResource(R.string.host_wechat)
}

private data class Alert(val title: String, val body: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val tone: Tone) {
    @Composable fun tint() = io.github.kazewwk.kmeext.ui.components.toneColor(tone)
}

@Composable
private fun hostAlerts(host: HostState): List<Alert> = buildList {
    val name = host.label ?: hostName(host.app)
    host.adaptation.missing.forEach { issue ->
        add(Alert("$name · ${issue.title}", issue.detail, Icons.Outlined.WarningAmber, Tone.Warning))
    }
    if (host.safeMode.level != SafeModeState.Level.NORMAL) {
        add(Alert(stringResource(R.string.alert_safe_mode, name), host.safeMode.reason.orEmpty(), Icons.Outlined.HealthAndSafety, Tone.Danger))
    }
    if (host.transparencyDisabled) hostModeAlert(host.hostMode, name)?.let { add(it) }
}

/**
 * Explains why the host paused transparent backgrounds. QQ's simple, elderly and dynamic-theme
 * modes draw their own pages, so the host keeps its wallpaper layer off until the mode is left.
 */
@Composable
private fun hostModeAlert(mode: String?, name: String): Alert? {
    val (title, body) = when (mode) {
        "SIMPLE" -> R.string.alert_mode_simple to R.string.alert_mode_simple_body
        "ELDERLY" -> R.string.alert_mode_elderly to R.string.alert_mode_elderly_body
        "DYNAMIC_THEME" -> R.string.alert_mode_dynamic to R.string.alert_mode_dynamic_body
        else -> return null
    }
    return Alert(stringResource(title, name), stringResource(body), Icons.Outlined.Layers, Tone.Warning)
}
