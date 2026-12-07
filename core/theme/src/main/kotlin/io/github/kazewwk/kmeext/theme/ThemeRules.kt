package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.ModelNode
import io.github.kazewwk.kmeext.theme.model.background
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class RuleMatch(
    val className: String? = null,
    val id: String? = null,
    val idContains: String? = null,
    val srcName: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val tag: String? = null,
    val depth: IntRange? = null,
)

data class ThemeRule(
    val app: HostTarget,
    val surface: String,
    val match: RuleMatch,
    val apply: JsonObject,
    internal val matchJson: JsonObject,
) {
    internal fun toJson(): JsonObject = JsonObject(mapOf(
        "app" to JsonPrimitive(app.key),
        "surface" to JsonPrimitive(surface),
        "match" to matchJson,
        "apply" to apply,
    ))
}

internal data class RuleInput(val json: JsonObject, val location: String)

internal object ThemeRules {
    const val MAX_PER_PAGE = 128
    private val stringMatches = setOf("class", "id", "idContains", "srcName", "text", "contentDescription", "tag")
    val applyKeys = setOf("background", "foreground", "alpha", "textColor", "hintColor", "tint", "radius", "elevation", "font")

    fun read(json: JsonObject?, file: String, issues: IssueCollector): List<RuleInput> {
        if (json == null) return emptyList()
        val list = json["rules"]?.asArray
        if (list == null) {
            issues.error("$file:rules", "rules 必须为数组")
            return emptyList()
        }
        return list.mapIndexedNotNull { i, item ->
            val path = "$file:rules[$i]"
            item.asObject?.let { RuleInput(it, path) } ?: run {
                issues.error(path, "规则必须为对象")
                null
            }
        }
    }

    fun validateStructure(rule: RuleInput, issues: IssueCollector) {
        val (json, path) = rule
        if (json["app"]?.asString?.let(HostTarget::fromKey) == null) {
            issues.error("$path.app", "规则 app 必须为 qq 或 wechat")
        }
        if (json["surface"]?.asString.isNullOrBlank()) issues.error("$path.surface", "规则缺少页面名称")
        parseMatch(json["match"]?.asObject, "$path.match", issues)
        val apply = json["apply"]?.asObject
        if (apply == null) issues.error("$path.apply", "规则 apply 必须为对象")
        else checkApplyKeys(apply, "$path.apply", issues)
    }

    private fun checkApplyKeys(apply: JsonObject, path: String, issues: IssueCollector) {
        for ((key, value) in apply) {
            when {
                key == JsonMerge.DARK && value is JsonObject -> checkApplyKeys(value, "$path.dark", issues)
                key == JsonMerge.REPLACE && value.asBoolean == true -> Unit
                key !in applyKeys -> issues.error("$path.$key", "规则不允许修改 $key")
            }
        }
    }

    fun resolve(
        rules: List<RuleInput>,
        app: HostTarget,
        dark: Boolean,
        tokens: JsonObject,
        issues: IssueCollector,
        strictLimits: Boolean = false,
    ): List<ThemeRule> {
        val count = mutableMapOf<String, Int>()
        return rules.mapNotNull { (json, path) ->
            if (json["app"]?.asString != app.key) return@mapNotNull null
            val surface = json["surface"]?.asString?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val seen = count.getOrDefault(surface, 0) + 1
            count[surface] = seen
            if (seen > MAX_PER_PAGE) {
                if (seen == MAX_PER_PAGE + 1) {
                    val message = "每个应用的每个页面最多允许 $MAX_PER_PAGE 条规则"
                    if (strictLimits) issues.error(path, message) else issues.warn(path, message)
                }
                return@mapNotNull null
            }
            val matchJson = json["match"]?.asObject ?: return@mapNotNull null
            val match = parseMatch(matchJson, "$path.match", issues) ?: return@mapNotNull null
            val raw = json["apply"]?.asObject ?: return@mapNotNull null
            val allowed = JsonMerge.applyDark(raw, dark).filterKeys { it in applyKeys }
            val expanded = ReferenceExpander.expandElement(JsonObject(allowed), tokens, issues, path, "apply")?.asObject
                ?: return@mapNotNull null
            val apply = filterApply(expanded, "$path.apply", issues, strictLimits)
            ThemeRule(app, surface, match, apply, matchJson)
        }
    }

    fun bundleRule(input: RuleInput, issues: IssueCollector): ThemeRule? {
        val (json, path) = input
        validateStructure(input, issues)
        val app = json["app"]?.asString?.let(HostTarget::fromKey) ?: return null
        val surface = json["surface"]?.asString ?: return null
        val matchJson = json["match"]?.asObject ?: return null
        val match = parseMatch(matchJson, "$path.match", issues) ?: return null
        val apply = json["apply"]?.asObject ?: return null
        return ThemeRule(app, surface, match, filterApply(apply, "$path.apply", issues, false), matchJson)
    }

    private fun filterApply(apply: JsonObject, path: String, issues: IssueCollector, strictLimits: Boolean): JsonObject {
        val n = ModelNode(apply, path, issues, strictLimits)
        return JsonObject(apply.filter { (key, _) ->
            val value = n[key]
            val parsed = when (key) {
                "background", "foreground" -> value.background()
                "alpha" -> value.bounded(0.2f..1f)
                "textColor", "hintColor", "tint" -> value.colors()
                "radius", "elevation" -> value.float()
                "font" -> value.asset()
                else -> null
            }
            parsed != null
        })
    }

    private fun parseMatch(json: JsonObject?, path: String, issues: IssueCollector): RuleMatch? {
        if (json == null) {
            issues.error(path, "规则 match 必须为对象")
            return null
        }
        var valid = true
        for ((key, value) in json) {
            if (key == "depth") continue
            if (key !in stringMatches || (value !is JsonNull && value.asString == null)) {
                issues.error("$path.$key", "未知的选择器或选择器值不是字符串")
                valid = false
            }
        }
        val depthInput = json["depth"]
        val depth = depthInput?.asArray?.takeIf { it.size == 2 }?.let {
            val min = it[0].asLong
            val max = it[1].asLong
            if (min != null && max != null && min in 0..max && max <= Int.MAX_VALUE) min.toInt()..max.toInt() else null
        }
        if (depthInput != null && depthInput !is JsonNull && depth == null) {
            issues.error("$path.depth", "depth 应为从小到大排列的两个非负整数")
            valid = false
        }
        if (!valid) return null
        return RuleMatch(
            className = json["class"]?.asString,
            id = json["id"]?.asString,
            idContains = json["idContains"]?.asString,
            srcName = json["srcName"]?.asString,
            text = json["text"]?.asString,
            contentDescription = json["contentDescription"]?.asString,
            tag = json["tag"]?.asString,
            depth = depth,
        )
    }
}
