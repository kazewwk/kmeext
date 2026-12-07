package io.github.kazewwk.kmeext.ui.library

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kazewwk.kmeext.manager.api.*
import io.github.kazewwk.kmeext.ui.BottomBarSpace
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.components.Pill
import io.github.kazewwk.kmeext.ui.components.Tone
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Composable
internal fun ManagerImportActions(
    progress: Float?, onImport: () -> Unit, onScan: () -> Unit, onDiy: () -> Unit, onUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.m)
        .padding(bottom = BottomBarSpace + Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        ImportAction("导入主题文件", "Kmeer 发行 ZIP、.cmo.png 或 Kmeext 主题", Icons.Outlined.FileDownload, progress == null, onImport)
        ImportAction("扫描设备上的 Kmeer 主题", "授权一个文件夹后自动查找 .cmo.png", Icons.Outlined.FolderOpen, progress == null, onScan)
        ImportAction("导入 DIY 工程", ".cmoera.png，导入后可在工作室继续编辑", Icons.Outlined.Create, progress == null, onDiy)
        ImportAction("更新底包", "用新版 Kmeer 适配包重新生成兼容底包", Icons.Outlined.SystemUpdateAlt, progress == null, onUpdate)
    }
}

@Composable
private fun ImportAction(title: String, summary: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        Row(Modifier.defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Kmeext.colors.accent.copy(alpha = .14f)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Kmeext.colors.accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Kmeext.colors.textSecondary)
        }
    }
}

@Composable
internal fun ManagerPageHeader(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = Space.m, end = Space.m, top = Space.xs, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        BackButton(onBack)
        Text(title, style = MaterialTheme.typography.headlineSmall)
    }
}

internal data class ScanState(
    val folder: String? = null,
    val entries: List<KmeerScanEntry> = emptyList(),
    val selected: Set<Uri> = emptySet(),
    val checked: Int = 0,
    val scanning: Boolean = false,
    val installation: Pair<Int, Int>? = null,
    val fileProgress: Float = 0f,
    val message: String? = null,
)

internal class ScanModel : ViewModel() {
    private val state = MutableStateFlow(ScanState())
    val ui = state.asStateFlow()
    private var operation: Job? = null

    fun scan(context: Context, library: ThemeLibrary, uri: Uri, persist: Boolean) {
        operation?.cancel()
        operation = viewModelScope.launch {
            try {
                val folderName = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    if (persist) {
                        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        val prefs = context.getSharedPreferences("kmeer-scan", Context.MODE_PRIVATE)
                        val previous = prefs.getString("directory", null)
                        prefs.edit().putString("directory", uri.toString()).apply()
                        if (previous != null && previous != uri.toString()) runCatching {
                            resolver.releasePersistableUriPermission(Uri.parse(previous), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    resolver.treeFolderName(uri)
                }
                state.value = ScanState(folder = folderName, scanning = true)
                withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val dirs = ArrayDeque<String>()
                    val visited = mutableSetOf<String>()
                    dirs.add(DocumentsContract.getTreeDocumentId(uri))
                    while (dirs.isNotEmpty()) {
                        currentCoroutineContext().ensureActive()
                        val id = dirs.removeFirst()
                        if (!visited.add(id)) continue
                        resolver.listDocuments(uri, id).forEach { document ->
                            currentCoroutineContext().ensureActive()
                            if (document.directory) dirs.add(document.id)
                            else {
                                val entry = if (document.name.endsWith(".cmo.png", true) || document.name.endsWith(".zip", true)) {
                                    val source = DocumentsContract.buildDocumentUriUsingTree(uri, document.id)
                                    library.inspectKmeer(source, document.name, document.size)
                                } else null
                                state.update { old ->
                                    old.copy(checked = old.checked + 1, entries = if (entry == null) old.entries else old.entries + entry)
                                }
                            }
                        }
                    }
                }
                state.update { it.copy(scanning = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(scanning = false, message = "无法读取文件夹，请重新授权") }
            }
        }
    }

    fun toggle(entry: KmeerScanEntry) = state.update { old ->
        if (entry.uri in old.selected) old.copy(selected = old.selected - entry.uri)
        else old.copy(selected = old.selected - old.entries.filter { it.sha256 == entry.sha256 }.map { it.uri }.toSet() + entry.uri)
    }

    fun selectAll() = state.update { old ->
        val all = old.ready().distinctBy { it.sha256 }.mapTo(linkedSetOf()) { it.uri }
        old.copy(selected = if (all.size == old.selected.size) emptySet() else all)
    }

    fun install(library: ThemeLibrary) {
        val entries = state.value.ready().filter { it.uri in state.value.selected }
        if (entries.isEmpty() || state.value.scanning || state.value.installation != null) return
        operation = viewModelScope.launch {
            var failed = 0
            var installed = 0
            try {
                entries.forEachIndexed { index, entry ->
                    ensureActive()
                    state.update { it.copy(installation = index to entries.size, fileProgress = 0f) }
                    when (val result = library.installScanned(entry) { value -> state.update { it.copy(fileProgress = value) } }) {
                        is ImportResult.Success -> {
                            installed += 1 + result.alsoInstalled.size
                            state.update { old ->
                                old.copy(entries = old.entries.map {
                                    if (it.sha256 == entry.sha256) it.copy(status = KmeerScanEntry.Status.INSTALLED) else it
                                }, selected = old.selected - entry.uri)
                            }
                        }
                        else -> failed++
                    }
                }
            } finally {
                state.update { it.copy(installation = null, message = if (failed == 0) "已安装 $installed 个主题"
                    else "已安装 $installed 个主题，$failed 个文件安装失败") }
            }
        }
    }

    fun cancel() { operation?.cancel() }
}

private fun ScanState.ready() = entries.filter { it.status == KmeerScanEntry.Status.READY }

private data class TreeDocument(val id: String, val name: String, val size: Long, val directory: Boolean)

private fun ContentResolver.treeFolderName(tree: Uri): String {
    val id = DocumentsContract.getTreeDocumentId(tree)
    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
    return query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: id
}

private fun ContentResolver.listDocuments(tree: Uri, parent: String): List<TreeDocument> {
    val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, OpenableColumns.DISPLAY_NAME,
        OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_MIME_TYPE)
    return checkNotNull(query(uri, columns, null, null, null)).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(TreeDocument(cursor.getString(0), cursor.getString(1).orEmpty(), cursor.getLong(2),
                    cursor.getString(3) == DocumentsContract.Document.MIME_TYPE_DIR))
            }
        }
    }
}

@Composable
internal fun KmeerScanScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val manager = LocalManager.current
    val model = viewModel<ScanModel>()
    val state by model.ui.collectAsStateWithLifecycle()
    var confirmExit by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) model.scan(context, manager.themes, uri, persist = true)
    }
    LaunchedEffect(model) {
        val uri = context.getSharedPreferences("kmeer-scan", Context.MODE_PRIVATE).getString("directory", null)
        if (uri != null && state.folder == null) model.scan(context, manager.themes, Uri.parse(uri), persist = false)
    }
    val back = { if (state.installation == null) onBack() else { confirmExit = true } }
    BackHandler(enabled = state.installation != null, onBack = back)
    ScanContent(state, back, { picker.launch(null) }, model::toggle, model::selectAll, { model.install(manager.themes) })
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("停止安装") },
        text = { Text("已完成的安装会保留，剩余文件将停止安装。") },
        confirmButton = { TextButton(onClick = { model.cancel(); onBack() }) { Text("停止并返回") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续安装") } },
    )
}

@Composable
internal fun ScanContent(
    state: ScanState, onBack: () -> Unit, onFolder: () -> Unit, onToggle: (KmeerScanEntry) -> Unit,
    onSelectAll: () -> Unit, onInstall: () -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ManagerPageHeader("扫描 Kmeer 主题", onBack)
        Column(Modifier.padding(horizontal = Space.m).padding(bottom = Space.s)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(state.folder ?: "选择要扫描的文件夹", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onFolder, enabled = state.installation == null,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(if (state.folder == null) "选择文件夹" else "更换") }
            }
            if (state.folder == null) Text("常用位置：Download、DCIM/Cmoera、QQ 下载目录",
                style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.textSecondary)
            if (state.scanning) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("已检查 ${state.checked} 个文件", Modifier.padding(top = Space.xs), style = MaterialTheme.typography.bodySmall)
            }
            state.installation?.let { (done, total) ->
                LinearProgressIndicator(progress = { (done + state.fileProgress) / total }, modifier = Modifier.fillMaxWidth())
                Text("正在安装 ${done + 1} / $total", Modifier.padding(top = Space.xs), style = MaterialTheme.typography.bodySmall)
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Kmeext.colors.textSecondary) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            items(state.entries, key = { it.uri.toString() }) { entry ->
                ScanRow(entry, entry.uri in state.selected, state.installation == null && !state.scanning) { onToggle(entry) }
            }
            if (state.folder != null && !state.scanning && state.entries.isEmpty()) item {
                Text("这个文件夹没有 Kmeer 主题", style = MaterialTheme.typography.bodyMedium)
            }
        }
        GlassCard(Modifier.fillMaxWidth().padding(Space.m), contentPadding = PaddingValues(Space.s)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
                val enabled = state.installation == null && !state.scanning
                TextButton(onClick = onSelectAll, enabled = enabled && state.ready().isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (state.selected.isNotEmpty() && state.selected.size == state.ready().distinctBy { it.sha256 }.size) "取消全选" else "全选")
                }
                KmeextButton("安装 ${state.selected.size} 个", enabled = enabled && state.selected.isNotEmpty(),
                    onClick = onInstall, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ScanRow(entry: KmeerScanEntry, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val selectable = enabled && entry.status == KmeerScanEntry.Status.READY
    val preview = remember(entry.previewPng) {
        entry.previewPng?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    GlassCard(Modifier.fillMaxWidth().toggleable(checked, enabled = selectable, role = Role.Checkbox) { onToggle() },
        contentPadding = PaddingValues(Space.s)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(Kmeext.colors.track),
                contentAlignment = Alignment.Center) {
                if (preview == null) Icon(Icons.Outlined.Image, null, tint = Kmeext.colors.textSecondary)
                else Image(preview, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${entry.author ?: "作者未知"} · ${formatSize(entry.size)}",
                    style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary)
                when (entry.status) {
                    KmeerScanEntry.Status.INSTALLED -> Pill("已安装")
                    KmeerScanEntry.Status.DAMAGED -> Pill("文件损坏", tone = Tone.Warning)
                    KmeerScanEntry.Status.READY -> Unit
                }
            }
            Checkbox(checked = checked, onCheckedChange = null, enabled = selectable)
        }
    }
}

internal object PendingKmeerDiyImporter : KmeerDiyImporter {
    override suspend fun importProject(source: Uri): Result<KmeerDiyProject> =
        Result.failure(UnsupportedOperationException("DIY 工程解析等待互操作接入"))
}

private data class DiyEntry(val title: String, val project: KmeerDiyProject? = null, val error: String? = null)

@Composable
internal fun KmeerDiyScreen(onBack: () -> Unit, onStudio: () -> Unit, importer: KmeerDiyImporter = PendingKmeerDiyImporter) {
    val context = LocalContext.current
    val manager = LocalManager.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val entries = remember { mutableStateListOf<DiyEntry>() }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) scope.launch {
            busy = true
            try {
                val name = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
                }
                val result = if (name.endsWith(".cmoera.png", true)) importer.importProject(uri)
                    else Result.failure(IllegalArgumentException("请选择 .cmoera.png 工程文件"))
                entries.add(0, result.fold({ DiyEntry(it.name, it) },
                    { DiyEntry(name, error = it.message ?: "工程导入失败") }))
            } finally {
                busy = false
            }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ManagerPageHeader("导入 DIY 工程", onBack)
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.s)) {
            item {
                KmeextButton("选择 .cmoera.png", enabled = !busy,
                    onClick = { picker.launch(arrayOf("image/png", "application/octet-stream", "*/*")) })
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (entries.isEmpty()) Text("导入后可在工作室继续编辑", Modifier.padding(top = Space.s),
                    style = MaterialTheme.typography.bodyMedium)
            }
            items(entries) { entry ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(entry.title, style = MaterialTheme.typography.titleMedium)
                    entry.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Kmeext.colors.textSecondary) }
                    entry.project?.let { project ->
                        TextButton(onClick = {
                            scope.launch {
                                val result = manager.scheme.update {
                                    it.copy(name = project.name, baseId = project.moduleId, layers = emptyList(),
                                        overrides = project.overrides, perConversation = emptyMap())
                                }
                                if (result.isSuccess) onStudio() else snackbar.showSnackbar("无法打开这个工程")
                            }
                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("在工作室打开") }
                    }
                }
            }
        }
    }
}
