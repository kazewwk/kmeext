package io.github.kazewwk.velum.ui.preview

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.KeyboardVoice
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kazewwk.velum.manager.api.HostApp
import io.github.kazewwk.velum.manager.api.PreviewAssets
import io.github.kazewwk.velum.render.Placement
import io.github.kazewwk.velum.render.ScaleMode
import io.github.kazewwk.velum.theme.model.Decoration
import io.github.kazewwk.velum.theme.model.GradientKind
import io.github.kazewwk.velum.theme.model.IconSpec
import io.github.kazewwk.velum.theme.model.ParticleEffect
import io.github.kazewwk.velum.theme.model.ParticleLayer as ThemeLayer
import io.github.kazewwk.velum.theme.model.ParticlePreset as ThemeParticle
import io.github.kazewwk.velum.theme.model.TabIcon
import io.github.kazewwk.velum.theme.model.VisualState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class PreviewPage { LIST, CHAT, CONTACTS, ME, DRAWER, SPLASH }

/** Text styles used inside the mock host screens; independent of the manager's own theme. */
private object MockText {
    val title = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    val name = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val body = TextStyle(fontSize = 12.sp)
    val bubble = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val tiny = TextStyle(fontSize = 10.sp)
}

/**
 * One host screen rendered from [style]. The layouts are generic chat-app structures that match
 * where QQ and WeChat place their bars, lists and bubbles; they are not copies of either client.
 */
@Composable
fun MockHostScreen(
    style: PreviewStyle,
    app: HostApp,
    page: PreviewPage,
    assets: PreviewAssets?,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    Box(modifier.clip(RoundedCornerShape(0.dp))) {
        Box(Modifier.fillMaxSize().background(style.canvasColor))
        FillLayer(style.pages[page] ?: style.background, assets, Modifier.fillMaxSize())
        val decorations = style.decorations[page.themeKey].orEmpty()
        val sprites = style.sprites.filter { it.surfaces.isEmpty() || page.themeKey in it.surfaces }
        decorations.filter { it.layer == ThemeLayer.BACK }.forEach { DecorationImage(it, assets) }
        sprites.filter { it.layer == ThemeLayer.BACK }.forEach { StaticSprites(it, assets) }
        if (style.particles != null && page != PreviewPage.ME && page != PreviewPage.SPLASH) {
            ParticleLayer(style.particles, style.particleCount, style.primary, Modifier.fillMaxSize(), animate)
        }
        when (page) {
            PreviewPage.LIST -> ListPage(style, app, assets)
            PreviewPage.CHAT -> ChatPage(style, app, assets)
            PreviewPage.CONTACTS -> ContactsPage(style, app, assets)
            PreviewPage.ME -> MePage(style, app, assets)
            PreviewPage.DRAWER -> DrawerPage(style, assets)
            PreviewPage.SPLASH -> SplashPage(style, assets)
        }
        decorations.filter { it.layer == ThemeLayer.FRONT }.forEach { DecorationImage(it, assets) }
        sprites.filter { it.layer == ThemeLayer.FRONT }.forEach { StaticSprites(it, assets) }
    }
}

// ---------------------------------------------------------------------------------------------
// Pages

@Composable
private fun BoxScope.ListPage(style: PreviewStyle, app: HostApp, assets: PreviewAssets?) {
    Column(Modifier.fillMaxSize()) {
        StatusBarMock(style.titleBar.content)
        TitleBar(style, assets, title = if (app == HostApp.WECHAT) "微信 (3)" else "消息", leading = app == HostApp.QQ, trailing = Icons.Outlined.Add)
        val inset = style.listInset.dp
        if (style.headerHeight > 0f) {
            Box(
                Modifier.padding(horizontal = inset + 2.dp, vertical = 4.dp).fillMaxWidth().height(style.headerHeight.dp)
                    .clip(RoundedCornerShape(16.dp)),
            ) {
                if (style.decorations["main"].isNullOrEmpty()) {
                    FillLayer(
                        PreviewFill.Gradient(160f, listOf(0f to style.primary.copy(alpha = 0.35f), 1f to style.primary.copy(alpha = 0.08f))),
                        assets, Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Box(Modifier.padding(horizontal = inset)) { SearchPill(style, assets) }
        Column(
            Modifier.padding(top = 4.dp, start = inset, end = inset),
            verticalArrangement = Arrangement.spacedBy(if (style.list.card != null) 6.dp else 0.dp),
        ) {
            Conversations.forEachIndexed { i, c ->
                ConversationRow(style, assets, c, i)
            }
        }
    }
    TabBar(style, assets, app, selected = 0, modifier = Modifier.align(Alignment.BottomCenter))
}

@Composable
private fun BoxScope.ChatPage(style: PreviewStyle, app: HostApp, assets: PreviewAssets?) {
    Column(Modifier.fillMaxSize()) {
        StatusBarMock(style.titleBar.content)
        TitleBar(style.copy(titleBar = style.titleBar.copy(content = style.chatTitleColor)), assets, title = "林夏", back = true, trailing = Icons.Outlined.MoreHoriz)
        Column(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("周六 14:20", style = MockText.tiny, color = style.textSecondary, modifier = Modifier.align(Alignment.CenterHorizontally))
            Messages.forEach { (self, text) -> MessageRow(style, assets, self, text) }
            Spacer(Modifier.weight(1f))
            style.chatTip?.let { tip ->
                WithFill(tip.fill, assets, Modifier.align(Alignment.End), RoundedCornerShape(12.dp)) {
                    Text("3 条新消息", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MockText.tiny.copy(fontWeight = FontWeight.Medium), color = tip.textColor)
                }
            }
        }
        InputBar(style, assets, app)
    }
}

@Composable
private fun BoxScope.ContactsPage(style: PreviewStyle, app: HostApp, assets: PreviewAssets?) {
    Column(Modifier.fillMaxSize()) {
        StatusBarMock(style.titleBar.content)
        TitleBar(style, assets, title = if (app == HostApp.WECHAT) "通讯录" else "联系人", trailing = Icons.Outlined.Add)
        SearchPill(style, assets)
        listOf("新的朋友", "群聊", "标签").forEachIndexed { i, label ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(style.primary.copy(alpha = 0.85f - i * 0.2f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.People, null, tint = style.onPrimary, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(label, style = MockText.name, color = style.listTitle)
            }
        }
        SectionLabel("A", style)
        Conversations.take(3).forEachIndexed { i, c -> ContactRow(style, assets, c.name, i) }
        SectionLabel("L", style)
        Conversations.drop(3).take(2).forEachIndexed { i, c -> ContactRow(style, assets, c.name, i + 3) }
    }
    TabBar(style, assets, app, selected = 1, modifier = Modifier.align(Alignment.BottomCenter))
}

@Composable
private fun BoxScope.MePage(style: PreviewStyle, app: HostApp, assets: PreviewAssets?) {
    Column(Modifier.fillMaxSize()) {
        StatusBarMock(style.titleBar.content)
        Spacer(Modifier.height(28.dp))
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(style, assets, 0, 56.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text("夏目", style = MockText.title.copy(fontSize = 18.sp), color = style.listTitle)
                Text("个性签名：慢慢来", style = MockText.body, color = style.listSubtitle)
            }
        }
        Spacer(Modifier.height(24.dp))
        GlassBlock(style, assets, Modifier.padding(horizontal = 12.dp)) {
            listOf("服务", "收藏", "相册", "表情").forEachIndexed { i, s ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(style.primary.copy(alpha = 1f - i * 0.18f)))
                    Spacer(Modifier.width(12.dp))
                    Text(s, style = MockText.name, color = style.listTitle, modifier = Modifier.weight(1f))
                    Text("›", style = MockText.name, color = style.textSecondary)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassBlock(style, assets, Modifier.padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(style.textSecondary))
                Spacer(Modifier.width(12.dp))
                Text("设置", style = MockText.name, color = style.listTitle, modifier = Modifier.weight(1f))
                Text("›", style = MockText.name, color = style.textSecondary)
            }
        }
    }
    TabBar(style, assets, app, selected = if (app == HostApp.WECHAT) 3 else 2, modifier = Modifier.align(Alignment.BottomCenter))
}

@Composable
private fun BoxScope.DrawerPage(style: PreviewStyle, assets: PreviewAssets?) {
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxHeight().weight(0.78f).paintFill(PreviewFill.Glass(MaterialStyle("frosted", 24f, style.inputField, 0f, 0.6f)), RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)),
        ) {
            StatusBarMock(style.titleBar.content)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(style, assets, 0, 52.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("夏目", style = MockText.title.copy(fontSize = 17.sp), color = style.drawerNameText)
                    Text("在线 · 今日步数 6,320", style = MockText.body, color = style.drawerNameText.copy(alpha = 0.6f))
                }
            }
            Spacer(Modifier.height(22.dp))
            listOf("我的会员", "我的钱包", "个性装扮", "我的收藏", "我的文件").forEach { s ->
                Text(s, style = MockText.name, color = style.drawerMenuText, modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp))
            }
        }
        Box(Modifier.fillMaxHeight().weight(0.22f).background(Color.Black.copy(alpha = 0.18f)))
    }
}

@Composable
private fun BoxScope.SplashPage(style: PreviewStyle, assets: PreviewAssets?) {
    Column(Modifier.align(Alignment.Center).padding(bottom = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PreviewMedia(assets, style.splash.logo, Modifier.size(88.dp)) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(style.primary, style.primary.copy(alpha = 0.6f)))))
        }
    }
    Text("启动页", style = MockText.tiny, color = style.textSecondary, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp))
}

// ---------------------------------------------------------------------------------------------
// Pieces

@Composable
private fun StatusBarMock(content: Color) {
    Row(Modifier.fillMaxWidth().height(28.dp).padding(start = 30.dp, end = 26.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("9:41", style = MockText.tiny.copy(fontWeight = FontWeight.SemiBold), color = content)
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(width = 18.dp, height = 8.dp).clip(RoundedCornerShape(2.dp)).border(1.dp, content.copy(alpha = 0.8f), RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun TitleBar(
    style: PreviewStyle,
    assets: PreviewAssets?,
    title: String,
    leading: Boolean = false,
    back: Boolean = false,
    trailing: ImageVector? = null,
) {
    WithFill(style.titleBar.fill, assets, Modifier.fillMaxWidth().height(44.dp)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                back -> ThemeIcon(style, assets, "titleBar.back", Icons.Rounded.ArrowBackIosNew, style.titleBar.content, 16.dp)
                leading -> Avatar(style, assets, 0, 26.dp, "titleBar.avatarFrame")
                else -> Spacer(Modifier.width(16.dp))
            }
            Text(
                title,
                style = MockText.title,
                color = style.titleBar.content,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                textAlign = if (leading) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (trailing != null) {
                ThemeIcon(style, assets, if (back) "titleBar.menu" else "titleBar.add", trailing, style.titleBar.content, 20.dp)
            } else Spacer(Modifier.width(16.dp))
        }
    }
}

@Composable
private fun SearchPill(style: PreviewStyle, assets: PreviewAssets?) {
    Row(
        Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().height(30.dp)
            .clip(RoundedCornerShape(10.dp)).background(style.inputField),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThemeIcon(style, assets, "titleBar.search", Icons.Outlined.Search, style.textSecondary, 14.dp)
        Spacer(Modifier.width(4.dp))
        Text("搜索", style = MockText.body, color = style.textSecondary)
    }
}

private data class Conversation(val name: String, val message: String, val time: String, val unread: Int)

private val Conversations = listOf(
    Conversation("林夏", "周末去看展吗？我买了两张票", "14:20", 2),
    Conversation("设计小组", "阿澈：新版图标已上传到群文件", "13:05", 12),
    Conversation("阿澈", "[图片]", "11:47", 0),
    Conversation("文件助手", "Velum-主题草稿.vtheme", "昨天", 0),
    Conversation("南风", "好的，晚点聊～", "昨天", 0),
    Conversation("读书会", "本周读《看不见的城市》", "周四", 0),
)

private val Messages = listOf(
    false to "周末去看展吗？我买了两张票",
    true to "好呀！几点？",
    false to "下午两点，看完去喝咖啡",
    true to "这次的主题配色好好看，花瓣还会飘",
    false to "那当然，我调了一晚上气泡 ✨",
)

@Composable
private fun ConversationRow(style: PreviewStyle, assets: PreviewAssets?, c: Conversation, index: Int) {
    WithFill(style.list.card ?: PreviewFill.None, assets, Modifier.fillMaxWidth(), RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(style, assets, index, 42.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val tag = style.list.tag
                    if (index == 0 && tag != null) {
                        Text(
                            tag.text,
                            style = MockText.tiny.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                            color = tag.textColor,
                            modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(4.dp)).background(tag.background)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                    Text(c.name, style = MockText.name, color = style.listTitle, modifier = Modifier.weight(1f), maxLines = 1)
                    val timeBg = style.list.timeBackground
                    Text(
                        c.time,
                        style = MockText.tiny,
                        color = style.list.timeColor ?: style.listSubtitle,
                        modifier = if (timeBg != null) {
                            Modifier.clip(RoundedCornerShape(6.dp)).background(timeBg).padding(horizontal = 4.dp, vertical = 1.dp)
                        } else {
                            Modifier
                        },
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (index == 1) {
                        Text("[有人@我] ", style = MockText.body, color = style.list.extraColor ?: style.badge, maxLines = 1)
                    }
                    Text(c.message, style = MockText.body, color = style.listSubtitle, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (c.unread > 0) {
                        Box(
                            Modifier.padding(start = 6.dp).height(16.dp).widthIn(min = 16.dp).clip(CircleShape).background(style.badge).padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(c.unread.toString(), style = MockText.tiny.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold), color = style.list.badgeText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactRow(style: PreviewStyle, assets: PreviewAssets?, name: String, index: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(style, assets, index, 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(name, style = MockText.name, color = style.listTitle)
    }
}

@Composable
private fun SectionLabel(text: String, style: PreviewStyle) {
    Text(text, style = MockText.tiny.copy(fontWeight = FontWeight.SemiBold), color = style.textSecondary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
}

@Composable
private fun MessageRow(style: PreviewStyle, assets: PreviewAssets?, self: Boolean, text: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (self) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!self) { Avatar(style, assets, 0, 32.dp); Spacer(Modifier.width(8.dp)) }
        val bubble = if (self) style.bubbleSelf else style.bubblePeer
        val shape = RoundedCornerShape(bubble.radius.dp)
        val padding = bubble.padding
        Box(Modifier.widthIn(max = 192.dp)) {
            BubbleImage(assets, bubble.image, bubble.insets, Modifier.matchParentSize()) {
                FillLayer(bubble.fill, assets, Modifier.fillMaxSize().clip(shape))
            }
            Text(
                text, style = MockText.bubble, color = bubble.text,
                modifier = Modifier.padding(
                    start = padding?.left?.dp ?: 12.dp, top = padding?.top?.dp ?: 8.dp,
                    end = padding?.right?.dp ?: 12.dp, bottom = padding?.bottom?.dp ?: 8.dp,
                ),
            )
        }
        if (self) { Spacer(Modifier.width(8.dp)); Avatar(style, assets, 5, 32.dp) }
    }
}

@Composable
private fun InputBar(style: PreviewStyle, assets: PreviewAssets?, app: HostApp) {
    WithFill(style.inputBar.fill, assets, Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeIcon(style, assets, "input.voice", Icons.Outlined.KeyboardVoice, style.icon, 24.dp)
                WithFill(style.inputFieldFill, assets, Modifier.weight(1f).height(32.dp), RoundedCornerShape(style.inputFieldRadius.dp)) {
                    if (style.inputHint.isNotEmpty()) Text(style.inputHint, Modifier.align(Alignment.CenterStart).padding(horizontal = 12.dp),
                        style = MockText.body, color = style.inputHintColor, maxLines = 1)
                }
                ThemeIcon(style, assets, "input.emoji", Icons.Outlined.SentimentSatisfied, style.icon, 24.dp)
                if (app == HostApp.WECHAT) {
                    ThemeIcon(style, assets, "input.more", Icons.Outlined.AddCircleOutline, style.icon, 24.dp)
                } else {
                    val state = style.icons["input.send"]?.forState(VisualState.DISABLED)
                    if (state is IconSpec.Image) {
                        PreviewMedia(assets, state.src, Modifier.size(48.dp, 32.dp)) { SendLabel(style, assets) }
                    } else if (state != IconSpec.None) SendLabel(style, assets)
                }
            }
            if (app == HostApp.QQ && QqInputTools.any { (key, _) -> key in style.icons }) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    QqInputTools.forEach { (key, icon) -> ThemeIcon(style, assets, key, icon, style.icon, 24.dp) }
                }
            }
        }
    }
}

private val QqInputTools = listOf(
    "input.album" to Icons.Outlined.Photo,
    "input.camera" to Icons.Outlined.CameraAlt,
    "input.redPacket" to Icons.Outlined.CardGiftcard,
    "input.more" to Icons.Outlined.AddCircleOutline,
)

@Composable
private fun SendLabel(style: PreviewStyle, assets: PreviewAssets?) {
    WithFill(style.sendButton.fill, assets, shape = RoundedCornerShape(8.dp)) {
        Text("发送", Modifier.align(Alignment.Center).padding(horizontal = 8.dp, vertical = 4.dp),
            style = MockText.body.copy(fontWeight = FontWeight.Medium), color = style.sendButton.content)
    }
}

private data class Tab(val key: TabIcon, val label: String, val fallback: ImageVector)

@Composable
private fun TabBar(style: PreviewStyle, assets: PreviewAssets?, app: HostApp, selected: Int, modifier: Modifier = Modifier) {
    val tabs = if (app == HostApp.WECHAT) {
        listOf(Tab(TabIcon.MESSAGE, "微信", Icons.Rounded.ChatBubble), Tab(TabIcon.CONTACTS, "通讯录", Icons.Outlined.People),
            Tab(TabIcon.DISCOVER, "发现", Icons.Outlined.Explore), Tab(TabIcon.ME, "我", Icons.Outlined.Person))
    } else {
        listOf(Tab(TabIcon.MESSAGE, "消息", Icons.Rounded.ChatBubble), Tab(TabIcon.CONTACTS, "联系人", Icons.Outlined.People),
            Tab(TabIcon.DISCOVER, "动态", Icons.Outlined.Explore))
    }
    val floating = style.tabFloating
    val shape = if (floating) RoundedCornerShape(style.tabRadius.coerceAtLeast(12f).dp) else RoundedCornerShape(0.dp)
    WithFill(
        style.tabBar.fill, assets,
        modifier.then(if (floating) Modifier.padding(horizontal = 16.dp, vertical = 8.dp) else Modifier)
            .fillMaxWidth().height(56.dp),
        shape,
    ) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, tab ->
                val color = if (i == selected) style.tabLabelSelected else style.tabLabel
                val state = if (i == selected) VisualState.SELECTED else VisualState.NORMAL
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ThemeIcon(style, assets, "tab.${tab.key.key}",
                        if (i == 0 && i != selected) Icons.Outlined.ChatBubbleOutline else tab.fallback, color, 20.dp, state, tab.key)
                    Text(tab.label, style = MockText.tiny, color = color)
                }
            }
        }
    }
}

@Composable
private fun ThemeIcon(
    style: PreviewStyle,
    assets: PreviewAssets?,
    key: String,
    fallback: ImageVector,
    tint: Color,
    size: Dp,
    state: VisualState = VisualState.NORMAL,
    tab: TabIcon? = null,
) {
    val icon = style.icons[key]?.forState(state)
        ?: tab?.let { style.tabIcons[it]?.get(state)?.let(IconSpec::Image) }
    val modifier = Modifier.size(size)
    when (icon) {
        is IconSpec.Image -> PreviewMedia(assets, icon.src, modifier) {
            Icon(fallback, null, tint = tint, modifier = Modifier.fillMaxSize())
        }
        is IconSpec.Tint -> Icon(fallback, null, tint = icon.color[state]?.let { Color(it.argb) } ?: tint, modifier = modifier)
        IconSpec.None -> Spacer(modifier)
        else -> Icon(fallback, null, tint = tint, modifier = modifier)
    }
}

@Composable
private fun GlassBlock(style: PreviewStyle, assets: PreviewAssets?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    WithFill(style.tabBar.fill, assets, modifier.fillMaxWidth(), RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

private val AvatarPalette = listOf(
    listOf(Color(0xFFFFB199), Color(0xFFFF7EB3)),
    listOf(Color(0xFF8EC5FC), Color(0xFFE0C3FC)),
    listOf(Color(0xFF96E6A1), Color(0xFF43C6AC)),
    listOf(Color(0xFFFBC2EB), Color(0xFFA6C1EE)),
    listOf(Color(0xFFFDDB92), Color(0xFFD1FDFF)),
    listOf(Color(0xFFA18CD1), Color(0xFFFBC2EB)),
)

@Composable
private fun Avatar(style: PreviewStyle, assets: PreviewAssets?, index: Int, size: Dp, frameKey: String? = null) {
    val shape: Shape = when (style.avatarShape) {
        AvatarShape.CIRCLE -> CircleShape
        AvatarShape.SQUARE -> RoundedCornerShape(0.dp)
        AvatarShape.ROUNDED -> RoundedCornerShape((style.avatarRadius * size.value / 48f).dp)
        AvatarShape.SQUIRCLE -> RoundedCornerShape(percent = 32)
    }
    val frame = (style.icons[frameKey]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.src ?: style.avatarFrame
    val inset = style.avatarFrameInset.dp
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize().clip(shape)
                .background(Brush.linearGradient(AvatarPalette[index % AvatarPalette.size]))
                .then(if (style.avatarBorderWidth > 0f) Modifier.border(style.avatarBorderWidth.dp, style.avatarBorder, shape) else Modifier),
        )
        if (frame != null) PreviewMedia(
            assets, frame, Modifier.requiredSize((size - inset * 2).coerceAtLeast(4.dp)),
            Placement(ScaleMode.STRETCH),
        )
    }
}

@Composable
private fun BoxScope.DecorationImage(decoration: Decoration, assets: PreviewAssets?) {
    val alignment = androidx.compose.ui.BiasAlignment(decoration.anchor.horizontal.toFloat(), decoration.anchor.vertical.toFloat())
    val inset = decoration.inset
    val modifier = Modifier.align(alignment)
        .padding(start = inset?.left?.dp ?: 0.dp, top = inset?.top?.dp ?: 0.dp,
            end = inset?.right?.dp ?: 0.dp, bottom = inset?.bottom?.dp ?: 0.dp)
        .then(decoration.width?.let { Modifier.width(it.dp) } ?: Modifier.fillMaxWidth())
        .then(decoration.height?.let { Modifier.height(it.dp) } ?: Modifier.height(96.dp))
    PreviewMedia(assets, decoration.src.normal, modifier, placement(decoration.scale, decoration.anchor))
}

@Composable
private fun BoxScope.StaticSprites(effect: ParticleEffect, assets: PreviewAssets?) {
    BoxWithConstraints(Modifier.matchParentSize()) {
        val random = remember(effect) { Random(effect.hashCode()) }
        val count = effect.count.coerceIn(1, if (effect.preset == ThemeParticle.FLOAT) 4 else 10)
        val positions = remember(effect, count) { List(count) { Triple(random.nextFloat(), random.nextFloat(), random.nextFloat()) } }
        positions.forEachIndexed { i, (x, y, scale) ->
            val sprite = effect.sprites[i % effect.sprites.size].normal
            val size = if (effect.preset == ThemeParticle.FLOAT) {
                val relative = effect.relativeScale?.let { it.min + (it.max - it.min) * scale } ?: 0.25f
                maxWidth * relative.coerceIn(0.08f, 0.42f)
            } else (effect.size.min + (effect.size.max - effect.size.min) * scale).dp
            PreviewMedia(assets, sprite, Modifier
                .offset((maxWidth - size) * x, (maxHeight - size) * y)
                .size(size))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Fills, glass and particles

@Composable
fun FillLayer(fill: PreviewFill, assets: PreviewAssets?, modifier: Modifier) {
    when (fill) {
        is PreviewFill.Image -> Box(modifier) {
            PreviewMedia(assets, fill.asset, Modifier.matchParentSize(), fill.placement, blur = fill.blur) {
                Box(Modifier.fillMaxSize().background(PlaceholderBrush))
            }
            if (fill.dim > 0f) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = fill.dim.coerceIn(0f, 1f))))
        }
        is PreviewFill.Video -> PreviewMedia(assets, fill.poster, modifier, fill.placement, fill.asset) {
            Box(Modifier.fillMaxSize().background(PlaceholderBrush))
        }
        is PreviewFill.Layers -> Box(modifier) { fill.layers.forEach { FillLayer(it, assets, Modifier.matchParentSize()) } }
        else -> Box(modifier.paintFill(fill, RoundedCornerShape(0.dp)))
    }
}

private val PlaceholderBrush = Brush.linearGradient(listOf(Color(0xFFE9E4F5), Color(0xFFDDE7F7)))

@Composable
private fun WithFill(
    fill: PreviewFill,
    assets: PreviewAssets?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.clip(shape)) {
        FillLayer(fill, assets, Modifier.matchParentSize())
        content()
    }
}

private fun Modifier.paintFill(fill: PreviewFill, shape: Shape): Modifier = when (fill) {
    is PreviewFill.Solid -> clip(shape).background(fill.color, shape)
    is PreviewFill.Gradient -> clip(shape).background(gradientBrush(fill), shape)
    is PreviewFill.Glass -> glassFill(fill.material, shape)
    else -> this
}

private fun gradientBrush(fill: PreviewFill.Gradient): Brush {
    val rad = (fill.angle - 90f) * PI.toFloat() / 180f
    val dx = cos(rad)
    val dy = sin(rad)
    return object : androidx.compose.ui.graphics.ShaderBrush() {
        override fun createShader(size: Size): androidx.compose.ui.graphics.Shader {
            val cx = size.width / 2; val cy = size.height / 2
            val half = (kotlin.math.abs(dx) * size.width + kotlin.math.abs(dy) * size.height) / 2
            val colors = fill.stops.map { it.second }
            val stops = fill.stops.map { it.first }
            return when (fill.kind) {
                GradientKind.LINEAR -> androidx.compose.ui.graphics.LinearGradientShader(
                    Offset(cx - dx * half, cy - dy * half), Offset(cx + dx * half, cy + dy * half), colors, stops,
                )
                GradientKind.RADIAL -> RadialGradientShader(Offset(cx, cy), maxOf(cx, cy), colors, stops)
                GradientKind.SWEEP -> SweepGradientShader(Offset(cx, cy), colors, stops)
            }
        }
    }
}

private fun Modifier.glassFill(m: MaterialStyle, shape: Shape): Modifier {
    val liquid = m.type == "liquid"
    val highlight = m.highlight.coerceIn(0f, 1f)
    val refraction = m.refraction.coerceIn(0f, 1f)
    return clip(shape)
        .background(m.tint, shape)
        .drawWithCache {
            val sheen = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.10f + 0.25f * highlight),
                0.5f to Color.Transparent,
            )
            val edge = Brush.linearGradient(
                listOf(Color.White.copy(alpha = if (liquid) 0.85f * highlight else 0.5f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = if (liquid) 0.45f * highlight else 0.2f)),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
            val outline = shape.createOutline(size, layoutDirection, this)
            onDrawWithContent {
                drawRect(sheen)
                if (liquid) {
                    // A soft diagonal caustic suggests refraction without sampling the backdrop.
                    drawRect(
                        Brush.linearGradient(
                            0.35f to Color.Transparent,
                            0.5f to Color.White.copy(alpha = 0.10f * refraction),
                            0.65f to Color.Transparent,
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height),
                        ),
                    )
                }
                drawContent()
                drawOutline(outline, edge, style = androidx.compose.ui.graphics.drawscope.Stroke(width = if (liquid) 1.6f else 1f))
            }
        }
}

@Composable
fun ParticleLayer(preset: ParticlePreset, count: Int, accent: Color, modifier: Modifier, animate: Boolean) {
    val seeds = remember(count) {
        val r = Random(7)
        List(count) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.6f + r.nextFloat() * 0.8f, r.nextFloat() * 360f, 0.5f + r.nextFloat() * 0.5f) }
    }
    val t = if (animate) {
        val transition = rememberInfiniteTransition(label = "particles")
        val v by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart), label = "p")
        v
    } else {
        0f
    }
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val unit = 6.dp.toPx()
        seeds.forEach { s ->
            val speed = s[2]
            val y = ((s[1] + t * speed) % 1f) * (h + unit * 4) - unit * 2
            val x = (s[0] * w + sin((t * 2 * PI * speed + s[3]).toFloat()) * unit * 3)
            when (preset) {
                ParticlePreset.SAKURA, ParticlePreset.CUSTOM -> rotate(s[3] + t * 360f * speed, Offset(x, y)) {
                    drawOval(
                        Brush.linearGradient(listOf(Color(0xFFFFD1DF), Color(0xFFFF9DBA)), Offset(x - unit, y), Offset(x + unit, y)),
                        topLeft = Offset(x - unit * s[4], y - unit * 0.6f * s[4]),
                        size = Size(unit * 2 * s[4], unit * 1.2f * s[4]),
                        alpha = 0.85f,
                    )
                }
                ParticlePreset.SNOW -> drawCircle(Color.White.copy(alpha = 0.85f), unit * 0.5f * s[4], Offset(x, y))
                ParticlePreset.RAIN -> drawLine(Color.White.copy(alpha = 0.5f), Offset(x, y), Offset(x - unit * 0.3f, y + unit * 2.2f), strokeWidth = 1.2f)
                ParticlePreset.BUBBLES -> drawCircle(Color.White.copy(alpha = 0.45f), unit * s[4], Offset(x, h - y), style = androidx.compose.ui.graphics.drawscope.Stroke(1.2f))
                ParticlePreset.STARS, ParticlePreset.FIREFLIES -> drawCircle(
                    (if (preset == ParticlePreset.FIREFLIES) Color(0xFFFFF3A0) else Color.White).copy(alpha = 0.4f + 0.5f * kotlin.math.abs(sin((t * 6 + s[3]).toDouble())).toFloat()),
                    unit * 0.35f * s[4] + 1f,
                    Offset(s[0] * w, s[1] * h),
                )
                ParticlePreset.CONFETTI -> rotate(s[3] + t * 720f, Offset(x, y)) {
                    drawRect(accent.copy(alpha = 0.8f), topLeft = Offset(x - unit * 0.4f, y - unit * 0.8f), size = Size(unit * 0.8f, unit * 1.6f))
                }
            }
        }
    }
}
