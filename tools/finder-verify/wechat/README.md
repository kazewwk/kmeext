# 微信 Finder 离线验证

本报告使用腾讯发布的微信 8.0.78（versionCode 3180，arm64-v8a）。`aapt2 dump badging` 确认包名、版本及 ABI。`apksigner verify --print-certs` 验证通过，签名者为 Tencent。

- [腾讯 APK 原始下载地址](https://dldir1.qq.com/weixin/android/weixin8078android3180_0x28004e32_arm64.apk)
- APK SHA-256 为 `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba`。
- 唯一命中 37/39（94.9%）。[3180 描述符快照](../../../adapters/wechat/src/test/resources/finder-snapshots/3180.json)

## 复现

从 Kmeext 仓库根目录运行。需要 JDK 21、CMake、支持 C++20 的编译器和 zlib 开发库。DexKit 源码和 Maven AAR 都使用 2.3.1。将 `DEXKIT_SOURCE` 设为 DexKit 源码目录。

```sh
mkdir -p ~/work/kmeext-wechat-verify
curl -fL \
  https://dldir1.qq.com/weixin/android/weixin8078android3180_0x28004e32_arm64.apk \
  -o ~/work/kmeext-wechat-verify/wechat-3180.apk
sha256sum ~/work/kmeext-wechat-verify/wechat-3180.apk
cmake -S "$DEXKIT_SOURCE/dexkit/src/main/cpp" \
  -B ~/work/kmeext-wechat-verify/native -DCMAKE_BUILD_TYPE=Release
cmake --build ~/work/kmeext-wechat-verify/native --parallel 4
./gradlew :tools:finder-verify:verifyWechat \
  -PwechatApk="$HOME/work/kmeext-wechat-verify/wechat-3180.apk" \
  -PwechatDexKit="$HOME/work/kmeext-wechat-verify/native" \
  -PwechatSnapshot=adapters/wechat/src/test/resources/finder-snapshots/3180.json
```

Gradle 从 AAR 提取 `classes.jar`，JVM 用本机 JNI 库运行与适配器、管理器相同的 `WechatFinders`。复核时比较本次唯一命中与快照。要录入经过确认的新版本，指定对应的快照路径并加上 `-PwechatWriteSnapshot`。

## 本次命中表

| Key | 命中 | 描述符或失败原因 |
|---|---|---|
| `launcher.resume` | 唯一 | `Lcom/tencent/mm/ui/LauncherUI;->onResume()V` |
| `tabs.selected` | 唯一 | `Lcom/tencent/mm/ui/MainTabUI$TabsAdapter;->onPageSelected(I)V` |
| `tabs.current` | 唯一 | `Lcom/tencent/mm/ui/mogic/WxViewPager;->getCurrentItem()I` |
| `tabs.iconDraw` | 唯一 | `Lcom/tencent/mm/ui/TabIconView;->onDraw(Landroid/graphics/Canvas;)V` |
| `tabs.unread` | 唯一 | `Lcom/tencent/mm/ui/LauncherUIBottomTabView;->k(I)V` |
| `title.refresh` | 唯一 | `Lcom/tencent/mm/ui/HomeUI;->q(I)V` |
| `title.primary` | 唯一 | `Landroidx/appcompat/widget/ActionBarContainer;->setPrimaryBackground(Landroid/graphics/drawable/Drawable;)V` |
| `chat.fragment.content` | 唯一 | `Lcom/tencent/mm/ui/chatting/ChattingUIFragment;->dealContentView(Landroid/view/View;)V` |
| `chat.fragment.resume` | 唯一 | `Lcom/tencent/mm/ui/chatting/BaseChattingUIFragment;->onResume()V` |
| `chat.fragment.pause` | 唯一 | `Lcom/tencent/mm/ui/chatting/BaseChattingUIFragment;->onPause()V` |
| `chat.background` | 唯一 | `Lcom/tencent/mm/ui/chatting/component/v2;->y0()V` |
| `chat.background.image` | 唯一 | `Lcom/tencent/mm/ui/chatting/component/v2;->f:Landroid/widget/ImageView;` |
| `chat.bind` | 唯一 | `Lxl5/g;->h(Lvv5/s0;Lvv5/c;IIZLjava/util/List;)V` |
| `chat.recycle` | 唯一 | `Lcom/tencent/mm/view/recyclerview/WxRecyclerAdapter;->Q0(Lvv5/s0;)V` |
| `chat.message` | 唯一 | `Lhn5/a;->b:Lcom/tencent/mm/storage/e9;` |
| `chat.message.wrapper` | 唯一 | `Lam5/d;->d:Lhn5/a;` |
| `chat.direction` | 唯一 | `Lim/c8;->field_isSend:I` |
| `chat.renderedText` | 唯一 | `Lcom/tencent/neattextview/textview/view/NeatTextView;->a()Ljava/lang/CharSequence;` |
| `input.attached` | 唯一 | `Lcom/tencent/mm/pluginsdk/ui/chat/ChatFooter;->onAttachedToWindow()V` |
| `input.resize` | 唯一 | `Lcom/tencent/mm/pluginsdk/ui/chat/ChatFooter;->C1(I)V` |
| `input.panel` | 唯一 | `Lcom/tencent/mm/pluginsdk/ui/chat/c;->getView(ILandroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;` |
| `list.conversation` | 唯一 | `Ljo5/y0;->getView(ILandroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;` |
| `list.conversation.recycler` | missing | 未找到符合结构的会话转换器。该 APK 的 ListView 绑定已命中 |
| `list.backgroundPaint.draw` | 唯一 | `Lcom/tencent/mm/ui/conversation/ConversationListView;->onDraw(Landroid/graphics/Canvas;)V` |
| `list.backgroundPaint` | 唯一 | `Lcom/tencent/mm/ui/conversation/ConversationListView;->p:Landroid/graphics/Paint;` |
| `contacts.legacy` | 唯一 | `Lcom/tencent/mm/ui/contact/e;->getView(ILandroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;` |
| `contacts.mvvm` | 唯一 | `Lcom/tencent/mm/view/recyclerview/WxRecyclerAdapter;->F0(Lvv5/s0;ILjava/util/List;)V` |
| `contacts.header` | 唯一 | `Lcom/tencent/mm/ui/contact/address/MvvmAddressUIFragment;->R0()V` |
| `settings.preference` | 唯一 | `Lcom/tencent/mm/ui/base/preference/Preference;->t(Landroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;` |
| `settings.bind` | 唯一 | `Lr94/g;->q(Lvv5/s0;Ljava/lang/Object;ILr96/p;)V` |
| `dialog.show` | 唯一 | `Lcom/tencent/mm/ui/widget/dialog/j0;->show()V` |
| `popup.class` | 唯一 | `Lkj5/f5;` |
| `transparent.bounceColor` | 唯一 | `Lcom/tencent/mm/ui/widget/pulldown/WeUIBounceViewV2;->setBgColor(I)V` |
| `transparent.dynamicDraw` | missing | 该类未声明 onDraw。适配器对其继承的 dispatchDraw 按容器背景锁判断 |
| `transparent.gradientDraw` | 唯一 | `Lcom/tencent/mm/dynamicbackground/view/GradientColorBackgroundView;->onDraw(Landroid/graphics/Canvas;)V` |
| `transparent.taskDraw` | 唯一 | `Lcom/tencent/mm/plugin/taskbar/ui/TaskBarBottomView;->onDraw(Landroid/graphics/Canvas;)V` |
| `transparent.profile` | 唯一 | `Lcom/tencent/mm/ui/MoreTabUI;->onViewCreated(Landroid/view/View;Landroid/os/Bundle;)V` |
| `frosted.draw` | 唯一 | `Lcom/tencent/mm/ui/FrostedContentView;->dispatchDraw(Landroid/graphics/Canvas;)V` |
| `frosted.bottomHeight` | 唯一 | `Lcom/tencent/mm/ui/FrostedContentView;->m:I` |

## 适配依据

Hook 锚点与容器范围来自 [微信研究](../../../docs/research/wechat.md)。聊天和会话绑定定位参考 GPL-3.0 WeKit 的 `WeChatMessageViewApi.kt` 和 `WeConversationListViewApi.kt`。底栏重复模糊的行为参考 GPL-3.0 wcx 的 `ReplaceNavigationBar.kt`。页面规则和视图操作为 Kmeext 实现。透明化依据研究文档的容器清单实现。

8.0.78 的离线结果确认了 Dex 描述符。进入聊天、应用 Tinker 补丁、列表复用和玻璃绘制的行为需要在 Android 宿主中验证。
