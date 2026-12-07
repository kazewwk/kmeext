package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.source.ThemeSource

/** 素材引用的几种写法。 */
object AssetRefs {
    /** 主题包内的相对路径（第 3.1 节）。 */
    const val ASSETS_PREFIX: String = "assets/"

    /** 管理器私有目录中的用户素材（第 6 节）。 */
    const val USER_PREFIX: String = "user-assets/"

    /** 运行时 bundle 内的去重素材（第 9 节）。 */
    const val BUNDLE_PREFIX: String = "a/"

    private val QUALIFIED = Regex("^([a-z0-9]+(?:[._-][a-z0-9]+)*):(assets/.+)$")

    fun isLocal(value: String): Boolean = value.startsWith(ASSETS_PREFIX)

    fun isUser(value: String): Boolean = value.startsWith(USER_PREFIX)

    fun isBundle(value: String): Boolean = value.startsWith(BUNDLE_PREFIX)

    /** 解析完成后的主题限定引用：`<themeId>:<path>`。 */
    fun qualify(themeId: String, path: String): String = "$themeId:$path"

    /** 拆出 (themeId, path)；不是限定引用时返回 null。 */
    fun parseQualified(value: String): Pair<String, String>? =
        QUALIFIED.matchEntire(value)?.let { it.groupValues[1] to it.groupValues[2] }

    fun isQualified(value: String): Boolean = parseQualified(value) != null

    /** 任一形式的素材引用。 */
    fun isAssetRef(value: String): Boolean =
        isLocal(value) || isUser(value) || isBundle(value) || isQualified(value)

    private val literal = Regex("(?:^|[.:])(?:inputField(?:\\.dark)*\\.hintText|tag(?:\\.dark)*\\.text|special\\[\\d+](?:\\.dark)*\\.keywords)(?=\\.|\\[|$)")

    /** Localized text and message keywords may contain strings that look like paths. */
    internal fun isLiteral(path: String): Boolean = literal.containsMatchIn(path)

    /** 文件扩展名（`.9.png` 视为一个整体），小写，不带点。 */
    fun extension(path: String): String {
        val name = path.substringAfterLast('/').substringAfterLast(':')
        if (name.lowercase().endsWith(".9.png")) return "9.png"
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.length - 1) "" else name.substring(dot + 1).lowercase()
    }
}

/** 解析后素材的实际位置。 */
class AssetLocation(
    val source: ThemeSource,
    val path: String,
    /** 提供该素材的主题 id；用户素材为 null。 */
    val themeId: String?,
) {
    fun read(): ByteArray = source.read(path)

    override fun toString(): String = if (themeId != null) "$themeId:$path" else path
}
