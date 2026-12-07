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

data class KmeerRotationStatus(
    val candidates: Map<Scope, Set<String>> = emptyMap(),
    val currentThemeName: String? = null,
    val nextAtMillis: Long? = null,
)

fun rotationCandidates(
    themes: List<ThemeSummary>,
    scheme: Scheme,
    scope: Scope,
    hosts: Set<HostApp>,
    resolves: (String) -> Boolean,
): List<ThemeSummary> {
    val index = themes.associateBy(ThemeSummary::id)
    val module = index[scheme.baseId]?.moduleIn(index) ?: KmeerModule.forBase(scheme.baseId)
    return themes.filter { theme ->
        theme.kind == ThemeKind.SUB && theme.targets.containsAll(hosts) &&
            (scope == Scope.ALL || module != null && theme.moduleIn(index) == module) &&
            resolves(theme.id)
    }
}
