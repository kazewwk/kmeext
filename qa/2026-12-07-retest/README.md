# 复测：CI 47812282582（cfd3eb8）· 2026-12-07

按 issue #1 回帖里的 7 项清单复测修复版。

| 文件 | 内容 |
|---|---|
| [`REPORT.md`](REPORT.md) | 结论速览、整体观感（用户目测“突兀不协调”，V1–V5 和验收标准）、需优先修的问题（P0 璃音频道页困住用户、P1 微信 Kmeer 不生效、初音头像框盖头像、S1）、逐项记录、手机当前状态、待补 |
| [`logs/logcat_velum_filtered.txt`](logs/logcat_velum_filtered.txt) | 本轮全部 `W Velum` 行、崩溃计数、provider 报错计数 |
| [`logs/device_state_checks.txt`](logs/device_state_checks.txt) | 冻结冷启动、主动查询、清理残留、停用的原始输出 |

环境、坑和坐标沿用 [`../2026-12-06-device-test/HANDOFF.md`](../2026-12-06-device-test/HANDOFF.md)。

截图（100 张，已打码）在 [`screenshots/`](screenshots/)，规则见 [`../SCREENSHOTS.md`](../SCREENSHOTS.md)；暂停笔记在 [`notes/`](notes/)。

没有提交：完整 logcat（整机日志含隐私）、Kmeer 主题文件及其转换报告和 bundle（作者要求不二传）。
