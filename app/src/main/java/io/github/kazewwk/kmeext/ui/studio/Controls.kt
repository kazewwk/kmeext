package io.github.kazewwk.kmeext.ui.studio

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.ui.theme.GlassCard
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import java.util.Locale
import kotlin.math.roundToInt

/** A titled group of controls inside a panel. */
@Composable
fun ControlGroup(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (title != null) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = Kmeext.colors.textSecondary, modifier = Modifier.padding(start = Space.xxs))
        }
        GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = Space.m, vertical = Space.xs), content = content)
    }
}

@Composable
private fun RowLabel(label: String, overridden: Boolean, onReset: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (overridden) {
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(6.dp).clip(CircleShape).background(Kmeext.colors.accent).semantics { contentDescription = "已修改" })
        }
        if (overridden && onReset != null) {
            Icon(
                Icons.Rounded.RestartAlt,
                contentDescription = stringResource(R.string.action_reset),
                tint = Kmeext.colors.textTertiary,
                modifier = Modifier.padding(start = Space.xxs).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onReset).padding(Space.s),
            )
        }
    }
}

@Composable
fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    format: (Float) -> String = { if (range.endInclusive <= 2f) String.format(Locale.ROOT, "%.2f", it) else it.roundToInt().toString() },
    overridden: Boolean = false,
    onReset: (() -> Unit)? = null,
    onChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    // Local state keeps the thumb responsive while the debounced scheme update catches up.
    var local by remember(value) { mutableFloatStateOf(value) }
    Column(modifier.fillMaxWidth().padding(vertical = Space.xxs).alpha(if (enabled) 1f else 0.5f)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.defaultMinSize(minHeight = 32.dp)) {
            RowLabel(label, overridden, onReset, Modifier.weight(1f))
            Text(format(local), style = MaterialTheme.typography.labelMedium, color = Kmeext.colors.textSecondary)
        }
        KmeextSlider(
            value = local,
            onValueChange = { local = it; onChange(it) },
            range = range,
            steps = steps,
            enabled = enabled,
            onValueChangeFinished = onChangeFinished,
            modifier = Modifier.semantics { stateDescription = format(local) },
        )
    }
}

/**
 * The manager's slider: a soft 6dp track and a round white thumb with an accent core.
 * Replaces Material's split track, bar thumb and stop dot, which read as broken on glass cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KmeextSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val c = Kmeext.colors
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val thumbSize by animateDpAsState(if (dragged || pressed) 26.dp else 22.dp, label = "slider-thumb")
    val sliderColors = SliderDefaults.colors(
        thumbColor = c.accent,
        activeTrackColor = c.accent,
        inactiveTrackColor = c.track,
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledThumbColor = c.textTertiary,
        disabledActiveTrackColor = c.textTertiary,
        disabledInactiveTrackColor = c.track,
        disabledActiveTickColor = Color.Transparent,
        disabledInactiveTickColor = Color.Transparent,
    )
    val state = remember(steps, range) { SliderState(value = value, steps = steps, trackRange = range) }
    state.value = value
    Slider(
        state = state,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = sliderColors,
        interactionSource = interaction,
        thumb = {
            // Fixed 26dp slot so the grow animation never shifts the track.
            Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(thumbSize)
                        .shadow(if (enabled) 3.dp else 0.dp, CircleShape, ambientColor = c.accent, spotColor = c.accent)
                        .background(Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(8.dp).background(if (enabled) c.accent else c.textTertiary, CircleShape))
                }
            }
        },
        track = { state ->
            SliderDefaults.Track(
                sliderState = state,
                modifier = Modifier.height(6.dp),
                enabled = enabled,
                colors = sliderColors,
                drawStopIndicator = null,
                thumbTrackGapSize = 0.dp,
            )
        },
    )
}

/** Integer stepper with the value between the buttons, inside one recessed pill. */
@Composable
fun StepperRow(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    unit: String = "",
    overridden: Boolean = false,
    onReset: (() -> Unit)? = null,
) {
    val c = Kmeext.colors
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).padding(vertical = Space.xxs), verticalAlignment = Alignment.CenterVertically) {
        RowLabel(label, overridden, onReset, Modifier.weight(1f))
        Row(Modifier.clip(CircleShape).background(c.track), verticalAlignment = Alignment.CenterVertically) {
            StepperButton(Icons.Rounded.Remove, "减小$label", value > range.first) { onChange(value - 1) }
            Text(
                if (unit.isEmpty()) value.toString() else "$value $unit",
                style = MaterialTheme.typography.labelLarge,
                color = c.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(52.dp),
            )
            StepperButton(Icons.Rounded.Add, "增加$label", value < range.last) { onChange(value + 1) }
        }
    }
}

@Composable
private fun StepperButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val c = Kmeext.colors
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (enabled) c.accent else c.textTertiary.copy(alpha = 0.5f), modifier = Modifier.size(20.dp))
    }
}

@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    overridden: Boolean = false,
    onReset: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .defaultMinSize(minHeight = 52.dp)
            .padding(vertical = Space.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            RowLabel(label, overridden, onReset)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(Space.s))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = Kmeext.colors.accent, checkedThumbColor = Kmeext.colors.onAccent),
        )
    }
}

data class Choice<T>(val value: T, val label: String)

/** Single choice as a segmented control; scrolls horizontally when options overflow. */
@Composable
fun <T> SegmentedRow(
    label: String?,
    choices: List<Choice<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    overridden: Boolean = false,
    onReset: (() -> Unit)? = null,
    fillWidth: Boolean = false,
) {
    val colors = Kmeext.colors
    Column(modifier.fillMaxWidth().padding(vertical = Space.xxs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (label != null) RowLabel(label, overridden, onReset, Modifier.defaultMinSize(minHeight = 32.dp))
        Row(
            Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState()))
                .clip(RoundedCornerShape(14.dp))
                .background(colors.track)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            choices.forEach { c ->
                val isSel = c.value == selected
                val bg by animateColorAsState(if (isSel) colors.raised else Color.Transparent, label = "seg")
                Text(
                    c.label,
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = if (isSel) colors.textPrimary else colors.textSecondary,
                    modifier = Modifier
                        .then(if (fillWidth) Modifier.weight(1f) else Modifier)
                        .clip(RoundedCornerShape(11.dp))
                        .background(bg)
                        .semantics { this.selected = isSel }
                        .clickable(role = Role.RadioButton) { onSelect(c.value) }
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .padding(horizontal = Space.s, vertical = 14.dp),
                )
            }
        }
    }
}

/** Multi choice chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipsRow(
    label: String?,
    choices: List<Choice<T>>,
    selected: Set<T>,
    onToggle: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Kmeext.colors
    Column(modifier.fillMaxWidth().padding(vertical = Space.xxs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (label != null) Text(label, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            choices.forEach { c ->
                val isSel = c.value in selected
                Text(
                    c.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSel) colors.accent else colors.textSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isSel) colors.accentSoft else Color.Transparent)
                        .border(1.dp, if (isSel) colors.accent.copy(alpha = 0.4f) else colors.divider, CircleShape)
                        .semantics { this.selected = isSel }
                        .clickable(role = Role.Checkbox) { onToggle(c.value) }
                        .defaultMinSize(minHeight = 40.dp)
                        .padding(horizontal = Space.s, vertical = 10.dp),
                )
            }
        }
    }
}

/** A color value with a swatch; tapping opens the picker. */
@Composable
fun ColorRow(
    label: String,
    color: Color?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overridden: Boolean = false,
    onReset: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 52.dp).padding(vertical = Space.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowLabel(label, overridden, onReset, Modifier.weight(1f))
        Text(
            color?.let { hex(it) } ?: stringResource(R.string.studio_inherit),
            style = MaterialTheme.typography.labelMedium,
            color = if (color == null) Kmeext.colors.textTertiary else Kmeext.colors.textSecondary,
        )
        Spacer(Modifier.width(Space.s))
        Swatch(color, Modifier.size(32.dp))
    }
}

/** Color chip over a checkerboard so transparency is visible. */
@Composable
fun Swatch(color: Color?, modifier: Modifier = Modifier, selected: Boolean = false) {
    val colors = Kmeext.colors
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.accent else colors.divider, RoundedCornerShape(10.dp)),
    ) {
        Canvas(Modifier.matchParentSize()) {
            if (color == null) {
                // Unset: an empty chip with a diagonal stroke, distinct from a transparent color.
                drawRect(colors.track)
                drawLine(colors.textTertiary, Offset(size.width * 0.2f, size.height * 0.8f), Offset(size.width * 0.8f, size.height * 0.2f), strokeWidth = 1.5.dp.toPx())
                return@Canvas
            }
            val cell = 6.dp.toPx()
            val cols = (size.width / cell).toInt() + 1
            val rows = (size.height / cell).toInt() + 1
            for (r in 0 until rows) for (c in 0 until cols) {
                drawRect(
                    if ((r + c) % 2 == 0) Color(0xFFE6E6E6) else Color.White,
                    Offset(c * cell, r * cell),
                    Size(cell, cell),
                )
            }
            drawRect(color)
        }
    }
}

/** A file-backed asset (image, video, font) with pick and clear actions. */
@Composable
fun AssetRow(
    label: String,
    value: String?,
    onPick: () -> Unit,
    onClear: (() -> Unit)?,
    modifier: Modifier = Modifier,
    overridden: Boolean = false,
) {
    Row(
        modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(vertical = Space.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Kmeext.colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Image, null, tint = Kmeext.colors.accent, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(Space.s))
        Column(Modifier.weight(1f)) {
            RowLabel(label, overridden, null)
            Text(
                when {
                    value == null -> stringResource(R.string.studio_not_set)
                    value.startsWith("#") || value.startsWith("rgba(") || value.startsWith("@color/") -> stringResource(R.string.studio_color_value, value)
                    else -> value.substringAfterLast('/')
                },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (value != null && onClear != null) {
            Text(
                stringResource(R.string.action_clear),
                style = MaterialTheme.typography.labelLarge,
                color = Kmeext.colors.textSecondary,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClear).padding(horizontal = Space.xs, vertical = 12.dp),
            )
        }
        Text(
            stringResource(R.string.action_pick),
            style = MaterialTheme.typography.labelLarge,
            color = Kmeext.colors.accent,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onPick).padding(horizontal = Space.xs, vertical = 12.dp),
        )
    }
}

fun hex(c: Color): String {
    val a = (c.alpha * 255).roundToInt()
    val r = (c.red * 255).roundToInt()
    val g = (c.green * 255).roundToInt()
    val b = (c.blue * 255).roundToInt()
    return if (a == 255) String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b) else String.format(Locale.ROOT, "#%02X%02X%02X%02X", a, r, g, b)
}
