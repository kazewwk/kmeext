package io.github.kazewwk.kmeext.theme

/**
 * 主题包格式错误。[reason] 为中文原因，[entry] 为出错的条目名（ZIP 条目、文件路径或 JSON 位置）。
 */
open class ThemeFormatException(
    val reason: String,
    val entry: String? = null,
    cause: Throwable? = null,
) : RuntimeException(if (entry != null) "$reason（条目：$entry）" else reason, cause)

/** 继承链解析失败（成环、缺父主题、版本不满足、层数超限）。 */
class ThemeResolveException(reason: String, entry: String? = null) : ThemeFormatException(reason, entry)
