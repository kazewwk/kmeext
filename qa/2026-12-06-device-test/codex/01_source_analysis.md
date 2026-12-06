# Velum 真机验证清单

依据工作树 `0518c53`。已装 APK 与该提交的差异沿用题设。以下是源码预期，QQ、微信的实际命中与渲染结果以真机为准。

## 1. 首页与适配计数

- **框架状态**由管理器的 `XposedServiceHelper.onServiceBind` 判定。成功读取服务信息后显示 `<框架名> · API <版本>`，多服务取最高 API，约 1.5 秒仍未连上则显示「模块未激活」。API 102 要有 `PROP_CAP_REMOTE` 才能发布远程文件，所以状态变绿后还要实测推送。`Framework.kt:40` `Framework.kt:106` `Framework.kt:141` `HomeScreen.kt:145` `strings.xml:32`
- **Modern** 入口要求 Xposed API 102，`onPackageReady` 只在 QQ／微信主进程的首包启动引擎。**Legacy** 用 `handleLoadPackage` 的 `isFirstApplication` 和主进程检查。两者都通过 `content://io.github.kazewwk.velum.status` 上报宿主心跳。Legacy 入口没有首页激活探针，纯 legacy 环境若没有服务绑定，宿主已注入也可显示「模块未激活」。`module.prop:1` `scope.list:1` `VelumEntry.kt:13` `VelumLegacyEntry.kt:11` `Engine.kt:142` `StatusReporter.kt:42` `Framework.kt:109`
- **`N/总数`**统计唯一命中的 finder，方法、构造器、字段、类均计入。管理器「重新适配」扫描 base／split APK，宿主上报则按 ClassLoader 恢复成功数统计。零候选为 `missing`，多候选为 `ambiguous`，反射恢复失败为 `descriptor could not be restored`。部分命中或 `0/总数` 显示警告环、「X 项未定位」及「需要留意」明细。尚无报告时没有进度环。宿主整次扫描抛错时只打日志，首页可保留旧结果。`HostRepository.kt:74` `HostRepository.kt:151` `FinderSpec.kt:43` `StatusReporter.kt:25` `HomeScreen.kt:233` `HomeScreen.kt:334` `Engine.kt:360`
- **缓存**。管理器预跑写 `files/manager/delivery/adapt-<包名>-<versionCode>-<generation>.json`，指针 `adapt.<包名>`，modern 同步到远程文件。宿主优先验证远程缓存，再看自己的 `files/.velum/adaptation.json`，必要时重扫并写入该本地文件。校验含包名、版本、APK 大小／时间、补丁指纹、finder 集与 Velum 版本。首页报告单独落 `files/manager/hosts.json`，可以先于本次宿主启动显示。`DefaultVelumManager.kt:62` `Delivery.kt:62` `Engine.kt:334` `engine/AdaptationCache.kt:20` `engine/AdaptationCache.kt:49` `StatusStore.kt:22`

### Finder 清单

QQ 共 **84**，以下键统一加 `qq.`。仅 `main.listBg` 和 `list.color` 标为必需，缺失时记录日志并继续尝试安装其余 Hook。原厂 **9.3.90 / 17090** 离线记录为 **84/84**。`QqFinders.kt:43` `QqFinders.kt:66` `QqFinders.kt:107` `Engine.kt:383` `adapters/qq/README.md:10`

| 组 | Finder 键 |
|---|---|
| 首页／会话 28 | `main.{listBg,handleSuperThemeBg,initDynamicTheme,onPostThemeChanged,clearStatusBarBg,setStatusInfoGuideBg,titleBar,refreshTip,refreshTipLegacy}` `list.{itemBgPart,itemBgInject,itemLayout,holderLayout,holderBind,pinned,recycle,color,littleEar,twoLevelCreate,twoLevel,text,extendText,summary}` `badge.{red,gray}` `tab.{legacy,changed,modern}`。`QqFinders.kt:65` |
| 聊天 28 | `bubble.{skinInfo,background,backgroundSetter,colors,textColor,ptt,pttText,bind,item,pttView}` `aio.{templatePeer,templateSelf,templateTips,root,mention,navTip,navText,navIcons,navDraw,navPaint,navTransitionPaint,navShadowPaint,navFillPaint,navTransitionFillPaint,sessionResume,sessionIntent,notifyBlur,notification}`。`QqFinders.kt:129` |
| 联系人 10 | `contacts.{troopHeader,troopGroup,friendHeader,friendGroup,troopChild,friendChild,controller,superBg,skinBg,themeChanged}`。`QqFinders.kt:204` |
| 侧栏／启动／皮肤 18 | `drawer.{scale,position}` `popup.plus` `splash.{widget,backgroundImage,image}` `skin.{elderly,v2Color,v2StateList,v2Drawable,getColor,loadColorStateList,loadDrawable,notify,tint,tokenMap,blur,blurEnabled}`。`QqFinders.kt:224` |

微信共 **39**，全部允许缺失。仓库离线样本 **8.0.78 / 3180** 为 **37/39**，缺 `list.conversation.recycler` 和 `transparent.dynamicDraw`。后者有 `ViewGroup.dispatchDraw` 回退，**8.0.80 的计数现场记录**。`WechatFinders.kt:24` `WechatFinders.kt:167` `tools/finder-verify/wechat/README.md:3` `tools/finder-verify/wechat/README.md:7` `WechatHooks.kt:189`

| 组 | Finder 键 |
|---|---|
| 首页／栏 7 | `launcher.resume` `tabs.{selected,current,iconDraw,unread}` `title.{refresh,primary}`。`WechatFinders.kt:24` |
| 聊天 11 | `chat.fragment.{content,resume,pause}` `chat.background` `chat.background.image` `chat.{bind,recycle,message,message.wrapper,direction,renderedText}`。`WechatFinders.kt:41` |
| 输入／会话 7 | `input.{attached,resize,panel}` `list.{conversation,conversation.recycler,backgroundPaint.draw,backgroundPaint}`。`WechatFinders.kt:88` |
| 联系人／设置／弹窗 7 | `contacts.{legacy,mvvm,header}` `settings.{preference,bind}` `dialog.show` `popup.class`。`WechatFinders.kt:114` |
| 透明／毛玻璃 7 | `transparent.{bounceColor,dynamicDraw,gradientDraw,taskDraw,profile}` `frosted.{draw,bottomHeight}`。`WechatFinders.kt:151` |

## 2. 「使用」到推送与生效

1. 主题详情点「使用」，更新底包／子主题，清空旧覆盖项与单会话覆盖，写管理器私有 `files/manager/scheme.json`。手动入口是**工作室 → ⋮ → 立即推送到宿主**。首页只显示「正在打包／已推送 #N／推送失败」。实时同步打开时，「使用」也会触发自动发布。`ThemeDetailScreen.kt:190` `SchemeRepository.kt:55` `SchemeRepository.kt:94` `SchemeRepository.kt:123` `SchemeRepository.kt:250` `StudioScreen.kt:279` `HomeScreen.kt:203`
2. `publishNow` 解析组合主题，打成 `files/manager/delivery/b-<N>.vbundle`，指针写同目录 `pointers.json`。**Modern** 先写框架远程文件，再提交 `RemotePreferences("velum")` 的 `bundle`、`bundleVersion`、`bundleSha256`，宿主通过 `openRemoteFile` 读取。**Legacy** 从 Provider `call("settings")` 读配置，从 `/bundle`、`/adapt` 打开只读 FD，Provider 按调用 UID 校验 QQ／微信。两条配置链都没有广播或 `XSharedPreferences`。`SchemeRepository.kt:152` `Delivery.kt:18` `Delivery.kt:36` `Delivery.kt:80` `Framework.kt:62` `LibxposedBackend.kt:19` `LibxposedBackend.kt:49` `XposedBridgeBackend.kt:109` `StatusProvider.kt:25` `StatusProvider.kt:71` `StatusProvider.kt:103`
3. 首次启用模块或改作用域后，强停宿主再打开，让入口重新注入。已注入的宿主换主题通常**无需重启**。首次 `Application.attach` 阶段同步读主题，`callApplicationOnCreate` 返回后做宿主适配。主题包校验 SHA-256 和版本号，同时建立明暗两个视图。`strings.xml:36` `Engine.kt:151` `Engine.kt:244` `Engine.kt:268` `ThemeRuntime.kt:46` `ThemeRuntime.kt:99`

## 3. 工作室「实时同步」

- 编辑停手约 **300 ms** 写方案，方案变化再防抖 **400 ms** 后发布。Modern 的远程首选项监听触发重读，宿主还有 **10 秒**轮询。Legacy 虽注册 `ContentObserver`，发布路径只写本地指针，实测按轮询等待。首页「重载主题」递增对应宿主的 `reloadSeq`，触发窗口强刷及重新尝试适配。`StudioState.kt:103` `SchemeRepository.kt:94` `LibxposedBackend.kt:54` `XposedBridgeBackend.kt:127` `Delivery.kt:124` `Delivery.kt:133` `Engine.kt:140` `Engine.kt:298` `HostRepository.kt:127`
- **可热更**。新 bundle 后台校验后在主线程换快照，重建已挂载窗口的背景、栏、图标、规则、布局、粒子、装饰、触摸效果及字体配置。微信重画已绑定的可见气泡与列表行。QQ 调 `SkinEngine.notifyUIChanged`，并在列表未布局时尝试 `notifyDataSetChanged`。画质、帧率、省电、功能开关和日志级别也会重读。`ThemeRuntime.kt:65` `Engine.kt:270` `Engine.kt:308` `WindowDecorator.kt:100` `WindowDecorator.kt:125` `WechatHooks.kt:416` `QqAdapter.kt:182` `QqColors.kt:188`
- **需要重走宿主流程的项**。启动画面在下一次启动时验证，QQ 已绑定的聊天行或宿主自行缓存的颜色／字体，先重进页面或滚动触发重绑，仍旧时再强停。代码没有按主题字段标记「必须重启」，但 Hook 连续异常触发的进程内熔断，需重建进程才能清空。`QqChrome.kt:98` `QqChrome.kt:112` `QqBubbles.kt:75` `QqColors.kt:109` `FontController.kt:71` `SafeHook.kt:18` `SafeHook.kt:81`

## 4. 两宿主美化实测

模块 `minSdk 27`、`targetSdk 37`。下表宿主专属功能按 finder 和 View 结构命中，没有 QQ 9.3.90 或微信 8.0.80 的硬编码最低版本门槛。`app/build.gradle.kts:15` `QqAdapter.kt:34` `WechatAdapter.kt:24`

| 测项 | QQ | 微信 |
|---|---|---|
| **全局／页面背景** | `QqRuntime.update` 识别主页、聊天、联系人、动态、侧栏等，`QqViewSignals.bindings` 选容器。简洁、长辈、动态主题模式会关闭背景路径，扫码、预览等页面排除。深色优先读 QQ 主题 ID。`QqAdapter.kt:52` `QqAdapter.kt:227` `QqViews.kt:134` `QqPages.kt:65` `QqColors.kt:43` | `WechatHooks.installNavigation` 接 `LauncherUI.onResume`、标签切换、聊天 Fragment 和背景初始化。聊天只取 `chat` 或单会话背景，微信原生自定义聊天图优先。深色取系统 `uiMode`。扫码、通话、小程序等排除。`WechatHooks.kt:74` `WechatAdapter.kt:92` `HostAdapter.kt:22` `WechatRules.kt:45` |
| **聊天气泡** | `QqBubbles.install/bind` 接 `AIOBubbleSkinInfo`、`AIOBubbleMsgItemVB.handleUIState`、`AIOPttContentComponent`。测收发、按压、回复、语音与转文字、灰条和未读提示。`QqBubbles.kt:28` `QqBubbles.kt:75` `QqBubbles.kt:108` `QqBubbles.kt:172` | `WechatHooks.installBubbles` 同时需要 `chat.bind` 和 `chat.recycle`。`WechatBubbles.bind` 要能读 `field_isSend` 且行内有可见 `NeatTextView`。测收发文本与回复、文字对比度、滚动复用。纯图片／语音行没有专门气泡路径。`WechatHooks.kt:280` `WechatBubbles.kt:41` `WechatBubbles.kt:71` |
| **顶栏／底栏／输入栏** | `QqChrome.install/apply` 接 `updateTitleBar`、新旧 `setCurrentTab`、聊天标题和输入区域，含更多面板。`QqChrome.kt:25` `QqChrome.kt:107` `QqFinders.kt:78` `QqFinders.kt:125` | `WechatAdapter.stylePage` 对 ActionBar／Toolbar、`LauncherUIBottomTabView`、`ChatFooter` 应用样式。`TabIconView.onDraw` 替换绘制，底栏图标须恰好匹配四个。`WechatAdapter.kt:64` `WechatViews.kt:80` `WechatHooks.kt:253` |
| **毛玻璃／液态玻璃** | `QqColors.Hooks` 抑制命中位置的 `QQBlurViewWrapper.setEnableBlur` 和聊天提示条原生模糊。`QqColors.kt:132` `QqColors.kt:175` | `FrostedContentView.dispatchDraw` 配合高度字段，在材质底栏绘制时临时置零原生底部模糊高度。两个 finder 缺一就保留原生绘制。`WechatHooks.kt:197` |
| **头像** | `QqRows.apply`、`QqBubbles.bind` 和 `QqChrome.apply` 接入会话列表、聊天及主页头像。支持轮廓、边框和头像框。Squircle 在 SDK 33+ 用 `Outline.setPath`，低版本回退圆角矩形。`QqRows.kt:118` `QqRows.kt:154` `QqBubbles.kt:189` `QqChrome.kt:139` `AvatarStyler.kt:40` | `WechatAdapter.stylePage` 和 `WechatHooks.styleVisible/styleRow` 未接头像样式槽。`WechatAdapter.kt:64` `WechatHooks.kt:387` `WechatHooks.kt:416` |
| **其他宿主组件** | 会话行／置顶／角标／时间／摘要、联系人、侧栏、设置与二级页、加号菜单／消息菜单／对话框、启动 Logo／登录按钮、皮肤色与图标。`QqRows.kt:34` `QqChrome.kt:60` `QqChrome.kt:98` `QqChrome.kt:160` `QqChrome.kt:215` `QqColors.kt:87` | 会话／联系人／设置行、会话角标、联系人页头、弹窗／菜单、输入面板图标及微信绿重映射。`WechatHooks.kt:218` `WechatHooks.kt:304` `WechatHooks.kt:353` `WechatHooks.kt:387` `WechatHooks.kt:455` |

两宿主共用 `Activity.onContentChanged`／`onWindowFocusChanged`、`PhoneWindow.setContentView/addContentView` 和 Activity 生命周期挂载 `WindowDecorator`。测静态／动图／视频／幻灯片／分层背景、前后层粒子、装饰、视差、点击／长按粒子、按压缩放／涟漪、过渡、字体和系统状态／导航栏。动图 SDK 28+ 用 `ImageDecoder`，模糊入场要求 SDK 31+ 硬件加速。滚动联动有 QQ `ScrollSource`，微信当前未提供。省电、低内存、温控和后台会限制特效。`Engine.kt:173` `Engine.kt:198` `Engine.kt:428` `WindowDecorator.kt:145` `WindowDecorator.kt:201` `WindowDecorator.kt:287` `BackgroundLayerView.kt:468` `AnimatedLayer.kt:24` `EnterTransitions.kt:33` `QqViews.kt:153` `WechatAdapter.kt:45` `RenderGovernor.kt:60`

## 5. 日志

- 源码 tag 原文为 **`Velum`、`VelumRender`、`VelumDexKit`、`VelumDelivery`、`VelumSettings`**。Modern 用框架 `WARN/Velum`，渲染往框架转发时消息加 `VelumRender:`，管理器日志保留渲染 tag。Legacy 写 `XposedBridge.log("Velum: …")`，异常另打堆栈，外层 tag 由框架决定。`LibxposedBackend.kt:49` `XposedBridgeBackend.kt:102` `RenderLog.kt:15` `Engine.kt:230` `HostRepository.kt:120` `Delivery.kt:115` `SettingsRepository.kt:39`
- 「设置 → 日志 → 导出」用系统文件选择器，建议名 `velum-log.txt`，保存到所选 URI。每行 `ISO-8601时间 LEVEL 包名/tag 消息`，按旧到新导出全部宿主。管理器原始环形日志在 `files/manager/host-log.jsonl`，上限 2,000,000 字节。逐次 Hook 异常堆栈看框架日志或 logcat，管理器导出记录上报的消息文本。`SettingsScreen.kt:218` `SettingsScreen.kt:239` `DefaultVelumManager.kt:53` `Logs.kt:18` `Logs.kt:90` `StatusReporter.kt:19` `SafeHook.kt:81`
- 优先搜 `Velum hook <key> failed (<count>)`、`Velum disabled feature`、`Velum finder <key> failed`、`Velum required finders unavailable`、`Velum adaptation scan failed`、`Velum configuration unavailable in this process`、`Velum could not open theme bundle`，以及 `Liquid glass shader unavailable`、`Glass drawing failed`。`SafeHook.kt:81` `Engine.kt:111` `Engine.kt:286` `Engine.kt:360` `Engine.kt:383` `ThemeRuntime.kt:72` `GlassDrawable.kt:363` `GlassDrawable.kt:403`

```sh
adb logcat -b main -b system -b crash -v threadtime Velum:V VelumRender:V VelumDexKit:V VelumDelivery:V VelumSettings:V AndroidRuntime:E '*:S'
```

若框架重包 tag，用 `adb logcat -b main -b system -b crash -v threadtime` 按消息正文搜 `Velum`，并同时查 Vector 模块日志。`LibxposedBackend.kt:49` `XposedBridgeBackend.kt:102`

## 6. 停用后的残留

- 宿主可留下 `files/.velum/adaptation.json`。启动标记 `files/.velum/boot` 正常约 15 秒后删除，过早退出可残留。字体临时文件在宿主 `cache/velum-font-*.font`，正常在 `finally` 删除，进程被杀时可能留下。外部 `Android/data/<宿主包>/velum_safe_mode` 是手动停用标志，代码只检查它。`Engine.kt:245` `Engine.kt:279` `Engine.kt:349` `SafeMode.kt:9` `SafeMode.kt:46` `FontRegistry.kt:38`
- 停用后**强停 QQ 和微信再打开**验证恢复。原进程里的 Hook、Drawable 和窗口层可继续生效到进程退出。主题包由管理器／框架保存，宿主通过 FD 读取。宿主残留缓存与标记由 Velum 注入后消费，可能影响以后重新启用。`VelumEntry.kt:17` `Engine.kt:268` `Engine.kt:427` `ThemeRuntime.kt:99` `WindowDecorator.kt:511` `SafeMode.kt:17`

## 7. 这台机优先排查的 5 个风险

1. **Vector 连接成功但交付失败。** 先核对两个作用域和「已推送 #N」。API 102 还需要远程能力位。若主题生效而首页仍显示「尚未运行」，重点查状态 Provider 的 UID 校验与 IPC，上报异常会被吞掉。`Framework.kt:141` `Delivery.kt:34` `StatusProvider.kt:25` `StatusReporter.kt:42`
2. **微信 8.0.80 锚点变化或热补丁。** 优先看 `chat.bind`、`chat.recycle`、`chat.direction`、标签切换和毛玻璃字段。QQ 的 QFix／RFix 和微信的 Tinker 都可能让预跑缓存失效，改走宿主扫描。`WechatFinders.kt:60` `WechatHooks.kt:280` `QqFingerprint.kt:8` `WechatFingerprint.kt:14` `Engine.kt:348`
3. **SDK 37 走 GPU 玻璃路径。** 硬件 Canvas 上 SDK 31+ 用 `RenderNode/RenderEffect`，SDK 33+ 高档液态用 `RuntimeShader`。反射 `ViewGroup.drawChild` 失败可退到仅壁纸，`SurfaceView`／`WebView` 可退到纯色材质，shader 失败退毛玻璃，绘制异常退 tint。分别测静止和滚动，观察是否只剩色罩。`RenderGovernor.kt:18` `GlassDrawable.kt:305` `GlassDrawable.kt:403` `GlassDrawable.kt:494` `GlassDrawable.kt:570` `Backdrop.java:77` `Backdrop.java:175`
4. **深色和原生背景优先级。** 系统深色时，QQ 仍可能因自身主题 ID 选浅色资源，也可能因原生模式禁用背景。微信主页有背景而聊天没有时，先查 `chat` 槽和微信自定义聊天图。`QqAdapter.kt:52` `QqColors.kt:24` `QqColors.kt:45` `TransparencyController.kt:18` `WechatAdapter.kt:92`
5. **启动期误触发安全模式。** 冷启动在主线程读包和校验，快速反复强停也会留下未完成标记。连续两次未完成会降级，三次停用。每轮至少等 15 秒再强停，出现安全模式先记录日志与状态。`ThemeRuntime.kt:46` `ThemeRuntime.kt:99` `Engine.kt:282` `SafeMode.kt:17` `SafeHook.kt:13`