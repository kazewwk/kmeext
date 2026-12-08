package io.github.kazewwk.kmeext.adapter.wechat

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import com.tencent.mm.ui.widget.MMNeat7extView
import io.github.kazewwk.kmeext.visuallint.Bubble
import io.github.kazewwk.kmeext.visuallint.Column
import io.github.kazewwk.kmeext.visuallint.Control
import io.github.kazewwk.kmeext.visuallint.Seam
import io.github.kazewwk.kmeext.visuallint.IconGroup
import io.github.kazewwk.kmeext.visuallint.VisualScene

internal fun ImageView.isWechatOperationIcon() =
    contentDescription?.toString() in setOf("Back", "Chat info", "More", "Search", "Add", "Send", "Settings")

internal fun Wechat3220Scene.visualScene(decor: View, night: Boolean = dark): VisualScene {
    val controls = buildList {
        for (icon in title.tree().filterIsInstance<ImageView>()) {
            add(Control(icon, "title-${icon.contentDescription}", icon, operationIcon = icon.isWechatOperationIcon()))
        }
        if (page != "chat") {
            WechatViews { null }.tabItems(tabs).forEach {
                add(Control(it.container, "tab-${it.index}", it.container.tree().filterIsInstance<ImageView>().firstOrNull(),
                    operationIcon = true))
            }
        }
        footerView?.let { footer ->
            for (editor in footer.tree().filterIsInstance<EditText>()) add(Control(editor, "editor"))
            for (icon in footer.tree().filterIsInstance<ImageView>()) {
                add(Control(icon, "footer-${icon.contentDescription}", icon, operationIcon = icon.isWechatOperationIcon()))
            }
        }
    }
    val columns = buildList {
        for (row in conversationRows) {
            for ((index, role) in listOf("avatar", "title", "preview", "time").withIndex()) {
                add(Column("conversations", role, row.getChildAt(index), right = role == "time"))
            }
            row.tree().firstOrNull { it.contentDescription == "unread" }?.let { add(Column("conversations", "unread", it, right = true)) }
        }
        for (row in menuRows) {
            add(Column(page, "icon", row.getChildAt(0)))
            add(Column(page, "title", row.getChildAt(1)))
            add(Column(page, "disclosure", row.getChildAt(2), right = true))
        }
    }
    val iconGroups = controls.filter { it.icon is ImageView }.groupBy { it.role.substringBefore('-') }
        .map { (group, members) -> IconGroup(group, members.map { it.icon as ImageView }) }
    val bubbles = messages.mapNotNull { (row, self) ->
        val view = (row.tag as? Wechat3220Scene.BubbleHolder)?.getMainContainerView() as? ViewGroup ?: return@mapNotNull null
        Bubble(row, view, view.tree().drop(1).filter { it is TextView || it is MMNeat7extView || it is ImageView }.toList(), self,
            view.contentDescription?.toString() ?: "text",
            checkNativeCard = view.contentDescription in setOf("file", "image", "voice", "quote"))
    }
    val seams = buildList {
        val body = viewport
        val footer = if (page == "chat") footerView else tabs
        val top = pullPanel ?: body
        if (top != null && page != "profile") add(Seam(title, top))
        if (pullPanel != null && body != null) add(Seam(checkNotNull(pullPanel), body))
        if (body != null && footer != null) add(Seam(body, footer))
    }
    val protected = avatars + listOfNotNull(timestamp) + root.tree().filter {
        it.contentDescription == "unread" || it.id == 0x7f0a0fee
    }.toList()
    val ellipsis = listOfNotNull(titleLabel) + bubbles.flatMap { it.content }
        .filterIsInstance<TextView>().filter { it.id == 0x7f0a12c4 } + columns.filter { it.role in setOf("title", "preview") }.mapNotNull { it.view as? TextView }
    return VisualScene(decor, root, controls, columns, bubbles, seams, ellipsis.toSet(), protected.toSet(),
        setOf(title, tabs) + listOfNotNull(footerView), viewport, night,
        { messageLabels.filter { it.parent != null }.mapNotNull(MMNeat7extView::layoutForLint) },
        occluders = setOfNotNull(pullPanel, if (page == "chat") footerView else tabs),
        iconGroups = iconGroups,
        textBackingComponents = (conversationRows + menuRows + bubbles.map { it.view } +
            listOfNotNull(viewport, pullPanel, footerView, profileRow) + protected.filter { it.contentDescription == "unread" }).toSet(),
        avatars = avatars.toSet(),
        shapes = conversationRows + menuRows + listOfNotNull(footerView, timestamp))
}
