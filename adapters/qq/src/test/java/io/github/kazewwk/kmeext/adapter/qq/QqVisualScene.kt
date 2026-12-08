package io.github.kazewwk.kmeext.adapter.qq

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.visuallint.Bubble
import io.github.kazewwk.kmeext.visuallint.Column
import io.github.kazewwk.kmeext.visuallint.Control
import io.github.kazewwk.kmeext.visuallint.Seam
import io.github.kazewwk.kmeext.visuallint.VisualScene

internal fun QqRenderFixture.visualScene(finalRoot: View, page: String, night: Boolean = dark): VisualScene {
    val drawer = root.tree().firstOrNull { it.javaClass.simpleName == "QQSettingMeFloatingViewV3" }
    val visibleHost = drawer ?: root
    val headers = root.tree().filter { it.javaClass.simpleName in setOf("TitleAreaHeadLayout", "AIOTitleRelativeLayout") }.toSet()
    val actions = listOf("返回", "聊天设置", "添加", "表情", "更多")
    val controls = buildList {
        tabButtons.forEachIndexed { i, tab ->
            if (drawer == null || tab.left + tab.width / 2 > drawer.right) {
                add(Control(tab, "tab-$i", tab.tree().filterIsInstance<ImageView>().firstOrNull()))
            }
        }
        if (drawer == null) {
            for (image in root.tree().filterIsInstance<ImageView>()) {
                val name = image.contentDescription?.toString()
                if (name in actions) add(Control(image, checkNotNull(name), image))
            }
            root.tree().firstOrNull { it.javaClass.simpleName == "QUISearchBar" }?.let { search ->
                add(Control(search, "search", search.tree().filterIsInstance<TextView>().firstOrNull(), iconTextLength = 1))
            }
            editor?.let { add(Control(it, "editor")) }
            send?.let { add(Control(it, "send", it, it.background is QqGlyphDrawable)) }
        }
    }
    val columns = buildList {
        if (drawer == null) for (row in rows) {
            val cells = row.fill.tree().filterIsInstance<TextView>().toList()
            add(Column("conversations", "avatar", row.avatar))
            add(Column("conversations", "nickname", row.name))
            cells.getOrNull(1)?.let { add(Column("conversations", "preview", it)) }
            cells.getOrNull(2)?.let { add(Column("conversations", "time", it, right = true)) }
            cells.firstOrNull { it.contentDescription == "unread" }?.let { add(Column("conversations", "unread", it, right = true)) }
        }
        if (page == "contacts") {
            val contactList = root.tree().first { it.javaClass.simpleName == "RecyclerView" } as ViewGroup
            for (i in 1 until contactList.childCount) {
                val item = contactList.getChildAt(i)
                add(Column("contacts", if (item is ImageView) "avatar" else "nickname", item))
            }
        }
    }
    val viewport = chatViewport ?: list
    val footer = composer ?: tab
    val seams = buildList {
        val header = headers.firstOrNull()
        if (viewport != null && drawer == null) {
            if (header != null) add(Seam(header, viewport))
            if (composer == null) add(Seam(viewport, footer))
        }
        if (composer != null && shortcuts != null) add(Seam(checkNotNull(composer), checkNotNull(shortcuts)))
        if (page in setOf("home-refresh", "home-half", "home-open") && header != null) panel?.let { add(Seam(it, header)) }
    }
    val text = visibleHost.tree().filterIsInstance<TextView>().toList()
    val bubbles = messages.map {
        val role = it.text.contentDescription?.toString() ?: "text"
        val content = it.bubble.tree().filter { if (role == "image") it is ImageView else it is TextView }.toList()
        Bubble(it.row, it.bubble, content, it.self, role)
    }
    return VisualScene(finalRoot, visibleHost, controls, columns, bubbles, seams,
        ellipsisAllowed = (listOfNotNull(title) + rows.map { it.name }).toSet(),
        protected = (visibleHost.tree().filter { it is QqRenderFixture.FixtureAvatarImageView }.toList() +
            text.filter { it.contentDescription == "unread" || it.text.toString().matches(Regex(".*\\d:\\d\\d")) }).toSet(),
        chrome = headers + listOfNotNull(footer, shortcuts), viewport = viewport, dark = night)
}

internal fun QqRenderFixture.scrollTarget(): View =
    chatViewport ?: list ?: root.tree().firstOrNull { it is android.widget.ScrollView } ?: root.getChildAt(0)
