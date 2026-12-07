# 渲染代码来源

下列 Kmeext（原名 Velum）路径相对于 `android/render/src/main/java/io/github/kazewwk/kmeext/render/`。WeChat-LiquidGlass 的上游路径位于 `src/io/github/liuran001/mmliquidglass/`，使用研究报告所列版本 `f2d40f4`。

- `bitmap/StackBlur.kt` ← WeChat-LiquidGlass/`StackBlur.java`，MIT。复用工作缓冲区。
- `Backdrop.java` ← WeChat-LiquidGlass/`Backdrop.java`，MIT。沿目标父链重放兄弟节点的显示列表。
- `BackdropRefresh.kt` ← WeChat-LiquidGlass/`LiquidGlassPanel.java`，MIT。移植 `backdropStale` 判断并添加频率限制。
- `GlassShaders.kt` ← WeChat-LiquidGlass/`LiquidGlassPanel.java`、`DropletPanel.java`，MIT；其中的 SDF 透镜源自 Kyant0/AndroidLiquidGlass，[Apache-2.0](licenses/Apache-2.0.txt)。使用中心坐标选择角半径，按捕获比例统一变换。
