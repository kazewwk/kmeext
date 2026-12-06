你是 Codex，和 Claude 协作做 Velum（本目录是它的源码，Android Xposed 美化模块，针对 QQ com.tencent.mobileqq 和微信 com.tencent.mm）的真机验证。Claude 负责操作手机，你负责只读地读源码，给出测试依据。不要修改任何文件，不要联网，不要连接 adb。

真机环境：Android 17 (SDK 37) crDroid，KernelSU 3.0 + NyaZygisk + Vector v2.2 (API 102)，已装 app-modern-debug.apk（比 HEAD 早一个提交，差别只是 debug 构建加了 x86_64 ABI）。QQ 9.3.90，微信 8.0.80。系统当前是深色模式。

请读源码后输出一份中文 Markdown（尽量短、可直接照着测，所有结论带 文件:行号）：

1. 管理器首页：“框架已激活”是怎么判定的（modern/legacy 两套入口各自怎么报告激活）；QQ/微信卡片的“已定位 N/N”是什么——N 个目标分别是哪些 finder/hook 点，结果缓存在哪里，失败时首页会显示什么。
2. 主题“使用”→ 首页“推送到宿主”的完整链路：配置写到哪（文件路径/ContentProvider/广播/XSharedPreferences/RemotePreferences），宿主进程何时读取，是否需要重启宿主。
3. 工作室“实时同步”热重载链路：管理器怎么通知宿主、宿主怎么应用；有哪些属性支持热重载、哪些需要重启。
4. 每个宿主实际实现的美化项清单（全局背景、聊天气泡、顶栏/底栏、毛玻璃/液态玻璃、头像、粒子，及其他），每项对应的 hook 类/方法、版本门槛（SDK 或宿主版本）、已知限制或 TODO。特别指出哪些项在 Android 17/SDK 37 上可能有问题（例如 RenderEffect/毛玻璃 API）。
5. 日志：代码里用到的所有日志 tag 原文；管理器“设置→日志”导出的文件位置与格式；宿主进程里出错时会打什么（便于 logcat 过滤）。给出推荐的 logcat 过滤命令。
6. 停用模块后：宿主数据目录或外部存储里会不会残留 Velum 写入的文件/配置，是否有可能停用后仍影响宿主。
7. 你从代码里看到的、在这台真机上最可能出问题的 3–5 个风险点（崩溃、找不到目标、权限）。

最后一条消息只输出这份 Markdown。
