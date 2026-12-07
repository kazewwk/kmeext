# 换电脑继续：上下文与交接

给下一位操作者（人或 Claude）看。先读 [`prompts/00_original_task.md`](prompts/00_original_task.md)（任务和约束）和 [`REPORT.md`](REPORT.md)（结论和问题）。

## 硬约束（用户要求）

- 不绕过任何风控，不改 QQ/微信本体。
- **HMA 保持不动**：不能让 QQ/微信看到模块。因此 status provider 不可达是既定环境，不要“修”它。
- 锁屏由用户自己解。不代输密码，也不用 root 绕过锁屏。
- 改 QQ/微信自身的设置（比如 QQ 的深色模式）前先问用户。
- 截图里有隐私，不要提交到公开仓库。

## 手机当前状态（2026-12-07 22:04，CI 47812282582 复测结束）

最新一轮复测见 [`../2026-12-07-retest/`](../2026-12-07-retest/)。

- 已覆盖安装 CI 47812282582 的 Velum 0.1.0 modern-debug，**在 Vector 里已停用**，作用域仍是 `com.tencent.mobileqq/0` 和 `com.tencent.mm/0`。
- 停用前执行了“设置 → 诊断 → 清理宿主残留”：QQ、微信里的 `cache/velum/` 和 `files/.velum/` 都不存在，RemotePreferences 只剩设置键和 `cleanupSeq=1`。冷启动均为原生外观，QQ 停在“消息”页。
- 管理器选中 “初音未来1.0[无漂浮]”（`kmeer.sub.65615cfe8d009b05b386cb2a`，底包 `kmeer.compat.hana`）。实时同步关，主动查询关，工作室已清除全部修改，最后推送 generation 37。
- Vector 模块目录仍有 `b-36.vbundle`、`b-37.vbundle`。
- 系统深色模式 **yes**（原状态）。`com.mockrun.app` 仍作用于微信，未动。
- `/sdcard/Download/` 下有初音主题 zip 和 `.cmo.png`，`/sdcard/_vt.png` 已删。

恢复测试：先 `modules enable`，再在管理器里“使用”一个主题并推送（清理后宿主没有 bundle）。

（更早的状态：12-06 暂停时 Velum 已禁用，最后推送 bundle #6；12-07 00:32 在禁用状态下重启后作用域和 RemotePreferences 被清空，见 REPORT N3。）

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
- Vector 配置库是 `/data/adb/lspd/config/modules_config.db`，表有 `modules`、`scope`、`configs`，后两者按 `module_pkg_name` 外键级联删除。设备上有 `/system/bin/sqlite3`。`group` 和 `key` 是关键字，引号很难拼对，最好把 SQL 写进文件 push 过去，再执行 `su -c 'sqlite3 … < /data/local/tmp/q.sql'`。RemotePreferences 存在 `configs` 表里，group 是 `velum`，共 8 个键：bundle、bundleVersion、bundleSha256、features、quality、fpsCap、pauseOnPowerSave、verbose。
- 远程文件在 `/data/adb/lspd/modules/0/io.github.kazewwk.velum/files/b-N.vbundle`，管理器只保留最近两个。管理器侧指针在 `/data/data/io.github.kazewwk.velum/files/manager/delivery/{pointers,generation}.json`。
- **重启后先核对作用域和 configs**：如果为空，`scope add` 后在管理器里重新推送。管理器显示 “已推送 #N” 不代表宿主拿到了。
- `dumpsys activity top` 在这台机器上已经不输出 View 树，判断主题有没有生效只能靠截图，或对截图区域取像素均值做对比。
- QQ 主列表的行会因置顶、刷新和下拉而移位，点进聊天前先截图确认。点到空会话会误判，12-07 就踩过一次。
- 冷启动 QQ 后，第一张截图可能拍到小程序下拉面板的过渡画面，隔 2 秒再拍。
- **安全模式**：每次宿主启动后，**至少等 15 秒再强停**，否则 `files/.velum/boot` 不会被清除，连续 3 次就会进入 DISABLED，宿主静默无主题。QQ 在后台容易被 ROM 冻结杀掉（`Sync transaction while frozen`），同样会累计计数（REPORT 问题 2）。QQ 冷启动没主题时，先看 `su -c "cat /data/data/com.tencent.mobileqq/files/.velum/boot"`，内容是 `resetSeq failures 1`。
- Velum 日志走 `framework.log(WARN,"Velum",…)`。12-06 时写进 Vector 的 `/data/adb/lspd/log/modules_*.log`；cfd3eb8 这版的告警出现在 logcat（`grep " W Velum "`），modules 日志里只有加载记录。“详细日志”只控制 `RenderLog.d`。管理器日志页在 HMA 下为空，打开“主动查询”后仍为空（12-07 复测）。
- QQ 在后台常被 ROM 冻结（`am isfrozen com.tencent.mobileqq`）。冻结期间收不到 RemotePreferences 变更，清理残留、实时同步都要等它回到前台才生效。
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
| 工作室 QQ→聊天→材质 | 无 (171,1823)，磨砂 (355,1823)，液态 (537,1823)。选 “液态” 时 y≈2100 是模糊半径滑条，选 “无” 时同一位置是 “顶栏” 玻璃开关，**别凭记忆点** |
| 工作室 ⋮ 菜单 (1164,265) | 立即推送到宿主 (1026,434)，导出为子主题 (1000,585)，清除全部修改 (1002,738) |

## 和 Codex 协作

在源码根目录只读运行，提示词从 stdin 传入，结果写到 `-o` 指定的文件。Windows 上要用 Codex 桌面应用自带的 `codex.exe`，另一份二进制缺少 code-mode-host。

```bash
codex exec -m gpt-6.2-sol -c 'model_reasoning_effort="xhigh"' -s read-only --skip-git-repo-check --ephemeral --color never \
  -o ../codex_out.md - < prompt.md
```

read-only 沙箱读不到源码目录以外的文件，所以上下文要写进提示词。历次提示词在 `prompts/01-06`，回答在 `codex/01-06`。codex.exe 的路径带空格，不能用通配符展开，要写完整路径。

## 下一步（按优先级，12-07 更新）

12-06 列的问题 1 根因对照和冻结杀进程 A/B 已在 12-07 完成，结论见 REPORT。

1. **Kmeer 完全兼容（用户明确要求）**：
   - 请用户提供自己的 Kmeer 适配包（3.14.4 / QQ 9.3.70）。在管理器 “主题 → 导入 → 导入 Kmeer 适配包” 生成 `kmeer.compat.hana`，再重新导入初音主题，对比映射率和视觉效果。
   - 修复 ZIP 导入（REPORT K2）后，用发行 ZIP 复测 66 个未映射项。
2. 修复问题 1（QQ 输入栏绑定范围）后复测聊天页。
3. 实时同步：不重启 QQ，退出聊天页再重进，看改动是否生效（REPORT N1）。另外复现微信重试旧包（N2）。
4. 征得用户同意后测 QQ 深色模式。
5. 测完：按用户决定禁用模块或切回 “樱花”。强停宿主，删除宿主的 `files/.velum/`，系统深色保持 yes，删掉 `/sdcard` 上的测试文件。
