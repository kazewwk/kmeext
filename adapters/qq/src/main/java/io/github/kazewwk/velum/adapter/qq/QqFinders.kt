package io.github.kazewwk.velum.adapter.qq

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher

/** Shared by the host, manager and desktop verifier. Keys form the adaptation cache schema. */
object QqFinders {
    const val VERSION = 1
    const val PACKAGE = "com.tencent.mobileqq"
    const val MOBILE = PACKAGE
    const val NT = "com.tencent.qqnt"
    const val AIO = "$MOBILE.aio"
    const val SKIN_INFO = "$AIO.msglist.holder.skin.AIOBubbleSkinInfo"
    const val MSG = "$AIO.msg.AIOMsgItem"
    const val CONVERSATION = "$MOBILE.activity.home.Conversation"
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
        val allowFailure: Boolean,
        val constructor: Boolean,
        val field: Boolean = false,
        val candidates: (DexKitBridge) -> List<String>,
    )

    private class Region(private val title: String, private val queries: MutableList<Query>) {
        fun method(
            key: String, owner: String?, result: String, vararg args: String?,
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
            queries += Query("qq.$key", title, !required, name == "<init>") { bridge ->
                bridge.findMethod(query).map { it.descriptor }
            }
        }
    }

    val queries: List<Query> = buildList {
        Region("主页 / 会话列表", this).apply {
            method("main.listBg", LIST_BG, "void", "float", required = true) {
                usingStrings("set bg_texture_theme_version2")
            }
            for (name in listOf("handleSuperThemeBg", "initDynamicTheme", "onPostThemeChanged", "clearStatusBarBg", "setStatusInfoGuideBg")) {
                method("main.$name", CONVERSATION, "void", name = name)
            }
            method("main.titleBar", "$MOBILE.main.api.impl.MainUIHelperApiImpl", "void",
                null, "android.widget.RelativeLayout", null, "boolean", "boolean", name = "updateTitleBar")
            for ((key, pkg) in listOf("refreshTip" to "statustitle.widget", "refreshTipLegacy" to "managers")) {
                method("main.$key", "$MOBILE.$pkg.MsgRefreshTipMgr\$MsgRefreshTipView", "void") {
                    usingEqStrings("0X800C0B0", "dc00898")
                }
            }
            method("list.itemBgPart", null, "void", null, ROW_HOLDER, pkg = "$NT.chats.core.itempart.background") {
                usingEqStrings("BackgroundPart")
            }
            method("list.itemBgInject", null, "void", null, VIEW, pkg = "$NT.chats.core.itempart.background") {
                declaredClass { superClass("$NT.chats.inject.background.a") }
            }
            method("list.itemLayout", "$NT.chats.kit.x2k.ChatRecentContactItemLayout", SWIPE, CTX)
            method("list.holderLayout", ROW_HOLDER, "$NT.chats.core.adapter.holder.i")
            method("list.holderBind", ROW_HOLDER, "void", null, "java.util.List") {
                addInvoke { declaredClass(ROW_HOLDER); paramTypes(null as String?); returnType("void") }
            }
            method("list.pinned", null, "boolean", pkg = "$NT.chats.core.adapter.itemdata") {
                addCaller {
                    returnType("void")
                    paramTypes(null, ROW_HOLDER)
                    usingEqStrings("BackgroundPart")
                }
            }
            method("list.recycle", ROW_HOLDER, "void", name = "onRecycled")
            method("list.color", "$NT.chats.utils.ChatsColorCache", "int", CTX, "int", required = true) {
                usingEqStrings("chats_list_qui_color_switch")
            }
            method("list.littleEar", null, VIEW, CTX, "java.util.Map", pkg = "$NT.chats.main.func.littleear") {
                usingStrings("MainChatOldEarCreator", "recentTabNotificationBarTv")
            }
            val twoLevel = "$NT.chats.view.QQChatListTwoLevelHeader"
            method("list.twoLevelCreate", twoLevel, "void", CTX, "android.util.AttributeSet", name = "<init>")
            method("list.twoLevel", "$MOBILE.activity.home.chats.biz.MiniAppRefreshPart", "void", twoLevel) {
                modifiers(java.lang.reflect.Modifier.PRIVATE)
            }
            val badge = "$MOBILE.quibadge.QUIBadge"
            method("badge.red", badge, "void", "int", name = "setRedNum")
            method("badge.gray", badge, "void", "int", name = "setGrayNum")
            method("list.text", SINGLE_LINE, "void", "java.lang.CharSequence", name = "setText")
            method("list.extendText", SINGLE_LINE, "void", STRING, "int", name = "setExtendText")
            method("list.summary", "$MOBILE.widget.AnimationTextView", "void", "java.lang.CharSequence",
                "android.widget.TextView\$BufferType", name = "setText")
            method("tab.legacy", "$MOBILE.widget.QQTabHost", "void", "int", "boolean", name = "setCurrentTab")
            method("tab.changed", "$MOBILE.activity.home.MainFragment", "void", STRING, name = "onTabChanged")
            method("tab.modern", "$MOBILE.widget.QQTabLayout", "void", "int", "boolean", name = "setCurrentTab")
        }
        Region("聊天 / 气泡", this).apply {
            method("bubble.skinInfo", null, SKIN_INFO, CTX, MSG, pkg = "$AIO.utils") {
                usingEqStrings("MsgElementFilePathExtUtil")
                addInvoke { declaredClass("${SKIN_INFO}\$b"); paramTypes(DRAWABLE); returnType("void") }
            }
            method("bubble.background", SKIN_INFO, "${SKIN_INFO}\$BackgroundImageInfo")
            method("bubble.backgroundSetter", "${SKIN_INFO}\$b", "void", DRAWABLE)
            method("bubble.colors", SKIN_INFO, "${SKIN_INFO}\$c")
            method("bubble.textColor", "$MOBILE.vas.bubble.impl.BubbleTextColorManagerImpl", "int", "int", "int",
                name = "calculateTextColor")
            val ptt = "$AIO.msglist.holder.component.ptt.AIOPttContentComponent"
            method("bubble.ptt", ptt, "void", SKIN_INFO) { usingStrings("updateSkinBubbleInfo voicePrintDrawable:") }
            method("bubble.pttText", ptt, "void", "boolean") { usingStrings("call translatePtt2Text msgId:") }
            method("bubble.bind", "$AIO.msglist.holder.AIOBubbleMsgItemVB", "void", "com.tencent.mvi.base.mvi.MviUIState",
                name = "handleUIState")
            method("bubble.item", "$AIO.msglist.holder.AIOBubbleMsgItemVB", MSG)
            method("bubble.pttView", ptt, VIEW) {
                usingEqStrings("getRoot(...)")
                addInvoke { returnType("androidx.constraintlayout.widget.ConstraintLayout"); paramCount(0) }
            }
            for ((side, binding) in listOf("Peer" to "AioMsgBubbleTemplateLayoutBinding",
                "Self" to "AioSenderBubbleTemplateBinding", "Tips" to "AioViewMsgListGrayTipsTempleteBinding")) {
                method("aio.template$side", null, VIEW, CTX, GROUP, "boolean", pkg = "$AIO.msglist.holder.template") {
                    addInvoke { declaredClass("com.tx.x2j.$binding"); name("<init>") }
                }
            }
            method("aio.root", null, VIEW, null, name = "onCreateView", pkg = "$AIO.reserve1") {
                addInvoke { declaredClass("com.tx.x2j.AioReserve1LayoutBinding"); name("<init>") }
            }
            method("aio.mention", null, "android.text.SpannableString", CTX, STRING, STRING, STRING, STRING,
                "android.widget.EditText", "int", "boolean", "boolean", pkg = "$NT.aio.at") {
                modifiers(java.lang.reflect.Modifier.STATIC)
                usingEqStrings("##")
            }
            val nav = "$AIO.reserve1.navigation.view.AioNavAnimView"
            method("aio.navTip", nav, "void", "$AIO.reserve1.navigation.AIONavCorrelation", STRING, "java.lang.Object") {
                addInvoke { declaredClass("java.util.concurrent.ConcurrentLinkedQueue"); name("clear") }
            }
            method("aio.navText", nav, "void", STRING)
            method("aio.navIcons", nav, "void", DRAWABLE, DRAWABLE, DRAWABLE, DRAWABLE)
            method("aio.navDraw", nav, "void", "android.graphics.Canvas", name = "onDraw")
            // The renderers read the path paints before their text paints. Verify the shape
            // for both the steady and animating states before selecting a paint by position.
            fun navPaint(key: String, stateCount: Int, paintCount: Int, index: Int) {
                add(Query("qq.aio.$key", "聊天 / 气泡", true, false, field = true) { bridge ->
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
            navPaint("navPaint", 1, 3, 2)
            navPaint("navTransitionPaint", 2, 5, 4)
            navPaint("navShadowPaint", 1, 3, 0)
            navPaint("navFillPaint", 1, 3, 1)
            navPaint("navTransitionFillPaint", 2, 5, 2)
            method("aio.sessionResume", "$NT.aio.SplashAIOFragment", "void", name = "onResume")
            method("aio.sessionIntent", "$NT.aio.SplashAIOFragment", "void", "android.content.Intent", name = "onNewIntent")
            method("aio.notifyBlur", "$AIO.notification.background.AIONotificationBlurView", "void",
                "android.graphics.Canvas", name = "onDraw")
            method("aio.notification", "$AIO.notification.newlist.AIONotificationNewVB", "void",
                "com.tencent.mvi.base.mvi.MviUIState", name = "handleUIState")
        }
        Region("联系人", this).apply {
            for ((group, owner) in listOf("troop" to "$MOBILE.activity.contacts.troop.ContactsTroopAdapter",
                "friend" to "$MOBILE.friend.group.GroupListAdapter")) {
                method("contacts.${group}Header", owner, "void", VIEW, "int", name = "configHeaderView")
                method("contacts.${group}Group", owner, VIEW, "int", "boolean", VIEW, GROUP, name = "getGroupView")
            }
            method("contacts.troopChild", "$MOBILE.activity.contacts.troop.ContactsTroopAdapter", VIEW,
                "int", "int", "boolean", VIEW, GROUP, name = "getChildView")
            method("contacts.friendChild", "$MOBILE.friend.group.GroupListFriend", VIEW,
                "int", "int", VIEW, GROUP, "android.view.View\$OnClickListener")
            method("contacts.controller", "$MOBILE.activity.contacts.base.ContactsViewController", "void", "int") {
                addInvoke { name("getFillLightPrimaryStaticDrawable") }
            }
            val contacts = "$MOBILE.friend.contact.ContactsFragment"
            method("contacts.superBg", contacts, "void") { usingStrings("handleSuperThemeBg return, mLlRoot = null") }
            method("contacts.skinBg", contacts, "void", "int") { usingEqStrings("-contacts-") }
            method("contacts.themeChanged", contacts, "void", "int", name = "onPostThemeChanged")
        }
        Region("侧栏 / 启动 / 主题", this).apply {
            method("drawer.scale", "$MOBILE.activity.recent.DrawerFrame", "void", "int", "int") {
                addInvoke { name("setPivotX") }
                addInvoke { name("setScaleX") }
            }
            method("drawer.position", "$MOBILE.activity.recent.DrawerFrame", "void", "boolean", name = "setBgViewVisibility")
            method("popup.plus", "com.tencent.widget.PopupMenuDialog", VIEW, "android.app.Activity", "java.util.List",
                name = "prepareConversationPlusContent")
            method("splash.widget", SPLASH_WIDGET, IMAGE) { usingEqStrings("mLogoImage") }
            method("splash.backgroundImage", SPLASH_WIDGET, IMAGE) { usingEqStrings("mSplashImage") }
            method("splash.image", SPLASH_WIDGET, "void", DRAWABLE, "boolean", name = "setSplashDrawable")
            method("skin.elderly", null, "boolean", pkg = "$MOBILE.eldermode") {
                modifiers(java.lang.reflect.Modifier.STATIC or java.lang.reflect.Modifier.PUBLIC)
                addInvoke { paramTypes("boolean"); returnType("void"); usingEqStrings("key_elder_ui_switch") }
            }
            for ((key, result, feature) in listOf(
                Triple("v2Color", "int", "getColor invalid resId"),
                Triple("v2StateList", COLORS, "getColorStateList invalid resId"),
                Triple("v2Drawable", DRAWABLE, "getDrawable invalid resId"),
            )) {
                method("skin.$key", null, result, CTX, "int", pkg = "com.tencent.theme.v2.loader") {
                    usingStrings(feature)
                }
            }
            method("skin.getColor", SKIN, "int", "int", name = "getColor")
            method("skin.loadColorStateList", SKIN, "com.tencent.theme.SkinnableColorStateList", "int", name = "loadColorStateList")
            method("skin.loadDrawable", SKIN, DRAWABLE, "int", name = "loadDrawable")
            method("skin.notify", SKIN, "void", CTX, name = "notifyUIChanged")
            method("skin.tint", "$MOBILE.vas.theme.api.QUITintHelper", "boolean", "android.graphics.Paint", STRING, STRING, name = "tint")
            method("skin.tokenMap", "$MOBILE.vas.theme.api.QUIUtil", "java.util.Map", name = "getCurrentTokenMap")
            method("skin.blur", BLUR, "void", "boolean", name = "setEnableBlur")
            add(Query("qq.skin.blurEnabled", "侧栏 / 启动 / 主题", true, false) { bridge ->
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
    }
}
