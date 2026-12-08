package io.github.kazewwk.kmeext.kmeer

/** Source IDs and destinations from docs/research/kmeer-slots.md. */
internal object KmeerSlots {
    enum class Kind { IMAGE, FILL, COLOR, TEXT, DP, ICON, CUSTOM, OMIT }
    data class Rule(val kind: Kind, val path: String, val reason: String = "")

    val backgrounds = mapOf("home" to "main", "chat" to "chat", "side" to "drawer", "other" to "other")
    val modules = mapOf(
        "rabbit" to "usagi", "flower" to "hana", "sweet" to "amai", "tea" to "ocha",
        "flan" to "scarlet", "ccon" to "breeze", "ling" to "rrine",
    )

    fun module(host: String?): String? {
        val name = host?.trim()?.lowercase().orEmpty()
        return if (name.isEmpty()) "usagi" else modules[name] ?: name.takeIf { it in modules.values }
    }

    fun baseId(host: String?): String = "kmeer.compat.${module(host) ?: "usagi"}"

    fun nativeHost(host: String?): String? {
        val moduleId = host?.takeIf(String::isNotBlank)?.let(::module) ?: return null
        return modules.entries.firstOrNull { it.value == moduleId }?.key
    }


    fun rule(id: String): Rule? = rules[id] ?: when {
        id.startsWith('#') -> Rule(Kind.CUSTOM, "theme.json comments")
        id.startsWith("setting_item_ico_") && id.removePrefix("setting_item_ico_").matches(Regex("[a-z][a-z0-9_]{0,63}")) ->
            Rule(Kind.ICON, "settings.item.${id.removePrefix("setting_item_ico_")}")
        else -> null
    }

    data class Unmapped(val reason: String, val code: String)

    fun unmappedResource(id: String): Unmapped = when {
        id.startsWith("help_") -> Unmapped("Kmeer 管理器帮助与关于页面", "kmeer_management")
        id.startsWith("mod_") -> Unmapped("Kmeer 管理器的适配模块选择页", "kmeer_management")
        id.startsWith("theme_") -> Unmapped("Kmeer 管理器的主题列表、编辑或创建页面", "kmeer_management")
        id.startsWith("scan_") -> Unmapped("Kmeer 管理器的主题导入与安装扫描页", "kmeer_management")
        id.startsWith("lab_") || id in setOf("side_top_bg_lab", "side_top_ico_lab", "setting_item_ico_lab") ->
            Unmapped("Kmeer 管理器实验室入口或页面", "kmeer_management")
        id.startsWith("toast_") -> Unmapped("Kmeer 管理器提示浮窗的图标与插图", "kmeer_management")
        id in setOf("side_top_bg_mod", "side_top_ico_mod", "side_bottom_ico_mod") ->
            Unmapped("Kmeer 管理器模块选择入口", "kmeer_management")
        id in setOf("side_bottom_bg_downleft", "side_bottom_bg_downright") ->
            Unmapped("官方 QQ 抽屉与微信设置列表没有 Kmeer 抽屉底部左右双面板装饰区", "no_host_surface")
        else -> Unmapped("官方 QQ 与微信页面未发现与 $id 相对应的独立界面元素", "no_host_surface")
    }

    val foregrounds = mapOf(
        "home" to listOf("home_main_bg_2"),
        "side" to listOf("side_main_bg_2"),
    )

    val audioIds = listOf("ring_1", "ring_10000", "ring_10001", "ring_10002")

    val newSlotIds = setOf(
        "home_item_bg_top", "home_item_time_cutline", "home_msgbox_bg", "home_item_ico_untop",
        "home_msgbox_ico_unmsg", "home_search_bg_left", "home_search_bg_center", "home_search_bg_right",
        "home_top_ico_listopen", "home_top_ico_listclose", "home_bottom_ico_listopen",
        "chat_input_ico_menu_bg", "side_bar_fg_left", "side_bar_fg_right", "side_top_card_bg1", "side_top_card_bg2",
        "side_more_card_line", "side_slide_control_ico", "side_top_re_ico", "home_tab_ico_open",
        "side_top_bg_clock", "side_top_bg_scan", "side_top_bg_set",
        "side_bottom_bg_qb", "side_bottom_bg_qun", "side_bottom_bg_sc", "side_bottom_bg_wj", "side_bottom_bg_help",
        "side_bottom_ico_qbr", "side_bottom_ico_qunr", "side_bottom_ico_scr", "side_bottom_ico_wjr", "side_bottom_ico_helpr",
    )

    val rules = buildMap {
        fun add(kind: Kind, vararg slots: Pair<String, String>) {
            for ((id, path) in slots) check(put(id, Rule(kind, path)) == null) { "Duplicate Kmeer slot $id" }
        }
        fun icons(prefix: String, group: String, vararg keys: Pair<String, String>) {
            for ((id, key) in keys) add(Kind.ICON, "$prefix$id" to "$group.$key")
        }

        add(Kind.CUSTOM, "h_fold" to "layout.main.foldedByDefault")
        for ((prefix, surface) in backgrounds) {
            val background = "surfaces.$surface.background"
            add(Kind.CUSTOM, "${prefix}_main_bg_1" to background, "${prefix}_main_bg_1.mode" to "$background.scale")
            if (prefix != "other") {
                add(Kind.CUSTOM, "${prefix}_anim_bg" to background, "${prefix}_anim_bg.mode" to "$background.scale",
                    "${prefix}_anim_bg_vol" to "$background.volume", "${prefix}_float_img" to "effects.particles")
            }
        }

        add(Kind.CUSTOM,
            "chat_main_bg_sp" to "surfaces.chat.special", "chat_main_bg_sp.mode" to "surfaces.chat.special",
            "chat_sp_bg_key" to "surfaces.chat.special", "home_layout_mode" to "layout.main.headerHeight",
            "side_layout_mode" to "layout.drawer.preset", "other_bar_font_color" to "surfaces.other.statusBar.icons",
            "home_top_bg_card" to "decorations.main", "home_top_card_bg" to "decorations.main",
            "home_card_bg" to "decorations.main", "home_card_fg" to "decorations.main",
            "home_head_fg" to "decorations.main", "side_top_bg_card" to "decorations.drawer",
            "chat_card_fg" to "decorations.chat", "chat_main_fg_1" to "decorations.chat",
            "side_head_fg" to "decorations.drawer",
            "home_tab_ico_open" to "components.tabBar.style",
        )
        for ((prefix, ids) in foregrounds) for (id in ids) {
            add(Kind.CUSTOM, id to "surfaces.${backgrounds.getValue(prefix)}.background.layers")
        }
        for (prefix in backgrounds.keys) add(Kind.CUSTOM, "blur_bg_$prefix" to "surfaces.${backgrounds.getValue(prefix)}.background")
        for (id in audioIds) add(Kind.CUSTOM, id to "effects.audio.ring.${id.substringAfter('_')}")
        for (n in 1..5) add(Kind.CUSTOM, "float_heart_$n" to "effects.touch.burst")
        for (page in listOf("home", "chat")) for (edge in listOf("top", "bottom")) {
            val slot = if (edge == "top") "listTopFade" else "listBottomFade"
            add(Kind.CUSTOM, "fad_${page}_$edge" to "layout.${backgrounds.getValue(page)}.$slot")
        }
        add(Kind.CUSTOM, "chat_card_bg" to "decorations.chat", "chat_bar_font_color" to "surfaces.chat.statusBar.icons",
            "auto_9_patch" to "components.bubble", "cb_show" to "surfaces.chat.specialEnabled",
            "is_on_spbg_mode" to "surfaces.chat.specialEnabled", "is_ex_spbg_mode" to "surfaces.chat.special",
            "cut_size" to "layout.main.collapsedListHeight", "hide_my_head" to "layout.chat.selfAvatarVisible",
            "hide_you_head" to "layout.chat.peerAvatarVisible", "cx_show" to "icons.input.camera",
            "header_clip_top" to "layout.main.headerClipTop", "home_top_menu_at_right" to "layout.main.menuAtRight",
            "home_top_height" to "layout.main.headerHeight", "chat_top_height" to "layout.chat.headerHeight")
        for (suffix in listOf("f", "s", "l", "fl", "b")) add(Kind.CUSTOM, "top_h_size_$suffix" to "layout")
        for (edge in listOf("left", "top", "right", "bottom")) add(Kind.CUSTOM, "bubble_margin_$edge" to "components.bubble")
        add(Kind.DP,
            "home_lr_margin" to "layout.main.listInset",
            "flan_home_list_h_fix" to "layout.main.listOffset", "ccon_home_list_h_fix" to "layout.main.listOffset",
        )
        add(Kind.IMAGE,
            "splash_logo_ico" to "surfaces.splash.logo", "splash_login_ico" to "surfaces.splash.loginButton",
            "bubble" to "components.bubble.peer.image", "bubble_my" to "components.bubble.self.image",
            "bubble_press" to "components.bubble.peer.pressedImage", "bubble_my_press" to "components.bubble.self.pressedImage",
        )
        add(Kind.COLOR,
            "other_bar_color" to "surfaces.other.statusBar.color", "other_float_bg" to "surfaces.other.statusBar.color",
            "home_pop_menu_textcolor" to "components.popupMenu.textColor",
            "home_item_title_textcolor" to "components.listItem.titleColor", "home_item_time_textcolor" to "components.listItem.timeColor",
            "home_item_content_textcolor" to "components.listItem.contentColor", "home_item_excontent_textcolor" to "components.listItem.extraColor",
            "home_item_tipsbg_sl" to "components.listItem.badge.color", "home_item_tipsbg_ql" to "components.listItem.badge.mutedColor",
            "home_item_tipstextcolor_sl" to "components.listItem.badge.textColor",
            "home_item_tipstextcolor_ql" to "components.listItem.badge.mutedTextColor",
            "home_item_topico_textcolor" to "components.listItem.tag.textColor",
            "chat_title_text_color" to "components.chatTitle.textColor", "nick_text_color" to "components.chatTitle.nickname",
            "ex_nick_text_color" to "components.chatTitle.linkColor",
            "chat_unmsg_bg_textcolor" to "components.chatTips.unread.textColor",
            "chat_unmsg_text_color" to "components.chatTips.unread.textColor",
            "chat_newmsg_bg_textcolor" to "components.chatTips.newMessage.textColor",
            "bubble_text_color" to "components.bubble.peer.textColor", "bubble_text_color_my" to "components.bubble.self.textColor",
            "chat_edit_text_color" to "components.inputField.textColor", "chat_edit_hint_text_color" to "components.inputField.hintColor",
            "side_menu_text_color" to "components.drawerPanel.menuTextColor", "side_name_text_color" to "components.drawerPanel.nameTextColor",
            "side_sign_text_color" to "components.drawerPanel.signatureTextColor",
            "side_top_card_textcolor" to "components.drawerPanel.illustrationLabel.textColor",
            "side_more_menu_textcolor" to "components.drawerPanel.sectionTitleColor",
            "lxr_item_textcolor" to "components.contacts.itemTextColor", "lxr_top_item_textcolor" to "components.contacts.topCard.textColor",
            "dialog_button_textcolor" to "components.dialog.buttonTextColor",
            "dialog_title_textcolor" to "components.dialog.titleColor", "dialog_content_textcolor" to "components.dialog.contentColor",
        )
        add(Kind.TEXT, "home_item_topico_text" to "components.listItem.tag.text", "chat_edit_hint_text" to "components.inputField.hintText")
        add(Kind.FILL,
            "splash_main_bg" to "surfaces.splash.background",
            "home_pop_menu_bg" to "components.popupMenu.background",
            "home_item_time_bg" to "components.listItem.timeBackground", "home_item_topico_bg" to "components.listItem.tag.background",
            "chat_titlebar_bg" to "components.titleBar.background", "chat_title_bg" to "components.titleBar.background",
            "chat_unmsg_bg" to "components.chatTips.unread.background", "chat_newmsg_bg" to "components.chatTips.newMessage.background",
            "chat_menu_list_bg" to "components.messageMenu.background", "chat_morepanel_bg" to "components.morePanel.background",
            "chat_input_bg" to "components.inputBar.background", "chat_edit_bg" to "components.inputField.background",
            "side_menu_bg_top" to "components.drawerPanel.profileCard", "side_bottom_bg_menu" to "components.drawerPanel.bottomBar",
            "lxr_top_bg_item" to "components.contacts.topCard.background", "qzs_item_bg" to "components.secondary.itemBackground",
            "setting_item_bg" to "components.settingsPage.itemBackground",
            "dialog_bg" to "components.dialog.background", "dialog_line" to "components.dialog.divider",
            "home_tab_bg" to "components.tabBar.background",
            "home_item_bg_untop" to "components.listItem.card.background",
            "home_item_bg_top" to "components.listItem.pinnedBackground",
            "home_item_time_cutline" to "components.listItem.timeDivider",
            "home_msgbox_bg" to "components.listItem.messageBoxBackground",
            "home_search_bg_left" to "components.searchBar.left",
            "home_search_bg_center" to "components.searchBar.center",
            "home_search_bg_right" to "components.searchBar.right",
            "chat_input_ico_menu_bg" to "components.inputBar.buttonsBackground",
            "side_bar_fg_left" to "components.drawerPanel.foregroundStart",
            "side_bar_fg_right" to "components.drawerPanel.foregroundEnd",
            "side_top_card_bg1" to "components.drawerPanel.profileCardTop",
            "side_top_card_bg2" to "components.drawerPanel.profileCardBottom",
            "side_more_card_line" to "components.drawerPanel.menuDivider",
            "side_top_bg_clock" to "components.drawerPanel.actions.checkIn.background",
            "side_top_bg_lab" to "components.drawerPanel.actions.lab.background",
            "side_top_bg_mod" to "components.drawerPanel.actions.mod.background",
            "side_top_bg_scan" to "components.drawerPanel.actions.scan.background",
            "side_top_bg_set" to "components.drawerPanel.actions.settings.background",
            "home_tab_bg_ccon" to "components.tabBar.background",
            "home_topmenu_bg_ccon" to "components.popupMenu.background",
            "side_bar_bg_top" to "components.drawerPanel.profileCard",
            "chat_input_card_bg" to "components.inputBar.background",
            "chat_title0_bg" to "components.titleBar.background",
        )
        for ((suffix, action) in mapOf("qb" to "wallet", "qun" to "groups", "sc" to "favorites", "wj" to "files", "help" to "help")) {
            add(Kind.FILL, "side_bottom_bg_$suffix" to "components.drawerPanel.actions.$action.background")
            add(Kind.ICON, "side_bottom_ico_${suffix}r" to "drawer.${action}Arrow")
        }
        for ((source, action) in mapOf("sc" to "delete", "wd" to "markUnread", "zd" to "pin")) {
            add(Kind.FILL, "home_item_menu${source}_bg" to "components.listItem.swipe.$action.background")
            add(Kind.COLOR, "home_item_menu${source}_textcolor" to "components.listItem.swipe.$action.textColor")
        }
        for (i in 0..2) add(Kind.CUSTOM, "side_menu_bg_$i" to "components.drawerPanel.menuBackgrounds.$i")
        add(Kind.TEXT, "side_top_card_text1" to "components.drawerPanel.illustrationCaption",
            "side_top_card_text2" to "components.drawerPanel.alternateIllustrationCaption",
            "side_more_menu_text" to "components.drawerPanel.sectionTitle")
        add(Kind.FILL,
            "side_top_card_textbg" to "components.drawerPanel.illustrationLabel.background",
            "side_menu_assist_bg" to "components.drawerPanel.menuBacking",
            "side_name_bg" to "components.drawerPanel.profileCard",
            "side_center_bg_menu" to "components.drawerPanel.menuCardBackground",
            "side_bottom_bg_up" to "components.drawerPanel.lowerPanelBackground",
            "side_bottom_bg_downleft" to "components.drawerPanel.footerLeftBackground",
            "side_bottom_bg_downright" to "components.drawerPanel.footerRightBackground",
        )
        for (i in 1..3) add(Kind.CUSTOM,
            "side_card_bg_$i" to "components.drawerPanel.menuBackgrounds.${i - 1}",
            "side_bar_card_$i" to "components.drawerPanel.menuBackgrounds.${i - 1}")
        for (i in 1..4) add(Kind.FILL, "dialog_button_$i" to "components.dialog.buttons.${i - 1}")

        icons("home_top_ico_", "titleBar", "logo" to "logo", "search" to "search", "user" to "user")
        icons("home_", "homeHeader", "msgbox_ico" to "messageBox", "msgbox_ico_unmsg" to "messageBoxUnread",
            "menubtn_ico" to "fold")
        add(Kind.COLOR, "home_search_textcolor" to "tokens.color.qqHomeSearch",
            "home_time_greet_text_color" to "tokens.color.qqHomeGreeting",
            "home_name_text_color" to "tokens.color.qqHomeName")
        add(Kind.TEXT, "home_search_text" to "layout.main.kmeerSearchText")
        icons("home_tab_ico_", "tab", "xx" to "message", "lxr" to "contacts", "kj" to "discover")
        icons("home_popmenu_ico_", "popup", "scan" to "scan")
        icons("home_popmenu_ico_", "tab", "open" to "expandFlan", "xx" to "flanMessage",
            "lxr" to "flanContacts", "kj" to "flanDiscover", "mod" to "flanModule", "set" to "flanSettings")
        add(Kind.CUSTOM, "home_tab_bg_sweet" to "components.tabBar")
        icons("home_", "list", "item_ico_top" to "pinned",
            "item_ico_untop" to "unpinned", "top_ico_listopen" to "expand", "top_ico_listclose" to "collapse",
            "bottom_ico_listopen" to "expandBottom")
        icons("chat_titlebar_ico_", "titleBar", "back" to "back", "backun" to "backUnread", "menu" to "menu")
        icons("chat_titlebar_ico_type", "chatStatus", "zx" to "online", "ys" to "away", "tg" to "listening",
            "wr" to "dnd", "qw" to "qme", "sr" to "typing", "qt" to "other")
        icons("chat_", "chatTips", "unmsg_ico" to "unread", "newmsg_ico" to "newMessage")
        icons("chat_input_ico_", "input", "menuyy" to "voice", "menuxc" to "album", "menuxj" to "camera",
            "menuhb" to "redPacket", "menubq" to "emoji", "menugd" to "more", "menuon" to "panel",
            "send" to "send.normal", "sendun" to "send.disabled")
        icons("chat_panel_ico_", "panel", "yy" to "voiceCall", "sp" to "videoCall", "wj" to "file", "sc" to "favorites",
            "ty" to "graffiti", "pm" to "shareScreen", "sq" to "request", "kt" to "doodle",
            "zz" to "transfer", "wz" to "location")
        icons("side_top_ico_", "drawer", "back" to "back",
            "clockin" to "checkedIn", "clockun" to "checkIn")
        icons("side_bottom_ico_", "drawer", "set" to "settings", "help" to "help",
            "qun" to "groups", "qb" to "wallet", "wj" to "files", "sc" to "favorites", "scan" to "scan")
        icons("lxr_top_ico_", "contacts", "newfriend" to "newFriend", "hidelxr" to "groupNotice", "right" to "arrow")
        icons("qzs_top_ico_", "secondary", "left" to "left", "right" to "right")
        icons("setting_top_ico_", "settings", "left" to "arrow")
        icons("setting_item_ico_", "settings.item", "right" to "arrow", "set" to "settings", "help" to "help",
            "lab" to "lab", "qrcode" to "qrCode")
        add(Kind.ICON,
            "home_head_ico_frame" to "homeHeader.avatarFrame",
            "side_top_ico_headbg" to "drawer.avatarFrame",
            "side_bottom_ico_headbg" to "drawer.footerAvatarFrame",
            "setting_top_ico_headbg" to "settings.avatarFrame",
        )
        add(Kind.ICON, "dialog_close" to "dialog.close",
            "home_tab_ico_search" to "titleBar.search",
            "side_top_ico_set" to "drawer.settings", "side_top_ico_scan" to "drawer.scan",
            "side_top_re_ico" to "drawer.refresh", "side_slide_control_ico" to "drawer.expand",
            "side_top_ico_lab" to "drawer.lab", "side_bottom_ico_mod" to "drawer.mod",
            "side_top_ico_mod" to "drawer.modTop",
            "side_more_menu_ico" to "drawer.section")

        for (key in listOf("lab_top_bg_edit", "lab_top_ico_logo", "setting_item_ico_lab")) {
            put(key, Rule(Kind.OMIT, "", "Kmeer-only entry or page"))
        }
        put("tao_zi", Rule(Kind.OMIT, "", "Kmeer lookup cache, not a theme media asset"))
    }
}
