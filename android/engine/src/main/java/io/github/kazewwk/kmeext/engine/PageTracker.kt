package io.github.kazewwk.kmeext.engine

import android.app.Activity
import java.util.WeakHashMap

class PageTracker(private val rules: PageRules) {
    data class Page(
        val key: String,
        val recognized: Boolean,
        val visible: Boolean,
        val excluded: Boolean,
        val conversation: String?,
    )

    private data class Signals(
        var fragment: String? = null,
        var tab: String? = null,
        var conversation: String? = null,
        var visible: Boolean = false,
    )

    private val activities = WeakHashMap<Activity, Signals>()
    private val listeners = mutableListOf<(Activity, Page) -> Unit>()

    fun page(activity: Activity): Page {
        val signals = activities[activity] ?: Signals()
        val name = activity.javaClass.name
        val hierarchy = generateSequence<Class<*>>(activity.javaClass) { it.superclass }.map { it.name }.toList()
        val key = rules.match(hierarchy, signals.fragment, signals.tab)
        return Page(key ?: "global", key != null, signals.visible, rules.excludes(name, key), signals.conversation)
    }

    fun visible(activity: Activity, value: Boolean) = update(activity) { visible = value }
    fun fragment(activity: Activity, name: String?) = update(activity) { fragment = name }
    fun tab(activity: Activity, name: String?) = update(activity) { tab = name }
    fun conversation(activity: Activity, key: String?) = update(activity) { conversation = key }
    fun identify(activity: Activity, fragment: String?, tab: String?, conversation: String?) = update(activity) {
        this.fragment = fragment
        this.tab = tab
        this.conversation = conversation
    }

    fun destroy(activity: Activity) { activities.remove(activity) }
    fun subscribe(listener: (Activity, Page) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    private fun update(activity: Activity, change: Signals.() -> Unit) {
        val previous = page(activity)
        activities.getOrPut(activity, ::Signals).change()
        val current = page(activity)
        if (current != previous) listeners.toList().forEach { it(activity, current) }
    }
}
