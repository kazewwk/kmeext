package io.github.kazewwk.kmeext.engine

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView
import io.github.kazewwk.kmeext.render.FontRegistry
import io.github.kazewwk.kmeext.render.RenderAssets
import io.github.kazewwk.kmeext.theme.model.FontSpec
import java.lang.reflect.Field
import java.util.WeakHashMap

class FontController(private val context: Context) {
    private data class Saved(
        val face: Typeface?, val size: Float, val target: String, val styledFace: Typeface?, val styledSize: Float,
        val fallbackLineSpacing: Boolean?,
    )
    private val applied = WeakHashMap<TextView, Saved>()
    private val sourceDefault = Typeface.DEFAULT
    private val sourceSans = Typeface.SANS_SERIF
    private val sourceBold = Typeface.DEFAULT_BOLD
    private val globals = linkedMapOf<Field, Any?>()
    @Volatile private var global: Typeface? = null
    private var font: SpecMapper.Font? = null
    private var registry: FontRegistry? = null
    private var assets: RenderAssets? = null

    fun update(spec: FontSpec?, assets: RenderAssets?) {
        val mapped = if (assets == null || spec == null) null else SpecMapper(AssetResolver.forContext(context, assets.source)).font(spec)
        if (mapped == font && assets === this.assets) return
        restoreAll()
        this.assets = assets
        registry = assets?.let { FontRegistry(context, it) }
        font = mapped
        // A scoped font is applied only to the adapter's identified TextViews.
        global = if (mapped?.applyTo?.isEmpty() == true) load("default") else null
        global?.let(::patchDefaults)
    }

    val active: Boolean get() = font != null

    fun apply(view: TextView, target: String) {
        val current = font ?: return
        if (current.applyTo.isNotEmpty() && target !in current.applyTo) {
            restore(view)
            return
        }
        val previous = applied[view]
        if (previous != null && previous.target == target && previous.styledFace === view.typeface &&
            previous.styledSize == view.textSize) return
        val originalFace = if (previous != null && previous.styledFace === view.typeface) previous.face else view.typeface
        val originalSize = if (previous != null && previous.styledSize == view.textSize) previous.size else view.textSize
        val next = load(if (target == "title") "title" else "default") ?: load("default")
        if (next == null && current.scale == 1f) return
        var fallbackLineSpacing = previous?.fallbackLineSpacing
        if (next != null) {
            view.typeface = Typeface.create(next, originalFace?.style ?: Typeface.NORMAL)
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                if (fallbackLineSpacing == null) fallbackLineSpacing = view.isFallbackLineSpacing
                view.setFallbackLineSpacing(true)
            }
        }
        val nextSize = originalSize * current.scale
        if (view.textSize != nextSize) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, nextSize)
        applied[view] = Saved(originalFace, originalSize, target, view.typeface, view.textSize, fallbackLineSpacing)
    }

    fun restore(view: TextView) {
        val original = applied.remove(view) ?: return
        if (view.typeface === original.styledFace) view.typeface = original.face
        if (view.textSize == original.styledSize) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, original.size)
        if (android.os.Build.VERSION.SDK_INT >= 28 && view.isFallbackLineSpacing) {
            original.fallbackLineSpacing?.let(view::setFallbackLineSpacing)
        }
    }

    fun restoreAll() {
        global = null
        applied.keys.toList().forEach(::restore)
        globals.forEach { (field, original) -> runCatching { field.set(null, original) } }
        globals.clear()
    }

    internal fun install(safe: SafeHook) {
        val typeface = Typeface::class.java
        val style = Int::class.javaPrimitiveType!!
        safe.install(typeface.getMethod("create", String::class.java, style), Feature.FONT, HookCallbacks(after = { call, result ->
            val name = call.args[0]
            val face = global
            if (face != null && (name == null || name == "sans-serif")) Typeface.create(face, call.args[1] as Int) else result
        }))
        safe.install(typeface.getMethod("defaultFromStyle", style), Feature.FONT, HookCallbacks(after = { call, result ->
            global?.let { Typeface.create(it, call.args[0] as Int) } ?: result
        }))
        safe.install(TextView::class.java.getMethod("setTypeface", typeface, style), Feature.FONT, HookCallbacks(before = { call ->
            defaultFace(call.args[0])?.let { call.args[0] = it }
        }))
        safe.install(TextView::class.java.getMethod("setTypeface", typeface), Feature.FONT, HookCallbacks(before = { call ->
            defaultFace(call.args[0])?.let { call.args[0] = it }
        }))
    }

    private fun defaultFace(value: Any?): Typeface? = when {
        value === sourceBold -> global?.let { Typeface.create(it, Typeface.BOLD) }
        value == null || value === sourceDefault || value === sourceSans -> global
        else -> null
    }

    private fun load(name: String) = font?.faces?.get(name)?.let { registry?.load(it) }

    private fun patchDefaults(face: Typeface) {
        val typeface = Typeface::class.java
        fun replace(name: String, value: (Any?) -> Any) {
            // Some Android versions protect final framework fields. The public hook path still applies.
            runCatching {
                val field = typeface.getDeclaredField(name).apply { isAccessible = true }
                val original = field.get(null)
                field.set(null, value(original))
                globals[field] = original
            }
        }
        replace("DEFAULT") { face }
        replace("SANS_SERIF") { face }
        replace("DEFAULT_BOLD") { Typeface.create(face, Typeface.BOLD) }
        replace("sDefaults") { Array(4) { Typeface.create(face, it) } }
        replace("sSystemFontMap") {
            @Suppress("UNCHECKED_CAST")
            HashMap(it as Map<String, Typeface>).apply { put("sans-serif", face) }
        }
    }
}
