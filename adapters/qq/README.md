# QQ NT 适配

运行时、管理器预跑和桌面验证使用同一份 `QqFinders`。运行时从 `callApplicationOnCreate` 返回后读取 Application 的 ClassLoader。管理器生成原版 APK 的预跑缓存，宿主以 versionCode、base.apk 元数据和 QFix／RFix／Tinker 补丁文件哈希判定该缓存是否可用。

## 离线验证

| QQ | versionCode | APK SHA-256 | 唯一命中 | 必需项失败 |
| --- | ---: | --- | ---: | ---: |
| 9.3.70 | 16410 | `e8c28713b740c18246989d47916d9fbbad06d440778a5aab3f4e108a2423e55c` | 84/84 | 0 |
| 9.3.90 | 17090 | `638b2b6fe53b7c363b8f225e172259641b4af005a5410f4f3c010cbcb291563c` | 84/84 | 0 |

9.3.90 取自腾讯 QQ 下载站移动端配置的 Android 64 位下载地址。扫描样本都留在工作树外。[腾讯 QQ 下载配置](https://qq-web.cdn-go.cn/im.qq.com_new/latest/rainbow/mobileConfig.json)

本次用 DexKit 2.3.1 的桌面 JNI（源码版本 `57701b7`）。在 Linux 上可用同版源码运行以下命令。使用 JDK 21，将 `DEXKIT_SOURCE` 设为 DexKit 源码目录，将 `qq_apk` 设为 9.3.70 样本的绝对路径。

```bash
cmake -S "$DEXKIT_SOURCE/dexkit/src/main/cpp" -B /tmp/kmeext-qq-dexkit-make -DCMAKE_BUILD_TYPE=Release
cmake --build /tmp/kmeext-qq-dexkit-make -j 4
./gradlew :tools:finder-verify:verifyQq --args="/tmp/kmeext-qq-dexkit-make/libdexkit.so \"$qq_apk\" /tmp/kmeext-qq-16410.json adapters/qq/src/test/resources/finder-snapshots/16410.json"
```

验证器逐个输出候选数和描述符。零个候选为 `missing`，多个为 `ambiguous`。9.3.70 的 JSON 快照只包含 key 与唯一描述符。可传入较新 APK 并省略最后一个参数，单独生成候选快照。

## 界面覆盖

| 区域 | 使用的宿主落点和主题槽位 |
| --- | --- |
| 全局／主页 | 两种 Tab 框架、全局与页面背景、状态栏、顶／底栏、滚动进度、装饰层和布局边距。从皮肤引擎、v2 loader、QUI 与会话列表颜色出口回填 RGB。 |
| 会话列表 | 各文字角色、扩展时间标签、两类角标、卡片内缩、三种侧滑操作、置顶样式及图标和宿主加号菜单。旧布局和新布局按原生控件绑定。 |
| 聊天 | 默认气泡结果、视图层回退、语音和灰条模板、顶栏与在线状态、提示条、输入框文字与底图、输入和发送图标、更多面板及长按菜单。输入与渲染消息进入引擎彩蛋触发器。 |
| 侧栏／联系人 | 侧栏资料、菜单分组和底栏、头像与菜单图标。联系人顶部卡片、群／好友行和分组头。 |
| 二级页／设置／对话框 | 群助手与合并转发背景、原生条目、导航和可识别的设置图标。QQ 对话框标题、正文、分割线、按钮及关闭图标。 |
| 启动／登录 | 启动背景与标志，以及可识别的登录按钮图。登录界面排除全局背景与透明化。 |

宿主未暴露可辨认原生图标的条目会沿用 QQ 图标。消息盒子、部分设置行、菜单图标和输入栏变体依赖宿主视图类型、控件文字或无障碍描述，语言与远端布局变化可能影响命中。Kmeer 自有面板入口、按钮重排和铃声按 `kmeer-slots.md` 的排除定义处理。侧栏的主页缩放沿用 QQ 的动画。

真机需确认 x2j 和远端布局分支、加号／长按弹层、滚动和 IME、增值／语音气泡、登录与冷启动、原生模糊恢复、热补丁缓存失效和切换会话时输入监听解绑。两份 APK 的 DexKit 命中率衡量描述符解析，真机呈现要在对应 QQ 界面确认。

## Finder 命中表

右侧为 17090 的独立扫描结果。描述符一致时标作“同 16410”。

### 主页 / 会话列表

| key | 16410 命中 | 16410 描述符或失败原因 | 17090 命中 | 17090 描述符或失败原因 |
| --- | ---: | --- | ---: | --- |
| `qq.main.listBg` | 1 | `Lcom/tencent/mobileqq/activity/home/view/ListViewBackgroundView;->J(F)V` | 1 | `Lcom/tencent/mobileqq/activity/home/view/ListViewBackgroundView;->E(F)V` |
| `qq.main.handleSuperThemeBg` | 1 | `Lcom/tencent/mobileqq/activity/home/Conversation;->handleSuperThemeBg()V` | 1 | 同 16410 |
| `qq.main.initDynamicTheme` | 1 | `Lcom/tencent/mobileqq/activity/home/Conversation;->initDynamicTheme()V` | 1 | 同 16410 |
| `qq.main.onPostThemeChanged` | 1 | `Lcom/tencent/mobileqq/activity/home/Conversation;->onPostThemeChanged()V` | 1 | 同 16410 |
| `qq.main.clearStatusBarBg` | 1 | `Lcom/tencent/mobileqq/activity/home/Conversation;->clearStatusBarBg()V` | 1 | 同 16410 |
| `qq.main.setStatusInfoGuideBg` | 1 | `Lcom/tencent/mobileqq/activity/home/Conversation;->setStatusInfoGuideBg()V` | 1 | 同 16410 |
| `qq.main.titleBar` | 1 | `Lcom/tencent/mobileqq/main/api/impl/MainUIHelperApiImpl;->updateTitleBar(Lcom/tencent/mobileqq/app/Frame;Landroid/widget/RelativeLayout;Lcom/tencent/mobileqq/resconfig/MainResourceConfig;ZZ)V` | 1 | 同 16410 |
| `qq.main.refreshTip` | 1 | `Lcom/tencent/mobileqq/statustitle/widget/MsgRefreshTipMgr$MsgRefreshTipView;->a()V` | 1 | 同 16410 |
| `qq.main.refreshTipLegacy` | 1 | `Lcom/tencent/mobileqq/managers/MsgRefreshTipMgr$MsgRefreshTipView;->b()V` | 1 | 同 16410 |
| `qq.list.itemBgPart` | 1 | `Lcom/tencent/qqnt/chats/core/itempart/background/a;->a(Lcom/tencent/qqnt/chats/core/adapter/itemdata/j;Lcom/tencent/qqnt/chats/core/adapter/holder/RecentContactItemHolder;)V` | 1 | 同 16410 |
| `qq.list.itemBgInject` | 1 | `Lcom/tencent/qqnt/chats/core/itempart/background/b;->a(Lcom/tencent/qqnt/chats/core/adapter/itemdata/j;Landroid/view/View;)V` | 1 | 同 16410 |
| `qq.list.itemLayout` | 1 | `Lcom/tencent/qqnt/chats/kit/x2k/ChatRecentContactItemLayout;->m(Landroid/content/Context;)Lcom/tencent/qqnt/widget/SwipeMenuLayout;` | 1 | 同 16410 |
| `qq.list.holderLayout` | 1 | `Lcom/tencent/qqnt/chats/core/adapter/holder/RecentContactItemHolder;->u()Lcom/tencent/qqnt/chats/core/adapter/holder/i;` | 1 | 同 16410 |
| `qq.list.holderBind` | 1 | `Lcom/tencent/qqnt/chats/core/adapter/holder/RecentContactItemHolder;->m(Lcom/tencent/qqnt/chats/core/adapter/itemdata/b;Ljava/util/List;)V` | 1 | 同 16410 |
| `qq.list.pinned` | 1 | `Lcom/tencent/qqnt/chats/core/adapter/itemdata/j;->E()Z` | 1 | `Lcom/tencent/qqnt/chats/core/adapter/itemdata/j;->F()Z` |
| `qq.list.recycle` | 1 | `Lcom/tencent/qqnt/chats/core/adapter/holder/RecentContactItemHolder;->onRecycled()V` | 1 | 同 16410 |
| `qq.list.color` | 1 | `Lcom/tencent/qqnt/chats/utils/ChatsColorCache;->m(Landroid/content/Context;I)I` | 1 | 同 16410 |
| `qq.list.littleEar` | 1 | `Lcom/tencent/qqnt/chats/main/func/littleear/j;->a(Landroid/content/Context;Ljava/util/Map;)Landroid/view/View;` | 1 | 同 16410 |
| `qq.list.twoLevelCreate` | 1 | `Lcom/tencent/qqnt/chats/view/QQChatListTwoLevelHeader;-><init>(Landroid/content/Context;Landroid/util/AttributeSet;)V` | 1 | 同 16410 |
| `qq.list.twoLevel` | 1 | `Lcom/tencent/mobileqq/activity/home/chats/biz/MiniAppRefreshPart;->Ya(Lcom/tencent/qqnt/chats/view/QQChatListTwoLevelHeader;)V` | 1 | `Lcom/tencent/mobileqq/activity/home/chats/biz/MiniAppRefreshPart;->ib(Lcom/tencent/qqnt/chats/view/QQChatListTwoLevelHeader;)V` |
| `qq.badge.red` | 1 | `Lcom/tencent/mobileqq/quibadge/QUIBadge;->setRedNum(I)V` | 1 | 同 16410 |
| `qq.badge.gray` | 1 | `Lcom/tencent/mobileqq/quibadge/QUIBadge;->setGrayNum(I)V` | 1 | 同 16410 |
| `qq.list.text` | 1 | `Lcom/tencent/widget/SingleLineTextView;->setText(Ljava/lang/CharSequence;)V` | 1 | 同 16410 |
| `qq.list.extendText` | 1 | `Lcom/tencent/widget/SingleLineTextView;->setExtendText(Ljava/lang/String;I)V` | 1 | 同 16410 |
| `qq.list.summary` | 1 | `Lcom/tencent/mobileqq/widget/AnimationTextView;->setText(Ljava/lang/CharSequence;Landroid/widget/TextView$BufferType;)V` | 1 | 同 16410 |
| `qq.tab.legacy` | 1 | `Lcom/tencent/mobileqq/widget/QQTabHost;->setCurrentTab(IZ)V` | 1 | 同 16410 |
| `qq.tab.changed` | 1 | `Lcom/tencent/mobileqq/activity/home/MainFragment;->onTabChanged(Ljava/lang/String;)V` | 1 | 同 16410 |
| `qq.tab.modern` | 1 | `Lcom/tencent/mobileqq/widget/QQTabLayout;->setCurrentTab(IZ)V` | 1 | 同 16410 |

### 聊天 / 气泡

| key | 16410 命中 | 16410 描述符或失败原因 | 17090 命中 | 17090 描述符或失败原因 |
| --- | ---: | --- | ---: | --- |
| `qq.bubble.skinInfo` | 1 | `Lcom/tencent/mobileqq/aio/utils/q;->g(Landroid/content/Context;Lcom/tencent/mobileqq/aio/msg/AIOMsgItem;)Lcom/tencent/mobileqq/aio/msglist/holder/skin/AIOBubbleSkinInfo;` | 1 | 同 16410 |
| `qq.bubble.background` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/skin/AIOBubbleSkinInfo;->a()Lcom/tencent/mobileqq/aio/msglist/holder/skin/AIOBubbleSkinInfo$BackgroundImageInfo;` | 1 | 同 16410 |
| `qq.bubble.backgroundSetter` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/skin/AIOBubbleSkinInfo$b;->c(Landroid/graphics/drawable/Drawable;)V` | 1 | 同 16410 |
| `qq.bubble.colors` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/skin/AIOBubbleSkinInfo;->e()Lcom/tencent/mobileqq/aio/msglist/holder/skin/AIOBubbleSkinInfo$c;` | 1 | 同 16410 |
| `qq.bubble.textColor` | 1 | `Lcom/tencent/mobileqq/vas/bubble/impl/BubbleTextColorManagerImpl;->calculateTextColor(II)I` | 1 | 同 16410 |
| `qq.bubble.ptt` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/component/ptt/AIOPttContentComponent;->q3(Lcom/tencent/mobileqq/aio/msglist/holder/skin/AIOBubbleSkinInfo;)V` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/component/ptt/AIOPttContentComponent;->r3(Lcom/tencent/mobileqq/aio/msglist/holder/skin/AIOBubbleSkinInfo;)V` |
| `qq.bubble.pttText` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/component/ptt/AIOPttContentComponent;->g3(Z)V` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/component/ptt/AIOPttContentComponent;->h3(Z)V` |
| `qq.bubble.bind` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/AIOBubbleMsgItemVB;->handleUIState(Lcom/tencent/mvi/base/mvi/MviUIState;)V` | 1 | 同 16410 |
| `qq.bubble.item` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/AIOBubbleMsgItemVB;->Z1()Lcom/tencent/mobileqq/aio/msg/AIOMsgItem;` | 1 | 同 16410 |
| `qq.bubble.pttView` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/component/ptt/AIOPttContentComponent;->Q1()Landroid/view/View;` | 1 | 同 16410 |
| `qq.aio.templatePeer` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/template/g;->d(Landroid/content/Context;Landroid/view/ViewGroup;Z)Landroid/view/View;` | 1 | 同 16410 |
| `qq.aio.templateSelf` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/template/l;->d(Landroid/content/Context;Landroid/view/ViewGroup;Z)Landroid/view/View;` | 1 | 同 16410 |
| `qq.aio.templateTips` | 1 | `Lcom/tencent/mobileqq/aio/msglist/holder/template/n;->d(Landroid/content/Context;Landroid/view/ViewGroup;Z)Landroid/view/View;` | 1 | 同 16410 |
| `qq.aio.root` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/b;->onCreateView(Lcom/tencent/mvi/api/help/a;)Landroid/view/View;` | 1 | 同 16410 |
| `qq.aio.mention` | 1 | `Lcom/tencent/qqnt/aio/at/a;->l(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Landroid/widget/EditText;IZZ)Landroid/text/SpannableString;` | 1 | 同 16410 |
| `qq.aio.navTip` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->L(Lcom/tencent/mobileqq/aio/reserve1/navigation/AIONavCorrelation;Ljava/lang/String;Ljava/lang/Object;)V` | 1 | 同 16410 |
| `qq.aio.navText` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->x(Ljava/lang/String;)V` | 1 | 同 16410 |
| `qq.aio.navIcons` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->H(Landroid/graphics/drawable/Drawable;Landroid/graphics/drawable/Drawable;Landroid/graphics/drawable/Drawable;Landroid/graphics/drawable/Drawable;)V` | 1 | 同 16410 |
| `qq.aio.navDraw` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->onDraw(Landroid/graphics/Canvas;)V` | 1 | 同 16410 |
| `qq.aio.navPaint` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->u:Landroid/graphics/Paint;` | 1 | 同 16410 |
| `qq.aio.navTransitionPaint` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->w:Landroid/graphics/Paint;` | 1 | 同 16410 |
| `qq.aio.navShadowPaint` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->t:Landroid/graphics/Paint;` | 1 | 同 16410 |
| `qq.aio.navFillPaint` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->v:Landroid/graphics/Paint;` | 1 | 同 16410 |
| `qq.aio.navTransitionFillPaint` | 1 | `Lcom/tencent/mobileqq/aio/reserve1/navigation/view/AioNavAnimView;->x:Landroid/graphics/Paint;` | 1 | 同 16410 |
| `qq.aio.sessionResume` | 1 | `Lcom/tencent/qqnt/aio/SplashAIOFragment;->onResume()V` | 1 | 同 16410 |
| `qq.aio.sessionIntent` | 1 | `Lcom/tencent/qqnt/aio/SplashAIOFragment;->onNewIntent(Landroid/content/Intent;)V` | 1 | 同 16410 |
| `qq.aio.notifyBlur` | 1 | `Lcom/tencent/mobileqq/aio/notification/background/AIONotificationBlurView;->onDraw(Landroid/graphics/Canvas;)V` | 1 | 同 16410 |
| `qq.aio.notification` | 1 | `Lcom/tencent/mobileqq/aio/notification/newlist/AIONotificationNewVB;->handleUIState(Lcom/tencent/mvi/base/mvi/MviUIState;)V` | 1 | 同 16410 |

### 联系人

| key | 16410 命中 | 16410 描述符或失败原因 | 17090 命中 | 17090 描述符或失败原因 |
| --- | ---: | --- | ---: | --- |
| `qq.contacts.troopHeader` | 1 | `Lcom/tencent/mobileqq/activity/contacts/troop/ContactsTroopAdapter;->configHeaderView(Landroid/view/View;I)V` | 1 | 同 16410 |
| `qq.contacts.troopGroup` | 1 | `Lcom/tencent/mobileqq/activity/contacts/troop/ContactsTroopAdapter;->getGroupView(IZLandroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;` | 1 | 同 16410 |
| `qq.contacts.friendHeader` | 1 | `Lcom/tencent/mobileqq/friend/group/GroupListAdapter;->configHeaderView(Landroid/view/View;I)V` | 1 | 同 16410 |
| `qq.contacts.friendGroup` | 1 | `Lcom/tencent/mobileqq/friend/group/GroupListAdapter;->getGroupView(IZLandroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;` | 1 | 同 16410 |
| `qq.contacts.troopChild` | 1 | `Lcom/tencent/mobileqq/activity/contacts/troop/ContactsTroopAdapter;->getChildView(IIZLandroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;` | 1 | 同 16410 |
| `qq.contacts.friendChild` | 1 | `Lcom/tencent/mobileqq/friend/group/GroupListFriend;->a(IILandroid/view/View;Landroid/view/ViewGroup;Landroid/view/View$OnClickListener;)Landroid/view/View;` | 1 | 同 16410 |
| `qq.contacts.controller` | 1 | `Lcom/tencent/mobileqq/activity/contacts/base/ContactsViewController;->h0(I)V` | 1 | `Lcom/tencent/mobileqq/activity/contacts/base/ContactsViewController;->m0(I)V` |
| `qq.contacts.superBg` | 1 | `Lcom/tencent/mobileqq/friend/contact/ContactsFragment;->Ve()V` | 1 | `Lcom/tencent/mobileqq/friend/contact/ContactsFragment;->Rf()V` |
| `qq.contacts.skinBg` | 1 | `Lcom/tencent/mobileqq/friend/contact/ContactsFragment;->ef(I)V` | 1 | `Lcom/tencent/mobileqq/friend/contact/ContactsFragment;->ag(I)V` |
| `qq.contacts.themeChanged` | 1 | `Lcom/tencent/mobileqq/friend/contact/ContactsFragment;->onPostThemeChanged(I)V` | 1 | 同 16410 |

### 侧栏 / 启动 / 主题

| key | 16410 命中 | 16410 描述符或失败原因 | 17090 命中 | 17090 描述符或失败原因 |
| --- | ---: | --- | ---: | --- |
| `qq.drawer.scale` | 1 | `Lcom/tencent/mobileqq/activity/recent/DrawerFrame;->d(II)V` | 1 | 同 16410 |
| `qq.drawer.position` | 1 | `Lcom/tencent/mobileqq/activity/recent/DrawerFrame;->setBgViewVisibility(Z)V` | 1 | 同 16410 |
| `qq.popup.plus` | 1 | `Lcom/tencent/widget/PopupMenuDialog;->prepareConversationPlusContent(Landroid/app/Activity;Ljava/util/List;)Landroid/view/View;` | 1 | 同 16410 |
| `qq.splash.widget` | 1 | `Lcom/tencent/mobileqq/splashad/SplashWidget;->a()Landroid/widget/ImageView;` | 1 | 同 16410 |
| `qq.splash.backgroundImage` | 1 | `Lcom/tencent/mobileqq/splashad/SplashWidget;->b()Landroid/widget/ImageView;` | 1 | 同 16410 |
| `qq.splash.image` | 1 | `Lcom/tencent/mobileqq/splashad/SplashWidget;->setSplashDrawable(Landroid/graphics/drawable/Drawable;Z)V` | 1 | 同 16410 |
| `qq.skin.elderly` | 1 | `Lcom/tencent/mobileqq/eldermode/c;->i()Z` | 1 | 同 16410 |
| `qq.skin.v2Color` | 1 | `Lcom/tencent/theme/v2/loader/b;->d(Landroid/content/Context;I)I` | 1 | 同 16410 |
| `qq.skin.v2StateList` | 1 | `Lcom/tencent/theme/v2/loader/b;->e(Landroid/content/Context;I)Landroid/content/res/ColorStateList;` | 1 | 同 16410 |
| `qq.skin.v2Drawable` | 1 | `Lcom/tencent/theme/v2/loader/b;->f(Landroid/content/Context;I)Landroid/graphics/drawable/Drawable;` | 1 | 同 16410 |
| `qq.skin.getColor` | 1 | `Lcom/tencent/theme/SkinEngine;->getColor(I)I` | 1 | 同 16410 |
| `qq.skin.loadColorStateList` | 1 | `Lcom/tencent/theme/SkinEngine;->loadColorStateList(I)Lcom/tencent/theme/SkinnableColorStateList;` | 1 | 同 16410 |
| `qq.skin.loadDrawable` | 1 | `Lcom/tencent/theme/SkinEngine;->loadDrawable(I)Landroid/graphics/drawable/Drawable;` | 1 | 同 16410 |
| `qq.skin.notify` | 1 | `Lcom/tencent/theme/SkinEngine;->notifyUIChanged(Landroid/content/Context;)V` | 1 | 同 16410 |
| `qq.skin.tint` | 1 | `Lcom/tencent/mobileqq/vas/theme/api/QUITintHelper;->tint(Landroid/graphics/Paint;Ljava/lang/String;Ljava/lang/String;)Z` | 1 | 同 16410 |
| `qq.skin.tokenMap` | 1 | `Lcom/tencent/mobileqq/vas/theme/api/QUIUtil;->getCurrentTokenMap()Ljava/util/Map;` | 1 | 同 16410 |
| `qq.skin.blur` | 1 | `Lcom/tencent/qui/quiblurview/QQBlurViewWrapper;->setEnableBlur(Z)V` | 1 | 同 16410 |
| `qq.skin.blurEnabled` | 1 | `Lcom/tencent/qui/quiblurview/QQBlurViewWrapper;->b()Z` | 1 | 同 16410 |
