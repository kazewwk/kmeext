# QQ 美化参考项目研究：qqmoremd / ModernQQ / QAuxiliary

> 快照：qqmoremd `f5b44ef`（2026-11-29）、ModernQQ `2d717d8`（2026-12-06）、QAuxiliary `e47b2fd`（2026-12-01）。
> 证据写作 `仓库/…/文件:行号`，`…` 表示省略的中间目录（源码文件名在仓库内唯一）。类名省略 `com.tencent.` 前缀。**【做法】** = 项目实际这样做；**【推断】** = 本文判断，待真机验证。

## 0. 概览

| 项目 | 许可证 | 框架 | 宿主 | 路线 | 可借鉴程度 |
|---|---|---|---|---|---|
| qqmoremd | **无 LICENSE**（`qqmoremd/README.md:1508`） | libxposed 102，min=target=102 | QQ 9.3.85（`README.md:1448`） | 运行期拦截取色，换成 MD3 色板 | **高，只借思路**：摸清了 QQ 皮肤引擎的出口，有真机数据 |
| ModernQQ | GPL-3.0（fork 自 Material3Tim） | libxposed 101–102 | QQ 9.3.75 | 用全屏 ComposeView 接管 UI | **中**：宿主资源、Context、窗口代码可移植；整体接管与“只加视觉层”冲突 |
| QAuxiliary | 源码头为 GPL-3 式，另附加 EULA | libxposed 100/101，兼容旧 Xposed，内置 LSPlant | QQ ≥ 8.2、TIM | 功能型模块，不做主题 | **高，只借思路**：ClassLoader 与热补丁、进程划分、DexKit 缓存、错误追踪 |

**结论**：三个项目都没有在 QQ 原生界面上做全局壁纸或透明化，这部分没有现成实现。不过 qqmoremd 摸清的颜色出口和容器链，可以直接作为透明化的落点。

## 1. Hook 框架与入口

- **qqmoremd【做法】**：在 `onModuleLoaded` 记下进程名，非主进程直接跳过（`qqmoremd/…/QqMoreMdModule.kt:46,58`）。`onPackageLoaded` 阶段（早于 Application.onCreate）装 framework 层 Hook，因为 QQ 会把颜色缓存进静态字段（`:55-64`）。`onPackageReady` 阶段用 `param.classLoader` 装宿主类 Hook（`:66-106`）。不处理热补丁。
- **ModernQQ【做法】**：`PackageReadyParam` 不带进程名，改从 `ModuleLoadedParam` 取，再退到 cmdline（`ModernQQ/…/ModernQQModule.kt:59-74`）。返回键要截在 `SplashActivity.doOnKeyDown`（`…/QqUiHook.kt:300-331`）。`libxposed:service` 不用 implementation 依赖时，LSPosed 2.x 会静默丢弃模块（`docs/QQ适配.md:181-200`）。
- **QAuxiliary【做法】**
  - 一个入口同时兼容 API 100 和 101（`QAuxiliary/…/Lsp10xUnifiedHookEntry.java:43-88`），只在 `isFirstPackage` 时初始化（`…/Lsp101HookEntry.java:60-84`）。
  - 用 `HybridClassLoader` 作模块 CL 的 parent：`com.tencent.`、`mqq.` 等类交给宿主加载，androidx/kotlin 不从宿主取（`…/HybridClassLoader.java:37-120`）。
  - `onPackageReady` 早于 Application 创建，所以 Hook `QFixApplicationImplProxy.attachBaseContext`，并在同一线程 Hook `BaseDexClassLoader` 构造器，捕获 Tinker 补丁 CL（`…/StartupHook.java:145-217`）。
  - 正式初始化挂在启动任务上：旧版 `LoadDex`，NT 版 `NtTask` 工厂（`task.d`/`task.c`）（`:231-253,325-355`）。
  - 按进程名后缀划分 MAIN/MSF/PEAK/TOOL/QZONE 等进程（`…/SyncUtils.java:96-111,228-270`）。

## 2. 资源注入与 QQ 皮肤引擎

**QQ 的四层取色**（qqmoremd 实测）：framework Resources（QQ 自己覆写了 `ResourcesWrapper` 等，`qqmoremd/docs/qq_internals.md:45-53`）→ `theme.SkinEngine`（解析 `r/` 资源树）→ v2 引擎 `theme.v2.loader.b`/`attr.b` → QUI token 表（日间 1001、夜间 1002，各 181 条，`docs/skin_loader.md:57`）。QQ 换主题不走 `setTheme`（`qq_internals.md:323-338`），API 102 也没有 XResources（`README.md:141`）。

- **qqmoremd【做法】**
  - 接管 SkinEngine 的 `getColor`、`loadColorStateList`、`loadDrawable`（`…/MqResHook.kt:79-114`），其中 `SkinnableColorStateList` 只能原地改值；用 `QUITintHelper.tint` 给 9-patch 强制染色（`:123-145`）；v2 引擎写死混淆名（`:160-218`）。
  - QUIUtil 的 token 方法只改值，不增删 key，保留 alpha（`…/MqQuiHook.kt:115-160`）。哨兵实测：token 表只驱动气泡，聊天页 15.86% 像素变色，列表页 0%（`README.md:400,1423`）。
  - 实时刷新：清缓存后调用 `SkinEngine.getInstances().notifyUIChanged`（`MqResHook.kt:375-390`）。`recreate()` 会把 QQ 顶回登录页（`README.md:756-759`）。token 表是静态缓存，改了必须重启 QQ。
- **ModernQQ【做法】**
  - 用 `addAssetPath(模块apk)` 自建 Resources 并校验 marker（`ModernQQ/…/ModuleResources.kt:84-136`），失败时用 `ResourcesLoader` 注入宿主（`:200-219`）；APK 路径取多个候选（`:34-77`）；彻底失败就重启 QQ，带防循环（`:170-192`）。
  - `ModuleContext` 必须以 `Theme_DeviceDefault` 为底，否则文本放大镜会崩溃（`…/ModuleContext.kt:15-43`）。
- **QAuxiliary【做法】**
  - 模块资源包 ID 设为 `0x39`（`QAuxiliary/app/build.gradle.kts:251-252`），检测到 0x7f 拒绝加载（`…/StartupAgent.java:67-68`）。
  - API 30 及以上用 `addLoaders`，失败时退回 `addAssetPath`（`…/Parasitics.java:105-180`）。
- **对 SkinEngine 的处理**：qqmoremd 拦截输出；QAuxiliary 只用 `ThemeUtil` 判断夜间；ModernQQ 完全绕开。用 `setSkinRootPath` 换整个皮肤目录尚无人验证（`qq_internals.md:711-718`）。

## 3. 名称稳定性与定位方法

具体类、方法见第 8 节。
- **名称是否稳定**：Activity、`*Impl`、`*VB` 类名固定；`v2.loader.b`、`itempart.background.b` 这类是混淆名；资源 ID 和资源名每个版本都会重排。QQ 9.x 没有 MainActivity，`SplashActivity` 同时承载登录页（`qq_internals.md:438-444`）。
- **定位方式【做法】**：qqmoremd 直接写死；ModernQQ 依次尝试接口、签名扫描、分层回退（`ModernQQ/…/QqCompat.kt:11-30`）；QAuxiliary 用 DexKit 字符串加包名过滤、按版本挑候选类、用 `$N.this$0` 反推外部类（`…/Initiator.java:456-473`）。

## 4. 透明化、背景与夜间模式

- **ModernQQ【做法】**：在 DecorView 顶层 `addView` 一个 ComposeView（`…/UiHost.kt:392-405`）。QQ 会重设窗口，所以在 layout 和 insets 回调里节流重新应用沉浸标志（`:419-447`）；adjustResize 与 IME insets 叠加会让输入框跳一下，改用 ADJUST_NOTHING（`:466-482`）。QQ 的 Activity 不是 `LifecycleOwner`，需要自造（`…/HostOwners.kt:28-40`）。
- **qqmoremd【做法】**：系统栏只改颜色，不设 `decorFitsSystemWindows(false)`，否则 QQ 顶栏会钻进状态栏（`…/MqSystemBarHook.kt:14,51`）。
- **可用的落点**（qqmoremd 资料）
  - 消息页容器链：`QQTabHost > DrawerFrame > DragFrameLayout > tabcontent > ConversationContainer > ListViewBackgroundView + … > ClipSkinnableRecycleView`（`qq_internals.md:572-573`）。
  - 页底由 `ListViewBackgroundView.H(F)` 设置（`:563-566`）；会话行白底来自 `ChatsColorCache.m`（`…/MqChatsListBgHook.kt:14-60`）；底栏是 `QQBlurViewWrapper` 加皮肤图（`qq_internals.md:463-468`）。
  - 气泡是圆角写死的 shape 资源（`:71-77`），文字色由 `BubbleTextColorManagerImpl.calculateTextColor` 按聊天背景自动计算（`:55-63`）。**换聊天背景必须同时接管文字色。**
- **夜间与简洁模式【做法】**：夜间按 `ThemeUtil.getUserCurrentThemeId` ∈ {1103, 2920, 2963} 判断（`QAuxiliary/…/ResUtils.java:107-118`）；简洁模式读 `key_simple_ui_switch`（`…/nextalone/util/Utils.kt:31-43`）。
- **踩过的坑**
  - Hook 回调漏掉 `proceed()` 会黑屏；返回值类型必须一致（`qqmoremd/README.md:141-146`）。
  - 性能：`Resources.getColor` 有 3378 个调用点，qqmoremd 挂了 30 多个 Paint/Canvas Hook（`…/MqSkinHook.kt:113-631`）；气泡 Hook 约每秒 68 次（QAuxiliary `…/BaseBubbleBuilderHook.kt:52-54`）；ModernQQ 无条件录制 backdrop 导致卡顿（`docs/AGENTS-detail.md:215`）。
  - 在宿主里用 Compose 的 Selected 语义会导致 QQ 崩溃（`README.md` §7.1 第 5 条）。

## 5. DexKit 用法

只有 QAuxiliary 用了 DexKit，另两个项目检索无结果。QAuxiliary 带 EULA，以下只描述做法，不贴代码。

- **目标定义**：密封类分三种（`QAuxiliary/…/DexKitTarget.kt:54-77`）：
  - `UsingStr`：多个字符串取“或”；
  - `UsingStringVector`：组内“与”、组间“或”；
  - `UsingDexKitBridge`：自定义 finder。
- **缓存**：
  - 键为 `cache#<名>#<宿主 versionCode>`（`:79-89`）；
  - 查找失败存哨兵 `NO_SUCH_METHOD`（`…/DexKit.kt:31-53`、`…/DexKitDeobfs.kt:111-118`）；
  - 模块升级时整体清空（`…/ConfigItems.java:45-57`）；
  - 结果多于一个时返回 null（`DexKitTarget.kt:91-111`）。
- **执行**：
  - `DexKitBridge.create(sourceDir)` 以引用计数共享；字符串目标合并为一次 `batchFindMethodUsingStrings`（`DexKitDeobfs.kt:53-121,203-215`）。
  - 在 `LoadData.doStep` 之后同步执行，并铺进度遮罩（`…/InjectDelayableHooks.java:82-199`）。
- **代表性 finder**：
  1. 在 `aio/title/` 包内找用到 `"99+"` 的方法（`DexKitTarget.kt:648-653`）。
  2. 输入栏：两组字符串互为兜底，限定在 `aio/input` 包内（`:747-753`）。
  3. 两步查找：先在 `AIOMsgItem` 里找同时用到 `senderUid` 和 `peerUid` 的方法，再找调用它且返回 String 的方法（`:1171-1189`）。
  4. 在 `AIOAvatarContentComponent` 中找无参、返回 void、且调用 `setOnClickListener` 的方法（`…/MultiForwardAvatarHook.kt:91-107`）。

## 6. 版本兼容

- **qqmoremd**：只适配 9.3.85（16920），混淆名写死。资源 ID 改为运行时用 `getResourceEntryName` 反查（`…/MqChatsListBgHook.kt:61,416`）。
- **ModernQQ**：标注 9.3.75（16920），附升级检查清单（`docs/QQ适配.md:140-155`）。
  - 【推断】版本号标注有误：QAuxiliary 表中 9.3.55 = 15900，之后每个小版本约 +170（`…/QQVersion.java:219-229`），推算 16920 对应 9.3.85。
- **QAuxiliary**：用 `qqnt.base.BaseActivity` 是否存在判断 NT 版（`…/QAppUtils.java:44-50`）。NT 版的变化包括：启动入口由 LoadDex 换成 NtTask；9.2.30 起气泡改走 `handleUIState`（`BaseBubbleBuilderHook.kt:72-105`）；9.0.30 起 `generateTabItem` 变为 12 参（`…/HideBottomTabTitle.kt:51-55`）；9.2.66 起热补丁在模块初始化前生效（`…/DisableHotPatch.kt:74-77`），因此同一 versionCode 的类结构也可能不同。

## 7. 稳定性

| 项目 | 异常隔离 | 开关与回退 | 诊断 |
|---|---|---|---|
| qqmoremd | PROTECTIVE 加 try/catch，未调用原方法时补调 `proceed`（`…/MqHook.kt:64-108`） | 用 getprop 分组关闭 Hook（`…/MqSkinHook.kt:62-96`）；没有安全模式 | 洋红哨兵（`…/MqQuiHook.kt:71`）、颜色普查 |
| ModernQQ | `runCatching`，类缺失只告警（`…/QqUiHook.kt:87-91`） | 可切回原生界面（`…/UiHost.kt:80-96`） | 打印宿主版本 |
| QAuxiliary | `traceError` 按功能去重存错误，最多 100 条（`…/BaseFunctionHook.kt:59-76,118-136`）；回调 try/catch 加全局总闸（`…/cc/ioctl/util/HookUtils.kt:33-45`） | **手动**安全模式文件（`…/SafeModeManager.java:44-47`、`…/MainHook.java:112-117`）；没有崩溃计数 | 排障页按功能列出错误 |

## 8. QQ 界面 Hook 点汇总

| 区域 | 类 / 特征 | 方法 | 定位 | 来源 |
|---|---|---|---|---|
| 主框架、登录 | `mobileqq.activity.SplashActivity`；`mqq.app.AppActivity`；`MobileQQ.peekAppRuntime()` | onResume、doOnKeyDown；onBackPressed；getCurrentUid | 固定 | ModernQQ `…/QqUiHook.kt:48-61,135-156,179-205,300-331` |
| 底栏 | `widget.QQTabHost`（TabHost）、`QQTabWidget`、`TabDragAnimationView`（Lottie）、`QQBlurViewWrapper` | setTabDrawable | 固定 | qqmoremd `qq_internals.md:446-468` |
| Tab 项与页面 | `activity.home.impl.TabFrameControllerImpl`；页面类 `home.Conversation`、`contacts.base.Contacts`、`leba.Leba`、`GuildMainFrame` | `generateTabItem`（12 参）返回 View；`addFrame(…,Class,…)` | 固定，按参数个数选重载 | QAuxiliary `…/HideBottomTabTitle.kt:51-61`、`…/SimplifyBottomTab.kt:41-66` |
| 消息列表 | `qqnt.chats.core.adapter.ChatsListAdapter`、`ChatRecentContactItemLayout`（纯代码）、`ClipSkinnableRecycleView`、`ListViewBackgroundView` | `H(F)` 设页底 | 方法混淆 | `qq_internals.md:515-530,563-566` |
| 会话行颜色与背景 | `qqnt.chats.utils.ChatsColorCache`；`chats.core.itempart.background.b` | `m(Context,int):int`（颜色唯一出口）；`a(itemdata.j,View)` | 方法混淆 / 全混淆 | qqmoremd `…/MqChatsListBgHook.kt:70-76,155-213` |
| 消息页顶部 | `chatlist.MainChatsCardContainerPartImpl`、`chats.core.ui.third.ThirdContainer`、`MiniOldStyleHeaderNew` | (Context,boolean)、(List) | 按版本选候选 | QAuxiliary `…/DisableChatsCardContainer.kt:46-51`、`…/DisableThirdContainer.kt:45-52` |
| AIO 生命周期、标题栏 | `aio.base.chat.ChatPie`（特征串 `rootVMBuild`）；`mobileqq.aio.title.AIOTitleVB` | 用到 `"99+"` 的方法 | DexKit | `…/DexKitTarget.kt:648-653,733-745` |
| 消息项、气泡 | `aio.msglist.holder.AIOBubbleMsgItemVB`；`…template.AIOReceiverBubbleTemplate` | handleUIState、getHostView | 按签名 | `…/BaseBubbleBuilderHook.kt:66-85` |
| 气泡内容 | `qqnt.aio.widget.AIOMsgTextView`；`qqnt.aio.widget.BubbleImageView` | onDraw、setText；setRadius | 固定 | `qq_internals.md:153-160,186-190` |
| 气泡颜色 | `vas.bubble.impl.BubbleTextColorManagerImpl`；QUI token `bubble_host_*`、`bubble_guest*` | calculateTextColor(II)I；`vas.theme.api.QUIUtil.getCurrentTokenMap` | 固定 | `qq_internals.md:55-63`、`…/MqQuiHook.kt:115-160` |
| 头像 | `aio.msglist.holder.component.avatar.AIOAvatarContentComponent`；`avatar.utils.AvatarUtil` | 调用 setOnClickListener 的无参 void 方法；`adjustFaceShape(byte)` | DexKit | `…/MultiForwardAvatarHook.kt:91-107`、`…/NewRoundHead.kt:53-95` |
| 输入栏、面板 | `aio.input.simpleui.AIOInputSimpleUIVBDelegate`、`InputBarTokenResUtil`、`qqnt.aio.shortcutbar.PanelIconLinearLayout` | a/b/c/d | DexKit / 混淆 | `DexKitTarget.kt:747-753,1198-1203`、`qq_internals.md:350` |
| 侧边抽屉 | `mobileqq.QQSettingMeView`；V9 版为 `mobileqq.ab`；`QQSettingMeMenuPanelPart` | onInitView；抽屉宽度 dimen `akx` | 部分混淆 | `…/SimplifyQQSettingMe.kt:171-174,262-265,302`、`…/ChangeDrawerWidth.kt:63-76` |
| 设置页 | `QPublicFragmentActivity` + `setting.main.MainSettingFragment` | `setting.processor.g/h/i/j` | 处理器混淆 | `…/SettingEntryHook.java:93,175-227` |
| 资料页 | `profilecard.activity.FriendProfileCardActivity` | — | 固定 | `…/Initiator.java:371-373` |
| 皮肤引擎 | `theme.SkinEngine`；`vas.theme.api.QUITintHelper` | getColor、loadColorStateList、loadDrawable、notifyUIChanged；tint(Paint,String,String) | 固定 | `…/MqResHook.kt:79-145,375-390` |
| v2 主题 | `theme.v2.loader.b`、`attr.b` | d/e/f(Context,int)、c/d/e() | 全混淆 | 同上 `:160-218` |
| 夜间、简洁 | `vas.theme.api.ThemeUtil` | getUserCurrentThemeId、getUinThemePreferences | 固定 | `…/ResUtils.java:107-118` |

## 9. 可移植代码清单

只有 ModernQQ 可以直接移植（GPL-3.0，保留 linx3141 和 haperwu 的署名）；qqmoremd 和 QAuxiliary 只借思路。

| 文件 / 函数 | 许可证 | 在 Kmeext 中的位置 |
|---|---|---|
| `ModernQQ/…/ModuleResources.kt`（取 APK 路径、建 Resources、注入、重启恢复）、`…/ModuleContext.kt` | GPL-3.0 | `android/engine`：宿主侧模块资源与 Context，仅用于恢复界面等场景 |
| `ModernQQ/…/UiHost.kt:419-482`：节流重设沉浸窗口 | GPL-3.0 | `android/engine` 窗口层，只在透明页面启用 |
| `ModernQQ/…/ModernQQModule.kt:59-74`（取进程名）、`…/QqUiHook.kt:48-61`（登录判定） | GPL-3.0 | `app`、`adapters/qq` |
| `ModernQQ/…/liquid/Lens.kt:89-226`：AGSL 写的 SDF、折射、色散，改编自 Kyant0/AndroidLiquidGlass | **Apache-2.0** | `android/render` 液态玻璃，需从 Compose 改到 RenderNode |

## 10. 对 Kmeext 的建议

1. **入口与进程**：`libxposed:service` 必须用 implementation 依赖。在 `onModuleLoaded` 记录进程名，拿不到时读 cmdline。只在主进程启用；`:peak`（图片查看器）作为可选扩展。
2. **两阶段加载【推断】**
   - A：在 `onPackageReady` 或 `onPackageLoaded` 只装框架层 Hook，抢在 QQ 缓存颜色之前。
   - B：Hook `Instrumentation.callApplicationOnCreate`，此时 QFix/Tinker 已换好 CL；改用 `app.classLoader` 跑 DexKit 并装宿主层 Hook，取代 QAuxiliary 的构造器 hack。
3. **DexKit 缓存**
   - 缓存键 = versionCode + base.apk 的大小与修改时间 + `tinker/patch-*.apk` 哈希 + finder 版本。
   - 管理器预跑时看不到补丁，所以宿主要先用实际 CL 验证缓存，验证失败再到后台重查。
   - 失败结果用哨兵缓存；查到多个结果时返回 null；字符串类 finder 合并成一次批量查询；不阻塞启动。
4. **颜色走 QQ 自己的出口**：`adapters/qq` 维护数据化的 `qq_token_map`（QUI token 与 SkinEngine 资源名 → Kmeext 标准颜色键）。
   - 气泡、输入栏走 QUIUtil；顶栏、底栏走 SkinEngine 和 QUITintHelper；会话行走 `ChatsColorCache.m`。
   - 只改值，保留 alpha；按 `getResourceEntryName` 识别资源。
   - 全局 Paint/Canvas Hook 只用于诊断，默认关闭。
5. **透明化【推断】**
   - `main`：清空 `ListViewBackgroundView` 和 RecyclerView 的背景，会话行颜色改为 `listItem.background`。
   - `tabBar`：替换 `QQTabWidget` 的背景，并停用 `QQBlurViewWrapper`。
   - `chat`：清空 AIO 根背景和 window 背景，同时接管 `calculateTextColor`。
   - 系统栏只改颜色。
6. **气泡**：圆角写死，只能整体替换 Drawable。在 `AIOBubbleMsgItemVB.handleUIState` 之后给内容 View 换上 Kmeext 的 Drawable；缓存反射结果，回调里不分配对象。
7. **深色模式**：是否应用 `dark` 以 QQ 夜间主题 ID 为准，系统 uiMode 只作参考；简洁模式当作适配器的一个变体。
8. **热重载**：不用 `recreate`，按“清缓存 → `notifyUIChanged` → 在 layout 外 post `notifyDataSetChanged`”的顺序刷新；token 表等要重启才生效的字段，在管理器里标出来。
9. **页面识别**：主界面和登录页同属 SplashActivity，设置页在 QPublicFragmentActivity 里，所以要按 Fragment 和 Tab Frame 类识别。登录页不做透明化。
10. **资源**：宿主侧不注入模块资源，Drawable 用代码生成，素材经 `openRemoteFile` 读取；确需注入时，用非 0x7f 包 ID 配合 ModernQQ 的独立 Resources。
11. **稳定性**
    - `SafeHook` = PROTECTIVE + 自己的 try/catch；回调未调用原方法时补调 `proceed`；返回值类型严格一致。
    - 按功能去重记录错误，并接入熔断。
    - 在自动安全模式之外，再加一个 `Android/data/com.tencent.mobileqq/kmeext_safe_mode` 文件作手动开关。
    - 哨兵染色和分组关闭 Hook 放进管理器的“诊断”页。
12. **兼容 LSPosed 与 Vector**
    - 宿主内 RemotePreferences 只读。
    - `openRemoteFile` 的文件名不能含路径分隔符（`api/…/XposedInterface.java:588-594`）。
    - 嵌入式框架会抛 `UnsupportedOperationException`，需要回退。
    - Android 14 及以上注意 W^X 告警（`QAuxiliary/…/StartupAgent.java:115-121`）。
13. **finder-verify**：拿第 8 节的表做各版本冒烟测试，混淆名一律改成 DexKit 特征。

## 未能确认

- 9.3.x 上 NT AIO 的宿主 Activity/Fragment：三个项目都没有直接 Hook，名称未知。
- 有热补丁时，`app.classLoader` 是否就是补丁 CL。
- 把 `setSkinRootPath` 指向自造目录能否生效。
- ModernQQ 标注的版本号与 versionCode 是否一致。
- 用户启用增值主题或增值气泡时，上述颜色出口的行为。
