package io.github.kazewwk.kmeext.theme.model

internal fun components(n: ModelNode) = Components(
    titleBar = n["titleBar"].obj {
        TitleBarStyle(this["background"].background(), this["textColor"].colors(), this["iconTint"].tint(),
            this["divider"].divider(), this["linkColor"].colors())
    },
    tabBar = n["tabBar"].obj(::tabBar),
    inputBar = n["inputBar"].obj(::inputBar),
    bubble = n["bubble"].obj {
        BubbleSetStyle(this["self"].obj(::bubble), this["peer"].obj(::bubble), this["applyTo"].strings(BubbleSetStyle.APPLY_TARGETS))
    },
    avatar = n["avatar"].obj(::avatar),
    listItem = n["listItem"].obj(::listItem),
    card = n["card"].obj { CardStyle(this["background"].background(), this["radius"].float()) },
    dialog = n["dialog"].obj(::dialog),
    badge = n["badge"].obj(::badge),
    statusBar = n["statusBar"].obj(::systemBar),
    navBar = n["navBar"].obj(::systemBar),
    popupMenu = n["popupMenu"].obj(::visual),
    chatTitle = n["chatTitle"].obj {
        ChatTitleStyle(this["textColor"].colors(), this["nickname"].colors(), this["nicknameExtra"].colors(),
            this["linkColor"].colors())
    },
    chatTips = n["chatTips"].obj { ChatTipsStyle(this["unread"].obj(::visual), this["newMessage"].obj(::visual)) },
    messageMenu = n["messageMenu"].obj(::visual),
    morePanel = n["morePanel"].obj(::visual),
    inputField = n["inputField"].obj {
        InputFieldStyle(this["background"].background(), this["textColor"].colors(), this["hintColor"].colors(), this["hintText"].localized())
    },
    contacts = n["contacts"].obj { ContactsStyle(this["itemTextColor"].colors(), this["topCard"].obj(::visual)) },
    drawerPanel = n["drawerPanel"].obj {
        DrawerPanelStyle(
            profileCard = this["profileCard"].background(),
            menuBackgrounds = this["menuBackgrounds"].items().orEmpty().map { it.background() },
            menuTextColor = this["menuTextColor"].colors(),
            nameTextColor = this["nameTextColor"].colors(),
            bottomBar = this["bottomBar"].background(),
            foregroundStart = this["foregroundStart"].background(),
            foregroundEnd = this["foregroundEnd"].background(),
            profileCardTop = this["profileCardTop"].background(),
            profileCardBottom = this["profileCardBottom"].background(),
            menuDivider = this["menuDivider"].background(),
            menuCardBackground = this["menuCardBackground"].background(),
            lowerPanelBackground = this["lowerPanelBackground"].background(),
            footerLeftBackground = this["footerLeftBackground"].background(),
            footerRightBackground = this["footerRightBackground"].background(),
            actions = this["actions"].mapValuesNotNull { it.obj(::visual) },
            signatureTextColor = this["signatureTextColor"].colors(),
            illustrationCaption = this["illustrationCaption"].text(),
            alternateIllustrationCaption = this["alternateIllustrationCaption"].text(),
            illustrationLabel = this["illustrationLabel"].obj(::visual),
            sectionTitle = this["sectionTitle"].text(),
            sectionTitleColor = this["sectionTitleColor"].colors(),
            menuBacking = this["menuBacking"].background(),
        )
    },
    settingsPage = n["settingsPage"].obj(::itemPage),
    secondary = n["secondary"].obj(::itemPage),
    searchBar = n["searchBar"].obj {
        SearchBarStyle(this["left"].background(), this["center"].background(), this["right"].background())
    },
)

private fun ModelNode.tint(): Tint? {
    if (value.asStringOrNull() == "none") return Tint.None
    return colors()?.let(Tint::Color)
}

private fun ModelNode.divider(): Divider? {
    val el = value ?: return null
    return when (el.toString()) {
        "true" -> Divider(true)
        "false" -> Divider(false)
        else -> colors()?.let { Divider(true, it) }
    }
}

private fun tabBar(n: ModelNode): TabBarStyle {
    val icons = n["icons"].entries().mapNotNull { (key, node) ->
        val icon = TabIcon.entries.firstOrNull { it.key == key }
        if (icon == null) {
            node.warn("未知的底栏图标键 $key")
            null
        } else node.assets()?.let { icon to it }
    }.toMap()
    return TabBarStyle(
        background = n["background"].background(),
        style = n["style"].choice(TabBarStyleKind.entries, TabBarStyleKind::key),
        radius = n["radius"].float(),
        margin = n["margin"].insets(),
        labelColor = n["labelColor"].colors(),
        icons = icons,
        iconTint = n["iconTint"].tint(),
    )
}

private fun inputBar(n: ModelNode) = InputBarStyle(
    background = n["background"].background(),
    fieldBackground = n["fieldBackground"].background(),
    fieldRadius = n["fieldRadius"].float(),
    textColor = n["textColor"].colors(),
    hintColor = n["hintColor"].colors(),
    iconTint = n["iconTint"].tint(),
    buttonsBackground = n["buttonsBackground"].background(),
    sendButton = n["sendButton"].obj { SendButtonStyle(this["background"].background(), this["textColor"].colors()) },
)

private fun bubble(n: ModelNode): BubbleStyle {
    val insets = n["insets"].insets()
    val autoNinePatch = n["autoNinePatch"].bool() ?: false
    fun valid(asset: AssetRef?): AssetRef? {
        if (asset == null) return null
        if (autoNinePatch) return asset.copy(preferred = AssetTier.QHD)
        if (insets != null || asset.paths.all { it.endsWith(".9.png", ignoreCase = true) }) return asset
        return asset.copy(
            hd = asset.hd?.takeIf { it.endsWith(".9.png", ignoreCase = true) },
            fhd = asset.fhd?.takeIf { it.endsWith(".9.png", ignoreCase = true) },
            qhd = asset.qhd?.takeIf { it.endsWith(".9.png", ignoreCase = true) },
        ).takeIf { it.paths.isNotEmpty() }
    }
    val image = n["image"].states { node ->
        val asset = node.asset()
        val ninePatch = valid(asset)
        if (!autoNinePatch && asset != ninePatch) node.warn("普通气泡图片需要 insets，已忽略缺少 insets 的档位")
        ninePatch
    }
    val pressed = n["pressedImage"].asset()
    val pressedValid = valid(pressed)
    if (!autoNinePatch && pressed != pressedValid) n["pressedImage"].warn("普通气泡图片需要 insets，已忽略缺少 insets 的档位")
    return BubbleStyle(
        image = image,
        pressedImage = pressedValid,
        insets = insets,
        background = n["background"].background(),
        radius = n["radius"].float(),
        textColor = n["textColor"].colors(),
        linkColor = n["linkColor"].colors(),
        padding = n["padding"].insets(),
        maxWidthRatio = n["maxWidthRatio"].bounded(0f..1f),
        autoNinePatch = autoNinePatch,
        imageDim = n["imageDim"].bounded(0f..1f) ?: 0f,
        drawableInset = n["drawableInset"].insets(),
    )
}

private fun avatar(n: ModelNode) = AvatarStyle(
    shape = n["shape"].choice(AvatarShape.entries, AvatarShape::key),
    radius = n["radius"].float(),
    border = n["border"].obj {
        val width = this["width"].required().float() ?: return@obj null
        val color = this["color"].required().colors() ?: return@obj null
        Border(width, color)
    },
    frame = n["frame"].assets(),
    frameInset = n["frameInset"].float(),
)

private fun listItem(n: ModelNode) = ListItemStyle(
    background = n["background"].background(),
    pressedColor = n["pressedColor"].colors(),
    divider = n["divider"].divider(),
    titleColor = n["titleColor"].colors(),
    subtitleColor = n["subtitleColor"].colors(),
    card = n["card"].obj { ListCardStyle(this["background"].background(), this["inset"].insets()) },
    timeColor = n["timeColor"].colors(),
    timeBackground = n["timeBackground"].background(),
    contentColor = n["contentColor"].colors(),
    extraColor = n["extraColor"].colors(),
    badge = n["badge"].obj(::badge),
    tag = n["tag"].obj { TagStyle(this["text"].localized(), this["textColor"].colors(), this["background"].background()) },
    swipe = n["swipe"].obj { SwipeStyle(this["delete"].obj(::visual), this["markUnread"].obj(::visual), this["pin"].obj(::visual)) },
    pinnedBackground = n["pinnedBackground"].background(),
    timeDivider = n["timeDivider"].background(),
    messageBoxBackground = n["messageBoxBackground"].background(),
)

private fun dialog(n: ModelNode) = DialogStyle(
    background = n["background"].background(),
    radius = n["radius"].float(),
    divider = n["divider"].background(),
    titleColor = n["titleColor"].colors(),
    contentColor = n["contentColor"].colors(),
    buttonTextColor = n["buttonTextColor"].colors(),
    button = n["button"].background(),
    buttons = n["buttons"].items(DialogStyle.MAX_BUTTONS).orEmpty().map { it.background() },
)

private fun badge(n: ModelNode) =
    BadgeStyle(n["color"].colors(), n["textColor"].colors(), n["mutedColor"].colors(), n["mutedTextColor"].colors())

private fun visual(n: ModelNode) = VisualStyle(n["background"].background(), n["textColor"].colors())

private fun systemBar(n: ModelNode) =
    SystemBarStyle(n["style"].choice(BarStyle.entries, BarStyle::key), n["background"].background())

private fun itemPage(n: ModelNode) = ItemPageStyle(n["itemBackground"].background())
