# Kmeext 设备测试报告（2026-12-09）

按“Kmeext 测试计划”（Kmeer 底包 → QQ 各页 → 微信各页 → 深浅色 → 长辈模式）在真机上跑了一轮，并尽量把每个问题定位到代码。
结论先说：**这一版在 QQ 9.3.90 上不可日常使用**。冷启动后首页会话列表必然消失（P0-1），配色功能每次启动几秒内就被熔断（P0-2），后面很多“不协调”都是这两条连带出来的。全程没有崩溃，也没有 ANR。

## 环境

| 项 | 值 |
|---|---|
| 设备 | REDMI Turbo 4 Pro（onyx），Android 17（SDK 37），1280×2772 |
| Root / 框架 | KernelSU + Vector v2.2（API 102），HMA-OSS |
| 模块 | Kmeext 0.1.0，Modern Debug，CI run 48159045598（源码对照 `origin/main` 88c6278） |
| 宿主 | QQ 9.3.90（17090），微信 8.0.80（3220） |
| 作用域 | `com.tencent.mobileqq`、`com.tencent.mm`（Vector CLI 设置，用户 0） |
| 底包 | Kmeer **花翼（hana）**，工作室 ⋮ → 立即推送到宿主（bundle #1，改实验室后 #2） |
| 深浅色 | 系统 `cmd uimode night yes/no`；QQ 不跟随系统，另用侧栏“夜间/日间”切换 |

**隐私与风控**：HMA 的 `xposed` 预设自动包含了 `io.github.kazewwk.kmeext`，所以 QQ/微信看不到这个模块。HMA 配置没改，QQ/微信本体也没改，测试中没有掉登录。截图已提交到 [screenshots/](screenshots/)，仓库是公开的，所以聊天、联系人、群名、昵称、QQ 号和头像都打了马赛克，规则见文末“截图”一节。

## 定位方法

- 视图树用 `cmd window dump-visible-window-views` 导出（这台机器上 `uiautomator dump` 拿不到根节点），再在本地解码 ViewHierarchyEncoder 格式，可以看到每个 View 的类名、bounds、visibility、alpha。
- 解码后的视图树（只有类名、id、坐标、可见性，不含文字）：[QQ 首页](logs/viewtree_qq_home.txt)、[QQ 聊天](logs/viewtree_qq_chat.txt)、[微信聊天](logs/viewtree_wx_chat.txt)。解码脚本是 [scripts/vhd.ps1](scripts/vhd.ps1)。
- 日志用 `logcat` 只过滤 tag `W Kmeext`，见 [logs/kmeext-filtered.log](logs/kmeext-filtered.log)。
- 源码用 `git grep` 对照 `origin/main`，下文的行号都指向这个版本。
- “已确认”表示有 dump 或日志直接证据，并且代码路径唯一；“推断”表示代码路径吻合，但没有在设备上逐步验证。

## 问题总表

| # | 级别 | 底包 / 模式 | 页面 | 现象 | 原因 |
|---|---|---|---|---|---|
| P0-1 | 阻断 | 花翼 / 浅+深 | QQ 首页 | 会话列表、搜索框、顶部头像全部消失，只剩背景，点不到任何会话 | 已确认：二楼头常驻全屏，被误判为“二楼已打开” |
| P0-2 | 严重 | 花翼 / 浅+深 | QQ 全局 | 每次冷启动 2–8 秒后 `disabled feature color after repeated failures` | 已确认：透明分支返回了错误的 ColorStateList 类型 |
| P1-3 | 高 | 花翼 / 浅+深 | QQ 侧栏 | Kmeer 侧栏没挂上，没有“模块”“更多”入口 | 已确认：必需入口在 9.3.90 侧栏里找不到 |
| P1-4 | 高 | 花翼 / 浅+深 | QQ 二楼 | “下拉进入小程序”开或关，下拉都会进原生小程序面板 | 未确认 |
| P1-5 | 高 | 花翼 / 深 | 微信主页、QQ 首页 | 深色下壁纸几乎被完全盖住，主题等于看不见 | 已确认：自适应压暗目标过低 |
| P1-6 | 高 | 花翼 / 浅+深 | 微信主页 | 底部 Tab 栏透明，会话行的文字和头像与 Tab 图标重叠 | 未确认 |
| P2-7 | 中 | 花翼 / 浅+深 | 微信聊天 | 气泡和聊天背景都是原生的 | 推断：消息体的 View id 写死 |
| P2-8 | 中 | 花翼 / 浅+深 | QQ 聊天 | 没有聊天背景（浅色原生灰，深色黑），气泡是原生的 | 推断：P0-2 连带 |
| P2-9 | 中 | 花翼 / 浅+深 | QQ 联系人 | 好友行、群行右侧露出橙色侧滑栏，文字被裁 | 未分析 |
| P2-10 | 中 | 花翼 / 浅+深 | QQ 侧栏 | “当地天气”被裁成“当地天”；“设置”图标变成实心六边形 | 未确认 |
| P2-11 | 中 | 花翼 / 切换时 | QQ 侧栏、联系人 | 在 QQ 内切换日夜间、不重启：顶部黑条，内容下移；切回日间后出现白字白底 | 推断：P0-2 连带 |
| P2-12 | 低 | 花翼 / 浅+深 | QQ 首页、二楼 | 系统状态栏和导航栏是黑色的 | 未分析 |
| P3 | 低 | — | 微信、管理器 | 微信 39/40：`list.conversation.recycler` 未定位；微信通讯录页完全原生 | 见下文 |

---

## P0-1 QQ 首页会话列表消失（已确认）

截图：[冷启动后首页（浅色）](screenshots/k10_qq_home.jpg) · [系统浅色](screenshots/k50_qq_home_L.jpg) · [QQ 夜间](screenshots/k63_qq_home_N.jpg) · [关怀模式改回后重启](screenshots/k79_qq_restart.jpg) · 对照 [停用 Kmeext 后的原生首页](screenshots/k85_qq_restored.jpg)

- **底包 / 模式**：花翼；系统浅色和深色、QQ 日间和夜间都出现。
- **步骤**：推送花翼 → 强停 QQ → 打开 QQ，等 15 秒以上。
- **现象**：首页只剩插画背景、Kmeer 头部和爪子悬浮按钮。原生 Tab 栏、搜索框、左上头像和会话列表全部不见，点屏幕没有反应，返回键直接退出 QQ。每次冷启动都出现（5/5）。因为进不了会话列表，计划里的“群助手”无法测试。
- **证据（视图树）**：
  - `HongBaoSmartRefreshLayout id/1i5 [0,0 1280x2772] vis=0`
    - `MiniOldStyleHeaderNew [0,0 1280x2772] vis=0`，即二楼头，**铺满全屏并且 VISIBLE**。
      - 它的子节点 `RelativeLayout [0,0 1280x2526] alpha=0 vis=8`，内容其实是隐藏的。
    - `ClipSkinnableRecycleView id/ob7 [0,0 1280x2772] vis=4`，**会话列表被设成 INVISIBLE**，但行已经正常布局（头像在 y=529、785…）。
- **代码路径**：
  1. `QqViews.kt:160` `twoLevelOpen = twoLevel.visibleBounds().height() > content.height / 4`。`visibleBounds()` 用的是 `isShown && getGlobalVisibleRect`。二楼头本身是 VISIBLE 并且全屏，所以高度 2772 > 693，**`twoLevelOpen` 恒为 true**。
  2. `QqKmeerNavigation.kt:166` 在 `page == "main" && twoLevelOpen` 时，把 `homeTitle` 和 `homeList` 放进 `miniAppsUnderlay`。
  3. `QqKmeerNavigation.kt:207` 中 `NativeVisibility.hide()` 把它们设为 INVISIBLE，并设置 `NO_HIDE_DESCENDANTS`。标题和列表因此一起消失。
  4. `git grep` 确认：适配器里能把会话列表设成 INVISIBLE 的只有这一条路径。`QqHomeControls.kt:300` 的折叠按钮也被同一个信号隐藏。
- **对比**：停用 Kmeext 后，原生首页正常（列表、搜索、头像都在）。
- **建议**：不要用二楼头的几何可见区域判断“已打开”，因为 9.3.90 的二楼头常驻全屏，压在列表下面。可以改为下面任一种：
  - 读 SmartRefreshLayout 的状态（TwoLevel 或 TwoLevelReleased）；
  - 读内容区的位移（列表 `translationY` 或 spinner）；
  - 至少要求二楼头的内容子节点可见并且 alpha > 0。

  另外建议给“隐藏原生列表”加一个兜底：如果列表被隐藏超过 N 帧且没有任何下拉手势，就恢复列表。

## P0-2 QQ 配色功能每次启动都被熔断（已确认）

截图（受影响的页面）：[QQ 聊天无背景](screenshots/k66_qq_chat_N.jpg) · [切回日间后白字白底](screenshots/k84_after_day.jpg)

- **底包 / 模式**：花翼；所有模式。
- **步骤**：冷启动 QQ，不需要任何操作。
- **证据（日志）**：每次冷启动都是 `hook color failed (1)/(2)/(3)`，接着 `Kmeext disabled feature color after repeated failures`。

  | QQ 冷启动 | 第一次失败 | 熔断 |
  |---|---|---|
  | 18:39:03 | 18:39:04 | 18:39:09 |
  | 18:49:27 | 18:49:29 | 18:49:34 |
  | 18:54:28 | 18:54:30 | 18:54:34 |
  | 19:04:52 | 19:04:53 | 19:04:58 |

  （18:37 那次只失败 1 次，没有熔断。）
- **堆栈**（完整版见日志第 3 节）：
  ```
  IllegalArgumentException: Expected com.tencent.theme.SkinnableColorStateList from loadColorStateList
    at engine.SafeHook.checkReturn(SafeHook.kt:144)
    ...
    at com.tencent.theme.d.get ← ResourcesImpl.loadColorStateList ← Resources.getColor
    at com.tencent.mobileqq.utils.ep.b ← activity.home.MainFragment.onViewCreated      （首页创建）
    另一处：parts.be.onInitView ← BaseQQSettingMeView.<init> ← QQSettingMe$5.queueIdle （侧栏空闲预加载）
  ```
- **原因**：
  - `skin.loadColorStateList` 的声明返回类型是 `com.tencent.theme.SkinnableColorStateList`（`QqFinders.kt:264`）。
  - `QqColors.kt` 的 `Hooks.install()` 在 `ctx.colors.transparent(name, model)` 为 true 时，直接返回 `ColorStateList.valueOf(0)`。这是**普通的 ColorStateList，不是子类**，于是被 `SafeHook.checkReturn` 拒绝。
  - 非透明分支走 `tintStates()`，会用子类构造器重建对象，不会出这个错。所以失败只可能来自透明分支（排除法）。
  - 3 次失败后，`Engine.kt:126` 会把整个 `Feature.COLOR` 关掉，包括：
    - getColor、ColorStateList、Drawable 着色；
    - tokenMap、会话列表配色；
    - **资源级透明化**。
- **影响（推断）**：启动几秒后，QQ 的大部分配色和透明化就停了。下列现象很可能都来自这里：
  - P2-8：聊天页里 `AIOBackgroundContainer` 是不透明的原生底色，盖住了 Kmeext 的 `BackgroundLayerView`。dump 显示该图层存在并且 alpha=1。
  - 联系人页、设置页基本是原生配色。
  - P2-11：切换日夜间后颜色不再重映射。
- **建议**：返回类型是 `SkinnableColorStateList` 时，透明分支也走 `tintStates` 的路径：用原 states 加全 0 的 `IntArray` 调子类构造器，并复制 `skinData`。或者直接修改原对象的颜色。再补一个单测，用伪造子类作为返回类型来覆盖这条分支。

## P1-3 Kmeer 侧栏没有挂上，没有“模块 / 更多”（已确认）

截图：[浅色侧栏（原生）](screenshots/k52_qq_drawer_L.jpg) · [夜间侧栏](screenshots/k58_qq_night_drawer.jpg) · [重启后夜间侧栏](screenshots/k82_drawer_N3.jpg)

- **步骤**：联系人页点左上头像打开侧栏（首页头像被 P0-1 隐藏了，点不到）。
- **现象**：显示的是 QQ 原生侧栏，顶部换成了花翼插画，没有 Kmeer 侧栏的“模块”“更多”。计划里“点侧栏模块 → 更多”这一步无法执行。
- **日志**：`Kmeext QQ drawer kept the native view (native entries)`，每次打开侧栏都会出现。
- **原因**：
  - `QqKmeerDrawer.kt:219` 的 `required` 是 `profile, checkIn, scan, groups, wallet, files, favorites, settings, close, account`。
  - QQ 9.3.90 原生侧栏可见的入口只有：打卡、信号、关闭、资料卡、相册、收藏、文件、钱包、会员中心、个性装扮、设置、夜间、天气。**没有“扫一扫”“发起群聊 / 创建群聊”“切换账号”**。
  - 所以 `QqDrawerTargets.read()` 返回 null，走 `failOpen("native entries")`。
- **建议**：把 `scan`、`groups`、`account` 改成可选，缺失时在 Kmeer 侧栏里隐藏对应按钮，或者改去“+”菜单 / 设置页找。不要因为缺少这几个入口就整个退回原生侧栏。

## P1-4 “下拉进入小程序”开关不生效（未确认）

截图：[开关关闭时下拉](screenshots/k32_pull_2f.jpg) · [实验室打开开关](screenshots/k42_lab_on.jpg) · [开关打开时下拉](screenshots/k44_qq_pull_on.jpg) · [QQ 夜间下拉](screenshots/k64_qq_pull_N.jpg)

- **步骤**：
  1. 实验室“下拉进入小程序”为关（默认），QQ 首页下拉。
  2. 打开开关 → 立即推送（bundle #2，`publishedKmeerLab={"display":{"pullDownMiniApps":true}}`）→ 重启 QQ → 再下拉。
- **现象**：两种情况都进入原生小程序面板，开关没有区别。另外面板顶部有一截被裁的花翼插画，状态栏是黑色的。
- **代码**：
  - `QqMiniApps.blocked()` 的条件是：首页、允许壁纸、`Feature.LAYOUT`、主题 `layout.main.kmeerModule != null`，并且 `pullDownMiniApps != true`。满足时会把 `miniAppsSwitch` 的参数改成 false。
  - 管理器显示 QQ 94/94 都已定位，说明方法找到了，但关闭时没有拦住。
  - 可能的原因有两种：9.3.90 的二楼入口不再经过 `switchTwoLevel`；或者 `sync()` 因为 P0-1 的 `open` 恒为 true（`page != "main" || open` 直接 return）而从未执行重放。
  - **第二种和 P0-1 吻合，修好 P0-1 后建议先复测这一项。**

## P1-5 深色模式下壁纸几乎完全被盖住（已确认）

截图：[微信深色主页](screenshots/k45_wx_home_d.jpg) · 对照 [微信浅色主页](screenshots/k53_wx_home_L.jpg) · [QQ 夜间首页](screenshots/k63_qq_home_N.jpg)

- **步骤**：系统深色 → 冷启动微信 → 主页。QQ 夜间首页也一样。
- **现象**：微信主页背景基本是一片均匀的深棕色。在 x=1240 一整列取样，亮度在 38–56/255 之间，几乎没有起伏，看不出花翼插画。QQ 夜间首页只剩隐约的线稿。
- **原因**：
  - `BackgroundLayerView` 和 `WallpaperDarkening` 的 `THEMED` 限制要求合成后平均 L* 在 14–21 之间，最亮像素不超过 35，初始遮罩是 `veilColor(230)`。
  - 花翼是很亮的粉白插画，为了满足这个目标只能用接近不透明的遮罩。
  - 这是设计取舍，但对亮色底包来说等于没有主题。
- **建议**：给遮罩设一个上限（例如 alpha ≤ 200），或者按底包允许更高的平均亮度，再配合文字描边或局部底板来保证可读性。

## P1-6 微信主页底部 Tab 与会话行重叠（未确认）

截图：[深色，看底部](screenshots/k45_wx_home_d.jpg) · [浅色，看底部](screenshots/k53_wx_home_L.jpg)

- **现象**：深色和浅色都有。底部 Tab 栏背景被透明化，最下面一两行会话的头像、标题和摘要直接显示在“微信 / 通讯录 / 发现 / 我”图标下面，文字叠在一起。
- **猜测**：Tab 栏背景被清掉了，但列表没有在 Tab 栏上方留出 padding 或裁剪，也没有给 Tab 栏补半透明底板。需要再 dump 确认。

## P2-7 微信聊天页没有套用气泡和背景（推断）

截图：[深色聊天](screenshots/k46_wx_chat_d.jpg) · [浅色聊天](screenshots/k54_wx_chat_L.jpg)

- **现象**：浅色下是原生浅灰背景和白色气泡，深色下是原生黑色背景和深灰气泡。实验室“显示聊天背景”是开的。
- **日志**：`WeChat bubble: chat laid out without a bind callback yet`、`WeChat bubble: no visible 3220 message body or file title in bound row`。
- **代码**：`WechatBubbles.locate()` 按写死的 id 找消息体：`0x7f0a168b`（MMNeat7extView）、`0x7f0a1659`、`0x7f0a1677`。8.0.80 的 dump 里文本消息是 `MMNeat7extView id/bkl`，合并转发卡片是 `ChattingRecordMvvmView id/svx`。如果资源 id 已经变了，就会整行跳过。建议改用类型加层级来匹配，不要用数字 id。

## P2-8 QQ 聊天页没有聊天背景，气泡是原生的（推断，P0-2 连带）

截图：[QQ 日间聊天](screenshots/k30_chat.jpg) · [QQ 夜间聊天](screenshots/k66_qq_chat_N.jpg)

- **步骤**：联系人 → 群聊 → 打开一个群。
- **dump**：`OverlayLayer` 下有 `BackgroundLayerView`（Layer alpha=1）和 `DecorationLayerView`，说明 Kmeext 的背景图层挂上了。但它后面的兄弟节点 `AIOBackgroundContainer` 盖在上面，画的是原生底色。
- QQ 的透明化依赖 `Feature.COLOR` 里的资源透明映射，而这个功能在启动几秒后就被 P0-2 熔断了，所以原生底色不再变成透明。修好 P0-2 后复测。
- 输入框是粉色或棕色，发送按钮是深蓝色，配色不协调，也建议在 P0-2 修好后复看。

## P2-9 QQ 联系人页右侧露出橙色侧滑栏

截图：[联系人页](screenshots/k23_contacts_full.jpg) · [上滑后](screenshots/k28_contacts_scrolled.jpg) · [系统浅色](screenshots/k51_qq_contacts_L.jpg) · [QQ 夜间](screenshots/k60_qq_contacts_N.jpg)

- “我的好友”和“群聊”分组里的行，右边缘有一条橙色色块，行内文字被它截断。浅色和深色都有。
- 推测是行的宽度或位移被改了，露出了侧滑菜单（置顶 / 删除）的背景。还没有 dump 定位。

## P2-10 QQ 侧栏：文字被裁、“设置”图标变成实心六边形

截图：[浅色侧栏底部](screenshots/k52_qq_drawer_L.jpg) · [夜间侧栏底部](screenshots/k58_qq_night_drawer.jpg)

- 底部的“当地天气”被裁成“当地天”，浅色和深色都一样。
- “设置”图标在浅色下是黑色实心六边形，在深色下是白色实心六边形，齿轮镂空不见了。像是矢量图被整体着色，或者被替换成了蒙版形状。属于计划里的“作者图标被重着色”这一类。

## P2-11 QQ 内切换日夜间、不重启时的问题（推断）

截图：[日间切夜间：顶部黑条、底部被遮](screenshots/k58_qq_night_drawer.jpg) · [联系人页同样下移](screenshots/k60_qq_contacts_N.jpg) · [夜间切日间：资料卡白字](screenshots/k83_day.jpg) · [联系人页白字白底](screenshots/k84_after_day.jpg) · 对照 [重启后正常](screenshots/k82_drawer_N3.jpg)

- **日间 → 夜间**：侧栏和联系人页顶部出现约 60px 的黑条，内容整体下移，侧栏底部的“个性装扮”被底栏遮住。
- **夜间 → 日间**：资料卡标签、“1 条新互动”、联系人页的 Tab 文字、“可能想认识的人”的名字变成白字白底，看不见。
- 重启 QQ 后两种问题都消失。
- 推测：COLOR 已经被熔断（P0-2），换肤时不会重新映射颜色，并且窗口 insets 没有重新应用。

## P2-12 QQ 首页和二楼的系统栏是黑色

截图：[首页](screenshots/k50_qq_home_L.jpg) · [二楼面板](screenshots/k44_qq_pull_on.jpg)

浅色下首页的状态栏和导航栏是纯黑，和插画背景不协调。二楼面板的状态栏也是黑色。

## 通过 / 信息项

- **长辈模式 ✅**：
  - QQ 设置 → 模式选择 → **关怀模式**（9.3.90 里长辈模式叫这个名字）→ 开启 → 确定。
  - 管理器首页的 QQ 卡片显示 **“透明背景已暂停”**，“需要留意”里有“QQ 处于长辈模式：已暂停透明背景，以免页面错位”。
  - 日志：`transparency disabled in host mode ELDERLY`。切换瞬间还出现过一行 `host mode SIMPLE`，是过渡态。
  - 已改回普通模式并确认。
  - 截图：[模式选择](screenshots/k68_qq_mode.jpg) · [关怀模式说明页](screenshots/k69_care_tap.jpg) · [重启提示](screenshots/k72_dialog.jpg) · [管理器首页“透明背景已暂停”](screenshots/k74_mgr_home_care.jpg) · [需要留意](screenshots/k75_mgr_attention.jpg) · [改回普通模式](screenshots/k87_mode_check.jpg)
- **微信 39/40**：未定位的是 `list.conversation.recycler`（会话列表行，复用布局），见[截图](screenshots/k75_mgr_attention.jpg)。主路径 `list.conversation` 已定位，影响不大。
- **微信通讯录**：浅色和深色下都完全是原生样式，没有壁纸和配色。不确定是不是设计如此。
- **管理器体验**：
  - 点“使用此模块”不会推送（[使用后](screenshots/k07_home_after.jpg)、[工作室菜单](screenshots/k08_studio_menu.jpg)、[推送后](screenshots/k09_pushed.jpg)），要到工作室 ⋮ → 立即推送到宿主才生效，容易让人以为没起作用。
  - “主动查询宿主状态”默认开启，会在宿主里注册带签名保护的接收器。在意风控的用户可能希望默认关闭，或者至少有说明。
- **稳定性**：整轮没有 FATAL EXCEPTION，QQ、微信和 Kmeext 也都没有 ANR。
- **转发记录**：受 P0-1 影响进不了会话列表，只能从联系人进群。群里的合并转发卡片在微信侧能看到，但它的气泡也没有被主题化（见 P2-7）。QQ 侧的转发记录页没有测到。
- **其它底包**：这一轮只测了花翼。P0-1 和 P0-2 都不依赖底包（判定逻辑和资源钩子与底包无关），预计其它底包也会出现。

## 复测建议顺序

1. 修 P0-2（透明分支的返回类型）和 P0-1（二楼判定），然后看 QQ 首页、聊天背景、日夜间切换是否一起恢复。
2. 复测 P1-4：下拉开关在 `open` 判定修好后是否生效。
3. 修 P1-3：侧栏必需入口放宽后，再测“模块 → 更多”。
4. 微信：Tab 重叠（P1-6）、气泡 id（P2-7）、深色压暗上限（P1-5）。

## 截图

共 88 张，在 [screenshots/](screenshots/) 下，文件名就是拍摄顺序（k01–k88）。原图是 1280×2772 的 PNG，这里缩到 720 宽并转成 JPEG。

打码规则（马赛克块 24px，用的是 [scripts/redact.ps1](scripts/redact.ps1) 和 [scripts/plan.ps1](scripts/plan.ps1)）：

- **整屏打码**（状态栏以下全部）：QQ/微信的会话列表、聊天页、微信通讯录、微信下拉面板，以及停用后的原生首页。布局、配色、底栏重叠、黑条这些现象仍然看得出来，文字和头像看不清。
- **局部打码**：
  - QQ 空首页只遮左上昵称和左下头像气泡；
  - 侧栏只遮资料卡（昵称、QQ 号、头像、标签）；
  - 联系人页遮左上头像和“可能想认识的人”以下的列表；
  - QQ 设置页遮账号头像；
  - 顶部弹出的消息通知也遮掉。
- **不打码**：Kmeext 管理器、工作室、实验室、QQ 的模式选择和关怀模式页、QQ 小程序面板。这些页面没有个人信息。

其中也会看到 Kmeer 底包的插画，只是作为界面效果出现，分辨率已降低。底包文件本身没有提交。
## 测试后手机状态

- Kmeext 在 Vector 里**已停用**，作用域保留。不停用的话 QQ 首页一直看不到会话。要继续用的话，在 Vector 里重新启用，再强停 QQ 和微信。
- 系统深色模式恢复为“开”（原状），QQ 恢复为日间和普通模式，并回到消息页。
- Kmeext 的实验室“下拉进入小程序”在测试中被打开并推送了（bundle #2），没有改回。HMA 没改动。
- 临时文件（`/sdcard/_vt.png`、`/data/local/tmp/vv*.zip` 等）已删除。
