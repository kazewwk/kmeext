package io.github.kazewwk.kmeext.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.manager.api.KmeerModule
import io.github.kazewwk.kmeext.manager.api.Scheme
import io.github.kazewwk.kmeext.manager.api.ThemeSummary
import io.github.kazewwk.kmeext.manager.api.moduleIn
import io.github.kazewwk.kmeext.manager.api.usesTheme
import io.github.kazewwk.kmeext.ui.BottomBarSpace
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.components.scrollEdgeFade
import io.github.kazewwk.kmeext.ui.theme.GlassLevel
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.Radius
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.glass
import kotlinx.coroutines.launch

@Composable
internal fun ModuleList(
    themes: List<ThemeSummary>, scheme: Scheme, query: String,
    onOpen: (KmeerModule) -> Unit, modifier: Modifier = Modifier,
) {
    val index = themes.associateBy(ThemeSummary::id)
    val modules = KmeerModule.entries.filter {
        query.isBlank() || it.label.contains(query, true) || it.alias.contains(query, true) || it.host.contains(query, true)
    }.mapNotNull { module -> index[module.baseId]?.let { module to it } }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(Space.m, Space.xs, Space.m, BottomBarSpace + Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.s)) {
        items(modules, key = { it.first.host }) { (module, base) ->
            val active = scheme.baseId == module.baseId
            val count = themes.count { it.id != base.id && it.moduleIn(index) == module }
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(Radius.card))
                .clickable(role = Role.Button) { onOpen(module) }) {
                ThemeCover(base, Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0.3f to Color.Transparent, 0.77f to Color.Black.copy(alpha = 0.58f), 1f to Color.Black.copy(alpha = 0.78f),
                )))
                Text(module.label, Modifier.align(Alignment.BottomStart).padding(Space.m), color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 4f)))
                val colors = Kmeext.colors
                val status = if (active) Modifier.clip(CircleShape).background(colors.accent)
                    else Modifier.glass(colors, CircleShape, GlassLevel.Strong).background(colors.window.copy(alpha = .82f))
                Text(if (active) "使用中" else "$count 个主题",
                    Modifier.align(Alignment.TopEnd).padding(Space.s).then(status).padding(Space.s, Space.xxs),
                    color = if (active) colors.onAccent else colors.textPrimary, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (modules.isEmpty() && query.isNotBlank()) item { Text("没有匹配的模块") }
    }
}

/** Replaces a disabled "正在使用" button: a readable status instead of a washed-out control. */
@Composable
private fun InUseBanner() {
    val colors = Kmeext.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.control))
            .background(colors.accentSoft).padding(horizontal = Space.m, vertical = Space.s),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CheckCircle, null, tint = colors.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Space.xs))
        Text("正在使用", style = MaterialTheme.typography.labelLarge, color = colors.accent)
    }
}

@Composable
internal fun KmeerModuleScreen(module: KmeerModule, onBack: () -> Unit, onTheme: (String) -> Unit, onImport: () -> Unit) {
    val manager = LocalManager.current
    val themes by manager.themes.themes.collectAsStateWithLifecycle()
    val scheme by manager.scheme.active.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val scroll = rememberLazyListState()
    val fadeDistance = with(LocalDensity.current) { 180.dp.toPx() }
    val headerHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val index = themes.associateBy(ThemeSummary::id)
    val base = index[module.baseId]
    val children = themes.filter { it.id != module.baseId && it.moduleIn(index) == module }
    val inUse = scheme.baseId == module.baseId

    Box(Modifier.fillMaxSize()) {
        if (base != null) LazyColumn(
            Modifier.fillMaxSize().scrollEdgeFade(
                progress = {
                    if (scroll.firstVisibleItemIndex > 0) 1f
                    else (scroll.firstVisibleItemScrollOffset / fadeDistance).coerceIn(0f, 1f)
                },
                height = headerHeight,
            ).navigationBarsPadding(),
            state = scroll,
            contentPadding = PaddingValues(bottom = Space.xxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "cover") {
                Box(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().aspectRatio(4f / 3f)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                ) {
                    ThemeCover(base, Modifier.matchParentSize())
                }
            }
            item(key = "heading") {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = Space.m),
                    verticalArrangement = Arrangement.spacedBy(Space.m)) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                        Text(module.label, style = MaterialTheme.typography.headlineSmall)
                        Text("Kmeer 兼容底包 · ${base.version}", style = MaterialTheme.typography.bodyMedium,
                            color = Kmeext.colors.textSecondary)
                    }
                    if (inUse) InUseBanner() else KmeextButton("使用此模块", modifier = Modifier.fillMaxWidth(), onClick = {
                        scope.launch {
                            manager.scheme.useTheme(module.baseId).onFailure {
                                snackbar.showSnackbar(it.message ?: "无法使用此模块")
                            }
                        }
                    })
                    Text("主题", style = MaterialTheme.typography.titleMedium)
                }
            }
            items((listOf(base.copy(name = module.label)) + children).chunked(2), key = { it.first().id }) { row ->
                Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = Space.m),
                    horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    row.forEach { theme ->
                        ThemeCard(theme, scheme.usesTheme(theme.id), { onTheme(theme.id) }, Modifier.weight(1f),
                            onLongClick = { deletingId = theme.id }, initial = theme.id == base.id, showInactive = true)
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (children.isEmpty()) item(key = "empty") {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = Space.m),
                    verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        ThemeCover(base, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)))
                        Text("这个模块还没有子主题", style = MaterialTheme.typography.bodyMedium)
                    }
                    KmeextButton("导入 Kmeer 主题", onClick = onImport)
                }
            }
        }
        BackButton(onBack, Modifier.statusBarsPadding().padding(Space.m, Space.xs))
    }
    deletingId?.let(index::get)?.let { theme ->
        val used = scheme.usesTheme(theme.id)
        val deleteAllowed = !used && !theme.builtIn
        AlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text(theme.name) },
            text = {
                if (deleteAllowed) {
                    Text("删除这个主题")
                } else {
                    Column {
                        TextButton(onClick = {}, enabled = false, modifier = Modifier.heightIn(min = 48.dp)) { Text("删除") }
                        Text(if (used) "正在使用的主题不能删除" else "初始主题不能删除",
                            style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary)
                    }
                }
            },
            confirmButton = {
                if (deleteAllowed) TextButton(onClick = {
                    deletingId = null
                    scope.launch {
                        val result = manager.themes.delete(theme.id)
                        snackbar.showSnackbar(if (result.isSuccess) "主题已删除" else result.exceptionOrNull()?.message ?: "无法删除主题")
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deletingId = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
            },
        )
    }
}
