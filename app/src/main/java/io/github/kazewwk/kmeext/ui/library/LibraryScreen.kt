package io.github.kazewwk.kmeext.ui.library

import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.ThemeKind
import io.github.kazewwk.kmeext.manager.api.ThemeOrigin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import io.github.kazewwk.kmeext.manager.api.ThemeSummary
import io.github.kazewwk.kmeext.manager.data.ImportFailure
import io.github.kazewwk.kmeext.manager.data.ImportStage
import io.github.kazewwk.kmeext.manager.interop.DefaultKmeerDiyImporter
import io.github.kazewwk.kmeext.manager.interop.KmeerStudioProject
import io.github.kazewwk.kmeext.ui.BottomBarSpace
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.ButtonStyle
import io.github.kazewwk.kmeext.ui.components.EmptyState
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.components.Pill
import io.github.kazewwk.kmeext.ui.components.Tone
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.glass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.absoluteValue

enum class LibraryFilter(val label: Int) { ALL(R.string.library_all), BASE(R.string.library_base), SUB(R.string.library_sub) }

@Composable
fun LibraryScreen(
    onOpenTheme: (String) -> Unit,
    openKmeerImport: Boolean = false,
    onKmeerImportOpened: () -> Unit = {},
    onOpenStudio: () -> Unit = {},
) {
    val manager = LocalManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resolver = context.contentResolver
    val diyImporter = remember(context, manager) { DefaultKmeerDiyImporter(context, manager) }
    val themes by manager.themes.themes.collectAsStateWithLifecycle()
    val scheme by manager.scheme.active.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var importing by remember { mutableStateOf<Float?>(null) }
    var diyProject by remember { mutableStateOf<KmeerStudioProject?>(null) }
    var failure by remember { mutableStateOf<ImportFailure?>(null) }
    var resultCard by remember { mutableStateOf<Pair<ThemeSummary, Int>?>(null) }
    var basesExpanded by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()

    val msgImported = stringResource(R.string.import_success)
    val msgLibrary = stringResource(R.string.import_kmeer_library_success)
    val msgMissingParent = stringResource(R.string.import_missing_parent)
    val msgParentVersion = stringResource(R.string.import_parent_version)
    val msgFailed = stringResource(R.string.import_failed_summary)
    val msgDirectory = stringResource(R.string.import_directory_summary)
    val themeMimes = arrayOf("application/zip", "application/octet-stream", "image/png", "*/*")

    suspend fun displayName(uri: Uri): String? = withContext(Dispatchers.IO) {
        if (uri.scheme == "content") runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() else uri.lastPathSegment
    }

    fun importTheme(uri: Uri?, compatibilityBase: Boolean) {
        if (uri == null || importing != null) return
        importing = 0f
        resultCard = null
        scope.launch {
            try {
                val name = if (compatibilityBase) null else displayName(uri)
                val diy = if (name?.endsWith(".cmoera.png", true) == true) diyImporter.install(uri) else null
                val result = when {
                    compatibilityBase -> manager.themes.importKmeerLibrary(uri) { importing = it }
                    diy != null -> diy.installation
                    else -> manager.themes.import(uri) { importing = it }
                }
                when (result) {
                    is ImportResult.Failure -> failure = result.diagnostic(msgFailed, msgDirectory)
                    is ImportResult.MissingParent -> failure = ImportFailure(
                        ImportStage.VALIDATION,
                        msgMissingParent.format(result.parentId),
                        msgParentVersion.format(result.parentId, result.versionRange),
                    )
                    is ImportResult.Success -> {
                        importing = null
                        if (compatibilityBase) {
                            snackbar.showSnackbar(msgLibrary.format(1 + result.alsoInstalled.size))
                        } else {
                            val conversion = result.conversion
                            val missing = if (conversion == null) 0 else {
                                manager.themes.missingLooseMedia(result.theme.id, name?.endsWith(".cmo.png", true) == true)
                            }
                            if (missing > 0) {
                                resultCard = result.theme to missing
                                gridState.scrollToItem(0)
                            } else {
                                val notes = diy?.notices.orEmpty()
                                snackbar.showSnackbar((listOf(msgImported.format(result.theme.name)) + notes).joinToString("\n"))
                                onOpenTheme(result.theme.id)
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = ImportFailure(ImportStage.VALIDATION, msgFailed, error.message.orEmpty())
            } finally {
                importing = null
            }
        }
    }

    val diyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && importing == null) {
            importing = 0f
            scope.launch {
                try {
                    diyImporter.importForStudio(uri).fold(
                        onSuccess = { diyProject = it },
                        onFailure = {
                            failure = ImportFailure(ImportStage.VALIDATION, it.message ?: msgFailed, "")
                        },
                    )
                } finally {
                    importing = null
                }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importTheme(it, false) }
    val kmeerPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importTheme(it, true) }
    val kmeerMimes = arrayOf("application/zip", "application/octet-stream", "*/*")
    LaunchedEffect(openKmeerImport) {
        if (openKmeerImport) {
            kmeerPicker.launch(kmeerMimes)
            onKmeerImportOpened()
        }
    }
    val active = setOf(scheme.baseId) + scheme.layers.map { it.themeId }
    val moduleNames = themes.filter(ThemeSummary::isBuiltInKmeerBase).associate { theme ->
        theme.id to (KmeerModuleNames[theme.id.removePrefix("kmeer.compat.")]?.let { stringResource(it) } ?: theme.name)
    }
    val visible = themes.filter { t ->
        (filter == LibraryFilter.ALL || (filter == LibraryFilter.BASE) == (t.kind == ThemeKind.BASE)) &&
            (query.isBlank() || t.name.contains(query, true) || moduleNames[t.id]?.contains(query, true) == true || t.author.orEmpty().contains(query, true) || t.tags.any { it.contains(query, true) })
    }
    val (builtInBases, regularThemes) = visible.partition(ThemeSummary::isBuiltInKmeerBase)

    failure?.let { ImportFailureDialog(it, onDismiss = { failure = null }) }
    diyProject?.let { project ->
        AlertDialog(
            onDismissRequest = { diyProject = null },
            title = { Text(project.name) },
            text = { Text(project.notices.joinToString("\n").ifEmpty { stringResource(R.string.import_diy_ready) }) },
            confirmButton = {
                TextButton(onClick = {
                    diyProject = null
                    scope.launch {
                        manager.scheme.update(project::applyTo).fold(
                            onSuccess = { onOpenStudio() },
                            onFailure = { failure = ImportFailure(ImportStage.VALIDATION, msgFailed, it.message.orEmpty()) },
                        )
                    }
                }) { Text(stringResource(R.string.detail_edit_in_studio)) }
            },
            dismissButton = {
                TextButton(onClick = { diyProject = null }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }


    val collapsed by remember { derivedStateOf { gridState.firstVisibleItemIndex > 0 } }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            state = gridState,
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = Space.m, end = Space.m, top = Space.m, bottom = BottomBarSpace + 88.dp),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
            verticalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Text(stringResource(R.string.nav_library), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = Space.xxs, vertical = Space.xs))
                    SearchField(query, { query = it })
                    FilterRow(filter) { filter = it }
                }
            }
            resultCard?.let { (theme, missing) ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.import_success, theme.name), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.import_missing_loose_media, missing),
                            Modifier.padding(vertical = Space.xs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Kmeext.colors.textSecondary,
                        )
                        KmeextButton(
                            stringResource(R.string.action_view_theme),
                            onClick = { onOpenTheme(theme.id) },
                            style = ButtonStyle.Outline,
                        )
                    }
                }
            }
            if (visible.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        icon = Icons.Outlined.Inventory2,
                        title = stringResource(if (themes.isEmpty()) R.string.library_empty_title else R.string.library_no_match_title),
                        body = stringResource(if (themes.isEmpty()) R.string.library_empty_body else R.string.library_no_match_body),
                        action = if (themes.isEmpty()) stringResource(R.string.action_import) else null,
                        onAction = { picker.launch(themeMimes) },
                    )
                }
            }
            if (builtInBases.isNotEmpty()) {
                item(key = "built-in-bases", span = { GridItemSpan(maxLineSpan) }) {
                    BaseGroupHeader(basesExpanded, builtInBases.size, onClick = { basesExpanded = !basesExpanded })
                }
                if (basesExpanded) {
                    items(builtInBases, key = { it.id }) { theme ->
                        CompatibleBaseCard(theme, moduleNames.getValue(theme.id), theme.id in active) { onOpenTheme(theme.id) }
                    }
                    if (regularThemes.isNotEmpty()) {
                        item(key = "built-in-bases-end", span = { GridItemSpan(maxCurrentLineSpan) }) {
                            Spacer(Modifier.height(0.dp))
                        }
                    }
                }
            }
            items(regularThemes, key = { it.id }) { theme ->
                ThemeCard(theme, inUse = theme.id in active, onClick = { onOpenTheme(theme.id) })
            }
        }

        Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = Space.xl, bottom = BottomBarSpace + Space.xs)) {
            ImportButton(progress = importing, collapsed = collapsed, onClick = { menuOpen = true })
            DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(R.string.import_theme_file))
                            Text(stringResource(R.string.import_theme_file_hint), style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    onClick = { menuOpen = false; picker.launch(themeMimes) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.import_kmeer_diy)) },
                    onClick = { menuOpen = false; diyPicker.launch(themeMimes) },
                )
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(R.string.import_kmeer_library))
                            Text(stringResource(R.string.import_kmeer_library_hint), style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    onClick = { menuOpen = false; kmeerPicker.launch(kmeerMimes) },
                )
            }
        }
    }
}

private fun ThemeSummary.isBuiltInKmeerBase() = builtIn && kind == ThemeKind.BASE &&
    origin == ThemeOrigin.KMEER_COMPAT_BASE

private val KmeerModuleNames = mapOf(
    "usagi" to R.string.kmeer_module_usagi,
    "hana" to R.string.kmeer_module_hana,
    "amai" to R.string.kmeer_module_amai,
    "ocha" to R.string.kmeer_module_ocha,
    "scarlet" to R.string.kmeer_module_scarlet,
    "breeze" to R.string.kmeer_module_breeze,
    "rrine" to R.string.kmeer_module_rrine,
)

@Composable
private fun CompatibleBaseCard(theme: ThemeSummary, moduleName: String, inUse: Boolean, onClick: () -> Unit) {
    val colors = Kmeext.colors
    val cover = rememberImage(theme.cover)
    Box(
        Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(16.dp)).glass(colors, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (cover != null) {
            Image(
                cover,
                contentDescription = null,
                Modifier.matchParentSize().testTag("kmeer-base-cover"),
                contentScale = ContentScale.Crop,
            )
            // A long, eased fade instead of a solid band: the artwork stays visible and the label still reads.
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0.30f to Color.Transparent,
                        0.62f to Color.Black.copy(alpha = 0.18f),
                        1f to Color.Black.copy(alpha = 0.62f),
                    ),
                ),
            )
            Text(
                moduleName,
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .padding(start = Space.s, end = Space.s, bottom = Space.xs),
                color = Color.White,
                style = MaterialTheme.typography.titleSmall.copy(
                    shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 1f), blurRadius = 4f),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(moduleName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (inUse) {
            Pill(stringResource(R.string.library_in_use), Modifier.align(Alignment.TopEnd).padding(Space.xxs), tone = Tone.Accent)
        }
    }
}

@Composable
private fun BaseGroupHeader(expanded: Boolean, count: Int, onClick: () -> Unit) {
    val state = stringResource(if (expanded) R.string.library_group_expanded else R.string.library_group_collapsed)
    GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                .semantics { stateDescription = state }
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = Space.m, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.library_kmeer_base_group, count), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Kmeext.colors.textSecondary)
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val colors = Kmeext.colors
    Row(
        Modifier.fillMaxWidth().height(48.dp).glass(colors, RoundedCornerShape(16.dp)).padding(horizontal = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = colors.textTertiary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(Space.xs))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(stringResource(R.string.library_search_hint), style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun FilterRow(current: LibraryFilter, onSelect: (LibraryFilter) -> Unit) {
    val colors = Kmeext.colors
    Row(
        Modifier.glass(colors, RoundedCornerShape(16.dp)).padding(Space.xxs),
        horizontalArrangement = Arrangement.spacedBy(Space.xxs),
    ) {
        LibraryFilter.entries.forEach { f ->
            val selected = f == current
            val bg by animateColorAsState(if (selected) colors.accent else Color.Transparent, label = "seg")
            val fg by animateColorAsState(if (selected) colors.onAccent else colors.textSecondary, label = "seg-fg")
            Text(
                stringResource(f.label),
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg)
                    .semantics { this.selected = selected }
                    .clickable(role = Role.Tab) { onSelect(f) }
                    .padding(horizontal = Space.m, vertical = 10.dp),
            )
        }
    }
}

@Composable
fun ThemeCard(theme: ThemeSummary, inUse: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Kmeext.colors
    Column(
        modifier
            .glass(colors, RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Space.xs),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(14.dp))) {
            ThemeCover(theme, Modifier.fillMaxSize())
            Row(Modifier.align(Alignment.TopStart).padding(Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.xxs)) {
                KindBadge(theme.kind)
                OriginBadge(theme.origin)
            }
            if (inUse) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(Space.xs).clip(CircleShape).background(colors.accent).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = colors.onAccent, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.library_in_use), style = MaterialTheme.typography.labelSmall, color = colors.onAccent)
                }
            }
        }
        Column(Modifier.padding(horizontal = Space.xxs, vertical = Space.xs), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(theme.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(theme.author ?: "—", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TargetsLabel(theme.targets)
            }
            if (theme.warningCount > 0) {
                Pill(pluralStringResource(R.plurals.library_warnings, theme.warningCount, theme.warningCount), tone = Tone.Warning)
            }
        }
    }
}

@Composable
fun KindBadge(kind: ThemeKind) {
    Text(
        stringResource(if (kind == ThemeKind.BASE) R.string.library_base_single else R.string.library_sub_single),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = Color.White,
        modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.32f)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun OriginBadge(origin: ThemeOrigin) {
    val label = when (origin) {
        ThemeOrigin.KMEEXT -> return
        ThemeOrigin.KMEER -> stringResource(R.string.origin_kmeer)
        ThemeOrigin.KMEER_COMPAT_BASE -> stringResource(R.string.origin_kmeer_base)
    }
    Text(
        label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = Color.White,
        modifier = Modifier.clip(CircleShape).background(Color(0xCC7C6CF2)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun TargetsLabel(targets: Set<HostApp>) {
    val text = when {
        targets.size == 2 -> stringResource(R.string.library_targets_both)
        HostApp.QQ in targets -> stringResource(R.string.host_qq)
        else -> stringResource(R.string.host_wechat)
    }
    Text(text, style = MaterialTheme.typography.labelSmall, color = Kmeext.colors.textTertiary)
}

/** Theme cover image, or a generated gradient cover when the theme ships none. */
@Composable
fun ThemeCover(theme: ThemeSummary, modifier: Modifier = Modifier) {
    val image = rememberImage(theme.cover)
    if (image != null) {
        Image(image, null, modifier, contentScale = ContentScale.Crop)
    } else {
        // Preserve the fallback colors of the renamed built-in themes.
        val paletteIndex = when (theme.id) {
            "kmeext.base.glass" -> 0
            "kmeext.sub.sakura" -> 2
            else -> theme.id.hashCode().absoluteValue % CoverPalettes.size
        }
        val palette = CoverPalettes[paletteIndex]
        Box(modifier.background(Brush.linearGradient(palette)), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent))))
            Text(
                theme.name.take(1),
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 56.sp, fontWeight = FontWeight.Light),
                color = Color.White.copy(alpha = 0.92f),
            )
        }
    }
}

private val CoverPalettes = listOf(
    listOf(Color(0xFFFFB6C9), Color(0xFFC9A7FF)),
    listOf(Color(0xFF9FD8FF), Color(0xFFB9A8FF)),
    listOf(Color(0xFFA8F0D1), Color(0xFF7FC8F8)),
    listOf(Color(0xFFFFD59E), Color(0xFFFF9EB5)),
    listOf(Color(0xFFB7C4D6), Color(0xFF6E7B94)),
    listOf(Color(0xFFD7B8FF), Color(0xFF8A7CF6)),
)

@Composable
fun rememberImage(ref: ImageRef?): ImageBitmap? {
    val manager = LocalManager.current
    val state by produceState<ImageBitmap?>(null, ref) {
        value = if (ref == null) null else withContext(Dispatchers.IO) {
            runCatching { manager.themes.openImage(ref)?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
        }
    }
    return state
}

@Composable
private fun ImportButton(progress: Float?, collapsed: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Kmeext.colors
    val showLabel = !collapsed || progress != null
    val label = stringResource(R.string.action_import)
    Row(
        modifier
            .shadow(10.dp, RoundedCornerShape(20.dp), ambientColor = colors.accent.copy(alpha = 0.3f), spotColor = colors.accent.copy(alpha = 0.3f))
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(colors.accent, colors.accent.copy(alpha = 0.86f))))
            .clickable(enabled = progress == null, role = Role.Button, onClickLabel = label, onClick = onClick)
            .animateContentSize()
            .padding(horizontal = if (showLabel) Space.l else 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (progress == null) Icons.Rounded.Add else Icons.Outlined.FileOpen, if (showLabel) null else label, tint = colors.onAccent, modifier = Modifier.size(20.dp))
        if (showLabel) {
            Spacer(Modifier.size(Space.xs))
            Text(
                if (progress == null) label else stringResource(R.string.import_progress, (progress * 100).toInt()),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onAccent,
            )
        }
    }
}
