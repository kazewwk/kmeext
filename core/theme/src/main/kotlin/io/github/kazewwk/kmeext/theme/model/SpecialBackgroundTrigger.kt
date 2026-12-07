package io.github.kazewwk.kmeext.theme.model

/**
 * Keeps only the matched rule. Text belongs to the caller and is consumed synchronously.
 * The callback carries display metadata so the host can swap its background or overlay the rule.
 */
class SpecialBackgroundTrigger(
    private val schedule: (Long, () -> Unit) -> AutoCloseable,
    private val change: (SpecialBackground?) -> Unit,
) {
    private var conversation: String? = null
    private var rules = emptyList<SpecialBackground>()
    private var active: SpecialBackground? = null
    private var activeSource: MessageScope? = null
    private var expiry: AutoCloseable? = null
    private var timerGeneration = 0L

    /** User edits are keyed by the order of rules as parsed for this page. */
    fun enter(key: String?, surface: SurfaceStyle, edits: Map<Int, SpecialKeywordEdit> = emptyMap()) {
        val next = if (surface.specialEnabled) {
            surface.special.take(SpecialBackground.MAX_GROUPS).mapIndexed { index, rule -> rule.withKeywords(edits[index]) }
        } else emptyList()
        if (key != conversation || next != rules) clear()
        conversation = key
        rules = next
    }

    fun message(text: CharSequence, received: Boolean): Boolean =
        check(text, if (received) MessageScope.RECEIVED else MessageScope.SENT)

    fun input(text: CharSequence): Boolean = check(text, MessageScope.INPUT)

    fun leave() {
        conversation = null
        rules = emptyList()
        clear()
    }

    private fun check(text: CharSequence, source: MessageScope): Boolean {
        if (conversation == null) return false
        val rule = rules.firstOrNull { it.matches(text, source) }
        if (rule == null) {
            if (source == MessageScope.INPUT && activeSource == source && active?.duration == 0L) clear()
            return false
        }
        cancelTimer()
        val changed = active != rule
        active = rule
        activeSource = source
        if (rule.duration > 0) {
            val generation = timerGeneration
            expiry = schedule(rule.duration.coerceAtMost(Long.MAX_VALUE / 1000) * 1000) {
                if (timerGeneration == generation) clear()
            }
        }
        if (changed) change(rule)
        return true
    }

    private fun cancelTimer() {
        timerGeneration++
        expiry?.close()
        expiry = null
    }

    private fun clear() {
        cancelTimer()
        activeSource = null
        if (active != null) {
            active = null
            change(null)
        }
    }
}
