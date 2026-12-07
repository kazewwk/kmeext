package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * 主题 JSON 的读写。读入允许 `//`、`/* */` 注释与尾逗号；输出为两空格缩进、无注释的标准 JSON。
 */
@OptIn(ExperimentalSerializationApi::class)
object ThemeJson {
    /** 单个 JSON 文件上限：1 MiB。 */
    const val MAX_JSON_BYTES: Int = 1 shl 20

    private val reader = Json {
        allowComments = true
        allowTrailingComma = true
        isLenient = false
    }

    private val pretty = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    private val number = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")

    private val compact = Json
    private val JSON_LITERALS = setOf("true", "false", "null")

    /** 解析 UTF-8 字节；超过 1 MiB、编码错误或语法错误都抛 [ThemeFormatException]。 */
    fun parse(bytes: ByteArray, name: String): JsonElement {
        if (bytes.size > MAX_JSON_BYTES) {
            throw ThemeFormatException("JSON 文件超过 1 MiB 上限（${bytes.size} 字节）", name)
        }
        return parseText(decodeUtf8(bytes, name), name)
    }

    fun parse(text: String, name: String): JsonElement {
        if (text.length > MAX_JSON_BYTES || text.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) {
            throw ThemeFormatException("JSON 文件超过 1 MiB 上限", name)
        }
        return parseText(text, name)
    }

    private fun parseText(text: String, name: String): JsonElement {
        val element = try {
            reader.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw ThemeFormatException("JSON 语法错误：${e.message?.lineSequence()?.firstOrNull() ?: "无法解析"}", name, e)
        } catch (e: IllegalArgumentException) {
            throw ThemeFormatException("JSON 语法错误：${e.message?.lineSequence()?.firstOrNull() ?: "无法解析"}", name, e)
        }
        // The tree reader may preserve an unquoted word as a literal even in strict mode.
        val pending = ArrayDeque<JsonElement>()
        pending.addLast(element)
        while (pending.isNotEmpty()) {
            when (val value = pending.removeLast()) {
                is JsonObject -> pending.addAll(value.values)
                is JsonArray -> pending.addAll(value)
                is JsonPrimitive -> if (!value.isString && value.content !in JSON_LITERALS && !number.matches(value.content)) {
                    throw ThemeFormatException("JSON 包含无效的未加引号的值", name)
                }
            }
        }
        return element
    }

    /** 解析并要求顶层为对象。 */
    fun parseObject(bytes: ByteArray, name: String): JsonObject {
        val element = parse(bytes, name) as? JsonObject ?: throw ThemeFormatException("JSON 顶层必须是对象", name)
        return if (name == LoadedTheme.THEME) textColorOverrides(element) else element
    }

    /** 格式化输出（两空格缩进，末尾换行）。 */
    fun format(element: JsonElement): String = pretty.encodeToString(JsonElement.serializer(), element) + "\n"

    fun formatBytes(element: JsonElement): ByteArray = format(element).toByteArray(Charsets.UTF_8)

    fun compact(element: JsonElement): String = compact.encodeToString(JsonElement.serializer(), element)

    private val textColorFields = setOf("textColor", "linkColor", "nickname", "nicknameExtra")
    private val colorStates = VisualState.entries.mapTo(mutableSetOf(), VisualState::key) + JsonMerge.DARK

    // Remove invalid overrides before inheritance, while keeping null as an explicit deletion.
    private fun textColorOverrides(theme: JsonObject): JsonObject = JsonObject(theme.mapValues { (key, value) ->
        if (value !is JsonObject) value
        else when (key) {
            "components" -> componentTextColors(value)
            "apps" -> JsonObject(value.mapValues { (_, app) -> app.asObject?.let(::textColorOverrides) ?: app })
            JsonMerge.DARK -> textColorOverrides(value)
            else -> value
        }
    })

    private fun componentTextColors(component: JsonObject): JsonObject = JsonObject(buildMap {
        for ((key, value) in component) {
            val field = if (key in textColorFields) usableColor(value)
                else value.asObject?.let(::componentTextColors) ?: value
            if (field != null) put(key, field)
        }
    })

    private fun usableColor(value: JsonElement): JsonElement? {
        if (value is JsonObject) {
            return JsonObject(buildMap {
                for ((key, state) in value) {
                    val usable = if (key in colorStates) usableColor(state) else state
                    if (usable != null) put(key, usable)
                }
            }).takeIf { it.isNotEmpty() }
        }
        val text = value.asString ?: return value
        return value.takeIf { text.startsWith("@") || ThemeColor.isColor(text) }
    }

    private fun decodeUtf8(bytes: ByteArray, name: String): String {
        var start = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            start = 3
        }
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
        } catch (e: CharacterCodingException) {
            throw ThemeFormatException("JSON 文件不是有效的 UTF-8 编码", name, e)
        }
    }
}

// ---- JsonElement 小工具 ----

internal val JsonElement.asObject: JsonObject? get() = this as? JsonObject
internal val JsonElement.asArray: JsonArray? get() = this as? JsonArray

/** 仅当元素是 JSON 字符串时返回内容（数字、布尔不算）。 */
internal val JsonElement.asString: String?
    get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal val JsonElement.asNumber: Double?
    get() = (this as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.doubleOrNull?.takeIf(Double::isFinite)

internal val JsonElement.asLong: Long?
    get() {
        val p = this as? JsonPrimitive ?: return null
        if (p.isString || p is JsonNull) return null
        p.longOrNull?.let { return it }
        val number = p.content.toBigDecimalOrNull() ?: return null
        return try {
            number.longValueExact()
        } catch (_: ArithmeticException) {
            null
        }
    }

internal val JsonElement.asBoolean: Boolean?
    get() = (this as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.booleanOrNull

internal fun JsonObject.without(vararg keys: String): JsonObject =
    if (keys.none { it in this }) this else JsonObject(filterKeys { it !in keys })

/** 深度遍历所有字符串值，用 [transform] 替换；返回 null 表示删除该值（数组中保留位置）。 */
internal fun JsonElement.mapStrings(path: String = "", transform: (path: String, value: String) -> JsonElement?): JsonElement? =
    when (this) {
        is JsonObject -> {
            val out = LinkedHashMap<String, JsonElement>(size)
            for ((k, v) in this) {
                val r = v.mapStrings(childPath(path, k), transform)
                if (r != null) out[k] = r
            }
            JsonObject(out)
        }
        is JsonArray -> JsonArray(mapIndexed { i, v -> v.mapStrings(indexPath(path, i), transform) ?: JsonNull })
        is JsonPrimitive -> if (isString) transform(path, content) else this
    }

/** 深度遍历所有字符串值（只读）。 */
internal fun JsonElement.forEachString(path: String = "", action: (path: String, value: String) -> Unit) {
    when (this) {
        is JsonObject -> for ((k, v) in this) v.forEachString(childPath(path, k), action)
        is JsonArray -> forEachIndexed { i, v -> v.forEachString(indexPath(path, i), action) }
        is JsonPrimitive -> if (isString) action(path, content)
    }
}
