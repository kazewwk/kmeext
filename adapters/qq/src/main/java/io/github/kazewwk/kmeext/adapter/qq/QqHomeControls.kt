// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class QqFoldPreference(prefs: SharedPreferences, module: String?, scope: String? = null) {
    private val prefs = prefs
    private val key = listOfNotNull(module ?: "qq", scope).joinToString(":")
    fun folded(default: Boolean) = prefs.getBoolean(key, default)
    fun setFolded(value: Boolean) { prefs.edit().putBoolean(key, value).apply() }
}

internal fun foldedHeightDp(layout: LayoutSpec): Float? = layout.collapsedListHeight?.let {
    // Old Ocha bases saved the row portion only. New imports include the 40 dp strip.
    it + if (layout.kmeerModule == "ocha" && layout.foldControlHeight == null) 40f else 0f
}

// The NT home controller reads h_fold with a true default for rabbit, tea and ling.
internal fun LayoutSpec?.qqFoldedByDefault(): Boolean =
    this?.foldedByDefault ?: (this?.kmeerModule in setOf("usagi", "ocha", "rrine"))

internal class QqHomeControls(private val runtime: QqRuntime) {
    private class Fold(val button: Button, val host: FrameLayout, val list: View, val centered: Boolean)
    private data class CapsuleStyle(val surface: Int, val accent: Int, val folded: Boolean)
    private val folds = WeakHashMap<Activity, Fold>()

    fun foldedHeight(
        activity: Activity, signals: QqViewSignals, theme: ThemeView, height: Int?, initial: Boolean,
        initialOverride: Boolean?, secondary: Boolean,
    ): Int? {
        val host = signals.content as? FrameLayout
        val list = if (secondary) signals.secondaryList else signals.homeList
        if (host == null || list == null || height == null || height <= 0) {
            removeFold(activity)
            return null
        }
        val layout = theme.model.layout["main"]
        val scope = listOfNotNull("secondary".takeIf { secondary }, initialOverride?.toString()).joinToString(":")
        val preference = QqFoldPreference(runtime.ctx.app.getSharedPreferences("kmeext_qq_home_fold", 0),
            layout?.kmeerModule, scope.takeIf(String::isNotEmpty))
        val centered = secondary || layout?.kmeerModule == "rrine"
        val fold = folds[activity]?.takeIf { it.host === host && it.list === list && it.centered == centered } ?: run {
            removeFold(activity)
            Fold(Button(activity).apply {
                isAllCaps = false
                if (centered) {
                    setSingleLine()
                    setPadding(dp(host, 18f), 0, dp(host, 18f), 0)
                    compoundDrawablePadding = dp(host, 6f)
                    minWidth = dp(host, 120f)
                } else {
                    setPadding(0, 0, 0, 0)
                    minHeight = 0
                    minimumHeight = 0
                }
            }, host, list, centered).also {
                host.addView(it.button, if (centered) {
                    FrameLayout.LayoutParams(-2, dp(host, 48f), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                } else FrameLayout.LayoutParams(dp(host, 64f), dp(host, 40f), Gravity.TOP or Gravity.RIGHT))
                folds[activity] = it
            }
        }
        val folded = preference.folded(initial)
        val noun = if (secondary) "群助手" else "会话"
        val label = if (folded) "展开$noun" else "收起$noun"
        if (fold.button.text != label) fold.button.text = label
        if (centered) {
            val surface = theme.model.color("surface")?.argb ?: qqSurfaceColor(null, theme.dark)
            val accent = qqReadableColor(theme.model.color("accent")?.argb ?: 0xff9e3656.toInt(), surface)
            val style = CapsuleStyle(surface, accent, folded)
            if (fold.button.tag != style) {
                fold.button.tag = style
                fold.button.setTextColor(accent)
                fold.button.background = GradientDrawable().apply {
                    cornerRadius = dp(host, 24f).toFloat()
                    setColor(surface)
                }
                fold.button.setPadding(dp(host, 18f), 0, dp(host, 18f), 0)
                val arrow = FoldArrow(accent, folded).apply { setBounds(0, 0, dp(host, 14f), dp(host, 14f)) }
                fold.button.setCompoundDrawablesRelative(null, null, arrow, null)
            }
        } else {
            val icon = if (folded) "list.expand" else "list.collapse"
            val bottomIcon = theme.model.icons["list.expandBottom"].takeIf { folded && (layout?.foldControlHeight ?: 0f) == 0f }
            val iconSpec = bottomIcon ?: theme.model.icons[icon]
            // Button text stays available to accessibility. The theme can supply a small accompanying icon.
            if (fold.button.tag != iconSpec) {
                fold.button.tag = iconSpec
                val image = asset(fold.button, iconSpec)
                image?.setBounds(0, 0, dp(host, 14f), dp(host, 14f))
                fold.button.setCompoundDrawablesRelative(image, null, null, null)
            }
        }
        fold.button.setOnClickListener {
            preference.setFolded(!folded)
            runtime.schedule(activity)
        }
        var heightLimit = height.takeIf { folded }
        val local = IntArray(2)
        val origin = IntArray(2)
        list.getLocationInWindow(local)
        host.getLocationInWindow(origin)
        val top = local[1] - origin[1]
        val end = (local[0] - origin[0] + list.width).coerceIn(0, host.width)
        val tabTop = signals.tab?.takeIf(View::visibleOnScreen)?.let { bar ->
            val barLocation = IntArray(2)
            bar.getLocationInWindow(barLocation)
            barLocation[1] - origin[1]
        } ?: host.height
        val buttonHeight = dp(host, if (centered) 48f else 40f)
        val strip = layout?.foldControlHeight ?: if (layout?.kmeerModule == "ocha") 40f else 0f
        val buttonTop = if (centered) {
            val space = (tabTop - top - buttonHeight).coerceAtLeast(0)
            if (space == 0) {
                fold.button.visibility = View.INVISIBLE
                return heightLimit
            }
            if (folded) heightLimit = minOf(height, space)
            top + (heightLimit ?: space)
        } else if (strip > 0f) top else top + minOf(list.height, heightLimit ?: list.height) - buttonHeight
        fold.button.translationY = buttonTop.coerceIn(0, (tabTop - buttonHeight).coerceAtLeast(0)).toFloat()
        fold.button.translationX = if (centered) 0f else (end - host.width).toFloat()
        fold.button.visibility = if (signals.twoLevelOpen || !list.visibleOnScreen()) View.INVISIBLE else View.VISIBLE
        return heightLimit
    }

    fun removeFold(activity: Activity) {
        folds.remove(activity)?.let { it.host.removeView(it.button) }
    }

    private fun asset(view: View, spec: IconSpec?): Drawable? =
        (spec?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }

    private class FoldArrow(color: Int, private val down: Boolean) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeCap = Paint.Cap.ROUND
        }

        override fun draw(canvas: Canvas) {
            val width = bounds.width()
            val x = bounds.exactCenterX()
            val y = bounds.exactCenterY()
            val rise = width * if (down) .16f else -.16f
            paint.strokeWidth = width * .13f
            canvas.drawLine(x - width * .3f, y - rise, x, y + rise, paint)
            canvas.drawLine(x, y + rise, x + width * .3f, y - rise, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Android drawable opacity")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun dp(view: View, value: Float) = (value * view.resources.displayMetrics.density).roundToInt()
}
