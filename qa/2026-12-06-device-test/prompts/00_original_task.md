# 原始任务（据会话整理）

在已 root 的真机上用 QQ 和微信验证开源 Xposed 美化模块 Velum（github.com/kazewwk/velum）。Claude 负责操作手机并指挥 Codex（Codex 只读源码做分析，模型 `gpt-6.2-sol`，`model_reasoning_effort="xhigh"`）。

1. 取 APK：从最近一次成功的 GitHub Actions 取 artifact。Vector 用 `velum-modern-debug`，上游 LSPosed 1.9.2 用 `velum-legacy-debug`。也可以自己构建：`./gradlew :app:assembleModernDebug`。
2. 安装：`adb install -r`。在框架里启用 Velum，作用域勾 QQ（com.tencent.mobileqq）和微信（com.tencent.mm），然后强停这两个应用。
3. 打开 Velum 管理器确认首页：框架“已激活”，QQ/微信显示已安装和“已定位 N/N”进度。截图。
4. 在“主题”里选一个主题 →“使用”，再“推送到宿主”。逐页检查 QQ/微信：全局背景、气泡、顶栏/底栏、毛玻璃/液态玻璃、头像、粒子，确认没有崩溃。切到深色模式再看一遍。
5. 在“工作室”打开“实时同步”，改背景色或气泡色，看 QQ 是否热更新。
6. 在框架里关闭 Velum → 强停 QQ/微信 → 重新打开，确认完全恢复：没有残留，没有崩溃。
7. 导出管理器的“设置→日志”，再抓 `adb logcat` 里 QQ/微信进程中 tag 含 Velum 的行和所有 FATAL。

交付：关键页截图、日志文件和一份简短报告（哪些正常、哪些有问题或崩溃，以及机型、Android、框架、QQ、微信版本）。遇到崩溃贴堆栈。**不要尝试绕过任何风控，也不要改 QQ 本体。**

会话中用户追加的要求：
- 手机有 root，允许直接用（但锁屏由用户自己解，Claude 不代输密码，也不用 root 绕过锁屏）。
- **最好不要让微信/QQ 读到模块在作用，以防风控和掉登录**：HMA（Hide My Applist）保持不动。
- 中途要求暂停：把进度、所有问题、上下文和提示词提交到 GitHub，先把手机恢复（可能换电脑继续）。
