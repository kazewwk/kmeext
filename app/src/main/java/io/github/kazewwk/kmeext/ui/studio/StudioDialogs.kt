package io.github.kazewwk.kmeext.ui.studio

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.SubThemeExport
import io.github.kazewwk.kmeext.manager.api.ThemeKind
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.components.ButtonStyle
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.EmptyState
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// Sources (mix layers)

private val MixCategories = listOf(
    "surfaces.**" to R.string.cat_background,
    "tokens.material.**" to R.string.cat_material,
    "tokens.color.**" to R.string.cat_colors,
    "components.bubble.**" to R.string.cat_bubble,
    "components.titleBar.**" to R.string.part_title_bar,
    "components.tabBar.**" to R.string.part_tab_bar,
    "components.inputBar.**" to R.string.part_input_bar,
    "components.avatar.**" to R.string.cat_avatar,
    "tokens.font.**" to R.string.cat_font,
    "effects.**" to R.string.cat_effects,
)

@Composable
fun SourcesPanel() {
    val manager = LocalManager.current
    val scope = rememberCoroutineScope()
    val scheme by manager.scheme.active.collectAsStateWithLifecycle()
    val themes by manager.themes.themes.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    fun nameOf(id: String) = themes.firstOrNull { it.id == id }?.name ?: id
    fun update(layers: List<MixLayer>) = scope.launch {
        manager.scheme.update { it.copy(layers = layers, updatedAtMillis = System.currentTimeMillis()) }
    }

    PanelColumn {
        ControlGroup(stringResource(R.string.sources_base)) {
            ListRow(nameOf(scheme.baseId), summary = scheme.baseId, icon = Icons.Outlined.Layers, contentPadding = PaddingValues(vertical = Space.xs))
        }
        Text(stringResource(R.string.sources_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Space.xxs))
        if (scheme.layers.isEmpty()) {
            EmptyState(Icons.Outlined.Layers, stringResource(R.string.sources_empty_title), stringResource(R.string.sources_empty_body))
        }
        scheme.layers.forEachIndexed { index, layer ->
            ControlGroup(stringResource(R.string.sources_layer, index + 1)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(nameOf(layer.themeId), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    SmallIcon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.sources_move_up), index > 0) {
                        update(scheme.layers.toMutableList().apply { add(index - 1, removeAt(index)) })
                    }
                    SmallIcon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.sources_move_down), index < scheme.layers.lastIndex) {
                        update(scheme.layers.toMutableList().apply { add(index + 1, removeAt(index)) })
                    }
                    SmallIcon(Icons.Outlined.Delete, stringResource(R.string.action_delete), true) {
                        update(scheme.layers.filterIndexed { i, _ -> i != index })
                    }
                }
                val included = if (layer.include.isEmpty()) MixCategories.map { it.first }.toSet() else layer.include.toSet()
                ChipsRow(
                    stringResource(R.string.sources_takes),
                    MixCategories.map { (glob, label) -> Choice(glob, stringResource(label)) },
                    included,
                    { glob ->
                        val next = if (glob in included) included - glob else included + glob
                        val include = if (next.size == MixCategories.size) emptyList() else MixCategories.map { it.first }.filter { it in next }
                        update(scheme.layers.mapIndexed { i, l -> if (i == index) l.copy(include = include) else l })
                    },
                )
            }
        }
        KmeextButton(stringResource(R.string.sources_add), { adding = true }, style = ButtonStyle.Tonal, icon = Icons.Rounded.Add, modifier = Modifier.fillMaxWidth())
    }

    if (adding) {
        val candidates = themes.filter { it.kind == ThemeKind.SUB && scheme.layers.none { l -> l.themeId == it.id } }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.sources_add)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (candidates.isEmpty()) Text(stringResource(R.string.sources_no_candidates))
                    candidates.forEachIndexed { i, t ->
                        if (i > 0) Divider(inset = 0.dp)
                        ListRow(t.name, summary = t.author, onClick = {
                            adding = false
                            update(scheme.layers + MixLayer(t.id))
                        }, contentPadding = PaddingValues(vertical = Space.xs))
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun SmallIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (enabled) Kmeext.colors.textSecondary else Kmeext.colors.textTertiary.copy(alpha = 0.4f), modifier = Modifier.size(20.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// NinePatch editor

/**
 * Marks the stretchable center of a bubble image. The four guides are insets in image pixels
 * (left, top, right, bottom); the region between them stretches and also bounds the text.
 */
@Composable
fun NinePatchEditorDialog(request: NinePatchRequest, onDismiss: () -> Unit, onSave: (List<Int>) -> Unit) {
    val manager = LocalManager.current
    val image by produceState<ImageBitmap?>(null, request.assetPath) {
        value = withContext(Dispatchers.IO) {
            runCatching { manager.themes.openImage(ImageRef.UserAsset(request.assetPath))?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Kmeext.colors.window)) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(Space.m),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                Text(stringResource(R.string.ninepatch_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.ninepatch_hint), style = MaterialTheme.typography.bodySmall)
                val img = image
                if (img == null) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.ninepatch_loading), color = Kmeext.colors.textSecondary)
                    }
                    KmeextButton(stringResource(R.string.action_cancel), onDismiss, style = ButtonStyle.Outline, modifier = Modifier.fillMaxWidth())
                } else {
                    NinePatchEditor(img, Modifier.fillMaxWidth().weight(1f), onCancel = onDismiss, onSave = onSave)
                }
            }
        }
    }
}

@Composable
private fun NinePatchEditor(image: ImageBitmap, modifier: Modifier, onCancel: () -> Unit, onSave: (List<Int>) -> Unit) {
    val w = image.width.toFloat()
    val h = image.height.toFloat()
    var left by remember { mutableFloatStateOf(w * 0.4f) }
    var right by remember { mutableFloatStateOf(w * 0.4f) }
    var top by remember { mutableFloatStateOf(h * 0.4f) }
    var bottom by remember { mutableFloatStateOf(h * 0.4f) }
    val accent = Kmeext.colors.accent

    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.m)) {
        GlassCard(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(Space.m)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(w / h)) {
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(w, h) {
                            var target = 0
                            detectDragGestures(
                                onDragStart = { o ->
                                    val sx = size.width / w; val sy = size.height / h
                                    val d = listOf(
                                        kotlin.math.abs(o.x - left * sx), kotlin.math.abs(o.x - (w - right) * sx),
                                        kotlin.math.abs(o.y - top * sy), kotlin.math.abs(o.y - (h - bottom) * sy),
                                    )
                                    target = d.indices.minBy { d[it] }
                                },
                            ) { change, _ ->
                                val sx = size.width / w; val sy = size.height / h
                                val px = (change.position.x / sx).coerceIn(0f, w)
                                val py = (change.position.y / sy).coerceIn(0f, h)
                                when (target) {
                                    0 -> left = px.coerceAtMost(w - right - 1)
                                    1 -> right = (w - px).coerceAtMost(w - left - 1)
                                    2 -> top = py.coerceAtMost(h - bottom - 1)
                                    3 -> bottom = (h - py).coerceAtMost(h - top - 1)
                                }
                            }
                        },
                    ) {
                        val sx = size.width / w; val sy = size.height / h
                        drawImage(image, srcOffset = IntOffset.Zero, srcSize = IntSize(image.width, image.height), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                        val stretch = Rect(left * sx, top * sy, size.width - right * sx, size.height - bottom * sy)
                        drawRect(accent.copy(alpha = 0.16f), stretch.topLeft, stretch.size)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        val stroke = Stroke(2.dp.toPx(), pathEffect = dash)
                        drawLine(accent, Offset(stretch.left, 0f), Offset(stretch.left, size.height), stroke.width, pathEffect = dash)
                        drawLine(accent, Offset(stretch.right, 0f), Offset(stretch.right, size.height), stroke.width, pathEffect = dash)
                        drawLine(accent, Offset(0f, stretch.top), Offset(size.width, stretch.top), stroke.width, pathEffect = dash)
                        drawLine(accent, Offset(0f, stretch.bottom), Offset(size.width, stretch.bottom), stroke.width, pathEffect = dash)
                        listOf(
                            Offset(stretch.left, size.height / 2), Offset(stretch.right, size.height / 2),
                            Offset(size.width / 2, stretch.top), Offset(size.width / 2, stretch.bottom),
                        ).forEach { drawCircle(Color.White, 9.dp.toPx(), it); drawCircle(accent, 6.dp.toPx(), it) }
                        drawRect(Color.Transparent, Offset.Zero, Size(size.width, size.height))
                    }
                }
            }
        }
        Text(
            stringResource(R.string.ninepatch_values, left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt()),
            style = MaterialTheme.typography.labelMedium,
            color = Kmeext.colors.textSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            KmeextButton(stringResource(R.string.action_cancel), onCancel, style = ButtonStyle.Outline, modifier = Modifier.weight(1f))
            KmeextButton(stringResource(R.string.action_save), { onSave(listOf(left, top, right, bottom).map { it.roundToInt() }) }, modifier = Modifier.weight(1f))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Export as sub theme

@Composable
fun ExportSubThemeDialog(onDismiss: () -> Unit, onExport: (SubThemeExport, Uri) -> Unit) {
    var name by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    val id = remember(name, author) { suggestId(author, name) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) onExport(SubThemeExport(id = id, name = name.trim(), author = author.trim(), version = "1.0.0", description = null), uri)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.studio_export_sub)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Text(stringResource(R.string.export_hint), style = MaterialTheme.typography.bodySmall)
                Field(stringResource(R.string.export_name), name) { name = it }
                Field(stringResource(R.string.export_author), author) { author = it }
                Text("ID：$id", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && author.isNotBlank(), onClick = { launcher.launch("$id.kxtheme") }) {
                Text(stringResource(R.string.action_export))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Kmeext.colors.textSecondary)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Kmeext.colors.textPrimary),
            cursorBrush = SolidColor(Kmeext.colors.accent),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Kmeext.colors.divider).padding(Space.s),
        )
    }
}

internal fun suggestId(author: String, name: String): String {
    fun slug(s: String) = s.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("").trim('-').replace(Regex("-+"), "-")
    val a = slug(author).ifEmpty { "user" }
    val n = slug(name).ifEmpty { "theme${(name.hashCode() and 0xFFFF).toString(16)}" }
    return "io.github.$a.$n"
}
