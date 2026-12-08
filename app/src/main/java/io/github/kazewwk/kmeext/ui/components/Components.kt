package io.github.kazewwk.kmeext.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.ui.theme.Radius
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.pressScale

enum class Tone { Neutral, Accent, Success, Warning, Danger }

@Composable
fun toneColor(tone: Tone): Color {
    val c = Kmeext.colors
    return when (tone) {
        Tone.Neutral -> c.textSecondary
        Tone.Accent -> c.accent
        Tone.Success -> c.success
        Tone.Warning -> c.warning
        Tone.Danger -> c.danger
    }
}

/**
 * Small rounded label: status, kind badges, filters.
 * Set [onImage] when the pill sits over artwork: it then gets a near-opaque window backing so the
 * label keeps its contrast whatever the picture underneath looks like.
 */
@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Neutral,
    dot: Boolean = false,
    icon: ImageVector? = null,
    onImage: Boolean = false,
) {
    val color = toneColor(tone)
    val colors = Kmeext.colors
    Row(
        modifier
            .clip(CircleShape)
            .then(if (onImage) Modifier.background(colors.window.copy(alpha = 0.9f)) else Modifier)
            .background(color.copy(alpha = if (colors.dark) 0.18f else 0.12f))
            .padding(horizontal = Space.s - 2.dp, vertical = Space.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dot) Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

/**
 * Fades scrolled content out under the page header instead of cutting it with a hard line.
 * Put it before the scroll modifier so the mask stays fixed to the viewport. [progress] is 0 at
 * the top of the list and 1 once the content has scrolled past [height].
 */
fun Modifier.scrollEdgeFade(progress: () -> Float, height: Dp = 24.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val amount = progress().coerceIn(0f, 1f)
            if (amount > 0f) {
                val edge = height.toPx()
                drawRect(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 1f - amount), 1f to Color.Black, startY = 0f, endY = edge),
                    size = Size(size.width, edge),
                    blendMode = BlendMode.DstIn,
                )
            }
        }

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Space.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            TextAction(action, onAction)
        }
    }
}

@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone = Tone.Accent) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = toneColor(tone),
        modifier = modifier
            .clip(RoundedCornerShape(Radius.control))
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = Space.s, vertical = 14.dp),
    )
}

enum class ButtonStyle { Filled, Tonal, Outline, Danger }

@Composable
fun KmeextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.Filled,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val c = Kmeext.colors
    val (bg, fg) = when (style) {
        ButtonStyle.Filled -> c.accent to c.onAccent
        ButtonStyle.Tonal -> c.accentSoft to c.accent
        ButtonStyle.Outline -> Color.Transparent to c.textPrimary
        ButtonStyle.Danger -> c.danger.copy(alpha = 0.12f) to c.danger
    }
    val interaction = remember { MutableInteractionSource() }
    val active = enabled && !loading
    val alpha by animateFloatAsState(if (enabled) 1f else 0.4f, label = "btn-alpha")
    Row(
        modifier
            .pressScale(interaction)
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(Radius.control))
            .background(bg.copy(alpha = bg.alpha * alpha))
            .then(
                if (style == ButtonStyle.Outline) {
                    Modifier.background(c.glass.copy(alpha = 0.6f))
                } else {
                    Modifier
                },
            )
            .clickable(
                enabled = active,
                interactionSource = interaction,
                indication = ripple(color = fg),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = Space.m, vertical = Space.s),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(16.dp), color = fg, strokeWidth = 2.dp)
            Spacer(Modifier.width(Space.xs))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg.copy(alpha = alpha), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Space.xs))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = alpha), maxLines = 1)
    }
}

/** Circular progress with the value centered, for adaptation coverage. */
@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    stroke: Dp = 5.dp,
    tone: Tone = Tone.Accent,
    label: String? = null,
) {
    val color = toneColor(tone)
    val track = Kmeext.colors.divider
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(600), label = "ring")
    Box(modifier.size(size).semantics { contentDescription = label ?: "${(progress * 100).toInt()}%" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val s = stroke.toPx()
            val inset = s / 2
            val arcSize = Size(this.size.width - s, this.size.height - s)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(s))
            drawArc(color, -90f, 360f * animated, false, Offset(inset, inset), arcSize, style = Stroke(s, cap = StrokeCap.Round))
        }
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Kmeext.colors.textPrimary)
        }
    }
}

/** Shimmering placeholder block for loading states. */
@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: RoundedCornerShape = RoundedCornerShape(Radius.control)) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val x by transition.animateFloat(
        -1f, 2f,
        infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "skeleton-x",
    )
    val base = Kmeext.colors.divider
    val shine = Kmeext.colors.glassHighlight
    Box(
        modifier
            .clip(shape)
            .background(base)
            .background(
                Brush.linearGradient(
                    listOf(Color.Transparent, shine, Color.Transparent),
                    start = Offset(x * 600f, 0f),
                    end = Offset(x * 600f + 400f, 200f),
                ),
            ),
    )
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = Space.xxl, horizontal = Space.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(listOf(Kmeext.colors.accentSoft, Kmeext.colors.aurora[1].copy(alpha = 0.25f))),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Kmeext.colors.accent, modifier = Modifier.size(32.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = Kmeext.colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(Space.xs))
            KmeextButton(action, onAction)
        }
    }
}

/** A tappable row inside a glass card: icon, title, optional summary and trailing slot. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = Space.m, vertical = Space.s),
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .defaultMinSize(minHeight = 56.dp)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        if (icon != null) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background((iconTint ?: Kmeext.colors.accent).copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = iconTint ?: Kmeext.colors.accent, modifier = Modifier.size(20.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke(this)
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier, inset: Dp = Space.m) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = inset)
            .height(Dp.Hairline)
            .background(Kmeext.colors.divider),
    )
}
