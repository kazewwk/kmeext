package io.github.kazewwk.kmeext.adapter.qq

import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.visuallint.Bubble
import io.github.kazewwk.kmeext.visuallint.Column
import io.github.kazewwk.kmeext.visuallint.Control
import io.github.kazewwk.kmeext.visuallint.Seam
import io.github.kazewwk.kmeext.visuallint.IconGroup
import io.github.kazewwk.kmeext.visuallint.VisualScene

internal fun QqRenderFixture.visualScene(
    finalRoot: View, page: String, night: Boolean = dark, kmeerHome: Boolean = false,
): VisualScene {
    val drawer = root.tree().firstOrNull { it.javaClass.simpleName == "QQSettingMeFloatingViewV3" }
    val themedDrawer = root.tree().firstOrNull { it.tag == "kmeext-drawer" }
    val visibleHost = themedDrawer ?: drawer ?: root
    val headers = root.tree().filter { it.javaClass.simpleName in setOf("TitleAreaHeadLayout", "AIOTitleRelativeLayout") }.toSet()
    val operations = setOf("返回", "聊天设置", "添加", "更多", "搜索", "发送", "设置")
    val actions = operations + "表情"
    val tabLabels = QqTabDestination.entries.map { it.label }.toSet()
    val navigation = finalRoot.renderedTree().filterIsInstance<QqKmeerNavigationView>().firstOrNull { it.isShown }
    val replacementHeader = finalRoot.renderedTree().filterIsInstance<QqHomeHeaderView>().firstOrNull { it.isShown }
    val assistantHeader = finalRoot.findViewWithTag<View>("kmeext-qzs-header")
    val assistantBack = assistantHeader?.renderedTree()?.filterIsInstance<ImageView>()
        ?.firstOrNull { it.contentDescription == "返回" }
    fun artworkControl(action: View, role: String, includeIcon: Boolean = true, tab: Boolean = false): Control {
        val icon = if (includeIcon) action.renderedTree().filterIsInstance<ImageView>().firstOrNull { it.isShown } else null
        val label = action.contentDescription?.toString()?.substringBefore('，')?.removePrefix("QQ 标签：")
            ?.removePrefix("QQ ")
        return Control(action, role, icon, authorArtwork = icon?.drawable is BitmapDrawable,
            operationIcon = label in operations || tab && label in tabLabels)
    }
    val menuBackdrop = navigation?.modalBackdrop.takeIf { page == "home-menu" }
    val miniAppsOnly = kmeerHome && page in setOf("home-half", "home-open")
    val controls = buildList {
        if (miniAppsOnly) {
            panel?.tree()?.filter(View::isClickable)?.forEachIndexed { index, item ->
                add(Control(item, "mini-app-$index"))
            }
        }
        if (navigation != null && themedDrawer == null) {
            navigation.renderedTree().filter { it.isShown && it.isClickable && !it.contentDescription.isNullOrBlank() }
                .forEachIndexed { index, action -> add(artworkControl(action, "kmeer-navigation-$index", tab = true)) }
        }
        tabButtons.forEachIndexed { i, tab ->
            if (drawer == null && themedDrawer == null && navigation == null) {
                add(Control(tab, "tab-$i", tab.tree().filterIsInstance<ImageView>().firstOrNull(), operationIcon = true))
            }
        }
        if (drawer == null && !miniAppsOnly && menuBackdrop == null) {
            for (image in root.tree().filterIsInstance<ImageView>()) {
                val name = image.contentDescription?.toString()
                if (name in actions && (name != "返回" || assistantBack == null)) {
                    add(Control(image, checkNotNull(name), image, operationIcon = name in operations))
                }
            }
            assistantBack?.let { add(artworkControl(it, "返回")) }
            if (replacementHeader == null) {
                root.tree().firstOrNull { it.javaClass.simpleName == "QUISearchBar" }?.let { search ->
                    add(Control(search, "search", search.tree().filterIsInstance<TextView>().firstOrNull(), iconTextLength = 1,
                        operationIcon = true))
                }
            } else {
                replacementHeader.renderedTree().filter { it.isClickable && it.isShown && !it.contentDescription.isNullOrBlank() }
                    .forEachIndexed { i, entry -> add(artworkControl(entry, "kmeer-title-$i", entry.contentDescription != "头像")) }
            }
            editor?.let { add(Control(it, "editor")) }
            send?.let { add(Control(it, "send", it, it.background is QqGlyphDrawable, operationIcon = true)) }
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
    val drawerActions = themedDrawer?.tree()?.filterIsInstance<ImageView>()?.filter { image ->
        val role = image.tag?.toString()?.removePrefix("kmeext-drawer:").orEmpty()
        role in setOf("more", "back", "checkIn", "refresh", "avatarEdit", "module")
    }?.groupBy { it.parent }.orEmpty()
    val iconGroups = drawerActions.values.map { IconGroup("drawer actions", it) }
    val bubbles = messages.map {
        val role = it.text.contentDescription?.toString() ?: "text"
        val content = it.bubble.tree().filter { if (role == "image") it is ImageView else it is TextView }.toList()
        Bubble(it.row, it.bubble, content, it.self, role, checkNativeCard = role in setOf("image", "file", "quote"))
    }
    return VisualScene(finalRoot, visibleHost, controls, columns, bubbles, seams,
        ellipsisAllowed = (listOfNotNull(title) + rows.map { it.name }).toSet(),
        protected = (visibleHost.tree().filter { it is QqRenderFixture.FixtureAvatarImageView }.toList() +
            text.filter { it.contentDescription == "unread" || it.text.toString().matches(Regex(".*\\d:\\d\\d")) }).toSet(),
        chrome = headers + listOfNotNull(footer, shortcuts), viewport = viewport, dark = night,
        occluders = setOfNotNull(panel, footer, shortcuts, menuBackdrop),
        iconGroups = iconGroups + listOfNotNull(replacementHeader, navigation, assistantHeader).map { layer ->
            IconGroup("Kmeer chrome", layer.renderedTree().filterIsInstance<ImageView>()
                .filter { it.drawable is io.github.kazewwk.kmeext.render.ArtworkDrawable }.toList())
        } + controls.filter { it.icon is ImageView }
            .groupBy { it.icon?.parent }.values.map { entries -> IconGroup("QQ chrome", entries.map { it.icon as ImageView }) },
        textBackingComponents = (rows.map { it.fill } + contactRows.map { it.view } + bubbles.map { it.view } +
            text.filter { it.contentDescription == "unread" } +
            columns.filter { it.role == "time" }.map { it.view } +
            listOfNotNull(list, panel, editor, send) +
            root.tree().filter { it.javaClass.simpleName in setOf("Cards", "HeaderScrollView", "GuildMainFrameLayout") }).toSet(),
        avatars = visibleHost.tree().filterIsInstance<QqRenderFixture.FixtureAvatarImageView>().toSet(),
        shapes = (rows.map { it.fill } + contactRows.map { it.view } + listOfNotNull(editor, send) +
            themedDrawer?.tree().orEmpty().filter { it.tag?.toString()?.startsWith("kmeext-drawer-group-") == true }).toList())
}

internal fun QqRenderFixture.scrollTarget(): View =
    chatViewport ?: list ?: root.tree().firstOrNull { it is android.widget.ScrollView } ?: root.getChildAt(0)

// Host discovery skips the navigation layers that the rendered screen must inspect.
internal fun View.renderedTree(): Sequence<View> = sequence {
    yield(this@renderedTree)
    if (this@renderedTree is ViewGroup) {
        for (index in 0 until childCount) yieldAll(getChildAt(index).renderedTree())
    }
}
