# Kmeer 3.14.4 到 QQ 9.3.90 的运行时外观对照

Kmeer 的基线是 QQ 9.3.70（16410）。资料包 `docs/ADAPTATION_MAP.md` 和 `comparison/overlay/` 记录了 13 个 DEX 中 60 个类、82 个发生变化的方法，以及 21 份资源布局。此处按视觉接入点归并，依据布局、插入的 View 和发生改动的方法描述行为。QQ APK 仅用于查询资源结构与方法签名。

目标 APK 为 `com.tencent.mobileqq` 9.3.90（17090），SHA-256 为 `638b2b6fe53b7c363b8f225e172259641b4af005a5410f4f3c010cbcb291563c`。本轮使用 AAPT2 37 的 `dump badging/resources/xmltree` 对照二进制资源，并用 Androguard 核对联系人绑定方法引用的布局 ID。使用桌面 DexKit 2.3.1 与 `:tools:finder-verify:verifyQq` 在 17090 和 16410 各复扫一次。两个版本均为 **86/86 唯一命中，0 项必需失败**。新增 finder 是 `RecyclerView.draw(Canvas)` 和 `ViewPager.draw(Canvas)`。实际布局运行行为仍以真机为准。

布局名以下均相对 APK 内的 `r/i/`。9.3.90 重用了若干 9.3.70 短名，尤其 `ej4/cne/cmq/e5j/fzc`。运行时从类、当前页和绑定方法定位，数值资源 ID 仅用于验证。源码位置均在 `adapters/qq/src/main/java/io/github/kazewwk/kmeext/adapter/qq/`，测试同包。下表共 **33 个接入点**，其中 **已有 9、本轮新增或扩展 17、不移植 7**。另有 **8 组字段或渲染协作项**，与接入点计数重叠。

## 首页、会话列表和二楼

| 编号与状态 | Kmeer 在 9.3.70 的改法 | QQ 9.3.90 定位证据 | Kmeext 现状与本轮落点 | 测试 |
|---|---|---|---|---|
| H01 已有 · NTHomeBG | `ej4.xml` 在 `DragFrameLayout` 底部插入主页背景，二楼构造与绑定去掉原生底片。 | `ek2.xml` → `TabFrameLayout#3f3`、`DragFrameLayout#b9o`。DexKit 定位 `QQChatListTwoLevelHeader.<init>`、`MiniAppRefreshPart.ib`。 | `QqViews.kt:182` 的背景根覆盖标题、主列表和二楼。使用 `surfaces.main.background` 与已有二楼透明绑定。 | `QqHomeViewsTest` 共用背景及二楼底片。 |
| H02 新增 · HomeMarginTop | `ej4.xml` 给首页头部留白，flan 按 `home_layout_mode` 选择屏宽关联或固定偏移。 | `ek2.xml` 的主页框架及 `cnx.xml` 的 `ClipSkinnableRecycleView#ob7`。 | 原先只有 `layout.main.headerHeight`；`QqKmeerLayout.kt:31` 接 `preset`，在首页或联系人原容器上计算绝对间距，主题已指定的高度与列表偏移仍可应用。 | `QqKmeerAdaptationTest` 两种 preset、原 padding 恢复。 |
| H03 已有 · NTHomeView | `ej4.xml` 插入全屏控制 View，管理标题头像、搜索、主页和标签切换。 | `ek2.xml` 含 `ViewPager2` 和 `QQTabLayout#3f1`；`MainUIHelperApiImpl.updateTitleBar`、`MainFragment.onTabChanged` 均唯一命中。 | `QqAdapter.kt:265` 与 `QqChrome.kt:159` 原地绑定宿主标题、头像与标签。按字段可隐藏主页头像。 | `QqBindingTest` 的标签匹配，`QqKmeerAdaptationTest` 的可逆可见性。 |
| H04 新增 · HomeBottomView | `ej4.xml` 隐藏旧底栏，铺自绘底栏与菜单。 | `QQTabLayout.setCurrentTab` 与 `QQTabHost.setCurrentTab`，新版布局 `ek2.xml`。 | `QqChrome.kt:159` 用 `components.tabBar` 和 `icons.tab.*` 给原有导航上样式，每次绑定只安装一次底栏背景。浮动外观沿用共享 BarStyler 的 drawable inset，控件仍由 QQ 布局。 | `QqBindingTest` 的新旧 Tab、语义图标与 Finder 校验。 |
| H05 不移植 · getViewLists | `ej4/ej8.xml` 加入隐藏的布局导出控件。 | 单栏 `ek2.xml`；分栏 `ek6.xml` 的 `FragmentContainerView` 和右侧占位。 | 调试导出与主题显示无关，原运行时树识别足够。 | `QqHomeViewsTest` 验证视觉绑定使用合成树。 |
| H06 新增 · NTHomeCutListView | `cne.xml` 外套折叠布局，折叠高度按 `5dp + cut_size × 80dp` 并带各模块修正。 | `cnx.xml` 的 `HongBaoSmartRefreshLayout#1i5` 下是 `ClipSkinnableRecycleView#ob7`。 | `QqKmeerLayout.kt:108` 以显式行数限制 RecyclerView 视口，保留原滚动、二楼容器和 Adapter。Kmeer 的折叠按钮、记忆状态及模块额外偏移尚未接入。 | `QqKmeerAdaptationTest` 折叠高度、滚动条和原布局恢复。 |
| H07 新增 · FadingEdgeLayout | `cne/cmq.xml` 和 AIO 外套渐隐容器，用目标像素距离的 alpha 蒙版。 | 新 `qq.list.draw`、`qq.contacts.listDraw` 唯一命中 `RecyclerView.draw`、`ViewPager.draw`。首页 `cnx.xml`，联系人 `cn9.xml`。 | `QqKmeerLayout.kt:96` 只在当前绑定的 View 绘制时加图层蒙版。归一化距离用 dp，旧 `fad_*` 值用像素。页头裁切沿用 View 的 clip bounds。 | `QqKmeerAdaptationTest` 上下边缘像素与原背景、原裁切恢复。 |
| H08 已有 · MessageListItem | `e5j.xml` 和 `ChatRecentContactItemLayout.m` 隐藏原行子 View 后加自绘会话行。 | 频道行 `e5t.xml`，`SwipeMenuLayout#oaw`、内容 `aua`。`ChatRecentContactItemLayout.m` 与 `RecentContactItemHolder.m/onRecycled` 命中。 | `QqRows.kt:36` 在原行原地绑定卡片、头像和置顶，回收前恢复。 | `QqBindingTest` Finder、时间戳与颜色恢复用例。 |
| H09 已有 · Conversation 背景 | `Conversation.handleSuperThemeBg`、异步分支和 `initDynamicTheme` 删除若干宿主背景回写。 | `Conversation.handleSuperThemeBg/initDynamicTheme` 唯一；`ListViewBackgroundView` 的资源纹理 setter 为 `qq.main.listBg`。 | `QqPages.kt:76` 按背景容器做透明化与背景锁；窗口每次生成按当前皮肤模式决策。 | `QqHomeViewsTest` 二楼与背景恢复，`QqBindingTest` 宿主模式。 |
| H10 新增 · NTMsgItemTool 文字 | `SingleLineTextView.setText`、`AnimationTextView.setText` 复制会话标题和摘要至自绘行，频道摘要另行识别。 | 两方法唯一；`e5t.xml` 中可见 `GuildSummaryLayout#j8_` 和继承的 `qqnt.classadapter.SingleLineTextView`。 | `QqRows.kt:204` 原地着色，给频道摘要与普通摘要同样的内容/前缀配色，标题保留独立色。 | `QqKmeerAdaptationTest` 普通标题与频道摘要的树边界。 |
| H11 已有 · NTMsgItemTool 扩展文字 | `SingleLineTextView.setExtendText` 复制类型 0、1 的时间文字。 | `SingleLineTextView.setExtendText(String,int)`，原文字绘制路径另有 `ExtendText.draw` 与混合模式版本。 | `QqRows.kt:217` 保留宿主文本，换时间颜色或主题指定的时间背景。 | `QqBindingTest` 原色恢复，`QqHomeViewsTest` 时间戳底色。 |
| H12 已有 · NTMsgItemTool 角标 | `QUIBadge.setRedNum/setGrayNum` 把未读数字写给自绘角标。 | 两个 setter 唯一，`e5t.xml` 有 `RollingTextView`。 | `QqRows.kt:238` 仅在会话行绘制作用域修改画笔，原计数与无障碍文本仍由 QQ 管理。 | `QqBindingTest` 画笔作用域与恢复。 |

## 聊天、输入、启动和二级页

| 编号与状态 | Kmeer 在 9.3.70 的改法 | QQ 9.3.90 定位证据 | Kmeext 现状与本轮落点 | 测试 |
|---|---|---|---|---|
| C01 新增 · NTAddBubbleObserver | `93/9v/ax0.xml` 加探针和 `You/My/Tips` 标记，通过 RecyclerView 装饰器识别。 | 三个 XML 仍是 `TemplateLayout`。三个 factory 分别是 `template.g/l/n.d`，返回对应的 x2j 模板。 | `QqBubbles.kt:63` 在返回的 View 私有记录模板身份，语音及提示保留独立路径，复用时重绑；模块专用的 RecyclerView ItemDecoration 间距等待槽位。 | `QqLiveChatTest` 独立渲染亲友双方与提示，`QqKmeerAdaptationTest` 模板身份。 |
| C02 新增 · setDiyBubble / BubbleTextColor | `aio.utils.q.g` 用哨兵 Drawable 区分对方与自己，并写入相应文字状态色。 | `q.g`、`AIOBubbleSkinInfo.b.c(Drawable)`、颜色访问器和 `AIOBubbleMsgItemVB.handleUIState` 均命中。 | `QqBubbles.kt:30` 继续用 `components.bubble.self/peer`，直接用渲染 Drawable。去掉全局强设对方颜色的逻辑，保留每条消息对应状态色。 | `QqLiveChatTest` 用两种颜色证明 self 与 peer 无串色，快照更新覆盖当前行。 |
| C03 已有 · setDiyVBubble | `AIOPttContentComponent.q3/g3` 改语音气泡、文字和转写背景。 | 17090 对应 `AIOPttContentComponent.r3/h3`，气泡内容可通过 `Q1` 取 View。 | `QqBubbles.kt:89` 用相同的 self/peer 渲染入口处理语音、时长和转写。 | `QqBindingTest` 语音 finder，`QqLiveChatTest` 共享气泡渲染入口。 |
| C04 已有 · ChatBG | `9p.xml` 探针把背景插到 FitSystemWindow 容器后方。 | 同名 `9p.xml`，`aio.reserve1.b.onCreateView` 与 `FitSystemWindowVB` 类锚。 | `QqViews.kt:202` 与 `QqAdapter.kt:215` 共用已验证的聊天背景绑定、会话专属及彩蛋主题槽。 | `QqLiveChatTest` 直接检查背景像素。 |
| C05 已有 · NTEditChatView | `9p.xml` 加探针，用原编辑与发送控件构造自绘输入栏。 | `9p.xml` 的宿主根、`AIOEditText`、快捷图标行和 `AIOInputSendBtn`。 | `QqViews.kt:269`、`QqChrome.kt:180` 与 `QqIcons.kt` 用原栏位和安全共同祖先绑背景、编辑提示和图标。 | `QqChatViewsTest` 安全边界和所有输入图标；`QqLiveChatTest` 快照重绑。 |
| C06 新增 · AddEditChatHistory | `PanelContainer.onMeasure` 遇到转发历史就加 `QzsBG` 到父视图。 | `MultiForwardActivity` 页面类，AIO 的 `PanelContainer` 与公用容器 `aj.xml#ckj`。采用生命周期和窗口绑定，未新增测量 hook。 | `QqAdapter.kt:54` 让 `secondary` 在缺专用背景时使用转换器已有的 `surfaces.other.background`。 | `QqKmeerAdaptationTest` 转发页匹配、背景回退和显式覆盖。 |
| C07 新增 · AddInputBarTokenResUtil | `qqnt.aio.at.a.l` 进而按 HSV 调整 @ 画笔，允许单独颜色。 | 参数含 `EditText` 的 `a.l(...)` 唯一命中。 | `QqKmeerMention.kt:12` 移植 HSV/alpha 规则，并在 `QqBubbles.kt` 只替换该方法返回的前景 span，保留宿主提及和其他 span。 | `QqKmeerAdaptationTest` 显式色、HSV 回退和 span 边界。 |
| C08 新增 · AddNTSplash | 在 `SplashWidget.a()` 加全屏 `SplashBG`，把启动图绘制在上方。 | `SplashWidget.a/b` 与 `setSplashDrawable` 三个 finder 唯一。 | `QqViews.kt:134` 在宿主启动 View 实际可见时绑定 `surfaces.splash`，避免背后的首页提前抢占。复用现有图片覆盖与恢复。 | `QqKmeerAdaptationTest` 前景启动层，`QqBindingTest` 图片与登录按钮恢复。 |
| C09 新增 · ChatQunTodo | `9e.xml` 注入探针，去宿主底片，按模块为待办容器设 padding。 | `9e.xml` 中 `AIONotificationScrollLayout#mki`、模糊 View `nfa`；`9c.xml` 为另一变体。Binder 为 `AIONotificationNewVB.handleUIState`。 | `QqViews.kt:154` 同时识别旧、新通知容器，与消息 RecyclerView 分离。保留原通知模糊的单 View 所有权规则；布局字段可设置独立边距。 | `QqKmeerAdaptationTest` 通知树隔离，`QqLiveChatTest` 通知模糊独立判断。 |
| Q01 新增 · NTQzsEditView | `aj.xml` 探针识别“群助手设置”，插入二级背景，并隐藏该列表滚动条。 | `aj.xml#ckj` 通用根，`QUISecNavBar` 与“群助手设置”是当前页信号。 | `QqViews.kt:175` 识别群助手；`QqKmeerLayout.kt:108` 在该页内隐藏和恢复滚动条；`QqChrome.kt:201` 复用 `components.secondary.itemBackground`。 | `QqKmeerAdaptationTest` 群助手探针和滚动条恢复。 |

## 联系人和侧栏

| 编号与状态 | Kmeer 在 9.3.70 的改法 | QQ 9.3.90 定位证据 | Kmeext 现状与本轮落点 | 测试 |
|---|---|---|---|---|
| L01 新增 · LxrView | `cmq.xml` 插页头留白，隐藏原头图，Pager 外套渐隐。 | `cn9.xml` 与 `f2o.xml` 的 `HeaderScrollView#b8a`、`ContactsViewPager#b8d`。 | `QqViews.kt:138` 给联系人定位自己的列表与页头；`QqKmeerLayout.kt:108` 表现显式间距与渐隐，使用 `surfaces.contacts.background`；preset 生效且仅有默认表面色时共享首页背景。 | `QqKmeerAdaptationTest` 页头、Pager、实际子列表的边界。 |
| L02 新增 · LxrTopCard | `cmq.xml` 为“新朋友”“群通知”加自绘卡片，隐藏旧入口。 | `cn9.xml` 的 `HeaderScrollView` 下入口 `b7z`，`f2o.xml` 是另一版联系人根。 | `QqChrome.kt:277` 原地给入口卡片设背景、标签设文字状态色；主题背景启用时清除确认过的装饰 ImageView。 | `QqKmeerAdaptationTest` 识别联系人专属树，`QqBindingTest` 还原宿主 Drawable。 |
| L03 新增 · LxrGroupItem | `cms.xml` 调分组头颜色、背景和横向边距。 | `ContactsTroopAdapter.getGroupView` 引用 `hv/cna.xml`；`GroupListAdapter.getGroupView` 另引用 `hs/cn_.xml`。`hv/cna.xml` 的根和标签分别为 `group_item_layout`、`group_name`。 | `QqChrome.kt:298` 区分分组标题与顶卡，对 QQ 自绘的 `SingleLineTextView` 应用并恢复联系人文字色。 | `QqBindingTest` 状态色与恢复，联系人方法由两版快照校验。 |
| L04 新增 · LxrItem | `cmv/h93.xml` 将好友与群条目画成卡片，原素材按模块移位。 | `GroupListFriend.a` 引用 `i2/cnd.xml`（`FriendItemLayout`）；`ContactsTroopAdapter.getChildView` 引用 `c1m/h_y/c1n/h_z.xml`。运行时分别取绑定方法返回的原行。 | `QqChrome.kt:298` 原行保留交互与结构，用共享 `components.card` 和联系人文字色着色。Kmeer 的逐模块 80dp 高度、头像偏移和独立联系人卡片字段待接。 | `QqBindingTest` 颜色状态和 finder，`QqKmeerAdaptationTest` 联系人树边界。 |
| D01 新增 · NTSideBar | `fzc.xml` 加全屏自绘侧栏，读取原菜单与在线状态。 | `g0o.xml` 含 `QQSettingMeFloatingViewV3#v74`，`DrawerFrame.d` 与 `setBgViewVisibility` 已验证。 | `QqChrome.kt:316` 绑定原侧栏的资料卡、实际菜单组和固定页脚，使用 `surfaces.drawer.background` 与 `components.drawerPanel`；保留宿主侧栏状态、按钮与展开交互。 | `QqKmeerAdaptationTest` 资料/菜单分域、跳过空白组及固定页脚。 |

## 明确不移植

| 接入点 | 资料包位置与原因 |
|---|---|
| X01 · AntiRevoke | `MsgListUtil`、`BaseMsgRepo` 和撤回文案路径。读取或修改消息记录超出外观适配。 |
| X02 · ChatMsgItemTips | `AioNavAnimView.L/x` 的消息提示复制与注入。仅保留此前已在原控件上的主题着色。 |
| X03 · 8 个 Kmeer 管理 Activity | `ThemeManagerActivity`、`InstallActivity`、`ImportActivity`、`ThemeBuildActivity`、`ModActivity`、`AobaSetActivity`、`AobaLabActivity`、`AobaHelpActivity` 属于应用管理；Kmeext 有独立管理器。 |
| X04 · MANAGE_EXTERNAL_STORAGE | 适配 Manifest 的全盘访问权限。运行时外观接线只读当前已解析的主题快照与资产。 |
| X05 · Tinker 父类替换 | `TinkerApplication` 的类声明变化属于模块加载链。Kmeext 走现有运行时 hook 入口。 |
| X06 · 签名绕过与重打包 | 适配输入的启动链和重新打包不属于界面美化。官方 APK 只用于离线定位。 |

剩余原始方法差异可按 `comparison/overlay/method-index.csv` 和 [Kmeer 研究记录](kmeer.md) 的 H/C/L/N 分类追溯。其中同功能的原生背景 setter、x2j/XML 两条构造路径、重复的 padding 或资源赋值，归入上表对应接入点。自绘替代控件里附带的模块入口、文件导出及手势动作不作为兼容前提。

## 字段与协作

以 `core/kmeer/.../KmeerSlots.kt` 为已接槽位依据。原有背景、主副气泡、发送状态、好友入口、侧栏卡片和启动图仍走当前字段。适配器从合并后的 `ThemeView.json` 读取尚未进入本分支类型模型的可选布局值；缺值即沿用现有行为，已有已经发布的导入包不会凭空获得这些字段。

| 分组 | 当前接线及等待方 |
|---|---|
| 1 · 首页/联系人布局 | 旧转换目标为 `layout.main.headerHeight/listInset/listOffset`。新接线读 `layout.main/contacts.preset`（兼容已传递的 `home_layout_mode`）、`headerClipTop` 与首页 `avatarVisible`；等待导入端发出 preset、独立联系人高度和模块选择。动态模块间距/第二幅顶部装饰位置仍需归一化。 |
| 2 · 渐隐与折叠 | 渐隐读 `layout.<page>.listTopFade/listBottomFade` 和 `fadeUnit`，缺省为 `dp`；旧 `fad_*` 仍按 `px` 读。折叠优先读 `layout.main.collapsedListHeight`（dp），旧 `collapsedRows` 和 `cut_size` 仍按档数读。宿主应用静态折叠高度。 |
| 3 · 待办与联系人结构 | 宿主接通 `layout.chat.notificationInsets` 四边 dp。模块默认边距、独立联系人行/组底色和 80dp 行及头像偏移当前缺槽。 |
| 4 · 输入与标题 | 读 `components.inputField.mentionColor`，兼容已经传递的同层 `chat_edit_at_text_color`，缺值可按原 Paint 派生。等待转换器加入槽位并确认自绘输入栏位置、标题链接色。 |
| 5 · 背景渲染 | 背景现走各 `surfaces.*.background`。等待 FX 与 engine 接入 Kmeer 解码模糊、视频 `geometry/volumeSwitch`、首帧动画、多图布置和档位回退。缺少专门的联系人主题背景映射与副图放置。 |
| 6 · 漂浮和彩蛋 | 保留当前粒子、关键词和彩蛋背景入口。等待 `particles.mode/spriteScale`、`specialEnabled/display`、关键词追加/覆盖在导入、运行时和渲染三层合并。 |
| 7 · 气泡和文字 | 保留 self/peer、按压气泡、语音与提示 View。等待 `autoNinePatch`、扩展文字状态/链接色、`applyTo.voice`、专用灰条提示样式与头像分侧/消息行间距字段。 |
| 8 · 侧栏与首页导航 | 当前使用 `drawerPanel.*` 和 `tabBar.*`。Kmeer 各模块菜单布局、悬浮底栏控件定位、`home_top_menu_at_right` 和进出场的具体平移/缩放缺少同义槽或共享布局支持。Kmeer 专属菜单项继续略过。 |


## 第三轮集成

集成分支上的背景层、九宫格、视频调度、漂浮、彩蛋与扩展颜色状态由共享引擎提供。QQ 接入了实际页头、头像、列表绘制和滚动进度。语音与普通消息气泡复用同一按压传播、Drawable inset 和回收路径。独立兼容底包缺少透明化开关时，QQ 对有背景的模块页面启用默认透明化，显式开关优先。首页及二楼共用背景根，聊天与抽屉各自持有对应场景；锁屏和退出由已有窗口生命周期暂停场景。`WindowDecorator.kt` 给 QQ 增加按窗口还原的原生槽位背景、装饰和气泡边界操作。

NT 首页按 `5dp + 80dp × cut_size` 计算折叠视口，茶模块增加 40dp 控件条，旧茶包只补差额一次。折叠按钮切换原会话列表的视口长度，并按模块在设备内记住状态。同版本底包的生成保持一致。新版子主题可显式输出布局字段，QQ 在旧底包上使用相同的模块默认值。本轮保留 QQ 底栏的原生位置和命中区域，Kmeer 的悬浮展开钮、专用横栏和竖栏只用于说明参考画面的布局来源。联系人页使用各模块的头部留白与原生行高度、卡片和分组间距。测试直接在已解析主题和真实宿主快照上装配页面。

其余槽位和部分接线的原因见 [第二阶段槽位的 QQ 绑定](kmeer-slots.md#第二阶段槽位的-qq-绑定)。上文前两轮的“等待”记录用来追溯分工；其中已按本节接通的字段以本节为准。


## QQ 9.3.90 渲染复测

测试台使用 Robolectric 34 原生图形模式与 411 × 891 dp、xxhdpi 的合成页面。QQ 9.3.90 的资源表和二进制布局提供控件身份与层级，消息和头像由测试生成。测试走实际的 QqAdapter、Engine 和已解析的主题快照。Kmeer 栏独立组装原素材，优先读取资料包 `plugin-data/manifest.json` 与 `theme-data/index.json` 的资源和变体设置。在缺少资料包或个别槽位时读取已转换的主题资产。

| 证据 | 本轮适配 |
|---|---|
| QQ `ek2.xml` 中分页容器、54dp 底部模糊条和 QQTabLayout 是同级。频道用 `dt5.xml` 的 GuildMainFrameLayout。 | 保留原生底栏和返回交互，只给原生控件换外观。移除会隐藏底栏、替换成展开钮或移动点击区域的分支。独立识别频道。 |
| Kmeer `NTHomeCutListView` 构造 `5dp + cut_size × 80dp`。NT 控制器 `classes42/ဨ/ׯ.smali` 的 `h_fold` 读取对 rabbit、tea、ling 默认 true。 | 兔子、涩味清茶、璃音保留默认折叠。涩味清茶另有 40dp 控件条。其他模块默认展开，用户点击后按模块记忆。折叠控制放在原生底栏上方。 |
| QQ `8v.xml` 的 AIOEditText 与 60 × 36dp AIOInputSendBtn 同属输入行。快捷行可独立挂载，`ez.xml` 有 50dp 同级快捷条。 | 优先识别包含编辑框和快捷条的短容器。两支分开时绑定包含发送按钮的底部输入行。跨越时间线的共同祖先和消息容器均被排除。 |
| 初音 `home_top_ico_user` 的 QHD 图为 240 × 240，中心像素是 `#FFFFFFFF`。转换映射为 `titleBar.avatarFrame`，同时复制到 `components.avatar.frame`。 | 头像始终以宿主图像为主体。核验头像框中心透明，以头像内容区对齐外圈，有原生挂件时让位。 |
| `ChatBG` 静态 mode 0 的 Smali 对 ScrollView 和内容同时旋转 180°。`FillViewport` 使短图停在底边。 | 清理消息视口的背景链，按 QQ 可见页绘制对应场景。静态 mode 0 的短图以底部对齐。非当前页的场景可保留解码缓存。 |
| `cnx.xml` 将会话列表放在刷新容器内。初音继承 Hana 的 `home_item_bg_top/untop`，行背景中心 `#E6FFFCFC` 叠在 `#FFF5F5` 上会得到 `#FFFBFB`。初音旧转换把页面 `home_card_bg` 放进普通行槽，中心 RGBA（249,247,173,128）叠加浅粉可得 `#FCF6D1`。QQ 的 `list.itemBgInject` 另给原生背景承载层绑定状态底。 | 用实际背景承载层换置顶和普通行的九宫格。旧包的大尺寸页面卡回退到仍在包内的 `home_item_bg_untop`。复用前清理状态，按本次数据重新判断置顶。报告里淡蓝、淡黄在测试台作为原生状态层复现，真机的精确 token 与优先级尚未取得。 |
| `HomeMarginTop`、`NTHomeBG` 和二楼刷新容器各自维护绘制层。 | 顶部大留白只在顶部装饰已确认可解码时保留。二楼的整幅白色背景容器透明，应用卡片保留自身背景。 |
| QQ NT 的 `MsgRecord.msgAttrs[1].vasMsgInfo.bubbleInfo` 标识会员皮肤。Kmeer `NTDiyBubble` 先看配置色或九宫格，消息正文留在宿主控件。 | 气泡只在已绑定的 View 上样式化。有会员皮肤或挂件时恢复原背景。九宫格沿用伸缩区，原生边距从 Drawable 边界继承。Kmeext 示例装饰默认裁出 16dp 圆角。 |
| 快捷按钮的 Drawable 显示边界与资源像素大小独立。发送按钮仍是可点击的 TextView。 | 一行完整命中才装主题素材，图标缩放到原生边界。发送图形的状态资源安装成功时隐藏同位置文字，并保留可访问名称。 |
| QQ 聊天标题、消息昵称和频道文字来自不同的原生绑定。 | 全部经共享 `VisualStyles.text` 着色，标题和频道的纯色背景与玻璃 tint 走 4.5:1 的颜色回退。动态图像各处亮度和实际设备的玻璃输出仍需实测。 |

截图右栏是根据 Smali 及资源装配的静态参考。上下页切换、传感器漂浮与视频连续帧为真机项目，静态参考能显示的是壁纸、初始位置、控件样式和可用的 poster。QQ 的导航所有权、会员装扮、对比度回退及无独立头图时的留白限制是预期的画面差异。甜物语和璃音自绘聊天卡的近不透明前置图 `chat_card_fg` 也不盖在 QQ 消息上。QQ 宿主 APK、第三方样本与 PNG 留在本地工作目录之外或未跟踪的 `.collab/` 中。

运行 `:adapters:qq:testDebugUnitTest --tests '*QqRenderBenchTest' -PqqShotPhase=after` 输出到 `.collab/shots/qq/`。设置 `KMEEXT_KMEER_SAMPLES` 以包含发行样本，传 `-PqqKmeerReferenceDir=<staging 路径>` 读取原始素材。用 `-PqqShotThemes=rrine,miku-static` 可只检查指定主题。基线用同一测试台在 `cfd3eb8` 运行，参数为 `-PqqShotPhase=before`。该历史版本的样本变量名为 `VELUM_KMEER_SAMPLES`。

## QQ 9.3.90 第二轮图像复审

- 气泡裁字在 `7c6aa6d` 稳定复现。初音首条文字需要 68px，可见区只有 43px。共享工厂把 NinePatch 的内容边距写进已量测的 QQ 气泡。QQ 现在保留宿主内容边距，仅换背景与 Drawable 边界，短句、长句和语音条共用此规则。
- 花翼的 `HomeMarginTop.m1090` 使用默认 160dp 或 `home_top_height`。 `C1967.m4123` 有 70dp 模块位移和 10dp 基础位移。初音文件给出 200dp。芙兰 `NTHomeBG.m1112` Smali 中的 `119dp + width/8` 是下部背景卡的起点，会话位置另由 NT 控制器计算。QQ 仅在壁纸可解码并能画到顶部时留空间，同时清理标题和时间线到背景根之间的容器底色。真机旧版 #FFF5F5 的具体 Drawable 实例仍需在设备上确认。
- Kmeer 补丁 `ej4.xml` 将 QQTabLayout 置为 0×0，`HomeBottomView` 接管导航。右栏按 `RunnableC0007.m89` 与 `HomeBottomView` 画稳态。花翼/涩味清茶为 76dp 展开入口，右/底边分别为 40/40dp、25/40dp。璃音为 80dp、右/底各 40dp。芙兰为底部居中 80dp、底距 30dp。甜物语为 60dp 高横条，侧距和底距 35dp。青空为右侧 180×82dp 双槽，侧/底各 25dp。兔子为 80dp 高横条，侧距 15dp、底距 20dp。Kmeer 这套入口只有消息、联系人、空间及模块菜单等动作。Kmeext 保留 17090 的四标签通栏和原生尺寸图标，使用主题表面色和可读的标签，延续 P0 导航验收。
- `C1950.m4100/m4097` 读六个快捷槽，`m4109` 读 `chat_edit_bg`。初音 Realm 中六个快捷图标缺媒体，Kmeer `m3914` 使用彩色底包。旧 Kmeext 转换把 ZIP 中六张 250×250 灰色散图作为覆盖。QQ 对整套旧花翼灰图恢复底包，对缺失槽单独补底包图。相机别名包含 QQ 实际“拍摄”。花翼将 `chat_edit_bg` 画到编辑和发送区的连续底形，保留 QQ 的位置、点击和原输入行材质。发送图沿 `m4100` 的方形位显示，原生 60×36dp 控件内显示上限 36dp，Kmeer 的花翼 mode 0 方形控件为 40dp。
- 花翼 `MessageListItem.m1110 → m1104` 读取 `home_item_topico_text/textcolor/bg`。 `setTop` 的调用把“取消置顶”反相传入，置顶时走显示标签分支。初音原始值为 `MIKU` 与 `#FF99DAF0`，右栏改用真实样本值。Kmeext 低对比时调整字色。
- 璃音 `MessageListItem.m1110` 的 14dp 图标位在标题行内。之前适配器把 `list.unpinned` 独立画到行左缘，产生橙点。现取消该悬浮绘制。 `C1967.m4120` 右部资源是消息盒子，`home_menubtn_ico` 是 `m4121` 的另一模块入口。Kmeext 保留 QQ 原生添加按钮及动作，右栏显示 Kmeer 消息盒子。按本轮验收要求，璃音折叠按钮用主题色居中显示在列表下方。
- 频道 `dt5` 的全高背景面板纳入透明绑定，保留频道项及底栏。右栏的频道内容仍是相同的合成宿主结构。动画背景的连续帧、QQ 实际 Blur 和真机入口还需设备复核。

## QQ 9.3.90 第三轮图像复审

- 17090 的 `ek2.xml` 把 54dp 的 `QQBlurViewWrapper#kmr` 放在 QQTabLayout 后面。沿用原生布局和点击区，主题一侧更换这两个 View 的绘制表面。纯色表面在浅色用 204/255 alpha，深色用 184/255，顶部 16dp 渐入。材料为玻璃时沿用玻璃渲染并在独立背板绘制顶缘。将可换肤背景和手势控件的可见性分开处理。
- 搜索优先使用搜索栏左、中、右槽位。没有槽位时在 QQ 自己的输入背景使用主题半透明表面。深色模式下调暗复用的浅色表面。搜索文字、图标和底栏标签通过前景对比度回退；卡片型会话行清掉语义分隔子层和底部的薄线。
- 魔理沙动态 3 的白带来自回退的白色芙兰 `home_card_bg` 九宫格。优先的紫色 299×308 页卡的 Y 伸缩段以 308 结尾，并保留了零宽边界对应的多余色块。严格检查拒绝该 chunk 后，从别的档位取到了白底图。QQ 在这一旧格式中保留原档位的像素弧边。黄色方块是样本 `home_item_time_bg = #fffde0a8`，`MessageListItem.m1103` 的芙兰分支也会读取它。本轮按验收要求对该旧黄色槽只画时间文字。
- 初音人形和花翼猫爪为 `home_tab_ico_open`，由 `HomeBottomView.m1078` 以 76×76dp 布置在右边、底边各 40dp。点击 `ViewOnClickListenerC1955` 的分支 13 调用 `m1085` 展开快捷导航。其子项可触发 QQ 标签，另有独立的模块动作。芙兰的 `home_popmenu_ico_open` 在 `m1076` 用 80dp 居中、底距 30dp。Kmeext 在不接收触摸的装饰 ImageView 中显示图标，宿主照常接收手势。为保留已验收的四标签，不盖住原生底栏，底沿至少落在底栏顶部。旧芙兰包未把动态 3 的 `home_popmenu_ico_open` 写进 bundle，Kmeext 对该包使用已授权芙兰底包的图标。
- 初音收到的气泡 `npTc` 左、上、右、下为 47、67、39、37 px，发送为 51、61、53、47 px。`NTDiyBubble` 构造 NinePatchDrawable。17090 的 `93.xml` 和 `9v.xml` 中 `BubbleLayoutCompatPress` 高度为 wrap-content。可随内容增长的 QQ 气泡从可见图片边界应用 padding，将主题显式的外边距同步到内容位置。固定高度视图保留宿主已量测的边距，没有素材 padding 则沿用宿主值。渲染夹具改用可随气泡增高的消息行，继续核对完整文字。
- 花翼 `C1942` 的左右标题动作读取 `chat_titlebar_ico_back/menu`，图位均为 36dp。初音原始嵌入媒体缺这两个槽，旧转换的 250px 灰图来自 ZIP 散图。QQ 对这一旧图、空图和低对比图保留原生返回和菜单图形。可用的主题图裁去透明边缘，在宿主原图标显示边界内等比放置，保留原生动作和命中区。
