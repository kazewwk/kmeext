# Kmeext 宿主侧引擎设计

自动检查与人工审图见[视觉验收标准](VISUAL_QA.md)。
本文综合 `docs/research/` 四份报告的结论，规定宿主进程里的引擎（`android/engine`）、渲染（`android/render`）、适配器（`adapters/*`）和模块入口（`app/.../xposed`）怎样分工与衔接。实现以本文为准，改设计先改本文。研究结论的出处见各报告，这里不重复证据。

## 1. 框架与入口

### 1.1 API 版本

- 引擎和适配器只通过 `HookBackend` 接口访问框架，不直接依赖 libxposed 或 XposedBridge 类型。
- 结论（`docs/research/framework.md` 第 F 节）：Vector 拒载 API 100 模块，上游 LSPosed 1.9.2 只实现 API 100（且是 libxposed 提交 `a42f85d` 那一版，不是 tag 100），因此单一现代 API 的 APK 无法同时覆盖两者。Kmeext 出两个构建变体：
  - `modern`（默认）：libxposed API 102，`minApiVersion=102`，面向 Vector 及后续实现 101+ 的框架。配置走远程首选项 + 远程文件。
  - `legacy`：传统 XposedBridge 入口（`assets/xposed_init`，不带 `java_init.list`），面向上游 LSPosed 1.9.2（Android 8.1–14）等旧框架。配置走管理器 ContentProvider：`openFile` 返回 bundle 与适配缓存的只读 fd，`call` 返回设置项；同样只接受 QQ/微信 uid。
  - 双入口单 APK（API 100 入口在前、102 入口在后）理论可行但未验证，列为实验项，原型在两个框架真机通过前不采用。
- 管理器统一使用 `io.github.libxposed:service:102.0.0`，按框架报告的 `apiVersion` 降级（对 100 框架不调用 `getFrameworkProperties`/`requestScope`，不使用 `edit().clear()`）。
- libxposed 只用 `compileOnly`；打包 API 类的模块会被 Vector 拒载。
- 模块 so（DexKit）必须以 STORED 方式放在 APK 的 `lib/<abi>/`：`packaging.jniLibs.useLegacyPackaging = false`。

### 1.2 元数据（`app/src/main/resources/META-INF/xposed/`）

- `java_init.list`：一行，入口类全名 `io.github.kazewwk.kmeext.xposed.KmeextEntry`，不写注释。
- `module.prop`：`minApiVersion`/`targetApiVersion`（按 1.1 结论）、`staticScope=true`。
- `scope.list`：`com.tencent.mobileqq`、`com.tencent.mm`。

### 1.3 两阶段启动

```
onModuleLoaded      记录进程名；非主进程或非目标包 → 不做任何事
onPackageReady      幂等（Vector 可能重复回调）：只处理首个包；
                    阶段 A：安装框架层 Hook（类名稳定，抢在宿主缓存颜色之前）
                    挂 Instrumentation.callApplicationOnCreate 的 after 回调
callApplicationOnCreate 之后
                    阶段 B：hostClassLoader = application.classLoader（已含 QFix/Tinker 补丁）
                    → 读适配缓存并用 hostClassLoader 校验 → 安装宿主层 Hook
                    → 缓存缺失或失配：后台线程 DexKit create(hostClassLoader, true) 重查，完成后补装
```

阶段 A 的 Hook（全部是 framework 类）：`Activity` 生命周期与 `dispatchTouchEvent`、`Window`/`DecorView` 相关、`View` 背景锁、`TextView`/`Typeface` 字体、`Resources` 颜色出口（只在适配器声明的资源名上生效）。

## 2. 配置与素材通道

- 管理器 → 宿主：libxposed 远程首选项组 `kmeext`（小值）+ 远程文件（大文件）。宿主侧只读。
  - 首选项键：`bundle`（当前 bundle 文件名）、`bundleSha256`、`bundleVersion`、`quality`、`fpsCap`、`pauseOnPowerSave`、`features`（逗号分隔的停用列表）、`safeModeResetSeq`、`reloadSeq.<pkg>`（指定宿主的重载序号）、`adapt.<pkg>`（适配缓存文件名）、`verbose`。
  - 远程文件名不含 `/`：`kmeext-b-<bundleVersion>.kxbundle`、`kmeext-adapt-<pkg>-<versionCode>-<n>.json`。管理器总是写新文件名（或先截断），fsync 后再改首选项指针；保留上一代以便回退。
  - 宿主打开 bundle 的 ParcelFileDescriptor 并持有；素材按 STORED 偏移直接解码 / 交给 MediaPlayer，不解压。
  - 首选项变更回调在 binder 线程：切到主线程后重载。
- 宿主 → 管理器（状态、心跳、日志、宿主侧适配结果）：管理器导出一个 ContentProvider（`io.github.kazewwk.kmeext.status`），只接受调用方 uid 属于 QQ/微信的 `call()`；方法：`heartbeat`、`log`、`adaptReport`、`safeMode`。宿主只写不读。
- 状态 Provider 只以 Binder uid 和已安装包的 uid 确认上报宿主。写入方法使用下列 Bundle 字段，成功返回 `ok=true`。
  - `heartbeat` 接受可选 `loadedBundleVersion`（Long），0 表示当前未加载 bundle。心跳时间取管理器收件时间。
  - `log` 接受`level`（DEBUG/INFO/WARN/ERROR）、`tag`、`message`，均为 String。
  - `adaptReport` 接受`located`、`total`（Int），可选 `status`（UNKNOWN/RUNNING/READY/PARTIAL/FAILED）、`computedAtMillis`（Long）、`missing`（ArrayList<Bundle>，每项包含 String 类型的 `key`、`title`、`detail`）。
  - `safeMode` 接受`level`（NORMAL/REDUCED/DISABLED）、可选 `reason`（String）和 `sinceMillis`（Long）。
- legacy 读取当前配置时，对 `content://io.github.kazewwk.kmeext.status` 调用 `settings`。返回 `quality`（AUTO/HIGH/MEDIUM/LOW）、`fpsCap`（Int）、`pauseOnPowerSave`、`verbose`（Boolean）、`features`（小写功能名的逗号分隔停用列表）、`bundleSha256`、`bundleVersion`、`reloadSeq` 和 `safeModeResetSeq`（序号为 Long）。以 `r` 模式打开 `/bundle` 和 `/adapt` 获取只读 fd。`/adapt` 始终指向调用宿主自己的适配文件。读取设置与打开文件是两个调用，宿主可在版本不一致时重新读取。
- 分身（多用户）宿主读不到主用户的配置：读取失败即不美化，并记日志。

## 3. 运行时组件（`android/engine`）

| 组件 | 职责 |
| --- | --- |
| `HookBackend` | 抽象 hook/拦截链、deoptimize、日志、远程首选项与远程文件；libxposed 实现放 `app/.../xposed` |
| `SafeHook` | 包装所有回调：try/catch、按功能键计数，超过阈值本进程停用该功能；未调用原方法时补调；返回值类型严格一致 |
| `SafeMode` | 启动标记写宿主 `cacheDir/kmeext/<cleanupSeq>/boot`，稳定 15 秒后清除；连续 2 次未清除 → `REDUCED`（停视频/玻璃/粒子），3 次 → `DISABLED`（只留恢复入口）；`safeModeResetSeq` 变化或 `Android/data/<pkg>/kmeext_safe_mode` 文件存在时按规则重置 / 强制停用 |
| `ThemeRuntime` | 加载 bundle（`core/theme` 的 `BundleReader` + fd 偏移），提供按 app、页面、深浅色取值的类型化视图；热重载时原子替换并通知各 Styler |
| `PageTracker` | 用 Activity 生命周期 + 适配器提供的 Fragment / Tab 识别规则，得出当前页面键（`main`、`chat`…）与可见性，供 Styler 与 RenderGovernor 使用 |
| `WindowDecorator` | 每个 Activity 窗口一份：插入 `BackgroundLayerView`（DecorView 内容根的最底层）与 `OverlayLayer`（最顶层、不拦截触摸），驱动透明化、过渡动画 |
| `TransparencyController` | 按适配器的不透明容器清单清背景；对已处理的 View 打 tag，并通过 `View.setBackground*` 背景锁防止宿主改回；无法识别的页面退回覆盖模式（半透明，≤ 0.6） |
| `ColorMapper` | 数据驱动：适配器给出“宿主资源条目名 / token 名 → Kmeext 标准颜色键”表；只替换 RGB，保留宿主 alpha |
| `BubbleStyler` / `AvatarStyler` / `BarStyler` | 由适配器的宿主层 Hook 调用，把 render 组件装到具体控件上；列表复用时恢复原状 |
| `FontController` | 替换系统默认字体映射（`Typeface` 默认字段与系统字体表的 sans-serif 项），按 `applyTo` 范围在适配器识别的控件上单独设置 |
| `RuleEngine` | 布局完成后（节流）遍历页面 View 树，按 `rules.json` 匹配并应用视觉属性；匹配结果按 View 缓存 |
| `TouchEffects` | 由 `Activity.dispatchTouchEvent` 驱动 OverlayLayer 上的 burst；按压回弹只作用于可点击控件 |
| `AdaptationCache` | DexKit 结果的读写与校验（第 5 节） |
| `StatusReporter` | 通过管理器 ContentProvider 回报心跳、日志、适配结果与安全模式 |

所有 Styler 只改视觉：不改布局参数、点击区域、可见性。

## 4. 渲染（`android/render`）

渲染组件不依赖 Android 资源（宿主进程里拿不到模块资源），全部用代码构建，shader 以字符串常量存放；同一套组件也被管理器的预览复用。

### 4.1 玻璃分级（`docs/research/glass.md` 第 5 节）

| 档 | 条件 | liquid | frosted |
| --- | --- | --- | --- |
| L3 | API 33+ 且 HIGH | 实时捕获 + 模糊 + SDF 透镜折射 / 色散 / 高光 | 实时捕获 + 模糊 |
| L2 | API 31–32，或 API 33+ 的 MEDIUM | 实时捕获 + 模糊，描边 + gloss | 同左 |
| L1 | API 27–30，或 LOW | 仅对 Kmeext 背景层的预模糊位图按屏幕位置取样 | 同左 |
| L0 | 安全模式、省电、熔断 | tint 纯色 + 描边 | 同左 |

- `GlassDrawable` 作为宿主控件背景；浮动样式用 Drawable 内缩加圆角表现，不改控件边界。
- 采样源两类：(a) Kmeext 背景层（自有 RenderNode）；(b) 宿主内容：沿父链在每级父节点对排在目标分支之前的兄弟调用 `ViewGroup.drawChild`（反射，复用本帧 display list，不会采到自身）。顶栏/底栏/输入栏用 (a)+(b)，气泡/卡片/对话框只用 (a)。
- 刷新：脏标记驱动（页面失效、位置或缩放变化、上一帧非自身请求才重录），静止时零开销；HIGH 每帧、MEDIUM ≤ 30Hz、LOW 仅滚动停止后；MEDIUM/LOW 以 0.5 倍分辨率录制，参数同比缩放；效果链只在尺寸或参数变化时重建。
- 首帧握手：确认玻璃已画出才隐藏宿主原背景，1.8 秒内未画出则还原并降到 L0。
- 必须同时停用宿主自带模糊（QQ `QQBlurViewWrapper`、微信 `FrostedContentView` 的底部模糊高度需每帧置 0），由适配器负责定位。
- 页面含 WebView / SurfaceView 时只画材质底色（无法回放）；视频背景下采样 poster 或 ≤ 10fps 截帧。
- MIT 来源（WeChat-LiquidGlass、SuperLiquid）的 `Backdrop.draw`、`backdropStale` 规则和 Apache-2.0 的透镜 shader 可移植，保留版权声明并修正已知的 `radiusAt` 坐标错误；不引入 Glasmio。

### 4.2 其余组件

`BackgroundLayerView`（color / gradient / image / animated / video / slideshow / layers / 视差）、`NinePatchFactory`（未编译 .9.png、已编译 chunk、图片 + insets，正确生成 padding）、`BubbleDrawableFactory`、`AvatarStyler`（outline 裁剪 + ViewOverlay 画描边与挂件，不改布局）、`ParticleSystem` / `ParticleLayerView`、`TouchEffectLayer`、`EnterTransitions`、`ParallaxWallpaperView`、`RenderGovernor`（设备档位、省电、温控、可见性 → 质量档与帧率上限）、`FontRegistry`、`BitmapCache`。

## 5. DexKit 适配

- finder 规范：结构特征优先，精确字符串用 `usingEqStrings`；“未命中”和“多重命中”分开记录，多重命中视为失败；每个功能单独允许失败；不写 versionCode 分支。
- 缓存格式（JSON）：`{schema, pkg, versionCode, apkSize, apkMtime, patchFingerprint, finderSetVersion, kmeextVersion, results: {key: descriptor}, failures: {key: "missing"|"ambiguous"}}`，描述符形如 `Lx/Y;->m(I)V`。
- 路径一（首选）：管理器用 `DexKitBridge.create(apkPath)` 对已安装宿主（`sourceDir` + `splitSourceDirs`）批量跑全部 finder，对各 APK 的相同描述符去重，写远程文件 `kmeext-adapt-…json` 并更新指针。预跑缓存的 `apkSize` 为各 APK 大小之和，`apkMtime` 为最新修改时间，`patchFingerprint` 为空字符串，宿主按实际补丁状态判断是否接受。
- 路径二（兜底）：宿主发现缓存缺失、`patchFingerprint` 不符（QQ：QFix/Tinker 补丁文件哈希；微信：tinkerId/patchId）或描述符还原失败时，在后台用 `create(hostClassLoader, true)` 重查，结果存宿主私有目录并经 ContentProvider 回报。
- 还原：描述符 → `getMethodInstance(hostClassLoader)`；失败只停用该功能。
- finder 定义与 `tools/finder-verify` 共用，CI 可对收录的宿主 APK 跑全部 finder，断言命中唯一并比对描述符快照。

## 6. 适配器接口（`adapters/*`）

```kotlin
interface HostAdapter {
    val packageName: String
    fun wantsProcess(processName: String): Boolean          // 默认只放主进程
    fun patchFingerprint(app: Application): String
    val finders: List<FinderSpec>
    val pages: PageRules                                    // Activity / Fragment / Tab → 页面键
    val transparency: TransparencySpec                      // 每个页面的不透明容器匹配规则与排除页
    val colors: ColorMapSpec                                // 资源条目名 / token → 标准颜色键
    fun isDark(activity: Activity): Boolean                 // QQ 以夜间主题 ID 为准，微信以 uiMode / 宿主设置为准
    fun installHostHooks(ctx: EngineContext, found: FinderResults)
}
```

- QQ：颜色走 `com.tencent.theme.SkinEngine`（`getColor` / `loadColorStateList` / `loadDrawable`）、`QUITintHelper.tint` 与会话行 `ChatsColorCache`；气泡在 `AIOBubbleMsgItemVB.handleUIState` 之后换 Drawable；热重载用 `SkinEngine.notifyUIChanged`，不用 `recreate`（会回到登录页）；主界面与登录页同属 `SplashActivity`，按 Fragment 区分，登录页不透明化。
- 微信：页面类名基本未混淆（`LauncherUI`、`ChattingUI` 系列、`SnsTimeLineUI`、`SettingsUI`），逻辑方法靠 DexKit 字符串定位；气泡 Hook `MvvmChattingItem.onBindView` 并在 `onViewRecycled` 恢复；品牌绿 `#07C160` 映射到 `primary`；资源 id 名多被混淆，规则优先用 `contentDescription` 与 drawable 名（`srcName`）。
- 两个适配器都要列出“禁止全局背景”的页面（聊天页之外的图片查看、扫码、视频通话等）。

## 7. 对标 Kmeer 的补充能力

依据 `docs/research/kmeer.md`（Kmeer 运行行为与 QQ 9.3.70 Hook 点）与 `docs/research/kmeer-slots.md`（槽位对照）。全部独立实现，不使用 Kmeer 代码或素材。

| 能力 | 实现要点 |
| --- | --- |
| 分辨率档位 | `AssetResolver` 按屏幕短边像素选 hd/fhd/qhd，缺失按 qhd → fhd → hd 回退；bundle 生成时三档都保留 |
| 长图滚动背景 | `BackgroundLayerView` 的 `scroll` 模式：宽度等比；`follow` 时由适配器提供页面主列表，监听滚动比例平移 |
| 视频音量与音频焦点 | `volume > 0` 时申请短暂音频焦点；失去焦点、通话、语音消息播放、页面不可见时静音或暂停 |
| 全局媒体调度 | `MediaScheduler`：主页、聊天、侧栏三类图层各自只在可见时播放；不可见超过 30 秒释放解码器；同屏可见多层时按面积优先 |
| 入场与显隐动画 | 图层 `enter: rise/fade` 与 `visibility.show/hide`，在 `WindowDecorator` 内执行 |
| 漂浮物 | `ParticleSystem` 的 `float` 预设与 `gyro` 传感器偏移；页面不可见时注销传感器、停止计算 |
| 图标替换 | `IconStyler`：适配器把宿主 ImageView/TextView 复合图标映射到标准图标键（第 3.7 节），以状态 Drawable 替换；列表复用时恢复 |
| 布局微调 | `LayoutTuner`：只改适配器声明的列表容器 / 顶部占位的 padding 与 `clipToPadding`，范围按规范截断 |
| 装饰图层 | `DecorationLayer`：放在背景层之上或 OverlayLayer 内，不拦截触摸；`fadeOnScroll` 订阅主列表滚动 |
| 细分组件 | 会话条目（文字色、角标、置顶标签、左滑按钮、卡片内缩）、聊天提示条、长按菜单、更多面板、输入框占位文字、联系人与侧栏卡片、设置页与二级页条目、对话框，由适配器在对应 Hook 点调用 Styler |
| 聊天彩蛋背景 | 适配器在气泡绑定时把已渲染消息文本、并在聊天输入框上挂文字监听（切换会话时解绑，避免重复挂载）把输入文字交给 `SpecialBackgroundTrigger`；按 `scope` 与 `caseSensitive` 在内存里匹配（不保存、不外传），命中后原背景 200ms 淡出、彩蛋背景 800ms 淡入 |
| 宿主模式 | QQ 的简洁模式、老年模式、超级主题 / 动态主题会覆盖背景：适配器在相应判断与回调处让 Kmeext 背景优先，或在这些模式下自动停用透明化并提示 |

## 8. Kmeer 主题导入（`core/kmeer`）

让用户把已有的 Kmeer 主题直接用在 Kmeext 里（Kmeer 作者已同意参考其格式）。纯 JVM 实现，不依赖 Realm 原生库，只在用户设备上转换用户自己提供的文件。

- 子主题容器 `.cmo.png`：PNG（至 IEND）+ 固定 12 字节前缀 + 64 字节 Realm 密钥 + 加密 Realm 文件。逐页认证后解密，再用最小化的 Realm 只读解析器读取主题用到的表（图片资源、字符串设置、主题信息），处理 schema 1 与 4、`qhd` 等字符串字段的编码与二进制字段、视频分段拼接、HD/FHD/QHD 档位。
- 转换：按 `docs/research/kmeer-slots.md` 把 Kmeer 标识映射为 Kmeext 路径；mode 表、音量开关、颜色、.9 图等逐项换算；无法映射的项写入转换报告。输出一个 Kmeext `sub` 主题（`extends` 指向对应的 Kmeer 兼容底包，`manifest.author` 等取自主题信息）。
- Kmeer 兼容底包：从用户提供的 Kmeer 适配包中读取默认资源库，按 7 个模块（兔子、花翼、甜物语、涩味清茶、芙兰、青空、璃音）各生成一个 Kmeext `base` 主题，存入管理器本地主题库；未提供适配包时，导入的子主题改为继承 `kmeext.base.glass`，缺失的素材回退到宿主原样。
- 分区宿主（主页/聊天/侧栏分别指定模块）转换为混搭方案的层与 include 路径。
- 安全：输入大小、页数、表行数、单个素材大小都有上限；解析失败给出中文原因；不执行容器内任何内容。

## 9. 管理器数据层（`manager/data`）

实现 `manager/api/KmeextManager.kt` 契约：主题库（导入校验、导出、删除、内置主题）、方案持久化与混搭解析（`core/theme`）、bundle 生成与发布（libxposed service 写远程文件与首选项）、宿主状态（PackageManager + 状态 ContentProvider）、DexKit 预跑、设置与日志。`KmeextManagerProvider.create` 改为返回真实实现；框架服务不可用时，首页报告 Inactive，主题库、编辑、预览和导出仍使用本地真实数据。演示实现用于截图测试。管理器在 APK 带 `assets/xposed_init` 时选择 legacy 本地发布；其余构建使用 modern 远程发布。
