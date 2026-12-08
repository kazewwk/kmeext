package io.github.kazewwk.kmeext.ui.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SyncDisabled
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.manager.api.SubThemeExport
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.manager.interop.DefaultKmeerExporter
import io.github.kazewwk.kmeext.render.Placement
import io.github.kazewwk.kmeext.render.ScaleMode
import io.github.kazewwk.kmeext.ui.BottomBarSpace
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.Skeleton
import io.github.kazewwk.kmeext.ui.preview.BubbleStyle
import io.github.kazewwk.kmeext.ui.preview.MockHostScreen
import io.github.kazewwk.kmeext.ui.preview.PhoneFrame
import io.github.kazewwk.kmeext.ui.preview.PreviewFill
import io.github.kazewwk.kmeext.ui.preview.PreviewPage
import io.github.kazewwk.kmeext.ui.preview.PreviewStyle
import io.github.kazewwk.kmeext.ui.preview.ScaledPhone
import io.github.kazewwk.kmeext.ui.preview.obj
import io.github.kazewwk.kmeext.ui.preview.parsePreviewStyle
import io.github.kazewwk.kmeext.ui.preview.rememberPreview
import io.github.kazewwk.kmeext.ui.theme.GlassLevel
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.glass
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

enum class StudioCategory(val label: Int) {
    BACKGROUND(R.string.cat_background),
    MATERIAL(R.string.cat_material),
    COLORS(R.string.cat_colors),
    BUBBLE(R.string.cat_bubble),
    BARS(R.string.cat_bars),
    LIST(R.string.cat_list),
    ICONS(R.string.cat_icons),
    AVATAR(R.string.cat_avatar),
    FONT(R.string.cat_font),
    LAYOUT(R.string.cat_layout),
    EFFECTS(R.string.cat_effects),
    PAGES(R.string.cat_pages),
    SOURCES(R.string.cat_sources),
}

@Composable
fun StudioScreen(initialCategory: StudioCategory = StudioCategory.BACKGROUND) {
    val manager = LocalManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val scheme by manager.scheme.active.collectAsStateWithLifecycle()
    val liveSync by manager.scheme.liveSync.collectAsStateWithLifecycle()
    val publish by manager.scheme.publish.collectAsStateWithLifecycle()
    val state = rememberStudioState(scheme.overrides, manager.scheme, scope)
    LaunchedEffect(scheme.overrides) { state.syncFromRepository(scheme.overrides) }

    var app by rememberSaveable { mutableStateOf(HostApp.QQ) }
    var page by rememberSaveable { mutableStateOf(PreviewPage.CHAT) }
    val systemDark = isSystemInDarkTheme()
    var dark by rememberSaveable { mutableStateOf(systemDark) }
    var category by rememberSaveable { mutableStateOf(initialCategory) }
    var colorRequest by remember { mutableStateOf<ColorRequest?>(null) }
    var ninePatch by remember { mutableStateOf<NinePatchRequest?>(null) }
    var pendingAsset by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var pendingKind by remember { mutableStateOf(UserAssetKind.IMAGE) }
    var exportOpen by remember { mutableStateOf(false) }
    var kmeerExportOpen by rememberSaveable { mutableStateOf(false) }

    // Jump the preview to the page that shows what the selected category edits.
    LaunchedEffect(category) {
        when (category) {
            StudioCategory.LIST, StudioCategory.LAYOUT, StudioCategory.ICONS, StudioCategory.BARS -> page = PreviewPage.LIST
            StudioCategory.BUBBLE, StudioCategory.PAGES -> page = PreviewPage.CHAT
            else -> Unit
        }
    }

    val preview = rememberPreview(app, dark, scheme)
    val msgPublished = stringResource(R.string.studio_published)
    val msgAssetFailed = stringResource(R.string.studio_asset_failed)

    val assetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = pendingAsset
        pendingAsset = null
        if (uri != null && callback != null) scope.launch {
            manager.scheme.importUserAsset(uri, pendingKind)
                .onSuccess(callback)
                .onFailure { snackbar.showSnackbar(msgAssetFailed) }
        }
    }

    val catalog by manager.themes.themes.collectAsStateWithLifecycle()
    val glassDefaults by produceState(
        emptyMap(), manager.themes, catalog, scheme.baseId, scheme.layers, app, dark, category,
    ) {
        value = if (category == StudioCategory.MATERIAL) {
            manager.themes.glassDefaults(scheme, catalog, app, dark, GlassTargets.map { it.first })
        } else emptyMap()
    }

    val ctx = preview?.let {
        PanelContext(
            state = state,
            effective = it.theme,
            app = app,
            pickAsset = { kind, cb ->
                pendingKind = kind
                pendingAsset = cb
                assetPicker.launch(mimeFor(kind))
            },
            pickColor = { title, initial, cb -> colorRequest = ColorRequest(title, initial, cb) },
            glassDefaults = glassDefaults,
            assetReference = it.assets::editorReference,
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding()) {
        val wide = maxWidth >= 720.dp
        val toolbar: @Composable () -> Unit = {
            StudioToolbar(
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                liveSync = liveSync,
                publish = publish,
                onUndo = state::undo,
                onRedo = state::redo,
                onToggleSync = { scope.launch { manager.scheme.setLiveSync(!liveSync) } },
                onPublish = { scope.launch { if (manager.scheme.publishNow().isSuccess) snackbar.showSnackbar(msgPublished) } },
                onResetAll = state::resetAll,
                onExport = { exportOpen = true },
                onKmeerExport = { kmeerExportOpen = true },
            )
        }
        val previewPane: @Composable (Modifier) -> Unit = { mod ->
            PreviewPane(app, page, dark, preview, { app = it; if (it == HostApp.WECHAT && page == PreviewPage.DRAWER) page = PreviewPage.LIST }, { page = it }, { dark = it }, mod)
        }
        val editorPane: @Composable (Modifier) -> Unit = { mod ->
            Column(mod) {
                CategoryTabs(category) { category = it }
                Box(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = Space.m, end = Space.m, top = Space.s, bottom = BottomBarSpace + Space.xl),
                ) {
                    if (ctx == null) {
                        Skeleton(Modifier.fillMaxWidth().height(240.dp), RoundedCornerShape(24.dp))
                    } else {
                        AnimatedContent(category, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "panel") { cat ->
                            when (cat) {
                                StudioCategory.BACKGROUND -> BackgroundPanel(ctx)
                                StudioCategory.MATERIAL -> MaterialPanel(ctx)
                                StudioCategory.COLORS -> ColorsPanel(ctx)
                                StudioCategory.BUBBLE -> BubblePanel(ctx) { side, p -> ninePatch = NinePatchRequest(side, p) }
                                StudioCategory.BARS -> BarsPanel(ctx)
                                StudioCategory.LIST -> ListPanel(ctx)
                                StudioCategory.ICONS -> IconsPanel(ctx)
                                StudioCategory.LAYOUT -> LayoutPanel(ctx)
                                StudioCategory.PAGES -> PagesPanel(ctx)
                                StudioCategory.AVATAR -> AvatarPanel(ctx)
                                StudioCategory.FONT -> FontPanel(ctx)
                                StudioCategory.EFFECTS -> EffectsPanel(ctx)
                                StudioCategory.SOURCES -> SourcesPanel()
                            }
                        }
                    }
                }
            }
        }

        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(0.42f).fillMaxHeight()) {
                    toolbar()
                    previewPane(Modifier.fillMaxSize().padding(bottom = BottomBarSpace))
                }
                editorPane(Modifier.weight(0.58f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                toolbar()
                previewPane(Modifier.fillMaxWidth().height(this@BoxWithConstraints.maxHeight * 0.46f))
                editorPane(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }

    colorRequest?.let { req ->
        ColorPickerSheet(req.title, req.initial, onDismiss = { colorRequest = null }, onPick = req.onPick)
    }
    ninePatch?.let { req ->
        NinePatchEditorDialog(req, onDismiss = { ninePatch = null }, onSave = { insets ->
            state.set(path("components.bubble.${req.side}.insets"), jsonArrayOfInts(insets))
            ninePatch = null
        })
    }
    if (kmeerExportOpen) {
        val context = LocalContext.current
        val exporter = remember(context, manager) { DefaultKmeerExporter(context, manager) }
        KmeerExportSheet(scheme.copy(overrides = state.overrides), exporter) { kmeerExportOpen = false }
    }
    if (exportOpen) {
        ExportSubThemeDialog(onDismiss = { exportOpen = false }, onExport = { meta, uri ->
            exportOpen = false
            scope.launch { manager.scheme.exportAsSubTheme(meta, uri).onFailure { snackbar.showSnackbar(it.message.orEmpty()) } }
        })
    }
}

private data class ColorRequest(val title: String, val initial: Color, val onPick: (Color) -> Unit)

data class NinePatchRequest(val side: String, val assetPath: String)

private fun mimeFor(kind: UserAssetKind): Array<String> = when (kind) {
    UserAssetKind.IMAGE, UserAssetKind.NINE_PATCH -> arrayOf("image/png", "image/webp", "image/jpeg")
    UserAssetKind.ANIMATED -> arrayOf("image/gif", "image/webp", "image/png")
    UserAssetKind.VIDEO -> arrayOf("video/mp4", "video/webm")
    UserAssetKind.FONT -> arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/octet-stream")
}

private fun jsonArrayOfInts(values: List<Int>) = kotlinx.serialization.json.JsonArray(values.map { kotlinx.serialization.json.JsonPrimitive(it) })

@Composable
private fun StudioToolbar(
    canUndo: Boolean,
    canRedo: Boolean,
    liveSync: Boolean,
    publish: PublishState,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleSync: () -> Unit,
    onPublish: () -> Unit,
    onResetAll: () -> Unit,
    onExport: () -> Unit,
    onKmeerExport: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.nav_studio), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        ToolIcon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.action_undo), canUndo, onUndo)
        ToolIcon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.action_redo), canRedo, onRedo)
        Spacer(Modifier.width(Space.xxs))
        SyncChip(liveSync, publish, onToggleSync, onPublish)
        Box {
            ToolIcon(Icons.Outlined.MoreVert, stringResource(R.string.studio_more), true) { menu = true }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.studio_publish_now)) }, onClick = { menu = false; onPublish() })
                DropdownMenuItem(text = { Text(stringResource(R.string.studio_export_sub)) }, onClick = { menu = false; onExport() })
                DropdownMenuItem(text = { Text("导出为 Kmeer 主题") }, onClick = { menu = false; onKmeerExport() })
                DropdownMenuItem(text = { Text(stringResource(R.string.studio_reset_all), color = Kmeext.colors.danger) }, onClick = { menu = false; onResetAll() })
            }
        }
    }
}

@Composable
private fun ToolIcon(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick).alpha(if (enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = Kmeext.colors.textPrimary, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SyncChip(liveSync: Boolean, publish: PublishState, onToggle: () -> Unit, onPublish: () -> Unit) {
    val colors = Kmeext.colors
    val label = when {
        publish is PublishState.Building -> stringResource(R.string.publish_building)
        liveSync -> stringResource(R.string.studio_live_on)
        else -> stringResource(R.string.studio_live_off)
    }
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (liveSync) colors.accentSoft else colors.divider)
            .clickable(role = Role.Switch, onClick = onToggle)
            .padding(horizontal = Space.s, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (liveSync) Icons.Outlined.Sync else Icons.Outlined.SyncDisabled, null, tint = if (liveSync) colors.accent else colors.textSecondary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (liveSync) colors.accent else colors.textSecondary)
    }
}

@Composable
private fun PreviewPane(
    app: HostApp,
    page: PreviewPage,
    dark: Boolean,
    preview: io.github.kazewwk.kmeext.manager.api.ResolvedPreview?,
    onApp: (HostApp) -> Unit,
    onPage: (PreviewPage) -> Unit,
    onDark: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val pages = buildList {
        add(PreviewPage.LIST); add(PreviewPage.CHAT); add(PreviewPage.CONTACTS); add(PreviewPage.ME)
        if (app == HostApp.QQ) add(PreviewPage.DRAWER)
        add(PreviewPage.SPLASH)
    }
    Column(modifier.padding(horizontal = Space.m), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            MiniSegment(listOf(HostApp.QQ to stringResource(R.string.host_qq), HostApp.WECHAT to stringResource(R.string.host_wechat)), app, onApp)
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xxs)) {
                pages.forEach { p -> PageChip(stringResource(pageLabel(p, app)), p == page) { onPage(p) } }
            }
            ToolIcon(if (dark) Icons.Outlined.DarkMode else Icons.Outlined.LightMode, stringResource(R.string.studio_toggle_dark), true) { onDark(!dark) }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (preview == null) {
                Skeleton(Modifier.fillMaxHeight().aspectRatio(9f / 18.5f), RoundedCornerShape(28.dp))
            } else {
                val style = remember(preview.theme) { studioPreviewStyle(preview.theme) }
                PhoneFrame(Modifier.fillMaxHeight().aspectRatio(360f / 740f)) {
                    ScaledPhone(Modifier.fillMaxSize()) {
                        MockHostScreen(style, app, page, preview.assets, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

private fun studioPreviewStyle(theme: JsonObject): PreviewStyle {
    val style = parsePreviewStyle(theme)
    val bubbles = theme.obj("components").obj("bubble")
    fun shade(side: String, bubble: BubbleStyle): BubbleStyle {
        val image = bubble.image ?: return bubble
        val dim = bubbles.obj(side)["imageDim"].asFloat()?.coerceIn(0f, 1f) ?: 0f
        if (dim == 0f) return bubble
        return bubble.copy(image = null, fill = PreviewFill.Image(image, Placement(ScaleMode.STRETCH), dim))
    }
    return style.copy(bubbleSelf = shade("self", style.bubbleSelf), bubblePeer = shade("peer", style.bubblePeer))
}

private fun pageLabel(p: PreviewPage, app: HostApp) = when (p) {
    PreviewPage.LIST -> R.string.page_list
    PreviewPage.CHAT -> R.string.page_chat
    PreviewPage.CONTACTS -> R.string.page_contacts
    PreviewPage.ME -> if (app == HostApp.QQ) R.string.page_dynamic else R.string.page_me
    PreviewPage.DRAWER -> R.string.page_drawer
    PreviewPage.SPLASH -> R.string.page_splash
}

@Composable
private fun <T> MiniSegment(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val colors = Kmeext.colors
    Row(Modifier.glass(colors, RoundedCornerShape(16.dp), GlassLevel.Strong).padding(Space.xxs)) {
        options.forEach { (value, label) ->
            val sel = value == selected
            Box(
                Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (sel) colors.accentSoft else Color.Transparent)
                    .semantics { this.selected = sel }
                    .clickable(role = Role.Tab) { onSelect(value) }
                    .padding(horizontal = Space.s),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge,
                    color = if (sel) colors.textPrimary else colors.textSecondary)
            }
        }
    }
}

@Composable
private fun PageChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = Kmeext.colors
    Box(
        Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .background(if (selected) colors.accentSoft else Color.Transparent)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = Space.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.textPrimary else colors.textSecondary)
    }
}

@Composable
private fun CategoryTabs(current: StudioCategory, onSelect: (StudioCategory) -> Unit) {
    val colors = Kmeext.colors
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.m, vertical = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        StudioCategory.entries.forEach { c ->
            val sel = c == current
            Text(
                stringResource(c.label),
                style = MaterialTheme.typography.labelLarge,
                color = if (sel) colors.onAccent else colors.textPrimary,
                modifier = Modifier
                    .clip(CircleShape)
                    .then(if (sel) Modifier.background(colors.accent) else Modifier.glass(colors, CircleShape))
                    .semantics { this.selected = sel }
                    .clickable(role = Role.Tab) { onSelect(c) }
                    .padding(horizontal = Space.m, vertical = 10.dp),
            )
        }
    }
}
