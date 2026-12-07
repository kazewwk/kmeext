// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.velum.adapter.qq

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import io.github.kazewwk.velum.theme.ThemeView
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.LayoutSpec
import io.github.kazewwk.velum.theme.model.VisualState
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class QqFoldPreference(private val prefs: SharedPreferences, private val module: String?) {
    private val key = module ?: "qq"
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
    private class Fold(val button: Button, val host: FrameLayout, val list: View)
    private val folds = WeakHashMap<Activity, Fold>()

    fun foldedHeight(activity: Activity, signals: QqViewSignals, theme: ThemeView, height: Int?): Int? {
        val host = signals.content as? FrameLayout
        val list = signals.homeList
        if (host == null || list == null || height == null || height <= 0) {
            removeFold(activity)
            return null
        }
        val layout = theme.model.layout["main"]
        val preference = QqFoldPreference(runtime.ctx.app.getSharedPreferences("velum_qq_home_fold", 0), layout?.kmeerModule)
        val fold = folds[activity]?.takeIf { it.host === host && it.list === list } ?: run {
            removeFold(activity)
            Fold(Button(activity).apply {
                isAllCaps = false
                setPadding(0, 0, 0, 0)
                minHeight = 0
                minimumHeight = 0
            }, host, list).also {
                host.addView(it.button, FrameLayout.LayoutParams(dp(host, 64f), dp(host, 40f), Gravity.TOP or Gravity.RIGHT))
                folds[activity] = it
            }
        }
        val folded = preference.folded(layout.qqFoldedByDefault())
        val label = if (folded) "展开会话" else "收起会话"
        if (fold.button.text != label) fold.button.text = label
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
        fold.button.setOnClickListener {
            preference.setFolded(!folded)
            runtime.schedule(activity)
        }
        val heightLimit = height.takeIf { folded }
        val local = IntArray(2)
        val origin = IntArray(2)
        list.getLocationInWindow(local)
        host.getLocationInWindow(origin)
        val top = local[1] - origin[1]
        val end = (local[0] - origin[0] + list.width).coerceIn(0, host.width)
        val strip = layout?.foldControlHeight ?: if (layout?.kmeerModule == "ocha") 40f else 0f
        val buttonTop = if (strip > 0f) top else top + minOf(list.height, heightLimit ?: list.height) - dp(host, 40f)
        val tabTop = signals.tab?.takeIf(View::visibleOnScreen)?.let { bar ->
            val barLocation = IntArray(2)
            bar.getLocationInWindow(barLocation)
            barLocation[1] - origin[1]
        } ?: host.height
        fold.button.translationY = buttonTop.coerceIn(0, (tabTop - dp(host, 40f)).coerceAtLeast(0)).toFloat()
        fold.button.translationX = (end - host.width).toFloat()
        fold.button.visibility = if (signals.twoLevelOpen || !list.visibleOnScreen()) View.INVISIBLE else View.VISIBLE
        return heightLimit
    }

    fun removeFold(activity: Activity) {
        folds.remove(activity)?.let { it.host.removeView(it.button) }
    }

    private fun asset(view: View, spec: IconSpec?): Drawable? =
        (spec?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }

    private fun dp(view: View, value: Float) = (value * view.resources.displayMetrics.density).roundToInt()
}
