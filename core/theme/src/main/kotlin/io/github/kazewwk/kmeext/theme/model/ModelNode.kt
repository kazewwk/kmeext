package io.github.kazewwk.kmeext.theme.model

import io.github.kazewwk.kmeext.theme.AssetRefs
import io.github.kazewwk.kmeext.theme.model.VisualState.*
import io.github.kazewwk.kmeext.theme.IssueCollector
import io.github.kazewwk.kmeext.theme.LocalizedText
import io.github.kazewwk.kmeext.theme.PathRules
import io.github.kazewwk.kmeext.theme.asBoolean
import io.github.kazewwk.kmeext.theme.asLong
import io.github.kazewwk.kmeext.theme.asNumber
import io.github.kazewwk.kmeext.theme.asString
import io.github.kazewwk.kmeext.theme.childPath
import io.github.kazewwk.kmeext.theme.indexPath
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull

/** Reads an optional value while keeping its original location for diagnostics. */
internal class ModelNode(
    val value: JsonElement?,
    private val path: String,
    private val issues: IssueCollector,
    private val strictLimits: Boolean = false,
) {
    operator fun get(key: String): ModelNode = child(key, (value as? JsonObject)?.get(key)?.takeUnless { it is JsonNull })
    private fun child(key: String, element: JsonElement?) =
        ModelNode(element, if (path.endsWith(':')) path + key else childPath(path, key), issues, strictLimits)

    fun warn(message: String) = issues.warn(path, message)
    fun limit(message: String) {
        if (strictLimits) issues.error(path, message) else warn(message)
    }

    fun <T : Any> read(message: String, parse: (JsonElement) -> T?): T? {
        val element = value ?: return null
        return parse(element) ?: run {
            warn(message)
            null
        }
    }

    fun required(): ModelNode {
        if (value == null) warn("缺少必需字段")
        return this
    }

    fun <T> obj(parse: ModelNode.() -> T?): T? {
        if (value == null) return null
        if (value is JsonObject) return parse()
        warn("应为对象")
        return null
    }

    fun entries(): Map<String, ModelNode> =
        read("应为对象") { (it as? JsonObject)?.mapValues { (key, element) -> child(key, element) } } ?: emptyMap()

    fun items(max: Int = Int.MAX_VALUE): List<ModelNode>? {
        val array = read("应为数组") { it as? JsonArray } ?: return null
        if (array.size > max) limit("最多允许 $max 项，已忽略多出的项")
        return array.take(max).mapIndexed { i, item -> ModelNode(item.takeUnless { it is JsonNull }, indexPath(path, i), issues, strictLimits) }
    }

    fun text(): String? = read("应为字符串") { it.asString }
    fun bool(): Boolean? = read("应为布尔值") { it.asBoolean }
    fun float(): Float? = read("应为有限数字") { it.asNumber?.toFloat()?.takeIf(Float::isFinite) }
    fun long(): Long? = read("应为整数") { it.asLong }

    fun int(range: IntRange = Int.MIN_VALUE..Int.MAX_VALUE): Int? {
        val n = long() ?: return null
        if (n in range.first.toLong()..range.last.toLong()) return n.toInt()
        limit("应介于 ${range.first} 和 ${range.last} 之间")
        return null
    }

    fun nonNegativeLong(): Long? = read("应为非负整数") { it.asLong?.takeIf { n -> n >= 0 } }

    fun bounded(range: ClosedFloatingPointRange<Float>, clamp: Boolean = false): Float? {
        val n = read("应为有限数字") { it.asNumber } ?: return null
        val min = range.start.toString().toDouble()
        val max = range.endInclusive.toString().toDouble()
        if (n in min..max) return n.toFloat()
        val message = "应介于 ${range.start} 和 ${range.endInclusive} 之间"
        if (clamp) {
            warn("$message，已截断")
            return n.coerceIn(min, max).toFloat()
        }
        limit(message)
        return null
    }

    fun <T> choice(choices: Iterable<T>, key: (T) -> String): T? =
        read("应为 ${choices.joinToString("、", transform = key)} 之一") { element ->
            choices.firstOrNull { key(it) == element.asString }
        }

    fun choice(vararg values: String): String? = choice(values.asList()) { it }
    fun strings(allowed: Set<String>? = null): List<String>? = items()?.mapNotNull {
        if (allowed == null) it.text() else it.choice(allowed) { option -> option }
    }

    fun localized(): LocalizedText? {
        value?.asString?.let { return LocalizedText.of(it) }
        return entries().mapNotNull { (language, node) ->
            if (language.isBlank()) {
                node.warn("语言键不能为空")
                null
            } else node.text()?.let { language to it }
        }.toMap().takeIf { it.isNotEmpty() }?.let(::LocalizedText)
            ?: run { if (value is JsonObject) warn("没有有效的语言值"); null }
    }

    fun color(): ThemeColor? {
        if (value?.asString?.trim() == "#") return null
        return read("无效的颜色值") { it.asString?.let(ThemeColor::parseOrNull) }
    }
    fun colors(): StateValue<ThemeColor>? = states(ModelNode::color)

    fun asset(): AssetRef? {
        if (value !is JsonObject) {
            return read("应为有效的素材路径") { element -> element.asString?.takeIf(::validAssetPath) }
                ?.let(::AssetRef)
        }
        fun band(key: String) = this[key].read("应为有效的素材路径") { it.asString?.takeIf(::validAssetPath) }
        val asset = AssetRef(
            hd = band("hd"), fhd = band("fhd"), qhd = band("qhd"),
            preferred = this["preferred"].takeUnless { it.value.asStringOrNull() == "auto" }
                ?.choice(AssetTier.entries, AssetTier::key),
        )
        if (asset.paths.isNotEmpty()) return asset
        warn("分辨率对象须含一个有效的 hd、fhd 或 qhd 路径")
        return null
    }

    fun assets(): StateValue<AssetRef>? = states(ModelNode::asset)

    fun hasStates(): Boolean = value is JsonObject && VisualState.entries.any { it.key in value }

    fun <T> states(parse: (ModelNode) -> T?): StateValue<T>? {
        if (!hasStates()) return parse(this)?.let { StateValue(normal = it) }
        fun state(state: VisualState) = parse(this[state.key])
        return StateValue(
            state(NORMAL), state(PRESSED), state(SELECTED), state(DISABLED),
            state(FOCUSED), state(WINDOW_FOCUSED), state(ENABLED_FOCUSED),
        ).takeIf { it.normal != null || it.hasVariants }
    }

    fun insets(): Insets? = tuple(4)?.map { it.float() }?.let { values ->
        if (values.any { it == null }) null
        else Insets(values[0]!!, values[1]!!, values[2]!!, values[3]!!)
    }

    fun floatRange(read: (ModelNode) -> Float? = ModelNode::float): FloatRange? {
        val nodes = tuple(2) ?: return null
        val min = read(nodes[0]) ?: return null
        val max = read(nodes[1]) ?: return null
        if (min <= max) return FloatRange(min, max)
        warn("区间下限不得大于上限")
        return null
    }

    fun tuple(size: Int): List<ModelNode>? = items()?.takeIf {
        if (it.size == size) true else {
            warn("应为 $size 项数组")
            false
        }
    }

    private fun validAssetPath(path: String): Boolean =
        AssetRefs.isAssetRef(path) && PathRules.isValid(AssetRefs.parseQualified(path)?.second ?: path)
}
