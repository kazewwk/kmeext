package io.github.kazewwk.kmeext.manager.api

import io.github.kazewwk.kmeext.theme.KmeerLab.Rotation.Scope
import io.github.kazewwk.kmeext.theme.ThemeResolver

enum class KmeerModule(val alias: String, val host: String, val label: String) {
    USAGI("rabbit", "usagi", "兔子"),
    HANA("flower", "hana", "花翼"),
    AMAI("sweet", "amai", "甜物语"),
    OCHA("tea", "ocha", "涩味清茶"),
    SCARLET("flan", "scarlet", "芙兰"),
    BREEZE("ccon", "breeze", "青空"),
    RRINE("ling", "rrine", "璃音");

    val baseId: String get() = "kmeer.compat.$host"

    companion object {
        fun forBase(id: String) = entries.firstOrNull { it.baseId == id }
    }
}

fun ThemeSummary.moduleIn(themes: Map<String, ThemeSummary>): KmeerModule? =
    generateSequence(this) { it.parentId?.let(themes::get) }
        .take(ThemeResolver.MAX_CHAIN)
        .firstNotNullOfOrNull { KmeerModule.forBase(it.id) }

fun Scheme.usesTheme(id: String) = baseId == id || layers.any { it.themeId == id }

fun rotationCandidates(
    themes: List<ThemeSummary>,
    scheme: Scheme,
    scope: Scope,
): List<ThemeSummary> {
    val index = themes.associateBy(ThemeSummary::id)
    return when (scope) {
        Scope.MODULE -> {
            val module = KmeerModule.forBase(scheme.baseId) ?: return emptyList()
            themes.filter { it.targets.isNotEmpty() && it.moduleIn(index) == module }
        }
        Scope.ALL ->
            themes.filter { theme ->
                theme.targets.isNotEmpty() && generateSequence(theme) { it.parentId?.let(index::get) }
                    .take(ThemeResolver.MAX_CHAIN).any { it.kind == ThemeKind.BASE }
            }
    }
}
