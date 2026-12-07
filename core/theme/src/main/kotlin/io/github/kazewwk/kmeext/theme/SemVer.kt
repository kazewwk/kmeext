package io.github.kazewwk.kmeext.theme

import java.math.BigInteger

/** SemVer 2.0.0 precedence. Build metadata is retained for display. */
class SemVer private constructor(
    val major: BigInteger,
    val minor: BigInteger,
    val patch: BigInteger,
    val preRelease: List<String>,
    val build: List<String>,
) : Comparable<SemVer> {
    val isPreRelease: Boolean get() = preRelease.isNotEmpty()

    override fun compareTo(other: SemVer): Int {
        major.compareTo(other.major).let { if (it != 0) return it }
        minor.compareTo(other.minor).let { if (it != 0) return it }
        patch.compareTo(other.patch).let { if (it != 0) return it }
        if (preRelease.isEmpty() || other.preRelease.isEmpty()) {
            return preRelease.isEmpty().compareTo(other.preRelease.isEmpty())
        }
        for ((a, b) in preRelease.zip(other.preRelease)) {
            compareIdentifier(a, b).let { if (it != 0) return it }
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }

    override fun equals(other: Any?): Boolean = other is SemVer && compareTo(other) == 0
    override fun hashCode(): Int = listOf(major, minor, patch, preRelease).hashCode()

    override fun toString(): String = buildString {
        append(major).append('.').append(minor).append('.').append(patch)
        if (preRelease.isNotEmpty()) append('-').append(preRelease.joinToString("."))
        if (build.isNotEmpty()) append('+').append(build.joinToString("."))
    }

    companion object {
        fun parse(text: String): SemVer =
            parseOrNull(text) ?: throw ThemeFormatException("不是有效的语义化版本：\"$text\"")

        fun parseOrNull(text: String): SemVer? {
            val version = text.substringBefore('+')
            val build = identifiers(text.substringAfter('+', ""), numericLeadingZeroAllowed = true)
            if (build == null || ('+' in text && build.isEmpty())) return null
            val core = version.substringBefore('-').split('.')
            if (core.size != 3 || core.any { !versionNumber(it) }) return null
            val pre = identifiers(version.substringAfter('-', ""), numericLeadingZeroAllowed = false)
            if (pre == null || ('-' in version && pre.isEmpty())) return null
            return SemVer(core[0].toBigInteger(), core[1].toBigInteger(), core[2].toBigInteger(), pre, build)
        }

        private fun digits(s: String) = s.isNotEmpty() && s.all { it in '0'..'9' }

        private fun versionNumber(s: String) = digits(s) && (s.length == 1 || s[0] != '0')

        private fun identifiers(s: String, numericLeadingZeroAllowed: Boolean): List<String>? {
            if (s.isEmpty()) return emptyList()
            return s.split('.').takeIf { parts ->
                parts.all { part ->
                    part.isNotEmpty() && part.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' || it == '-' } &&
                        (numericLeadingZeroAllowed || !digits(part) || versionNumber(part))
                }
            }
        }

        private fun compareIdentifier(a: String, b: String): Int {
            val aNumeric = digits(a)
            val bNumeric = digits(b)
            return when {
                aNumeric && bNumeric -> a.length.compareTo(b.length).takeIf { it != 0 } ?: a.compareTo(b)
                aNumeric -> -1
                bNumeric -> 1
                else -> a.compareTo(b)
            }
        }
    }
}

/** One comparison against a full or partial SemVer. `*` accepts every version. */
class VersionRange private constructor(val text: String, private val test: (SemVer) -> Boolean) {
    fun matches(version: SemVer): Boolean = test(version)
    fun matches(version: String): Boolean = SemVer.parseOrNull(version)?.let(test) ?: false
    override fun toString(): String = text
    override fun equals(other: Any?): Boolean = other is VersionRange && text == other.text
    override fun hashCode(): Int = text.hashCode()

    companion object {
        val ANY = VersionRange("*") { true }
        private val operator = Regex("^(>=|<=|=|>|<|\\^|~)?\\s*(\\S+)$")

        fun parse(text: String): VersionRange =
            parseOrNull(text) ?: throw ThemeFormatException("不是有效的版本范围：\"$text\"")

        fun parseOrNull(text: String): VersionRange? {
            val trimmed = text.trim()
            if (trimmed == "*") return ANY
            val m = operator.matchEntire(trimmed) ?: return null
            val (op, raw) = m.destructured
            val core = raw.substringBefore('-').substringBefore('+').split('.')
            val parts = core.size
            val floor = SemVer.parseOrNull(when {
                parts == 3 -> raw
                '-' in raw || '+' in raw -> return null
                parts == 2 -> "$raw.0"
                parts == 1 -> "$raw.0.0"
                else -> return null
            }) ?: return null
            return VersionRange(trimmed) { candidate ->
                val major = candidate.major.compareTo(floor.major)
                val minor = candidate.minor.compareTo(floor.minor)
                val comparison = candidate.compareTo(floor)
                val prefix = when {
                    parts == 1 -> major
                    parts == 2 -> if (major != 0) major else minor
                    else -> comparison
                }
                when (op) {
                    "", "=" -> prefix == 0
                    ">=" -> comparison >= 0
                    ">" -> prefix > 0
                    "<=" -> prefix <= 0
                    "<" -> comparison < 0
                    "~" -> comparison >= 0 && major == 0 && (parts == 1 || minor == 0)
                    "^" -> comparison >= 0 && major == 0 && when {
                        floor.major.signum() != 0 || parts == 1 -> true
                        floor.minor.signum() != 0 || parts == 2 -> minor == 0
                        else -> minor == 0 && candidate.patch == floor.patch
                    }
                    else -> false
                }
            }
        }
    }
}
