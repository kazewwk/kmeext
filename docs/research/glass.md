# 液态玻璃 / 毛玻璃渲染研究：WeChat-LiquidGlass 与 SuperLiquid

> 研究对象：WeChat-LiquidGlass（liuran001，MIT，提交 f2d40f4，v0.2.3）；SuperLiquid（DONGDERS，MIT，提交 7acd8b4，v0.6.3-R2）。后者是前者的分叉，包名未改，支持扩到 13 个应用，另加基于 Glasmio 的“极致”模式。
> 证据缩写：`WLG/X` 指 `WeChat-LiquidGlass/src/io/github/liuran001/mmliquidglass/X`，`SL/X` 指 `SuperLiquid/app/src/main/java/io/github/liuran001/mmliquidglass/X`，其余写全路径。标【推断】的是本文的判断，其余是源码的实际行为。

## 0 结论速览

1. 两个项目都没用 PixelCopy，也没用窗口级 BackdropBlur：全仓库搜不到 `PixelCopy`、`setBackgroundBlurRadius`、`FLAG_BLUR_BEHIND`。API 31 及以上的做法是：把玻璃背后的兄弟 View 录进自己的 `RenderNode`，再挂一条 `RenderEffect` 链，依次做饱和度、模糊、AGSL 透镜。
2. 最关键的技巧是 `Backdrop.draw`：反射调用 `ViewGroup.drawChild`，在硬件画布上直接复用页面本帧已录好的 display list，不再执行宿主的 `draw()`。这在微信上是硬约束：8.0.72 起页面是 `FrostedContentView`，被 `page.draw()` 重画会导致整屏 damage（`WLG/Backdrop.java:11-30`）。
3. 刷新由“脏标记 + 自身位置/缩放变化”触发，画面静止时完全不重录（`WLG/LiquidGlassPanel.java:191-195,310-327`）；效果链只在尺寸或参数变化时重建。两个项目都没有帧率上限，也没有任何实测性能数据。
4. 折射来自 Kyant0 AndroidLiquidGlass 的圆角矩形 SDF 透镜（Apache-2.0）：只弯曲边缘一圈，中心原样透出。色散是 7 次采样的光谱叠加。所谓高光只是 1dp 描边加按压时的径向 bloom；README 写的“重力传感器高光”在代码里不存在。
5. SuperLiquid 的“极致”模式在宿主进程里跑 Compose + Glasmio。仓库无 Glasmio 源码，其 `glasmio-ui`、`glasmio-icons` AAR 含 Apple 版权素材，Kmeext 不宜引入。

## 1 背景捕获与刷新

### 1.1 捕获方式

| 方式 | 使用情况 | 证据 |
|---|---|---|
| RenderNode 录制 + `drawChild` 复用 display list | 主路径（API 31+） | `WLG/LiquidGlassPanel.java:404-419`、`WLG/Backdrop.java:83-138` |
| `View.draw()` 重画到 RenderNode | 反射失败时的回退 | `WLG/Backdrop.java:145-168` |
| `View.draw()` 画到软件 Bitmap | API < 31 的旧毛玻璃 | `WLG/LiquidGlassHostLayout.java:437-500` |
| RenderEffect 链 | 使用，形式为 `createChainEffect(lens, blur(saturate))` | `WLG/LiquidGlassPanel.java:425-445` |
| PixelCopy / 窗口 BackdropBlur | 未使用 | 全仓库搜不到 |
| Glasmio 的 Compose `Backdrop` 接口 | SL 极致模式；内部仍调用 `Backdrop.draw` | `SL/GlasmioViewBackdrop.kt:44-72` |

### 1.2 `Backdrop.draw` 的细节

- **捕获源**：底栏原来的那个全屏兄弟，即父布局里除底栏之外面积最大的可见 ViewGroup（`WLG/LiquidGlassInstaller.java:1732-1750`）。在微信上是 `CustomViewPager`，在 QQ 上是 `tabcontent` 或 ViewPager2。因为只采兄弟、不采祖先，玻璃不会把自己录进去。
- **捕获范围**：玻璃尺寸四周各加 `mPad`。`mPad` 等于折射量 24dp，因为透镜会采样边界以外的像素（`WLG/LiquidGlassPanel.java:200-203`）。录制前先 `drawColor` 铺一层页面底色，否则透明区域模糊后会变黑（`WLG/Backdrop.java:52-56`）。
- **绘制过程**：按 pager 的屏幕位置减去 scroll 做平移，`clipRect` 到捕获框，逐页判断是否相交，相交的才调用 `drawChild(canvas, page, drawingTime)`（`WLG/Backdrop.java:90-129`）。页面挂着旧式 `Animation` 时改用 `page.draw()`，避免动画被推进两次（`:118-124`）。反射只要失败一次，就永久回退到重画（`:64-67`）。
- **缩放处理**：位置用 `ViewGeom.unscaledScreenPos`（沿父链累加 left/top/translation，不计 scale），画布按 `cumulativeScale` 反向缩放，使玻璃被按压放大时采到更大范围的背景，而不是放大的背景（`WLG/ViewGeom.java:27-45,89-98`；`WLG/LiquidGlassPanel.java:413-416`）。
- **SL 的两处增补**：一是 `MATERIAL_ONLY` 集合。页面含 WebView 一类控件（例如拼多多的 `mecox.webkit.WebView`）时，跳过页面内容、只画底色材质，以避免闪烁循环（`SL/Backdrop.java:33-40,78`；`SL/PinduoduoHomeBar.java:80-108`）。二是 `contentScale` 参数，以捕获中心为基准缩小内容（`SL/Backdrop.java:60-84`）。

### 1.3 刷新时机与节流（实际做法）

- **何时重录**：`OnDrawListener`（在所有 pre-draw 之后、本帧重建 display list 之前）调用 `backdropStale()`。任一条件成立即过期：从未捕获；上一帧不是自己请求的；`pager.isDirty()`；自身未缩放屏幕位置或累计缩放变了。过期就 `invalidate()`，当帧完成重录（`WLG/LiquidGlassPanel.java:183-195,310-327`）。“上一帧没重录就算过期”保证宿主手动清掉脏标记时捕获频率最多减半，玻璃不会停在旧画面。不可见、alpha 为 0 或 pager 不在屏上时直接返回 false 并重置（`:312-318`）。
- **效果对象缓存**：saturate、blur、lens 这条链只在尺寸变化时重建。注释记录了原先的问题：逐帧新建会每帧反复创建三个 native 对象（`WLG/LiquidGlassPanel.java:422-445`）。SL 把 blur 和 saturation 也加进了缓存键（`SL/LiquidGlassPanel.java:486-498`）。
- **维护任务按时钟节流**：`ClockThrottle` 保证每个间隔最多执行一次、总是 post 执行、停帧后补一次（`WLG/ClockThrottle.java:20-55`），用于 300ms 主题探测（`WLG/LiquidGlassHostLayout.java:42`）和 500ms 页面撑底修复（`WLG/LiquidGlassInstaller.java:1720-1725`）。作者明确不用“每 N 帧”计数，因为静止画面没有帧。
- **液滴动画**：由 `Choreographer.postFrameCallback` 驱动五条弹簧（`WLG/DropletDragController.java:311,337`）。`translationX` 只在 RenderThread 生效、不会触发重绘，所以液滴移动时要手动 `refresh()`，而且只在按压进度大于 0.01 时才重录（`WLG/DropletPanel.java:441-450`）。
- **旧路径**：sampleRoot 的 pre-draw 里做同样的脏检查，捕获时先把自己设为 INVISIBLE 再 `sampleRoot.draw()`，避免自采（`WLG/LiquidGlassHostLayout.java:464-490`）。
- 没有帧率上限；硬件路径按原分辨率录制，不降采样。

## 2 效果实现

### 2.1 效果栈（复刻 KernelSU 的浮动底栏）

底层是三步：饱和度 1.5 → 模糊 4dp → 透镜（带宽 24dp、位移量 24dp）。其上依次叠加三层：40% 表面色（浅色 `0x66F2F2F7`，深色 `0x662C2C2E`）、按压高光、1dp 描边（`WLG/LiquidGlassPanel.java:21-49,57-62,224-232,346-364`）。

- **链的顺序**：代码写的是 `createChainEffect(outer=lens, inner=blur(saturate))`，实际执行顺序是先饱和、再模糊、最后折射（`:427-438`）。
- **绘制**：先 `clipPath` 出胶囊形状，再平移 `-mPad` 画 node（`:447-451`）。
- 注释强调可读性靠表面色而非重度模糊（`:357-358`）。

### 2.2 折射透镜（AGSL，需 API 33）

源码在 `WLG/LiquidGlassPanel.java:64-111`（SDF 函数与透镜 shader），注释注明出自 Kyant0 的圆角矩形 SDF 透镜，Apache-2.0（`:39-43`）。

uniform：`size` 玻璃尺寸；`offset` 取 `-pad`，把 node 坐标换回玻璃坐标；`cornerRadii` 四角半径；`refractionHeight` 弯曲带宽；`refractionAmount` 位移量（沿用 KernelSU 传负值）；`depthEffect` 取 0/1，为 1 时把径向方向混进法线。

算法（`:97-110`）：

1. 计算 `sd = sdRoundedRect(...)`。
2. 若 `-sd >= refractionHeight`，直接返回 `content.eval(coord)`。也就是说中心区域只有模糊、没有弯曲。
3. 边缘带内取 `d = circleMap(1 - (-sd)/h) * amount`，其中 `circleMap(x) = 1 - sqrt(1 - x²)`，模拟圆弧截面。
4. 法线取 `gradSdRoundedRect`，梯度半径放大 1.5 倍，让转角过渡更圆滑。
5. 最终采样点为 `coord + d * grad`。

参数经验：

- SL 把带宽限制为 `min(24dp, 0.375 * h)`。理由是 KernelSU 的 24dp 是按 64dp 高的胶囊调的，套到 41–46dp 高的底栏上会整面弯曲（`SL/LiquidGlassPanel.java:503-510`）。
- 液滴形状扁平，因此关闭 `depthEffect`，否则带的边界上会出现一道可见圆环（`WLG/DropletPanel.java:708-712`）。

一个小 bug：hook 侧写的是 `radiusAt(coord, …)`，管理器侧的 `Lens.kt` 写的是 `radiusAt(centeredCoord, …)`（`WLG/LiquidGlassPanel.java:101` 对比 `SuperLiquid/app/src/main/java/io/github/liuran001/mmliquidglass/ui/component/liquid/Lens.kt:127`）。四角半径相等时没有影响，移植时应改为后者。

### 2.3 色散

实现在 `WLG/DropletPanel.java:67-109`，在折射的基础上再做一步：

- 强度 `dispersionIntensity = chromaticAberration * (x*y) / (hx*hy)`，所以只在四角明显，四条边的中点为零。
- 沿 `d * grad` 方向取红、橙、黄、绿、青、蓝、紫 7 个偏移点采样，各通道分别按 /3.5、/7、/3 加权合成。
- 代价是边缘带内每个像素采样 7 次；中心区域仍然早退。
- 只用在液滴上，`chromaticAberration` 取 0.5（`:51`）。

### 2.4 高光、边缘光、阴影

- **边缘光**：1dp 描边，浅色 `0x2EFFFFFF`，深色 `0x1FFFFFFF`（`WLG/LiquidGlassPanel.java:227-230`）。SL 允许调描边宽度，并加了一层均匀的 gloss，alpha 为 18 × 强度（`SL/LiquidGlassPanel.java:408-419`）。旧路径的 gloss 是顶部 45% 高度的线性渐变（`WLG/LiquidGlassHostLayout.java:385-388`）。
- **按压高光**：两层叠加。一层是 PLUS 混合的 6% 白色铺底；另一层是 AGSL 径向 bloom，`smoothstep(r, r/2, dist)`，r 取短边的 1.2 倍。KernelSU 原版没有预乘 alpha，导致中心过曝，作者做了修正（`WLG/LiquidGlassPanel.java:135-158,367-395`）。
- **内阴影**：复用同一个 SDF，按 `(1 - smoothstep(0, blur, -sd))²` 做渐变，代替硬边描边（`WLG/DropletPanel.java:111-134`）。
- **投影**：`setShadowLayer`（10dp，alpha 0.1/0.2），先 `clipOutPath` 挖掉胶囊；刻意不 `setLayerType`，免得整块成为矩形纹理（`WLG/LiquidGlassHostLayout.java:84-133`）。

### 2.5 降级

| 条件 | 表现 | 证据 |
|---|---|---|
| API 33+ | 完整效果：模糊 + 透镜 + bloom + 液滴色散。shader 编译失败则置 null，只剩模糊 | `WLG/LiquidGlassPanel.java:209-218` |
| API 31–32 | RenderNode + 饱和 + 模糊，直边，无折射 | `:45-48` |
| API < 31 | 软件毛玻璃（见下） | `WLG/LiquidGlassHostLayout.java:28-31,478-493,567-592`；`WLG/StackBlur.java:10-27` |
| 任何绘制异常 | `mSupported = false`，永久退回纯色表面 | `WLG/LiquidGlassPanel.java:180-181,348-354` |

- **API < 31 软件路径**：0.4 倍下采样后 `sampleRoot.draw` 到 Bitmap，饱和度 1.08，3 遍半径 3 的盒式模糊（类名 StackBlur，实为 box blur），再用 BitmapShader 画圆角。分配偏多：每次模糊新建两个 `int[w*h]`，每次绘制新建 BitmapShader 和 Matrix（`StackBlur.java:16-19`；`LiquidGlassHostLayout.java:571-577`）。
- **SL**：`minSdk` 直接设为 33（`SuperLiquid/app/build.gradle.kts:16`），旧路径代码还在但执行不到。
- **README 与代码不符**：README 声称有“重力传感器高光”和“native 模糊库不可用时切纯 Java”（`WeChat-LiquidGlass/README.md:7,15-16`），代码里既没有传感器，也没有 native 库。

## 3 注入位置与性能

### 3.1 入口与注入（实际做法）

- **入口**：只在主进程启用（`WLG/LiquidGlassModule.java:84-92`）。hook `Instrumentation.callActivityOnResume`，按类名匹配主界面（微信 `ui.LauncherUI`，QQ `activity.SplashActivity`），异常模式为 `ExceptionMode.PROTECTIVE`（`:95-120`；`WLG/HostApp.java:30-38,70-81`）。没有 hook 底栏的构造函数，因为 Tinker 热补丁会让类对不上（`WLG/LiquidGlassInstaller.java:96-109`）。
- **查找底栏**：每 250ms 轮询，最多 40 次（`:39-40,162-201`）；安装前用 pre-draw 把原生底栏 alpha 置 0，8 秒未装上就还原（`:110-149`）。
- **布局改造**：
  - 把原生底栏（微信 `LauncherUIBottomTabView`，QQ `QQTabWidget` 或 `QQTabLayout`）从原父布局移出，在原位置换上 `LiquidGlassHostLayout`（一个 FrameLayout）。
  - 新容器的子层从下到上依次是：`LiquidGlassPanel`（index 0）；原生底栏，背景全部清空；`DropletPanel`，初始为 INVISIBLE。
  - 任何一步失败都会把底栏放回原位（`:313-321,2210-2231,1757-1788`）。
  - 为了让液滴能溢出容器，向上 12 层都关闭了 clipChildren（`:917-928`）。
- **关掉宿主自带的模糊**：
  - QQ 的 `com.tencent.qui.quiblurview.QQBlurViewWrapper` 是一条 54dp 高的底部模糊条，直接设为 GONE（`:1790-1817`）。
  - 微信 8.0.72 起，`FrostedContentView` 会在 `dispatchDraw` 里模糊页面底部的一条带。宿主会反复重设这个值，所以每帧都要通过反射调用一次 `setBottomBlurAreaHeight(0)`（`:564-641`）。
- **每帧维护**：pre-draw 里还要维持导航栏透明、页面撑底、滚动容器 padding（`:1588-1641`），说明浮动底栏要持续对抗宿主重新布局。

### 3.2 性能手段与数据

- **没有实测数据**：两个项目都没有基准测试或帧耗时记录，只有注释里的定性描述，包括整屏 damage 问题（`WLG/Backdrop.java:17-23`）、静止画面原先满帧重绘（`WLG/LiquidGlassPanel.java:293-298`）、效果对象逐帧反复创建（`:422-424`）。
- **已采用的手段**：drawChild 复用 display list；只录“玻璃 + pad”区域并 `clipRect`；跳过不相交的页面；脏标记驱动；缓存效果链；静态 scratch 数组免分配（`WLG/Backdrop.java:36-40`）；投影不开离屏层。
- **仍有的开销**：液滴每帧 `createRuntimeShaderEffect`（`WLG/DropletPanel.java:714-715`），且录两个 node（模糊页面、合成结果）；旧路径分配问题见 2.5。
- 【推断】硬件路径的 GPU 开销主要是对 (w+48dp)×(h+48dp) 区域做模糊，底栏尺寸可以接受；整屏或多张大卡片就需要降采样。miuix 版 `Lens.kt` 按 `downscaleFactor` 同比缩小所有 uniform，可作参考（`…/ui/component/liquid/Lens.kt:37-43`）。

### 3.3 SuperLiquid 的扩展

- **双模式**：`performance_mode` 取 standard/extreme，可按应用覆盖（`SL/GlassConfig.java:38,298-308`；`SuperLiquid/README.md:27`）。极致模式在宿主里建 `ComposeView`，配本地 `LifecycleOwner`/Recomposer，用 ContextWrapper 提供模块 Resources（`SL/GlasmioPanel.kt:162-307,352-368`；`SL/GlasmioOwner.kt:10`；`SL/LiquidGlassModule.java:23-30`）。Glasmio 的 `Backdrop` 由 `GlasmioViewBackdrop` 实现，靠 `revision` 状态只让 draw 阶段失效，过期判断与标准模式相同（`SL/GlasmioViewBackdrop.kt:26-31,49`；`SL/GlasmioPanel.kt:107-118`）。
- **深浅色自适应**：极致模式用 Glasmio 的 `sampleBackdropLuminance` 按背景亮度选浅色或深色玻璃（`SL/GlasmioPanel.kt:170-177`）。标准模式下，QQ 皮肤的夜间模式与 uiMode 无关，只能统计底栏文字颜色、取众数判断（`WLG/LiquidGlassHostLayout.java:268-344`）。
- **`GlassBackdropSurface`**：一个通用的玻璃背景层，不拦截触摸、不参与无障碍，用在迷你播放器上，两种模式都能切换（`SL/GlassBackdropSurface.kt:9-85`）。它配有“首帧握手”：确认玻璃已经画出后才隐藏原生背景；1800ms 内没画出来或出错，就还原原生背景并停用（`SL/QqMusicPlayerGlass.kt:36-58`）。
- **缩放修正**：液滴里的 tab 副本随宿主的共享缩放一起缩放，只有页面副本固定在屏幕空间（`SL/DropletPanel.java:662-671`）。

## 4 可移植清单（含许可证）

两个仓库都是 MIT（Copyright 2026 liuran001），与 Kmeext 的 GPL-3.0 兼容，移植时需保留版权声明。透镜相关 shader 源自 Kyant0 AndroidLiquidGlass，许可证 Apache-2.0，与 GPLv3 兼容，需保留出处说明。

| 文件 | 价值 | 移植注意 |
|---|---|---|
| `WLG/Backdrop.java` | drawChild 复用、页面相交裁剪、铺底色 | 推广为“目标视图之下的所有兄弟”；合入 SL 的 MATERIAL_ONLY |
| `WLG/LiquidGlassPanel.java` 中的 `SDF_SOURCE`、`LENS_SHADER`、`HIGHLIGHT_SHADER`、`backdropStale()`、链缓存 | 折射、bloom、脏检查 | 修正 `radiusAt` 的坐标；带宽采用 SL 的 0.375·h 上限 |
| `WLG/DropletPanel.java` 中的色散版 `LENS_SHADER`、`INNER_SHADOW_SHADER` | 色散、内阴影 | effect 对象要缓存 |
| `WLG/ViewGeom.java`、`WLG/ClockThrottle.java`、`WLG/Spring.java` | 去缩放坐标、时钟节流、弹簧 | 可直接用 |
| `WLG/StackBlur.java` | 旧设备兜底 | 复用缓冲区；更建议在管理器里预先模糊 |
| `SL/Backdrop.java`（MATERIAL_ONLY、contentScale），`SL/GlassBackdropSurface.kt` 与 `QqMusicPlayerGlass.kt` 的首帧握手 | 防闪烁、出问题可退回 | 只借鉴模式，不搬应用相关代码 |
| `SL/glasmionav/*.kt` | 文件头标注 “Adapted from Glasmio 0.1.4 (Apache-2.0)” | 依赖 Glasmio 和 Compose，不建议 |

不建议引入 Glasmio，原因有三：仓库里没有源码；需要在宿主进程里跑 Compose；`glasmio-ui`（含 Tapback webp）和 `glasmio-icons` 带有 Apple 版权素材，不在 Apache-2.0 的覆盖范围内（`SuperLiquid/app/src/main/assets/licenses/glasmio-0.1.4/THIRD_PARTY_NOTICES.md:22-38`）。

## 5 对 Kmeext 的建议

### 5.1 玻璃分级

| 档 | 条件 | `liquid` | `frosted` |
|---|---|---|---|
| L3 | API 33+，high 档 | 实时捕获 + 模糊 + 透镜（另有液滴色散、bloom） | 实时捕获 + 模糊 |
| L2 | API 31–32，或 API 33+ 的 medium 档 | 实时捕获 + 模糊，直边，配描边和 gloss | 同左 |
| L1 | API 26–30，或 low 档 | 只采样 Kmeext 背景层的预模糊位图，不含宿主内容 | 同左 |
| L0 | 安全模式、省电、失败熔断 | `tint` 纯色 + 描边 | 同左 |

- 这套分级比 THEME_FORMAT 第 8 节多了 L1 这一档。Kmeext 自己掌握背景层，可以在加载 bundle 时（或在管理器里）把静态背景模糊一次；玻璃组件按自己的屏幕位置，用 BitmapShader 取出对应区域，逐帧成本几乎为零【推断：两个项目都没这样做】。建议在第 8 节补一句：“frosted 在 API < 31 时退化为背景层预模糊”。
- 运行时降档：绘制抛异常时，仿照 `LiquidGlassPanel` 的 `mSupported` 做法降到 L0，并计入 SafeHook；shader 编译失败时降到 L2。

### 5.2 背景捕获

1. **做成 Drawable**：`GlassDrawable` 设为宿主控件的 background，不像 WLG 那样把底栏挪到别的父布局，符合“只加视觉层”原则。`draw()` 在 RecordingCanvas 上 `drawRenderNode(node)`；浮动样式（`tabBar.style=floating`、`margin`）用 Drawable 内缩加圆角表现，不改控件边界；只有要溢出的液滴才另加不拦截触摸的兄弟层（参照 `SL/GlassBackdropSurface.kt:84`）。
2. **两类采样源**：
   - (a) Kmeext 背景层：这是我们自己的 RenderNode，不需要反射。
   - (b) 宿主内容：从目标视图沿父链往上走，在每一级父节点里，对排在目标分支之前的兄弟调用 drawChild。这是 `Backdrop.draw` 的推广，天然不会采到自己【推断】。
   - 顶栏、底栏、输入栏需要 (a)+(b)；气泡、卡片、对话框默认只用 (a)，成本低，也不会牵动列表重绘。
3. **共享模糊节点**【推断，需真机验证】：背景静态时，全屏只录一个“背景 + 模糊”的 RenderNode，各个玻璃按自己的屏幕位置平移、裁剪后重复 `drawRenderNode`。挂了 RenderEffect 的节点会被提升为 layer，在没有失效时应能跨帧复用，因此滚动中的气泡不必重新模糊。
4. **必须禁用宿主自带的模糊**，否则会模糊两遍。目前已知两处：QQ 的 `QQBlurViewWrapper`；微信的 `FrostedContentView.setBottomBlurAreaHeight`（要每帧重设）。把它们写进适配器的 finder 和规则，类名用 DexKit 或字符串定位；定位失败时只停用这一项。
5. **无法回放的内容**：WebView、SurfaceView、视频背景。页面里出现 WebView 一类控件时走 MATERIAL_ONLY。视频背景下，玻璃改为采样 `poster`，或者低频（不高于 10fps）截一帧【推断】。
6. **边缘**：捕获区四周留 `refractionAmount` 宽的 pad 并铺底色，防止发黑。

### 5.3 刷新节流

- **过期判断**：直接移植 `backdropStale()` 的规则，挂在 OnDrawListener 上：看脏标记；看位置和缩放是否变化；上一帧不是自己请求的就补录一次；不可见时清零。这样画面静止时零开销。
- **按档位限频**：high 每帧录；medium ≤30Hz（距上次不足 33ms 时只 `postInvalidateDelayed`，与架构的 30fps 上限一致）；low 只在滚动停止后录。
- **对象重建**：效果链和 uniform 只在尺寸或主题参数变化时重建，`onDraw` 里不 new RenderEffect（反例见液滴）。
- **降采样**：medium 和 low 档按 0.5 倍录制，模糊半径和透镜 uniform 同比缩小（参照 `Lens.kt:37-43`）。
- **维护性工作**：主题探测、对抗宿主重设这类任务一律用 `ClockThrottle`，不按帧计数。
- **首帧握手**：确认玻璃已画出后才隐藏原生背景；超时或出错就还原，与安全模式配合使用。

### 5.4 `material` 字段映射（THEME_FORMAT 3.2）

| 字段 | 映射 | 参考值 |
|---|---|---|
| `blur` | `createBlurEffect(blur · density)` | 默认 4dp；SL 可调 1.3–10.7dp |
| `saturation` | `ColorMatrix.setSaturation` | 1.5；SL 限定 1.5–1.95 |
| `tint` | 表面色 | 40% |
| `refraction`（0–1） | `refractionHeight = refraction · min(24dp, 0.375h)`，`amount = -height` | — |
| `dispersion` | `chromaticAberration`，配 7 次采样的 shader | 0.5 |
| `highlight` | 描边 alpha + gloss + 按压 bloom | — |
| `edge` | 描边宽度 | — |
| `noise` | 两个项目都没有，需要自己做平铺噪声或 AGSL hash【推断】 | — |

深浅色：QQ 皮肤夜间模式独立于 uiMode，需文字颜色投票；可选背景亮度自适应。

### 5.5 未能确认的问题

- 仓库无 Glasmio 光学实现（号称派生自 iOS 材质）源码，无法评估。
- 两点需要真机验证：挂了 RenderEffect 的节点被多处 `drawRenderNode` 时，layer 能否复用；播放视频的 TextureView 能否被 drawChild 回放。
- 两项目都无 Vector 测试记录（README 只提 LSPosed）。drawChild 反射在 Android 15/16 下未验证；它是 protected 而非 hidden API，【推断】不受隐藏 API 限制。
- 液态玻璃用于聊天气泡等高密度列表的成本，没有参考数据。
