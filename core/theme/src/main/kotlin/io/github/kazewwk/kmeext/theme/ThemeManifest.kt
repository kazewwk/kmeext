package io.github.kazewwk.kmeext.theme

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

enum class ThemeKind(val key: String) {
    BASE("base"),
    SUB("sub");

    companion object {
        fun fromKey(key: String): ThemeKind? = entries.firstOrNull { it.key == key }
    }
}

/**
 * 字符串或多语言对象（`{"zh": "樱花", "en": "Sakura"}`）。
 * 取值按 当前语言 → `en` → 第一个键 回退。
 */
class LocalizedText(val values: Map<String, String>) {
    init {
        require(values.isNotEmpty()) { "LocalizedText 不能为空" }
    }

    val isPlain: Boolean get() = values.size == 1 && values.keys.first() == PLAIN

    /** 按语言标签取值，例如 `zh-CN`、`zh`、`en`。 */
    fun get(languageTag: String? = Locale.getDefault().toLanguageTag()): String {
        if (isPlain) return values.getValue(PLAIN)
        if (!languageTag.isNullOrBlank()) {
            val tag = languageTag.replace('_', '-')
            values.entries.firstOrNull { it.key.equals(tag, ignoreCase = true) }?.let { return it.value }
            val lang = tag.substringBefore('-')
            values.entries.firstOrNull { it.key.equals(lang, ignoreCase = true) }?.let { return it.value }
        }
        values.entries.firstOrNull { it.key.equals("en", ignoreCase = true) }?.let { return it.value }
        return values.values.first()
    }

    fun toJson(): JsonElement =
        if (isPlain) JsonPrimitive(values.getValue(PLAIN)) else JsonObject(values.mapValues { JsonPrimitive(it.value) })

    override fun toString(): String = get("en")

    override fun equals(other: Any?): Boolean = other is LocalizedText && other.values == values

    override fun hashCode(): Int = values.hashCode()

    companion object {
        /** 纯字符串写法使用的内部键。 */
        const val PLAIN: String = ""

        fun of(text: String): LocalizedText = LocalizedText(mapOf(PLAIN to text))
    }
}

data class ThemeAuthor(val name: String, val url: String? = null)

data class ThemeExtends(val id: String, val version: VersionRange)

/** 已发布主题的标识：`id@version`。 */
data class ThemeRef(val id: String, val version: SemVer) {
    override fun toString(): String = "$id@$version"
}

/** manifest.json（第 2 节）。 */
data class ThemeManifest(
    val format: Int,
    val id: String,
    val name: LocalizedText,
    val version: SemVer,
    val versionCode: Long?,
    val kind: ThemeKind,
    val extends: ThemeExtends?,
    val targets: Set<HostTarget>,
    val author: ThemeAuthor? = null,
    val license: String? = null,
    val description: LocalizedText? = null,
    val minEngine: Int = 1,
    val cover: String? = null,
    val tags: List<String> = emptyList(),
) {
    val ref: ThemeRef get() = ThemeRef(id, version)

    val isReservedId: Boolean get() = isReservedId(id)

    fun name(languageTag: String? = Locale.getDefault().toLanguageTag()): String = name.get(languageTag)

    fun description(languageTag: String? = Locale.getDefault().toLanguageTag()): String? = description?.get(languageTag)

    /** 同 id 升级判断：有 versionCode 时按 versionCode，否则按 version。 */
    fun isNewerThan(other: ThemeManifest): Boolean {
        val a = versionCode
        val b = other.versionCode
        return if (a != null && b != null) a > b else version > other.version
    }

    companion object {
        /** 本库支持的最高格式版本。 */
        const val FORMAT: Int = 1

        /** 当前引擎版本，对应 manifest 的 `minEngine`。 */
        const val ENGINE_VERSION: Int = 1

        const val RESERVED_PREFIX: String = "kmeext."
        internal const val LEGACY_PREFIX: String = "velum."

        val ID_PATTERN: Regex = Regex("^[a-z0-9]+([._-][a-z0-9]+)*$")

        val KNOWN_KEYS: Set<String> = setOf(
            "format", "id", "name", "version", "versionCode", "kind", "extends", "targets",
            "author", "license", "description", "minEngine", "cover", "tags",
        )

        fun isValidId(id: String): Boolean = id.length in 3..96 && ID_PATTERN.matches(id)

        fun isReservedId(id: String): Boolean = id.startsWith(RESERVED_PREFIX)

        /** Normalizes legacy IDs when saving an imported manifest. */
        fun canonicalizeIds(bytes: ByteArray): ByteArray {
            val manifest = ThemeJson.parseObject(bytes, LoadedTheme.MANIFEST)
            val canonical = canonicalizeIds(manifest)
            return if (canonical === manifest) bytes else exportJson(canonical, LoadedTheme.MANIFEST)
        }

        internal fun canonicalizeIds(manifest: JsonObject): JsonObject {
            fun canonicalizeId(obj: JsonObject): JsonObject {
                val id = obj["id"]?.asString ?: return obj
                if (!id.startsWith(LEGACY_PREFIX)) return obj
                return JsonObject(obj + ("id" to JsonPrimitive(RESERVED_PREFIX + id.removePrefix(LEGACY_PREFIX))))
            }

            val canonical = canonicalizeId(manifest)
            val parent = manifest["extends"] as? JsonObject ?: return canonical
            val canonicalParent = canonicalizeId(parent)
            return if (canonicalParent === parent) canonical
            else JsonObject(canonical + ("extends" to canonicalParent))
        }

        /** 解析并校验；任何错误都抛 [ThemeFormatException]（列出全部错误）。 */
        fun parse(element: JsonElement, entry: String = "manifest.json"): ThemeManifest {
            val issues = IssueCollector()
            val manifest = parse(element, issues, entry)
            if (manifest == null || issues.hasErrors) {
                val msg = issues.errors.joinToString("；") { "${it.location.substringAfter(':')}：${it.message}" }
                throw ThemeFormatException("manifest.json 无效：$msg", entry)
            }
            return manifest
        }

        fun parse(bytes: ByteArray, entry: String = "manifest.json"): ThemeManifest =
            parse(ThemeJson.parse(bytes, entry), entry)

        /** 宽松解析：问题写入 [issues]，有致命错误时返回 null。 */
        fun parse(element: JsonElement, issues: IssueCollector, entry: String = "manifest.json"): ThemeManifest? {
            if (element !is JsonObject) {
                issues.error("$entry:", "manifest 顶层必须是对象")
                return null
            }
            val obj = canonicalizeIds(element)
            fun loc(key: String) = "$entry:$key"
            var fatal = false
            fun err(key: String, msg: String) {
                issues.error(loc(key), msg)
                fatal = true
            }

            // format
            val formatEl = obj["format"]
            var format = 0
            when {
                formatEl == null -> err("format", "缺少必需字段 format")
                formatEl.asLong == null -> err("format", "format 必须是整数")
                else -> {
                    val f = formatEl.asLong!!
                    when {
                        f > FORMAT -> err("format", "format=$f 高于本程序支持的版本 $FORMAT，请升级 Kmeext")
                        f < 1 -> err("format", "format 必须为 $FORMAT")
                        else -> format = f.toInt()
                    }
                }
            }

            // id
            val id = obj["id"]?.asString
            when {
                obj["id"] == null -> err("id", "缺少必需字段 id")
                id == null -> err("id", "id 必须是字符串")
                id.length !in 3..96 -> err("id", "id 长度须为 3–96 字符（当前 ${id.length}）")
                !ID_PATTERN.matches(id) -> err("id", "id \"$id\" 只能由小写字母、数字组成，并以单个 . _ - 分隔")
            }

            // name
            val name = parseLocalized(obj["name"], "name", required = true, issues = issues, entry = entry)
            if (name == null) fatal = true

            // version
            val versionText = obj["version"]
            var version: SemVer? = null
            when {
                versionText == null -> err("version", "缺少必需字段 version")
                versionText.asString == null -> err("version", "version 必须是字符串")
                else -> {
                    version = SemVer.parseOrNull(versionText.asString!!)
                    if (version == null) err("version", "\"${versionText.asString}\" 不是有效的语义化版本（如 1.2.0）")
                }
            }

            // versionCode
            var versionCode: Long? = null
            obj["versionCode"]?.let { vc ->
                val v = vc.asLong
                if (v == null || v <= 0) err("versionCode", "versionCode 必须是正整数") else versionCode = v
            }

            // kind
            val kindText = obj["kind"]?.asString
            val kind = kindText?.let { ThemeKind.fromKey(it) }
            when {
                obj["kind"] == null -> err("kind", "缺少必需字段 kind")
                kind == null -> err("kind", "kind 只能是 base 或 sub")
            }

            // extends
            var ext: ThemeExtends? = null
            val extEl = obj["extends"]
            if (extEl != null) {
                val eo = extEl as? JsonObject
                if (eo == null) {
                    err("extends", "extends 必须是对象 { \"id\": …, \"version\": … }")
                } else {
                    val pid = eo["id"]?.asString
                    val rangeText = eo["version"]
                    val range = rangeText?.asString?.let(VersionRange::parseOrNull)
                    if (range == null) err("extends.version", "extends 必须提供有效的父主题版本范围")
                    when {
                        pid == null -> err("extends.id", "extends 缺少父主题 id")
                        !isValidId(pid) -> err("extends.id", "父主题 id \"$pid\" 无效")
                        id != null && pid == id -> err("extends.id", "主题不能继承自身")
                        range != null -> ext = ThemeExtends(pid, range)
                    }
                    for (k in eo.keys) if (k != "id" && k != "version") issues.warn(loc("extends.$k"), "未知字段 $k")
                }
            }
            if (kind == ThemeKind.SUB && extEl == null) err("extends", "子主题（kind=sub）必须声明 extends")

            // targets
            val targets = LinkedHashSet<HostTarget>()
            val tEl = obj["targets"]
            when {
                tEl == null -> err("targets", "缺少必需字段 targets")
                tEl !is JsonArray -> err("targets", "targets 必须是数组")
                tEl.isEmpty() -> err("targets", "targets 不能为空")
                else -> tEl.forEachIndexed { i, t ->
                    val s = t.asString
                    val target = s?.let { HostTarget.fromKey(it) }
                    when {
                        target == null -> err("targets[$i]", "未知目标 ${t}，只允许 qq、wechat")
                        !targets.add(target) -> issues.warn(loc("targets[$i]"), "重复的目标 $s")
                    }
                }
            }

            // author
            var author: ThemeAuthor? = null
            obj["author"]?.let { a ->
                when {
                    a.asString != null -> author = ThemeAuthor(a.asString!!)
                    a is JsonObject -> {
                        val n = a["name"]?.asString
                        if (n == null) issues.warn(loc("author.name"), "author.name 缺失或不是字符串，已忽略 author")
                        else {
                            val url = a["url"]?.asString
                            if ("url" in a && url == null) issues.warn(loc("author.url"), "author.url 应为字符串，已忽略")
                            author = ThemeAuthor(n, url)
                        }
                    }
                    else -> issues.warn(loc("author"), "author 应为字符串或对象，已忽略")
                }
            }

            val license = obj["license"]?.let { l ->
                l.asString ?: run { issues.warn(loc("license"), "license 应为字符串，已忽略"); null }
            }
            val description = parseLocalized(obj["description"], "description", required = false, issues = issues, entry = entry)

            var minEngine = 1
            obj["minEngine"]?.let { me ->
                val v = me.asLong
                if (v == null || v <= 0 || v > Int.MAX_VALUE) err("minEngine", "minEngine 必须是正整数") else minEngine = v.toInt()
            }

            val cover = obj["cover"]?.let { c ->
                val s = c.asString
                when {
                    s == null -> { issues.warn(loc("cover"), "cover 应为字符串路径，已忽略"); null }
                    PathRules.check(s) != null -> { issues.error(loc("cover"), "cover 路径无效：${PathRules.check(s)}"); null }
                    else -> s
                }
            }

            val tags = ArrayList<String>()
            obj["tags"]?.let { t ->
                if (t !is JsonArray) issues.warn(loc("tags"), "tags 应为字符串数组，已忽略")
                else t.forEachIndexed { i, e ->
                    val s = e.asString
                    if (s == null) issues.warn(loc("tags[$i]"), "标签应为字符串，已忽略") else tags += s
                }
            }

            for (key in obj.keys - KNOWN_KEYS) issues.warn(loc(key), "未知字段 $key")
            if (fatal || id == null || name == null || version == null || kind == null) return null
            return ThemeManifest(
                format = format,
                id = id,
                name = name,
                version = version,
                versionCode = versionCode,
                kind = kind,
                extends = ext,
                targets = targets,
                author = author,
                license = license,
                description = description,
                minEngine = minEngine,
                cover = cover,
                tags = tags,
            )
        }

        private fun parseLocalized(
            el: JsonElement?,
            key: String,
            required: Boolean,
            issues: IssueCollector,
            entry: String,
        ): LocalizedText? {
            val loc = "$entry:$key"
            if (el == null) {
                if (required) issues.error(loc, "缺少必需字段 $key")
                return null
            }
            el.asString?.let { s ->
                if (s.isBlank() && required) {
                    issues.error(loc, "$key 不能为空")
                    return null
                }
                return LocalizedText.of(s)
            }
            val obj = el as? JsonObject
            if (obj == null || obj.isEmpty()) {
                if (required) issues.error(loc, "$key 必须是字符串或非空的多语言对象")
                else issues.warn(loc, "$key 应为字符串或多语言对象，已忽略")
                return null
            }
            val values = LinkedHashMap<String, String>()
            for ((lang, v) in obj) {
                val s = v.asString
                if (s == null) {
                    issues.warn("$loc.$lang", "多语言值应为字符串，已忽略")
                } else if (lang.isEmpty()) {
                    issues.warn("$loc.$lang", "语言键不能为空，已忽略")
                } else {
                    values[lang] = s
                }
            }
            if (values.isEmpty()) {
                if (required) issues.error(loc, "$key 没有任何有效的语言值")
                return null
            }
            return LocalizedText(values)
        }
    }
}
