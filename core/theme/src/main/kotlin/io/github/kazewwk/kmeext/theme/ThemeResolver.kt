package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.ModelParser
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
        val configured = style["darkMode"]?.asString
        val mode = DarkMode.fromKey(configured)
        if ("darkMode" in style && mode == null) diagnostics.error("theme.json:darkMode", "未知的深色模式")
        val effectiveDark = dark && mode != DarkMode.SAME_AS_LIGHT
        val darkStyle = JsonMerge.applyDark(style, effectiveDark)
        val normalized = (JsonMerge.stripMarkers(darkStyle) as JsonObject).withoutUnusedDecorationOrigins()
        val backgroundOnly = dark && mode == DarkMode.BACKGROUND_ONLY
        val expanded = ReferenceExpander.expand(normalized, diagnostics).let { if (backgroundOnly) it.backgroundOnly() else it }
        val rules = if (backgroundOnly) emptyList() else ThemeRules.resolve(
            ruleInputs, app, effectiveDark, darkStyle["tokens"]?.asObject ?: EMPTY_JSON, diagnostics, strictLimits,
        )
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
        var origin = base.lastOrigin
        val layers = profile.layers.map { layer ->
            val theme = requireTheme(layer.theme)
            val prepared = prepare(theme, origin)
            origin = prepared.lastOrigin
            Triple(layer, theme.manifest.targets, prepared)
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
        val overrides = rewrite(profile.overrides.withDecorationOrigins(origin + 1), "mix.json:overrides", emptyList(), userAssets, assets, diagnostics)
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

    private fun prepare(theme: LoadedTheme, startOrigin: Int = 0): Prepared {
        val chain = chain(theme)
        val issues = IssueCollector()
        val assets = linkedMapOf<String, AssetLocation>()
        val sectionBases = linkedSetOf<LoadedTheme>()
        var json = EMPTY_JSON
        var origin = startOrigin
        for (item in chain.asReversed()) {
            origin++
            for ((section, id) in sectionParents(item)) {
                val parent = repository.find(id)?.takeIf { it.manifest.kind == ThemeKind.BASE }
                    ?: throw ThemeResolveException("缺少 Kmeer 分区父主题 $id", "$SECTION_PARENTS:$section")
                val parents = chain(parent)
                sectionBases.addAll(parents)
                val alternate = JsonMerge.mergeAll(parents.asReversed().map { it.theme }).withDecorationOrigins(origin)
                val scoped = rewrite(alternate, "$SECTION_PARENTS:$section", parents, null, assets, issues)
                json = replaceSection(json, scoped, section)
            }
            val patch = if (item.id.startsWith("kmeer.sub.")) inheritKmeerLayers(json, item.theme) else item.theme
            json = JsonMerge.merge(json, patch.withDecorationOrigins(++origin))
        }
        val scopedReferences = assets.keys.toSet()
        val rewritten = rewrite(json, "theme.json:", chain, null, assets, issues, scopedReferences)
        val sharedChrome = if (chain.any { it.id.startsWith("kmeer.compat.") }) rewritten.withKmeerWechatChrome() else rewritten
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
        return Prepared((chain.asReversed() + sectionBases).map { it.ref }.distinct(), sharedChrome, rules, assets, issues.issues, origin)
    }

    /** Both hosts use the author's artwork for commands with the same meaning. */
    private fun JsonObject.withKmeerWechatChrome(): JsonObject {
        val apps = this[JsonMerge.APPS]?.asObject ?: return this
        val qq = apps[HostTarget.QQ.key]?.asObject ?: return this
        val wechat = apps[HostTarget.WECHAT.key]?.asObject ?: return this
        val slots = setOf(
            "tab.message", "tab.contacts", "tab.discover",
            "titleBar.search", "titleBar.add", "titleBar.back", "titleBar.menu",
            "input.voice", "input.emoji", "input.more", "input.album", "input.camera", "input.redPacket", "input.send",
            "contacts.newFriend", "contacts.groupNotice", "contacts.arrow", "settings.arrow", "panel.file",
            "drawer.favorites", "drawer.settings", "drawer.groups", "drawer.scan",
        )
        val directIcons = wechat["icons"]
        val configuredComponents = wechat["components"]
        val wxComponents = configuredComponents?.asObject.orEmpty()
        val tabIcons = wxComponents["tabBar"]?.asObject?.get("icons")?.asObject.orEmpty()
        val chrome = wechat.toMutableMap()
        if ((directIcons == null || directIcons is JsonObject) &&
            directIcons?.asObject?.get(JsonMerge.REPLACE)?.asBoolean != true
        ) {
            val authored = qq["icons"]?.asObject.orEmpty().filterKeys { key ->
                key in slots && (key !in tabIcons && key.removePrefix("tab.") !in tabIcons)
            }
            if (authored.isNotEmpty()) chrome["icons"] = JsonObject(authored + directIcons?.asObject.orEmpty())
        }
        val field = qq["components"]?.asObject?.get("inputField")?.asObject.orEmpty()
            .filterKeys { it in setOf("background", "textColor", "hintColor", "hintText") }
        val localField = wxComponents["inputField"]
        // Share the author's field paint and hint. The native editor owns sizing and padding.
        if (field.isNotEmpty() && (configuredComponents == null || configuredComponents is JsonObject) &&
            wxComponents[JsonMerge.REPLACE]?.asBoolean != true && (localField == null || localField is JsonObject) &&
            localField?.asObject?.get(JsonMerge.REPLACE)?.asBoolean != true
        ) {
            val input = JsonObject(field + localField?.asObject.orEmpty())
            chrome["components"] = JsonObject(wxComponents + ("inputField" to input))
        }
        return JsonObject(this + (JsonMerge.APPS to JsonObject(apps + (HostTarget.WECHAT.key to JsonObject(chrome)))))
    }

    private fun inheritKmeerLayers(base: JsonObject, patch: JsonObject): JsonObject {
        val oldSurfaces = base["surfaces"]?.asObject.orEmpty()
        val newSurfaces = patch["surfaces"]?.asObject.orEmpty()
        val surfaces = newSurfaces.mapValues { (page, node) ->
            val incoming = node.asObject ?: return@mapValues node
            inheritKmeerSurface(oldSurfaces[page]?.asObject.orEmpty(), incoming)
        }
        val oldApps = base["apps"]?.asObject.orEmpty()
        val newApps = patch["apps"]?.asObject.orEmpty()
        val apps = newApps.mapValues { (app, node) ->
            val overlay = node.asObject ?: return@mapValues node
            inheritKmeerLayers(oldApps[app]?.asObject ?: EMPTY_JSON, overlay)
        }
        var result = patch
        if (surfaces.isNotEmpty()) result = JsonObject(result + ("surfaces" to JsonObject(surfaces)))
        if (apps.isNotEmpty()) result = JsonObject(result + ("apps" to JsonObject(apps)))
        return result
    }

    private fun inheritKmeerSurface(old: Map<String, JsonElement>, incoming: JsonObject): JsonObject {
        val changed = incoming.toMutableMap()
        val previous = old["background"]?.asObject
        val patch = incoming["background"]?.asObject
        if (patch?.get("type")?.asString == "layers" && patch[JsonMerge.REPLACE]?.asBoolean != true) {
            fun z(layer: JsonElement) = layer.asObject?.get("z")?.asLong ?: 0L
            val layers = previous?.get("layers")?.asArray.orEmpty().associateBy(::z).toMutableMap()
            for (layer in patch["layers"]?.asArray.orEmpty()) {
                val current = layer.asObject ?: continue
                val index = z(current)
                val earlier = layers[index]?.asObject
                if (current["type"] != null) layers[index] = current
                else if (earlier != null) layers[index] = JsonMerge.merge(earlier, current)
            }
            changed["background"] = JsonObject(patch + ("layers" to JsonArray(layers.toSortedMap().values.toList())))
        }

        val specialPatch = changed.remove("specialImagePatch")?.asObject
        val triggers = changed.remove("specialTrigger")?.asArray
        val reverse = changed.remove("specialReverse")?.asBoolean == true
        if (specialPatch == null && triggers == null && !reverse) return JsonObject(changed)
        val rules = (incoming["special"] ?: old["special"])?.asArray.orEmpty().mapNotNull { it.asObject }
        val first = rules.firstOrNull() ?: return JsonObject(changed)
        val primary = changed["background"] ?: old["background"]
        val reverseBackground = if (reverse && primary != null) {
            (first["background"]?.asObject)?.let { image -> specialPatch?.let { JsonMerge.merge(image, it) } ?: image }
        } else null
        val sourceRules = triggers?.map { group -> JsonObject(first + ("keywords" to group)) } ?: rules
        changed["special"] = JsonArray(sourceRules.map { rule ->
            val image = rule["background"]?.asObject
            val background = if (reverseBackground != null) requireNotNull(primary)
                else if (image != null && specialPatch != null) JsonMerge.merge(image, specialPatch)
                else return@map rule
            JsonObject(rule + ("background" to background))
        })
        if (reverseBackground != null) {
            changed["background"] = JsonObject(reverseBackground + (JsonMerge.REPLACE to JsonPrimitive(true)))
        }
        return JsonObject(changed)
    }

    private fun replaceSection(style: JsonObject, alternate: JsonObject, section: String): JsonObject {
        val paths = listOf("surfaces.$section", "layout.$section", "decorations.$section") +
            SECTION_PATHS.getValue(section)
        val selected = PathSelection(paths, emptyList())
        val rest = PathSelection(null, paths)
        fun stripShared(node: JsonObject) = node.without(JsonMerge.APPS).without(JsonMerge.DARK)
        fun combine(left: JsonObject, right: JsonObject): JsonObject {
            val values = left.toMutableMap()
            for ((key, value) in right) {
                val existing = values[key]
                values[key] = if (existing is JsonObject && value is JsonObject) combine(existing, value) else value
            }
            return JsonObject(values)
        }
        val output = combine(rest.select(stripShared(style)), selected.select(stripShared(alternate))).toMutableMap()

        val oldParticles = style["effects"]?.asObject?.get("particles")?.asArray
        val newParticles = alternate["effects"]?.asObject?.get("particles")?.asArray
        if (oldParticles != null || newParticles != null) {
            val survivors = oldParticles.orEmpty().mapNotNull { effect ->
                val data = effect.asObject ?: return@mapNotNull effect
                val targets = data["surfaces"]?.asArray ?: return@mapNotNull effect
                val keep = targets.filter { it.asString != section }
                when {
                    keep.isEmpty() -> null
                    keep.size == targets.size -> effect
                    else -> JsonObject(data + ("surfaces" to JsonArray(keep)))
                }
            }
            val incoming = newParticles.orEmpty().mapNotNull { effect ->
                val data = effect.asObject ?: return@mapNotNull null
                val target = data["surfaces"]?.asArray?.firstOrNull { it.asString == section } ?: return@mapNotNull null
                JsonObject(data + ("surfaces" to JsonArray(listOf(target))))
            }
            output["effects"] = JsonObject(output["effects"]?.asObject.orEmpty() +
                ("particles" to JsonArray(survivors + incoming)))
        }
        val oldApps = style[JsonMerge.APPS]?.asObject.orEmpty()
        val newApps = alternate[JsonMerge.APPS]?.asObject.orEmpty()
        val apps = (oldApps.keys + newApps.keys).associateWith { app ->
            replaceSection(oldApps[app]?.asObject ?: EMPTY_JSON, newApps[app]?.asObject ?: EMPTY_JSON, section)
        }
        if (apps.isNotEmpty()) output[JsonMerge.APPS] = JsonObject(apps)
        val oldDark = style[JsonMerge.DARK]?.asObject
        val newDark = alternate[JsonMerge.DARK]?.asObject
        if (oldDark != null || newDark != null) {
            output[JsonMerge.DARK] = replaceSection(oldDark ?: EMPTY_JSON, newDark ?: EMPTY_JSON, section)
        }
        return JsonObject(output)
    }

    private fun rewrite(
        json: JsonObject,
        location: String,
        chain: List<LoadedTheme>,
        userAssets: ThemeSource?,
        assets: MutableMap<String, AssetLocation>,
        issues: IssueCollector,
        resolvedSectionAssets: Set<String> = emptySet(),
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
                (fromMix && value in assets) || value in resolvedSectionAssets -> JsonPrimitive(value)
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
        val lastOrigin: Int,
    )

    companion object {
        const val MAX_CHAIN = 8
        const val SECTION_PARENTS = "kmeer-parents.json"
        private val SECTION_PATHS = mapOf(
            "main" to listOf("components.listItem", "components.tabBar", "components.popupMenu", "components.searchBar",
                "icons.tab", "icons.list", "icons.popup", "icons.titleBar.logo", "icons.titleBar.search",
                "icons.titleBar.avatarFrame", "icons.titleBar.add", "components.avatar.frame",
                "tokens.color.accent", "tokens.color.textPrimary"),
            "chat" to listOf("components.bubble", "components.titleBar", "components.chatTitle", "components.chatTips",
                "components.inputBar", "components.inputField", "components.messageMenu", "components.morePanel",
                "components.card", "icons.chatStatus", "icons.input", "icons.panel", "icons.chatTips",
                "icons.titleBar.back", "icons.titleBar.backUnread", "icons.titleBar.menu"),
            "drawer" to listOf("components.drawerPanel", "icons.drawer"),
        )
        private val COMPAT_BASE = Regex("kmeer\\.compat\\.(usagi|hana|amai|ocha|scarlet|breeze|rrine)")

        fun sectionParents(theme: LoadedTheme): Map<String, String> {
            if (!theme.id.startsWith("kmeer.sub.") || !theme.source.exists(SECTION_PARENTS)) return emptyMap()
            val json = ThemeJson.parseObject(theme.source.read(SECTION_PARENTS), SECTION_PARENTS)
            return json.mapValues { (section, value) ->
                value.asString?.takeIf { section in SECTION_PATHS && COMPAT_BASE.matches(it) }
                    ?: throw ThemeResolveException("无效的 Kmeer 分区或父主题", "$SECTION_PARENTS:$section")
            }
        }
    }
}
