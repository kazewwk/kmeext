package io.github.kazewwk.kmeext.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.ui.components.ButtonStyle
import io.github.kazewwk.kmeext.ui.components.KmeextButton
import io.github.kazewwk.kmeext.ui.preview.parseColor
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import android.graphics.Color as AndroidColor

/** HSV + alpha color picker in a bottom sheet, with hex entry and quick swatches. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPickerSheet(
    title: String,
    initial: Color,
    onDismiss: () -> Unit,
    onPick: (Color) -> Unit,
    swatches: List<Color> = DefaultSwatches,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Kmeext.colors.glassStrong) {
        ColorPicker(title, initial, onPick = { onPick(it); onDismiss() }, onCancel = onDismiss, swatches = swatches)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPicker(
    title: String,
    initial: Color,
    onPick: (Color) -> Unit,
    onCancel: () -> Unit,
    swatches: List<Color> = DefaultSwatches,
    modifier: Modifier = Modifier,
) {
    val hsv = remember(initial) {
        FloatArray(3).also {
            AndroidColor.colorToHSV(
                AndroidColor.rgb((initial.red * 255).toInt(), (initial.green * 255).toInt(), (initial.blue * 255).toInt()),
                it,
            )
        }
    }
    var hue by remember(initial) { mutableFloatStateOf(hsv[0]) }
    var sat by remember(initial) { mutableFloatStateOf(hsv[1]) }
    var value by remember(initial) { mutableFloatStateOf(hsv[2]) }
    var alpha by remember(initial) { mutableFloatStateOf(initial.alpha) }
    val current = Color.hsv(hue, sat, value, alpha)
    var hexText by remember(current) { mutableStateOf(hex(current)) }

    fun setColor(c: Color) {
        val out = FloatArray(3)
        AndroidColor.colorToHSV(AndroidColor.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()), out)
        hue = out[0]; sat = out[1]; value = out[2]; alpha = c.alpha
    }

    Column(
        modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.m).padding(bottom = Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Swatch(initial, Modifier.size(width = 28.dp, height = 28.dp))
            Spacer(Modifier.width(6.dp))
            Text("→", color = Kmeext.colors.textTertiary)
            Spacer(Modifier.width(6.dp))
            Swatch(current, Modifier.size(width = 28.dp, height = 28.dp))
        }

        SatValPlane(hue, sat, value, onChange = { s, v -> sat = s; value = v }, modifier = Modifier.fillMaxWidth().aspectRatio(1.6f))
        HueBar(hue, onChange = { hue = it }, modifier = Modifier.fillMaxWidth().height(28.dp))
        AlphaBar(Color.hsv(hue, sat, value), alpha, onChange = { alpha = it }, modifier = Modifier.fillMaxWidth().height(28.dp))

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Text("HEX", style = MaterialTheme.typography.labelMedium, color = Kmeext.colors.textTertiary)
            BasicTextField(
                value = hexText,
                onValueChange = { t ->
                    hexText = t.uppercase().take(9)
                    parseColor(hexText)?.let { setColor(it) }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Kmeext.colors.textPrimary),
                cursorBrush = SolidColor(Kmeext.colors.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { parseColor(hexText)?.let { setColor(it) } }),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Kmeext.colors.divider)
                    .padding(horizontal = Space.s, vertical = Space.s),
            )
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            swatches.forEach { c ->
                Swatch(
                    c,
                    Modifier.size(36.dp).clickable(role = Role.Button) { setColor(c) }.semantics { contentDescription = hex(c) },
                    selected = hex(c) == hex(current),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            KmeextButton(stringResource(R.string.action_cancel), onCancel, style = ButtonStyle.Outline, modifier = Modifier.weight(1f))
            KmeextButton(stringResource(R.string.action_confirm), { onPick(current) }, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun SatValPlane(hue: Float, sat: Float, value: Float, onChange: (Float, Float) -> Unit, modifier: Modifier) {
    val pure = Color.hsv(hue, 1f, 1f)
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                fun update(o: Offset) = onChange((o.x / size.width).coerceIn(0f, 1f), 1f - (o.y / size.height).coerceIn(0f, 1f))
                detectTapGestures { update(it) }
            }
            .pointerInput(Unit) {
                fun update(o: Offset) = onChange((o.x / size.width).coerceIn(0f, 1f), 1f - (o.y / size.height).coerceIn(0f, 1f))
                detectDragGestures(onDragStart = { update(it) }) { change, _ -> update(change.position) }
            }
            .semantics { contentDescription = "饱和度与明度" },
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val c = Offset(sat * size.width, (1f - value) * size.height)
            drawCircle(Color.White, 10.dp.toPx(), c, style = Stroke(3.dp.toPx()))
            drawCircle(Color.Black.copy(alpha = 0.25f), 11.5.dp.toPx(), c, style = Stroke(1.dp.toPx()))
        }
    }
}

@Composable
private fun HueBar(hue: Float, onChange: (Float) -> Unit, modifier: Modifier) {
    val stops = remember { (0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }.let { it.dropLast(1) + Color.hsv(359.9f, 1f, 1f) } }
    Box(
        modifier
            .pointerInput(Unit) { detectTapGestures { onChange((it.x / size.width).coerceIn(0f, 1f) * 359.9f) } }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { onChange((it.x / size.width).coerceIn(0f, 1f) * 359.9f) }) { change, _ ->
                    onChange((change.position.x / size.width).coerceIn(0f, 1f) * 359.9f)
                }
            }
            .semantics { contentDescription = "色相" },
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawRoundRect(Brush.horizontalGradient(stops), cornerRadius = CornerRadius(size.height / 2))
            val x = hue / 359.9f * size.width
            drawCircle(Color.White, size.height / 2 - 2.dp.toPx(), Offset(x.coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2), style = Stroke(3.dp.toPx()))
        }
    }
}

@Composable
private fun AlphaBar(color: Color, alpha: Float, onChange: (Float) -> Unit, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, Kmeext.colors.divider, RoundedCornerShape(14.dp))
            .pointerInput(Unit) { detectTapGestures { onChange((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { onChange((it.x / size.width).coerceIn(0f, 1f)) }) { change, _ ->
                    onChange((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
            .semantics { contentDescription = "透明度" },
    ) {
        Swatch(Color.Transparent, Modifier.matchParentSize())
        Canvas(Modifier.matchParentSize()) {
            drawRect(Brush.horizontalGradient(listOf(color.copy(alpha = 0f), color.copy(alpha = 1f))))
            val x = alpha * size.width
            drawCircle(Color.White, size.height / 2 - 2.dp.toPx(), Offset(x.coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2), style = Stroke(3.dp.toPx()))
        }
    }
}

val DefaultSwatches = listOf(
    Color(0xFFFFFFFF), Color(0xFF1F1F1F), Color(0x66FFFFFF), Color(0x33000000),
    Color(0xFFE86A92), Color(0xFFFF8FB1), Color(0xFF7C6CF2), Color(0xFF5B8CFF),
    Color(0xFF3CC8B4), Color(0xFF30A46C), Color(0xFFF5A524), Color(0xFFE5484D),
)
