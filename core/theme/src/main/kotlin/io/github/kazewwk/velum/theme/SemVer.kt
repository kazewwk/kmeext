package io.github.kazewwk.velum.theme

/**
 * 语义化版本 2.0.0：`MAJOR.MINOR.PATCH[-prerelease][+build]`。比较规则遵循 semver.org（build 不参与比较）。
 */
class SemVer(
    val major: Long,
    val minor: Long,
    val patch: Long,
    val preRelease: List<String> = emptyList(),
    val build: List<String> = emptyList(),
) : Comparable<SemVer> {

    val isPreRelease: Boolean get() = preRelease.isNotEmpty()

    override fun compareTo(other: SemVer): Int {
        major.compareTo(other.major).let { if (it != 0) return it }
        minor.compareTo(other.minor).let { if (it != 0) return it }
        patch.compareTo(other.patch).let { if (it != 0) return it }
        if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1
        for (i in 0 until minOf(preRelease.size, other.preRelease.size)) {
            val c = comparePreId(preRelease[i], other.preRelease[i])
            if (c != 0) return c
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }

    fun sameCore(other: SemVer): Boolean = major == other.major && minor == other.minor && patch == other.patch

    override fun equals(other: Any?): Boolean = other is SemVer && compareTo(other) == 0

    override fun hashCode(): Int = listOf(major, minor, patch, preRelease).hashCode()

    override fun toString(): String = buildString {
        append(major).append('.').append(minor).append('.').append(patch)
        if (preRelease.isNotEmpty()) append('-').append(preRelease.joinToString("."))
        if (build.isNotEmpty()) append('+').append(build.joinToString("."))
    }

    companion object {
        private val PATTERN = Regex(
            "^(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)" +
                "(?:-((?:0|[1-9]\\d*|\\d*[A-Za-z-][0-9A-Za-z-]*)(?:\\.(?:0|[1-9]\\d*|\\d*[A-Za-z-][0-9A-Za-z-]*))*))?" +
                "(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?$",
        )

        fun parseOrNull(text: String): SemVer? {
            val m = PATTERN.matchEntire(text.trim()) ?: return null
            val (ma, mi, pa) = m.destructured
            return try {
                SemVer(
                    ma.toLong(), mi.toLong(), pa.toLong(),
                    m.groupValues[4].takeIf { it.isNotEmpty() }?.split('.') ?: emptyList(),
                    m.groupValues[5].takeIf { it.isNotEmpty() }?.split('.') ?: emptyList(),
                )
            } catch (e: NumberFormatException) {
                null
            }
        }

        fun parse(text: String): SemVer =
            parseOrNull(text) ?: throw ThemeFormatException("不是有效的语义化版本：\"$text\"")

        private fun comparePreId(a: String, b: String): Int {
            val an = a.all { it.isDigit() }
            val bn = b.all { it.isDigit() }
            return when {
                an && bn -> a.toBigInteger().compareTo(b.toBigInteger())
                an -> -1
                bn -> 1
                else -> a.compareTo(b)
            }
        }
    }
}

/**
 * 版本范围。支持：`*`、`=X`、`X`、`>=X`、`>X`、`<=X`、`<X`、`^X`、`~X`，
 * 其中 X 可以是不完整版本（`1`、`1.2`、`1.x`）。空格分隔表示“且”，`||` 表示“或”。
 *
 * 预发布版本只有在某个比较项本身带有同一 `主.次.修订` 的预发布标签时才可能满足（与 npm 相同）。
 */
class VersionRange private constructor(
    val text: String,
    private val sets: List<List<Comparator>>,
) {
    internal enum class Op { EQ, GT, GE, LT, LE }

    internal data class Comparator(val op: Op, val version: SemVer) {
        fun test(v: SemVer): Boolean {
            val c = v.compareTo(version)
            return when (op) {
                Op.EQ -> c == 0
                Op.GT -> c > 0
                Op.GE -> c >= 0
                Op.LT -> c < 0
                Op.LE -> c <= 0
            }
        }
    }

    fun matches(version: SemVer): Boolean = sets.any { set ->
        set.all { it.test(version) } && (
            !version.isPreRelease || set.any { it.version.isPreRelease && it.version.sameCore(version) }
            )
    }

    fun matches(version: String): Boolean = SemVer.parseOrNull(version)?.let { matches(it) } ?: false

    override fun toString(): String = text

    override fun equals(other: Any?): Boolean = other is VersionRange && other.text == text

    override fun hashCode(): Int = text.hashCode()

    companion object {
        val ANY: VersionRange = parse("*")

        private val PARTIAL = Regex(
            "^v?(\\d+|[xX*])(?:\\.(\\d+|[xX*]))?(?:\\.(\\d+|[xX*]))?" +
                "(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+[0-9A-Za-z-.]+)?$",
        )

        fun parseOrNull(text: String): VersionRange? = try {
            parse(text)
        } catch (e: ThemeFormatException) {
            null
        }

        fun parse(text: String): VersionRange {
            val trimmed = text.trim()
            val sets = trimmed.split("||").map { part ->
                val tokens = tokenize(part.trim(), text)
                if (tokens.isEmpty()) {
                    listOf(Comparator(Op.GE, SemVer(0, 0, 0)))
                } else {
                    tokens.flatMap { parseComparator(it, text) }
                }
            }
            return VersionRange(trimmed, sets)
        }

        /** 把 `>= 1.0` 这类带空格的写法合并成一个记号。 */
        private fun tokenize(part: String, full: String): List<String> {
            if (part.isEmpty()) return emptyList()
            val raw = part.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val out = ArrayList<String>()
            var pending: String? = null
            for (t in raw) {
                if (pending != null) {
                    out += pending + t
                    pending = null
                } else if (t in setOf("=", ">", ">=", "<", "<=", "^", "~")) {
                    pending = t
                } else {
                    out += t
                }
            }
            if (pending != null) throw ThemeFormatException("版本范围不完整：\"$full\"")
            return out
        }

        private class Partial(val major: Long?, val minor: Long?, val patch: Long?, val pre: List<String>) {
            fun floor(): SemVer = SemVer(major ?: 0, minor ?: 0, patch ?: 0, if (patch != null) pre else emptyList())
        }

        private fun parsePartial(s: String, full: String): Partial {
            val m = PARTIAL.matchEntire(s) ?: throw ThemeFormatException("不是有效的版本范围：\"$full\"")
            fun num(g: String): Long? = if (g.isEmpty() || g == "x" || g == "X" || g == "*") null else g.toLongOrNull()
                ?: throw ThemeFormatException("版本号过大：\"$full\"")
            val major = num(m.groupValues[1])
            val minor = if (major == null) null else num(m.groupValues[2])
            val patch = if (minor == null) null else num(m.groupValues[3])
            val pre = m.groupValues[4].takeIf { it.isNotEmpty() }?.split('.') ?: emptyList()
            return Partial(major, minor, patch, pre)
        }

        private fun lt(v: SemVer) = Comparator(Op.LT, v)
        private fun ge(v: SemVer) = Comparator(Op.GE, v)

        private fun parseComparator(token: String, full: String): List<Comparator> {
            if (token == "*" || token == "x" || token == "X") return listOf(ge(SemVer(0, 0, 0)))
            val op = listOf(">=", "<=", ">", "<", "=", "^", "~").firstOrNull { token.startsWith(it) } ?: ""
            val p = parsePartial(token.substring(op.length), full)
            val ma = p.major
            val mi = p.minor
            val pa = p.patch
            return when (op) {
                "", "=" -> when {
                    ma == null -> listOf(ge(SemVer(0, 0, 0)))
                    mi == null -> listOf(ge(SemVer(ma, 0, 0)), lt(SemVer(ma + 1, 0, 0, listOf("0"))))
                    pa == null -> listOf(ge(SemVer(ma, mi, 0)), lt(SemVer(ma, mi + 1, 0, listOf("0"))))
                    else -> listOf(Comparator(Op.EQ, p.floor()))
                }
                ">=" -> listOf(ge(p.floor()))
                ">" -> when {
                    ma == null -> listOf(lt(SemVer(0, 0, 0, listOf("0"))))
                    mi == null -> listOf(ge(SemVer(ma + 1, 0, 0)))
                    pa == null -> listOf(ge(SemVer(ma, mi + 1, 0)))
                    else -> listOf(Comparator(Op.GT, p.floor()))
                }
                "<" -> when {
                    ma == null -> listOf(lt(SemVer(0, 0, 0, listOf("0"))))
                    else -> listOf(lt(p.floor()))
                }
                "<=" -> when {
                    ma == null -> listOf(ge(SemVer(0, 0, 0)))
                    mi == null -> listOf(lt(SemVer(ma + 1, 0, 0, listOf("0"))))
                    pa == null -> listOf(lt(SemVer(ma, mi + 1, 0, listOf("0"))))
                    else -> listOf(Comparator(Op.LE, p.floor()))
                }
                "~" -> when {
                    ma == null -> listOf(ge(SemVer(0, 0, 0)))
                    mi == null -> listOf(ge(SemVer(ma, 0, 0)), lt(SemVer(ma + 1, 0, 0, listOf("0"))))
                    else -> listOf(ge(p.floor()), lt(SemVer(ma, mi + 1, 0, listOf("0"))))
                }
                "^" -> when {
                    ma == null -> listOf(ge(SemVer(0, 0, 0)))
                    ma > 0 -> listOf(ge(p.floor()), lt(SemVer(ma + 1, 0, 0, listOf("0"))))
                    mi == null -> listOf(ge(p.floor()), lt(SemVer(1, 0, 0, listOf("0"))))
                    mi > 0 -> listOf(ge(p.floor()), lt(SemVer(0, mi + 1, 0, listOf("0"))))
                    pa == null -> listOf(ge(p.floor()), lt(SemVer(0, 1, 0, listOf("0"))))
                    else -> listOf(ge(p.floor()), lt(SemVer(0, 0, pa + 1, listOf("0"))))
                }
                else -> throw ThemeFormatException("不是有效的版本范围：\"$full\"")
            }
        }
    }
}
