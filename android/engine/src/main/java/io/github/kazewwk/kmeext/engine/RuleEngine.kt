package io.github.kazewwk.kmeext.engine

import android.graphics.Outline
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.render.FontRegistry
import io.github.kazewwk.kmeext.theme.RuleMatch
import io.github.kazewwk.kmeext.theme.ThemeRule
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import java.lang.ref.WeakReference
import java.util.WeakHashMap

class RuleEngine internal constructor(
    private val styles: VisualStyles,
    private val sourceName: (View) -> String?,
    private val guarded: (() -> Unit) -> Unit,
) {
    private data class Fingerprint(val id: String?, val src: String?, val text: String?, val description: String?,
                                   val tag: String?, val depth: Int)
    private data class Applied(val fingerprint: Fingerprint, val values: Map<String, kotlinx.serialization.json.JsonElement>)
    private val cache = WeakHashMap<View, Applied>()
    private var detach: (() -> Unit)? = null
    private var lastTraversal: Long? = null
    private val fonts = WeakHashMap<android.content.Context, FontRegistry>()

    fun bind(root: View, page: String, rules: List<ThemeRule>, theme: ThemeModel) {
        clear()
        val active = rules.filter { it.surface == page || it.surface == "global" }.take(256)
        if (active.isEmpty()) return
        val scan = Runnable {
            guarded {
                lastTraversal = SystemClock.uptimeMillis()
                val seen = hashSetOf<View>()
                visitViews(root) { view, depth ->
                    seen += view
                    val data = fingerprint(view, depth, sourceName)
                    if (cache[view]?.fingerprint != data) {
                        val values = linkedMapOf<String, kotlinx.serialization.json.JsonElement>()
                        for (rule in active) if (matches(rule.match, view, data)) values.putAll(rule.apply.filterKeys(::allows))
                        if (values != cache[view]?.values) {
                            styles.restore(view)
                            apply(view, JsonObject(values), theme)
                        }
                        cache[view] = Applied(data, values)
                    }
                }
                cache.keys.toList().filterNot { it in seen }.forEach { styles.restore(it); cache.remove(it) }
            }
        }
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            val delay = (lastTraversal?.let { 120 - (SystemClock.uptimeMillis() - it) } ?: 0).coerceAtLeast(0)
            root.removeCallbacks(scan)
            root.postDelayed(scan, delay)
        }
        root.viewTreeObserver.addOnGlobalLayoutListener(listener)
        root.post(scan)
        detach = {
            root.removeCallbacks(scan)
            root.viewTreeObserver.removeOnGlobalLayoutListener(listener)
        }
    }

    fun clear() {
        detach?.invoke()
        detach = null
        cache.clear()
        lastTraversal = null
        styles.restoreAll()
    }

    private fun apply(view: View, values: JsonObject, theme: ThemeModel) {
        fun subset(vararg entries: Pair<String, String>) = JsonObject(
            entries.mapNotNull { (from, to) -> values[from]?.let { to to it } }.toMap()
        )
        fun float(key: String) = (values[key] as? JsonPrimitive)?.floatOrNull?.takeIf(Float::isFinite)
        val parsed = ThemeModel.parse(JsonObject(mapOf("components" to JsonObject(mapOf(
            "titleBar" to subset("background" to "background", "textColor" to "textColor", "tint" to "iconTint"),
            "inputField" to subset("hintColor" to "hintColor"),
            "card" to subset("foreground" to "background"),
        ))))).components
        val radius = float("radius")?.coerceAtLeast(0f)
        styles.background(view, parsed.titleBar?.background, radius ?: 0f)
        parsed.card?.background?.let { background ->
            styles.drawable(view, background, radius ?: 0f)?.let { drawable ->
                val original = view.foreground
                styles.remember(view, "foreground") { it.foreground = original }
                view.foreground = drawable
            }
        }
        (parsed.titleBar?.iconTint as? io.github.kazewwk.kmeext.theme.model.Tint.Color)
            ?.color?.colorList()?.let { styles.tint(view, it) }
        float("alpha")?.let { next ->
            val original = view.alpha
            styles.remember(view, "alpha") { it.alpha = original }
            view.alpha = next.coerceIn(.2f, 1f)
        }
        float("elevation")?.let { next ->
            val original = view.elevation
            styles.remember(view, "elevation") { it.elevation = original }
            view.elevation = next * view.resources.displayMetrics.density
        }
        if (radius != null) {
            val original = view.outlineProvider
            val clipped = view.clipToOutline
            styles.remember(view, "radius") { it.outlineProvider = original; it.clipToOutline = clipped }
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius * view.resources.displayMetrics.density)
                }
            }
            view.clipToOutline = true
        }
        if (view is TextView) {
            styles.text(view, parsed.titleBar?.textColor)
            styles.hint(view, parsed.inputField?.hintColor)
            val path = (values["font"] as? JsonPrimitive)?.contentOrNull
            val face = path?.let { theme.tokens.font?.faces?.get(it) ?: io.github.kazewwk.kmeext.theme.model.AssetRef(it) }
            val typeface = face?.let { fonts.getOrPut(view.context) { FontRegistry(view.context, styles.assets) }.load(AssetResolver.forContext(view.context, styles.assets.source)(it)) }
            if (typeface != null) {
                val original = view.typeface
                styles.remember(view, "font") { (it as TextView).typeface = original }
                view.typeface = Typeface.create(typeface, original?.style ?: Typeface.NORMAL)
            }
        }
    }

    companion object {
        private val allowed = setOf("background", "foreground", "alpha", "textColor", "hintColor", "tint", "radius", "elevation", "font")
        fun allows(key: String) = key in allowed

        fun matches(rule: RuleMatch, view: View, depth: Int, sourceName: (View) -> String? = { null }): Boolean =
            matches(rule, view, fingerprint(view, depth, sourceName))

        private fun matches(rule: RuleMatch, view: View, data: Fingerprint): Boolean =
            (rule.className == null || generateSequence<Class<*>>(view.javaClass) { it.superclass }
                .any { matchGlob(rule.className!!, it.name) }) &&
                (rule.id == null || rule.id == data.id) &&
                (rule.idContains == null || data.id?.contains(rule.idContains!!) == true) &&
                (rule.srcName == null || rule.srcName == data.src) &&
                (rule.text == null || rule.text == data.text) &&
                (rule.contentDescription == null || rule.contentDescription == data.description) &&
                (rule.tag == null || rule.tag == data.tag) && (rule.depth == null || data.depth in rule.depth!!)

        private fun fingerprint(view: View, depth: Int, sourceName: (View) -> String?) = Fingerprint(
            entryName(view.resources, view.id), if (view is ImageView) sourceName(view) else null,
            (view as? TextView)?.text?.toString(), view.contentDescription?.toString(), view.tag as? String, depth,
        )
    }
}

internal class ImageSources(private val adapter: HostAdapter) {
    private data class Source(val name: String, val drawable: WeakReference<android.graphics.drawable.Drawable>)
    private val sources = WeakHashMap<ImageView, Source>()

    fun install(safe: SafeHook) {
        safe.install(ImageView::class.java.getConstructor(android.content.Context::class.java, AttributeSet::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType), Feature.RULES, HookCallbacks(after = { call, result ->
            val view = call.receiver as ImageView
            val attributes = call.args[1] as? AttributeSet
            if (attributes != null) {
                val styled = view.context.obtainStyledAttributes(attributes, intArrayOf(android.R.attr.src),
                    call.args[2] as Int, call.args[3] as Int)
                try {
                    remember(view, styled.getResourceId(0, 0))
                } finally {
                    styled.recycle()
                }
            }
            result
        }))
        safe.install(ImageView::class.java.getMethod("setImageResource", Int::class.javaPrimitiveType), Feature.RULES,
            HookCallbacks(after = { call, result ->
                remember(call.receiver as ImageView, call.args[0] as Int)
                result
            }))
    }

    private fun remember(view: ImageView, id: Int) {
        val name = entryName(view.resources, id)
        val drawable = view.drawable
        if (name != null && drawable != null) sources[view] = Source(name, WeakReference(drawable))
        else sources.remove(view)
    }

    fun name(view: View): String? = adapter.sourceName(view) ?: if (view is ImageView) {
        sources[view]?.takeIf { it.drawable.get() === view.drawable }?.name
    } else null
}
