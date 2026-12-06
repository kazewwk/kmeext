# 换电脑继续：上下文与交接

给下一位操作者（人或 Claude）看。先读 [`prompts/00_original_task.md`](prompts/00_original_task.md)（任务和约束）和 [`REPORT.md`](REPORT.md)（结论和问题）。

## 硬约束（用户要求）

- 不绕过任何风控，不改 QQ/微信本体。
- **HMA 保持不动**：不能让 QQ/微信看到模块。因此 status provider 不可达是既定环境，不要“修”它。
- 锁屏由用户自己解。不代输密码，也不用 root 绕过锁屏。
- 改 QQ/微信自身的设置（比如 QQ 的深色模式）前先问用户。
- 截图里有隐私，不要提交到公开仓库。

## 手机当前状态（暂停时）

- Velum 0.1.0 modern-debug **已安装，在 Vector 里已禁用**（`modules ls` 显示 disabled）。作用域仍是 `com.tencent.mobileqq/0` 和 `com.tencent.mm/0`。
- 管理器设置已还原：实时同步关，详细日志关，所有功能开关开，画质“自动”，帧率 60。工作室已重置回主题默认值。最后一次推送是 bundle #6（`files/manager/delivery/pointers.json`）。
- 系统深色模式是 **yes**（原状态）。QQ/微信已强停后重新打开，确认是原生外观。宿主的 `files/.velum/` 已删除。

## 恢复测试

```powershell
. .\scripts\h.ps1      # 先设置 $env:ANDROID_SERIAL 和 $env:VELUM_TEST_DIR
Su "sh /data/adb/lspd/cli modules enable io.github.kazewwk.velum"
Stop-App com.tencent.mobileqq; Stop-App com.tencent.mm
```

再到管理器 → 主题 → 樱花 → 使用 → 推送到宿主（或工作室 ⋮ → 立即推送到宿主）。

## 环境坑（都踩过）

- **Vector CLI**：`sh /data/adb/lspd/cli`。同一个 `su -c` 会话里只有第一条命令生效，第二条报 Permission denied，**每条命令单独 su**。常用命令：`modules enable|disable|ls`、`scope set|add|rm|ls`（格式是 `pkg/user_id`）。
- PowerShell 拼复杂的 `su -c "…"` 容易被引号搞坏：把脚本 push 到 `/data/local/tmp/x.sh`，再执行 `su -c "sh /data/local/tmp/x.sh"`。
- 从 Git Bash 执行 `adb push … /data/local/tmp` 时，路径会被改写，先设 `MSYS_NO_PATHCONV=1`。拉 root 文件用 `adb exec-out su -c "cat …" > file`。
- 这台机器上 **`uiautomator dump` 会失败**（null root node），只能靠截图坐标点击。截图原尺寸是 1280×2772。
- `modules_config.db` 用 sqlite3 读不出东西，放弃了。远程文件在 `/data/adb/lspd/modules/0/io.github.kazewwk.velum/files/`。
- **安全模式**：每次宿主启动后，**至少等 15 秒再强停**，否则 `files/.velum/boot` 不会被清除，连续 3 次就会进入 DISABLED，宿主静默无主题。QQ 在后台容易被 ROM 冻结杀掉（`Sync transaction while frozen`），同样会累计计数（REPORT 问题 2）。QQ 冷启动没主题时，先看 `su -c "cat /data/data/com.tencent.mobileqq/files/.velum/boot"`，内容是 `resetSeq failures 1`。
- Velum 日志走 `framework.log(WARN,"Velum",…)`，写进 Vector 的 `/data/adb/lspd/log/modules_*.log`。“详细日志”只控制 `RenderLog.d`。管理器的日志页依赖 provider，在 HMA 下是空的。
- logcat 建议后台长录：`adb logcat -v threadtime -b main,system,crash,events > logcat.txt`。adb 中途断开过一次，录制需要重启。
- 不要拍 `/sdcard` 截图后忘了删：`/sdcard/_vt.png`。

## 常用坐标（1280×2772，竖屏）

| 位置 | 坐标 |
|---|---|
| QQ 底部标签 | 消息 (160,2605)，联系人 (799,2605)，动态 (1120,2605) |
| QQ 主列表第一行 | 约 (646,980)，随置顶和滚动位置变化，先截图确认 |
| 管理器底部导航 | 首页 ≈(225,2590)，主题 ≈(500,2590)，工作室 (773,2590)，设置 (1053,2560) |
| 工作室 | QQ 芯片 (122,426)，微信芯片 (270,426)，实时同步开关 (937,264)，撤销 (560,264)，“背景”分区 (147,1640)，“顶栏与底栏”分区 (1103,1640) |
| 背景分区 | 模糊滑条 y≈2087（点 x≈861 约为 28） |
| 设置（滚到顶） | 玻璃效果开关 (1096,1846) |
| 设置（滚到底） | 详细日志开关 (1097,1587) |

## 和 Codex 协作

在源码根目录只读运行，提示词从 stdin 传入，结果写到 `-o` 指定的文件。Windows 上要用 Codex 桌面应用自带的 `codex.exe`，另一份二进制缺少 code-mode-host。

```bash
codex exec -m gpt-6.2-sol -c 'model_reasoning_effort="xhigh"' -s read-only --skip-git-repo-check --ephemeral --color never \
  -o ../codex_out.md - < prompt.md
```

read-only 沙箱读不到源码目录以外的文件，所以上下文要写进提示词。历次提示词在 `prompts/01-04`，回答在 `codex/01-04`。

## 下一步（按优先级）

1. **问题 1（QQ 聊天页模糊）的根因对照**：启用模块并推送，进 QQ 单聊，在工作室“顶栏与底栏 → 使用玻璃的部位”里先关输入栏，再关标题栏（每次推送后重进聊天页）。也可以试设置“画质→低”，或单独关“玻璃效果”和“透明化”。每次对照后记录 `dumpsys activity top` 里 `ChatFragmentRootView` 下的 Velum 视图。
2. 冻结杀进程的 A/B：模块禁用后，QQ 退到后台，观察是否还出现 `:MSF … Sync transaction while frozen`。
3. 征得用户同意后测 QQ 深色模式。
4. 在管理器 UI 里走一遍“设置→日志→导出”。
5. 测完再禁用模块，强停宿主，删除宿主的 `files/.velum/`，系统深色设回 yes，管理器设置还原。
