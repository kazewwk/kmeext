package io.github.kazewwk.kmeext.adapter.wechat

import io.github.kazewwk.kmeext.engine.FinderSpec
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.FieldMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher

/** UI anchors from docs/research/wechat.md, verified against the original APK with DexKit. */
object WechatFinders {
    const val VERSION = 2
    private const val MM = "com.tencent.mm"
    private const val VIEW = "android.view.View"
    private const val GROUP = "android.view.ViewGroup"
    private const val DRAW = "android.graphics.Canvas"
    private const val BOUNCE = "$MM.ui.widget.pulldown.WeUIBounceViewV2"
    private const val FROST = "$MM.ui.FrostedContentView"
    private const val FRAGMENT = "$MM.ui.chatting.ChattingUIFragment"
    private const val FRAGMENT_BASE = "$MM.ui.chatting.BaseChattingUIFragment"
    private const val PAGER = "$MM.ui.mogic.WxViewPager"
    private const val BOTTOM = "$MM.ui.LauncherUIBottomTabView"
    private const val FOOTER = "$MM.pluginsdk.ui.chat.ChatFooter"
    private const val NEAT = "com.tencent.neattextview.textview.view.NeatTextView"
    private const val CONVERSATION_TAG = "MicroMsg.ConversationAdapter.MvvmConversationAdapter"

    val specs: List<FinderSpec> = listOf(
        known("launcher.resume", "主页恢复", "$MM.ui.LauncherUI", "onResume", "void"),
        known("tabs.selected", "底栏标签切换", "$MM.ui.MainTabUI\$TabsAdapter", "onPageSelected", "void", "int"),
        known("tabs.current", "当前底栏标签", PAGER, "getCurrentItem", "int"),
        known("tabs.iconDraw", "底栏图标", "$MM.ui.TabIconView", "onDraw", "void", DRAW),
        method("tabs.unread", "底栏未读角标") {
            declaredClass = BOTTOM
            returns("void", "int")
            usingEqStrings("updateMainTabUnread %d")
        },
        method("title.refresh", "主页标题栏配色") {
            declaredClass = "$MM.ui.HomeUI"
            returns("void", "int")
            usingEqStrings("setActionBarColor")
        },
        known("title.primary", "标题栏背景", "androidx.appcompat.widget.ActionBarContainer", "setPrimaryBackground",
            "void", "android.graphics.drawable.Drawable"),
        known("chat.fragment.content", "聊天页容器", FRAGMENT, "dealContentView", "void", VIEW),
        known("chat.fragment.resume", "聊天页恢复", FRAGMENT_BASE, "onResume", "void"),
        known("chat.fragment.pause", "聊天页离开", FRAGMENT_BASE, "onPause", "void"),
        method("chat.background", "聊天背景初始化") { chatBackground() },
        FinderSpec.field("chat.background.image", allowFailure = true, title = "聊天背景图") {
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
        method("chat.bind", "聊天气泡绑定") { bindMessage() },
        method("chat.recycle", "聊天行复用") {
            declaredClass = "$MM.view.recyclerview.WxRecyclerAdapter"
            returns("void", null)
            usingEqStrings("rvnotify-test-onViewRecycled viewType=")
        },
        FinderSpec.field("chat.message", allowFailure = true, title = "聊天消息项") { matcher { storageMessage() } },
        FinderSpec.field("chat.message.wrapper", allowFailure = true, title = "聊天消息容器") {
            matcher {
                type { addField { storageMessage() } }
                addReadMethod { bindMessage() }
            }
        },
        FinderSpec.field("chat.direction", allowFailure = true, title = "消息收发方向") {
            matcher {
                name = "field_isSend"
                type = "int"
                declaredClass {
                    addField { name = "field_talker"; type = "java.lang.String" }
                    addMethod { name = "getMsgId"; returns("long") }
                }
            }
        },
        method("chat.renderedText", "气泡文字") {
            declaredClass = NEAT
            returns("java.lang.CharSequence")
            addNoneOf { name = "getHint" }
        },
        known("input.attached", "输入栏挂载", FOOTER, "onAttachedToWindow", "void"),
        method("input.resize", "输入栏高度") {
            declaredClass = FOOTER
            returns("void", "int")
            usingEqStrings("[refreshBottomHeight] keyborPx:%d")
        },
        method("input.panel", "输入栏功能面板") {
            listGetView()
            declaredClass { usingEqStrings("MicroMsg.AppGrid") }
        },
        method("list.conversation", "会话列表行") {
            listGetView()
            declaredClass { usingEqStrings(CONVERSATION_TAG) }
        },
        method("list.conversation.recycler", "会话列表行（复用布局）") {
            returns("void", null, null, "int", "int", "boolean", "java.util.List")
            declaredClass { usingEqStrings(CONVERSATION_TAG) }
        },
        known("list.backgroundPaint.draw", "会话列表背景绘制", "$MM.ui.conversation.ConversationListView", "onDraw", "void", DRAW),
        FinderSpec.field("list.backgroundPaint", allowFailure = true, title = "会话列表背景画笔") {
            matcher {
                declaredClass = "$MM.ui.conversation.ConversationListView"
                type = "android.graphics.Paint"
                addReadMethod { name = "onDraw"; returns("void", DRAW) }
            }
        },
        method("contacts.legacy", "旧版联系人列表") {
            listGetView()
            declaredClass { usingEqStrings("MicroMsg.AddressAdapter") }
        },
        method("contacts.mvvm", "新版联系人列表") {
            declaredClass = "$MM.view.recyclerview.WxRecyclerAdapter"
            returns("void", null, "int", "java.util.List")
            addInvoke { declaredClass = "$MM.view.recyclerview.WxRecyclerAdapter"; returns("void", VIEW, null, "int") }
        },
        method("contacts.header", "联系人列表页头") {
            declaredClass = "$MM.ui.contact.address.MvvmAddressUIFragment"
            returns("void")
            usingEqStrings("reportAddressHeaderExp SKIP reason=view_not_init")
        },
        method("settings.preference", "设置页偏好项") {
            declaredClass = "$MM.ui.base.preference.Preference"
            returns(VIEW, VIEW, GROUP)
        },
        method("settings.bind", "设置行绑定") {
            returns("void", null, "java.lang.Object", "int", null)
            usingEqStrings("setOptionView", "com/tencent/mm/plugin/setting/ui/setting_new/base/BaseSettingConvert")
        },
        method("dialog.show", "对话框") {
            name = "show"
            returns("void")
            declaredClass {
                className("$MM.ui.widget.dialog.", StringMatchType.StartsWith)
                superClass("android.app.Dialog")
                addMethod { name = "dismiss"; returns("void"); usingEqStrings("dialog dismiss error!") }
            }
        },
        FinderSpec.clazz("popup.class", allowFailure = true, title = "弹出菜单") {
            matcher {
                superClass("android.widget.PopupWindow")
                usingEqStrings("MicroMsg.MMPopupWindow")
            }
        },
        known("transparent.bounceColor", "下拉回弹背景", BOUNCE, "setBgColor", "void", "int"),
        FinderSpec.field("panel.bounceBackdrop", allowFailure = true, title = "下拉回弹色承载层") {
            matcher {
                declaredClass = BOUNCE
                type = VIEW
                addReadMethod {
                    declaredClass = BOUNCE
                    returns("void", VIEW, "int")
                    addInvoke { declaredClass = VIEW; name = "setBackground"; returns("void", "android.graphics.drawable.Drawable") }
                }
            }
        },
        FinderSpec.clazz("transparent.dynamicContainer", allowFailure = true, title = "多任务动态背景容器") {
            matcher {
                className("$MM.plugin.multitask.ui.bg.DynamicBgContainer")
                superClass("android.widget.FrameLayout")
                addMethod {
                    name = "getGradientBgView"
                    returns("$MM.dynamicbackground.view.GradientColorBackgroundView")
                }
            }
        },
        known("transparent.gradientDraw", "渐变背景", "$MM.dynamicbackground.view.GradientColorBackgroundView", "onDraw", "void", DRAW),
        known("transparent.taskDraw", "任务栏背景", "$MM.plugin.taskbar.ui.TaskBarBottomView", "onDraw", "void", DRAW),
        known("transparent.profile", "我页背景", "$MM.ui.MoreTabUI", "onViewCreated", "void", VIEW, "android.os.Bundle"),
        known("frosted.draw", "毛玻璃容器绘制", FROST, "dispatchDraw", "void", DRAW),
        FinderSpec.field("frosted.bottomHeight", allowFailure = true, title = "底栏毛玻璃高度") {
            matcher {
                declaredClass = FROST
                type = "int"
                addReadMethod { name = "getBottomBlurAreaHeight"; returns("int") }
                addWriteMethod { name = "setBottomBlurAreaHeight"; returns("void", "int") }
            }
        },
    )

    private fun method(key: String, title: String, matcher: MethodMatcher.() -> Unit) =
        FinderSpec.method(key, allowFailure = true, title = title) { matcher(matcher) }

    private fun known(key: String, title: String, owner: String, member: String, result: String, vararg args: String) =
        method(key, title) {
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
