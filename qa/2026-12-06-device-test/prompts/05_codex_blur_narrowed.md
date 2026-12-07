你是 Codex，继续和 Claude 协作验证 Velum（当前目录是源码，只读，不改文件、不联网、不碰 adb）。中文，简短，每条带 文件:行号。

上一轮你分析过“QQ 聊天页（AIO）整个消息列表被重度模糊”。新的真机对照结果（QQ 9.3.90，主题“樱花”/底包 velum.base.glass，画质“自动”，帧率 60）：

1. 管理器 设置→功能开关→“玻璃效果” 关闭（features 里禁用 glass）→ 不重启 QQ，聊天页立即变清晰；重新打开 → 再次模糊。所以模糊确实由受“玻璃效果”总开关控制的路径造成。
2. 工作室 QQ→聊天→材质→“使用玻璃的部位”：只有“顶栏”是开的，“底栏/输入栏/对方气泡/卡片”本来就是关的。把“顶栏”也关掉并推送（bundle 新版本）→ 聊天页标题栏从玻璃变成纯色（说明推送已生效），但消息列表**仍然**重度模糊。
3. 所以：不是顶栏玻璃，也不是输入栏玻璃（本来就关）。模糊区域正好是标题栏下沿到输入栏上沿之间（AIOMsgListGroup 内 EdgeTransparentView/AIORecycleView 0,330-1280,2348 左右）。

请找出：当 glass 功能开启、且所有“玻璃部位”都关闭时，仍会在 QQ AIO 生效、并能把消息列表画成模糊的代码路径。重点看：
- 不受“玻璃部位”开关约束、只受 Feature.GLASS（或类似）约束的 QQ 逻辑：QqColors.kt 对 QQBlurView/QQBlurViewWrapper/QQNativeBlurViewWrapper 的 setEnableBlur / 模糊源 / 尺寸的改动（你上轮提到 QqColors.kt:132-180）、TransparencyController、QqChrome、QqBubbles、QqHooks 等；
- QQ 原生 QQBlurView 的采样源被 Velum 改成整页/列表，或 Velum 让本来只覆盖标题栏的原生 blur wrapper 覆盖到列表区域；
- BackgroundLayerView 的 SharedBlur/acquireBlurredNode（glass 开启时预模糊背景）是否被画到列表之上；
- 自己发出的气泡（“对方气泡”关了，但“自己气泡”可能另有配置）、AIO 卡片、EdgeTransparentView 的边缘渐隐被改成模糊。
给出最可能的 1–2 个根因（带 文件:行号 和推理），一个能在管理器 UI 或只读 adb 下区分它们的对照步骤，以及修复建议。最后一条消息只输出答案 Markdown。
