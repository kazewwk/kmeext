package io.github.kazewwk.velum.theme

import io.github.kazewwk.velum.theme.model.ModelParser
import io.github.kazewwk.velum.theme.model.ThemeModel
import io.github.kazewwk.velum.theme.model.SurfaceStyle
import io.github.kazewwk.velum.theme.source.ThemeSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class ThemeView(
    val app: HostTarget,
    val dark: Boolean,
    val json: JsonObject,
    val model: ThemeModel,
    val rules: List<ThemeRule>,
    val issues: List<ThemeIssue>,
) {
    /** The user override is active only when the theme enables per-conversation backgrounds. */
    fun conversation(key: String): SurfaceStyle {
        val chat = model.surface("chat")
        if (chat.perConversation != true || !key.startsWith("${app.key}:")) return chat
        return chat.copy(background = model.perConversation[key]?.background ?: chat.background)
    }
}

class ResolvedTheme internal constructor(
    val sources: List<ThemeRef>,
    val targets: Set<HostTarget>,
    private val styles: Map<HostTarget, JsonObject>,
    private val ruleInputs: List<RuleInput>,
    val assets: Map<String, AssetLocation>,
    val issues: List<ThemeIssue>,
) {
    fun view(app: HostTarget, dark: Boolean = false): ThemeView {
        val view = buildView(app, dark)
        view.issues.firstOrNull { it.isError }?.let { throw ThemeResolveException(it.message, it.location) }
        return view
    }

    internal fun buildView(app: HostTarget, dark: Boolean, strictLimits: Boolean = false): ThemeView {
        val style = styles[app] ?: throw ThemeResolveException("主题不支持应用 ${app.key}")
        val diagnostics = IssueCollector()
        val darkStyle = JsonMerge.applyDark(style, dark)
        val expanded = ReferenceExpander.expand(JsonMerge.stripMarkers(darkStyle) as JsonObject, diagnostics)
        val rules = ThemeRules.resolve(ruleInputs, app, dark, darkStyle["tokens"]?.asObject ?: EMPTY_JSON, diagnostics, strictLimits)
        val model = if (strictLimits) ModelParser(diagnostics, "theme.json", true).model(expanded)
        else ThemeModel.parse(expanded, diagnostics)
        return ThemeView(app, dark, expanded, model, rules, diagnostics.issues)
    }

    fun asset(reference: String): AssetLocation? = assets[reference]
}

class ThemeResolver(private val repository: ThemeRepository) {
    fun resolve(id: String): ResolvedTheme = resolve(requireTheme(id))

    fun resolve(theme: LoadedTheme): ResolvedTheme {
        val prepared = prepare(theme)
        return ResolvedTheme(
            sources = prepared.sources,
            targets = theme.manifest.targets,
            styles = theme.manifest.targets.associateWith { JsonMerge.applyApp(prepared.json, it) },
            ruleInputs = prepared.rules,
            assets = prepared.assets,
            issues = prepared.issues,
        )
    }

    /** User asset sources expose the private files under their `user-assets/` prefix. */
    fun resolve(profile: MixProfile, userAssets: ThemeSource? = null): ResolvedTheme =
        resolve(profile, userAssets, selectedSubTheme = null)

    fun resolve(profile: MixProfile, userAssets: ThemeSource?, selectedSubTheme: String?): ResolvedTheme {
        val baseTheme = requireTheme(profile.base)
        if (baseTheme.manifest.kind != ThemeKind.BASE) throw ThemeResolveException("混搭底包必须为 base", profile.base)
        // A selected sub theme is inherited before mixing, so its deletions survive.
        val selected = selectedSubTheme?.let { id ->
            requireTheme(id).also { sub ->
                if (sub.manifest.kind != ThemeKind.SUB || chain(sub).none { it.id == baseTheme.id }) {
                    throw ThemeResolveException("子主题必须继承当前底包", id)
                }
            }
        } ?: baseTheme
        val base = prepare(selected)
        val layers = profile.layers.map { layer ->
            val theme = requireTheme(layer.theme)
            Triple(layer, theme.manifest.targets, prepare(theme))
        }
        val diagnostics = IssueCollector()
        diagnostics.addAll(base.issues)
        val assets = base.assets.toMutableMap()
        val sources = base.sources.toMutableList()
        for ((_, _, prepared) in layers) {
            diagnostics.addAll(prepared.issues)
            sources += prepared.sources
            for ((ref, asset) in prepared.assets) {
                val existing = assets.putIfAbsent(ref, asset)
                if (existing != null && existing.source !== asset.source && !existing.read().contentEquals(asset.read())) {
                    throw ThemeResolveException("混搭中的多个版本提供了同一限定路径的不同素材", ref)
                }
            }
        }
        val overrides = rewrite(profile.overrides, "mix.json:overrides", emptyList(), userAssets, assets, diagnostics)
        val perConversation = rewrite(profile.perConversation, "mix.json:perConversation", emptyList(), userAssets, assets, diagnostics)
        val targets = selected.manifest.targets
        val styles = targets.associateWith { app ->
            val parts = layers.filter { app in it.second }.map { (layer, _, prepared) ->
                val top = layer.selection.select(prepared.json.without(JsonMerge.APPS))
                val appJson = prepared.json[JsonMerge.APPS]?.asObject?.get(app.key)?.asObject ?: EMPTY_JSON
                val selected = layer.selection.select(appJson, listOf(JsonMerge.APPS, app.key))
                // App deletions and replacements must survive until this layer is applied.
                top to selected
            }
            var style = JsonMerge.applyApp(base.json, app)
            for ((top, overlay) in parts) {
                style = JsonMerge.merge(style, top)
                style = JsonMerge.applyOverlay(style, overlay)
            }
            // Apply the app overlay after the final shared patch so its deletions can affect the accumulated styles.
            style = JsonMerge.merge(style, overrides.without(JsonMerge.APPS))
            val appOverrides = overrides[JsonMerge.APPS]?.asObject?.get(app.key)?.asObject ?: EMPTY_JSON
            style = JsonMerge.applyOverlay(style, appOverrides)
            val conversations = JsonObject(perConversation.filterKeys { it.startsWith("${app.key}:") })
            JsonObject(JsonMerge.selectDarkApp(style, app) + ("perConversation" to conversations))
        }
        // Rule paths are selected explicitly. A layer with no include filter supplies all of its rules.
        val rules = base.rules + layers.flatMap { (layer, targetsForLayer, prepared) ->
            val selected = layer.selection.select(JsonObject(mapOf("rules" to JsonArray(prepared.rules.map { it.json }))))
            if ("rules" in selected) prepared.rules.filter { it.json["app"]?.asString?.let(HostTarget::fromKey) in targetsForLayer }
            else emptyList()
        }
        val distinctRules = rules.asReversed().distinct().asReversed()
        return ResolvedTheme(sources.distinctBy { it.toString() }, targets, styles, distinctRules, assets, diagnostics.issues)
    }

    private fun requireTheme(id: String): LoadedTheme = repository.find(id)
        ?: throw ThemeResolveException("找不到主题 $id", "manifest.json:id")

    internal fun chain(theme: LoadedTheme): List<LoadedTheme> {
        val chain = mutableListOf<LoadedTheme>()
        var current = theme
        while (true) {
            if (chain.any { it.id == current.id }) {
                throw ThemeResolveException("主题继承成环：${(chain + current).joinToString(" → ") { it.id }}", "manifest.json:extends")
            }
            if (chain.size == MAX_CHAIN) {
                throw ThemeResolveException("主题继承链超过 $MAX_CHAIN 层", "manifest.json:extends")
            }
            chain += current
            val parent = current.manifest.extends ?: return chain
            val versions = repository.versions(parent.id)
            if (versions.isEmpty()) {
                throw ThemeResolveException("${current.id} 缺少父主题 ${parent.id}", "manifest.json:extends.id")
            }
            val next = versions.firstOrNull { parent.version.matches(it.version) }
                ?: throw ThemeResolveException("父主题 ${parent.id} 的版本不满足 ${parent.version}", "manifest.json:extends.version")
            if (current.manifest.kind == ThemeKind.BASE && next.manifest.kind != ThemeKind.BASE) {
                throw ThemeResolveException("底包只能继承另一个底包", "manifest.json:extends")
            }
            current = next
        }
    }

    private fun prepare(theme: LoadedTheme): Prepared {
        val chain = chain(theme)
        val issues = IssueCollector()
        val assets = linkedMapOf<String, AssetLocation>()
        val json = JsonMerge.mergeAll(chain.asReversed().map { it.theme })
        val rewritten = rewrite(json, "theme.json:", chain, null, assets, issues)
        val rules = chain.asReversed().flatMap { item ->
            ThemeRules.read(item.rulesJson, "${item.ref}/rules.json", issues).map { input ->
                ThemeRules.validateStructure(input, issues)
                val apply = input.json["apply"]?.asObject
                if (apply == null) input else {
                    val newApply = rewrite(apply, "${input.location}.apply", chain, null, assets, issues)
                    input.copy(json = JsonObject(input.json + ("apply" to newApply)))
                }
            }
        }
        return Prepared(chain.asReversed().map { it.ref }, rewritten, rules, assets, issues.issues)
    }

    private fun rewrite(
        json: JsonObject,
        location: String,
        chain: List<LoadedTheme>,
        userAssets: ThemeSource?,
        assets: MutableMap<String, AssetLocation>,
        issues: IssueCollector,
    ): JsonObject {
        val fromMix = chain.isEmpty()
        return json.mapStrings { path, value ->
            if (AssetRefs.isLiteral(path)) return@mapStrings JsonPrimitive(value)
            val at = if (location.endsWith(':')) "$location$path" else childPath(location, path)
            when {
                AssetRefs.isLocal(value) && !fromMix -> {
                    val found = if (PathRules.isValid(value)) chain.firstOrNull { it.source.exists(value) } else null
                    if (found != null) {
                        val ref = AssetRefs.qualify(found.id, value)
                        assets[ref] = AssetLocation(found.source, value, found.id)
                        JsonPrimitive(ref)
                    } else {
                        issues.error(at, "素材缺失或路径无效：$value")
                        null
                    }
                }
                AssetRefs.isUser(value) && fromMix -> {
                    if (PathRules.isValid(value) && userAssets != null && userAssets.exists(value)) {
                        assets[value] = AssetLocation(userAssets, value, null)
                        JsonPrimitive(value)
                    } else {
                        issues.error(at, "用户素材缺失或路径无效：$value")
                        null
                    }
                }
                fromMix && value in assets -> JsonPrimitive(value)
                AssetRefs.isAssetRef(value) -> {
                    issues.error(at, "此处不允许该形式的素材引用：$value")
                    null
                }
                else -> JsonPrimitive(value)
            }
        } as JsonObject
    }

    private data class Prepared(
        val sources: List<ThemeRef>,
        val json: JsonObject,
        val rules: List<RuleInput>,
        val assets: Map<String, AssetLocation>,
        val issues: List<ThemeIssue>,
    )

    companion object {
        const val MAX_CHAIN = 8
    }
}
