package io.github.kazewwk.kmeext.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp

enum class GlassLevel { Regular, Strong, Bar }

/**
 * A frosted surface: translucent fill, a top-lit sheen and a hairline inner stroke.
 * The aurora behind the manager is already soft, so a translucent fill reads as frosted glass
 * without the cost of a live backdrop blur.
 */
fun Modifier.glass(
    colors: KmeextColors,
    shape: Shape = RoundedCornerShape(Radius.card),
    level: GlassLevel = GlassLevel.Regular,
): Modifier = this
    .clip(shape)
    .background(
        when (level) {
            GlassLevel.Regular -> colors.glass
            GlassLevel.Strong -> colors.glassStrong
            GlassLevel.Bar -> colors.bar
        },
        shape,
    )
    .drawWithCache {
        val sheen = Brush.verticalGradient(
            0f to colors.glassHighlight,
            0.45f to Color.Transparent,
            startY = 0f,
            endY = size.height,
        )
        onDrawBehind { drawRect(sheen) }
    }
    .border(
        BorderStroke(
            width = Dp.Hairline,
            brush = Brush.linearGradient(
                listOf(colors.glassStroke, colors.glassStroke.copy(alpha = colors.glassStroke.alpha * 0.35f)),
                start = Offset.Zero,
                end = Offset.Infinite,
            ),
        ),
        shape,
    )

/** Scales a pressed element to 0.97 per the motion spec. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.97f else 1f, tween(120), label = "press")
    return this.scale(s)
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.card),
    level: GlassLevel = GlassLevel.Regular,
    contentPadding: PaddingValues = PaddingValues(Space.m),
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Kmeext.colors
    val interaction = remember { MutableInteractionSource() }
    val base = if (onClick != null) modifier.pressScale(interaction) else modifier
    Column(
        base
            .glass(colors, shape, level)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = ripple(color = colors.accent),
                        onClickLabel = onClickLabel,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun GlassBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.block),
    level: GlassLevel = GlassLevel.Regular,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.glass(Kmeext.colors, shape, level), content = content)
}
