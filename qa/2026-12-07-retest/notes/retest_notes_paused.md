# 复测笔记（暂停于 2026-12-07 20:35，当时的本地笔记）

## 已确认
- 6a：Kmeer 兼容底包显示 7 个 ✅
- 1a：QQ 单聊、群聊消息区清晰 ✅；Q1–Q4 修复 ✅
- 4（部分）：宿主日志 0 条 `Failed to find provider info` ✅

## 实时同步（N1）
- 通道可用：工作室改 “我的气泡 纯色 #30A46C” 后生成 b-28（20:33），宿主 20:33:07 收到并重绑打开着的聊天页（日志出现 input bar skipped）。
- **新缺陷 S1**：工作室生成的 `views.qq.{light,dark}.components.bubble.self.background` 是 `{"color":"#30A46C"}`，没有 `type`。
  宿主报 `resolved.json:views.qq.light:components.bubble.self.background.type 缺少必需字段`（dark 同），拒收该项，气泡仍是粉色。对方气泡的 background 是字符串 `"#FFF0F4"`，能用。
- **S2**：工作室预览不随气泡颜色变化（设为绿色后预览仍是粉色）。

## 其他缺陷
- 输入栏完全没上样式：`Velum QQ skipped styling the chat input bar because its bounds could not be verified`；玻璃/实色开关无效。
- QQ 自己的个性气泡（会员气泡皮肤）叠在主题的方形粉底上，双层绘制。
- 对方连续消息的气泡连成一整块，无间距；气泡方角、内边距大（radius 18 未生效）。
- 发送图标叠在原生 “发送” 文字上。
- 置顶区右缘蓝色竖条。
- 主题切换 Snackbar 低对比；“使用” 不自动推送。
- 卸载后旧包残留在 Vector 模块 files 目录。

## 暂停时手机状态
- Velum 启用，主题 樱花；工作室有改动（我的气泡纯色绿、对方气泡玻璃关），实时同步开，最后推送 b-28。
- QQ 停在一个单聊页。logcat 录制已停（logs/logcat_part4_retest.txt）。

## 待测
1 的剩余（换一个宿主能接受的可见改动再验证实时同步）、2 Miku 首页、3 冻结冷启动、4 主动查询、5 微信、6 Kmeer 导入（缺魔理沙样本）、7 清理残留，然后写报告提交。
