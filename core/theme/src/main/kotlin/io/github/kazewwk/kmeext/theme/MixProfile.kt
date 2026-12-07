package io.github.kazewwk.kmeext.theme

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class MixLayer(
    val theme: String,
    val include: List<String>? = null,
    val exclude: List<String> = emptyList(),
) {
    internal val selection = PathSelection(include, exclude)
}

data class MixProfile(
    val name: String,
    val base: String,
    val layers: List<MixLayer> = emptyList(),
    val overrides: JsonObject = EMPTY_JSON,
    val perConversation: JsonObject = EMPTY_JSON,
) {
    val format: Int get() = 1

    init {
        if (name.isBlank()) throw ThemeFormatException("方案名称不能为空", "mix.json:name")
        if (!ThemeManifest.isValidId(base)) throw ThemeFormatException("底包 id 无效", "mix.json:base")
        layers.forEachIndexed { i, layer ->
            if (!ThemeManifest.isValidId(layer.theme)) throw ThemeFormatException("主题 id 无效", "mix.json:layers[$i].theme")
        }
        perConversation.forEach { (key, value) ->
            val hasApp = HostTarget.fromKey(key.substringBefore(':')) != null
            if (!hasApp || key.substringAfter(':', "").isBlank() || value !is JsonObject) {
                throw ThemeFormatException("应为 qq:会话 或 wechat:会话 对应的样式对象", "mix.json:perConversation.$key")
            }
        }
    }

    companion object {
        fun parse(bytes: ByteArray): MixProfile = parse(ThemeJson.parseObject(bytes, "mix.json"))

        fun parse(json: JsonObject): MixProfile {
            if (json["format"]?.asLong != 1L) throw ThemeFormatException("方案 format 必须为 1", "mix.json:format")
            fun JsonElement?.string(path: String) = this?.asString ?: throw ThemeFormatException("应为字符串", "mix.json:$path")
            fun JsonElement?.obj(path: String) = this?.asObject ?: throw ThemeFormatException("应为对象", "mix.json:$path")
            fun JsonElement.array(path: String) = asArray ?: throw ThemeFormatException("应为数组", "mix.json:$path")
            val layers = json["layers"]?.array("layers")?.mapIndexed { i, value ->
                val path = "layers[$i]"
                val obj = value.obj(path)
                fun globs(key: String) = obj[key]?.array("$path.$key")?.mapIndexed { j, item ->
                    val itemPath = "$path.$key[$j]"
                    item.string(itemPath).also { PathGlob(it, "mix.json:$itemPath") }
                }
                MixLayer(obj["theme"].string("$path.theme"), globs("include"), globs("exclude").orEmpty())
            }.orEmpty()
            return MixProfile(
                json["name"].string("name"),
                json["base"].string("base"),
                layers,
                json["overrides"]?.obj("overrides") ?: EMPTY_JSON,
                json["perConversation"]?.obj("perConversation") ?: EMPTY_JSON,
            )
        }
    }
}

internal val EMPTY_JSON = JsonObject(emptyMap())

internal class PathGlob(pattern: String, location: String = "mix.json") {
    private val parts = pattern.split('.')

    init {
        if (parts.any { it.isBlank() || ('*' in it && it != "*" && it != "**") }) {
            throw ThemeFormatException("无效的路径通配模式 $pattern", location)
        }
    }

    /** Matching a node also selects its descendants. Dotted JSON keys use their dot path. */
    fun selects(path: List<String>): Boolean {
        var positions = setOf(0)
        for (part in parts) {
            positions = when (part) {
                "**" -> {
                    val first = positions.minOrNull() ?: return false
                    (first..path.size).toSet()
                }
                "*" -> positions.filter { it < path.size }.map { it + 1 }.toSet()
                else -> positions.filter { path.getOrNull(it) == part }.map { it + 1 }.toSet()
            }
            if (positions.isEmpty()) return false
        }
        return positions.isNotEmpty()
    }
}

internal class PathSelection(includes: List<String>?, excludes: List<String>) {
    private val includes = includes?.map(::PathGlob)
    private val excludes = excludes.map(::PathGlob)

    fun select(json: JsonObject, prefix: List<String> = emptyList()): JsonObject =
        visit(json, emptyList(), prefix, root = true) as? JsonObject ?: EMPTY_JSON

    private fun visit(node: JsonElement, path: List<String>, prefix: List<String>, root: Boolean = false): JsonElement? {
        fun matches(glob: PathGlob) = glob.selects(path) || (prefix.isNotEmpty() && glob.selects(prefix + path))
        if (!root && excludes.any(::matches)) return null
        val selected = root && includes == null || includes?.any(::matches) != false
        if (node is JsonObject) {
            val kept = node.mapNotNull { (key, value) ->
                val child = when (key) {
                    JsonMerge.REPLACE, PAGE_BACKGROUND_ORIGIN -> null
                    else -> visit(value, path + key.split('.'), prefix)
                }
                child?.let { key to it }
            }.toMap(LinkedHashMap())
            if (root || selected || kept.isNotEmpty()) {
                node[PAGE_BACKGROUND_ORIGIN]?.let { origin ->
                    val insideBackground = path.lastOrNull { it != JsonMerge.DARK } == "background"
                    val keepsBackground = if (insideBackground) kept.keys.any { it != JsonMerge.DARK }
                        else kept["background"] is JsonPrimitive
                    if (keepsBackground) kept[PAGE_BACKGROUND_ORIGIN] = origin
                }
                if (selected && JsonMerge.REPLACE in node) {
                    kept[JsonMerge.REPLACE] = node.getValue(JsonMerge.REPLACE)
                }
                return JsonObject(kept)
            }
        } else if (selected) {
            // Arrays are atomic under the merge rules.
            return node
        }
        return null
    }
}
