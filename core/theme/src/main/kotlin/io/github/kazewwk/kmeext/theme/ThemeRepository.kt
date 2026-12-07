package io.github.kazewwk.kmeext.theme

/** 已安装主题的查询接口。 */
interface ThemeRepository {
    /** 所有已安装主题。 */
    fun all(): List<LoadedTheme>

    /** 指定 id 的全部已安装版本，按版本从高到低。 */
    fun versions(id: String): List<LoadedTheme> =
        all().filter { it.id == id }.sortedByDescending { it.version }

    /** 满足版本范围的最高版本；没有时返回 null。 */
    fun find(id: String, range: VersionRange = VersionRange.ANY): LoadedTheme? =
        versions(id).firstOrNull { range.matches(it.version) }

    fun find(ref: ThemeRef): LoadedTheme? = versions(ref.id).firstOrNull { it.version.toString() == ref.version.toString() }
}

/** 内存实现。同 id 同版本重复添加时后者替换前者。 */
class InMemoryThemeRepository(themes: Iterable<LoadedTheme> = emptyList()) : ThemeRepository {
    private val themes = LinkedHashMap<String, LoadedTheme>()

    init {
        themes.forEach { add(it) }
    }

    private fun key(id: String, version: SemVer) = "$id@$version"

    fun add(theme: LoadedTheme): InMemoryThemeRepository {
        themes[key(theme.id, theme.version)] = theme
        return this
    }

    fun remove(id: String, version: SemVer): LoadedTheme? = themes.remove(key(id, version))

    override fun all(): List<LoadedTheme> = themes.values.toList()
}
