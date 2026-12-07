// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.FloatingTabButtonSpec
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class QqHomeShortcuts(private val runtime: QqRuntime) {
    private data class Entry(val key: String, val label: String, val action: QqNavigationAction)
    private data class Binding(
        val activity: Activity, val host: FrameLayout, val bar: View, val page: String, val theme: ThemeView,
        val entries: List<Entry>, val spec: FloatingTabButtonSpec, val bottom: Int,
    )

    private fun Binding.sameMenu(other: Binding): Boolean =
        host === other.host && bar === other.bar && page == other.page && theme === other.theme &&
            spec == other.spec && bottom == other.bottom && entries.size == other.entries.size &&
            entries.zip(other.entries).all { (left, right) ->
                left.key == right.key && when (val action = left.action) {
                    is QqNavigationAction.Native -> action == right.action
                    is QqNavigationAction.Route -> (right.action as? QqNavigationAction.Route)?.intent?.filterEquals(action.intent) == true
                    is QqNavigationAction.HostMethod -> (right.action as? QqNavigationAction.HostMethod)?.method == action.method
                }
            }

    private val menus = WeakHashMap<Activity, Menu>()
    private val flanLauncher by lazy {
        javaClass.getResourceAsStream("/kmeext-qq-home/home_popmenu_ico_open.qhd.png")
            ?.use(android.graphics.BitmapFactory::decodeStream)
    }

    fun bind(activity: Activity, page: String, signals: QqViewSignals, theme: ThemeView?) {
        val binding = binding(activity, page, signals, theme)
        if (binding == null) {
            remove(activity)
            return
        }
        if (menus[activity]?.binding?.sameMenu(binding) == true) return
        remove(activity)
        val icon = asset(binding.host, binding.theme, "tab.expand")
            ?: flanLauncher.takeIf { binding.theme.model.layout["main"]?.kmeerModule == "scarlet" }
                ?.let { BitmapDrawable(binding.host.resources, it) }
            ?: return
        menus[activity] = Menu(binding, icon).also { it.mount() }
    }

    fun remove(activity: Activity) {
        menus.remove(activity)?.let { it.binding.host.removeView(it.layer) }
    }

    private fun binding(activity: Activity, page: String, signals: QqViewSignals, theme: ThemeView?): Binding? {
        if (theme == null || signals.twoLevelOpen || signals.drawer != null ||
            page !in setOf("main", "contacts", "discover", "channel")) return null
        val bar = signals.tab?.takeIf(View::visibleOnScreen) ?: return null
        val mount = bar.parent as? FrameLayout ?: signals.content as? FrameLayout ?: return null
        val layout = theme.model.layout["main"]
        val module = layout?.kmeerModule
        val spec = layout?.floatingTabButton ?: when (module) {
            "hana" -> FloatingTabButtonSpec(76f, 40f, 40f)
            "ocha" -> FloatingTabButtonSpec(76f, 40f, 25f)
            "rrine" -> FloatingTabButtonSpec(80f, 40f, 40f)
            "scarlet" -> FloatingTabButtonSpec(80f, 30f)
            else -> return null
        }
        val entries = listOf(
            Triple("tab.message", "消息", "main"),
            Triple("tab.contacts", "联系人", "contacts"),
            Triple("tab.discover", "动态", "discover"),
        ).mapNotNull { (key, label, tab) ->
            if (module == "rrine" && page == tab && tab in setOf("main", "contacts")) return@mapNotNull null
            val target = bar.qqNativeAction {
                QqPages.tab(it.label()) == tab || QqPages.tab(it.tag as? String) == tab ||
                    (it is TextView && QqPages.tab(it.text.toString().trim()) == tab)
            }
            val action = target?.let { QqNavigationAction.Native(it) }
                ?: if (tab == "discover") activity.qqRoute("mqqapi://qzone/to_friend_feeds") else null
            action?.let { Entry(key, label, it) }
        }.toMutableList()
        if (module in setOf("rrine", "scarlet") || module == null && theme.model.icons.containsKey("titleBar.search")) {
            val search = signals.homeSearch?.takeIf(View::visibleOnScreen)
                ?.qqNativeAction { it === signals.homeSearch || it.label() in setOf("搜索", "Search") }
            val action = search?.let { QqNavigationAction.Native(it) } ?: activity.qqSearchRoute()
            action?.let { entries += Entry("titleBar.search", "搜索", it) }
        }
        if (entries.isEmpty()) return null
        val origin = IntArray(2).also(mount::getLocationInWindow)
        val barPosition = IntArray(2).also(bar::getLocationInWindow)
        val bottom = maxOf(dp(mount, spec.bottom), mount.height - (barPosition[1] - origin[1]))
        return Binding(activity, mount, bar, page, theme, entries, spec, bottom)
    }

    private fun asset(view: View, theme: ThemeView, key: String): Drawable? =
        (theme.model.icons[key]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }

    private inner class Menu(val binding: Binding, private val icon: Drawable) {
        private val host = binding.host
        private val size = dp(host, binding.spec.size)
        private val side = dp(host, binding.spec.end ?: 0f)
        private val gravity = Gravity.BOTTOM or if (binding.spec.end == null) Gravity.CENTER_HORIZONTAL else Gravity.END
        val layer: FrameLayout = object : FrameLayout(host.context), QqNavigationLayer {}.apply {
            // Only the launcher and visible entry views receive touch events.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            clipChildren = false
        }
        private val mask = View(host.context).apply {
            setBackgroundColor(if (binding.theme.dark) 0x55000000 else 0x31000000)
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val launcher = ImageView(host.context).apply {
            contentDescription = "展开快捷导航"
            setImageDrawable(icon)
            isFocusable = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { animate(!expanded) }
        }
        private val radial = binding.theme.model.layout["main"]?.kmeerModule == "rrine"
        private val entrySize = dp(host, if (binding.spec.end == null) 56f else binding.spec.size)
        private val actions = binding.entries.map { entry ->
            val graphic = asset(host, binding.theme, entry.key)
            val button = if (graphic != null) ImageView(host.context).apply {
                setImageDrawable(graphic)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val inset = dp(host, if (binding.spec.end == null) 3f else 4f)
                setPadding(inset, inset, inset, inset)
            } else TextView(host.context).apply {
                text = entry.label
                textSize = 13f
                gravity = Gravity.CENTER
                val surface = qqSurfaceColor(null, binding.theme.dark)
                setTextColor(qqReadableColor(binding.theme.model.color("accent")?.argb ?: Color.BLACK, surface))
                background = GradientDrawable().apply {
                    cornerRadius = entrySize / 2f
                    setColor(surface)
                }
            }
            button.apply {
                contentDescription = entry.label
                visibility = View.INVISIBLE
                isFocusable = true
                setOnClickListener {
                    animate(false)
                    entry.action.open(binding.activity)
                }
            }
        }
        private var expanded = false

        fun mount() {
            host.addView(layer, FrameLayout.LayoutParams(-1, -1))
            layer.addView(mask, FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = binding.bottom })
            for ((index, action) in actions.withIndex()) {
                val position = if (binding.spec.end == null) index - (actions.size - 1) / 2f else 0f
                layer.addView(action, FrameLayout.LayoutParams(entrySize, entrySize, gravity).apply {
                    bottomMargin = binding.bottom + verticalOffset(index)
                    marginEnd = side + horizontalOffset(index)
                })
                action.translationX = position * (entrySize + dp(host, 4f))
            }
            layer.addView(launcher, FrameLayout.LayoutParams(size, size, gravity).apply {
                bottomMargin = binding.bottom
                marginEnd = side
            })
        }

        private fun verticalOffset(index: Int) = when {
            radial && index == 2 -> 0
            radial || binding.spec.end == null -> size
            else -> size + index * entrySize
        }

        private fun horizontalOffset(index: Int) = if (radial && index != 1) size else 0

        private fun animate(open: Boolean) {
            expanded = open
            launcher.contentDescription = if (open) "收起快捷导航" else "展开快捷导航"
            val animated = ValueAnimator.areAnimatorsEnabled()
            if (animated) mask.animate().alpha(if (open) 1f else 0f).setDuration(220L).start()
            else {
                mask.animate().cancel()
                mask.alpha = if (open) 1f else 0f
            }
            for ((index, action) in actions.withIndex()) {
                val distance = verticalOffset(index).toFloat()
                val shift = if (layer.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
                val horizontal = (horizontalOffset(index) * shift).toFloat()
                val restingX = if (binding.spec.end == null) (index - (actions.size - 1) / 2f) * (entrySize + dp(host, 4f)) else 0f
                action.animate().cancel()
                if (open && action.visibility != View.VISIBLE) {
                    action.translationX = restingX + horizontal
                    action.translationY = distance
                    action.alpha = 0f
                    action.visibility = View.VISIBLE
                }
                action.isClickable = open
                action.isFocusable = open
                if (!animated) {
                    action.translationX = restingX
                    action.translationY = 0f
                    action.alpha = if (open) 1f else 0f
                    action.visibility = if (open) View.VISIBLE else View.INVISIBLE
                    continue
                }
                val duration = when {
                    open -> 500L - 50L * index
                    radial -> 300L - 40L * index
                    else -> 400L - 50L * index
                }
                action.animate().alpha(if (open) 1f else 0f)
                    .translationX(restingX + if (open) 0f else horizontal)
                    .translationY(if (open) 0f else distance).setDuration(duration)
                    .setInterpolator(if (open) OvershootInterpolator() else AccelerateDecelerateInterpolator())
                    .withEndAction { if (!expanded) action.visibility = View.INVISIBLE }.start()
            }
        }
    }
}

private fun dp(view: View, value: Float) = (value * view.resources.displayMetrics.density).roundToInt()
