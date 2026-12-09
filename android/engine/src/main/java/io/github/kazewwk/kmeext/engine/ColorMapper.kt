package io.github.kazewwk.kmeext.engine

import android.content.res.ColorStateList
import android.content.res.Resources
import android.os.Build
import io.github.kazewwk.kmeext.theme.model.ThemeModel

data class ColorMapSpec(
    val resources: Map<String, String> = emptyMap(),
    val tokens: Map<String, String> = emptyMap(),
    val transparentKmeerBorders: Set<String> = emptySet(),
)

class ColorMapper(private val spec: ColorMapSpec) {
    fun resource(name: String, original: Int, theme: ThemeModel?): Int =
        if (transparent(name, theme)) 0 else map(spec.resources[name], original, theme)

    fun transparent(name: String, theme: ThemeModel?): Boolean =
        name in spec.transparentKmeerBorders && theme?.layout?.get("main")?.kmeerModule != null
    fun token(name: String, original: Int, theme: ThemeModel?): Int = map(spec.tokens[name], original, theme)

    internal fun install(safe: SafeHook, theme: (Resources) -> ThemeModel?) {
        if (spec.resources.isEmpty() && spec.transparentKmeerBorders.isEmpty()) return
        listOf(arrayOf(Int::class.javaPrimitiveType!!), arrayOf(Int::class.javaPrimitiveType!!, Resources.Theme::class.java)).forEach { types ->
            safe.install(Resources::class.java.getMethod("getColor", *types), Feature.COLOR, HookCallbacks(after = { call, result ->
                val resources = call.receiver as Resources
                val name = entryName(resources, call.args[0] as Int)
                if (name != null && (name in spec.resources || name in spec.transparentKmeerBorders)) resource(name, result as Int, theme(resources)) else result
            }))
            safe.install(Resources::class.java.getMethod("getColorStateList", *types), Feature.COLOR, HookCallbacks(after = { call, result ->
                val resources = call.receiver as Resources
                val name = entryName(resources, call.args[0] as Int) ?: return@HookCallbacks result
                if (result !is ColorStateList || name !in spec.resources && name !in spec.transparentKmeerBorders) {
                    return@HookCallbacks result
                }
                val model = theme(resources)
                if (transparent(name, model)) return@HookCallbacks ColorStateList.valueOf(0)
                val replacement = spec.resources[name]?.let { model?.color(it)?.argb }
                if (replacement == null) result else stateList(result, replacement)
            }))
        }
    }

    private fun map(key: String?, original: Int, theme: ThemeModel?): Int =
        key?.let { theme?.color(it)?.argb }?.let { replaceRgb(original, it) } ?: original

    companion object {
        fun replaceRgb(original: Int, replacement: Int): Int =
            (original and 0xff000000.toInt()) or (replacement and 0xffffff)

        fun stateList(original: ColorStateList, rgb: Int): ColorStateList {
            // Parcel representation preserves arbitrary host state specifications on API 27–30 as well.
            val parcel = android.os.Parcel.obtain()
            return try {
                original.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                val states = Array(parcel.readInt()) { parcel.createIntArray() ?: intArrayOf() }
                val colors = parcel.createIntArray() ?: return original
                ColorStateList(states, colors.map { replaceRgb(it, rgb) }.toIntArray())
            } finally {
                parcel.recycle()
            }
        }
    }
}

// Generated and programmatic ids have no package byte; looking them up throws and logs on every call.
internal fun entryName(resources: Resources, id: Int): String? = if (id == -1 || id ushr 24 == 0) null
    else runCatching { resources.getResourceEntryName(id) }.getOrNull()
