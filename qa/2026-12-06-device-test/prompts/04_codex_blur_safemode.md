你是 Codex，继续和 Claude 协作验证 Velum（当前目录是源码，只读，不改文件、不联网、不碰 adb）。中文，简短，每条带 文件:行号；不确定就给排查顺序。

背景：Android 17/SDK 37，1280x2772 @504dpi，Vector v2.2 modern。主题“樱花”（底包 棱镜玻璃 velum.base.glass），浅色模式。QQ 9.3.90 现在冷启动已正常挂载 OverlayLayer。

## 问题 A（严重）：QQ 聊天页（AIO）整个消息列表被高斯模糊到无法阅读
- 现象：进入任意单聊，标题栏和输入栏清晰，但标题栏下沿到输入栏上沿之间（消息列表区域）所有气泡和文字都是重度模糊，等 8 秒依然模糊（不是转场残留）。底色是淡粉渐变。
- 输入栏图标是底包占位图标（已知，gen.py 生成），不用管。
- 该页 View 树（dumpsys activity top，已去掉 hash；缩进代表父子）：
```
ChatFragmentRootView 0,0-1280,2772
  FrameLayout 0,0-1280,2772
    FrameLayout #8 0,0-1280,2772
      RootAIOVB$createVBView$1 0,0-1280,2772
        io.github.kazewwk.velum.engine.OverlayLayer 0,0-1280,2772
          BackgroundLayerView / BackgroundLayerView$Layer / ParallaxWallpaperView / ParticleLayerView / DecorationLayerView(+$Decoration) 全部 0,0-1280,2772
        FrameLayout app:id/r_h 0,0-1280,2772
          com.tencent.mobileqq.vas.nt.AIOBackgroundContainer 0,0-1280,2772
            com.tencent.qq.effect.QEffectView 0,0-1280,2772
            RFWNavigationBarBackgroundView 0,2696-1280,2772
        FitSystemWindowVB$onCreateView$1 0,0-1280,2772
          FrameLayout #2c 0,0-1280,2696
            FirstLevelVB$onCreateView$container$1 0,0-1280,2696
              com.tencent.mobileqq.aio.widget.AIOMsgListGroup 0,330-1280,2696
                com.tencent.mobileqq.aio.widget.EdgeTransparentView 0,0-1280,2018
                  AIORefreshLayout 0,0-1280,2018
                    androidx.recyclerview.widget.AIORecycleView 0,0-1280,2018
                      TemplateLayout(app:id/root) ... BubbleLayoutCompatPress(app:id/p60) > AIOMarkdownView > MarkdownTextView
              ...
              QQBlurViewWrapper app:id/nf5 0,2348-1280,2696 > QQNativeBlurViewWrapper   (输入栏)
              QQBlurViewWrapper app:id/nf9 0,0-1280,330 > QQNativeBlurViewWrapper       (标题栏)
  （另有两个 OverlayLayer 0,0-1280,2772 位于更上层，其中一个含 TouchEffectLayer）
```
- 主线程队列里有 GlassDrawable$$ExternalSyntheticLambda6、BackgroundLayerView$$ExternalSyntheticLambda1、QQBlurView$2。
- 未装模块时同一聊天页清晰（基线截图）。QQ 主列表、联系人、动态页都没有这种模糊。

请找出：哪条 Velum 代码路径最可能把“模糊后的宿主内容”画在消息列表之上，或者对列表/其祖先设置了 RenderEffect/前景/遮罩。候选（你自己判断，不限于此）：QQ AIO 页面的 chrome/panel 玻璃（QqChrome/QqBubbles/QqHooks 等）把 GlassDrawable(includeHost=true) 设成某个覆盖列表的容器背景或 foreground；EdgeTransparentView/AIOMsgListGroup 被当成玻璃面板；QQ 原生 QQBlurView 被 Velum 改了 blur 源/尺寸；EnterTransitions BLUR_REVEAL 没走到 show(1f)；BackgroundLayerView 的 blur 被设到错误 view；聊天页样式 key（如 chat.list / chat.panel / aio.*）在 theme.json 的取值。给出最可能的 1–2 个根因、区分方法（只能用 Velum 管理器 UI 或只读 adb，比如管理器里的功能开关/工作室里调某个参数/查 View 属性），以及修复建议。

## 问题 B：安全模式被系统冻结杀进程误触发（已有 logcat 证据）
时间线（23:02 推送主题后）：QQ 主进程被 ROM 冻结后，QQ 自己的 :MSF 进程向它发同步 binder（日志：`pid 20856 com.tencent.mobileqq:MSF sent binder code 4 with flags 2 and got error -2147483646` → `binder error: kill <qq> Sync transaction while frozen`）。随后 QQ 被广播拉起，每次存活 11–14 秒又被同样方式杀掉，连续 4 次，然后我手动冷启动（23:03），这次 QQ 完全没主题；该进程活到 23:12 之后，再冷启动就有主题了。微信无此现象。
我的推断：每次存活 <15 秒，boot 标记未被 stable() 删除 → SafeMode.start 计数 1→2(REDUCED)→3(DISABLED)，23:03 那次冷启动落在 DISABLED；之后进程存活 >15s 删除标记，恢复 NORMAL。请核对 SafeMode.kt 与 Engine 里 start/refresh/stable 的调用点和 resetSeq 来源，确认或推翻这个推断；并给出修复建议（例如：仅在有 Activity/窗口被装饰时才 arm 标记；下次启动用 ActivityManager.getHistoricalProcessExitReasons 查本包上次退出原因，REASON_FREEZER/REASON_OTHER/低内存/用户强停不计入；把 15 秒改成“首帧后/前台若干秒”；安全模式触发时如何让用户知道——注意 status provider 被 HMA 隐藏不可达）。

最后一条消息只输出答案 Markdown，分 A、B 两节。
