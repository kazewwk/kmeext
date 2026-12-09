# 2026-12-09 Kmeext 设备测试

| 路径 | 内容 |
|---|---|
| [REPORT.md](REPORT.md) | 完整报告：环境、问题总表、每个问题的复现步骤、原因定位和截图链接、通过项、测试后手机状态 |
| [screenshots/](screenshots/) | 本轮全部 88 张截图（k01–k88），已打码，规则见 [../SCREENSHOTS.md](../SCREENSHOTS.md) |
| [logs/kmeext-filtered.log](logs/kmeext-filtered.log) | 只含 `W Kmeext` 的日志：去重计数、时间线、color hook 失败的完整堆栈（框架桥接类名已打码） |
| [logs/viewtree_qq_home.txt](logs/viewtree_qq_home.txt) | QQ 首页视图树（P0-1 证据：`ClipSkinnableRecycleView id/ob7 vis=4`、`MiniOldStyleHeaderNew` 全屏） |
| [logs/viewtree_qq_chat.txt](logs/viewtree_qq_chat.txt) | QQ 聊天页视图树（P2-8 证据：`BackgroundLayerView` 被 `AIOBackgroundContainer` 盖住） |
| [logs/viewtree_wx_chat.txt](logs/viewtree_wx_chat.txt) | 微信聊天页视图树（P2-7：消息体是 `MMNeat7extView id/bkl`） |
| [logs/manager_delivery_pointers.json](logs/manager_delivery_pointers.json) | 测试结束时管理器的推送指针（bundle #2，`pullDownMiniApps=true`） |
| [scripts/](scripts/) | `vhd.ps1`（解码 `cmd window dump-visible-window-views` 的二进制视图树）、`h.ps1`（adb 辅助函数）、`sheet.ps1`、`montage.ps1`（缩略图和拼图）、`redact.ps1`、`plan.ps1`（截图打码） |

视图树只有类名、资源 id、坐标、alpha 和可见性，不含任何文字。
