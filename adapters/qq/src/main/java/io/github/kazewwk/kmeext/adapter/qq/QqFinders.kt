package io.github.kazewwk.kmeext.adapter.qq

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher

/** Shared by the host, manager and desktop verifier. Keys form the adaptation cache schema. */
object QqFinders {
    const val VERSION = 5
    const val PACKAGE = "com.tencent.mobileqq"
    const val MOBILE = PACKAGE
    const val NT = "com.tencent.qqnt"
    const val AIO = "$MOBILE.aio"
    const val SKIN_INFO = "$AIO.msglist.holder.skin.AIOBubbleSkinInfo"
    const val MSG = "$AIO.msg.AIOMsgItem"
    const val CONVERSATION = "$MOBILE.activity.home.Conversation"
    const val HONG_BAO_REFRESH = "$MOBILE.springhb.widget.HongBaoSmartRefreshLayout"
    const val TWO_LEVEL_HEADER = "$NT.chats.view.QQChatListTwoLevelHeader"
    const val SEARCH_BAR = "$MOBILE.widget.search.QUISearchBar"
    const val CONTACTS_PAGER = "$MOBILE.activity.contacts.base.tabs.ContactsViewPager"
    const val LIST_BG = "$MOBILE.activity.home.view.ListViewBackgroundView"
    const val ROW_HOLDER = "$NT.chats.core.adapter.holder.RecentContactItemHolder"
    const val SWIPE = "$NT.widget.SwipeMenuLayout"
    const val BLUR = "com.tencent.qui.quiblurview.QQBlurViewWrapper"
    const val SKIN = "com.tencent.theme.SkinEngine"
    const val SINGLE_LINE = "com.tencent.widget.SingleLineTextView"
    const val SPLASH_WIDGET = "$MOBILE.splashad.SplashWidget"
    const val CTX = "android.content.Context"
    const val VIEW = "android.view.View"
    const val GROUP = "android.view.ViewGroup"
    const val IMAGE = "android.widget.ImageView"
    const val DRAWABLE = "android.graphics.drawable.Drawable"
    const val COLORS = "android.content.res.ColorStateList"
    const val STRING = "java.lang.String"

    class Query(
        val key: String,
        val region: String,
        val title: String,
        val allowFailure: Boolean,
        val constructor: Boolean,
        val field: Boolean = false,
        val candidates: (DexKitBridge) -> List<String>,
    )

    private class Region(private val title: String, private val queries: MutableList<Query>) {
        fun method(
            key: String, slotTitle: String, owner: String?, result: String, vararg args: String?,
            name: String? = null, required: Boolean = false, pkg: String? = null,
            match: MethodMatcher.() -> Unit = {},
        ) {
            val query: FindMethod.() -> Unit = {
                if (pkg != null) searchPackages(pkg)
                matcher {
                    if (owner != null) declaredClass(owner)
                    if (name != null) name(name)
                    returnType(result)
                    paramTypes(*args)
                    match()
                }
            }
            queries += Query("qq.$key", title, slotTitle, !required, name == "<init>") { bridge ->
                bridge.findMethod(query).map { it.descriptor }
            }
        }
    }

    val queries: List<Query> = buildList {
        Region("主页 / 会话列表", this).apply {
            method("list.draw", "列表渐隐绘制", "androidx.recyclerview.widget.RecyclerView", "void", "android.graphics.Canvas", name = "draw")
            method("main.listBg", "会话列表背景", LIST_BG, "void", "float", required = true) {
                usingStrings("set bg_texture_theme_version2")
            }
            for ((name, title) in listOf(
                "handleSuperThemeBg" to "主页超级主题背景",
                "initDynamicTheme" to "主页动态主题",
                "onPostThemeChanged" to "主页主题切换",
                "clearStatusBarBg" to "主页状态栏底色",
                "setStatusInfoGuideBg" to "主页状态提示背景",
            )) {
                method("main.$name", title, CONVERSATION, "void", name = name)
            }
            method("main.titleBar", "主页标题栏", "$MOBILE.main.api.impl.MainUIHelperApiImpl", "void",
                null, "android.widget.RelativeLayout", null, "boolean", "boolean", name = "updateTitleBar")
            for ((key, pkg, title) in listOf(
                Triple("refreshTip", "statustitle.widget", "新版下拉刷新提示"),
                Triple("refreshTipLegacy", "managers", "旧版下拉刷新提示"),
            )) {
                method("main.$key", title, "$MOBILE.$pkg.MsgRefreshTipMgr\$MsgRefreshTipView", "void") {
                    usingEqStrings("0X800C0B0", "dc00898")
                }
            }
            method("list.itemBgPart", "会话行背景", null, "void", null, ROW_HOLDER, pkg = "$NT.chats.core.itempart.background") {
                usingEqStrings("BackgroundPart")
            }
            method("list.itemBgInject", "会话行背景注入", null, "void", null, VIEW, pkg = "$NT.chats.core.itempart.background") {
                declaredClass { superClass("$NT.chats.inject.background.a") }
            }
            method("list.itemLayout", "会话行滑动布局", "$NT.chats.kit.x2k.ChatRecentContactItemLayout", SWIPE, CTX)
            method("list.holderLayout", "会话行容器", ROW_HOLDER, "$NT.chats.core.adapter.holder.i")
            method("list.holderBind", "会话行样式绑定", ROW_HOLDER, "void", null, "java.util.List") {
                addInvoke { declaredClass(ROW_HOLDER); paramTypes(null as String?); returnType("void") }
            }
            method("list.pinned", "置顶会话", null, "boolean", pkg = "$NT.chats.core.adapter.itemdata") {
                addCaller {
                    returnType("void")
                    paramTypes(null, ROW_HOLDER)
                    usingEqStrings("BackgroundPart")
                }
            }
            method("list.recycle", "会话行复用", ROW_HOLDER, "void", name = "onRecycled")
            method("list.color", "会话列表配色", "$NT.chats.utils.ChatsColorCache", "int", CTX, "int", required = true) {
                usingEqStrings("chats_list_qui_color_switch")
            }
            method("list.littleEar", "会话列表小耳朵", null, VIEW, CTX, "java.util.Map", pkg = "$NT.chats.main.func.littleear") {
                usingStrings("MainChatOldEarCreator", "recentTabNotificationBarTv")
            }
            val canvas = "android.graphics.Canvas"
            method("list.hongBaoDraw", "红包刷新容器绘制", HONG_BAO_REFRESH, "void", canvas, name = "draw")
            method("list.hongBaoGuide", "红包刷新引导绘制", "$MOBILE.springhb.widget.HongBaoPendantHolder",
                "boolean", canvas, name = "draw")
            val twoLevel = TWO_LEVEL_HEADER
            val miniApps = "$MOBILE.activity.home.chats.biz.MiniAppRefreshPart"
            method("list.miniAppsInit", "小程序刷新容器绑定", miniApps, "void", VIEW, name = "onInitView")
            method("list.miniAppsSwitch", "切换原生二楼刷新头", miniApps, "void", "boolean") {
                usingStrings("MiniApp|switchTwoLevel: enableTwoLevel=")
            }
            method("list.twoLevelCreate", "会话列表二层页头", twoLevel, "void", CTX, "android.util.AttributeSet", name = "<init>")
            method("list.twoLevel", "会话列表二层页头绑定", "$MOBILE.activity.home.chats.biz.MiniAppRefreshPart", "void", twoLevel) {
                modifiers(java.lang.reflect.Modifier.PRIVATE)
            }
            val badge = "$MOBILE.quibadge.QUIBadge"
            method("badge.red", "红色未读角标", badge, "void", "int", name = "setRedNum")
            method("badge.gray", "灰色未读角标", badge, "void", "int", name = "setGrayNum")
            method("list.text", "会话行文字", SINGLE_LINE, "void", "java.lang.CharSequence", name = "setText")
            method("list.extendText", "会话行扩展标签", SINGLE_LINE, "void", STRING, "int", name = "setExtendText")
            method("list.summary", "会话摘要", "$MOBILE.widget.AnimationTextView", "void", "java.lang.CharSequence",
                "android.widget.TextView\$BufferType", name = "setText")
            method("tab.legacy", "旧版底栏标签", "$MOBILE.widget.QQTabHost", "void", "int", "boolean", name = "setCurrentTab")
            method("tab.changed", "主页标签切换", "$MOBILE.activity.home.MainFragment", "void", STRING, name = "onTabChanged")
            method("tab.modern", "新版底栏标签", "$MOBILE.widget.QQTabLayout", "void", "int", "boolean", name = "setCurrentTab")
        }
        Region("聊天 / 气泡", this).apply {
            method("bubble.skinInfo", "聊天气泡皮肤", null, SKIN_INFO, CTX, MSG, pkg = "$AIO.utils") {
                usingEqStrings("MsgElementFilePathExtUtil")
                addInvoke { declaredClass("${SKIN_INFO}\$b"); paramTypes(DRAWABLE); returnType("void") }
            }
            method("bubble.background", "气泡背景", SKIN_INFO, "${SKIN_INFO}\$BackgroundImageInfo")
            method("bubble.backgroundSetter", "气泡底图", "${SKIN_INFO}\$b", "void", DRAWABLE)
            method("bubble.colors", "气泡配色", SKIN_INFO, "${SKIN_INFO}\$c")
            method("bubble.textColor", "气泡文字颜色", "$MOBILE.vas.bubble.impl.BubbleTextColorManagerImpl", "int", "int", "int",
                name = "calculateTextColor")
            val ptt = "$AIO.msglist.holder.component.ptt.AIOPttContentComponent"
            method("bubble.ptt", "语音气泡", ptt, "void", SKIN_INFO) { usingStrings("updateSkinBubbleInfo voicePrintDrawable:") }
            method("bubble.pttText", "语音转文字样式", ptt, "void", "boolean") { usingStrings("call translatePtt2Text msgId:") }
            method("bubble.bind", "聊天气泡绑定", "$AIO.msglist.holder.AIOBubbleMsgItemVB", "void", "com.tencent.mvi.base.mvi.MviUIState",
                name = "handleUIState")
            method("bubble.item", "气泡消息项", "$AIO.msglist.holder.AIOBubbleMsgItemVB", MSG)
            method("bubble.pttView", "语音气泡容器", ptt, VIEW) {
                usingEqStrings("getRoot(...)")
                addInvoke { returnType("androidx.constraintlayout.widget.ConstraintLayout"); paramCount(0) }
            }
            for ((side, binding, title) in listOf(
                Triple("Peer", "AioMsgBubbleTemplateLayoutBinding", "收到的消息气泡模板"),
                Triple("Self", "AioSenderBubbleTemplateBinding", "发出的消息气泡模板"),
                Triple("Tips", "AioViewMsgListGrayTipsTempleteBinding", "聊天灰条模板"),
            )) {
                method("aio.template$side", title, null, VIEW, CTX, GROUP, "boolean", pkg = "$AIO.msglist.holder.template") {
                    addInvoke { declaredClass("com.tx.x2j.$binding"); name("<init>") }
                }
            }
            method("aio.root", "聊天页根容器", null, VIEW, null, name = "onCreateView", pkg = "$AIO.reserve1") {
                addInvoke { declaredClass("com.tx.x2j.AioReserve1LayoutBinding"); name("<init>") }
            }
            method("aio.mention", "提及文字样式", null, "android.text.SpannableString", CTX, STRING, STRING, STRING, STRING,
                "android.widget.EditText", "int", "boolean", "boolean", pkg = "$NT.aio.at") {
                modifiers(java.lang.reflect.Modifier.STATIC)
                usingEqStrings("##")
            }
            val nav = "$AIO.reserve1.navigation.view.AioNavAnimView"
            method("aio.navTip", "聊天导航提示", nav, "void", "$AIO.reserve1.navigation.AIONavCorrelation", STRING, "java.lang.Object") {
                addInvoke { declaredClass("java.util.concurrent.ConcurrentLinkedQueue"); name("clear") }
            }
            method("aio.navText", "聊天导航文字", nav, "void", STRING)
            method("aio.navIcons", "聊天导航图标", nav, "void", DRAWABLE, DRAWABLE, DRAWABLE, DRAWABLE)
            method("aio.navDraw", "聊天导航绘制", nav, "void", "android.graphics.Canvas", name = "onDraw")
            // The renderers read the path paints before their text paints. Verify the shape
            // for both the steady and animating states before selecting a paint by position.
            fun navPaint(key: String, title: String, stateCount: Int, paintCount: Int, index: Int) {
                add(Query("qq.aio.$key", "聊天 / 气泡", title, true, false, field = true) { bridge ->
                    bridge.findMethod {
                        matcher {
                            declaredClass(nav)
                            returnType("void")
                            paramTypes(listOf("android.graphics.Canvas") + List<String?>(stateCount) { null })
                            addInvoke { declaredClass("android.graphics.Canvas"); name("drawText") }
                            addInvoke { declaredClass("android.graphics.Canvas"); name("drawPath") }
                        }
                    }.mapNotNull { method ->
                        method.usingFields.map { it.field }
                            .filter { it.declaredClassName == nav && it.typeName == "android.graphics.Paint" }
                            .distinctBy { it.descriptor }.takeIf { it.size == paintCount }?.get(index)?.descriptor
                    }
                })
            }
            navPaint("navPaint", "聊天导航文字画笔", 1, 3, 2)
            navPaint("navTransitionPaint", "聊天导航过渡文字画笔", 2, 5, 4)
            navPaint("navShadowPaint", "聊天导航阴影画笔", 1, 3, 0)
            navPaint("navFillPaint", "聊天导航填充画笔", 1, 3, 1)
            navPaint("navTransitionFillPaint", "聊天导航过渡填充画笔", 2, 5, 2)
            method("aio.sessionResume", "聊天会话恢复", "$NT.aio.SplashAIOFragment", "void", name = "onResume")
            method("aio.sessionIntent", "聊天会话切换", "$NT.aio.SplashAIOFragment", "void", "android.content.Intent", name = "onNewIntent")
            method("aio.notifyBlur", "聊天提示条模糊", "$AIO.notification.background.AIONotificationBlurView", "void",
                "android.graphics.Canvas", name = "onDraw")
            method("aio.notification", "聊天提示条", "$AIO.notification.newlist.AIONotificationNewVB", "void",
                "com.tencent.mvi.base.mvi.MviUIState", name = "handleUIState")
        }
        Region("联系人", this).apply {
            for ((group, owner, title) in listOf(
                Triple("troop", "$MOBILE.activity.contacts.troop.ContactsTroopAdapter", "群聊"),
                Triple("friend", "$MOBILE.friend.group.GroupListAdapter", "好友"),
            )) {
                method("contacts.${group}Header", "${title}列表页头", owner, "void", VIEW, "int", name = "configHeaderView")
                method("contacts.${group}Group", "${title}分组标题", owner, VIEW, "int", "boolean", VIEW, GROUP, name = "getGroupView")
            }
            method("contacts.troopChild", "群聊联系人行", "$MOBILE.activity.contacts.troop.ContactsTroopAdapter", VIEW,
                "int", "int", "boolean", VIEW, GROUP, name = "getChildView")
            method("contacts.friendChild", "好友联系人行", "$MOBILE.friend.group.GroupListFriend", VIEW,
                "int", "int", VIEW, GROUP, "android.view.View\$OnClickListener")
            method("contacts.listDraw", "联系人分页渐隐绘制", "androidx.viewpager.widget.ViewPager", "void", "android.graphics.Canvas", name = "draw")
            method("contacts.controller", "联系人页配色", "$MOBILE.activity.contacts.base.ContactsViewController", "void", "int") {
                addInvoke { name("getFillLightPrimaryStaticDrawable") }
            }
            val contacts = "$MOBILE.friend.contact.ContactsFragment"
            method("contacts.superBg", "联系人超级主题背景", contacts, "void") { usingStrings("handleSuperThemeBg return, mLlRoot = null") }
            method("contacts.skinBg", "联系人皮肤背景", contacts, "void", "int") { usingEqStrings("-contacts-") }
            method("contacts.themeChanged", "联系人主题切换", contacts, "void", "int", name = "onPostThemeChanged")
        }
        Region("侧栏 / 启动 / 主题", this).apply {
            method("drawer.scale", "侧栏缩放", "$MOBILE.activity.recent.DrawerFrame", "void", "int", "int") {
                addInvoke { name("setPivotX") }
                addInvoke { name("setScaleX") }
            }
            method("drawer.position", "侧栏背景可见性", "$MOBILE.activity.recent.DrawerFrame", "void", "boolean", name = "setBgViewVisibility")
            method("popup.plus", "主页加号菜单", "com.tencent.widget.PopupMenuDialog", VIEW, "android.app.Activity", "java.util.List",
                name = "prepareConversationPlusContent")
            method("splash.widget", "启动页标志", SPLASH_WIDGET, IMAGE) { usingEqStrings("mLogoImage") }
            method("splash.backgroundImage", "启动页背景图", SPLASH_WIDGET, IMAGE) { usingEqStrings("mSplashImage") }
            method("splash.image", "启动页图像", SPLASH_WIDGET, "void", DRAWABLE, "boolean", name = "setSplashDrawable")
            method("skin.elderly", "长辈模式", null, "boolean", pkg = "$MOBILE.eldermode") {
                modifiers(java.lang.reflect.Modifier.STATIC or java.lang.reflect.Modifier.PUBLIC)
                addInvoke { paramTypes("boolean"); returnType("void"); usingEqStrings("key_elder_ui_switch") }
            }
            method("skin.v2Color", "新版皮肤颜色", null, "int", CTX, "int", pkg = "com.tencent.theme.v2.loader") {
                usingStrings("getColor invalid resId")
            }
            method("skin.v2StateList", "新版皮肤状态颜色", null, COLORS, CTX, "int", pkg = "com.tencent.theme.v2.loader") {
                usingStrings("getColorStateList invalid resId")
            }
            method("skin.v2Drawable", "新版皮肤图像", null, DRAWABLE, CTX, "int", pkg = "com.tencent.theme.v2.loader") {
                usingStrings("getDrawable invalid resId")
            }
            method("skin.getColor", "皮肤颜色", SKIN, "int", "int", name = "getColor")
            method("skin.loadColorStateList", "皮肤状态颜色", SKIN, "com.tencent.theme.SkinnableColorStateList", "int", name = "loadColorStateList")
            method("skin.loadDrawable", "皮肤图像", SKIN, DRAWABLE, "int", name = "loadDrawable")
            method("skin.notify", "皮肤更新", SKIN, "void", CTX, name = "notifyUIChanged")
            method("skin.tint", "界面图标着色", "$MOBILE.vas.theme.api.QUITintHelper", "boolean", "android.graphics.Paint", STRING, STRING, name = "tint")
            method("skin.tokenMap", "界面颜色令牌", "$MOBILE.vas.theme.api.QUIUtil", "java.util.Map", name = "getCurrentTokenMap")
            method("skin.blur", "原生模糊开关", BLUR, "void", "boolean", name = "setEnableBlur")
            add(Query("qq.skin.blurEnabled", "侧栏 / 启动 / 主题", "原生模糊状态", true, false) { bridge ->
                bridge.findMethod {
                    matcher {
                        declaredClass(BLUR)
                        paramTypes()
                        returnType("boolean")
                        addInvoke { declaredClass("com.tencent.qui.quiblurview.i"); paramTypes(); returnType("boolean") }
                    }
                }.filterNot { it.name == "isPaused" }.map { it.descriptor }
            })
        }
        Region("聊天 / 撤回展示（实验）", this).apply {
            val record = "com.tencent.qqnt.kernel.nativeinterface.MsgRecord"
            val base = "$AIO.msglist.holder.component.BaseContentComponent"
            val grayTip = "$AIO.msglist.holder.component.graptips.revoke.RevokeGrayTipsComponent"
            val label = "com.tencent.biz.qui.blend.QUIBlendTextView"
            fun MethodMatcher.revokeBind() {
                declaredClass(grayTip)
                paramTypes("int", "com.tencent.aio.data.msglist.a", "java.util.List")
                returnType("void")
                usingEqStrings("text_secondary", "small_gray_service_id")
            }
            method("revoke.capture", "撤回前文本观察", "MsgListUtil", MSG, "MsgListUtil", record, "boolean") {
                usingStrings("[createMsgItemByType] err. msgType=")
                addInvoke { declaredClass("$AIO.msg.GrayTipsMsgItem"); name("<init>"); paramTypes(record) }
            }
            method("revoke.bind", "撤回灰条绑定", grayTip, "void", "int", "com.tencent.aio.data.msglist.a", "java.util.List") {
                revokeBind()
            }
            method("revoke.label", "撤回灰条正文控件", grayTip, VIEW) {
                addInvoke { declaredClass("$grayTip\$a"); returnType(label); paramCount(0) }
            }
            method("revoke.item", "撤回灰条消息项", base, MSG) {
                addCaller { revokeBind() }
            }
        }
    }
}
