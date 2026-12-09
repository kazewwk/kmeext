package io.github.kazewwk.kmeext.adapter.qq

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import io.github.kazewwk.kmeext.engine.ColorMapSpec
import io.github.kazewwk.kmeext.engine.ColorMapper
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.InstalledVisualBackground
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import org.json.JSONObject
import java.util.Locale
import java.util.WeakHashMap

internal object QqColors {
    private val nightIds = setOf("1103", "2920", "2963", "1002")
    private const val THEME_UTIL = "com.tencent.mobileqq.vas.theme.api.ThemeUtil"
    val spec: ColorMapSpec by lazy {
        val resource = checkNotNull(QqColors::class.java.getResourceAsStream("/kmeext-qq-colors.json"))
        resource.bufferedReader().use { decode(it.readText()) }
    }
    private val drawableKeys: Map<String, String> by lazy {
        val resource = checkNotNull(QqColors::class.java.getResourceAsStream("/kmeext-qq-colors.json"))
        resource.bufferedReader().use { table(JSONObject(it.readText()), "drawables") }
    }

    fun decode(json: String): ColorMapSpec = JSONObject(json).let {
        ColorMapSpec(table(it, "resources"), table(it, "tokens"), setOf("qui_common_border_light"))
    }

    private fun table(root: JSONObject, key: String): Map<String, String> = root.getJSONObject(key).let { values ->
        values.keys().asSequence().associateWith(values::getString)
    }

    fun themeIsNight(id: String): Boolean = id in nightIds

    fun nightTheme(loader: ClassLoader): Boolean? {
        val id = QqReflect.static(loader, QqAdapter.QQ_THEME, "getCurrentThemeId") as? String
            ?: QqReflect.static(loader, THEME_UTIL, "getThemeId") as? String
        return id?.takeIf(String::isNotBlank)?.let(::themeIsNight)
    }

    fun resourceName(resources: Resources, id: Int): String? =
        if (id == -1 || id ushr 24 == 0) null else runCatching { resources.getResourceEntryName(id) }.getOrNull()

    fun remapTokens(host: Map<*, *>, model: ThemeModel): Map<*, *> {
        val mapper = ColorMapper(spec)
        var new: MutableMap<Any?, Any?>? = null
        for ((key, old) in host) {
            if (key !is String) continue
            val clear = mapper.transparent(key, model)
            val replacement = if (clear) 0 else tokenKey(key)?.let { model.color(it)?.argb } ?: continue
            val value = when (old) {
                is Int -> if (clear) 0 else ColorMapper.replaceRgb(old, replacement)
                is String -> if (clear) "#00000000" else remapHex(old, replacement) ?: continue
                else -> continue
            }
            if (value != old) {
                val map = new ?: LinkedHashMap<Any?, Any?>(host).also { new = it }
                map[key] = value
            }
        }
        return new ?: host
    }

    private fun remapHex(original: String, rgb: Int): String? {
        if (!original.startsWith("#") || original.length !in setOf(7, 9)) return null
        val old = runCatching { Color.parseColor(original) }.getOrNull() ?: return null
        val next = ColorMapper.replaceRgb(old, rgb)
        return if (original.length == 7) String.format(Locale.ROOT, "#%06X", next and 0xffffff)
            else String.format(Locale.ROOT, "#%08X", next)
    }

    private fun tokenKey(name: String): String? = spec.tokens[name] ?: spec.tokens["qui_common_$name"]

    class Hooks(private val runtime: QqRuntime) {
        private val ctx get() = runtime.ctx
        private data class BlurState(val requested: Boolean, val suppressed: Boolean)
        private val blur = WeakHashMap<View, BlurState>()

        fun install() {
            for (key in listOf("skin.getColor", "skin.loadColorStateList", "skin.loadDrawable",
                "skin.v2Color", "skin.v2StateList", "skin.v2Drawable", "list.color")) {
                runtime.hook(key, Feature.COLOR, HookCallbacks(after = { call, result ->
                    val context = call.args.firstOrNull() as? Context
                    val id = call.args.lastOrNull() as? Int ?: return@HookCallbacks result
                    val name = resourceName(context?.resources ?: ctx.app.resources, id) ?: return@HookCallbacks result
                    val model = runtime.colorTheme(context) ?: return@HookCallbacks result
                    if (ctx.colors.transparent(name, model)) return@HookCallbacks when (result) {
                        is Int -> 0
                        is ColorStateList -> clearStates(result, runtime.method(key)?.returnType)
                        is Drawable -> ColorDrawable(0)
                        else -> result
                    }
                    when (result) {
                        is Int -> if (key == "list.color") conversationColor(name, result, model)
                            else ctx.colors.resource(name, result, model)
                        is ColorStateList -> {
                            val rgb = spec.resources[name]?.let { model.color(it)?.argb }
                            if (rgb == null) result else tintStates(result, rgb)
                        }
                        is Drawable -> drawableKeys[name]?.let { model.color(it)?.argb }
                            ?.let { tintDrawable(result, it, context?.resources ?: ctx.app.resources) } ?: result
                        else -> result
                    }
                }))
            }

            runtime.hook("skin.tokenMap", Feature.COLOR, HookCallbacks(after = { _, result ->
                val model = runtime.colorTheme()
                if (model != null && result is Map<*, *>) remapTokens(result, model) else result
            }))
            runtime.after("skin.tint", Feature.COLOR) { call, result ->
                if (result != true) return@after
                val paint = call.args.firstOrNull() as? Paint ?: return@after
                val name = (call.args.getOrNull(1) as? String)?.substringAfterLast('/')?.substringBefore(".9.")?.substringBeforeLast(".")
                    ?: return@after
                val key = drawableKeys[name] ?: tokenKey(name) ?: return@after
                val model = runtime.colorTheme() ?: return@after
                if (ctx.colors.transparent(name, model)) {
                    paint.colorFilter = PorterDuffColorFilter(0, android.graphics.PorterDuff.Mode.SRC_IN)
                    return@after
                }
                val rgb = model.color(key)?.argb ?: return@after
                val filter = paint.colorFilter
                paint.colorFilter = when (filter) {
                    is LightingColorFilter -> LightingColorFilter(filter.colorMultiply, ColorMapper.replaceRgb(filter.colorAdd, rgb))
                    is PorterDuffColorFilter -> {
                        val base = QqReflect.call(filter, "getColor") as? Int
                        val mode = QqReflect.call(filter, "getMode") as? android.graphics.PorterDuff.Mode
                        if (base != null && mode != null) PorterDuffColorFilter(ColorMapper.replaceRgb(base, rgb), mode) else filter
                    }
                    else -> filter
                }
            }

            runtime.hook("skin.blur", Feature.GLASS, HookCallbacks(before = { call ->
                val view = call.receiver as? View ?: return@HookCallbacks
                val requested = call.args[0] as? Boolean ?: return@HookCallbacks
                val suppress = requested && wrapperHasReplacement(view)
                blur[view] = BlurState(requested, suppress)
                if (suppress) call.args[0] = false
            }))
            runtime.hook("aio.notifyBlur", Feature.GLASS, HookCallbacks(before = { call ->
                val view = call.receiver as? View ?: return@HookCallbacks
                if (InstalledVisualBackground.isInstalled(view)) call.returnEarly(null)
            }))
        }

        fun syncBlur(activity: android.app.Activity, signals: QqViewSignals) {
            if (ctx.features.allows(Feature.GLASS).not()) {
                restoreBlur(activity)
                return
            }
            val member = runtime.method("skin.blur") ?: return
            for (view in signals.blurWrappers) {
                val state = blur[view] ?: (runtime.method("skin.blurEnabled")?.invoke(view) as? Boolean)
                    ?.let { BlurState(it, false).also { state -> blur[view] = state } } ?: continue
                val suppress = state.requested && wrapperHasReplacement(view)
                if (state.suppressed != suppress) {
                    ctx.backend.invokeOriginal(member, view, arrayOf(state.requested && !suppress))
                    blur[view] = state.copy(suppressed = suppress)
                }
            }
        }

        fun restoreBlur(activity: android.app.Activity) {
            val member = runtime.method("skin.blur") ?: return
            for (view in blur.keys.toList().filter { it.context.activity() === activity }) {
                val state = blur[view] ?: continue
                if (state.suppressed) {
                    ctx.hooks.run(Feature.ADAPTATION) {
                        ctx.backend.invokeOriginal(member, view, arrayOf(state.requested))
                        blur[view] = state.copy(suppressed = false)
                    }
                }
            }
        }

        fun refresh() {
            val update = runtime.method("skin.notify") ?: return
            val host = QqReflect.static(ctx.hostClassLoader, QqFinders.SKIN, "getInstances") ?: return
            ctx.hooks.run(Feature.COLOR) { update.invoke(host, ctx.foregroundActivity() ?: ctx.app) }
        }

        private fun conversationColor(name: String, original: Int, model: ThemeModel): Int {
            val slot = model.components.listItem
            val explicit = when (name) {
                "qui_common_text_primary" -> slot?.titleColor?.normal
                "qui_common_text_secondary" -> slot?.contentColor?.normal
                "qui_common_text_tertiary" -> slot?.timeColor?.normal
                else -> null
            }
            return if (explicit != null) ColorMapper.replaceRgb(original, explicit.argb)
                else ctx.colors.resource(name, original, model)
        }
    }

    private fun tintStates(host: ColorStateList, color: Int): ColorStateList =
        if (host.javaClass == ColorStateList::class.java) ColorMapper.stateList(host, color)
        else remapSkinnable(host) { ColorMapper.replaceRgb(it, color) }

    /**
     * QQ declares `loadColorStateList` as returning `SkinnableColorStateList`. A plain transparent list
     * fails SafeHook's return check, and three failures switch the whole colour feature off, so a
     * transparent result for a subclass-typed method keeps the host's class. Methods declared with the
     * base type (`declared`, when known) still take a plain transparent list.
     */
    internal fun clearStates(host: ColorStateList, declared: Class<*>? = null): ColorStateList {
        val plain = ColorStateList.valueOf(0)
        if (host.javaClass == ColorStateList::class.java || declared?.isInstance(plain) == true) return plain
        return remapSkinnable(host) { 0 }
    }

    /** Falls back to the untouched host list: a reflection miss must not count as a hook failure. */
    private fun remapSkinnable(host: ColorStateList, map: (Int) -> Int): ColorStateList = runCatching {
        if (host.javaClass.name != "com.tencent.theme.SkinnableColorStateList") return host
        val states = QqReflect.call(host, "getStateSpecs") ?: return host
        val colors = QqReflect.call(host, "getColors") as? IntArray ?: return host
        val replacement = IntArray(colors.size) { map(colors[it]) }
        val ctor = host.javaClass.getConstructor(states.javaClass, IntArray::class.java)
        (ctor.newInstance(states, replacement) as ColorStateList).also { tinted ->
            QqReflect.field(host, "skinData")?.let { it.set(tinted, it.get(host)) }
        }
    }.getOrDefault(host)

    private fun tintDrawable(original: Drawable, color: Int, resources: Resources): Drawable {
        val copy = original.constantState?.newDrawable(resources)?.mutate() ?: return original
        copy.alpha = original.alpha
        copy.state = original.state
        copy.level = original.level
        copy.bounds = original.bounds
        when (copy) {
            is ColorDrawable -> copy.color = ColorMapper.replaceRgb((original as ColorDrawable).color, color)
            is GradientDrawable -> copy.color?.let { copy.color = ColorMapper.stateList(it, color) }
                ?: copy.setTint(color or 0xff000000.toInt())
            else -> copy.setTint(color or 0xff000000.toInt())
        }
        return copy
    }
}


internal fun wrapperHasReplacement(view: View): Boolean =
    view.isType(QqFinders.BLUR) && InstalledVisualBackground.isInstalled(view)
