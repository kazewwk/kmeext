package io.github.kazewwk.kmeext.theme.model

import kotlin.math.roundToInt

/**
 * 颜色（ARGB 打包为 Int，与 Android `@ColorInt` 相同）。
 * 支持 `#RGB`、`#ARGB`、`#RRGGBB`、`#AARRGGBB`、`rgba(r,g,b,a)`（r/g/b 0–255，a 0–1）。
 */
@JvmInline
value class ThemeColor(val argb: Int) {
    val alpha: Int get() = (argb ushr 24) and 0xFF
    val red: Int get() = (argb shr 16) and 0xFF
    val green: Int get() = (argb shr 8) and 0xFF
    val blue: Int get() = argb and 0xFF

    /** `#AARRGGBB` 形式。 */
    fun toHex(): String = "#%08X".format(argb)

    override fun toString(): String = toHex()

    companion object {
        val TRANSPARENT = ThemeColor(0)
        val BLACK = ThemeColor(0xFF000000.toInt())
        val WHITE = ThemeColor(0xFFFFFFFF.toInt())

        private val RGBA = Regex(
            "^rgba\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*((?:\\d+(?:\\.\\d*)?|\\.\\d+))\\s*\\)$",
            RegexOption.IGNORE_CASE,
        )

        fun argb(a: Int, r: Int, g: Int, b: Int): ThemeColor =
            ThemeColor(((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF))

        /** 解析颜色字符串；不合法返回 null。 */
        fun parseOrNull(text: String): ThemeColor? {
            val s = text.trim()
            if (s.startsWith("#")) {
                val hex = s.substring(1)
                if (hex.isEmpty() || !hex.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
                fun nib(i: Int) = Character.digit(hex[i], 16)
                fun dup(i: Int) = nib(i) * 17
                return when (hex.length) {
                    3 -> argb(0xFF, dup(0), dup(1), dup(2))
                    4 -> argb(dup(0), dup(1), dup(2), dup(3))
                    6 -> ThemeColor((0xFF000000L or hex.toLong(16)).toInt())
                    8 -> ThemeColor(hex.toLong(16).toInt())
                    else -> null
                }
            }
            val m = RGBA.matchEntire(s) ?: return null
            val r = m.groupValues[1].toInt()
            val g = m.groupValues[2].toInt()
            val b = m.groupValues[3].toInt()
            val a = m.groupValues[4].toDoubleOrNull() ?: return null
            if (r > 255 || g > 255 || b > 255 || a < 0.0 || a > 1.0) return null
            return argb((a * 255.0).roundToInt(), r, g, b)
        }

        fun parse(text: String): ThemeColor =
            parseOrNull(text) ?: throw IllegalArgumentException("无效的颜色值：\"$text\"")

        fun isColor(text: String): Boolean = parseOrNull(text) != null
    }
}
