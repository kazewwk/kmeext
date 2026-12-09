# Velum 真机验证报告（2026-12-06 首测，2026-12-07 续测）

Claude 操作真机，Codex（gpt-6.2-sol，xhigh）只读源码做根因分析。Codex 的原始回答在 [`codex/`](codex/)，给它的提示词在 [`prompts/`](prompts/)。12-07 的续测结论写在最前面，12-06 的原始记录放在后面。

## 2026-12-07 续测（最新）

### 环境变化

- 00:32 手机重启过。重启后 Velum 用 Vector CLI 重新启用，宿主仍是 QQ 9.3.90 和微信 8.0.80。
- 按用户要求，把 “Gemini娘优化”（`dev.gemini.scenes`）作用域里的微信去掉了。`com.mockrun.app` 仍作用于微信，没有动，由用户决定。
- HMA 复核通过：QQ 和微信看不到 Velum 和 Vector。旁证是 QQ 和微信对 `io.github.kazewwk.velum.status` 的查询全部失败，共 537 次。
- 测试主题：“初音未来1.0（花翼）”，Kmeer 子主题，作者 bilibili@暝决。按作者要求，主题文件不提交、不二传。

### 结论速览

| 项 | 结果 |
|---|---|
| 冻结杀进程 A/B | ✅ **与 Velum 无关**。Velum 当次启动未加载（Vector 模块日志 0 行）时，QQ 主进程、QQ `:MSF` 和微信 `:appbrand1` 仍被 `Sync transaction while frozen` 杀了 7 次，见 [`logs/ab_frozen_kills_velum_disabled.txt`](logs/ab_frozen_kills_velum_disabled.txt)。这是 ROM 冻结策略的问题。但问题 2 仍然成立：这类退出会被 Velum 计入安全模式失败次数 |
| 问题 1：QQ 聊天页模糊 | ✅ **根因已定位**，见下文 “问题 1 根因” |
| Kmeer 主题导入 | ❌ 发行 ZIP 导入失败。⚠️ 单个 `.cmo.png` 能导入，但 138 项里只映射了 62 项，而且没有兼容底包。**离“完全兼容”还差很远**，见 “Kmeer 兼容性” |
| QQ 页面效果（Kmeer 主题） | ⚠️ 首页有主题效果，但用户评价“很突兀”。聊天页整片模糊，输入栏全是占位图标。联系人和动态页基本是原生页面加淡蓝底 |
| 微信（Kmeer 主题） | ❌ 转换出的包没有微信视图。微信每 10 秒加载失败一次，重启后完全没有主题 |
| 实时同步 | ❌ 用 Kmeer 主题测试，连推 3 次改动（generation 13→20），停在已打开 QQ 聊天页上，画面像素完全不变。冷启动后改动才生效。12-06 用 “樱花” 时，QQ 背景能热更新 |
| 停用后恢复 | ✅ Vector 禁用后强停宿主，QQ 和微信与原生外观一致。重新启用后作用域和 8 个 RemotePreferences 都还在，主题恢复 |
| 日志 | ✅ QQ、微信和 Velum 进程 0 次崩溃、0 ANR、0 tombstone。SystemUI 崩溃 1 次，是 ROM 时钟控件的问题，Velum 不作用于 SystemUI，与它无关。摘录见 [`logs/2026-12-07_logcat_filtered.txt`](logs/2026-12-07_logcat_filtered.txt) |

### 问题 1 根因：QQ 输入栏样式挂在了覆盖整个消息列表的容器上

**对照结果（主题 “樱花”，QQ 单聊）：**
- 关闭 “玻璃效果” 总开关，不重启 QQ，聊天页立即变清晰；再打开，又变模糊。
- 关闭 “顶栏” 玻璃后，标题栏从玻璃变成纯色，说明推送生效了，但消息区仍然模糊。
- 画质 “低” 时清晰，中高档位模糊。

**根因：**
- 工作室里 “输入栏” 玻璃开关显示为关，但底包写的是 `inputBar.background = @material/glass`（`themes/velum.base.glass/theme.json:456`）。预览把它展开成 `type: liquid`，而工作室只认 `type: material`，所以显示错了（`Panels.kt:283-294`）。
- 按 Codex 的方法，先打开输入栏开关再关掉，实际写入了纯色 `@color/surface`。推送后，消息区被整块纯色盖住。
- 这证明 `QqChrome` 找输入框和快捷栏的共同祖先时，选中了覆盖整个消息列表的容器（`QqChrome.kt:144-156`）。挂玻璃时，这个容器被画成模糊；挂纯色时，它整块盖住消息。

**用 Kmeer 主题复现：**
- 12-07 换成初音主题后，聊天页同样整片模糊。
- 把工作室 “QQ → 聊天 → 材质” 改成 “无” 并冷启动后，消息清晰，Kmeer 气泡正常（截图 [173](screenshots/173_sync_A_chat_liquid.jpg) 对 [178](screenshots/178_cold_chat_b17.jpg)）。

**临时绕过：** 工作室 “QQ → 聊天 → 材质” 选 “无”，或把画质调成 “低”。

**修复建议（Codex，[`codex/05_blur_narrowed.md`](codex/05_blur_narrowed.md)）：**
- QQ 输入栏绑定只限实际输入区，拒绝覆盖消息列表的候选容器。
- 工作室按解析后的材质类型显示开关。
- 原生模糊抑制按具体 View 判断（`QqColors.kt:132-185`）。

### Kmeer 兼容性（用户要求：**Kmeer 完全兼容**）

**结论：当前达不到完全兼容。** conversion-report 显示 138 项里映射 62 项，未映射 66 项，忽略 10 项。另有提示：“未安装 Kmeer 兼容底包 kmeer.compat.hana，已改为继承 velum.base.glass。” 差距如下，K1–K3 是阻塞项。

**K1 没有兼容底包 `kmeer.compat.hana`**

现象：转换后的主题只能继承 Velum 自己的 “棱镜玻璃” 底包。Kmeer 主题没有覆盖的部位，就露出 Velum 的样式和示例素材。输入栏上的 ⊘、◪ 占位图标、5×7 点阵字体都来自这里，所以和主题风格割裂。

源码不带底包是有意的，原因如下：
- 底包由 Kmeer 适配包里的默认资源库 `assets/lolita` 生成。授权表对应 Kmeer 适配 3.14.4 / QQ 9.3.70（`core/kmeer/README.md:40-54`）。
- `NOTICE.md:19,23` 写明：Velum 不包含 Kmeer 程序或素材，只在用户设备上转换用户自己提供的文件，不分发任何第三方主题或素材。
- 所以必须由用户在管理器 “主题 → 导入 → 导入 Kmeer 适配包” 里，选自己的适配包 ZIP，在本机生成底包。

这次没有适配包文件，所以没测。

**完全兼容需要：**
1. 用户提供适配包，在本机生成 `kmeer.compat.hana`，再重新导入主题。
2. 适配包版本对应 QQ 9.3.70，本机 QQ 是 9.3.90。需要确认授权表和资源 ID 在 9.3.90 上仍然对得上。
3. 管理器在导入子主题时，如果缺底包，应该明确引导用户去导入适配包，而不是静默回落到玻璃底包。

**K2 发行 ZIP 导入失败**

现象：
- 主题发行 ZIP 有 118 MB、42 个条目，全部带 EFS 标志，含两个 CMO 变体、23 张素材图、14 个 “聊天*.png” 图标和一个嵌套 ZIP。
- 导入时报错 `导入失败：java.nio.charset.MalformedInputException: Input length = 1`。

Codex 分析（[`codex/06_kmeer_import.md`](codex/06_kmeer_import.md)）：
- `KmeerThemeArchive.openZip()` 固定用 `ZipFile(file, GB18030)`（`KmeerThemeArchive.kt:98-101`）。
- libcore 在构造 `ZipEntry` 时解码条目名或注释，失败会抛 `IllegalArgumentException(MalformedInputException)`。
- `recognizes()` 只捕获 `KmeerFormatException` 和 `ZipException`（`KmeerThemeArchive.kt:68-77`），异常直接冒到 UI。

修复建议：
- 带 EFS 的条目用 UTF-8，GB18030 只留给没有 EFS 的旧包。
- 识别和转换共用一次目录解析。
- 在 ZIP 边界捕获编码异常，报告失败阶段。

对照：同一入口单独导入解出的 `[有漂浮].cmo.png` 能成功，说明问题在 ZIP 路径。

**K3 散素材链接不上，66 项未映射**
- 65 项原因是 “No matching embedded or uniquely named loose media”，主要是聊天输入栏和面板图标：`chat_input_ico_menubq/gd/hb/xc/xj/yy`、`chat_input_ico_sendun`、`chat_newmsg_ico`、`chat_panel_ico_*` 等。
- 这些素材在发行 ZIP 的 “素材/聊天*.png” 里。单文件导入时没有 ZIP 上下文，所以链接不上；ZIP 导入又因为 K2 失败了。修好 K2 之后，大部分应该能映射，需要复测。
- 1 项是 `nick_text_color`，原因 “Invalid or unsupported value”。聊天页标题昵称是浅色字配浅底，看不清，可能与此有关。
- 忽略的 10 项：4 个铃声（Velum 格式不支持音频）、4 个 Kmeer 专属页面（lab/side）、2 个被更高优先级的槽位覆盖。

**K4 只支持 QQ，微信直接失败**
- 转换只写 QQ 视图。微信加载时抛 `ThemeFormatException: 缺少应用的样式视图（条目：resolved.json:views.wechat.light）`，每 10 秒重试一次。
- 微信重启后完全没有主题。这个重试本身也是宿主进程里每 10 秒一条的可观察特征。
- 建议：转换时让微信视图继承底包；或者运行时把 “该宿主无视图” 当作 “不装饰”，只记一次日志。

**K5 视觉割裂（用户原话：“qq下拉很突兀，主页的大背头也很突兀”）**
- **首页大顶图**：人物插画高约 880px。下半部被一大块蓝色晕染色块盖住，和下面的列表区没有过渡（截图 [152](screenshots/152_miku_qq_main3.jpg)、[172](screenshots/172_qq_before_chat.jpg)）。
- **QQ 下拉小程序面板**：顶图被硬切成一条水平断层。上半是原生小程序面板，下半是蓝色色块和半截插画，衔接生硬（截图 [167](screenshots/167_reenabled_qq_main.jpg)）。
- 头像框是粗糙的紫色锯齿环，疑似与 12-06 的 Q1 相同，来自底包占位素材。时间戳是白底方块，和卡片风格不搭。
- 联系人和动态页基本是原生页面加淡蓝底，抽屉顶部有插画，几个页面风格不统一。
- 聊天页：输入栏 5 个图标和发送按钮都是占位形状；输入框提示 “MIKU” 是点阵字体。

**K6 工作室预览不显示 Kmeer 素材**：预览始终是通用的深蓝样机，看不到初音主题本身，不是所见即所得。

### 其它新发现

- **N1 实时同步没有作用到已打开的 QQ 聊天页**，见 “结论速览”。没有测 “不重启、退出后重进聊天页” 是否生效。
- **N2 微信在推送新版本后仍重试旧包。**
  - 推送新版本后，`pointers.json` 已指向 `b-17`，微信却还在每 10 秒请求 `b-15.vbundle`。
  - 管理器只保留最近两个包，`b-15` 被清理后，微信报 `FileNotFoundException: Cannot open remote file: b-15.vbundle`。
  - 说明加载失败后，宿主没有接到新的指针。可能与 12-06 的 W7（微信热更新丢样式）同源。
- **N3 作用域和配置被级联清空。**
  - 12-07 00:32 重启时 Velum 处于禁用状态。重启后作用域和 RemotePreferences 都没了，疑似 modules 行被删，scope 和 configs 随外键级联删除。
  - 管理器仍显示 “已推送 #6”，宿主静默无主题，重新推送后才恢复。
  - 白天用 CLI 禁用再启用（不重启），作用域和配置都保留。
  - 建议：管理器检测到 RemotePreferences 为空或版本落后时，提示或自动重推。
- **N4 导入失败的 Snackbar 对比度低、停留短**，长异常信息看不全。
- **N5** 管理器 “设置 → 日志” 仍为空，原因同问题 3。
- **N6** 无关项：停用 Velum 时，微信弹过一次 “无法连接到服务器(1,-15)”，当时信号弱，判定是网络问题。测试中误点过一次 “清除适配缓存”，无害，宿主会重新适配。

### 12-07 结束时的手机状态

- 按用户要求恢复原状：Velum 在 Vector 里已禁用，QQ 和微信强停后确认是原生外观，宿主的 `files/.velum/` 已删除。
- 管理器里选中的主题仍是 “初音未来1.0[有漂浮]”，工作室已 “清除全部修改”，最后推送 generation 21。
- 实时同步关，详细日志关，画质 “自动”，玻璃和透明化开。
- 系统深色模式保持 yes。HMA 未动。

---

# 2026-12-06 首测记录（原文保留）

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

- [x] 问题 1 的根因对照（12-07 完成，见上文）。
- [ ] QQ 深色模式：需要改 QQ 自身的“深色模式”设置，属于改用户的应用设置，需征得用户同意。
- [x] 冻结杀进程的 A/B（12-07 完成：与 Velum 无关）。
- [x] 在管理器 UI 里看“设置→日志”（12-07：为空，见问题 3）。
- [ ] legacy 构建（上游 LSPosed 1.9.2）没有测。
- [ ] Kmeer：用用户自己的适配包生成 `kmeer.compat.hana` 后重新导入（K1）；修复 ZIP 导入后复测映射率（K2/K3）。
- [ ] 实时同步：退出后重进聊天页、不重启 QQ 时是否生效（N1）。

## 截图

共 174 张（00–184），在 [`screenshots/`](screenshots/) 下：基线、管理器、QQ/微信浅色和深色各页、工作室、实时同步、恢复后。仓库是公开的，聊天、联系人、群名和号码都打了马赛克，规则见 [`../SCREENSHOTS.md`](../SCREENSHOTS.md)。
