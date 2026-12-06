package io.github.kazewwk.velum.adapter.wechat

import io.github.kazewwk.velum.engine.FinderSpec
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.FieldMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher

/** UI anchors from docs/research/wechat.md, verified against the original APK with DexKit. */
object WechatFinders {
    const val VERSION = 1
    private const val MM = "com.tencent.mm"
    private const val VIEW = "android.view.View"
    private const val GROUP = "android.view.ViewGroup"
    private const val DRAW = "android.graphics.Canvas"
    private const val FROST = "$MM.ui.FrostedContentView"
    private const val FRAGMENT = "$MM.ui.chatting.ChattingUIFragment"
    private const val FRAGMENT_BASE = "$MM.ui.chatting.BaseChattingUIFragment"
    private const val PAGER = "$MM.ui.mogic.WxViewPager"
    private const val BOTTOM = "$MM.ui.LauncherUIBottomTabView"
    private const val FOOTER = "$MM.pluginsdk.ui.chat.ChatFooter"
    private const val NEAT = "com.tencent.neattextview.textview.view.NeatTextView"
    private const val CONVERSATION_TAG = "MicroMsg.ConversationAdapter.MvvmConversationAdapter"

    val specs: List<FinderSpec> = listOf(
        known("launcher.resume", "$MM.ui.LauncherUI", "onResume", "void"),
        known("tabs.selected", "$MM.ui.MainTabUI\$TabsAdapter", "onPageSelected", "void", "int"),
        known("tabs.current", PAGER, "getCurrentItem", "int"),
        known("tabs.iconDraw", "$MM.ui.TabIconView", "onDraw", "void", DRAW),
        method("tabs.unread") {
            declaredClass = BOTTOM
            returns("void", "int")
            usingEqStrings("updateMainTabUnread %d")
        },
        method("title.refresh") {
            declaredClass = "$MM.ui.HomeUI"
            returns("void", "int")
            usingEqStrings("setActionBarColor")
        },
        known("title.primary", "androidx.appcompat.widget.ActionBarContainer", "setPrimaryBackground",
            "void", "android.graphics.drawable.Drawable"),
        known("chat.fragment.content", FRAGMENT, "dealContentView", "void", VIEW),
        known("chat.fragment.resume", FRAGMENT_BASE, "onResume", "void"),
        known("chat.fragment.pause", FRAGMENT_BASE, "onPause", "void"),
        method("chat.background") { chatBackground() },
        FinderSpec.field("chat.background.image", allowFailure = true) {
            matcher {
                type = "android.widget.ImageView"
                declaredClass { addMethod { chatBackground() } }
                addReadMethod {
                    returns("void", "int")
                    addInvoke { declaredClass = VIEW; name = "setBackgroundColor"; returns("void", "int") }
                    addInvoke {
                        declaredClass = "android.widget.ImageView"
                        name = "setImageDrawable"
                        returns("void", "android.graphics.drawable.Drawable")
                    }
                }
            }
        },
        method("chat.bind") { bindMessage() },
        method("chat.recycle") {
            declaredClass = "$MM.view.recyclerview.WxRecyclerAdapter"
            returns("void", null)
            usingEqStrings("rvnotify-test-onViewRecycled viewType=")
        },
        FinderSpec.field("chat.message", allowFailure = true) { matcher { storageMessage() } },
        FinderSpec.field("chat.message.wrapper", allowFailure = true) {
            matcher {
                type { addField { storageMessage() } }
                addReadMethod { bindMessage() }
            }
        },
        FinderSpec.field("chat.direction", allowFailure = true) {
            matcher {
                name = "field_isSend"
                type = "int"
                declaredClass {
                    addField { name = "field_talker"; type = "java.lang.String" }
                    addMethod { name = "getMsgId"; returns("long") }
                }
            }
        },
        method("chat.renderedText") {
            declaredClass = NEAT
            returns("java.lang.CharSequence")
            addNoneOf { name = "getHint" }
        },
        known("input.attached", FOOTER, "onAttachedToWindow", "void"),
        method("input.resize") {
            declaredClass = FOOTER
            returns("void", "int")
            usingEqStrings("[refreshBottomHeight] keyborPx:%d")
        },
        method("input.panel") {
            listGetView()
            declaredClass { usingEqStrings("MicroMsg.AppGrid") }
        },
        method("list.conversation") {
            listGetView()
            declaredClass { usingEqStrings(CONVERSATION_TAG) }
        },
        method("list.conversation.recycler") {
            returns("void", null, null, "int", "int", "boolean", "java.util.List")
            declaredClass { usingEqStrings(CONVERSATION_TAG) }
        },
        known("list.backgroundPaint.draw", "$MM.ui.conversation.ConversationListView", "onDraw", "void", DRAW),
        FinderSpec.field("list.backgroundPaint", allowFailure = true) {
            matcher {
                declaredClass = "$MM.ui.conversation.ConversationListView"
                type = "android.graphics.Paint"
                addReadMethod { name = "onDraw"; returns("void", DRAW) }
            }
        },
        method("contacts.legacy") {
            listGetView()
            declaredClass { usingEqStrings("MicroMsg.AddressAdapter") }
        },
        method("contacts.mvvm") {
            declaredClass = "$MM.view.recyclerview.WxRecyclerAdapter"
            returns("void", null, "int", "java.util.List")
            addInvoke { declaredClass = "$MM.view.recyclerview.WxRecyclerAdapter"; returns("void", VIEW, null, "int") }
        },
        method("contacts.header") {
            declaredClass = "$MM.ui.contact.address.MvvmAddressUIFragment"
            returns("void")
            usingEqStrings("reportAddressHeaderExp SKIP reason=view_not_init")
        },
        method("settings.preference") {
            declaredClass = "$MM.ui.base.preference.Preference"
            returns(VIEW, VIEW, GROUP)
        },
        method("settings.bind") {
            returns("void", null, "java.lang.Object", "int", null)
            usingEqStrings("setOptionView", "com/tencent/mm/plugin/setting/ui/setting_new/base/BaseSettingConvert")
        },
        method("dialog.show") {
            name = "show"
            returns("void")
            declaredClass {
                className("$MM.ui.widget.dialog.", StringMatchType.StartsWith)
                superClass("android.app.Dialog")
                addMethod { name = "dismiss"; returns("void"); usingEqStrings("dialog dismiss error!") }
            }
        },
        FinderSpec.clazz("popup.class", allowFailure = true) {
            matcher {
                superClass("android.widget.PopupWindow")
                usingEqStrings("MicroMsg.MMPopupWindow")
            }
        },
        known("transparent.bounceColor", "$MM.ui.widget.pulldown.WeUIBounceViewV2", "setBgColor", "void", "int"),
        known("transparent.dynamicDraw", "$MM.plugin.multitask.ui.bg.DynamicBgContainer", "onDraw", "void", DRAW),
        known("transparent.gradientDraw", "$MM.dynamicbackground.view.GradientColorBackgroundView", "onDraw", "void", DRAW),
        known("transparent.taskDraw", "$MM.plugin.taskbar.ui.TaskBarBottomView", "onDraw", "void", DRAW),
        known("transparent.profile", "$MM.ui.MoreTabUI", "onViewCreated", "void", VIEW, "android.os.Bundle"),
        known("frosted.draw", FROST, "dispatchDraw", "void", DRAW),
        FinderSpec.field("frosted.bottomHeight", allowFailure = true) {
            matcher {
                declaredClass = FROST
                type = "int"
                addReadMethod { name = "getBottomBlurAreaHeight"; returns("int") }
                addWriteMethod { name = "setBottomBlurAreaHeight"; returns("void", "int") }
            }
        },
    )

    private fun method(key: String, matcher: MethodMatcher.() -> Unit) =
        FinderSpec.method(key, allowFailure = true) { matcher(matcher) }

    private fun known(key: String, owner: String, member: String, result: String, vararg args: String) =
        method(key) {
            declaredClass = owner
            name = member
            returns(result, *args)
        }

    private fun MethodMatcher.returns(result: String, vararg args: String?) {
        returnType = result
        paramTypes(*args)
    }

    private fun MethodMatcher.listGetView() {
        name = "getView"
        returns(VIEW, "int", VIEW, GROUP)
    }

    private fun MethodMatcher.chatBackground() {
        returns("void")
        usingEqStrings("MicroMsg.ChattingUI.ChattingBackgroundComponent", "initBackground: info:%s bgId:%s")
    }

    private fun MethodMatcher.bindMessage() {
        returns("void", null, null, "int", "int", "boolean", "java.util.List")
        usingEqStrings("MicroMsg.MvvmChattingItem", "[onBindView] finish position:")
    }

    private fun FieldMatcher.storageMessage() {
        type {
            className("$MM.storage.", StringMatchType.StartsWith)
            addMethod { name = "getType"; returns("int") }
            addMethod { name = "getCreateTime"; returns("long") }
        }
        addReadMethod { bindMessage() }
    }
}
