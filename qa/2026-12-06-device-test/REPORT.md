# Velum 真机验证报告（2026-12-06，暂停时的进度）

Claude 操作真机，Codex（gpt-6.2-sol，xhigh）只读源码做根因分析。Codex 的原始回答在 [`codex/`](codex/)，给它的提示词在 [`prompts/`](prompts/)。

## 环境

| 项 | 值 |
|---|---|
| 机型 | 25053RT47C（onyx），1280×2772 @504dpi |
| 系统 | Android 17 / SDK 37，crDroid CP2A.260605.016 |
| Root / 注入 | KernelSU 3.0.0，NyaZygisk v2.6，**Vector v2.2（3080，libxposed API 102）** |
| 隐藏 | HMA-OSS，对 QQ/微信启用 xposed 预设（Velum 在隐藏列表里，按用户要求保持不动） |
| Velum | 0.1.0 `velum-modern-debug`（CI run 47615421310，比 0518c53 早一个提交，差别只是 debug 加了 x86_64 ABI） |
| QQ | 9.3.90（17090） |
| 微信 | 8.0.80（3220） |
| 主题 | “樱花”（底包“棱镜玻璃” `velum.base.glass`），最后一次推送是 bundle #6 |

## 各步骤结果

| 步骤 | 结果 |
|---|---|
| 1. 取 APK | ✅ 来自 CI artifact `velum-modern-debug` |
| 2. 安装、启用、作用域 | ✅ 用 Vector CLI 启用并设置作用域 `com.tencent.mobileqq/0`、`com.tencent.mm/0`。宿主主进程和子进程都显示 `Loaded module` |
| 3. 管理器首页 | ⚠️ 框架“已激活”✅。QQ/微信卡片一直是“尚未运行”，**从不显示“已定位 N/N”**（见问题 3）。宿主私有目录里的适配结果：QQ **84/84**，微信 **37/39**（缺 `list.conversation.recycler`、`transparent.dynamicDraw`） |
| 4. 使用主题并推送，逐页检查 | ⚠️ 两个宿主都能生效，但缺陷很多（见下）。**没有崩溃。** 微信深色也看过。QQ 跟随自身的浅色主题，系统切深色时 QQ 和 Velum 都保持浅色（两者一致），QQ 深色**未测** |
| 5. 实时同步热更新 | ✅ QQ：背景模糊 0→28，QQ 不重启（pid 不变）背景立即变化，其它样式保留。❌ 微信：热更后丢样式（W7） |
| 6. 关闭 Velum 后恢复 | ✅ 关闭模块并强停后，QQ/微信外观与基线一致，View 树里没有 Velum 视图，没有崩溃。⚠️ **残留**：宿主私有目录的 `files/.velum/adaptation.json` 仍在（已手动删除） |
| 7. 日志 | ✅ logcat 里 QQ/微信进程 **0 条 FATAL/AndroidRuntime 崩溃**，Vector 模块日志里**没有一行 Velum 自身日志**（没有 hook 失败或异常）。管理器“设置→日志”没有内容：`files/manager/` 下没有 host-log，因为宿主回报不过来（问题 3）。`Failed to find provider info for io.github.kazewwk.velum.status` 共 534 次 |

## 问题清单

### 严重

**1. QQ 聊天页（AIO）整个消息列表被重度高斯模糊，完全无法阅读。**
- 标题栏和输入栏清晰，只有两栏之间的消息区是糊的。8 秒后仍是糊的，所以不是转场残留。换了两个不同的聊天都一样。未装模块时同一页面清晰。
- QQ 的主列表、联系人页和动态页没有这个问题。
- Codex 的首要怀疑：`QqChrome` 找输入栏编辑框和图标行的共同祖先时，只排除了 `chatRoot`/`content`，可能选中覆盖消息列表的中间容器。`GlassDrawable(includeHost=true)` 会重放并模糊宿主内容，安装时先挂在 `view.overlay` 上。见 `QqChrome.kt:144-152`、`Stylers.kt:78`、`Backdrop.java:122`、`GlassDrawable.kt:305`、`VisualStyles.kt:197`。
- 次要怀疑：`QqColors.kt:132-180` 中 QQ 原生 `QQBlurView` 与透明化之间的交互。
- 暂停前做了“关闭玻璃效果”的对照，但点到了别处，**没有结论**。下一步：在工作室“使用玻璃的部位”里先关输入栏、再关标题栏，或把画质调成“低”，每次重进聊天页。详见 [`codex/04_blur_safemode.md`](codex/04_blur_safemode.md)。

**2. 系统冻结杀进程会误触发安全模式，导致 QQ 静默不加载主题。**
- 23:02 推送后，QQ 主进程被 ROM 冻结，QQ 自己的 `:MSF` 进程随即向它发同步 binder：`pid … com.tencent.mobileqq:MSF sent binder code 4 with flags 2` → `binder error: kill … Sync transaction while frozen`。
- 之后 QQ 被广播拉起，每次存活 11–14 秒就被同样方式杀掉，连续 4 次。时间线见 [`logs/qq_frozen_kill_timeline.txt`](logs/qq_frozen_kill_timeline.txt)。
- 每次都在 15 秒的 `stable()` 之前死掉，`files/.velum/boot` 不会被清除，计数依次是 0→1→2（REDUCED）→3（DISABLED）。
- 23:03 手动冷启动正好落在 DISABLED，QQ 完全没主题，而且**没有任何日志或提示**。那个进程活过 15 秒后标记被清除，之后冷启动才恢复正常。Codex 核对源码后确认了这条推断：`SafeMode.kt:17-35,46`、`Engine.kt:244,278`、`VelumEntry.kt:17`。
- 修复建议：
  - 第一次真正装饰前台窗口时才写标记，从首帧之后开始计时。
  - 下次启动时用 `ActivityManager.getHistoricalProcessExitReasons` 查本包上次的退出原因，冻结、低内存、用户强停都不计入。
  - 进入 REDUCED/DISABLED 时写框架日志，并在宿主第一次进入前台时提示一次。
- 冻结杀进程本身：发送方是 QQ 的 `:MSF`，更像 QQ IPC 撞上 ROM 冻结策略，不是 Velum 直接造成的。整段日志里只有 QQ 出现，微信没有。**关闭模块后的 A/B 对照还没做。**

**3. 宿主向管理器的状态回报依赖 ContentProvider，在 HMA 隐藏下必然失败。**
- `content://io.github.kazewwk.velum.status` 被 HMA 隐藏，微信也没有 `QUERY_ALL_PACKAGES`。为了防风控隐藏模块是常见配置，用户也明确要求保持。
- 后果：
  - 首页永远显示“尚未运行”，从不显示“已定位 N/N”。
  - 管理器收不到宿主日志。
  - 安全模式无从提示，“解除安全模式”按钮依赖已经收到的状态。
  - 每个宿主主进程大约每 10 秒报一次 `E ActivityThread: Failed to find provider info for io.github.kazewwk.velum.status`。这本身是**可被宿主或风控观察到的特征**：宿主进程反复查询一个不存在的 authority。
- 上报失败被 `StatusReporter.kt:42-53` 吞掉，`HomeScreen.kt:298` 把缺少心跳显示成“尚未运行”。
- 建议：
  - 首次失败后指数退避或停止查询。
  - 文案改成“未收到宿主回报”。
  - 状态改走不依赖包可见性的通道。
  - “解除安全模式”入口常驻，不依赖已收到的状态。

**4. 关闭模块后，宿主私有目录里仍有 `files/.velum/`**，里面有 `adaptation.json` 和 boot 标记。宿主扫描自己的 files 目录就能发现这个目录，这也是特征。建议改名或放到不易察觉的位置，并提供“清理宿主残留”的说明或入口。

### 微信 8.0.80

- **W1** OverlayLayer 是 1280×2526，但子视图 `BackgroundLayerView`、`ParallaxWallpaperView`、`ParticleLayerView`、`DecorationLayerView`、`TouchEffectLayer` 全是 0×0，所以没有渐变背景，也没有花瓣粒子。疑为挂载后没完成测量或布局，或被反复重建。见 `WindowDecorator.kt:108-120,312-319,452-458`。
- **W2** 状态栏下有约 160px 的黑带，接着是被撑高的玻璃顶栏：主页约 480px，聊天页约 300px。“我”页的头像和昵称被盖住。`headerHeight` 被加到原有 `paddingTop` 上：主页 115dp，在 504dpi 下约 362px。见 `themes/velum.base.glass/theme.json:925-940`、`LayoutTuner.kt:12-30`、`WechatViews.kt:80-84`。
- **W3** 图标替换后变成 ⊘、›、→、◪ 之类的占位形状。**根因主要在素材**：`tools/gen-sample-assets/gen.py` 的 `icon()` 只给 back、search、send、avatarframe 等少数键画了语义图形，其余键一律画“圆、菱形、方形或椭圆环加斜杠”。另外 `input.emoji` 和 `input.more` 的槽位疑似绑反。见 `gen.py:111-137`、`WechatViews.kt:113-141`。
- **W4** 主页底栏的通讯录、发现、我三个图标是原生图标和替换图标叠在一起画的，深浅色都能复现，切到其它标签页后又正常。见 `WechatHooks.kt:253-277,416-425`。
- **W5** 聊天气泡完全没有替换，仍是微信默认的灰色和绿色，尽管 `chat.bind`、`chat.recycle` 都已定位。见 `WechatHooks.kt:280-301`、`WechatBubbles.kt:41-81`。
- **W6** ✅ 系统深浅色切换时微信不重启就会跟随。
- **W7** 用实时同步改底栏样式后，微信不重启（pid 不变）但会**丢样式**：列表行内缩、粉色时间标签、底栏图标替换全部消失，悬浮底栏也没有出现。冷启动后这些样式回来了，但悬浮底栏被压在原生底栏下面或屏幕底边外，只露出一截。见 `WindowDecorator.kt:100-126,526-534`、`Stylers.kt:66-72`。

### QQ 9.3.90

- **Q1** 头像框又粗又有明显锯齿。`avatarframe` 是一张 32×32 的环形 PNG，被放大到约 150px，同样出自 `gen.py`。
- **Q2** 消息预览里的数字和拉丁字母显示成 5×7 点阵像素字体（`gen.py` 里的“geometric display faces”），可读性很差。
- **Q3** 首页标题栏下方有约 280px 的空白渐变区，然后才是搜索栏。早一次观察时搜索栏完全缺失。
- **Q4** 聊天输入栏和标题栏的图标同样是占位形状（同 W3）。
- **Q5** ✅ 联系人和动态页的粉色卡片化正常。✅ 实时同步热更新正常。
- **Q6** 冷启动没主题的问题，根因是问题 2（安全模式），不是页面判定。

### 管理器

- 首页“尚未运行”的文案有误导，见问题 3。
- 工作室里同一个“底栏样式”，QQ 的主题默认值是“悬浮”，微信是“贴底”。重置后 UI 显示正确，仅作记录。

## 未完成

- [ ] 问题 1 的根因对照（玻璃部位、画质）。
- [ ] QQ 深色模式：需要改 QQ 自身的“深色模式”设置，属于改用户的应用设置，需征得用户同意。
- [ ] 冻结杀进程的 A/B：关闭模块后同样操作，看 QQ 是否还被 `:MSF` 同步 binder 杀掉。
- [ ] 在管理器 UI 里走一遍“设置→日志→导出”（预期为空，见问题 3）。
- [ ] legacy 构建（上游 LSPosed 1.9.2）没有测。

## 截图

共拍了约 80 张：基线、管理器、QQ/微信浅色和深色各页、工作室、实时同步、恢复后。**截图里有真实的聊天内容、联系人、群名和号码，仓库是公开的，所以没有提交。**截图保存在测试电脑本地的 `velum-test/screenshots/` 下，需要时单独私下传。
