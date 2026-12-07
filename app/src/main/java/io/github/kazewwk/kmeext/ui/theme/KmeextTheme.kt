package io.github.kazewwk.kmeext.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colors that Material's scheme does not cover: glass surfaces, aurora blobs and status hues. */
@Immutable
data class KmeextColors(
    val dark: Boolean,
    val window: Color,
    val glass: Color,
    val glassStrong: Color,
    val glassStroke: Color,
    val glassHighlight: Color,
    /** Near-opaque surface for chrome that floats over scrolling content (bottom navigation). */
    val bar: Color,
    /** Recessed track behind segmented controls. */
    val track: Color,
    val aurora: List<Color>,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val divider: Color,
    val scrim: Color,
    /** Raised fill for the selected segment and chips: lighter than [track] in both modes. */
    val raised: Color,
)

private val LightColors = KmeextColors(
    dark = false,
    window = Color(0xFFF6F5FB),
    glass = Color(0x9EFFFFFF),
    glassStrong = Color(0xD9FFFFFF),
    glassStroke = Color(0xB3FFFFFF),
    glassHighlight = Color(0x66FFFFFF),
    bar = Color(0xF5FFFFFF),
    track = Color(0x0F1B1A22),
    aurora = listOf(Color(0x477C6CF2), Color(0x40F29BC4), Color(0x3854C7EC)),
    textPrimary = Color(0xFF1B1A22),
    textSecondary = Color(0xFF5F5C6E),
    textTertiary = Color(0xFF8D8A9C),
    accent = Color(0xFF6551D5),
    accentSoft = Color(0x1F7C6CF2),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF236A48),
    warning = Color(0xFF905000),
    danger = Color(0xFFAC2A37),
    divider = Color(0x14000000),
    scrim = Color(0x52000000),
    raised = Color(0xF7FFFFFF),
)

private val DarkColors = KmeextColors(
    dark = true,
    window = Color(0xFF0E0D14),
    glass = Color(0x991B1A24),
    glassStrong = Color(0xE01B1A24),
    glassStroke = Color(0x14FFFFFF),
    glassHighlight = Color(0x0FFFFFFF),
    bar = Color(0xF21B1A24),
    track = Color(0x1FFFFFFF),
    aurora = listOf(Color(0x4D6F5CF0), Color(0x40D0679E), Color(0x382F8FB0)),
    textPrimary = Color(0xFFEDEBF5),
    textSecondary = Color(0xFFB0ADBF),
    textTertiary = Color(0xFF807D90),
    accent = Color(0xFFA99BFF),
    accentSoft = Color(0x29A99BFF),
    onAccent = Color(0xFF17132E),
    success = Color(0xFF4CC38A),
    warning = Color(0xFFF5B547),
    danger = Color(0xFFFF6369),
    divider = Color(0x14FFFFFF),
    scrim = Color(0x8C000000),
    raised = Color(0x33FFFFFF),
)

val LocalKmeextColors = staticCompositionLocalOf { LightColors }

/** Spacing scale from docs/MANAGER_UI.md. Only these values are used for padding and gaps. */
object Space {
    val xxs = 4.dp
    val xs = 8.dp
    val s = 12.dp
    val m = 16.dp
    val l = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
}

object Radius {
    val card = 24.dp
    val block = 16.dp
    val control = 14.dp
}

private val KmeextShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(Radius.control),
    medium = RoundedCornerShape(Radius.block),
    large = RoundedCornerShape(Radius.card),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun typography(colors: KmeextColors): Typography {
    val base = TextStyle(color = colors.textPrimary)
    return Typography(
        displaySmall = base.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold),
        headlineSmall = base.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = base.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = base.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = base.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        bodyLarge = base.copy(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = base.copy(fontSize = 12.sp, lineHeight = 16.sp, color = colors.textSecondary),
        labelLarge = base.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        labelMedium = base.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
        labelSmall = base.copy(fontSize = 12.sp, lineHeight = 16.sp, color = colors.textSecondary),
    )
}

private fun materialScheme(c: KmeextColors): ColorScheme {
    val scheme = if (c.dark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        primary = c.accent,
        onPrimary = c.onAccent,
        primaryContainer = c.accentSoft,
        onPrimaryContainer = c.accent,
        secondary = c.accent,
        onSecondary = c.onAccent,
        background = c.window,
        onBackground = c.textPrimary,
        surface = c.glassStrong,
        onSurface = c.textPrimary,
        surfaceVariant = c.glass,
        onSurfaceVariant = c.textSecondary,
        surfaceContainerHigh = if (c.dark) Color(0xFF22212C) else Color(0xFFFFFFFF),
        surfaceContainer = if (c.dark) Color(0xFF1B1A24) else Color(0xFFFBFAFE),
        surfaceContainerLow = if (c.dark) Color(0xFF16151E) else Color(0xFFF7F6FC),
        outline = c.textTertiary,
        outlineVariant = c.divider,
        error = c.danger,
        onError = Color.White,
        scrim = c.scrim,
    )
}

@Composable
fun KmeextTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkColors else LightColors
    CompositionLocalProvider(LocalKmeextColors provides colors) {
        MaterialTheme(
            colorScheme = materialScheme(colors),
            typography = typography(colors),
            shapes = KmeextShapes,
            content = content,
        )
    }
}

object Kmeext {
    val colors: KmeextColors
        @Composable get() = LocalKmeextColors.current
}
