package io.github.kazewwk.kmeext.theme

/**
 * 主题包内路径规则（第 1 节）：只允许 `[A-Za-z0-9._/-]`，不得以 `/` 开头，不得含 `..`、反斜杠或空段。
 */
object PathRules {
    const val MAX_PATH_LENGTH: Int = 512

    private fun allowed(c: Char): Boolean =
        c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '.' || c == '_' || c == '/' || c == '-'

    /** 返回违规原因（中文），合法时返回 null。 */
    fun check(path: String): String? {
        if (path.isEmpty()) return "路径为空"
        if (path.length > MAX_PATH_LENGTH) return "路径过长（超过 $MAX_PATH_LENGTH 字符）"
        if (path.contains('\\')) return "路径不得包含反斜杠"
        if (path.startsWith("/")) return "路径不得以 / 开头"
        val bad = path.firstOrNull { !allowed(it) }
        if (bad != null) return "路径包含非法字符 '${printable(bad)}'（只允许 A-Z a-z 0-9 . _ / -）"
        val segments = path.split('/')
        if (segments.any { it == ".." }) return "路径不得包含 .."
        if (path.contains("..")) return "路径不得包含 .."
        if (segments.any { it.isEmpty() }) return "路径不得包含空段"
        if (segments.any { it == "." }) return "路径不得包含 . 段"
        return null
    }

    fun isValid(path: String): Boolean = check(path) == null

    /** 不合法时抛 [ThemeFormatException]。 */
    fun require(path: String) {
        check(path)?.let { throw ThemeFormatException(it, path) }
    }

    private fun printable(c: Char): String = if (c.code < 0x20 || c.code == 0x7F) "\\u%04x".format(c.code) else c.toString()
}
