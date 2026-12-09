# 真机验证：2026-12-06 首测，2026-12-07 续测（Vector v2.2 / Android 17 / QQ 9.3.90 / 微信 8.0.80）

| 文件 | 内容 |
|---|---|
| [`../2026-12-07-retest/`](../2026-12-07-retest/) | **最新**：CI 47812282582（cfd3eb8）按 issue #1 清单复测 |
| [`REPORT.md`](REPORT.md) | 报告。12-07 续测在前：问题 1 根因、冻结杀进程 A/B、Kmeer 兼容性差距、实时同步、停用恢复。12-06 原始记录在后 |
| [`screenshots/`](screenshots/) | 174 张截图（已打码，规则见 [`../SCREENSHOTS.md`](../SCREENSHOTS.md)） |
| [`HANDOFF.md`](HANDOFF.md) | 换电脑继续用：手机当前状态、环境坑、坐标、Codex 用法、下一步 |
| [`prompts/`](prompts/) | 原始任务（`00`），以及给 Codex 的 6 轮提示词 |
| [`codex/`](codex/) | Codex 的 6 轮回答：源码分析、根因、渲染缺陷、模糊与安全模式、模糊收窄、Kmeer ZIP 导入失败 |
| [`scripts/`](scripts/) | PowerShell 辅助函数（`h.ps1`）、拼图脚本（`montage.ps1`），以及 push 到 `/data/local/tmp` 后用 root 执行的探测脚本 |
| [`logs/`](logs/) | 宿主适配结果、推送指针、QQ 冻结杀进程时间线、冻结杀进程 A/B、Vector 日志中与 Velum 相关的行、12-07 logcat 摘录 |

以下内容没有提交，留在测试电脑本地：
- 完整 logcat，共约 110MB，里面夹杂隐私。
- 测试用的 Kmeer 主题文件和它的 conversion-report。作者要求不二传。
