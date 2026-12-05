package io.github.kazewwk.velum.theme

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 引用展开（第 3.1 节）：以 `@` 开头的字符串 `@<组>/<名>` 引用 `tokens.<组>.<名>`，
 * 例如 `@color/primary`、`@radius/card`、`@material/glass`、`@font/title`。
 * 引用可链式（深度 ≤ 8），成环报错。展开失败的值被删除并记录问题（第 8 节：无效字段只忽略该字段）。
 */
object ReferenceExpander {
    const val MAX_DEPTH: Int = 8

    private val REF = Regex("^@([A-Za-z][A-Za-z0-9_]*)/([A-Za-z0-9_][A-Za-z0-9_.-]*)$")

    fun isReference(value: String): Boolean = value.startsWith("@")

    /**
     * 展开 [root] 中的全部引用。引用目标取自 [tokens]（默认是 [root] 的 `tokens` 节，应当已经应用过深色模式）。
     * 问题写入 [issues]，位置前缀为 [file]。
     */
    fun expand(
        root: JsonObject,
        issues: IssueCollector,
        file: String = "theme.json",
        tokens: JsonObject? = root["tokens"] as? JsonObject,
        basePath: String = "",
    ): JsonObject {
        val ctx = Context(tokens ?: JsonObject(emptyMap()), issues, file)
        return ctx.expandValue(root, basePath, emptyList()) as? JsonObject ?: JsonObject(emptyMap())
    }

    /** 展开任意元素（rules 的 apply 等）。 */
    fun expandElement(
        element: JsonElement,
        tokens: JsonObject,
        issues: IssueCollector,
        file: String,
        path: String,
    ): JsonElement? = Context(tokens, issues, file).expandValue(element, path, emptyList())

    /** 严格解析单个引用；失败抛 [ThemeFormatException]。 */
    fun resolve(reference: String, tokens: JsonObject): JsonElement {
        val issues = IssueCollector()
        val r = Context(tokens, issues, "tokens").expandValue(JsonPrimitive(reference), "", emptyList())
        if (r == null || issues.hasErrors) {
            throw ThemeFormatException(issues.errors.firstOrNull()?.message ?: "无法解析引用 $reference", reference)
        }
        return r
    }

    private class Context(val tokens: JsonObject, val issues: IssueCollector, val file: String) {
        fun loc(path: String) = "$file:$path"

        fun expandValue(value: JsonElement, path: String, stack: List<String>): JsonElement? = when (value) {
            is JsonObject -> {
                val out = LinkedHashMap<String, JsonElement>(value.size)
                for ((k, v) in value) {
                    val r = expandValue(v, childPath(path, k), stack)
                    if (r != null) out[k] = r
                }
                JsonObject(out)
            }
            is JsonArray -> JsonArray(value.mapIndexedNotNull { i, v -> expandValue(v, indexPath(path, i), stack) })
            is JsonPrimitive -> if (value.isString && isReference(value.content)) expandRef(value.content, path, stack) else value
        }

        private fun expandRef(ref: String, path: String, stack: List<String>): JsonElement? {
            val m = REF.matchEntire(ref)
            if (m == null) {
                issues.error(loc(path), "无效的引用写法 \"$ref\"（应为 @组/名称，如 @color/primary）")
                return null
            }
            val group = m.groupValues[1]
            val name = m.groupValues[2]
            if (ref in stack) {
                issues.error(loc(path), "引用成环：${(stack + ref).joinToString(" → ")}")
                return null
            }
            if (stack.size >= MAX_DEPTH) {
                issues.error(loc(path), "引用链超过 $MAX_DEPTH 层：${(stack + ref).joinToString(" → ")}")
                return null
            }
            val groupObj = tokens[group] as? JsonObject
            val target = groupObj?.get(name)
            if (target == null || target is kotlinx.serialization.json.JsonNull) {
                issues.error(loc(path), "引用 $ref 未定义（tokens.$group.$name 不存在）")
                return null
            }
            return expandValue(target, path, stack + ref)
        }
    }
}
