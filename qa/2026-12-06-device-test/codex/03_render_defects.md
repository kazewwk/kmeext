> `../codex_rootcause.md` 位于授权目录外，读取审批未能发起。以下判断基于当前源码和你提供的真机观察。

## W1

**首查布局时序。** 五种子视图都按 `MATCH_PARENT` 挂载，父层已有尺寸而子层全为零，最符合子层挂载后尚未完成测量和布局，或被强制刷新反复重建。先跨两帧记录父子 `measuredWidth/Height`、边界和重建次数。建议在稳定的内容根挂载，合并同帧刷新，复用图层并确保挂载后有一次布局。缺失的 `transparent.dynamicDraw` 有按类过滤的绘制回退，可在尺寸正常后再查。`WindowDecorator.kt:108–120, 312–319, 452–458, 577`；`WechatHooks.kt:189–196`

## W2

**顶栏额外高度与主题参数吻合。** `headerHeight` 被加到宿主顶栏原有 `paddingTop`。主页 115dp 在 504dpi 约加 362px，聊天页 52dp 约加 164px。玻璃覆盖整个命中的 `ActionBarContainer`。“我”页没有独立的 `layout.profile`，先核对页面键是否仍为 `main`，再核对容器边界是否包含头像区。建议只给实际工具栏着色，把高度、列表偏移和状态栏 inset 分别计算。`themes/velum.base.glass/theme.json:925–940`；`LayoutTuner.kt:12–30`；`WechatViews.kt:80–84`；`WechatAdapter.kt:64–74`

## W3

**素材形状和槽位映射都能解释现象。** 已核对底包 PNG，`titleBar.add` 本身就是圆斜杠，`input.emoji` 是方框斜线，`input.more` 是椭圆斜线。真机后两者恰好反过来，优先查槽位是否绑反。聊天右上“…”会被归到 `secondary.right`，该素材本身就是右箭头。建议补齐语义正确的素材，用页面与控件身份绑定槽位，匹配不明确时保留原图。解码失败已有原图回退。`gen.py:111–137`；`themes/velum.base.glass/theme.json:790–794, 828–829, 853–854`；`WechatViews.kt:113–141`；`IconStyler.kt:45–51`

## W4

**首查原生绘制和替换 drawable 是否同时执行。** 通用样式先替换 `ImageView.drawable`，`TabIconView.onDraw` 只有命中对应实例且替换已应用时，才走纯 `ImageView.onDraw`。先比对主页三个未选中实例与切页后实际走的分支，查 `wechat.tabIcon` 是否回退或报错，再查背景或同容器里有无第二个图标。建议在同一绘制入口管理替换与原生回退，按实际 tab 容器绑定实例。`WindowDecorator.kt:175–190`；`WechatHooks.kt:253–277, 416–425`；`WechatViews.kt:86–100`

## W5

**优先查 bind 之后的提前返回。** 顺序是确认当前行确实触发 hook 且页面键为 `chat`，确认 holder 和消息包装能解到 `field_isSend`，再确认能找到可见的 `MMNeat7extView` 及带 background 的气泡容器。若这些都通过，检查 NinePatch 是否生成，以及下一帧是否被微信覆盖。建议按 8.0.80 的实际行结构补定位，并为各个返回点加诊断。`WechatHooks.kt:280–301`；`WechatBubbles.kt:41–57, 71–81`；`BubbleDrawableFactory.kt:36–62`

## W6

**符合当前实现。** 微信沿用 Activity 的 `uiMode`，窗口每次装饰都重新选深浅快照。内容变化、焦点变化和 Activity 恢复都能触发装饰，同 PID 也允许 Activity 重建。此项无需修复。`HostAdapter.kt:22–23`；`WindowDecorator.kt:100–120`；`Engine.kt:173–184, 429–444`

## W7

- **热更新先查样式恢复后有没有重绑。** 新快照触发重建，先恢复旧的行、图标和布局。`list.conversation.recycler` 缺失时，可见行依赖扫描两个已知列表类来重套样式。先对比热更和冷启实际加载的 bundle 版本，再看重建时命中的列表、底栏实例和 `adaptation/components` 异常。建议新快照安装后，等宿主布局稳定再补一次可见行和底栏绑定。`SchemeRepository.kt:94–99, 152–161`；`WindowDecorator.kt:100–126, 526–534`；`WechatHooks.kt:316–324, 416–425, 445–454`
- **冷启只露一截有独立的布局原因。** `floating` 只内缩原生底栏 drawable 的绘制范围，底部 margin 为 12dp。建议把玻璃与可点击项一起放进导航栏 inset 之上的实际布局，并核对 `FrostedContentView` 的原生底部背景是否仍在画。`Stylers.kt:66–72`；`GlassDrawable.kt:277–288`；`themes/velum.base.glass/theme.json:390–399`；`WechatHooks.kt:197–215`

## Q1

1. **如果杀进程循环先于无主题，首查安全模式。** 启动标记要 15 秒才清除。连续三次遗留标记可进入 `DISABLED`，跳过 bundle 加载和适配安装，但 heartbeat 仍运行。标记是 QQ 进程自己的，能解释同一推送下微信正常。先看 QQ 当次心跳的 `safeMode` 和 `loadedBundleVersion`。若为 `DISABLED/0`，在前台复核重置后的冷启动。若为 `NORMAL/0`，再查 QQ 进程自己的远程 prefs、`openRemoteFile` 和 bundle 校验日志。`SafeMode.kt:17–34`；`Engine.kt:268–292, 334–335`；`StatusReporter.kt:13–17`；`LibxposedBackend.kt:50–52`；`ThemeRuntime.kt:99–110`
2. **如果已加载 #1，首查 `SplashActivity` 是否卡在 `login/excluded`。** 初次装饰可落入 `login` 兜底，但 QQ 已在 resume、全局布局和 bootstrap 回调中重识别，页面变更会触发装饰。最可疑的是 `getFragment()` 返回残留登录片段，代码直接接受且登录优先于 HOME。记录 `observe → update → tracked.key/excluded`。若 `update` 没跑，查 Stage B、`ADAPTATION` 熔断和 `isFinishing`。若已到 `main`，查内容根和 `mount` 异常。建议只让实际可见的登录片段排除主页，并在主页容器就绪后补一次识别。`QqAdapter.kt:124–145, 195–216, 227–279`；`QqPages.kt:36–49, 65–69`；`QqChrome.kt:25–34`；`Engine.kt:277, 401–407`；`WindowDecorator.kt:100–142`

简洁、长辈和动态主题只关闭透明背景路径，超级主题偏向 Velum，这些分支仍会挂载 `OverlayLayer`。QQ 浅色配系统深色时，优先按 QQ 主题 ID 取浅色快照，读不到 ID 才回退到系统。`QqAdapter.kt:52–69`；`QqColors.kt:43–49`；`WindowDecorator.kt:130–142`

## Q2

**目前更像 QQ 自身 IPC 撞上 ROM 冻结策略，MSF 需要发送方证据。** heartbeat 是进程内 10 秒定时器，状态上报是 QQ 工作线程向 Velum Provider 发出的同步调用，远程文件读取也由宿主发起。Velum 侧 prefs 监听器只投递主线程任务。Vector 的远端通知若用同步 Binder 回调 QQ，仍可能触发同类 kill，当前源码无法确定其事务 flags。`Engine.kt:140–148, 298–305`；`StatusReporter.kt:42–53`；`LibxposedBackend.kt:50–57`

先用同样的后台步骤对比关闭 QQ 注入的新进程，再用现有冻结日志对齐广播来源和 Binder 发送方。若指向 `:MSF`，查 QQ 的 IPC 与 ROM 策略。若指向 Vector 且紧跟配置提交，查 prefs 通知，建议改成异步投递或在宿主回前台后合并处理。约 12 秒的间隔只能提供时间关联。