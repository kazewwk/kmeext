package io.github.kazewwk.velum.engine

import io.github.kazewwk.velum.theme.ThemeView
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.SpecialBackground
import io.github.kazewwk.velum.theme.model.ThemeModel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

class SpecialBackgroundTrigger(
    private val schedule: (Long, () -> Unit) -> AutoCloseable,
    private val change: (Background?) -> Unit,
) {
    enum class Source { INPUT, RECEIVED, SENT }

    data class Rule(val value: SpecialBackground, val source: Source? = null, val caseSensitive: Boolean = false) {
        fun matches(text: CharSequence, source: Source): Boolean =
            (this.source == null || this.source == source) && value.match == "contains" &&
                value.keywords.take(SpecialBackground.MAX_KEYWORDS).any {
                    it.isNotBlank() && text.contains(it, ignoreCase = !caseSensitive)
                }
    }

    private var conversation: String? = null
    private var rules = emptyList<Rule>()
    private var active: Rule? = null
    private var activeSource: Source? = null
    private var expiry: AutoCloseable? = null

    fun enter(key: String?, rules: List<SpecialBackground>) = enterRules(key, rules.map(::typedRule))

    fun enterRules(key: String?, rules: List<Rule>) {
        val capped = rules.take(SpecialBackground.MAX_GROUPS)
        if (key != conversation || capped != this.rules) clear()
        conversation = key
        this.rules = capped
    }

    /** Consumes text synchronously. Only the matched theme rule can survive the call. */
    fun message(text: CharSequence, received: Boolean): Boolean =
        check(text, if (received) Source.RECEIVED else Source.SENT)

    fun input(text: CharSequence): Boolean = check(text, Source.INPUT)

    private fun check(text: CharSequence, source: Source): Boolean {
        if (conversation == null) return false
        val rule = rules.firstOrNull { it.matches(text, source) }
        if (rule == null) {
            if (source == Source.INPUT && activeSource == Source.INPUT && active?.value?.duration == 0L) clear()
            return false
        }
        if (active != rule) {
            active = rule
            change(rule.value.background)
        }
        activeSource = source
        expiry?.close()
        val duration = rule.value.duration
        expiry = if (duration > 0) schedule(duration.coerceAtMost(Long.MAX_VALUE / 1000) * 1000, ::clear) else null
        return true
    }

    fun leave() {
        conversation = null
        rules = emptyList()
        clear()
    }

    private fun clear() {
        expiry?.close()
        expiry = null
        activeSource = null
        if (active != null) {
            active = null
            change(null)
        }
    }

    companion object {
        fun match(rules: List<SpecialBackground>, text: CharSequence, received: Boolean): SpecialBackground? =
            rules.take(SpecialBackground.MAX_GROUPS).firstOrNull { typedRule(it).matches(text, if (received) Source.RECEIVED else Source.SENT) }

        private fun typedRule(rule: SpecialBackground) = Rule(rule, parseSource(rule.scope.key))

        private fun parseSource(key: String?) = Source.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }

        internal fun rules(view: ThemeView): List<Rule> {
            val surfaces = view.json["surfaces"] as? JsonObject
            val chat = surfaces?.get("chat") as? JsonObject
            val global = surfaces?.get("global") as? JsonObject
            val definitions = (chat?.get("special") ?: global?.get("special")) as? JsonArray
                ?: return view.model.surface("chat").special.map(::typedRule)
            // The original format's typed model knows the visual and message fields. The resolved
            // JSON also carries input scope and case sensitivity from newer theme writers.
            return definitions.take(SpecialBackground.MAX_GROUPS).mapNotNull { entry ->
                val source = entry as? JsonObject ?: return@mapNotNull null
                val wrapped = JsonObject(mapOf("surfaces" to JsonObject(mapOf(
                    "chat" to JsonObject(mapOf("special" to JsonArray(listOf(source)))),
                ))))
                val typed = ThemeModel.parse(wrapped).surfaces["chat"]?.special?.singleOrNull() ?: return@mapNotNull null
                val scope = (source["scope"] as? JsonPrimitive)?.contentOrNull
                val caseSensitive = (source["caseSensitive"] as? JsonPrimitive)?.booleanOrNull ?: false
                Rule(typed, parseSource(scope), caseSensitive)
            }
        }
    }
}
