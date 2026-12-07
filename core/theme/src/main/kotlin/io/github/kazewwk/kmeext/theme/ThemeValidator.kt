package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.source.ThemeSource
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.nio.file.Path

data class ValidationResult(val manifest: ThemeManifest?, val issues: List<ThemeIssue>) {
    val errors: List<ThemeIssue> get() = issues.filter(ThemeIssue::isError)
    val warnings: List<ThemeIssue> get() = issues.filterNot(ThemeIssue::isError)
    val isValid: Boolean get() = errors.isEmpty()
}

/** Third-party imports reject reserved IDs by default. Managers may explicitly trust built-ins. */
class ThemeValidator(
    private val repository: ThemeRepository = InMemoryThemeRepository(),
    private val reservedIds: ReservedIdPolicy = ReservedIdPolicy.REJECT,
    private val engineVersion: Int = ThemeManifest.ENGINE_VERSION,
) {
    fun validate(path: Path): ValidationResult = try {
        ThemeSource.open(path).use(::validate)
    } catch (e: ThemeFormatException) {
        ValidationResult(null, listOf(ThemeIssue(Severity.ERROR, e.entry ?: path.toString(), e.reason)))
    } catch (e: IOException) {
        ValidationResult(null, listOf(ThemeIssue(Severity.ERROR, path.toString(), "无法读取主题：${e.message}")))
    }

    fun validate(source: ThemeSource): ValidationResult {
        val issues = IssueCollector()
        validateFiles(source, issues)
        val manifest = readJson(source, LoadedTheme.MANIFEST, issues)?.let {
            ThemeManifest.parse(it, issues)
        }
        val theme = readJson(source, LoadedTheme.THEME, issues)
        val rules = if (source.exists(LoadedTheme.RULES)) readJson(source, LoadedTheme.RULES, issues) else null
        if (manifest != null) checkManifest(manifest, source, issues)
        if (theme != null) checkThemeKeys(theme, "theme.json:", issues, allowApps = true)
        if (manifest == null || theme == null) checkRules(rules, "rules.json", issues)
        if (manifest != null && theme != null) {
            val loaded = LoadedTheme(manifest, theme, rules, source)
            val resolver = ThemeResolver(repository)
            try {
                issues.addAll(validate(resolver.resolve(loaded)))
            } catch (e: ThemeFormatException) {
                issues.error(e.entry ?: "theme.json", e.reason)
                checkRules(rules, "rules.json", issues)
            }
        }
        return ValidationResult(manifest, issues.issues)
    }

    fun validate(resolved: ResolvedTheme): List<ThemeIssue> {
        val issues = IssueCollector()
        issues.addAll(resolved.issues)
        for (target in resolved.targets) {
            for (dark in listOf(false, true)) {
                issues.addAll(resolved.buildView(target, dark, strictLimits = true).issues)
            }
        }
        return issues.issues
    }

    private fun validateFiles(source: ThemeSource, issues: IssueCollector) {
        val paths = source.list()
        val limits = ZipLimits.THEME
        if (paths.size > limits.maxEntries) issues.error(source.description, "条目数超过 ${limits.maxEntries}")
        var total = 0L
        for (path in paths) {
            val pathProblem = PathRules.check(path)
            if (pathProblem != null) {
                issues.error(path, pathProblem)
                continue
            }
            val size = source.size(path) ?: continue
            total += size
            if (size > limits.maxEntryBytes) issues.error(path, "条目超过 64 MiB")
            if (path.endsWith(".json", ignoreCase = true)) {
                if (size > ThemeJson.MAX_JSON_BYTES) issues.error(path, "JSON 文件超过 1 MiB")
                else if (path !in CORE_JSON) {
                    try {
                        ThemeJson.parse(source.read(path), path)
                    } catch (e: ThemeFormatException) {
                        issues.error(e.entry ?: path, e.reason)
                    }
                }
            }
        }
        if (total > limits.maxTotalBytes) issues.error(source.description, "主题总大小超过 256 MiB")
    }

    private fun readJson(source: ThemeSource, path: String, issues: IssueCollector): JsonObject? = try {
        if (!source.exists(path)) {
            issues.error(path, "缺少 $path")
            null
        } else ThemeJson.parseObject(source.read(path), path)
    } catch (e: ThemeFormatException) {
        issues.error(e.entry ?: path, e.reason)
        null
    }

    private fun checkManifest(manifest: ThemeManifest, source: ThemeSource, issues: IssueCollector) {
        if (manifest.isReservedId) {
            val message = "保留前缀 kmeext. 仅可用于内置主题"
            when (reservedIds) {
                ReservedIdPolicy.REJECT -> issues.error("manifest.json:id", message)
                ReservedIdPolicy.WARN -> issues.warn("manifest.json:id", message)
                ReservedIdPolicy.ALLOW -> Unit
            }
        }
        if (manifest.minEngine > engineVersion) {
            issues.error("manifest.json:minEngine", "需要引擎版本 ${manifest.minEngine}，请升级 Kmeext")
        }
        manifest.cover?.let { if (!source.exists(it)) issues.error("manifest.json:cover", "缺少封面素材 $it") }
    }

    private fun checkThemeKeys(json: JsonObject, location: String, issues: IssueCollector, allowApps: Boolean) {
        for ((key, value) in json) {
            val path = if (location.endsWith(':')) "$location$key" else "$location.$key"
            when {
                key == JsonMerge.REPLACE -> if (value.asBoolean != true) issues.warn(path, "对象替换标记应为 true")
                key == JsonMerge.DARK && value is JsonObject -> checkThemeKeys(value, path, issues, allowApps)
                key == JsonMerge.APPS && allowApps -> {
                    val apps = value.asObject
                    if (apps == null) issues.warn(path, "apps 应为对象")
                    else for ((app, content) in apps) {
                        when {
                            HostTarget.fromKey(app) == null -> issues.warn("$path.$app", "未知应用 $app")
                            content is JsonObject -> checkThemeKeys(content, "$path.$app", issues, allowApps = false)
                            else -> issues.warn("$path.$app", "应用样式应为对象")
                        }
                    }
                }
                key == "darkMode" -> if (DarkMode.fromKey(value.asString) == null) issues.error(path, "未知的深色模式")
                key !in SECTIONS -> issues.warn(path, "未知顶层键 $key")
            }
        }
    }

    private fun checkRules(json: JsonObject?, file: String, issues: IssueCollector) {
        ThemeRules.read(json, file, issues).forEach { ThemeRules.validateStructure(it, issues) }
    }

    companion object {
        private val CORE_JSON = setOf(LoadedTheme.MANIFEST, LoadedTheme.THEME, LoadedTheme.RULES)
        internal val SECTIONS = setOf("tokens", "surfaces", "components", "icons", "layout", "decorations", "effects")
    }
}
