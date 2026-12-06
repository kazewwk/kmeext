# 2026-12-06 真机验证（Vector v2.2 / Android 17 / QQ 9.3.90 / 微信 8.0.80）

| 文件 | 内容 |
|---|---|
| [`REPORT.md`](REPORT.md) | 报告：环境、各步骤结果、问题清单、未完成项 |
| [`HANDOFF.md`](HANDOFF.md) | 换电脑继续：手机当前状态、环境坑、坐标、Codex 用法、下一步 |
| [`prompts/`](prompts/) | 原始任务（`00`）和给 Codex 的 4 轮提示词 |
| [`codex/`](codex/) | Codex 的 4 轮回答：源码分析、根因、渲染缺陷、模糊与安全模式 |
| [`scripts/`](scripts/) | PowerShell 辅助函数（`h.ps1`）、拼图脚本（`montage.ps1`），以及 push 到 `/data/local/tmp` 用 root 执行的探测脚本 |
| [`logs/`](logs/) | 宿主适配结果、推送指针、QQ 冻结杀进程时间线、Vector 日志里与 Velum 相关的行 |

完整 logcat（约 40MB，夹杂隐私）和截图没有提交，留在测试电脑本地。
