package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Color
import android.view.View
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Applies the lab override through QQ's own switch between its first- and second-level headers. */
internal class QqMiniApps(private val runtime: QqRuntime) {
    private class Binding(owner: Any) {
        val part = WeakReference(owner)
        var requested = true
        var applied = true
        var replaying = false
    }

    private val bindings = WeakHashMap<Activity, Binding>()

    fun install() {
        val switch = runtime.method("list.miniAppsSwitch") ?: return
        runtime.hook(switch, Feature.ADAPTATION, HookCallbacks(before = { call ->
            val owner = call.receiver ?: return@HookCallbacks
            val activity = QqReflect.call(owner, "getActivity") as? Activity ?: return@HookCallbacks
            val binding = bind(activity, owner)
            if (binding.replaying) return@HookCallbacks
            val requested = call.args.firstOrNull() as? Boolean ?: return@HookCallbacks
            binding.requested = requested
            binding.applied = requested && !blocked(activity, runtime.ctx.pages.page(activity).key)
            call.args[0] = binding.applied
        }))
        runtime.after("list.miniAppsInit", Feature.ADAPTATION) { call, _ ->
            val owner = call.receiver ?: return@after
            val root = call.args.firstOrNull() as? View ?: return@after
            val activity = root.context.activity() ?: return@after
            bind(activity, owner).applied = true
            runtime.schedule(root.context)
        }
    }

    fun sync(activity: Activity, page: String, open: Boolean) {
        // If the user changes the setting while the panel is open, let QQ close it normally.
        if (page != "main" || open) return
        val binding = bindings[activity] ?: return
        val owner = binding.part.get() ?: return
        val enabled = binding.requested && !blocked(activity, page)
        if (binding.applied == enabled) return
        val switch = runtime.method("list.miniAppsSwitch") ?: return
        binding.replaying = true
        try {
            switch.invoke(owner, enabled)
            binding.applied = enabled
        } finally {
            binding.replaying = false
        }
    }

    private fun bind(activity: Activity, owner: Any): Binding =
        bindings[activity]?.takeIf { it.part.get() === owner } ?: Binding(owner).also { bindings[activity] = it }

    private fun blocked(activity: Activity, page: String): Boolean =
        page == "main" && runtime.allowsWallpaper(activity) && runtime.ctx.features.allows(Feature.LAYOUT) &&
            runtime.theme(activity)?.model?.layout?.get("main")?.kmeerModule != null &&
            runtime.ctx.kmeerLab.resolve().display?.pullDownMiniApps != true
}

internal fun WindowStylers.qqMiniAppsPullHint(label: TextView, ink: StateValue<ThemeColor>?) {
    background(label, Background.None)
    // The text styler samples the wallpaper at the label and adjusts lightness in the authored hue.
    val requested = ink ?: StateValue()
    text(label, requested.copy(normal = requested.normal ?: ThemeColor(label.currentTextColor)))
    val originalRadius = label.shadowRadius
    val originalX = label.shadowDx
    val originalY = label.shadowDy
    val originalColor = label.shadowColor
    onVisualRestore(label, "qq:mini-apps-pull-shadow") {
        (it as TextView).setShadowLayer(originalRadius, originalX, originalY, originalColor)
    }
    val density = label.resources.displayMetrics.density
    val color = label.currentTextColor
    label.setShadowLayer(2 * density, 0f, density,
        Color.argb(102, 255 - Color.red(color), 255 - Color.green(color), 255 - Color.blue(color)))
}
