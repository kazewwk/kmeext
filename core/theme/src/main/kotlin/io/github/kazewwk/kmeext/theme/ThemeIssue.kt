package io.github.kazewwk.kmeext.theme

enum class Severity { ERROR, WARNING }

/** 一条校验或解析问题。[location] 形如 `theme.json:components.bubble.self.padding`。 */
data class ThemeIssue(
    val severity: Severity,
    val location: String,
    val message: String,
) {
    val isError: Boolean get() = severity == Severity.ERROR

    override fun toString(): String {
        val tag = if (isError) "错误" else "警告"
        return "[$tag] $location：$message"
    }
}

/** 收集问题的累加器，按 (级别, 位置, 说明) 去重。 */
class IssueCollector {
    private val seen = LinkedHashSet<ThemeIssue>()

    val issues: List<ThemeIssue> get() = seen.toList()
    val errors: List<ThemeIssue> get() = seen.filter { it.isError }
    val warnings: List<ThemeIssue> get() = seen.filter { !it.isError }
    val hasErrors: Boolean get() = seen.any { it.isError }

    fun error(location: String, message: String) {
        seen += ThemeIssue(Severity.ERROR, location, message)
    }

    fun warn(location: String, message: String) {
        seen += ThemeIssue(Severity.WARNING, location, message)
    }

    fun add(issue: ThemeIssue) {
        seen += issue
    }

    fun addAll(issues: Iterable<ThemeIssue>) {
        issues.forEach { seen += it }
    }
}

/** JSON 路径拼接工具：对象键用 `.`，数组下标用 `[i]`。 */
internal fun childPath(parent: String, key: String): String = if (parent.isEmpty()) key else "$parent.$key"

internal fun indexPath(parent: String, index: Int): String = "$parent[$index]"
