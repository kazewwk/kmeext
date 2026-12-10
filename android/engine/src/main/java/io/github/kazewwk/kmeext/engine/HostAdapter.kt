package io.github.kazewwk.kmeext.engine

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.HostTarget

interface HostAdapter {
    val packageName: String
    fun wantsProcess(processName: String): Boolean = processName == packageName
    fun hostClassLoader(app: Application): ClassLoader = app.classLoader
    fun patchFingerprint(app: Application): String = ""
    val finders: List<FinderSpec> get() = emptyList()
    val finderSetVersion: Int get() = 1
    val pages: PageRules get() = PageRules()
    val transparency: TransparencySpec get() = TransparencySpec()
    val colors: ColorMapSpec get() = ColorMapSpec()
    fun isDark(activity: Activity): Boolean =
        activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    fun installHostHooks(ctx: EngineContext, found: FinderResults) {}
    fun onThemeChanged(ctx: EngineContext) {}
    fun pageBindings(activity: Activity, page: String): PageBindings = PageBindings()
    fun usesNativePage(page: String, theme: ThemeView): Boolean = false
    fun stylePage(activity: Activity, page: String, stylers: WindowStylers, features: FeatureGate) {}
    fun surface(activity: Activity, page: String, theme: ThemeView, conversation: String?): SurfaceStyle =
        if (page == "chat" && conversation != null) theme.conversation(conversation) else theme.model.surface(page)
    fun hostMode(activity: Activity): HostMode = HostMode.DEFAULT
    fun transparencyPolicy(mode: HostMode): TransparencyPolicy =
        if (mode == HostMode.DEFAULT) TransparencyPolicy.ALLOW else TransparencyPolicy.DISABLE

    fun sourceName(view: View): String? = null
    fun fontTarget(activity: Activity, page: String, view: android.widget.TextView): String? = null
}

class NoopAdapter(override val packageName: String) : HostAdapter {
    companion object {
        val targets = mapOf("com.tencent.mobileqq" to HostTarget.QQ, "com.tencent.mm" to HostTarget.WECHAT)
    }
}

enum class HostMode { DEFAULT, SIMPLE, ELDERLY, SUPER_THEME, DYNAMIC_THEME }
enum class TransparencyPolicy { ALLOW, PREFER_KMEEXT, DISABLE }

data class PageBindings(
    val icons: List<IconTarget> = emptyList(),
    val listContainer: ViewGroup? = null,
    val headerContainer: ViewGroup? = null,
    val scroll: ScrollSource? = null,
    val visibleLayers: Map<String, Long> = emptyMap(),
    val chatInput: android.widget.EditText? = null,
    val backgroundContainer: ViewGroup? = null,
    val transparentViews: List<View> = emptyList(),
    /** Hide retained wallpaper views when a host changes pages inside the same window. */
    val showOnlyCurrentWallpaper: Boolean = false,
    /** Lets a host decline a decoration if it would obscure an interactive or message surface. */
    val showDecoration: ((io.github.kazewwk.kmeext.theme.model.Decoration) -> Boolean)? = null,
    /** Provide measured bounds for a host-positioned decoration. Null leaves that slot empty. */
    val positionDecoration: ((View, io.github.kazewwk.kmeext.theme.model.Decoration) ->
        io.github.kazewwk.kmeext.theme.model.Decoration?)? = null,
    val ownsListFade: Boolean = false,
    /**
     * A host bar that floats over the end of the list. A theme's bottom list fade then ends at the bar's top edge, and
     * the list is cleared beneath the bar, so rows do not show through it.
     */
    val bottomBar: View? = null,
)

fun interface ScrollSource {
    /** Emit the current value on subscription and subsequent progress in 0..1. */
    fun subscribe(listener: (Float) -> Unit): AutoCloseable
}

data class PageRule(
    val page: String,
    val activity: String? = null,
    val fragment: String? = null,
    val tab: String? = null,
    val includeSubclasses: Boolean = false,
)
data class PageRules(val rules: List<PageRule> = emptyList(), val excluded: Set<String> = emptySet()) {
    fun match(activity: String, fragment: String? = null, tab: String? = null): String? =
        match(listOf(activity), fragment, tab)

    fun match(activityHierarchy: List<String>, fragment: String? = null, tab: String? = null): String? =
        rules.withIndex().filter { (_, rule) ->
            (rule.activity == null || (if (rule.includeSubclasses) activityHierarchy else activityHierarchy.take(1))
                .any { matchGlob(rule.activity, it) }) &&
                (rule.fragment == null || fragment != null && matchGlob(rule.fragment, fragment)) &&
                (rule.tab == null || tab != null && matchGlob(rule.tab, tab))
        }.maxWithOrNull(compareBy<IndexedValue<PageRule>>(
            { (_, r) -> listOf(r.activity, r.fragment, r.tab).count { it != null } },
            { (_, r) -> r.tab != null },
            { (_, r) -> r.fragment != null },
            { -it.index },
        ))?.value?.page

    fun excludes(activity: String, page: String?): Boolean = excluded.any { matchGlob(it, activity) || page == it }
}

internal fun matchGlob(pattern: String, value: String): Boolean {
    val parts = pattern.split('*')
    if (parts.size == 1) return pattern == value
    if (!value.startsWith(parts.first()) || !value.endsWith(parts.last())) return false
    var offset = parts.first().length
    val end = value.length - parts.last().length
    for (index in 1 until parts.lastIndex) {
        val found = value.indexOf(parts[index], offset)
        if (found < 0) return false
        offset = found + parts[index].length
    }
    return offset <= end
}
