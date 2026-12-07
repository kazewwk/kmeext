package io.github.kazewwk.kmeext.engine

import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.MessageScope
import io.github.kazewwk.kmeext.theme.model.SpecialBackground
import io.github.kazewwk.kmeext.theme.model.SpecialDisplay
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle

class SpecialBackgroundTrigger(
    private val schedule: (Long, () -> Unit) -> AutoCloseable,
    private val change: (Background?) -> Unit,
) {
    private var conversation: String? = null
    private var rules = emptyList<SpecialBackground>()
    private var active: SpecialBackground? = null
    private var activeSource: MessageScope? = null
    private var expiry: AutoCloseable? = null

    fun enter(key: String?, rules: List<SpecialBackground>) {
        val capped = rules.take(SpecialBackground.MAX_GROUPS)
        if (key != conversation || capped != this.rules) clear()
        conversation = key
        this.rules = capped
    }

    /** Consumes text synchronously. Only the matched theme rule can survive the call. */
    fun message(text: CharSequence, received: Boolean): Boolean =
        check(text, if (received) MessageScope.RECEIVED else MessageScope.SENT)

    fun input(text: CharSequence): Boolean = check(text, MessageScope.INPUT)

    private fun check(text: CharSequence, source: MessageScope): Boolean {
        if (conversation == null) return false
        val rule = rules.firstOrNull { it.matches(text, source) }
        if (rule == null) {
            if (source == MessageScope.INPUT && activeSource == MessageScope.INPUT && active?.duration == 0L) clear()
            return false
        }
        if (active != rule) {
            active = rule
            change(rule.background)
        }
        activeSource = source
        expiry?.close()
        val duration = rule.duration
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
        fun match(rules: List<SpecialBackground>, text: CharSequence, received: Boolean): SpecialBackground? {
            val source = if (received) MessageScope.RECEIVED else MessageScope.SENT
            return rules.take(SpecialBackground.MAX_GROUPS).firstOrNull { it.matches(text, source) }
        }
    }
}

/** Ported from Kmeer (red.lolita.aoba) with the author's permission. */
fun SurfaceStyle.withKmeerChatBackground(lab: KmeerLab): SurfaceStyle {
    if (lab.display?.chatBackground == false) {
        return copy(background = Background.None, transparent = false, specialEnabled = false, liveWallpaper = false)
    }
    val egg = lab.egg
    if (special.isEmpty()) return this

    fun words(values: List<String>) = values.flatMap { it.split('/') }.filter(String::isNotBlank).distinct()
    val custom = words(egg?.keywords.orEmpty())
    val reverse = egg?.reverse == true && background != null && background != Background.None
    val first = special.first()
    val rules = special.groupBy { it.copy(keywords = emptyList()) }.flatMap { (rule, group) ->
        val keys = custom.ifEmpty { words(group.flatMap { it.keywords }) }.ifEmpty { KmeerLab.DEFAULT_EGG_KEYWORDS }
        keys.chunked(SpecialBackground.MAX_KEYWORDS).map { chunk ->
            rule.copy(
                keywords = chunk, match = "contains", caseSensitive = true,
                background = if (reverse && rule.background == first.background) requireNotNull(background) else rule.background,
                display = if (reverse) SpecialDisplay.SWAP else rule.display,
                dim = if (reverse && rule.background == first.background) dim else rule.dim,
            )
        }
    }.take(SpecialBackground.MAX_GROUPS)
    return copy(
        background = if (reverse) first.background else background,
        dim = if (reverse) first.dim else dim,
        special = rules,
        specialEnabled = egg?.enabled ?: specialEnabled,
    )
}
