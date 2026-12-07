package io.github.kazewwk.kmeext.theme

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 第 4 节合并语义：
 * 1. 对象逐键递归合并，后者覆盖前者；
 * 2. 数组整体替换；
 * 3. `null` 删除该键；
 * 4. 对象内 `"$replace": true` 表示整个对象替换（`$replace` 本身不保留）；
 * 5. 标量直接覆盖；
 * 6. `dark` 子对象在合并阶段按普通对象处理，最终取值时才由 [applyDark] 应用。
 *
 * 延迟生效的子树：`dark` 对象与根上的 `apps.<app>` 对象要等到 [applyDark] / [applyApp] 才“叠”到宿主对象上，
 * 因此其中的 `null` 与 `$replace` 在合并阶段作为标记保留，到真正应用时才生效。例如
 * `apps.wechat.effects.particles: null` 在微信里删除粒子，`surfaces.chat.dark.background: null`
 * 在深色模式下去掉聊天背景。
 */
object JsonMerge {
    const val REPLACE: String = "\$replace"
    const val DARK: String = "dark"
    const val APPS: String = "apps"

    private class Ctx(val root: Boolean, val keepMarkers: Boolean) {
        fun child(key: String, value: JsonElement?): Ctx = Ctx(
            root = false,
            keepMarkers = keepMarkers ||
                (key == DARK && value is JsonObject) ||
                (root && key == APPS && value is JsonObject),
        )

        companion object {
            val ROOT = Ctx(root = true, keepMarkers = false)
            val NESTED = Ctx(root = false, keepMarkers = false)
            val DEFERRED = Ctx(root = false, keepMarkers = true)
        }
    }

    /** 把 [overlay] 合并到 [base] 上。返回 null 表示结果为“删除”。 */
    fun merge(base: JsonElement?, overlay: JsonElement?): JsonElement? = mergeValue(base, overlay, Ctx.ROOT)

    /** 对象合并的便捷形式；结果被删除时返回空对象。 */
    fun merge(base: JsonObject, overlay: JsonObject): JsonObject =
        mergeValue(base, overlay, Ctx.ROOT) as? JsonObject ?: JsonObject(emptyMap())

    /** 按顺序合并多层（第一层在最底下）。 */
    fun mergeAll(layers: Iterable<JsonObject>): JsonObject =
        layers.fold(JsonObject(emptyMap())) { acc, layer -> merge(acc, layer) }

    /** 规范化单个对象：去掉 `null` 与 `$replace`（延迟子树中的标记保留）。 */
    fun normalize(obj: JsonObject): JsonObject = merge(JsonObject(emptyMap()), obj)

    private fun mergeValue(base: JsonElement?, overlay: JsonElement?, ctx: Ctx): JsonElement? {
        return when (overlay) {
            null -> base
            is JsonNull -> if (ctx.keepMarkers) JsonNull else null
            is JsonObject -> {
                val replace = overlay[REPLACE]?.let { it is JsonPrimitive && !it.isString && it.content == "true" } == true
                val result = LinkedHashMap<String, JsonElement>()
                if (!replace && base is JsonObject) {
                    result.putAll(base)
                } else if (ctx.keepMarkers && (replace || base != null)) {
                    result[REPLACE] = JsonPrimitive(true)
                }
                for ((k, v) in overlay) {
                    if (k == REPLACE) continue
                    val r = mergeValue(result[k], v, ctx.child(k, v))
                    if (r == null) result.remove(k) else result[k] = r
                }
                JsonObject(result)
            }
            is JsonArray -> overlay
            else -> overlay
        }
    }

    /** 应用级合并：顶层（去掉 `apps`）→ `apps.<app>`。 */
    fun applyApp(theme: JsonObject, app: HostTarget): JsonObject {
        val top = theme.without(APPS)
        val overlay = theme[APPS]?.asObject?.get(app.key)?.asObject?.without(APPS)
        return selectDarkApp(if (overlay == null) top else applyOverlay(top, overlay), app)
    }

    internal fun selectDarkApp(view: JsonObject, app: HostTarget): JsonObject {
        val dark = view[DARK]?.asObject ?: return view
        val apps = dark[APPS]?.asObject ?: return view
        val overlay = apps[app.key]?.asObject?.without(APPS)
        val common = dark.without(APPS)
        val selected = mergeValue(common, overlay, Ctx.DEFERRED) as JsonObject
        return JsonObject(view + (DARK to selected))
    }

    internal fun applyOverlay(base: JsonObject, overlay: JsonObject): JsonObject =
        mergeValue(base, overlay, Ctx.NESTED) as JsonObject

    /**
     * 深色模式：[dark] 为 true 时把每个对象的 `dark` 子对象合并到该对象之上（自外向内），
     * 为 false 时去掉所有 `dark` 子对象。值不是对象的 `dark` 键视为普通键保留。
     */
    fun applyDark(obj: JsonObject, dark: Boolean): JsonObject {
        var merged = obj
        while (true) {
            val patch = merged[DARK] as? JsonObject ?: break
            val withoutDark = merged.without(DARK)
            merged = if (dark) applyOverlay(withoutDark, patch) else withoutDark
        }
        val out = LinkedHashMap<String, JsonElement>(merged.size)
        for ((k, v) in merged) out[k] = applyDarkValue(v, dark)
        return JsonObject(out)
    }

    private fun applyDarkValue(v: JsonElement, dark: Boolean): JsonElement = when (v) {
        is JsonObject -> applyDark(v, dark)
        is JsonArray -> JsonArray(v.map { applyDarkValue(it, dark) })
        else -> v
    }

    /** 去掉残留的标记（`null` 值与 `$replace` 键），用于最终输出。 */
    fun stripMarkers(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.filter { (k, v) -> k != REPLACE && v !is JsonNull }.mapValues { stripMarkers(it.value) },
        )
        is JsonArray -> JsonArray(element.map { stripMarkers(it) })
        else -> element
    }
}
