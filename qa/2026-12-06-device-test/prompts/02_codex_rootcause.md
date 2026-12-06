你是 Codex，继续和 Claude 协作验证 Velum（当前目录是源码，只读，不改文件、不联网、不碰 adb）。你上一轮的源码分析写在 ../codex_source_analysis.md，很好。现在真机出现了一个需要你从代码里定位原因的现象，请做根因分析。

真机：Android 17/SDK 37，Vector v2.2 (API 102)，modern-debug 构建。HMA（Hide My Applist）对 QQ/微信启用了 "xposed" 预设，把 io.github.kazewwk.velum 对 QQ/微信隐藏；微信本身也没有 QUERY_ALL_PACKAGES。用户明确要求保持隐藏（防风控），所以 provider 不可达是既定环境，不会改。

观察事实（按时间）：
1. Vector CLI 启用模块、作用域 com.tencent.mobileqq/0 + com.tencent.mm/0。宿主进程里 Vector 日志 "Loaded module io.github.kazewwk.velum successfully"（QQ 主进程及多个子进程都加载）。
2. 宿主 logcat 每隔几秒报：E ActivityThread: Failed to find provider info for io.github.kazewwk.velum.status （来自 QQ 主进程和微信主进程）。
3. 宿主私有目录已生成 files/.velum/adaptation.json：QQ 84/84 全部 resolved，failures={}；微信 37 resolved，failures={"list.conversation.recycler":"missing","transparent.dynamicDraw":"missing"}。时间 22:58（首次启动，此时尚未推送）。
4. 管理器首页 QQ/微信卡片一直显示“尚未运行”，没有进度环。
5. 23:02 在工作室 ⋮ → 立即推送到宿主，首页变为“已推送 #1”。Vector 目录 /data/adb/lspd/modules/0/io.github.kazewwk.velum/files/b-1.vbundle（244612 字节）已存在。RemotePreferences 的内容我无法直接确认（sqlite3 读 modules_config.db 无输出）。
6. 23:03 强停 QQ 后冷启动。QQ 外观与未装模块时的基线截图完全一致（樱花主题：粉色气泡/花瓣粒子/渐变背景均没有）。dumpsys activity top 里 QQ 的 View 树没有任何 io.github.kazewwk.velum.* 视图（没有 WindowDecorator/BackgroundLayerView），但主线程 MessageQueue 里能看到 io.github.kazewwk.velum.engine.HostEngine$heartbeat$1 在排队（QQ 与微信都有）。
7. 整个过程中，Vector 的 modules/verbose 日志和 logcat 里没有任何 tag/消息含 "Velum" 的模块自身日志（没有 hook failed / configuration unavailable / could not open theme bundle 之类），也没有崩溃，没有 velum_safe_mode 文件。files/.velum/boot 不存在（说明启动标记正常删除）。

请回答（中文，简短，带 文件:行号）：
A. 从 HostEngine 启动到 WindowDecorator 挂载/主题生效的完整条件链。逐个条件判断：在以上事实下，哪一个条件最可能没满足？例如：settings() 读到的 bundle 指针为空、RemotePreferences 在宿主侧为空/读取时机过早、ThemeRuntime 快照为空时静默跳过、某个开关默认关闭、依赖 provider 的调用失败后被吞掉、需要 heartbeat 成功才继续、主题需要“已运行”状态才推送 等。把“静默失败、不打日志”的分支都列出来。
B. 为什么模块一行自身日志都没有：log() 的级别过滤/日志级别设置默认值是什么，何时才会调用 framework.log。
C. 给 Claude 2–4 个可以在真机上执行、能区分上述假设的最小验证步骤（只读或只操作 Velum 管理器 UI，不修改 HMA、不修改 QQ/微信本体、不注入任何东西到宿主）。例如：管理器里把日志级别调到最详细再冷启动、首页“重载主题”、开实时同步、看宿主 files/.velum 下是否有新文件等，并说明每一步的预期结果对应哪个结论。
D. 如果根因是 Velum 代码缺陷（比如交付链依赖 provider，或 HMA 隐藏下必然失效），指出具体位置和修复建议（不要改代码，只描述）。

最后一条消息只输出答案 Markdown。
