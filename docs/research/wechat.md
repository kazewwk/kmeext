# 微信美化参考项目研究（wcx / MDWechat / WeKit / Wex）

> 2026-12-05 只读研究，证据格式为 `仓库/路径:行号`。标“推断”的是我的判断，其余是代码的实际行为。
> 路径缩写：`WK:`=`WeKit/app/src/main/java/dev/ujhhgtg/wekit/`，`WKB:`=`WK:features/items/beautify/`，`WX:`=`wcx/app/src/main/java/com/Johnny/wcx/`，`WXB:`=`WX:features/items/beautify/`，`HC:`=`wcx/app/src/main/java/h/Hchat/`，`MD:`=`MDWechat/app/src/main/java/com/blanke/mdwechat/`，`WE:`=`Wex/main/java/wex/ui/core/`。

## 0. 概览

| 项目 | 许可证 | 框架 | 最近提交 | 适配微信 | 可借鉴程度 |
|---|---|---|---|---|---|
| WeKit | GPL-3.0 | libxposed 102 + 旧 API 51，DexKit 2.2.0 | 2026-11-10 | 8.0.65–8.0.78（`WeKit/AGENTS.md:187`） | 高：基础设施 |
| wcx | GPL-3.0；`h/Hchat` 未声明许可证 | 同 WeKit（分支） | 2026-12-05 | 8.0.77–8.0.79（`wcx/README.md:216-221`） | 高：美化最全 |
| Wex | GPL-3.0 | 旧 API（`Wex/build.gradle.kts:94`） | 2026-08-04 | 8.0.67–8.0.76（`Wex/main/assets/version_map.json`） | 中低 |
| MDWechat | GPL-3.0 | 旧 API 53 | 2019-05-04 | 6.6–7.0.4 | 低，只借思路 |

**许可证注意**：WeKit 和 wcx 的 `Themes.kt` 自述“从 cherrywechat_deobf 忠实移植”（`WKB:Themes.kt:105-107`），也就是从反编译的闭源模块改来。这部分和 `h/Hchat` 一样，只总结思路，不复制代码。

## 1. 入口与进程

- **WeKit/wcx 的双入口**：`LxpHookEntry.onPackageReady` 只处理 `isFirstPackage`（`WeKit/app/src/standard/java/dev/ujhhgtg/wekit/loader/entry/lxp/LxpHookEntry.kt:13-33`）；旧 API 入口是 `Xp51HookEntry`。两者都进入 `ModuleLoader.init`，每进程只执行一次（`WK:loader/entry/common/ModuleLoader.kt:18-38`）。`module.prop` 中 `target=102`（wcx 为 101），`scope.list` 只列 `com.tencent.mm`。
- **启动时机与 Tinker**：
  - 先 Hook `com.tencent.mm.app.Application.attachBaseContext`，再在其中 Hook `Instrumentation.callApplicationOnCreate`，然后执行 `StartupAgent`（`WK:loader/startup/UnifiedEntryPoint.kt:41-56`）。
  - 宿主 ClassLoader 取 `application.baseContext.classLoader`（`WK:loader/startup/StartupAgent.kt:42-44`）。
  - 没有 Tinker 专门分支。推断：此时补丁已加载。
  - Wex 和 MDWechat 则 Hook 框架类 `Activity.onResume`，再比较类名 `com.tencent.mm.ui.LauncherUI`，以此绕开 Tinker（`WE:feature/HomeCardManager.kt:32-43`，`MD:hookers/LauncherUIHooker.kt:53-60`）。
- **多进程**：
  - WeKit 按进程名后缀分出 PUSH、APPBRAND*、TOOLS*、EXDEVICE 等（`WK:utils/TargetProcesses.kt:42-97`）。功能默认只在 MAIN 进程启用（`WK:features/core/BaseFeature.kt:35,57`），所有美化功能都用这个默认值。
  - MDWechat 跳过带 `:` 的进程（`MD:WechatHook.kt:19`）。
  - Wex 不区分进程（`WE:xposed/HookEntry.kt:106-110`）。

## 2. 换色

- **MDWechat**：
  - 用 `ActionBarContainer.setPrimaryBackground` 和 `PhoneWindow.setStatusBarColor` 换主色（`MD:hookers/ActionBarHooker.kt:25-48`，`MD:hookers/StatusBarHooker.kt:30-80`）。
  - 在 `AbsListView.obtainView` 里按“类名树签名”识别列表项和左右气泡，再改色（`MD:hookers/ListViewHooker.kt:50-228`，`MD:util/ViewTreeUtils.kt:12-38`）。
  - 全局 Hook `setBackground*`，吞掉微信重设背景的调用（`MD:hookers/ConversationHooker.kt:289-309`）。
  - 没有 Hook Resources。
- **WeKit/wcx 的 MonetEngine**：只替换品牌绿 `0xFF07C160`，手段有 `Paint.setColor`、ColorDrawable、`MMSwitchBtn` 字段和输入光标（`WXB:MonetEngine.kt:41,89-169`）。
  - WeKit 另有 root RRO 方案（`WK:utils/monet/MonetOverlayApkWriter.kt:142`）。
  - 资源注入用 `ResourcesLoader`，失败时退回 `addAssetPath`，资源包 id 设为 0x69（`WK:loader/utils/ResourcesInjector.kt:33,80-92`）。
- **Wex**：只把底栏做成胶囊形（`WE:xposed/HookEntry.kt:758-817`）。

## 3. 透明化与背景

- **底衬（Themes）**：在 `LauncherUI.onResume` 时，往 `content.parent` 和各 ViewPager 页的 index 0 插入背景 ImageView（`WXB:Themes.kt:2709-2759,1131-1146`）。
  - 要逐个处理宿主的不透明容器：`WeUIBounceViewV2` 的颜色 setter 置 0（`:1517-1532`），`ConversationListView` 的 Paint 置透明（`:2374-2383`），`DynamicBgContainer`、`GradientColorBackgroundView`、`TaskBarBottomView` 的 onDraw 置空（`:2386-2400`），`MoreTabUI`（`:2474-2498`）。
  - **背景锁**：给视图打 tag，全局 Hook `View.setBackgroundDrawable`，对有 tag 的视图把参数改成 null（`:1508-1514,346-352`）。文字色用同样方式锁定（`:2930-2947`）。
- **顶层覆盖（ThemeStore 等）**：在 DecorView 最上层加一个不可点击的半透明 ImageView（`WXB:ThemeStore.kt:458-505`，`WKB:ApplyGlobalBackground.kt:411-447`）。注释说底衬失败是因为“根布局不透明，会盖住底衬”（`WXB:ThemeStore.kt:455-456`）。推断：覆盖层本质是蒙色，故透明度上限 0.6（`WXB:TabTheme.kt:487-491`）。
- **聊天背景**：Hook `ChattingBackgroundComponent.initBackground`，只在当前背景是 `ColorDrawable` 时替换，保留用户自设的图（`WXB:Themes.kt:1786-1793`）。去暗化则是隐藏 `#99000000` 那一层（`WKB:DisableChatBackgroundDimming.kt:20-45`）。
- **状态栏**：设透明并加 `LAYOUT_FULLSCREEN`、`SHORT_EDGES`（`WXB:Themes.kt:627-638`）；Hook `HomeUI.setActionBarColor`（`:2763-2770`）；白名单页面设 `fixStatusbar=false`（`:2787-2796`）。
- **已知问题**：
  - 聊天页、图片查看器、扫码页会透出壁纸，需要排除（`WXB:ThemeStore.kt:344-413`）。
  - resume 和切 Tab 时，微信会把 ActionBar 刷回白色，只能延迟重试（`WXB:TabTheme.kt:245-259`）。
  - 状态栏 padding 会叠加两次（`WX:features/items/chat/ImmersiveStatusBar.kt:243-248`）。
- **深色模式**：几乎无人处理。Wex 读 `uiMode`（`WE:xposed/HookEntry.kt:769-772`）；Hchat 的气泡可配单独的深色素材（`HC:hooks/items/messagebubble/MessageBubbleFeature.kt:179-183`）。

## 4. DexKit（WeKit/wcx）

- **初始化**：`DexKitBridge.create(HOST, true)`，空闲 30 秒关闭（`WK:utils/reflection/DexKitUtils.kt:24-85`）。缓存缺失时弹修复框，先试云缓存再本地查找（`WK:features/core/FeaturesLoader.kt:131-161`）。
- **缓存**：
  - 每个功能一个 JSON，放在 sdcard 的 `dex_cache/` 下（`WK:dexkit/cache/DexCacheManager.kt:35-53`）。
  - 全局键是 `versionName+versionCode`（`WK:loader/startup/WeLauncher.kt:25-28`）。
  - 每个功能另有 `methodHash`，是构建期对查找代码算的 MD5（`WeKit/buildSrc/src/main/kotlin/GenerateMethodHashesTask.kt:51,69-70`）。
  - Hchat 的缓存键还加上了 tinkerId、patchId、APK mtime 和模块版本（`HC:hooks/api/runtime/WeChatVersionApi.java:120-166`）。
- **失败处理**：缓存不完整的功能整体跳过（`WK:features/core/FeaturesLoader.kt:66-72`）；设了 `allowFailure` 的目标找不到时得到占位，功能自己检查 `isPlaceholder`（`WK:dexkit/dsl/DexDelegates.kt:63,363`）；`enable()` 出错就 `unhookAll`（`WK:features/core/BaseFeature.kt:56-67`）。
- **批量查找**：4 个协程共用一个 bridge，单项出错不影响其他项（`WK:dexkit/resolution/DexResolutionBatch.kt:26-77`）。
- **适配经验**（`wcx/adaptation/wechat-versions.md:79-121`）：8.0.76 起日志持续被删，还有“孤儿串”；特征优先级为协议/XML 关键字 ≈ 方法签名 > TAG+结构 >> 日志串。
- **注意**：`usingStrings(vararg)` 默认用 Contains 匹配（`DexKit/dexkit/src/main/java/org/luckypray/dexkit/query/matchers/StringMatcher.kt:36`）。wcx 注释说“因为精确匹配所以命中不到”（`WX:features/api/ui/WeChatMessageViewApi.kt:69-76`），这站不住。推断：实际是命中了多个方法。要精确匹配应改用 `usingEqStrings`。

```kotlin
// WK:features/api/ui/WeConversationListViewApi.kt:91-103
val methodMvvmGetView by dexMethod { matcher {
    declaredClass { usingEqStrings("MicroMsg.ConversationAdapter.MvvmConversationAdapter",
        "Get Item duplicated: positionMaps: %s username [%s, %d] Map: %s datas: %d") }
    name = "getView"; paramTypes("int", "android.view.View", "android.view.ViewGroup")
    returnType = "android.view.View" } }
// WX:features/api/ui/WeChatMessageViewApi.kt:77-84
private val methodChatItemOnBindView by dexMethod(allowMultiple = true, allowFailure = true) {
    matcher { usingStrings("MicroMsg.MvvmChattingItem", "[onBindView] finish position:") } }
```

纯结构特征示例：`WX:features/items/chat/FloatingChatHeader.kt:152-170`。

## 5. 版本兼容

- **MDWechat**：离线解析 APK 生成混淆名表，按 versionName 加载（`MD:auto_search/Main.kt:30-78`），和 Kmeext 的预跑思路相同。
- **Wex**：手写名字映射，找不到就退回 8.0.76 那一份（`WE:xposed/HookEntry.kt:69-98`）。
- **WeKit**：规定用结构探针 + `allowFailure`，不写 versionCode 分支（`WeKit/AGENTS.md:133-150`）。
- **新版变化**：MVVM 化（`MvvmChattingItem`、`MvvmConversationAdapter`）；8.0.78 的会话列表可能改成 RecyclerView（`WK:features/api/ui/WeConversationListViewApi.kt:159-167,221-305`）；出现 Kotlin internal 名字改写 `$app_release`（同文件 `:305`）。部分锚点在 8.0.80 失效（`wcx/adaptation/anchor-audit-8.0.80.md:62`）。没有找到针对微信 Compose 页面的 Hook。

## 6. 稳定性与配置

- **WeKit 异常隔离**：libxposed 包装层统一 catch，每个 Hook 动作再包一层 `runCatching`（`WK:features/core/BaseFeature.kt:110-158`）。安全模式只是手动放置的标志文件，不会自动判断崩溃（`WK:features/items/system/SafeMode.kt:22-25`）。
- **启动卡顿**：wcx 在主线程注册 Hook 时，冷启动卡了 13 秒以上，后来改为后台装载（`WX:loader/startup/WeLauncher.kt:100-109`）。
- **配置传递**：
  - WeKit 用 MMKV，设置界面借 Instrumentation 代理直接跑在微信进程里（`WK:loader/utils/ActivityProxy.kt:44-78`）。
  - MDWechat 用 sdcard 上的 XSharedPreferences（`MD:WeChatHelper.kt:101-105`）。
  - Wex 用 `/sdcard/Android/media/com.tencent.mm/WEX` 下的文本文件（`WE:WexStore.kt:9-18`）。
  - **没有项目用 libxposed 的远程首选项或远程文件。**

## 7. 微信界面 Hook 点汇总

表中省略 `com.tencent.mm.` 前缀。界面类名不混淆，逻辑方法用 DexKit 字符串定位。资源 id 名多数被混淆，例如 Wex 的 `m7g/h5n/obc`、Hchat 的 `bkg/bkl`（`HC:hooks/items/messagebubble/MessageBubbleFeature.kt:74-78`），WeKit 也特意避开 `R.id.bkk`（`WK:features/api/ui/WeChatInputBarApi.kt:66,72`）。仍然可用的只有 `icon_tv` 这类 id，以及 `getResourceName` 取到的 drawable 名。

| 区域 | 类/特征 | 方法/字段 | 定位 | 来源 |
|---|---|---|---|---|
| 启动 | `app.Application` | `attachBaseContext`→`callApplicationOnCreate` | 明文 | `WK:loader/startup/UnifiedEntryPoint.kt:41-56` |
| 主界面 | `ui.LauncherUI` | `onResume` | 明文；或 Hook Activity 后比较类名 | `WXB:Themes.kt:2709`，`WE:xposed/HookEntry.kt:126-131` |
| 四个 Tab | `ui.MainTabUI`、`$TabsAdapter` | `doOnCreate`；`mViewPager`；`onPageSelected` | `"MicroMsg.LauncherUI.MainTabUI","doOnCreate"` | `WX:features/api/ui/WeMainActivityBeautifyApi.kt:11-16` |
| 底部 Tab | `ui.LauncherUIBottomTabView` | `setTo(int)`、未读数 | `"updateMainTabUnread %d"` | `WKB:ReplaceNavigationBar.kt:1350-1355` |
| 顶栏 | `ui.HomeUI`、`HomeUI$FitSystemWindowLayoutView` | `setActionBarColor`、构造 | DexKit | `WXB:Themes.kt:2700-2770` |
| 会话列表 | `ui.conversation.MainUI`、`ConversationListView`、`WeUIBounceViewV2` | `onCreate`、Paint、背景 setter、`getView` | 明文 + §4 finder | `WXB:Themes.kt:2326-2383` |
| 通讯录 | `MvvmAddressUIFragment`、`MicroMsg.AddressAdapter` | 绑定方法 | 字符串 | `HC:hooks/items/hometextcolor/HomeTextColorFeature.kt:1636-1670` |
| 我 | `ui.MoreTabUI`、`AccountInfoPreference` | `onTabCreate`、`onViewCreated` | DexKit | `WKB:HideMeTabPageItems.kt:45-58` |
| 聊天页 | `ui.chatting.ChattingUI`（26 个以上子类）、`ChattingUIFragment` | `dealContentView`；内嵌在 LauncherUI 时另行处理 | 明文 + 父类链 | `WXB:Themes.kt:1660-1783`，`WXB:ThemeStore.kt:361-384` |
| 聊天背景 | `ChattingBackgroundComponent`、`ChattingImageBGView` | `initBackground`、构造 | `"MicroMsg.ChattingUI.ChattingBackgroundComponent","initBackground:"` | `WXB:Themes.kt:1359-1363,1786-1802` |
| 消息项 | MvvmChattingItem、ChattingDataAdapterV3 | `onBindView`、`onViewRecycled`、`onBindViewHolder` | §4 finder，`"rvnotify-test-onViewRecycled viewType="`，`"_onBindViewHolder["` | `WK:features/api/ui/WeChatMessageViewApi.kt:74-87` |
| 气泡 | 文本/引用：首个 `MMNeat7extView`；语音：`AnimImageView`；`isSend` 区分自己/对方 | 背景、文字色 | 遍历视图树；引用 = type 57 | `WXB:CustomMessageBubbles.kt:193-255`，`WXB:Themes.kt:2083-2249` |
| 输入栏 | `pluginsdk.ui.chat.ChatFooter`、`MMEditText` | 构造、`onAttachedToWindow`、`refreshBottomHeight` | 明文 + `"[refreshBottomHeight] keyborPx:%d"` | `WX:features/items/chat/FloatingChatFooter.kt:69-110` |
| 表情面板 | SmileyTabAdapter | `getItemCount` | `"MicroMsg.emoji.SmileyPanel.SmileyTabAdapter"` | `WXB:Themes.kt:1454-1466` |
| 加号面板 | AppGrid | `getView`；图标名 `panel_icon_*` | `usingStrings("page:")` | `WXB:Themes.kt:1371-1376,2011-2037` |
| 弹窗 | `MMPopupWindow`、`MMAlertDialog`、`PopupWindow` | `onCreate`、`showAsDropDown` | `"MicroMsg.MMPopupWindow"`、`"dialog dismiss error!"` | `WXB:ApplyDialogBackgroundBlur.kt:41-107` |
| 朋友圈 | `ImproveSnsTimelineUI`、`SnsTimeLineUI` | 无美化 Hook | 明文 | `WX:dynamic/AutoAdaptationManager.kt:516-537` |
| 设置页 | `BaseSettingPrefUI`、`VASBaseFragment`、`Preference.getView`、`MMSwitchBtn` | 同左 | 明文 / `"BaseSettingConvert","setOptionView"` | `WXB:Themes.kt:2800-2877,1261-1299` |
| 头像 | AvatarDrawable 静态方法 `(ImageView,String,float,boolean)` | 改 radius 参数 | `"MicroMsg.AvatarDrawable"` + 签名 | `WK:features/items/contacts/RoundAvatars.kt:38-86` |
| 图标 | `WeImageView`、`WeImageButton` | 构造、`setImageResource` | `getResourceName` | `WXB:Themes.kt:1304-1353` |

图片气泡没有任何项目实现。

## 8. 可移植代码清单（GPL-3.0，与 Kmeext 兼容）

| 来源 | 内容 | 用在 Kmeext |
|---|---|---|
| `WK:dexkit/`（`DexDelegates`、`DexCacheManager`、`resolution/*`）+ `GenerateMethodHashesTask.kt` | finder DSL、占位、哈希失效、批量查找 | engine 的 DexKit |
| `WK:loader/startup/UnifiedEntryPoint.kt`、`StartupAgent.kt`、`ModuleLoader.kt` | 启动时机、真实 ClassLoader | app 入口 |
| `WK:utils/TargetProcesses.kt` | 进程分类 | adapters/wechat |
| `WK:features/api/ui/WeChatMessageViewApi.kt`、`WeConversationListViewApi.kt` | 消息项、会话项的 bind/recycle 监听 | 气泡、列表项 |
| `WKB:CustomMessageBubbles.kt:284-335` | 保留 padding、按下态、mutate 防串色 | 气泡 |
| `WKB:ApplyDialogBackgroundBlur.kt:76-108` | `FLAG_BLUR_BEHIND` | dialog 降级 |
| `WXB:ThemeStore.kt:344-413` | 页面排除、父类链判断 | 页面识别 |
| `WE:core/ViewFinder.kt` | 按 contentDescription 做 BFS | rules |

只借思路的部分：
- Hchat 的 NinePatch：优先用编译过的 chunk，否则解析边框（含 padding）；视图回收时恢复（`HC:hooks/items/messagebubble/MessageBubbleStore.kt:137-262`）。
- Themes 的透明化清单。
- MDWechat 的离线适配表。

不要用：
- MDWechat 的 `NinePatchBitmapFactory`：padding 全写成 0（`MD:util/NinePatchBitmapFactory.java:57-61`）。
- wcx ThemeStore 的 9-patch：推断 X/Y 写反了（`WXB:ThemeStore.kt:639-666`）。

## 9. 对 Kmeext 的建议

1. **入口**：在 `onPackageReady`（`isFirstPackage`）里先装框架层 Hook。宿主层照 WeKit 的时机：`attachBaseContext` → `callApplicationOnCreate` → 用 `baseContext.classLoader` 初始化 DexKit。只用 API 101 和 102 共有的接口。Vector 没有实测。
2. **进程**：只在主进程生效。`surfaces.miniapp` 需要支持 `:appbrand*` 进程，建议放到第二期。
3. **缓存键**：宿主 `versionName+versionCode` + tinkerId/patchId（读取方式参考 `HC:hooks/api/runtime/WeChatVersionApi.java:120-200`）+ APK mtime + finder 哈希 + Kmeext 版本。**管理器预跑时看不到 Tinker 补丁**，所以宿主发现 tinkerId 不一致时，丢弃预跑结果，在后台本地重新查找。
4. **finder 规范**：结构特征优先，精确匹配用 `usingEqStrings`。“未命中”和“多重命中”分开处理。每个槽位单独 `allowFailure`，不写 versionCode 分支。`tools/finder-verify` 对普通版和 Play 版都要跑（参考 WeKit 的 `./x dex-test`）。
5. **透明化**（Kmeext 用底衬方案）：实现第 3 节的不透明容器清单；engine 提供通用背景锁和颜色锁，纳入 SafeHook；识别不了的页面退回顶层覆盖（透明度 ≤ 0.6）；聊天页、图片查看页、扫码页不挂全局背景。
6. **页面映射**：
   - ViewPager 第 0–3 页对应 `main`、`contacts`、`discover`、`profile`。
   - `ChattingUI` 的所有子类和 LauncherUI 内嵌的 `ChattingUIFragment` 对应 `chat`。
   - `SnsTimeLineUI` 对应 `moments`，`SettingsUI` 和 `BaseSettingPrefUI` 对应 `settings`。
   - 聊天背景只替换 `ColorDrawable`，以兼容 `perConversation`。
7. **THEME_FORMAT**：微信的 id 名多数被混淆，`match.id` 基本无效。建议在第 7 节注明，增加 `srcName` 匹配项（drawable 名）；微信的规则优先用 `contentDescription`。
8. **气泡**：Hook `MvvmChattingItem.onBindView`，在 `onViewRecycled` 时恢复原样。文本和引用找 `MMNeat7extView`，语音找 `AnimImageView`；图片气泡需要单独研究。NinePatch 要支持 padding。文字色按气泡亮度选黑或白，只在对比度低于 4.5 时才改。
9. **配色**：用 `primary` 替换品牌绿 `#07C160`；全局 `Paint.setColor` 只在必要控件上启用。
10. **稳定性**：自动安全模式是 Kmeext 的加分项（WeKit 没有）。宿主层 Hook 批量放到后台注册，框架层 Hook 在主线程同步注册。
11. **配置**：没有项目用过 libxposed 远程首选项或远程文件，要尽早在 LSPosed 和 Vector 上分别验证。

## 10. 未确认

`app.Application` 是否为 TinkerApplication 子类；Vector 兼容细节；微信有无 Compose 页面；图片气泡与朋友圈的 Hook 点；`h/Hchat` 的许可证；wcx 说的“孤儿串”是否其实是多重命中（需用 8.0.79/8.0.80 APK 实测）。
