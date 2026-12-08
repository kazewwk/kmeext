package io.github.kazewwk.kmeext.adapter.wechat

import io.github.kazewwk.kmeext.engine.IconStyler
import io.github.kazewwk.kmeext.engine.IconTarget
import io.github.kazewwk.kmeext.engine.usesKmeerWechatLayout
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.IconKeys
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.VisualState

internal object WechatIconSets {
    val tabs = setOf("tab.message", "tab.contacts", "tab.discover", "tab.me")
    val launcherTitle = setOf("titleBar.search", "titleBar.add")
    val chatTitle = setOf("titleBar.back", "titleBar.menu")
    val composer = setOf("input.voice", "input.emoji", "input.more")

    val secondary = mapOf(
        "contacts" to setOf("contacts.newFriend", "drawer.groups", "contacts.tag", "contacts.officialAccounts",
            "contacts.groupNotice"),
        "discover" to setOf("tab.discover", "discover.channels", "discover.live", "drawer.scan", "discover.shake",
            "titleBar.search", "discover.miniPrograms"),
        "profile" to setOf("profile.services", "drawer.favorites", "drawer.settings", "tab.discover", "input.emoji",
            "profile.qr"),
    )

    fun mapping(theme: ThemeView): Map<String, IconSpec> {
        // W5 bundles copied QQ images into their WeChat view. Current exports retain each host's own assets.
        if (!theme.wechatIconsAreHostLocal && theme.model.usesKmeerWechatLayout()) return emptyMap()
        return IconStyler.mapping(theme.model)
    }

    fun artwork(
        mapping: Map<String, IconSpec>, keys: Set<String>, available: (IconSpec.Image) -> Boolean,
    ): Map<String, IconSpec> {
        if (keys.isEmpty() || keys.any { it !in mapping || !IconKeys.isKnown(it) }) return emptyMap()
        val selected = mapping.filterKeys { it in keys }
        val images = linkedSetOf<IconSpec.Image>()
        for (spec in selected.values) for (state in VisualState.entries) {
            images += spec.forState(state) as? IconSpec.Image ?: return emptyMap()
        }
        return selected.takeIf { images.all(available) }.orEmpty()
    }

    fun apply(
        styler: IconStyler, targets: List<IconTarget>, required: Set<String>, mapping: Map<String, IconSpec>,
    ): Boolean {
        val slots = targets.mapTo(linkedSetOf(), IconTarget::key)
        val anchor = targets.firstOrNull()?.view
        if (anchor != null && slots.containsAll(required)) {
            val group = artwork(mapping, slots) { styler.image(anchor, it) != null }
            if (group.isNotEmpty() && targets.all { styler.apply(it, group) }) return true
        }
        targets.forEach(styler::restore)
        return false
    }
}
