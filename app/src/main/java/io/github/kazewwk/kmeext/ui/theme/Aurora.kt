package io.github.kazewwk.kmeext.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The manager's backdrop: three soft color fields that drift slowly over the window color.
 * Drawing is a handful of radial gradients, so it stays cheap even while animating.
 */
@Composable
fun AuroraBackground(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = Kmeext.colors
    val phase = if (animate) {
        val transition = rememberInfiniteTransition(label = "aurora")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 28_000, easing = LinearEasing), RepeatMode.Restart),
            label = "aurora-phase",
        )
        value
    } else {
        0.12f
    }
    Box(modifier.background(colors.window)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val r = max(w, h)
            val t = phase * 2f * PI.toFloat()
            val blobs = listOf(
                Triple(Offset(w * (0.18f + 0.06f * cos(t)), h * (0.10f + 0.04f * sin(t))), r * 0.62f, colors.aurora[0]),
                Triple(Offset(w * (0.92f + 0.05f * sin(t + 1.7f)), h * (0.30f + 0.05f * cos(t + 1.7f))), r * 0.55f, colors.aurora[1]),
                Triple(Offset(w * (0.40f + 0.07f * cos(t + 3.4f)), h * (0.86f + 0.04f * sin(t + 3.4f))), r * 0.60f, colors.aurora[2]),
            )
            for ((center, radius, color) in blobs) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color, color.copy(alpha = color.alpha * 0.45f), Color.Transparent),
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            }
        }
        content()
    }
}
