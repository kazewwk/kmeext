package io.github.kazewwk.velum.adapter.qq

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.velum.engine.WindowStylers
import io.github.kazewwk.velum.render.StateDrawableFactory
import io.github.kazewwk.velum.render.VisualStates
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.VisualState
import kotlin.math.roundToInt

/** QQ controls keep their original hit targets and drawable geometry. */
internal class QqInputArtwork(private val runtime: QqRuntime) {
    private val images = QqDrawableOverrides()

    fun apply(styler: WindowStylers, signals: QqViewSignals, icons: Map<String, IconSpec>) {
        val strip = signals.inputIcons
        strip?.tree()?.filterIsInstance<ImageView>()?.forEach(images::restore)
        if (strip != null) {
            val native = strip.tree().filterIsInstance<ImageView>().filter {
                it.visibleOnScreen() && (it.drawable != null || it.contentDescription != null)
            }.toList()
            val targets = QqIcons.inputTargets(strip, emptyList()).associateBy { it.view }
            val replacements = native.mapNotNull { view ->
                val spec = targets[view]?.let { icons[it.key] } ?: return@mapNotNull null
                val bounds = nativeGlyphBounds(view)
                val artwork = drawable(view, spec) ?: return@mapNotNull null
                Triple(view, artwork, minOf(bounds.width(), bounds.height()).takeIf { it > 0 }
                    ?: minOf(view.width, view.height))
            }
            val glyphSize = replacements.minOfOrNull { it.third } ?: 0
            if (replacements.size == native.size && glyphSize > 0) {
                for ((view, artwork) in replacements) {
                    images.override(view, QqGlyphDrawable(artwork, glyphSize), image = true)
                    styler.onVisualRestore(view, "qq:inputIcon") { images.restore(it) }
                }
            }
        }

        val send = signals.send as? TextView ?: return
        val artwork = icons["input.send"]?.let { drawable(send, it, sendStates = true) } ?: return
        val colors = send.textColors
        val contentDescription = send.contentDescription
        val padding = (send.resources.displayMetrics.density * 3).roundToInt()
        styler.backgroundDrawable(send, QqGlyphDrawable(artwork, 0, padding))
        styler.onVisualRestore(send, "qq:sendLabel") {
            val button = it as TextView
            button.setTextColor(colors)
            button.contentDescription = contentDescription
        }
        send.setTextColor(Color.TRANSPARENT)
        if (contentDescription.isNullOrBlank()) send.contentDescription = send.text
    }

    private fun nativeGlyphBounds(view: ImageView): Rect {
        val bounds = view.drawable?.bounds ?: return Rect()
        val mapped = android.graphics.RectF(bounds)
        view.imageMatrix.mapRect(mapped)
        val result = Rect()
        mapped.round(result)
        val available = Rect(0, 0, view.width - view.paddingLeft - view.paddingRight,
            view.height - view.paddingTop - view.paddingBottom)
        return if (result.intersect(available)) result else Rect()
    }

    private fun drawable(view: View, spec: IconSpec, sendStates: Boolean = false): Drawable? {
        fun image(state: VisualState) = (spec.forState(state) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }
        val normal = image(VisualState.NORMAL) ?: return null
        if (spec !is IconSpec.States && !sendStates) return normal
        val disabled = image(VisualState.DISABLED)?.also {
            if (sendStates && spec.forState(VisualState.DISABLED) == spec.forState(VisualState.NORMAL)) it.alpha = 120
        } ?: if (sendStates) return null else null
        return StateDrawableFactory.drawables(
            VisualStates(normal, image(VisualState.PRESSED), image(VisualState.SELECTED), disabled)
        )
    }
}

/** Ignores the replacement file's intrinsic dimensions when QQ uses CENTER or CENTER_INSIDE. */
private class QqGlyphDrawable(private val artwork: Drawable, private val glyphSize: Int, private val inset: Int = 0) :
    DrawableWrapper(artwork) {
    override fun getIntrinsicWidth() = glyphSize.takeIf { it > 0 } ?: super.getIntrinsicWidth()
    override fun getIntrinsicHeight() = glyphSize.takeIf { it > 0 } ?: super.getIntrinsicHeight()
    override fun getCurrent(): Drawable = artwork.current

    override fun draw(canvas: Canvas) {
        val current = artwork.current
        val width = current.intrinsicWidth
        val height = current.intrinsicHeight
        if (width <= 0 || height <= 0) return
        val scale = minOf((bounds.width() - inset * 2) / width.toFloat(), (bounds.height() - inset * 2) / height.toFloat())
        if (scale <= 0f) return
        val left = bounds.exactCenterX() - width * scale / 2
        val top = bounds.exactCenterY() - height * scale / 2
        artwork.setBounds(left.roundToInt(), top.roundToInt(),
            (left + width * scale).roundToInt(), (top + height * scale).roundToInt())
        super.draw(canvas)
    }
}
