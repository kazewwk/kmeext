package io.github.kazewwk.kmeext.render

import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal fun gradient(spec: BackgroundSpec.Gradient, width: Float, height: Float): Shader? {
    val stops = spec.stops.sortedBy { it.position }
    if (stops.size < 2 || width <= 0f || height <= 0f) return null
    val colors = IntArray(stops.size) { stops[it].color }
    val offsets = FloatArray(stops.size) { stops[it].position.coerceIn(0f, 1f) }
    val cx = width / 2f
    val cy = height / 2f
    return when (spec.kind) {
        GradientKind.LINEAR -> {
            val radians = Math.toRadians(spec.angle.toDouble())
            val x = sin(radians).toFloat()
            val y = -cos(radians).toFloat()
            val distance = abs(x) * cx + abs(y) * cy
            LinearGradient(cx - x * distance, cy - y * distance, cx + x * distance, cy + y * distance,
                colors, offsets, Shader.TileMode.CLAMP)
        }
        GradientKind.RADIAL -> RadialGradient(cx, cy, hypot(cx, cy), colors, offsets, Shader.TileMode.CLAMP)
        GradientKind.SWEEP -> SweepGradient(cx, cy, colors, offsets)
    }
}

/** Precompute the filters so cycling the hue during draw only switches references. */
internal fun hueFilters(): Array<android.graphics.ColorMatrixColorFilter> = Array(120) { step ->
    val angle = step * (2.0 * Math.PI / 120.0)
    val c = cos(angle).toFloat()
    val s = sin(angle).toFloat()
    android.graphics.ColorMatrixColorFilter(floatArrayOf(
        .213f + c * .787f - s * .213f, .715f - c * .715f - s * .715f, .072f - c * .072f + s * .928f, 0f, 0f,
        .213f - c * .213f + s * .143f, .715f + c * .285f + s * .140f, .072f - c * .072f - s * .283f, 0f, 0f,
        .213f - c * .213f - s * .787f, .715f - c * .715f + s * .715f, .072f + c * .928f + s * .072f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    ))
}
