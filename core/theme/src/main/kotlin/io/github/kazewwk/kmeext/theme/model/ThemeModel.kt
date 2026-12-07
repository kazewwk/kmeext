package io.github.kazewwk.kmeext.theme.model

import io.github.kazewwk.kmeext.theme.IssueCollector
import io.github.kazewwk.kmeext.theme.PAGE_BACKGROUND_ORIGIN
import io.github.kazewwk.kmeext.theme.asLong
import io.github.kazewwk.kmeext.theme.asObject
import io.github.kazewwk.kmeext.theme.JsonMerge
import io.github.kazewwk.kmeext.theme.ThemeIssue
import kotlinx.serialization.json.JsonObject

/**
 * theme.json 的类型化模型（已应用 app 与深色模式、已展开引用）。
 * 解析容错：无效字段被忽略并记入 [warnings]（带 JSON 路径），不抛异常。
 */
data class ThemeModel(
    val tokens: Tokens = Tokens(),
    /** 页面键 → 原样的页面样式（未与 global 合并）。 */
    val surfaces: Map<String, SurfaceStyle> = emptyMap(),
    val components: Components = Components(),
    val effects: Effects = Effects(),
    val icons: Map<String, IconSpec> = emptyMap(),
    val layout: Map<String, LayoutSpec> = emptyMap(),
    val decorations: Map<String, List<Decoration>> = emptyMap(),
    /** 混搭方案中的单会话背景（键如 `qq:12345`）。 */
    val perConversation: Map<String, SurfaceStyle> = emptyMap(),
    val warnings: List<ThemeIssue> = emptyList(),
    /** 生成模型用的原始 JSON，用于按需计算 global 合并。 */
    internal val source: JsonObject = JsonObject(emptyMap()),
) {
    val global: SurfaceStyle? get() = surfaces[SurfaceStyle.GLOBAL]

    /** 页面的生效样式：页面字段合并在 `global` 之上；未识别或未写的页面直接使用 `global`。 */
    fun surface(name: String): SurfaceStyle {
        val s = source["surfaces"] as? JsonObject ?: return SurfaceStyle()
        val global = s[SurfaceStyle.GLOBAL] as? JsonObject ?: JsonObject(emptyMap())
        val page = if (name in SurfaceStyle.KNOWN_PAGES) s[name] as? JsonObject else null
        val merged = if (page == null || name == SurfaceStyle.GLOBAL) global else JsonMerge.merge(global, page)
        return ModelParser(IssueCollector(), "theme.json").surface(merged, "surfaces.$name")
    }

    /** Decorations that survive a newer layer's explicit background on this page. */
    fun decorationsFor(page: String): List<Decoration> {
        val global = decorations[SurfaceStyle.GLOBAL].orEmpty()
        if (page == SurfaceStyle.GLOBAL) return global
        val candidates = global + decorations[page].orEmpty()
        val background = surfaces[page]?.background?.forState(VisualState.NORMAL)
        if (background == null || background == Background.None) return candidates
        val surface = source["surfaces"]?.asObject?.get(page)?.asObject
        val origin = (surface?.get("background")?.asObject ?: surface)?.get(PAGE_BACKGROUND_ORIGIN)?.asLong ?: 0
        return candidates.filterNot { it.yieldTo == DecorationYield.PAGE_BACKGROUND && origin > it.origin }
    }

    /** 颜色 token（含标准键）。 */
    fun color(key: String, state: VisualState = VisualState.NORMAL): ThemeColor? = tokens.colors[key]?.get(state)

    companion object {
        /** 解析模型；问题同时写入 [issues]。 */
        fun parse(json: JsonObject, issues: IssueCollector = IssueCollector(), file: String = "theme.json"): ThemeModel {
            val local = IssueCollector()
            val model = ModelParser(local, file).model(json)
            issues.addAll(local.issues)
            return model.copy(warnings = local.issues, source = json)
        }
    }
}
