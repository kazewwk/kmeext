package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.source.ThemeSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.nio.file.Path

/** 已读入的单个主题包：manifest、theme.json、rules.json 与素材来源。 */
class LoadedTheme(
    val manifest: ThemeManifest,
    val theme: JsonObject,
    /** rules.json 的原始对象；没有时为 null。 */
    val rulesJson: JsonObject?,
    val source: ThemeSource,
) {
    val id: String get() = manifest.id
    val version: SemVer get() = manifest.version
    val ref: ThemeRef get() = manifest.ref

    /** rules.json 中 `rules` 数组里的对象（非对象元素被忽略）。 */
    val rules: List<JsonObject>
        get() = (rulesJson?.get("rules") as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

    override fun toString(): String = "LoadedTheme(${manifest.ref})"

    companion object {
        const val MANIFEST = "manifest.json"
        const val THEME = "theme.json"
        const val RULES = "rules.json"

        /**
         * 从来源读入主题。manifest.json / theme.json 必需；JSON 允许注释与尾逗号、≤ 1 MiB。
         * 任何结构错误抛 [ThemeFormatException]。保留前缀 `kmeext.` 的检查由 [ReservedIdPolicy] 决定。
         */
        fun load(source: ThemeSource, reservedIdPolicy: ReservedIdPolicy = ReservedIdPolicy.ALLOW): LoadedTheme {
            if (!source.exists(MANIFEST)) throw ThemeFormatException("缺少 manifest.json", source.description)
            if (!source.exists(THEME)) throw ThemeFormatException("缺少 theme.json", source.description)
            val manifest = ThemeManifest.parse(ThemeJson.parse(source.read(MANIFEST), MANIFEST), MANIFEST)
            if (manifest.isReservedId && reservedIdPolicy == ReservedIdPolicy.REJECT) {
                throw ThemeFormatException("id \"${manifest.id}\" 使用了保留前缀 kmeext.（仅内置主题可用）", MANIFEST)
            }
            val theme = ThemeJson.parseObject(source.read(THEME), THEME)
            val rules = if (source.exists(RULES)) ThemeJson.parseObject(source.read(RULES), RULES) else null
            return LoadedTheme(manifest, theme, rules, source)
        }

        fun load(path: Path, reservedIdPolicy: ReservedIdPolicy = ReservedIdPolicy.ALLOW): LoadedTheme {
            val source = ThemeSource.open(path)
            try {
                return load(source, reservedIdPolicy)
            } catch (e: Throwable) {
                source.close()
                throw e
            }
        }
    }
}

/** 对 `kmeext.` 保留前缀的处理方式。 */
enum class ReservedIdPolicy {
    /** 允许（内置主题）。 */
    ALLOW,

    /** 允许但给出警告。 */
    WARN,

    /** 拒绝（第三方主题导入）。 */
    REJECT,
}
