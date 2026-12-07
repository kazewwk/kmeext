// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.velum.adapter.qq

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import io.github.kazewwk.velum.theme.ThemeView
import io.github.kazewwk.velum.theme.model.FloatingTabButtonSpec
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.LayoutSpec
import io.github.kazewwk.velum.theme.model.TabBarStyleKind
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

internal fun qqFloatingTabButton(layout: LayoutSpec?, theme: ThemeView): FloatingTabButtonSpec? {
    if (theme.model.components.tabBar?.style != TabBarStyleKind.FLOATING || "tab.expand" !in theme.model.icons) return null
    return layout?.floatingTabButton ?: when (layout?.kmeerModule) {
        "hana" -> FloatingTabButtonSpec(76f, 40f, 40f)
        "ocha" -> FloatingTabButtonSpec(76f, 40f, 25f)
        "rrine" -> FloatingTabButtonSpec(80f, 40f, 40f)
        "scarlet" -> FloatingTabButtonSpec(80f, 30f)
        else -> null
    }
}

internal class QqHomeControls(private val runtime: QqRuntime) {
    private class Fold(val button: Button, val host: FrameLayout, val list: View)
    private class Tab(val button: ImageButton, val host: FrameLayout, val native: View, val initialVisibility: Int) {
        var expanded = false
        var iconTheme: ThemeView? = null
        var hasIcon = false

        fun close() {
            host.removeView(button)
            if (native.visibility == View.INVISIBLE) native.visibility = initialVisibility
        }
    }
    private val folds = WeakHashMap<Activity, Fold>()
    private val tabs = WeakHashMap<Activity, Tab>()

    fun foldedHeight(activity: Activity, signals: QqViewSignals, theme: ThemeView, height: Int?): Int? {
        val host = signals.content as? FrameLayout
        val list = signals.homeList
        if (host == null || list == null || height == null) {
            removeFold(activity)
            return height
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
        val folded = preference.folded(layout?.foldedByDefault ?: true)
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
        fold.button.translationY = buttonTop.coerceAtLeast(0).toFloat()
        fold.button.translationX = (end - host.width).toFloat()
        fold.button.visibility = if (signals.twoLevelOpen || !list.visibleOnScreen()) View.INVISIBLE else View.VISIBLE
        return heightLimit
    }

    fun tab(activity: Activity, page: String, signals: QqViewSignals, theme: ThemeView?) {
        val spec = theme?.let { qqFloatingTabButton(it.model.layout["main"], it) }
        val host = signals.content as? FrameLayout
        val native = signals.tab
        if (page !in setOf("main", "contacts", "discover") || host == null || native == null || spec == null) {
            removeTab(activity)
            return
        }
        val tab = tabs[activity]?.takeIf { it.native === native && it.host === host } ?: run {
            removeTab(activity)
            val probe = ImageButton(activity)
            val icon = asset(probe, theme.model.icons["tab.expand"]) ?: return
            Tab(probe.apply {
                setImageDrawable(icon)
                background = null
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "展开底栏"
            }, host, native, native.visibility).also { created ->
                created.iconTheme = theme
                created.hasIcon = true
                host.addView(created.button, FrameLayout.LayoutParams(0, 0))
                created.button.setOnClickListener {
                    created.expanded = !created.expanded
                    created.button.contentDescription = if (created.expanded) "收起底栏" else "展开底栏"
                    runtime.schedule(activity)
                }
                tabs[activity] = created
            }
        }
        if (tab.iconTheme !== theme) {
            tab.iconTheme = theme
            val icon = asset(tab.button, theme.model.icons["tab.expand"])
            tab.button.setImageDrawable(icon)
            tab.hasIcon = icon != null
        }
        if (!tab.hasIcon) {
            removeTab(activity)
            return
        }
        val params = tab.button.layoutParams as FrameLayout.LayoutParams
        val size = dp(host, spec.size)
        val side = spec.end?.let { dp(host, it) } ?: 0
        val bottom = dp(host, spec.bottom) + navigationOverlap(host)
        val gravity = Gravity.BOTTOM or if (spec.end == null) Gravity.CENTER_HORIZONTAL else Gravity.RIGHT
        if (params.width != size || params.height != size || params.gravity != gravity ||
            params.rightMargin != side || params.bottomMargin != bottom
        ) {
            params.width = size
            params.height = size
            params.gravity = gravity
            params.rightMargin = side
            params.bottomMargin = bottom
            tab.button.layoutParams = params
        }
        val showButton = !signals.twoLevelOpen && tab.initialVisibility == View.VISIBLE
        tab.button.visibility = if (showButton) View.VISIBLE else View.INVISIBLE
        if (native.visibility != View.GONE) {
            native.visibility = if (tab.expanded || !showButton) tab.initialVisibility else View.INVISIBLE
        }
    }

    fun removeFold(activity: Activity) {
        folds.remove(activity)?.let { it.host.removeView(it.button) }
    }

    fun removeTab(activity: Activity) {
        tabs.remove(activity)?.close()
    }

    private fun asset(view: View, spec: IconSpec?): Drawable? =
        (spec?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }

    private fun navigationOverlap(host: FrameLayout): Int {
        val insets = host.rootWindowInsets ?: return 0
        val bottom = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        else {
            @Suppress("DEPRECATION")
            insets.stableInsetBottom
        }
        val root = host.rootView
        val location = IntArray(2)
        root.getLocationInWindow(location)
        val safeBottom = location[1] + root.height - bottom
        host.getLocationInWindow(location)
        return (location[1] + host.height - safeBottom).coerceAtLeast(0)
    }

    private fun dp(view: View, value: Float) = (value * view.resources.displayMetrics.density).roundToInt()
}
