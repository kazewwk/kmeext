package io.github.kazewwk.kmeext.ui.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.ResolvedPreview
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.components.Skeleton
import kotlin.math.min
import kotlin.math.roundToInt

/** Virtual phone size the mock screens are laid out at before scaling to fit. */
val PhoneWidth: Dp = 360.dp
val PhoneHeight: Dp = 740.dp

/**
 * Lays [content] out at the virtual phone size and scales it uniformly to fit the incoming
 * constraints, so thumbnails and the full editor preview share one layout.
 */
@Composable
fun ScaledPhone(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val (width, height) = with(LocalDensity.current) { PhoneWidth.roundToPx() to PhoneHeight.roundToPx() }
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else width
        val maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight else height
        val scale = min(maxWidth / width.toFloat(), maxHeight / height.toFloat()).coerceAtLeast(0.01f)
        val viewport = PreviewViewport(scale, (width * scale).roundToInt())
        Layout(content = { CompositionLocalProvider(LocalPreviewViewport provides viewport, content = content) }) { measurables, _ ->
            val placeable = measurables.single().measure(Constraints.fixed(width, height))
            layout(viewport.shortEdge, (height * scale).roundToInt()) {
                placeable.placeWithLayer(0, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}

/** A phone outline around a scaled mock screen. */
@Composable
fun PhoneFrame(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFF111015))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(28.dp))
            .graphicsLayer { clip = true },
    ) {
        Box(Modifier.fillMaxSize().padding(3.dp).clip(RoundedCornerShape(25.dp))) { content() }
    }
}

/** Loads the active scheme's preview for [app]; null while resolving. */
@Composable
fun rememberPreview(app: HostApp, dark: Boolean, version: Any? = null): ResolvedPreview? {
    val manager = LocalManager.current
    val revision by manager.scheme.previewRevision.collectAsStateWithLifecycle()
    return key(manager, app, dark) {
        val preview by produceState<ResolvedPreview?>(null, version, revision) {
            value = manager.scheme.preview(app, dark)
        }
        preview
    }
}

/** Small read-only preview of the active scheme's conversation list, used on the home screen. */
@Composable
fun MiniPreview(modifier: Modifier = Modifier, app: HostApp = HostApp.QQ, dark: Boolean = isSystemInDarkTheme()) {
    val manager = LocalManager.current
    val scheme by manager.scheme.active.collectAsStateWithLifecycle()
    val preview = rememberPreview(app, dark, scheme.updatedAtMillis to scheme.overrides)
    Box(modifier) {
        if (preview == null) {
            Skeleton(Modifier.fillMaxSize())
        } else {
            val style = androidx.compose.runtime.remember(preview.theme) { parsePreviewStyle(preview.theme) }
            ScaledPhone(Modifier.fillMaxSize()) {
                MockHostScreen(style, app, PreviewPage.LIST, preview.assets, Modifier.fillMaxSize(), animate = false)
            }
        }
    }
}
