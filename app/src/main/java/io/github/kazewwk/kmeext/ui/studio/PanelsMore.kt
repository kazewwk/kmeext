package io.github.kazewwk.kmeext.ui.studio

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

// ---------------------------------------------------------------------------------------------
// Shared rows

@Composable
private fun ColorField(ctx: PanelContext, label: String, path: String, fallback: Color = Color.White) {
    ColorRow(
        label,
        ctx.color(path),
        onClick = { ctx.pickColor(label, ctx.color(path) ?: fallback) { ctx.setColor(path, it) } },
        overridden = ctx.overridden(path),
        onReset = { ctx.reset(path) },
    )
}

@Composable
private fun ImageField(ctx: PanelContext, label: String, path: String, kind: UserAssetKind = UserAssetKind.IMAGE) {
    AssetRow(
        label,
        ctx.string(path),
        onPick = { ctx.pickAsset(kind) { p -> ctx.set(path, json(p)) } },
        onClear = { ctx.reset(path) },
        overridden = ctx.overridden(path),
    )
}

@Composable
private fun InlineTextInput(label: String, value: String, placeholder: String, onChange: (String) -> Unit) {
    val colors = Kmeext.colors
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(vertical = Space.xs)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        androidx.compose.foundation.layout.Box(
            Modifier.padding(top = Space.xxs).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.track).padding(Space.s),
        ) {
            if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun TextValueField(ctx: PanelContext, label: String, path: String, placeholder: String) {
    InlineTextInput(label, ctx.string(path).orEmpty(), placeholder) { t ->
        if (t.isEmpty()) ctx.reset(path) else ctx.set(path, json(t.take(24)), "text-$path")
    }
}

/** Comma or space separated keywords, at most 8 per THEME_FORMAT 3.4. */
@Composable
private fun KeywordsField(label: String, placeholder: String, words: List<String>, onChange: (List<String>) -> Unit) {
    var text by rememberSaveable(words.joinToString()) { mutableStateOf(words.joinToString("，")) }
    InlineTextInput(label, text, placeholder) { t ->
        text = t
        onChange(t.split(',', '，', ' ', '、').map { it.trim() }.filter { it.isNotEmpty() }.take(8))
    }
}

/** A collapsible group; long catalogs such as icons stay scannable. */
@Composable
private fun Collapsible(title: String, count: Int, initiallyOpen: Boolean = false, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(initiallyOpen) }
    ControlGroup(null, Modifier.animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.studio_count, count), style = MaterialTheme.typography.labelMedium, color = Kmeext.colors.textTertiary)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Kmeext.colors.textTertiary, modifier = Modifier.padding(start = Space.xs))
        }
        if (open) {
            Divider(inset = 0.dp)
            content()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Conversation list

@Composable
fun ListPanel(ctx: PanelContext) = PanelColumn {
    val l = "components.listItem"
    ControlGroup(stringResource(R.string.list_group_card)) {
        ImageField(ctx, stringResource(R.string.list_card), "$l.card.background", UserAssetKind.NINE_PATCH)
        SliderRow(
            stringResource(R.string.list_card_inset),
            ((ctx.value("$l.card.inset") as? JsonArray)?.firstOrNull()).asFloat() ?: 0f,
            0f..16f,
            { v -> val i = v.toInt(); ctx.set("$l.card.inset", JsonArray(listOf(json(i), json(4), json(i), json(4))), "card-inset") },
        )
    }
    ControlGroup(stringResource(R.string.list_group_text)) {
        ColorField(ctx, stringResource(R.string.list_title_color), "$l.titleColor", Color.Black)
        ColorField(ctx, stringResource(R.string.list_content_color), "$l.contentColor", Color.Gray)
        ColorField(ctx, stringResource(R.string.list_extra_color), "$l.extraColor", Color.Red)
        ColorField(ctx, stringResource(R.string.list_time_color), "$l.timeColor", Color.Gray)
        ColorField(ctx, stringResource(R.string.list_time_bg), "$l.timeBackground", Color.Transparent)
    }
    ControlGroup(stringResource(R.string.list_group_badge)) {
        ColorField(ctx, stringResource(R.string.list_badge), "$l.badge.color", Color.Red)
        ColorField(ctx, stringResource(R.string.list_badge_text), "$l.badge.textColor")
        ColorField(ctx, stringResource(R.string.list_badge_muted), "$l.badge.mutedColor", Color.Gray)
        ColorField(ctx, stringResource(R.string.list_badge_muted_text), "$l.badge.mutedTextColor")
    }
    ControlGroup(stringResource(R.string.list_group_tag)) {
        TextValueField(ctx, stringResource(R.string.list_tag_text), "$l.tag.text", stringResource(R.string.list_tag_placeholder))
        ColorField(ctx, stringResource(R.string.list_tag_color), "$l.tag.textColor")
        ColorField(ctx, stringResource(R.string.list_tag_bg), "$l.tag.background", Color(0xFF99DAF0))
    }
    ControlGroup(stringResource(R.string.list_group_swipe)) {
        listOf("delete" to R.string.list_swipe_delete, "markUnread" to R.string.list_swipe_unread, "pin" to R.string.list_swipe_pin).forEach { (k, label) ->
            ImageField(ctx, stringResource(label), "$l.swipe.$k.background", UserAssetKind.NINE_PATCH)
            ColorField(ctx, stringResource(R.string.list_swipe_text, stringResource(label)), "$l.swipe.$k.textColor", Color.Black)
        }
    }
    ControlGroup(stringResource(R.string.list_group_popup)) {
        ImageField(ctx, stringResource(R.string.list_popup_bg), "components.popupMenu.background", UserAssetKind.NINE_PATCH)
        ColorField(ctx, stringResource(R.string.list_popup_text), "components.popupMenu.textColor", Color.Black)
    }
}

// ---------------------------------------------------------------------------------------------
// Icons

private data class IconGroup(val title: Int, val keys: List<Pair<String, Int>>, val app: HostApp? = null)

private val IconGroups = listOf(
    IconGroup(R.string.icons_title_bar, listOf(
        "titleBar.back" to R.string.icon_back, "titleBar.backUnread" to R.string.icon_back_unread, "titleBar.menu" to R.string.icon_menu,
        "titleBar.search" to R.string.icon_search, "titleBar.add" to R.string.icon_add, "titleBar.logo" to R.string.icon_logo,
        "titleBar.avatarFrame" to R.string.icon_avatar_frame,
    )),
    IconGroup(R.string.icons_tab, listOf(
        "tab.message" to R.string.icon_tab_message, "tab.contacts" to R.string.icon_tab_contacts, "tab.discover" to R.string.icon_tab_discover,
        "tab.me" to R.string.icon_tab_me, "tab.channel" to R.string.icon_tab_channel, "tab.video" to R.string.icon_tab_video,
    )),
    IconGroup(R.string.icons_popup, listOf(
        "popup.groupChat" to R.string.icon_popup_group, "popup.addFriend" to R.string.icon_popup_add, "popup.scan" to R.string.icon_popup_scan,
        "popup.fileTransfer" to R.string.icon_popup_file, "popup.pay" to R.string.icon_popup_pay,
    )),
    IconGroup(R.string.icons_list, listOf(
        "list.pinned" to R.string.icon_list_pinned, "list.unreadDot" to R.string.icon_list_unread, "list.muted" to R.string.icon_list_muted,
    )),
    IconGroup(R.string.icons_chat_status, listOf(
        "chatStatus.online" to R.string.icon_status_online, "chatStatus.away" to R.string.icon_status_away, "chatStatus.busy" to R.string.icon_status_busy,
        "chatStatus.dnd" to R.string.icon_status_dnd, "chatStatus.qme" to R.string.icon_status_qme, "chatStatus.listening" to R.string.icon_status_listening,
        "chatStatus.typing" to R.string.icon_status_typing, "chatStatus.other" to R.string.icon_status_other,
    ), HostApp.QQ),
    IconGroup(R.string.icons_input, listOf(
        "input.voice" to R.string.icon_input_voice, "input.album" to R.string.icon_input_album, "input.camera" to R.string.icon_input_camera,
        "input.redPacket" to R.string.icon_input_red, "input.emoji" to R.string.icon_input_emoji, "input.more" to R.string.icon_input_more,
        "input.send" to R.string.icon_input_send, "input.panel" to R.string.icon_input_panel,
        "chatTips.unread" to R.string.icon_tip_unread, "chatTips.newMessage" to R.string.icon_tip_new,
    )),
    IconGroup(R.string.icons_drawer, listOf(
        "drawer.settings" to R.string.icon_drawer_settings, "drawer.help" to R.string.icon_drawer_help, "drawer.groups" to R.string.icon_drawer_groups,
        "drawer.wallet" to R.string.icon_drawer_wallet, "drawer.files" to R.string.icon_drawer_files, "drawer.favorites" to R.string.icon_drawer_favorites,
        "drawer.scan" to R.string.icon_drawer_scan, "drawer.checkIn" to R.string.icon_drawer_checkin, "drawer.checkedIn" to R.string.icon_drawer_checkedin,
        "drawer.avatarFrame" to R.string.icon_avatar_frame, "drawer.back" to R.string.icon_back,
    ), HostApp.QQ),
    IconGroup(R.string.icons_contacts, listOf(
        "contacts.newFriend" to R.string.icon_contacts_new, "contacts.groupNotice" to R.string.icon_contacts_notice, "contacts.arrow" to R.string.icon_arrow,
    )),
    IconGroup(R.string.icons_other, listOf(
        "settings.arrow" to R.string.icon_settings_arrow, "settings.avatarFrame" to R.string.icon_settings_frame,
        "secondary.left" to R.string.icon_secondary_left, "secondary.right" to R.string.icon_secondary_right, "dialog.close" to R.string.icon_dialog_close,
    )),
)

@Composable
fun IconsPanel(ctx: PanelContext) = PanelColumn {
    Text(stringResource(R.string.icons_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Space.xxs))
    IconGroups.filter { it.app == null || it.app == ctx.app }.forEachIndexed { gi, group ->
        Collapsible(stringResource(group.title), group.keys.size, initiallyOpen = gi == 0) {
            group.keys.forEachIndexed { i, (key, label) ->
                if (i > 0) Divider(inset = 0.dp)
                val path = "icons.$key"
                val v = ctx.value(path)
                val current = v.asString() ?: (v as? JsonObject)?.let { it["normal"].asString() }
                AssetRow(
                    stringResource(label),
                    current,
                    onPick = { ctx.pickAsset(UserAssetKind.IMAGE) { p -> ctx.set(path, json(p)) } },
                    onClear = { ctx.reset(path) },
                    overridden = ctx.overridden(path),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Layout and decorations

@Composable
fun LayoutPanel(ctx: PanelContext) = PanelColumn {
    Text(stringResource(R.string.layout_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Space.xxs))
    ControlGroup(stringResource(R.string.surface_main)) {
        SliderRow(stringResource(R.string.layout_header), ctx.float("layout.main.headerHeight", 0f), 0f..320f, { ctx.set("layout.main.headerHeight", json(it.toInt()), "l-mh") }, overridden = ctx.overridden("layout.main.headerHeight"), onReset = { ctx.reset("layout.main.headerHeight") })
        SliderRow(stringResource(R.string.layout_inset), ctx.float("layout.main.listInset", 0f), 0f..24f, { ctx.set("layout.main.listInset", json(it.toInt()), "l-mi") }, overridden = ctx.overridden("layout.main.listInset"), onReset = { ctx.reset("layout.main.listInset") })
        SliderRow(stringResource(R.string.layout_offset), ctx.float("layout.main.listOffset", 0f), -48f..48f, { ctx.set("layout.main.listOffset", json(it.toInt()), "l-mo") })
    }
    ControlGroup(stringResource(R.string.surface_chat)) {
        SliderRow(stringResource(R.string.layout_header), ctx.float("layout.chat.headerHeight", 0f), 0f..320f, { ctx.set("layout.chat.headerHeight", json(it.toInt()), "l-ch") })
    }
    if (ctx.app == HostApp.QQ) {
        ControlGroup(stringResource(R.string.page_drawer)) {
            SliderRow(stringResource(R.string.layout_header), ctx.float("layout.drawer.headerHeight", 0f), 0f..320f, { ctx.set("layout.drawer.headerHeight", json(it.toInt()), "l-dh") })
        }
    }
    listOf("main" to R.string.surface_main, "chat" to R.string.surface_chat, "drawer" to R.string.page_drawer)
        .filter { it.first != "drawer" || ctx.app == HostApp.QQ }
        .forEach { (surface, label) ->
            val list = (ctx.value("decorations.$surface") as? JsonArray).orEmpty()
            val first = list.firstOrNull() as? JsonObject
            ControlGroup(stringResource(R.string.decor_group, stringResource(label))) {
                AssetRow(
                    stringResource(R.string.decor_image),
                    first?.get("src").asString(),
                    onPick = {
                        ctx.pickAsset(UserAssetKind.IMAGE) { p ->
                            val base = first ?: jsonObject("anchor" to json("top"), "height" to json(120), "scale" to json("crop"), "layer" to json("back"))
                            ctx.set("decorations.$surface", JsonArray(listOf(JsonObject(base + ("src" to json(p)))) + list.drop(1)))
                        }
                    },
                    onClear = { ctx.set("decorations.$surface", JsonArray(list.drop(1))) },
                    overridden = ctx.overridden("decorations.$surface"),
                )
                if (first != null) {
                    fun update(key: String, v: kotlinx.serialization.json.JsonElement, gesture: String? = null) =
                        ctx.set("decorations.$surface", JsonArray(listOf(JsonObject(first + (key to v))) + list.drop(1)), gesture)
                    SegmentedRow(
                        stringResource(R.string.decor_anchor),
                        listOf(Choice("top", stringResource(R.string.anchor_top)), Choice("bottom", stringResource(R.string.anchor_bottom)), Choice("top-right", stringResource(R.string.anchor_top_right)), Choice("bottom-right", stringResource(R.string.anchor_bottom_right))),
                        first["anchor"].asString() ?: "top",
                        { update("anchor", json(it)) },
                    )
                    SliderRow(stringResource(R.string.decor_height), first["height"].asFloat() ?: 120f, 24f..320f, { update("height", json(it.toInt()), "deco-h-$surface") })
                    SegmentedRow(
                        stringResource(R.string.decor_layer),
                        listOf(Choice("back", stringResource(R.string.decor_back)), Choice("front", stringResource(R.string.decor_front))),
                        first["layer"].asString() ?: "back",
                        { update("layer", json(it)) },
                    )
                    SwitchRow(stringResource(R.string.decor_fade), first["fadeOnScroll"].asBool() ?: false, { update("fadeOnScroll", json(it)) })
                }
            }
        }
}

// ---------------------------------------------------------------------------------------------
// Pages: splash, chat details, drawer, dialog, keyword backgrounds

@Composable
fun PagesPanel(ctx: PanelContext) = PanelColumn {
    Collapsible(stringResource(R.string.pages_chat), 9, initiallyOpen = true) {
        ColorField(ctx, stringResource(R.string.pages_chat_title), "components.chatTitle.textColor", Color.Black)
        ColorField(ctx, stringResource(R.string.pages_nickname), "components.chatTitle.nickname", Color.Black)
        ColorField(ctx, stringResource(R.string.pages_nickname_extra), "components.chatTitle.nicknameExtra", Color.Gray)
        ImageField(ctx, stringResource(R.string.pages_tip_bg), "components.chatTips.unread.background", UserAssetKind.NINE_PATCH)
        ColorField(ctx, stringResource(R.string.pages_tip_text), "components.chatTips.unread.textColor", Color.Black)
        ColorField(ctx, stringResource(R.string.pages_message_menu), "components.messageMenu.background", Color.White)
        ImageField(ctx, stringResource(R.string.pages_input_field), "components.inputField.background", UserAssetKind.NINE_PATCH)
        ColorField(ctx, stringResource(R.string.pages_input_hint_color), "components.inputField.hintColor", Color.Gray)
        TextValueField(ctx, stringResource(R.string.pages_input_hint), "components.inputField.hintText", stringResource(R.string.pages_input_hint_placeholder))
    }
    Collapsible(stringResource(R.string.pages_special), 1) {
        val specials = (ctx.value("surfaces.chat.special") as? JsonArray).orEmpty()
        val first = specials.firstOrNull() as? JsonObject
        KeywordsField(
            label = stringResource(R.string.pages_special_keywords),
            placeholder = stringResource(R.string.pages_special_placeholder),
            words = first?.get("keywords").asStringList(),
            onChange = { words ->
                val base = first ?: jsonObject("match" to json("contains"), "duration" to json(0), "scope" to json("input"))
                ctx.set("surfaces.chat.special", JsonArray(listOf(JsonObject(base + ("keywords" to jsonArray(words)))) + specials.drop(1)), "special-words")
            },
        )
        if (first != null) {
            fun update(key: String, v: kotlinx.serialization.json.JsonElement) =
                ctx.set("surfaces.chat.special", JsonArray(listOf(JsonObject(first + (key to v))) + specials.drop(1)))
            SegmentedRow(
                stringResource(R.string.pages_special_scope),
                listOf(
                    Choice("input", stringResource(R.string.special_scope_input)), Choice("received", stringResource(R.string.special_scope_received)),
                    Choice("sent", stringResource(R.string.special_scope_sent)), Choice("any", stringResource(R.string.special_scope_any)),
                ),
                first["scope"].asString() ?: "any",
                { update("scope", json(it)) },
            )
            SwitchRow(stringResource(R.string.pages_special_case), first["caseSensitive"].asBool() ?: false, { update("caseSensitive", json(it)) })
        }
        Text(stringResource(R.string.pages_special_hint), style = MaterialTheme.typography.bodySmall)
        AssetRow(
            stringResource(R.string.pages_special_bg),
            first?.get("background").asString(),
            onPick = {
                ctx.pickAsset(UserAssetKind.IMAGE) { p ->
                    val words = first?.get("keywords")
                    val entry = JsonObject((first ?: jsonObject("match" to json("contains"), "duration" to json(0), "scope" to json("input"))) + ("keywords" to (words ?: jsonArray(emptyList()))) + ("background" to json(p)))
                    ctx.set("surfaces.chat.special", JsonArray(listOf(entry) + specials.drop(1)))
                }
            },
            onClear = { ctx.set("surfaces.chat.special", JsonArray(emptyList())) },
        )
    }
    Collapsible(stringResource(R.string.pages_splash), 3) {
        ImageField(ctx, stringResource(R.string.pages_splash_bg), "surfaces.splash.background")
        ImageField(ctx, stringResource(R.string.pages_splash_logo), "surfaces.splash.logo")
        ImageField(ctx, stringResource(R.string.pages_splash_login), "surfaces.splash.loginButton")
    }
    if (ctx.app == HostApp.QQ) {
        Collapsible(stringResource(R.string.page_drawer), 4) {
            ImageField(ctx, stringResource(R.string.pages_drawer_card), "components.drawerPanel.profileCard", UserAssetKind.NINE_PATCH)
            ImageField(ctx, stringResource(R.string.pages_drawer_bottom), "components.drawerPanel.bottomBar", UserAssetKind.NINE_PATCH)
            ColorField(ctx, stringResource(R.string.pages_drawer_menu_text), "components.drawerPanel.menuTextColor", Color.Black)
            ColorField(ctx, stringResource(R.string.pages_drawer_name_text), "components.drawerPanel.nameTextColor", Color.Black)
        }
    }
    Collapsible(stringResource(R.string.pages_contacts), 3) {
        ColorField(ctx, stringResource(R.string.pages_contacts_text), "components.contacts.itemTextColor", Color.Black)
        ImageField(ctx, stringResource(R.string.pages_contacts_card), "components.contacts.topCard.background", UserAssetKind.NINE_PATCH)
        ColorField(ctx, stringResource(R.string.pages_contacts_card_text), "components.contacts.topCard.textColor", Color.Black)
    }
    Collapsible(stringResource(R.string.pages_secondary), 2) {
        ImageField(ctx, stringResource(R.string.pages_secondary_item), "components.secondary.itemBackground", UserAssetKind.NINE_PATCH)
        ImageField(ctx, stringResource(R.string.pages_settings_item), "components.settingsPage.itemBackground", UserAssetKind.NINE_PATCH)
    }
    Collapsible(stringResource(R.string.pages_dialog), 6) {
        ImageField(ctx, stringResource(R.string.pages_dialog_bg), "components.dialog.background", UserAssetKind.NINE_PATCH)
        ImageField(ctx, stringResource(R.string.pages_dialog_button), "components.dialog.button", UserAssetKind.NINE_PATCH)
        ImageField(ctx, stringResource(R.string.pages_dialog_divider), "components.dialog.divider", UserAssetKind.NINE_PATCH)
        ColorField(ctx, stringResource(R.string.pages_dialog_title), "components.dialog.titleColor", Color.Black)
        ColorField(ctx, stringResource(R.string.pages_dialog_content), "components.dialog.contentColor", Color.Black)
        ColorField(ctx, stringResource(R.string.pages_dialog_button_text), "components.dialog.buttonTextColor", Color.Black)
    }
}
