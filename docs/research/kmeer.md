# Kmeer 3.14.4（QQ 9.3.70）研究报告

> 资料：Kmeer 兼容资料包 `kmeer-compatibility-kit-3.14.4-qq9.3.70`（适配版本 3.14.4，底包 QQ 9.3.70 / versionCode 16410，APK SHA-256 `e8c28713…e55c`）。只做静态阅读，没有安装或运行其中任何 APK、DEX、so 或脚本。
> 许可：Kmeer 是闭源付费模块，作者已允许 Kmeext 参考功能并随 APK 分发指定默认库素材。第三方主题素材遵守各自作者的授权条件。本文用自己的话描述行为、结构、参数与位置。
> 证据写法（路径相对资料包根目录）：
> - `M:<id>` = `comparison/overlay/methods/<dex>/<id>.diff.txt`（方法前后指令差异，id 见 `comparison/overlay/method-index.csv`）
> - `X:<名>` = `comparison/overlay/xml/readable-diff/r/i/<名>.diff.txt`
> - `K:<路径>` = `code/java/red/lolita/aoba/<路径>.java`（Kmeer 模块阅读视图）；`K:p149/AbstractC1913` 等 = `code/java/p149/AbstractC1913.java`
> - QQ 类名省略 `com.tencent.` 前缀（`MsgListUtil` 这类无包名的类和 `com.qqnt.*` 除外）。布局与 id 名来自 `resources.arsc`（9.3.70 的资源名经过混淆，如 `ej4`、`kmr`）。
>
> **【核实】** = 资料包里已看到；**【推断】** = 本文判断，需真机确认。

## 0. 要点

1. **Kmeer 用的是二次打包的 QQ，不是 Xposed。** 它改了 13 个 DEX 里的 82 个方法（60 个类），改了 1 处类声明和 20 个布局、1 个颜色资源，另外新增 classes42（模块）、classes43（加载器）和 `libk.so`。**82 个方法里 46 个与视觉有关，36 个不采纳**（防撤回、闪照、上报、热补丁开关、功能裁剪等）。
2. **QQ 9.3.70 的大量布局走 x2j 预编译**（`com.tx.x2j.*Binding` 在代码里直接 new View），修改 XML 不会生效。Kmeer 为此改了 5 个方法，强制它们回退到 `LayoutInflater.inflate`（C1–C5）。Kmeext 不能依赖布局 XML，只能在 View 构建完成之后处理。
3. **Kmeer 的视觉实现基本靠“探针 View + 按类名遍历 + 重排/隐藏宿主控件 + 自绘替身”。** 主页底栏、顶栏、会话行、聊天顶栏、输入栏、侧栏全部被自绘控件取代。这与 Kmeext“只改视觉、不改布局和可见性”的原则冲突，所以 Kmeext 只借用它找到的落点，不照搬做法。好在这些落点大都是明文类（第 3.8 节列出 30 多个）。
4. **气泡用的是数据层哨兵。** Kmeer 在默认气泡工厂 `aio.utils.q.g(Context, AIOMsgItem)` 里把背景换成特殊颜色值的 ColorDrawable，再由 RecyclerView 装饰器识别后换成 NinePatch。Kmeext 可以在同一个方法 after 里直接替换结果对象，比 qq.md 建议的 `handleUIState` 更早，也更稳（C6）。
5. **聊天“彩蛋背景”由输入框文字触发，不是收到的消息。** 触发方式是给 `AIOEditText` 挂 TextWatcher：输入内容包含关键词（`/` 分隔）时，主背景和视频层用 200 ms 淡出，彩蛋层用 800 ms 淡入。Kmeext 现有格式写的是“消息中出现关键词”，建议增加 `scope: "input"`（第 2.8 节）。
6. **版本差异有实证。** 9.3.70 的 `ListViewBackgroundView` 页底方法叫 `J(F)`，qqmoremd 在 9.3.85 写的是 `H(F)`。会话行 `ChatsColorCache.m(Context,int)` 和 `itempart.background.b.a(j, View)` 两个版本一致。混淆方法名必须用 DexKit 定位（第 4 节）。

---

## 1. Kmeer 架构概述

### 1.1 底包改造【核实】

| 项 | 内容 | 证据 |
|---|---|---|
| 入口 | Manifest 的 Application 仍是 `common.app.QFixApplicationImplProxy`，但 `tinker.loader.app.TinkerApplication` 的直接父类从 `android.app.Application` 改成了 `r.k.app`（classes43）。`r.k.app` 是签名校验绕过层：伪造 `PackageInfo` 的签名，并加载 `libk.so`（SONAME `libSignatureKiller.so`，内嵌 xhook，hook `open/openat` 一类调用，读取 `/proc/self/maps`），源自公开项目 ApkSignatureKillerEx 的做法 | `comparison/overlay/changed-declarations.json`；`code/java-loader/r/k/app.java`；`docs/NATIVE_ENTRYPOINTS.json` |
| 热补丁 | `TinkerApplication.getTinkerFlags()` 固定返回 0，关闭 Tinker，避免官方热补丁覆盖改过的 DEX | `M:e2f368bbd321b32f` |
| 新增 DEX | classes42 = 模块本体（`red.lolita.aoba.*` 和混淆包 `p0xx…p16x`，内含 Realm、ExoPlayer/Media3、Glide）；classes43 = 加载器 | `docs/ADAPTATION_MAP.md` |
| Manifest | 新增 `MANAGE_EXTERNAL_STORAGE` 权限和 8 个 Activity：ThemeManager、Install、Import、ThemeBuild、Mod、AobaSet、AobaLab、AobaHelp | `X` 目录下 `AndroidManifest.diff.txt` |
| 环境固定 | `ThemeLocator.getThemeId()` 恒返回 `"1000"`（默认主题），`SimpleUIUtil` 的简洁、老年、白色简洁模式恒为 false，`util.al.c()`（新版 Tab 布局开关）恒为 true。这样 QQ 的皮肤体系固定在一种已知状态，Kmeer 的布局注入才对得上 | 第 3.6 节 |

### 1.2 模块代码组织【核实】

- `Assist/*`：DEX 补丁直接调用的静态入口，包括 `NTMsgItemTool`（会话行镜像）、`NTDiyBubble`（气泡与文字色）、`AddViewToDex`（启动页、合并转发页、@ 色）、`ChatMsgItemTips`、`QZoneMsg`，以及非视觉的 `AntiRevoke`。
- `View/*`：写进 XML 的自定义 View，分 Home、Chat、Side、Qzs（群助手）、Splash、Other、OtherPage、Search。其中 OtherPage、Search、Login* 在本次 20 个布局和 82 个方法中都没有接入点【推断：代码保留，3.14.4 + 9.3.70 未接入】。
- `p148/AbstractC1901`：资源读取（解码、档位回退、分片拼接、位图加载与模糊）。`p149/AbstractC1913`：全局配置（宿主模块、用户偏好、布局参数）。`p149/AbstractC1914`：视频 mode 与音量。`p148/AbstractC1912`：全局播放调度。`p155/C1942`：自绘聊天顶栏。`p155/C1950`：自绘输入栏。`p156/C1967`：主页头部与列表编排。`p164/C2006`：自绘侧栏。`p161/C1995`：漂浮精灵。
- 两种接入方式：
  - (a) DEX 补丁在 QQ 方法里插入一次静态调用，或删掉一次 `setBackground*` 调用。
  - (b) XML 里塞一个宽高 0–0.1dp 的“探针” View，等它 attach 或首次 `dispatchDraw` 时沿父链按 `getClass().getName()` 找宿主容器，再插入、重排或隐藏宿主控件。隐藏用的是“alpha=0 + 宽高压到 0.1dp”，不改 visibility。

### 1.3 7 个内置布局模块与主题宿主值【核实】

| 宿主值（主题信息.ini） | 显示名 | 内置库模块（`kmmod`） |
|---|---|---|
| rabbit（缺省） | 兔子 | usagi |
| flower | 花翼 | hana |
| sweet | 甜物语 | amai |
| tea | 涩味清茶 | ocha |
| flan | 芙兰 | scarlet |
| ccon | 青空 | breeze |
| ling | 璃音 | rrine |

- 宿主值决定两件事：每个页面用哪套构造方法（`ChatBG`、`NTHomeBG`、`HomeMarginTop`、`C2006` 等类里都按宿主 switch），以及默认资源查哪个模块。两套命名不同，不能互换（`docs/COMPATIBILITY_MATRIX.md` §2；`K:p155/C1942` 的构造函数）。
- **分区混搭**：`宿主模块` 是共同值，`侧栏宿主`、`聊天宿主`、`主页宿主` 可以分别覆盖，缺省都回落到宿主模块。运行时三个字段分别是 side、chat、home 宿主（`K:p149/AbstractC1913` 的 `m3965(0/1/2)` → `f7801/f7802/f7803`）。六个样本都没有分区覆盖项。
- 模块之间差别很大：各页面的头部高度默认值、列表偏移、气泡默认色、侧栏排布都按模块写死（第 2.9 节）。

### 1.4 主题容器（结构）【核实】

`.cmo.png` 由四段依次拼接：预览 PNG（到 IEND）、12 字节固定前缀、64 字节 Realm 密钥、加密 Realm。Realm 里有 AobaImage（图片与视频分片）、AobaString（设置与元数据）、AobaData（样本为空）三张表。主题样本是 schema 1，图片放在 `qhd` 字符串字段（逐字节减 1 后 Base64）。Kmeer 新代码和内置库是 schema 4，增加了 `hdData/fhdData/qhdData` 二进制字段。读取时先二进制后字符串，HD/FHD/QHD 按首选档、QHD、FHD、HD 的顺序回退。视频按 `name.0 … name.N-1` 分段存放。导入实现所需的全部细节见第 6 节。

### 1.5 配置来源

- **主题设置**：当前主题 Realm 的 AobaString（键值）。只有当前主题目录存在 `data` 时（`f7804`）才读，否则一律用模块默认值。
- **用户偏好**：Kmeer 自己的 SharedPreferences，例如 `blur_bg_home/side/chat/other`（位图模糊）、`top_h_size_f/s/l/fl/b`（各模块头部缩放百分比）、`height_size_b`、`cut_size`、`cb_show`（显示聊天背景）、`is_on_spbg_mode` 与 `is_ex_spbg_mode`（彩蛋开关、主图与彩蛋图互换）、`diy_spbg_str`（自定义彩蛋关键词）、`hide_my_head` 与 `hide_you_head`（隐藏头像）、`bubble_margin_*` 与 `fad_*`（覆盖主题值）、`is_open_rm_theme` 与 `rm_theme_time`（冷启动随机轮换主题，间隔默认 20000 ms）（`K:p149/AbstractC1913` 静态初始化）。

---

## 2. 需要对标的运行行为（参数）

### 2.1 背景分层【核实】

聊天页 `ChatBG` 由下到上的层次（`K:View/Chat/ChatBG`，`m1049` 至 `m1052`）：

1. 白色 View。
2. 总容器（受 `cb_show` 控制显隐）。其中依次放：主图层、视频层（TextureView，仅当主题目录 `anime/c_a_b` 存在）、彩蛋图层（初始 GONE）。
3. 漂浮精灵层（`chat_float_img`）。

主页 `NTHomeBG` 结构相同（`h_a_b`，`home_float_img`）。部分模块会再叠加装饰卡片层，用 `HomeMarginTop` 作为顶部占位，例如 flan 的 `home_card_bg`、`home_top_bg_card`（`K:View/Home/NTHomeBG` 的 `m1111` 至 `m1116`）。侧栏在 `C2006` 里按同样方式叠加，视频文件是 `s_a_b`。

→ Kmeext：`BackgroundLayerView` 的 `layers` 足够表达。白底对应页面底色，彩蛋层用 `special`。

### 2.2 静态图 mode 与长图滚动【核实，方向以 Smali 为准，见 `docs/RUNTIME_MAPPING.md` §2】

| `*_main_bg_1.mode` / `chat_main_bg_sp.mode` | 构造 | Kmeext 映射 |
|---|---|---|
| 0 | ScrollView（无回弹、无滚动条、fillViewport），滚动容器和内容各旋转 180°，图片宽度铺满并 `adjustViewBounds`。效果是初始露出长图底端，向上拖看顶端【推断】 | `scale: "scroll", anchor: "bottom"` |
| 1 | 同上，不旋转，露出顶端 | `scale: "scroll", anchor: "top"` |
| 3 | `FIT_XY` | `stretch` |
| 4 | 双 180° 旋转，内部再套一层 RelativeLayout 并贴底（ALIGN_PARENT_BOTTOM） | `scroll` + `bottom`（短图贴底）【推断】 |
| 其他（样本均为 2） | `CENTER_CROP` | `crop`, `center` |

- 主页传入的缺省 mode 按模块不同（0 或 1），主题值覆盖缺省。
- Kmeer 的长图不随列表滚动，只能手指拖动背景本身（ScrollView 位于内容之下，实际很难拖到）【推断】。Kmeext 的 `follow: true` 属于增强功能。
- 位图加载走 `AbstractC1901.m3932(bytes, ImageView, 动画时长, 是否模糊)`：主页时长 222 ms，聊天 200 ms（Glide 交叉淡入）【推断：参数为过渡时长】。

### 2.3 视频【核实】

- **mode 1–12**（`*_anim_bg.mode`，`K:p149/AbstractC1914.m3968`）与 Kmeext `scale`/`align` 的对应：
  - 1 CENTER_CROP → crop/center
  - 2 LEFT_CENTER_CROP → crop/left
  - 3 RIGHT_CENTER_CROP → crop/right
  - 4 START_INSIDE → inside/top-left
  - 5 CENTER_INSIDE → inside/center
  - 6 END_INSIDE → inside/bottom-right
  - 7 CENTER_TOP_CROP → crop/top
  - 8 CENTER_BOTTOM_CROP → crop/bottom
  - 9 FIT_START → fit/top-left
  - 10 FIT_CENTER → fit/center
  - 11 FIT_END → fit/bottom-right
  - 12 FIT_XY → stretch
  - 其他值不生效
- CROP 取两轴缩放比的最大值，FIT 取最小值，再按锚点建 `Matrix`。INSIDE 分支用视频高度分别与视图宽、高比较，这是 Kmeer 的几何错误，Kmeext 应按标准 inside 实现（`docs/RUNTIME_MAPPING.md` §2）。
- **音量** `*_anim_bg_vol`：有效数字 1 → 音量 1.0，其他数字 → 0.0，缺省不处理（静音）。只有开和关两档。
- **入场**：首帧渲染回调里，若图层 alpha 为 0，先设 scaleY=0.96、translationY=−66dp，再用 `AnticipateOvershootInterpolator` 动画回原位：缩放和位移 888 ms，alpha 999 ms，延迟 0（`K:p155/C1933.mo2042`）。Kmeext 的 `enter: "rise"` 已与此一致。
- **全局调度**（`K:p148/AbstractC1912.m3950`）：

| 聊天标志 | 侧栏标志 | 结果 |
|---|---|---|
| 假 | 假 | 恢复主页，停止聊天和侧栏 |
| 真 | 假 | 恢复主页和聊天，停止侧栏 |
| 假 | 真 | 恢复主页和侧栏，停止聊天 |
| 真 | 真 | 恢复主页，停止聊天和侧栏 |

  调度在各背景 View 的 `onVisibilityChanged` 和 `onWindowFocusChanged` 里触发。主页、聊天、侧栏各用一个静态共享的播放器（`AbstractC1914.f7839/f7838` 等），播放器只构建一次并缓存，用 `setExoPlayer` 绑定到新的 TextureView。失去窗口焦点时暂停，恢复时如处于 IDLE 或 ENDED 就重新 prepare【核实】。
- **视频来源**：安装主题时，把 Realm 分片拼成 MP4，写到主题目录 `anime/` 下的 `h_a_b`（主页）、`c_a_b`（聊天）、`s_a_b`（侧栏）、`o_a_b`（其他页）。运行时只读这些文件（`K:p144` 目录下 `C1858.java`）。
- Kmeer 的已知问题：`onSurfaceTextureDestroyed` 只返回 false，不能保证释放资源。Kmeext 应按 ENGINE 第 4 节由 RenderGovernor 释放，超过 30 秒不可见就释放解码器。

### 2.4 位图模糊【核实】

`AbstractC1901.m3932` 的模糊开关来自用户偏好 `blur_bg_home`、`blur_bg_side`、`blur_bg_chat`、`blur_bg_other`，主题里没有这个设置。模糊变换 `K:p133/C1770` 把宽高各降采样到 1/8，用半径 25 的 RenderScript 模糊，失败时改用逐像素模糊。
→ Kmeext：image 背景的 `blur` 字段。等效参数约为“1/8 降采样 + 半径 25”，即原图尺度上约 200px【推断】。

### 2.5 漂浮精灵【核实，`K:p161/C1995`、`code/java/p003/HandlerC0308.java`】

| 参数 | 值 |
|---|---|
| 数量 | 16，onMeasure 时生成 |
| 初始位置 | x ∈ [−图宽, 视图宽+图宽]，y ∈ [−图高, 视图高+图高] 均匀随机 |
| 下落速度 | 40–80 dp/s 随机，按两帧时间差积分 |
| 透明度 | alpha 100–254 随机（写进画笔颜色高位） |
| 缩放 | 0.2–1.0 随机，以图片中心为轴 |
| 传感器 | 加速度计 `TYPE_ACCELEROMETER`，`SENSOR_DELAY_GAME`；横向偏移系数为 `values[0] / 20`，每帧 x += 随机(3–6dp) × (−系数)，所以横移速度与帧率有关 |
| 出界 | 左、右或下出界时，x 重新随机，y 移到 −图高 |
| 帧循环 | `onDraw` 末尾向 `calculate_thread`（HandlerThread）发消息，计算完后 `postInvalidate`。这是持续满帧的循环，没有帧率上限 |
| 生命周期 | 主页和聊天调用方设置 `f8130=true`，于是 `onDetachedFromWindow` 只移除消息，**不注销传感器、也不退出线程**（泄漏）。侧栏没有设置该标志 |

→ Kmeext `effects.particles` 的 `preset: "float"` 照此取默认值，但要加 fps 上限（≤ 30），并在不可见时停止。陀螺仪偏移按时间而不是按帧计算。

### 2.6 NinePatch 气泡与文字状态颜色【核实】

整条流程（`K:Assist/NTDiyBubble`、`K:p155/C1945`、`code/java/p150/C1917.java`）：

1. **数据层**：`aio.utils.q.g` 把默认气泡背景换成哨兵 `ColorDrawable`，自己的颜色值 23333、对方的 66666。语音气泡由 `AIOPttContentComponent.q3` 设置，自己 33333、对方 88888。文字色换成 `BubbleTextColor(isSelf)`（C6、C7）。
2. **标记**：三个消息模板布局在根节点打上 tag/contentDescription：`You`（对方）、`My`（自己）、`Tips`（提示）。模板末尾的 `NTAddBubbleObserver` 首次 attach 时沿父链找到消息 RecyclerView，加一次 ItemDecoration（用 contentDescription `addItemDecoration` 去重），首项顶部偏移 20dp，末项底部偏移 10dp。
3. **替换**：装饰器在每次 `getItemOffsets`（每个条目每次布局都会调用）里递归遍历条目子树：
   - 遇到哨兵 ColorDrawable，就换成包装 Drawable `C1917(真实气泡)`。对方气泡的 padding 改成左右对称（取原 right），自己的也改成对称（取原 left）。语音气泡设在父 View 上。
   - 父节点类名含 `BubbleLayoutCompatPress` 的 `AIOMsgTextView`：文本里的 ClickableSpan 区间加上链接色前景 span，文字色设为昵称色状态表。
   - `qqui.widget.AIONickTextView`，以及父节点为 FrameLayout 或 ConstraintLayout 的普通 TextView：设昵称色（后者同时给链接上色）。
   - 类名含 `AvatarContainer` 的 View：按 `hide_my_head`/`hide_you_head` 把父 FrameLayout 设为 alpha 0 并 GONE。
4. **气泡 Drawable 来源**（`getSubBubble`）：
   - 先看 AobaString `bubble`/`bubble_my` 是否为颜色值。是颜色就生成 30×30dp 圆角矩形（半径 20dp），外加 7dp 透明边，中心 10px 作为拉伸区。
   - 否则读 AobaImage 同名资源，交给 `Bytes9PatchTo`：图片自带编译过的 NinePatch chunk（PNG `npTc` 块）就直接构建 NinePatchDrawable。`auto_9_patch` 开启时忽略自带 chunk，按黑边解析，且在 HD/FHD 屏上先缩放 0.5/0.75。解析失败但图片有效时整图拉伸。
   - 都没有时用默认圆角矩形，填充 `#E6FFEBEB`；部分模块分支把自己的气泡改为 `#EFFFFFFF`。
5. **内缩**：`C1917` 按 `bubble_margin_left/top/right/bottom` 内缩绘制（单位 dp，范围 −5..5，缺省 3），另有固定修正：左 −0.5dp、上 +1.6dp、右 +0.5dp、下 −1.6dp。它不改控件 padding 或大小。这正是 Kmeext 的“Drawable 内缩”。
6. **文字状态色**：`ColorStateList` 有四个状态，依次是 pressed+enabled、enabled+focused、enabled、缺省。默认值形如按压色 `#E6xxxxxx`、其余 `#FFxxxxxx`。主题的 `bubble_text_color`/`bubble_text_color_my` 四态取同一色。链接色为 `ex_nick_text_color`（缺省 `#FFF57882`），昵称色为 `nick_text_color`。
7. `bubble_press`/`bubble_my_press` 在代码里没有读取证据（`docs/RUNTIME_MAPPING.md` §8）。

→ Kmeext：在 C6/C7 的数据层直接替换，不在 `getItemOffsets` 里遍历（Kmeer 的做法在热路径上递归扫描，开销大）。

### 2.7 聊天图层显隐【核实】

`ChatBG.m1047`：显示时先设 alpha 0 + VISIBLE，再用 800 ms 动画到 1。隐藏时从 1 用 200 ms 动画到 0，结束回调里设 GONE。与 Kmeext `visibility: {show: 800, hide: 200}` 一致。

### 2.8 彩蛋背景 `chat_sp_bg_key` 的触发方式【核实】

- 挂载点：`NTEditChatView` 找到 `mobileqq.aio.input.edit.AIOEditText` 后 `addTextChangedListener`，回调在 `K:p144` 目录下 `C1835.java` 的 `afterTextChanged` 分支。
- 条件：
  - 用户偏好 `is_on_spbg_mode`（缺省 true）为真才生效。
  - 关键词表：用户偏好 `diy_spbg_str` 非空时用它，否则用主题的 `chat_sp_bg_key`。主题也没有时用一组内置的 16 个默认词（多为网络俚语）。
  - 关键词以 `/` 分隔。只要输入框当前文本**包含**任一非空关键词（区分大小写的子串匹配）就进入彩蛋状态。
- 切换：只在状态变化时执行。进入时主图层和视频层用 200 ms 淡出，彩蛋层用 800 ms 淡入；退出时反过来。发送消息后输入框清空，背景随即恢复【推断】。
- `is_ex_spbg_mode`：交换主图和彩蛋图所在的层（即平时显示彩蛋图，触发时显示主图）。
- 同一个 TextWatcher 还识别四条输入指令：输入完整文本 `显示背景`/`隐藏背景` 时写入 `cb_show` 并切换总容器（800/200 ms），`显示相机`/`隐藏相机` 切换自绘输入栏的相机按钮。
- 样本：花翼主题 `chat_sp_bg_key = miku`。

→ Kmeext：`surfaces.chat.special[]` 增加 `scope: "input"`（读输入框文本，不读消息）。`match: "contains"`，Kmeer 区分大小写，Kmeext 文档要求不区分，导入时说明这一差异即可。`duration: 0` 表示随输入状态实时切换。

### 2.9 布局参数的实际作用【核实】

单位均为 dp。Kmeer 的数字校验允许 1–4 个“数字或负号”字符。“缩放”指用户偏好 `top_h_size_*`（百分比，缺省 100）。

| 键 | 作用（按宿主模块） | 证据 |
|---|---|---|
| `home_top_height` | 主页列表上方的占位高度（`HomeMarginTop` 里的可折叠占位 `C1986`，折叠时缩到终止高度）：flower 默认 160 × `top_h_size_f`；sweet 190 × `_s`；flan 60 × `_fl`；ccon 10 × `_b`，终止高度 10dp；其余模块不使用 | `K:View/Home/HomeMarginTop` |
| `chat_top_height` | 聊天内容顶部占位（`ChatMarginTop`）：flower 为 70dp + 状态栏 + 值（默认 160 × `_f`）；sweet 为状态栏 + 值（默认 190 × `_s`）；ling 为状态栏 + 值（默认 140 × `_l`）；ccon 为 61dp + 状态栏 + 值（默认 0 × `_b`）；flan 固定 53dp + 状态栏；tea 固定 60dp + 状态栏；rabbit 固定 70dp + 状态栏 | `K:View/Chat/ChatMarginTop`；`K:p149/AbstractC1913.m3953` 至 `m3957` |
| `home_layout_mode` | 只对 flan 生效，在两套头部装饰中二选一：0 = 装饰图顶部内边距 119dp + 屏宽/8，联系人页占位 30dp + 屏宽/2.5，列表顶部 = 头部 + 15dp + 宽/2.5 + 修正；1 = 内边距 110dp，第二张装饰图下移 70dp，联系人页占位 118dp，列表顶部 = 头部 + 150dp + 修正 | `K:View/Home/NTHomeBG.m1112`；`K:View/Home/LxrView`；`code/java/p156/C1967.java` 约 171、341 行 |
| `side_layout_mode` | Kmeer 自绘侧栏（`C2006`）的两套排布：影响顶部行的组成和某个按钮的显隐（0 显示、1 隐藏）。其他值（花翼样本为 2）走缺省分支 | `code/java/p164/C2006.java` 约 274、17736、18159、19033 行 |
| `home_lr_margin` | 只对 flan 生效：会话列表容器（`NTHomeCutListView`）的左右外边距。上边距 = 10dp + 状态栏 + 各模块的列表顶部基准值 + (`height_size_b` − 100) | `C1967.m4123` |
| `flan_home_list_h_fix` / `ccon_home_list_h_fix` | 列表顶部位置修正量，与基准 25 相加 | `C1967.java` 约 330–340 行 |
| `home_top_menu_at_right` | flan 自绘头部按钮靠右（0/1） | `C1967.java` 约 135 行 |
| `fad_home_top` / `fad_home_bottom` / `fad_chat_top` / `fad_chat_bottom` | 列表上下边缘渐隐长度，单位为**像素**，默认 40/120/160/120。实现方式：`saveLayer` + LinearGradient + `DST_IN` | `K:View/Other/FadingEdgeLayout` |
| `cut_size`（用户偏好） | 主页“折叠列表”在折叠态的高度 = 5dp + cut_size × 80dp（默认 5 行），只用于 rabbit、tea、ling | `K:View/Home/NTHomeCutListView` |

- 会话行与联系人行固定 80dp（XML 和 `addMessageListItem`）。

→ Kmeext：前三项对应 `layout.main.headerHeight`、`layout.chat.headerHeight`、`layout.main.listInset`/`listOffset`，用列表 padding 实现，不改行高。`fad_*` 建议新增 `layout.<page>.fadeEdge: [top, bottom]`。

#### 第二阶段的转换依据

- `HomeMarginTop.m1090` 与 `AbstractC1913.m3953–m3957` 将主题给出的高度乘模块百分比后截断，再交给 `AbstractC1901.m3910` 转成设备像素。Kmeext 保留 dp。聊天的原生状态栏内缩由宿主计入，`ChatMarginTop` 里的模块附加高度为 usagi 70、hana 70、amai 0、ocha 60、scarlet 53、breeze 61、rrine 0 dp。
- `C1967` 和聊天绑定将 `fad_*` 直接传入 `FadingEdgeLayout.m1131`，着色器坐标也直接使用该值。转换提供顶部、底部和 `fadeUnit: "px"`。 `NTHomeCutListView` 构造器的 `cut_size` 控制折叠列表高度（`5 + 80 × 行数` dp），由 `collapsedListHeight` 表达。独立的 `headerClipTop` 只接受明确给出的头部裁切。
- `NTHomeBG.m1116`、`ChatBG.m1048`、`C2006.m4158` 给出七模块的默认静态 mode。芙兰的 `NTHomeBG.m1112` 在版式 0 使用 119 dp 加页面宽度的八分之一，版式 1 使用 110 dp。 `ChatFG` 给出茉莉、铃音的 66 dp 前景顶距及茶会的 17 dp 横向和 60 dp 底部边距。
- `NTDiyBubble.Bubble` 与 `BubbleTextColor` 给出缺省气泡颜色和按压文字状态，`AbstractC1901.m3915` 给出档位挑选及 QHD → FHD → HD 回退，`C1945` 的头像容器分支区分自己和对方的显隐。 `AbstractC1913` 提供空关键词时的内置词表。
- 以上 Kmeer 显示参数和部分转换逻辑经作者许可移植。各新增模型槽位的宿主接线位置见 [待接绑定](kmeer-slots.md#待接绑定)。

---

## 3. QQ 9.3.70（16410）Hook 点表

**说明**：

- 每行写出 QQ 方法、Kmeer 的改动和 Kmeext 的落地方式。凡是 Kmeer 隐藏或重排的地方，Kmeext 一律改成“背景替换、透明化或着色”。
- “定位”一栏：**明文** 表示类名和方法名都可直接写；**类明** 表示类名明文、方法名混淆；**全混** 表示类名和方法名都混淆。后两种给出 DexKit 特征。
- 所有 after-hook 都包在 `SafeHook` 里，列表复用时要恢复原状。

### 3.1 主页：顶栏、会话列表、会话行、二楼、抽屉（21 项，全部为视觉相关）

| # | QQ 方法（dex） | Kmeer 改动 | Kmeext 落地 | 定位 |
|---|---|---|---|---|
| H1 | `mobileqq.activity.home.Conversation.clearStatusBarBg()V`（classes） | 删除 `mTitleArea.setBackgroundDrawable(null)` `M:3a040501c3c07e45` | after：给 `mTitleArea` 重新套上 titleBar 背景；`components.titleBar` | 明文；字段名明文 |
| H2 | `Conversation.handleSuperThemeBg()V` | 删除 3 处 `mListViewBackground.setBackground(…)`（取 `MainResourceConfig.g(ctx)` 或 null）`M:6dbc51821314f974` | after：清空 `mListViewBackground` 背景并上背景锁；`surfaces.main.transparent` | 明文 |
| H3 | `Conversation.lambda$handleSuperThemeBg$3()V` | 同上，异步分支 `M:7764dcaccd811cee` | 不单独 hook，靠 H2 的背景锁兜底（lambda 序号会变） | 明文，名称不稳 |
| H4 | `Conversation.initDynamicTheme()V` | 动态主题分支里删除对某个 FrameLayout（ConversationContainer 下 findViewById 所得）的 `setBackground(null)` `M:b99ad6cef43f1837` | 无需对标：该分支只在“特效主题”下执行，Kmeer 已固定默认主题。Kmeext 检测 `QQTheme.isNowEffectTheme()` 后在管理器提示冲突 | 明文 |
| H5 | `Conversation.onPostThemeChanged()V` | 删除 `mStatusTitleDivider.setBackgroundColor(资源色)` `M:820b5a1558209908` | after：分割线改用 `tokens.color.divider`（可透明） | 明文 |
| H6 | `Conversation.setStatusInfoGuideBg()V` | 删除 `mStatusInfoGuide`（顶栏状态引导文字）两种背景资源 `M:fbf8c18e0ac3b3dc` | after：换成 card 小背景或透明 | 明文 |
| H7 | `mobileqq.main.api.impl.MainUIHelperApiImpl.updateTitleBar(Frame, RelativeLayout, MainResourceConfig, Z, Z)V`（classes4） | 把 topBarHeight 当作 0，**主页顶栏 titleArea 高度被置 0**，由 Kmeer 自绘头部取代 `M:d5bffcfba9c73355` | **不隐藏**。after：给参数 2（titleArea）换 titleBar 背景（玻璃或透明），系统栏只改颜色 | 明文 |
| H8 | `mobileqq.statustitle.widget.MsgRefreshTipMgr$MsgRefreshTipView.a()V`（classes12） | 删除两个 TextView（字段 d、f）的 `setTextColor(资源色)`，这是顶栏下方的消息刷新/收取提示 `M:17b641531b241327` | after：文字色用 `components.titleBar.textColor` | 类明；DexKit：该类中的无参 void 方法，含字符串 `"0X800C0B0"`、`"dc00898"` |
| H9 | `mobileqq.managers.MsgRefreshTipMgr$MsgRefreshTipView.b()V`（classes4） | 同上的另一实现（e、h 两个 TextView，ColorStateList）`M:804bf765f93d144f` | 同 H8；两个类都 hook，各自允许失败 | 类明；特征同 H8 |
| H10 | `widget.SingleLineTextView.setText(CharSequence)V`（classes） | 方法开头插入 `NTMsgItemTool.setItemText(text, this)`：若此 View 位于会话行（父链有 `qqnt.widget.SwipeMenuLayout`），就把标题或摘要抄给自绘行 `MessageListItem`。父节点类名含 `RecentContactItemRightLayout` 的是摘要；频道行按 tag `pingdao` 区分 `M:adafba4315c1ea5b` | **不镜像重绘**。会话行在 H16/H17 里原地着色。不建议 hook 这个全局高频方法 | 明文 |
| H11 | `SingleLineTextView.setExtendText(String, I)V` | 插入 `setItemExtendText`：type 0/1 的扩展文本（时间等）抄给 `MessageListItem` `M:424128583ea24dd5` | 时间色和时间底色（`listItem.timeColor/timeBackground`）在会话行 bind 后处理【推断：扩展文本有独立颜色入口，需确认】 | 明文 |
| H12 | `mobileqq.widget.AnimationTextView.setText(CharSequence, BufferType)V`（classes4） | 插入 `setNewItemText`：父节点为 `qqnt.chats.view.widget.SummaryLayout` 时，把“发送者:内容”及 @、草稿等前缀抄给 `MessageListItem` `M:fe26a71a407e0c12` | 同 H10；对应 `listItem.contentColor/extraColor` | 明文 |
| H13 | `qqnt.aio.widget.AIOMsgTextView.setText(CharSequence, BufferType)V` | 同 H12，只在 SummaryLayout 内生效 `M:0ceff16a2446366d` | 不需要（气泡文字色在 C6 处理） | 明文 |
| H14 | `mobileqq.quibadge.QUIBadge.setRedNum(I)V`（classes4） | `resetValue()` 之后插入 `setQUIBadge(this, n, true)`：对 `RollingTextView` 角标把 `Red=n` 写进 contentDescription，供自绘行读取 `M:1f9097af73693dcf` | after：按 `listItem.badge.color/textColor` 改角标色。**不要改 contentDescription**（会破坏无障碍朗读） | 明文 |
| H15 | `QUIBadge.setGrayNum(I)V` | 同上，`Gray=n`（免打扰）`M:cc21aed3728e6676` | after：`badge.mutedColor/mutedTextColor` | 明文 |
| H16 | `qqnt.chats.core.itempart.background.a.a(itemdata.j, RecentContactItemHolder)V`（classes4） | **整段置空**。这是会话行的 BackgroundPart：原本调用 `chats.utils.c.c(View, j)` 设行底，`holder.u().q(j.E())`，并遍历注入的 `chats.inject.background.a` 处理器 `M:2ca09ec01e0d1129` | **不置空**。after：取 `holder.u().b()`（行根 RelativeLayout）设 `listItem.card`（InsetDrawable 实现悬浮卡片），`j.E()` 为真时用置顶态【推断：E() 表示置顶】。同时保留 qq.md 的 `itempart.background.b.a(j, View)` 作为兜底 | 全混；DexKit：包 `qqnt.chats.core.itempart.background`，参数为 (`itemdata.j`, `RecentContactItemHolder`)，含字符串 `"BackgroundPart"` |
| H17 | `qqnt.chats.kit.x2k.ChatRecentContactItemLayout.m(Context)qqnt.widget.SwipeMenuLayout`（classes4） | 会话行的纯代码布局，末尾插入 `addMessageListItem(行, ctx)`：行高改为 80dp，内容容器的所有子 View 设 alpha 0 并压到 0.1dp，再追加 80dp 的自绘 `MessageListItem` `M:86d5509fdb719f58` | **不改行高、不隐藏**。after：对返回的 SwipeMenuLayout，给内容容器设卡片背景、给子 TextView 着色、置顶标签装饰。对应 `listItem.*`、`layout.main.listInset` | 类明（x2k 代码布局）；DexKit：该类中返回 `SwipeMenuLayout`、只有一个 Context 参数的方法 |
| H18 | `qqnt.chats.main.func.littleear.j.a(Context, Map)View`（classes4） | 小耳朵（会话列表顶部提示胶囊）的条件性 `setBackgroundResource` 被删；布局 `ciz` 另在胶囊上方加 250dp 空白 `M:72c26ee6c14c901d`、`X:ciz` | after：返回 View 的根 LinearLayout（布局里 id `m51`）换 card 背景；不移位 | 全混；DexKit：字符串 `"MainChatOldEarCreator"`、`"createView"`、`"recentTabNotificationBarTv"` |
| H19 | `qqnt.chats.view.QQChatListTwoLevelHeader.<init>(Context, AttributeSet)`（classes4） | 删除 `addView(z)` 和 `z.setBackgroundResource(…)`，二楼头部不再挂背景层 `M:5c852bab03e38388` | after：字段 `z`（RelativeLayout）背景置空；不删 View | 明文 |
| H20 | `mobileqq.activity.home.chats.biz.MiniAppRefreshPart.Ya(QQChatListTwoLevelHeader)V` | 删除两处 `setBackground(MainResourceConfig.h(ctx))` `M:c185dba95e069c4c` | after：二楼头部及子 View 的背景清空（加入透明化清单） | 类明；DexKit：该类中参数为 `QQChatListTwoLevelHeader` 的 private void 方法 |
| H21 | `mobileqq.activity.recent.DrawerFrame.d(I, I)V`（classes4） | 删除侧滑时对主内容 `w` 和若干子 View 的 `setScaleX/Y`，抽屉打开时主页只平移不缩小 `M:c1407e3fcc805164` | 可选效果 `drawer.scaleMain=false`：after 把 `w` 及其子 View 的 scale 复位为 1 | 类明；DexKit：DrawerFrame 中 (II)V 且调用 `setPivotX` 和 `setScaleX` 的方法 |

### 3.2 聊天页：根、模板、气泡、语音、输入、通知、未读导航（13 个方法 + 1 个 XML 驱动项，全部为视觉相关）

| # | QQ 方法（dex） | Kmeer 改动 | Kmeext 落地 | 定位 |
|---|---|---|---|---|
| C1 | `mobileqq.aio.reserve1.b.onCreateView(mvi.api.help.a)View`（classes5） | 跳过 x2j 分支（`com.tx.x2j.AioReserve1LayoutBinding`），改走 `inflate(0x7f0d0215 = 9p)`，以便用到插了 `NTEditChatView` 的 XML `M:73c98e0841e93b06` | 不需要。可 after 拿返回根（ConstraintLayout，id `mko`），作为 chat 页根交给 PageTracker | 全混；DexKit：引用类型 `AioReserve1LayoutBinding` 的 `onCreateView` |
| C2 | `mobileqq.aio.msglist.holder.template.g.d(Context, ViewGroup, Z)View`（classes5） | 跳过 x2j `AioMsgBubbleTemplateLayoutBinding`，改 inflate `0x7f0d01f0`（93，对方模板，tag `You` + 探针）`M:eb6896c20dbc84cb` | after：给返回的 TemplateLayout 打 Kmeext 私有 tag（peer），**不改 contentDescription**；气泡在 C6 处理 | 全混；DexKit：包 `aio.msglist.holder.template`，签名 (Context, ViewGroup, boolean)View，引用上述 Binding 类型 |
| C3 | `template.l.d(Context, ViewGroup, Z)View` | 同上：`AioSenderBubbleTemplateBinding` → `0x7f0d021c`（9v，自己 `My`）`M:652cb7a277544c38` | 同 C2（self） | 同上 |
| C4 | `template.n.d(Context, ViewGroup, Z)View`（classes4） | 同上：`AioViewMsgListGrayTipsTempleteBinding` → `0x7f0d0241`（ax0，提示 `Tips`，左右 margin 20dp）`M:54ec0e5e0c9dcb7f` | after：灰条提示的文字色和底色用 `chatTips` | 同上 |
| C5 | `mobileqq.aio.notification.newlist.AIONotificationNewVB.handleUIState(MviUIState)V`（classes3） | 跳过 x2j `AioNotificationNewContainerBinding`，改 inflate `0x7f0d0201`（9e，插了 `ChatQunTodo`）`M:b1f149fe734d909b` | AIO 顶部群待办/通知列表：after 把 View `gm7` 的背景（drawable `lr1`）清空；BlurView 见 C13；容器加入 chat 透明化清单 | 明文 |
| C6 | `mobileqq.aio.utils.q.g(Context, AIOMsgItem)AIOBubbleSkinInfo`（classes6） | **默认气泡核心点**：资源气泡 Drawable 换成哨兵（自己 23333、对方 66666）；`AIOBubbleSkinInfo$c` 的文字色 setter（g/h/j/i，原值取自 `Resources.getColor/getColorStateList`）换成 `NTDiyBubble.BubbleTextColor(isSelf)` `M:efdb0f39ba93c71b` | **首选气泡入口**。after：结果是默认气泡（非增值）时，把 `$b.c(Drawable)` 写入的背景替换成 Kmeext BubbleDrawable（可直接改结果对象，或在 hook 期间用线程标志拦截 `$b.c`），把 `$c.h/j` 的 ColorStateList 换成 `bubble.*.textColor`。数据层替换，列表复用天然正确 | 全混；DexKit：返回 `AIOBubbleSkinInfo`、参数 (Context, `AIOMsgItem`)、方法内含字符串 `"MsgElementFilePathExtUtil"`、调用 `AIOBubbleSkinInfo$b.c(Drawable)` |
| C7 | `mobileqq.aio.msglist.holder.component.ptt.AIOPttContentComponent.q3(AIOBubbleSkinInfo)V`（classes4） | 语音气泡：插入 `setDiyVBubble(isSelf)`（哨兵 33333/88888，设在父 View 上）和 `BubbleTextColor` `M:4ceb668118837d3d` | after：语音内容容器（`uo1.m.d` 的父）设 bubble Drawable，时长文字和声纹着色 | 类明；DexKit：该类中参数为 `AIOBubbleSkinInfo` 的 void 方法，含字符串 `"updateSkinBubbleInfo voicePrintDrawable:"` |
| C8 | `AIOPttContentComponent.g3(Z)V` | 删除语音转文字区域（`SelectableLinearLayout`，`uo1.n.b`）的 `setBackground` `M:a334efeb5b7c8811` | after：转文字区背景与气泡一致或透明 | 类明；DexKit：含字符串 `"call translatePtt2Text msgId:"` 的 (Z)V |
| C9 | `aio.part.root.panel.mvx.widget.PanelContainer.onMeasure(I, I)V`（classes6，注意包名是 `com.tencent.aio`） | 每次 measure 开头调用 `AddEditChatHistory`：仅当 Context 是 `MultiForwardActivity`（合并转发记录页）时，在父容器 index 0 插入白底 + `QzsBG` 二级页背景（检查 index 0 去重）`M:68e33859f23fd19c` | 不 hook onMeasure（热路径）。用 Activity 生命周期识别 `MultiForwardActivity`，由 WindowDecorator 铺 `surfaces.secondary` 背景 | 明文 |
| C10 | `qqnt.aio.at.a.l(Context, String, String, String, String, EditText, I, Z, Z)SpannableString`（classes6） | 输入框 @ 提及：取 `EditText.getPaint()` 后插入 `AddInputBarTokenResUtil(paint)`，按 HSV 调整画笔色：V>0.8 时 S+0.25、V+0.06；V<0.2 时 S+0.15、V+0.15；其余 S+0.1、V+0.2；alpha<200 时 +40。主题设了 `chat_edit_at_text_color` 则直接用该色 `M:057c64fb05b68718` | after：改返回 span 的颜色。建议新增 `inputField.mentionColor`（缺省按同样的 HSV 规则从主色派生） | 全混；DexKit：包 `qqnt.aio.at`，静态，返回 `SpannableString`，参数含 EditText 和两个 boolean，字符串 `"##"` |
| C11 | `mobileqq.aio.reserve1.navigation.view.AioNavAnimView.L(AIONavCorrelation, String, Object)V`（classes9） | 方法开头插入 `ChatMsgItemTips.getUnMsgTipsString(view, text)`：把 QQ 的未读跳转气泡设为 alpha 0，文字写进 contentDescription，供自绘 `ChatBottomTipsView` 使用 `M:512de97ec114fa16` | **不隐藏**。after：给 `AioNavAnimView` 设 `chatTips.unread/newMessage` 背景、文字色和 `icons chatTips.*` | 类明；按签名在明文类内定位 |
| C12 | `AioNavAnimView.x(String)V` | 同上 `M:a7f749a9a362edfe` | 同 C11 | 类明 |
| C13 | `mobileqq.aio.notification.background.AIONotificationBlurView.onDraw(Canvas)V`（classes8） | **置空**：不再画宿主模糊（XML 9e 里该 View 另设 alpha 0）`M:e2c88ee00c193d85` | 符合 ENGINE §4.1“停用宿主自带模糊”：Kmeext 玻璃启用时 before 跳过（返回 null），关闭时放行 | 明文 |
| C14 | （XML 驱动，无 QQ 方法）`NTEditChatView` 探针 | 首帧沿父链找 `com.tencent.aio.part.fitwindow.vb.FitSystemWindowVB$onCreateView$1`，在其父容器 index 1 插入 `ChatBG`。把原内容重新挂到“`ChatMarginTop` + RelativeLayout”下；隐藏原标题栏和输入栏，换成自绘的 `C1942`/`C1950`（**把 `AIOEditText` 和发送按钮挪进自绘栏**）；`AIORefreshLayout` 外包 `FadingEdgeLayout`。按 `chat_bar_font_color`（"1" 与其他值）切换系统栏图标深浅 `K:View/Chat/NTEditChatView` | Kmeext：chat 背景层插在 `FitSystemWindowVB$onCreateView$1` 的父容器最底层；透明化与着色清单见第 5.2 节；**不挪动输入框** | 类名为明文的 Kotlin 匿名类，`$1` 序号可能变，配合 `getClass().getName().startsWith("…FitSystemWindowVB")` |

### 3.3 联系人（11 项，全部为视觉相关）

| # | QQ 方法（dex） | Kmeer 改动 | Kmeext 落地 | 定位 |
|---|---|---|---|---|
| L1 | `mobileqq.activity.contacts.troop.ContactsTroopAdapter.configHeaderView(View, I)V`（classes24） | 删除分组头背景 `M:b2201791dbe0f452` | after：设 `contacts` 分组头背景或透明 | 明文 |
| L2 | `ContactsTroopAdapter.d(ContactsTroopAdapter, I)V`（synthetic） | 删除 `setBackgroundResource(QUITokenResUtil.getDrawableId(…))` `M:2c978cf1deee02ba` | 不单独 hook（synthetic 名不稳），由 L4 覆盖 | 类明 |
| L3 | `ContactsTroopAdapter.getChildView(I, I, Z, View, ViewGroup)View` | 删除群条目内 ImageView（holder 字段 `a.v`、`a.t`）共 9 处背景（含 GradientDrawable 底色）`M:eb42c0cb86b4342b` | after：行背景用 `components.contacts` 卡片；图标底色按主题需要清空 | 明文 |
| L4 | `ContactsTroopAdapter.getGroupView(I, Z, View, ViewGroup)View` | 删除组头两处背景 `M:c7157ac9fbf5486e` | after 同 L1 | 明文 |
| L5 | `mobileqq.friend.group.GroupListFriend.a(I, I, View, ViewGroup, OnClickListener)View`（classes7） | 删除好友行两处 `setBackground(IThemeResHelper.getFillLightPrimaryDrawable())`，并把一处 `getSimpleUISwitch()` 强制为真（走简洁样式）`M:106649357e67ecbc` | after：好友行背景用卡片 inset；**不强制简洁模式** | 类明；按签名定位 |
| L6 | `mobileqq.friend.group.GroupListAdapter.configHeaderView(View, I)V`（classes8） | 删除背景 `M:4049f1b53a4aca5b` | after 同 L1 | 明文 |
| L7 | `GroupListAdapter.getGroupView(I, Z, View, ViewGroup)View` | 删除背景 `M:78034bfa058a34b9` | after 同 L1 | 明文 |
| L8 | `mobileqq.activity.contacts.base.ContactsViewController.h0(I)V`（classes9） | 删除容器 `setBackground(getFillLightPrimaryStaticDrawable())` 和字段 `x` View 的 `setBackgroundColor` `M:fcd3d54981a6b968` | after：清空两处背景（透明化清单） | 类明；DexKit：该类中 (I)V 且调用 `IThemeResHelper.getFillLightPrimaryStaticDrawable` |
| L9 | `mobileqq.friend.contact.ContactsFragment.Ve()V`（classes9） | 删除根容器（`MainResourceConfig.h`）、字段 `A` ViewGroup、头部 ImageView 共 5 处背景 `M:550c27a70ea83754` | after：清空并上背景锁 | 类明；DexKit：字符串 `"handleSuperThemeBg return, mLlRoot = null"` |
| L10 | `ContactsFragment.ef(I)V` | 删除 3 处 `getFillLightPrimaryDrawable` 背景 `M:c867a4a129de434a` | after 同上 | 类明；DexKit：字符串 `"-contacts-"` |
| L11 | `ContactsFragment.onPostThemeChanged(I)V` | 删除字段 G、H 两个 View 的 `setBackground` `M:18e58b3dbfba0f6a` | after 同上 | 明文 |

### 3.4 侧栏

侧栏没有视觉相关的方法补丁，只有 H21（缩放）和第 3.6 节 N10（`DrawerApiImpl` 强制抽屉模式）。主体在布局 `fzc`：Kmeer 追加一个全屏白底的 `NTSideBar`，把 QQ 侧栏整个盖住（第 3.7 节）。

### 3.5 启动页（1 项，视觉相关）

| # | QQ 方法（dex） | Kmeer 改动 | Kmeext 落地 | 定位 |
|---|---|---|---|---|
| S1 | `mobileqq.splashad.SplashWidget.a()ImageView`（classes3） | `mLogoImage` 已初始化时，返回前把 `SplashBG`（白底 + 启动图 `splash_main_bg`，同时按屏宽设定资源档位，见 6.5）`addView` 到 SplashWidget 自身。**每次调用都会再加一层，没有去重**【推断：可能重复叠加】`M:d0c2ef6bbf074ba2` | `surfaces.splash`：由 PageTracker 识别闪屏和登录 Fragment，WindowDecorator 插一次背景；如要挂在 SplashWidget 上，需做幂等检查 | 类明；DexKit：SplashWidget 中返回 ImageView、含字符串 `"mLogoImage"` 的方法 |

### 3.6 不采纳（36 项 + 1 处类声明）

| # | QQ 方法 | Kmeer 改动 | 不采纳原因 |
|---|---|---|---|
| N1 | `mobileqq.app.FontSettingManager.getFontLevelFromProperties(Context)F` | 去掉字号上下限钳制 `M:a95194657ae4a8a5` | 改宿主字号逻辑，与主题无关 |
| N2 | `FontSettingManager.isScaleValueRight(F)Z` | 恒 true `M:b086490a514ed4ee` | 同上 |
| N3 | `mobileqq.simpleui.SimpleUIUtil.isNowElderMode()Z` | 恒 false `M:cffb6e2c252cd169` | 全局改写模式判定；Kmeext 应识别并适配，不应伪装 |
| N4 | `SimpleUIUtil.isNowSimpleMode()Z` | 恒 false `M:cf7cdd87563361dd` | 同上（qq.md：简洁模式作为适配器变体处理） |
| N5 | `SimpleUIUtil.isSimpleWhiteUi()Z` | 恒 false `M:759541723eb5e79b` | 同上 |
| N6 | `mobileqq.vas.theme.api.ThemeLocator.getThemeId()String` | 恒 `"1000"`（默认主题）`M:7492576c94e44216` | 伪造主题 ID 会改变 QQ 全局行为；Kmeext 以真实主题 ID 判定深浅色并提示冲突 |
| N7 | `mobileqq.channel.ChannelReport.eventReport(ArrayList)V` | 删除上报发送 `M:135bc70b1c6af84d` | 上报屏蔽，非视觉 |
| N8 | `mobileqq.statistics.QQBeaconReport.setBeaconPrivacyInfo()V` | 置空 `M:9a30e061f5463721` | 隐私与上报，非视觉 |
| N9 | `qqnt.aio.helper.AddFriendNtHelper.p(AddFriendNtHelper)V` | 置空（陌生人 AIO 的加好友/屏蔽条）`M:8c1aa63303e56736` | 功能裁剪 |
| N10 | `mobileqq.api.impl.DrawerApiImpl.needUsedSettingMeTab()Z` | 恒 false，强制用侧滑抽屉而不是“设置我”Tab `M:dbeb24f843b46d3f` | 改宿主结构；Kmeext 两种形态都要识别 |
| N11 | `mobileqq.springhb.interactive.ui.InteractivePopPagView$show$1.invoke(PAGView)V` | 置空（春节红包 PAG 弹层）`M:01f826490b29b2cd` | 功能裁剪 |
| N12 | `mobileqq.ai.avatar.api.impl.AIAvatarSwitchApiImpl.isQQShowEnableForAIO(J, I, J)Z` | 恒 false（AIO 内 QQ 秀） `M:01f0da2853b14db6` | 功能裁剪 |
| N13 | `mobileqq.aio.notification.base.AIONotificationVBFactory.create()` | 恒返回新版 `AIONotificationNewVB` `M:c0b49da361e0bdfc` | 只为让 C5 生效的结构改写；Kmeext 两版都处理 |
| N14 | `mobileqq.leba.business.plugins.LebaPluginQzone.s()RedTypeInfo` | 插入 `QZoneMsg.getQZoneUnMsg(n)`，把空间未读数转给自绘底栏 `M:2c8cb831da16f0b7` | Kmeext 保留 QQ 原底栏，不需要 |
| N15 | `mobileqq.util.al.c()Z` | 恒 true（新版 Tab 布局开关，含字符串 `tab_layout_9065_116522266`）`M:b4135720ba0ddd0f` | 改宿主结构；**Kmeext 要同时适配新旧两版主框架**（第 4 节） |
| N16 | `qqnt.aio.flashpic.FlashPicActivity.initView()V` | 倒计时常量改为 −4500 `M:a3073f12b5959690` | 闪照隐私 |
| N17 | `FlashPicActivity.initWindow()V` | 去掉 FULLSCREEN 和 `FLAG_SECURE`（允许截屏）`M:7b73dd305e8831bb` | 闪照隐私 |
| N18 | `FlashPicActivity.setHasRead()V` | 置空（不标记已读）`M:2ab8fdeef7f7a717` | 闪照隐私 |
| N19 | `MsgListUtil.b(MsgListUtil, MsgRecord, Z)AIOMsgItem` | 插入 `AntiRevoke.processRecord` `M:020588bdb2b0e60c` | 防撤回，消息处理 |
| N20 | `MsgListUtil.f(List, Context, Function1)List` | 插入 `AntiRevoke.processRecords/appendBlockedTips` `M:7a3dbca8263db4f3` | 防撤回 |
| N21 | `com.qqnt.widget.smartrefreshlayout.header.TwoLevelHeader.onMoving(Z, F, I, I, I)V` | 不再进入“释放进入二楼”状态 `M:fa0f830a1c3a9744` | 功能裁剪（下拉小程序）；视觉部分见 H19/H20 |
| N22 | `MiniAppRefreshPart.onInitView(View)V` | topBarHeight 当作 0 `M:f3e99e06e2623c5b` | 配合隐藏顶栏的布局偏移 |
| N23 | `mobileqq.activity.home.chats.biz.h.b(F, I)V` | 置空（二楼下拉时顶栏、模糊层、Tab 联动） `M:a54116faab1a599e` | 功能裁剪 |
| N24 | `mobileqq.activity.home.chats.biz.l.<clinit>` | 两个尺寸常量（60dp、122dp）改为 0 `M:1b3362c1ae7e9831` | 功能裁剪（二楼） |
| N25 | `mobileqq.aio.input.fullscreen.entry.FullScreenBtnVBDelegate$mFullScreenBtnBinding$2.invoke()` | 返回 null（去掉全屏输入按钮） `M:e669710b36df14bf` | 功能裁剪 |
| N26 | `mobileqq.aio.zhitu.d.handleUIState(MviUIState)V` | 置空（输入框右侧推荐按钮） `M:0752f3a982894a43` | 功能裁剪 |
| N27 | `qqnt.aio.shortcutbar.c.<init>()` | 面板图标里 `AIO_PANEL_FILTER_VIDEO` 换成 `AIO_PANEL_HONGBAO` `M:868a7cd897776364` | 改功能入口顺序 |
| N28 | `tinker.loader.app.TinkerApplication.getTinkerFlags()I` | 恒 0（关热补丁） `M:e2f368bbd321b32f` | 加载器层；Kmeext 反而必须兼容热补丁 |
| N29 | `mobileqq.aio.msglist.BaseMsgRepo.f0(…)V` | 插入 `AntiRevoke.appendLiveBlockedTips` `M:d4593f446c4b9c43` | 防撤回 |
| N30 | `mobileqq.aio.msglist.holder.component.graptips.revoke.i.b(…)SpannableStringBuilder` | 插入 `AntiRevoke.decorateRevokeText` `M:e3a98d78138a6a27` | 防撤回 |
| N31 | `mobileqq.vas.ap.a(AIOMsgItem)V`（`VasAIODataProcessor`） | 一处把简洁模式判定强制为真，跳过增值装扮数据（彩色昵称、铭牌、挂件等） `M:df398fc670bb6eb5` | 改增值数据处理，影响他人装扮显示；Kmeext 在 Styler 层覆盖颜色即可 |
| N32 | `mobileqq.activity.aio.helper.TroopAppShortcutBarHelper.k()V` | 置空（群应用快捷栏） `M:299677f2198729cc` | 功能裁剪 |
| N33 | `mobileqq.troop.shortcut.aio.TroopShortcutVB.z()Z` | 恒 false（群快捷栏不显示） `M:717a9bdc3a538ff3` | 功能裁剪，改可见性 |
| N34 | `biz.qui.noticebar.QUINoticeBarManager.f(View)Z` | 恒 false `M:d0afc56021ab86bc` | 隐藏提示条，可能遮蔽网络异常等重要提示 |
| N35 | `mobileqq.activity.contacts.base.tabs.a.a()V` | 删除 8 处 Tab 添加，联系人页只剩“分组”“群聊” `M:dfb3d96b6da9657d` | 功能裁剪 |
| N36 | `mv.c.<init>(Context, lv.a)` | `VQUINoticeBarLayout` 高度 48dp 改为 0 `M:8e0b96f8eccd0f4b` | 同 N34 |
| — | `TinkerApplication` 父类改为 `r.k.app` | 签名绕过加载器 | 二次打包专用 |

### 3.7 21 份资源 XML（20 个布局 + 1 个颜色）与 Manifest

“锚点”列写 QQ 原布局里的容器（资源 id 名 / 类名）；“Kmeext 做法”一律不改布局。

| 布局（资源 ID，根类） | 区域 | Kmeer 改动 | 锚点 | Kmeext 做法 |
|---|---|---|---|---|
| `ej4`（0x7f0d0f3e，`mobileqq.tab.TabFrameLayout` `33u`） | 主框架（新版 Tab） | 在 `DragFrameLayout`（`b9o`）最底层插入 `NTHomeBG`；`ViewPager2`（`34n`）外包竖向 LinearLayout，上方放 `HomeMarginTop`；`QQBlurViewWrapper`（`kmr`）改为 0 宽、0.1dp 高、alpha 0；`QQTabLayout`（`33s`）改为 0px；`include ati`（`e3u`，头像区）改为 0 宽、alpha 0；顶层追加 `NTHomeView`（全屏控制器：按类名找 QQTabLayout、ViewPager2、ClipSkinnableRecycleView、TitleAreaHeadLayout，按 Tab 文字“消息/频道/联系人”找 Tab 项，主题轮换）、`HomeBottomView`（自绘底栏和弹出菜单）、`getViewLists`（隐藏的“导出布局树”调试按钮，把 View 树写进外部存储的 `LayoutLog.txt`） `X:ej4` | `DragFrameLayout`、`ViewPager2`、`QQBlurViewWrapper`、`QQTabLayout`（背景 `skin_bottom_bar_background_theme_version2`） | 背景层插在 `DragFrameLayout` 的 index 0（或内容根最底层）。`headerHeight` 改成会话 RecyclerView 的顶部 padding + `clipToPadding=false`。`QQBlurViewWrapper` 不改尺寸，停用模糊绘制。`QQTabLayout` 背景换成 `tabBar` 材质。“导出布局树”可放进 Kmeext 管理器的诊断功能 |
| `ej8`（0x7f0d0f42，ConstraintLayout） | 平板/折叠屏分栏主框架 | 外包一层 ConstraintLayout，追加 `getViewLists` `X:ej8` | 左 `FragmentContainerView`（`r3f`，权重 0.3），右 `FragmentContainerView`（`r3e`、`r3c`，0.7），右侧占位 FrameLayout `r3d`（背景 `qui_common_bg_splash`，中间是 200×96dp 的 `qui_splash_bg`） | PageRules 单列分栏态；右侧占位背景透明化 |
| `ati`（0x7f0d1849，`mobileqq.activity.home.view.TitleAreaHeadLayout`） | 主页左上头像 | 根与 `QQProAvatarView`（`conversation_head`）alpha 0 `X:ati` | 同左 | 不隐藏；`AvatarStyler` + `icons titleBar.avatarFrame` |
| `cne`（0x7f0d044e，FrameLayout `19j`） | 会话列表容器 | `HongBaoSmartRefreshLayout`（`17o`）+ `ClipSkinnableRecycleView`（`oaz`）外面依次套 `NTHomeCutListView`（可折叠，高 = cut_size×80dp+5dp）、`FadingEdgeLayout`、RelativeLayout `X:cne` | `ClipSkinnableRecycleView` | 不包裹。渐隐用 OverlayLayer 画蒙版，或用 RecyclerView 自带的 fading edge；`listInset` 用 RecyclerView 的 padding 实现 |
| `e5j`（0x7f0d0cf4，`qqnt.widget.SwipeMenuLayout` `oao`） | 频道（guild）会话行（XML 版） | 行高 80dp；背景 ImageView（`plv`）、`RecentContactItemRightLayout`（`iag`）、头像容器（`a32`）设 alpha 0；追加 tag 为 `pingdao` 的 `MessageListItem` `X:e5j` | `aua`（内容 RelativeLayout） | 同 H17 原地着色，不改行高 |
| `ciz`（0x7f0d0360，LinearLayout `m51`） | 小耳朵胶囊 | 外包竖向 LinearLayout，顶部加 1×250dp 空 View `X:ciz` | `m51`（背景 `b72`） | 不移位；换 card 背景（H18） |
| `cmq`（0x7f0d041f，FrameLayout） | 联系人页 | 标题区（`j2c`）与 `CommonRefreshLayout`（`j8z`）之间插入 `LxrView` 占位（50dp + 状态栏 + 模块值）；头部背景图 ImageView（`b8c`）改为 0px、alpha 0；`HeaderScrollView`（`b8a`）顶部插自绘 `LxrTopCard`（“新朋友/群通知”卡片）；原入口 `include`（`b7z` → 布局 `cmw`）改为 0px、alpha 0；Tab 条容器（`x99`，内含 `QUIPageTabBar` `ixv`）高度改为 0；`ContactsViewPager`（`b8d`）去背景，并外包 `FadingEdgeLayout`（tag `Home`，paddingBottom 50dp） `X:cmq` | `b8c`、`b8d`、`x99`、`cmw` 内的条目 | 透明化 `b8c`、`b8d`、`x99` 的背景；`contacts.topCard` 用 Drawable 换掉 `cmw` 条目背景；不隐藏 Tab |
| `cms`（0x7f0d0426，RelativeLayout `group_item_layout`） | 联系人分组头 | 去背景，左右 padding 20dp，加 `LxrGroupItem`（0dp；去父背景、设 padding 和 `group_name` 文字色，`lxr_item_textcolor` 缺省 `#FF444444`） `X:cms` | `group_item_layout`、`group_name` | L1/L4/L7 的 after 里设背景和文字色 |
| `cmv`（0x7f0d042e，`mobileqq.activity.contacts.friend.FriendItemLayout` `qn5`） | 好友行 | 去背景，高 80dp，左右 padding 15/30，加 `LxrItem`（按模块铺卡片背景，左缩进 15dp），头像和文字整体右移 20dp、下移 10dp `X:cmv` | `qn5` | 行背景用 InsetDrawable 做卡片效果，不改高度和边距 |
| `h93`（0x7f0d257b，RelativeLayout） | 群/讨论组行 | 同上（80dp、`LxrItem`，头像 marginLeft 32dp） `X:h93` | 根 | 同上 |
| `h92`（0x7f0d2579，RelativeLayout `jzn`，56dp） | “展示最近不活跃的群”行 | 去背景，文字（`cj4`）颜色写死 `#FFF57882` 并水平居中 `X:h92` | `jzn`、`cj4` | 文字色用 `tokens.color.link`；不改对齐 |
| `fzc`（0x7f0d1ada，RelativeLayout） | 侧栏（QQSettingMe V3 根） | 末尾追加全屏白底 `NTSideBar`（内含自绘侧栏 `C2006`），**整个盖住原侧栏**；运行时递归找 `mobileqq.activity.aio.drawer.DrawerOnlineStatusView` 借用在线状态，另开线程每 500ms 轮询 `X:fzc`、`K:View/Side/NTSideBar` | 根 RelativeLayout、`QQSettingMeFloatingViewV3`、底部渐变 View（背景 0x7f083e49） | drawer 背景层插在根的 index 0；透明化两层全屏 FrameLayout、底部渐变 View 和 `QQSettingMeFloatingViewV3` 的背景；`drawerPanel.*` 着色 |
| `9p`（0x7f0d0215，ConstraintLayout `mko`） | AIO 根 | 末尾加 `NTEditChatView`（全宽，高 0.1dp），作用见 C14 `X:9p` | `mko` 及其父链上的 `FitSystemWindowVB$onCreateView$1` | 见 C14 和第 5.2 节 |
| `93`（0x7f0d01f0）/ `9v`（0x7f0d021c）/ `ax0`（0x7f0d0241），根 `qqnt.aio.holder.template.TemplateLayout` | 对方/自己/提示消息模板 | 根加 tag 和 contentDescription（`You`/`My`/`Tips`），末尾加 0.1dp 的 `NTAddBubbleObserver`；`ax0` 加左右 margin 20dp `X:93`、`X:9v`、`X:ax0` | `BubbleLayoutCompatPress`（`p2q`/`wgn`）、头像容器 | 不需要标记；在 C6 数据层换气泡。注意 Kmeer 改 contentDescription 会影响无障碍 |
| `9e`（0x7f0d0201，FrameLayout） | AIO 群待办/通知列表 | View（`gm7`）去背景 `lr1`；加 `ChatQunTodo`（按模块设父 padding，例如 flower 15/15/15/0、sweet 15/80/15/0、ling 10/85/10/0）；`AIONotificationBlurView`（`nev`）alpha 0 `X:9e` | `gm7`、`AIONotificationScrollLayout`（`mk8`） | 透明化 `gm7`；按 C13 停用模糊；不改 padding |
| `aj`（0x7f0d0079，FrameLayout `ckj`） | 通用 Fragment 容器 | 加 `NTQzsEditView` 探针：post 之后遍历页面，若有 contentDescription 含“群助手设置”的 ImageView，就判定为群助手页，插入 `QzsView`（二级页背景和列表样式），并关闭 RecyclerView 滚动条 `X:aj`、`K:View/Qzs/NTQzsEditView` | `ckj` | PageRules：同一特征映射到 `secondary` |
| `cm5`（0x7f0d03fe，`mobileqq.widget.CommonLoadingView` `b5t`） | 加载占位 | 去背景 `qui_common_bg_bottom_standard_bg` `X:cm5` | `b5t` | 加入透明化清单 |
| `fnk`（0x7f0d17e6，`qqnt.aio.audiopanel.AudioPanel`） | 语音面板 | 录音转文字过渡层 RelativeLayout（`mxt`，含 `PttTextTransitionAnim`）alpha 0 `X:fnk` | `mxt` | 不隐藏；面板背景按 `morePanel` 处理 |
| 颜色 `qui_common_border_light`（0x7f0612cb） | 全局 QUI 细边框 | `#0D000000` → `#00000000` `comparison/overlay/xml/readable-diff/r/l/qui_common_border_light.diff.txt` | — | ColorMapper：该资源名映射到 `tokens.color.divider`（主题可设透明） |
| AndroidManifest | — | +权限 +8 个 Activity，删除 6 处注释 | — | 不适用（管理器是独立 APK） |

### 3.8 Kmeer 运行时按类名识别的 QQ 控件（9.3.70 明文）【核实】

这些名字可直接用于 Kmeext 的 PageRules、TransparencySpec 和 `rules.json`。

- **主页**：
  - `mobileqq.tab.TabFrameLayout`、`mobileqq.activity.recent.cur.DragFrameLayout`、`androidx.viewpager2.widget.ViewPager2`、`mobileqq.widget.QQTabLayout`、`mobileqq.widget.QQTabHost`
  - `mobileqq.springhb.widget.HongBaoSmartRefreshLayout`、`qqnt.chats.view.ClipSkinnableRecycleView`、`mobileqq.activity.home.view.TitleAreaHeadLayout`
  - Tab 文字是 `biz.qui.blend.QUIBlendTextView`，文本为“消息/频道/联系人”，其父 View 即 Tab 项
  - 会话行：`qqnt.widget.SwipeMenuLayout`、`qqnt.chats.core.adapter.holder.RecentContactItemRightLayout`、`qqnt.chats.view.widget.SummaryLayout`、`qqnt.chats.view.RollingTextView`（角标）、`qqnt.classadapter.SingleLineTextView`
  - 来源：`K:View/Home/NTHomeView`、`K:Assist/NTMsgItemTool`、`code/java/p156/C1967.java`
- **聊天**：
  - `com.tencent.aio.part.fitwindow.vb.FitSystemWindowVB$onCreateView$1`（根）、`mobileqq.aio.widget.AIOTitleRelativeLayout`（标题栏）、`com.tencent.aio.widget.bounce.AIORefreshLayout`（消息列表容器）
  - `mobileqq.aio.input.edit.AIOEditText`、`mobileqq.aio.input.AIOInputSendBtn`、`qqnt.aio.shortcutbar.PanelIconLinearLayout`（输入栏图标行；子 View contentDescription 为“文件”时是我的电脑，为“表情”时是临时会话，其余是群聊；子 View 不是 ImageView 时是好友）
  - `com.tencent.input.base.panelcontainer.PanelFrameLayout`（面板区）、`qui.quiblurview.QQBlurViewWrapper`（Kmeer 直接 GONE）
  - 遍历时跳过 `mobileqq.guild.feed.widget.GuildBlockContainer` 和 `mobileqq.widget.AppShortcutBarScrollView`
  - 标题栏内部：`mobileqq.onlinestatus.music.OnlineStatusLyricView`（其父为状态区）、contentDescription 含“返回消息”的 TextView（返回键）、contentDescription 为“聊天设置”的 `mobileqq.aio.widget.RedDotImageView`
  - 面板树里凡是背景为 `com.tencent.theme.SkinnableBitmapDrawable` 或 ColorDrawable 的都被清空；`mobileqq.activity.aio.audiopanel.PttTextTransitionAnim` 的父 View 设 alpha 0
  - 来源：`K:View/Chat/NTEditChatView`
- **气泡**：`qqnt.aio.holder.template.BubbleLayoutCompatPress`、`qqnt.aio.widget.AIOMsgTextView`、`mobileqq.qqui.widget.AIONickTextView`、类名含 `AvatarContainer` 的头像容器（`K:p155/C1945`）。
- **侧栏**：`mobileqq.activity.aio.drawer.DrawerOnlineStatusView`。**群助手**：`biz.qui.quisecnavbar.QUISecNavBar`。

---

## 4. 与 `docs/research/qq.md` 的对照

| 主题 | qq.md（9.3.85/9.3.75 资料） | 本表（9.3.70） | 结论 |
|---|---|---|---|
| 主框架与底栏 | `QQTabHost`/`QQTabWidget`/`TabDragAnimationView` + `QQBlurViewWrapper` | 新版是 `TabFrameLayout` + `ViewPager2` + `QQTabLayout`，由 `util.al.c()`（远端开关 `tab_layout_9065_116522266`）决定新旧，Kmeer 强制新版（N15） | **互补**：适配器同时识别 QQTabHost（旧版）和 QQTabLayout（新版），底栏 Styler 两套都做 |
| 页底 | `ListViewBackgroundView.H(F)` | 同一类（`mobileqq.activity.home.view.ListViewBackgroundView`）的方法在 9.3.70 叫 `J(F)`，是接口 `guild.api.IGuildLayoutApi$d` 的实现；Kmeer 不 hook 它，而是在 Conversation 里删除对 `mListViewBackground` 的设置（H2/H3） | **名字随版本变**：DexKit 特征用“该类中参数为 float 的 void 方法 + 字符串 `"set bg_texture_theme_version2"`”（`base-apk/java/classes4/com/tencent/mobileqq/activity/home/view/ListViewBackgroundView.java`） |
| 会话行颜色 | `ChatsColorCache.m(Context,int)` | 9.3.70 同名同签名 | 一致，可写死后用 DexKit 校验 |
| 会话行背景 | `itempart.background.b.a(itemdata.j, View)` | 9.3.70 中 `b` 继承 `qqnt.chats.inject.background.a`，签名相同；Kmeer 置空的是上层 BackgroundPart `background.a.a(j, RecentContactItemHolder)`（H16） | **互补**：H16 after 统一设置，`b.a` 兜底 |
| AIO 结构 | “9.3.x NT AIO 宿主 Activity/Fragment 未知” | 根 View 为 `FitSystemWindowVB$onCreateView$1`，根布局由 `aio.reserve1.b.onCreateView` 生成，模板走 x2j（第 3.8 节） | 填补了 qq.md 的空白；宿主 Activity 名仍待真机确认 |
| 气泡 | `AIOBubbleMsgItemVB.handleUIState` 之后换 Drawable | `aio.utils.q.g` 生成 `AIOBubbleSkinInfo`（默认气泡），语音单独走 `q3` | **互补**：C6 作主入口（数据层），`handleUIState` 处理增值气泡和兜底 |
| 气泡文字色 | `BubbleTextColorManagerImpl.calculateTextColor(II)I`（按背景自动计算） | Kmeer 改的是 `AIOBubbleSkinInfo$c` 的文字色字段 | 两处都接管【推断：calculateTextColor 用于增值或背景自适应场景，C6 用于默认气泡】 |
| 输入栏 | `InputBarTokenResUtil`（类名） | Kmeer 的 `AddInputBarTokenResUtil` 只是方法名，实际 hook 的是 `qqnt.aio.at.a.l`（@ 提及颜色，C10）；输入栏整体被自绘取代 | 输入栏着色仍按 qq.md 走 token；@ 色新增 C10 |
| 侧栏 | `QQSettingMeView`；“V9 版为 `mobileqq.ab`” | 9.3.70 中 `mobileqq.ab` 只是一个合成的点击监听类（日志标签 `QQSettingMeViewV3`），不是侧栏 View；侧栏根是布局 `fzc`（含 `QQSettingMeFloatingViewV3`） | **qq.md 这一条至少在 9.3.70 不成立，需复核**：改用 `QQSettingMeFloatingViewV3` 和 `fzc` 根容器定位 |
| 宿主模糊 | 要停用 `QQBlurViewWrapper` | Kmeer 停用了主页底栏（`kmr`）、AIO 内的 `QQBlurViewWrapper` 和 `AIONotificationBlurView`（C13） | 一致，补充一个停用点 |
| 皮肤引擎 | 走 SkinEngine/QUI token 出口 | Kmeer 完全不碰 SkinEngine，靠删除 `setBackground*` 加自绘 | Kmeext 走颜色出口更通用；本表的删背景点作为“需要上背景锁的位置” |
| 夜间与简洁 | 按主题 ID 判断；简洁模式作为变体 | Kmeer 把两者都伪装成默认值（N3–N6） | Kmeext 不伪装，按 qq.md 处理 |

**版本差异提示**：

- versionCode：9.3.70 = 16410（`base-apk/decoded/apktool.yml`）；qqmoremd 标注 9.3.85 = 16920。按 QAuxiliary“每个小版本约 +170”的规律，16410 → 16580（9.3.75）→ 16750 → 16920（9.3.85），因此 ModernQQ 写的“9.3.75（16920）”有误，这一推断得到旁证。
- 三个版本之间，类名基本稳定，混淆方法名会变（`J`→`H`）。模板类、`aio.utils.q`、`background.a` 这类单字母类必须用 DexKit 定位，**不能写版本分支**。

---

## 5. 建议

### 5.1 QQ 适配器 finder 清单草案

finder 规则沿用 ENGINE §5：结构特征优先，未命中和多重命中都算失败，每个功能单独失败。

| key | 目标 | 特征 | 失败影响 |
|---|---|---|---|
| `qq.bubble.skinInfo` | `aio.utils.q.g(Context, AIOMsgItem)` | 返回 `AIOBubbleSkinInfo`；参数 (Context, `AIOMsgItem`)；含字符串 `"MsgElementFilePathExtUtil"`；调用 `AIOBubbleSkinInfo$b.c` | 允许失败，退回 `AIOBubbleMsgItemVB.handleUIState` |
| `qq.bubble.ptt` | `AIOPttContentComponent.q3` | 声明类明文；参数 `AIOBubbleSkinInfo`；字符串 `"updateSkinBubbleInfo voicePrintDrawable:"` | 允许失败（语音气泡保持原样） |
| `qq.bubble.pttText` | `AIOPttContentComponent.g3` | (Z)V；字符串 `"call translatePtt2Text msgId:"` | 允许失败 |
| `qq.bubble.textColor` | `vas.bubble.impl.BubbleTextColorManagerImpl.calculateTextColor` | 明文 | 允许失败 |
| `qq.aio.templatePeer/Self/Tips` | `template.g/l/n.d` | 包 `aio.msglist.holder.template`；(Context, ViewGroup, boolean)View；分别引用 `AioMsgBubbleTemplateLayoutBinding`、`AioSenderBubbleTemplateBinding`、`AioViewMsgListGrayTipsTempleteBinding` | 允许失败（只影响模板标记） |
| `qq.aio.root` | `aio.reserve1.b.onCreateView` | 引用 `AioReserve1LayoutBinding` | 允许失败，退回按类名 `FitSystemWindowVB` 找根 |
| `qq.aio.mention` | `qqnt.aio.at.a.l` | 包 `qqnt.aio.at`；静态；返回 SpannableString；参数含 EditText 和两个 boolean | 允许失败 |
| `qq.aio.navTips` | `AioNavAnimView.L`、`.x` | 明文类，按签名 | 允许失败 |
| `qq.aio.notifyBlur` | `AIONotificationBlurView.onDraw` | 明文 | 允许失败 |
| `qq.main.listBg` | `ListViewBackgroundView` 的 (F)V | 字符串 `"set bg_texture_theme_version2"` | **不允许失败**（主页透明化依赖它，失败则 main 退回覆盖模式） |
| `qq.main.convBg` | `Conversation.handleSuperThemeBg/onPostThemeChanged/clearStatusBarBg/setStatusInfoGuideBg` | 明文 | 允许失败（有背景锁兜底） |
| `qq.main.titleBar` | `MainUIHelperApiImpl.updateTitleBar` | 明文 | 允许失败 |
| `qq.main.refreshTip` | 两个 `MsgRefreshTipView` 的无参方法 | 字符串 `"0X800C0B0"`、`"dc00898"` | 允许失败 |
| `qq.list.itemBgPart` | `itempart.background.a.a` | 包名 + 字符串 `"BackgroundPart"` + 参数类型 | 允许失败，退回 `itempart.background.b.a` |
| `qq.list.itemBgInject` | `itempart.background.b.a(j, View)` | 继承 `qqnt.chats.inject.background.a` | 允许失败 |
| `qq.list.itemLayout` | `ChatRecentContactItemLayout.m(Context)` | 返回 `SwipeMenuLayout`、单个 Context 参数 | 允许失败 |
| `qq.list.color` | `ChatsColorCache.m(Context,int)` | 明文；校验签名 | **不允许失败**（会话行文字色） |
| `qq.list.littleEar` | `littleear.j.a(Context, Map)` | 字符串 `"MainChatOldEarCreator"`、`"recentTabNotificationBarTv"` | 允许失败 |
| `qq.list.twoLevel` | `QQChatListTwoLevelHeader.<init>`、`MiniAppRefreshPart.Ya` | 明文类；Ya 的参数类型 | 允许失败 |
| `qq.badge` | `QUIBadge.setRedNum/setGrayNum` | 明文 | 允许失败 |
| `qq.contacts.*` | L1–L11 | 明文或类明，加上第 3.3 节的字符串 | 每项都允许失败 |
| `qq.drawer.scale` | `DrawerFrame.d(II)` | (II)V，调用 `setScaleX` | 允许失败（可选效果） |
| `qq.splash.widget` | `SplashWidget.a()` | 返回 ImageView，字符串 `"mLogoImage"` | 允许失败（Kmeext 优先走 Activity 层） |
| `qq.tabLayoutSwitch` | `util.al.c()` | 字符串 `"tab_layout_9065_116522266"` | **只读不改**：用来判断当前是新版还是旧版主框架 |

### 5.2 透明化容器清单（TransparencySpec 草案）

- **main**：
  - `Conversation.mListViewBackground`、`Conversation.mTitleArea`（换材质）、`mStatusTitleDivider`
  - `ClipSkinnableRecycleView` 与 `HongBaoSmartRefreshLayout` 的背景、`DragFrameLayout`/`ViewPager2` 的背景
  - `QQChatListTwoLevelHeader` 及其字段 `z`、小耳朵根 `m51`（换 card）、`CommonLoadingView`
  - 新版底栏 `QQTabLayout`（换 tabBar 材质），停用 `QQBlurViewWrapper`
- **chat**：
  - `FitSystemWindowVB$onCreateView$1` 及其子树里 `SkinnableBitmapDrawable`/`ColorDrawable` 类型的背景（照搬 Kmeer 的判定规则，但加背景锁并在退出时恢复）
  - `AIOTitleRelativeLayout`（换 titleBar 材质）、`AIORefreshLayout`、`PanelFrameLayout`、输入栏图标行父链往上 4 层（Kmeer 也清了这 4 层）
  - AIO 通知列表 `gm7`、`AIONotificationBlurView`（停用）
- **contacts**：`ContactsFragment`（Ve/ef/onPostThemeChanged 涉及的根、`A`、`G`、`H`）、`ContactsViewController` 的容器与 `x`、`b8c`/`b8d`/`x99`，以及各 Adapter 的分组头和行背景（换卡片）。
- **drawer**：`fzc` 根下两个全屏 FrameLayout、底部渐变 View、`QQSettingMeFloatingViewV3`。
- **secondary**：`MultiForwardActivity` 的 `PanelContainer` 父容器、群助手页（`ckj` + `QUISecNavBar`）。
- **全局颜色**：`qui_common_border_light` → divider。

### 5.3 需要真机验证的风险

1. **x2j 回退的影响**：Kmeext 不修改 x2j，模板 View 由 Binding 直接 new 出来。需确认 C2–C4 返回的 View 树结构与 XML 一致，即 `BubbleLayoutCompatPress`、头像容器、id 的位置不变。
2. **C6 的覆盖范围**：`q.g` 只覆盖默认气泡；增值气泡、超级气泡、语音、文件、卡片消息各走哪个分支，需要逐类截图确认。
3. **新旧主框架**：在 `util.al.c()` 为 false 的账号或灰度环境下，主页是否回到 `QQTabHost` 结构；`fzc` 侧栏与“设置我”Tab 模式（N10）的切换条件。
4. **热补丁**：Kmeext 不能像 Kmeer 那样关掉 Tinker。需确认 9.3.70 上补丁加载后 `aio.utils.q`、`background.a` 等类会不会被替换成别的混淆名，即 ENGINE §5 的 `patchFingerprint` 路径能否正确重查。
5. **背景锁与 QQ 主题切换**：Kmeer 删掉的 `setBackground*` 正好是 QQ 主题变化时会重新调用的位置（`onPostThemeChanged` 系列）。Kmeext 用背景锁替代删除时，要验证切换夜间模式后不闪回宿主背景。
6. **彩蛋输入触发**：TextWatcher 挂在 `AIOEditText` 上，切换会话时 EditText 可能被复用。验证监听不重复挂、退出后不残留，且不读取或保存输入内容（只做子串匹配）。
7. **漂浮精灵与视频的功耗**：Kmeer 的精灵满帧运行且不注销传感器，Kmeext 要实测帧率上限和后台停止。视频 INSIDE 系 mode（4–6）在横竖极端比例下按标准几何实现后，与 Kmeer 的显示会有差异，导入后要提示。
8. **分栏与平板**：`ej8` 分栏态下主页和 AIO 同屏，页面识别与背景层是否需要分区。
9. **无障碍**：Kmeer 改写 contentDescription（角标数、模板标记、未读提示），Kmeext 不能复用这种做法，也要确认 QQ 自身不依赖这些值。

---

## 6. Kmeer 主题导入所需的格式细节（导入器规格）

本节写给管理器侧导入器（`core/theme` + `manager/data`）的实现者。依据见 `docs/THEME_FORMAT.md`、`docs/PAYLOAD_STRUCTURE.md`、`scripts/theme_cmo_read.py`、`scripts/theme_realm_export.cjs`、`scripts/load_payload.py`，以及 `K:p148/AbstractC1901`（`m3903`、`m3914`、`m3915`、`m3920`）、`code/java/p144/C1858.java`（安装）、`code/java/p144/C1871.java`（打包）。宿主进程不参与导入。

### 6.1 输入与外层容器

1. **分发形态**：作者通常发布一个 ZIP，里面是 `<主题>/已阅读并同意使用前须知/<宿主>_<名称>.cmo.png`（每个变体一个），另有 `素材/` 散图和使用须知文本。
   - 导入器只取 `*.cmo.png`（大小写不敏感）。散图不在数据库里，代码也不引用，忽略即可。
   - 须知文本要原样展示给用户（作者授权条件）。
   - ZIP 安全检查：拒绝绝对路径、`..`、反斜杠、符号链接、加密条目；限制条目数和展开总量（参考脚本：10000 条、2 GiB；单个 `.cmo.png` 不超过 256 MiB）。
2. **`.cmo.png` 布局**：

| 段 | 偏移 | 长度 | 内容 |
|---|---|---|---|
| A | 0 | P | 完整 PNG（即封面，与库内 `style_cover` 字节一致） |
| B | P | 12 | 固定前缀 `10 3e 03 03 1e 00 00 31 55 58 30 02`，语义未知，不匹配就拒收 |
| C | P+12 | 64 | Realm 密钥 |
| D | P+76 | 其余 | 加密 Realm 文件，长度须为 4096 的整数倍且不小于 8192 |

3. **PNG 边界 P 的计算**（不能搜索 `IEND` 字节，压缩数据里可能出现相同序列）：
   - 校验 8 字节签名 `89 50 4E 47 0D 0A 1A 0A`。
   - 从偏移 8 开始循环读块：4 字节大端长度 L、4 字节类型、L 字节数据、4 字节大端 CRC32。类型字节必须都是 ASCII 字母；CRC 按“类型 + 数据”计算并校验。
   - 第一块必须是 L=13 的 IHDR，宽高非零；不能出现重复的 IHDR；至少要有一个 IDAT。
   - 遇到 L=0 的 IEND 时，P = 该块结束位置；块数上限 65536。

### 6.2 Realm 加密页（Realm Core 加密文件格式）

- 页大小 4096。物理页按组排列，每组 65 页：第 1 页是元数据页，后面最多 64 页是数据页。
  - 组数 = `(物理页数 + 64) // 65`。
  - 最后一组的数据页数 = `min(64, 组内剩余页 − 1)`；如果某组只有元数据页、没有数据页，判为损坏。
- 元数据页最多含 64 条记录，每条 64 字节：

| 字节 | 字段 |
|---|---|
| 0–3 | `iv1`，uint32 小端 |
| 4–31 | `hmac1`，28 字节 |
| 32–35 | `iv2`，uint32 小端 |
| 36–63 | `hmac2`，28 字节 |

- 密钥拆分：`K_enc = key[0:32]`（AES-256），`K_mac = key[32:64]`（HMAC-SHA224）。
- 逻辑页号 q 从 0 开始，按组序、组内序号递增。数据页物理偏移 = `(q + q//64 + 1) × 4096`，对应元数据条目偏移 = `(q//64) × 65 × 4096 + (q % 64) × 64`。
- 每个逻辑页的处理：
  1. `iv1 == 0`：未初始化页，明文为 4096 个零字节。
  2. 否则计算 `mac = HMAC-SHA224(K_mac, 该页 4096 字节密文)`，用常数时间比较：等于 `hmac1` 时取 `iv = iv1`；否则若 `iv2 != 0` 且等于 `hmac2`，取 `iv = iv2`（上一次写入的残留版本，属正常情况）；两者都不等则整个主题拒收。
  3. AES-256-CBC 解密整页，不去填充。16 字节 IV = `uint32_le(iv) ‖ uint64_le(q × 4096) ‖ 00 00 00 00`。
- 所有明文页按顺序拼接，就是**未加密的标准 Realm 文件**。校验：字节 16–19 为 `"T-DB"`，字节 20/21 为文件格式版本（样本为 23），字节 23 为标志位，字节 0–15 是两个 uint64 小端 top ref。
- 样本统计：6 个主题共 56,691 个已用页全部通过认证，另有 2,650 个未初始化页（`docs/THEME_FORMAT.md` §3）。

### 6.3 打开数据库

- **推荐**：管理器用 Realm Kotlin/Java SDK（Apache-2.0）的 **DynamicRealm** 只读打开，不声明模型，也不做迁移或格式升级。有两种方式：
  - 把段 D 原样写成临时文件，把段 C 作为 64 字节 `encryptionKey` 传入。
  - 用 6.2 的方法自行解密后打开明文文件（不需要密钥）。
  - 两种都需要 SDK 里的 Realm Core 支持文件格式 23。样本已用 Realm JS 12.6.1 读通（参考脚本），Android SDK 的具体版本需验证。代价是管理器 APK 增加 native 库。
- **不推荐**自己实现 Realm B+ 树解析，工作量大，且易随格式版本出错。
- 读取期间不要写回，导入前后校验源文件 SHA-256 不变（参考脚本有此检查）。

### 6.4 表与字段（schema 1 与 schema 4）

| 表 | schema 1（六个主题样本，schemaVersion=1） | schema 4 增加的字段（Kmeer 内置库与新代码） |
|---|---|---|
| `AobaImage` | `id`、`kmmod`、`hd`、`fhd`、`qhd`：均为可空字符串 | `hdData`、`fhdData`、`qhdData`：可空二进制；`k2`：可空二进制（16 字节查找值） |
| `AobaString` | `id`、`content`：可空字符串 | `k1`：可空二进制 |
| `AobaData` | `id`：可空字符串；`content`：可空字符串列表（样本全空） | `k0`：可空二进制 |

- 三张表都没有主键和索引。Kmeer 取值用的是“第一条匹配”，导入器也取第一条，重复 id 记告警。
- `AobaImage.id` 有三种：资源 ID（如 `home_main_bg_1`）、视频主行（如 `home_anim_bg`）、视频分片（`home_anim_bg.0` …）。`kmmod` 在内置库里是模块名，在主题里不使用。
- `AobaString.id` 有三种：设置键、元数据键（`style_info`、`style_cover`）、注释行（以 `#` 开头）。
- 迁移：Kmeer 的 MigrationCallback（`code/java/io/realm/C0251.java`）在字段缺失时补加 `hdData/fhdData/qhdData` 等二进制字段，不删除旧字符串字段。导入器两种 schema 都接受，**按字段是否存在**选择读取路径，不按 schemaVersion 判断。

### 6.5 资源解码、档位与分片

1. **字符串编码**（`hd/fhd/qhd`，以及 `style_info`、`style_cover` 的 `content`）：每个 ASCII 字节减 1，再做标准 Base64 解码（无换行，对应 Android `Base64.NO_WRAP`）。解码失败视为空。例如编码开头 `jWCPSx1LHhp…` 减 1 后是 `iVBORw0KGgo…`，即 PNG。**普通设置值是明文**，不要解码。
2. **可用性**：二进制长度或字符串长度不超过 20 时视为缺失。
3. **档位选择**：
   - Kmeer 的首选档按屏幕宽度（像素）决定：720–800 为 HD；1080–1200 为 FHD；1440–2157 和 2160–2400 为 QHD；其余为 FHD。启动页运行前默认 QHD（`K:View/Splash/SplashBG`）。
   - 主题 `auto_9_patch` 非空且不等于 `"0"` 时强制 QHD。
   - 首选档不可用时按 QHD → FHD → HD 回退。先查完三个二进制字段，都不可用才按同样顺序查字符串字段。
   - **导入时不做选择**：三档都存在就导出成 Kmeext 的 `{hd, fhd, qhd}` 对象，只有一档就导出成单个字符串，由 Kmeext 引擎按自己的规则（短边 ≤720 / ≤1080 / 其余）选择。样本只有 `qhd`。
4. **媒体识别（按魔数）**：
   - PNG `89 50 4E 47 0D 0A 1A 0A`；JPEG `FF D8 FF`；GIF `GIF87a`/`GIF89a`；WebP `RIFF????WEBP`；MP4 偏移 4 处为 `ftyp`；WebM `1A 45 DF A3`；ZIP `50 4B 03 04`。
   - 其余能按 UTF-8 解码的当作文本。
5. **NinePatch**：主题里的 `.9` 素材是 aapt 编译过的 PNG（带 `npTc` 块；样本花翼 11 个、芙兰 15 个）。原字节保留写入 Kmeext 包，Kmeext `NinePatchFactory` 识别编译 chunk 即可，**不要重新编码**（会丢掉 npTc）。`auto_9_patch` 模式下的素材是带 1px 黑边的未编译 `.9`，Kmeext 也支持。
6. **视频分片**：
   - AobaImage 中，档位字符串字段内容匹配 `^[1-9][0-9]{0,3}$` 的行是主行，值 N 为分片数。Kmeer 读 N 时按档位选择，空值按 QHD→FHD→HD 回退，这里只判断 null。
   - 分片行 id 为 `X.0 … X.(N−1)`。每片按第 1 步**单独解码**，再按序号把**字节**拼接。不能先拼 Base64 文本再解码。
   - 任何一片缺失或解码失败，整个视频作废并记告警。拼接结果上限 256 MiB。
   - 样本：解码后每个非末片 5,200,000 字节；视频为 H.264、1440×3360、30000/1001 fps，无音轨。
   - 视频 ID 有 `home_anim_bg`、`chat_anim_bg`、`side_anim_bg`、`other_anim_bg`。Kmeer 安装时把它们分别写成主题目录 `anime/` 下的 `h_a_b`、`c_a_b`、`s_a_b`、`o_a_b`（无扩展名）。
7. **元数据**：`style_info` 解码后是 UTF-8 的主题信息.ini 文本（6.6）；`style_cover` 解码后是 PNG，与段 A 相同。
8. **设置值为文件名的情况**（例如 `side_bottom_ico_set = 侧滑设置.png`）：这是 Kmeer 打包工具留下的占位，记录该槽位的源文件名，**本身不携带数据**。素材只看同 id 的 AobaImage 行，没有就算缺失（Kmeer 此时回退到内置库，Kmeext 回退到底包）。样本里多数图标设置都属于这种情况。

### 6.6 主题信息.ini

- 文本按行解析，每行在**第一个** `=` 处切分为键和值，值为空就忽略。行尾换行符可能是 `\r\n`。

| 键 | 含义 | 缺省 |
|---|---|---|
| `宿主模块` | 共同宿主值，取第 1.3 节表中七个值之一 | `rabbit` |
| `主页宿主` / `聊天宿主` / `侧栏宿主` | 分区覆盖（混搭） | 取宿主模块 |
| `主题名称` | 显示名 | — |
| `作者` | 署名 | — |
| `资源简介` | 说明文字，其中 `<换行>` 表示换行 | — |

- 宿主值决定导入后套用哪套 Kmeext 预设：各页面头部高度默认值（第 2.9 节）、装饰层的排布、气泡缺省色等。建议在 Kmeext 底包里内置七套与宿主对应的 `layout`/`decorations` 预设，导入时按宿主（含分区覆盖）选用，再叠加主题自带的值。
- Kmeer 安装目录供参考，Kmeext 不必复现：外部文件目录 `cmoera_theme/<宿主模块>/<时间戳>/`，内含 `主题信息.ini`、`封面.png`、`MD5.ini`、`anime/` 和 Realm（`data`）。SharedPreferences 里以 32 位十六进制键登记主题路径。

### 6.7 默认资源库（适配包 payload）

- **位置与外层**：Kmeer APK 的 `assets/lolita`（40,767,552 字节）= 64 字节密钥 + 加密 Realm。页格式同 6.2，文件格式 23，schemaVersion 4（`docs/PAYLOAD_STRUCTURE.md`）。
- **内容**：
  - 行数：AobaImage 74,663、AobaString 27,035、AobaData 27,024。
  - 其中具名素材 755 条：`id` 为资源符号名，`kmmod` 为模块名，媒体在 `hdData/fhdData/qhdData`，字符串字段为空。共 233 个唯一 ID、486 个唯一文件（PNG 447，其中 192 个带 npTc；WebP 39）。
  - 其余绝大多数行带 `k0/k1/k2` 16 字节查找值，与账户上下文有关。
  - 模块分布：usagi 151、hana 104、amai 108、ocha 117、scarlet 78、breeze 92、rrine 105。49 个 ID 七个模块都有，103 个只在一个模块里。
- **编码资源名规则**（`K:p148/AbstractC1901.m3914`）：Kmeer 代码里很多资源名以“混入噪声的字节数组”出现。字节数组按 UTF-8 解成字符串后：
  1. **资源 ID**：只保留 `A–Z`、`_` 和希腊字母 `α β γ δ ε ζ η θ ι κ`，转小写，再把 α…κ 依次替换成 0…9。例如花翼聊天背景数组解出 `chat_main_bg_1`。
  2. **模块值**：只保留 `a–z`，例如 `hana`。
  3. **校验数**：只保留 `0–9`，拼成整数。
  4. 查询顺序：先查当前主题的 AobaImage（按 id），再查内置库的 AobaImage（按 id + `kmmod`=模块值）。**校验数为偶数的资源还要通过一次与账户授权绑定的查询**（涉及 `k2` 等字段），不通过时返回随机字节，主题里有同名资源也一样。可见内置库属于付费授权内容。
- **Kmeext 的立场**：`themes/kmeer.compat.*` 的素材来自 Kmeer 适配 3.14.4 默认资源库，经 Kmeer 作者许可随 Kmeext 分发，著作权归原作者，不适用本仓库的 GPL-3.0。Kmeext 实现了 Kmeer 主题格式与效果的兼容。七个底包保全已知模块的具名素材，转换时按全局和分区宿主应用对应底包。生成时只访问 `AobaImage`，读取媒体列前跳过带账户关联值的行和 `tao_zi` 缓存，素材资格与查找校验数的奇偶无关。位于 `AobaData.k0` 和 `AobaString.k1` 的账户数据保持未经读取。许可细节见 [NOTICE](../../NOTICE.md)。

### 6.8 设置项语义与到 Kmeext 的映射

**通用规则**：

- 设置值都是字符串。导入器保留原值，同时生成 Kmeext 字段。
- 颜色接受 `#AARRGGBB` 和 `#RRGGBB`，非法值（样本中有 `nick_text_color = #`）视为未设置。
- 数字类设置 Kmeer 只接受 1–4 个“数字或负号”字符。Kmeext 按严格整数解析，超出范围就截断并记告警。
- id 以 `#` 开头的是注释或分隔行（打包工具把 `#…=…` 按第一个 `=` 拆开所致，例如 id `#1`，值 `开，2=关（默认关闭）`），一律忽略。

**资源与设置映射**（`→` 后为 Kmeext 路径；“新增”表示建议扩展 `docs/THEME_FORMAT.md`）：

- **背景**
  - `home_main_bg_1`/`chat_main_bg_1`/`side_main_bg_1`/`other_main_bg_1`/`splash_main_bg` → `surfaces.main`/`chat`/`drawer`/`secondary`（同时作为 `other`）/`splash` 的 image 背景。各自的 `*.mode` 按第 2.2 节表换算为 `scale`/`anchor`。
  - `*_anim_bg`（视频）→ 对应页面背景的 video 层，原静态图作为 `poster`；`*_anim_bg.mode` 按第 2.3 节表换算为 `scale`/`align`；`*_anim_bg_vol`：`"1"` → `volume: 1`，其他 → 0。另设 `enter: "rise"`、`visibility: {show: 800, hide: 200}`。
  - `chat_main_bg_sp`（+`.mode`）+ `chat_sp_bg_key` → `surfaces.chat.special: [{keywords: 按 "/" 切分, match: "contains", scope: "input"（新增）, background, duration: 0}]`。没有 `chat_sp_bg_key` 时不导入 Kmeer 的内置默认词，留空让用户填写。
  - `*_float_img` → `effects.particles: [{preset: "float", surfaces: [对应页面], sprites: [图], count: 16, size 换算为缩放 0.2–1.0, speed: [40, 80], alpha: [0.4, 1.0], sensor: "gyro"}]`（alpha 100–254 约合 0.4–1.0）。
  - 原始发行主题通常缺少用户偏好 `blur_bg_*`。输入包含这些键时，转换器导出相应静态层和继承层的模糊开关。
- **布局**：
  - `home_top_height` → `layout.main.headerHeight`，`chat_top_height` → `layout.chat.headerHeight`。取值规则：先按宿主取第 2.9 节的默认值和基础偏移，再用主题值替换默认值，换算成 dp 后截断到 0–320。
  - `home_lr_margin` → `layout.main.listInset`（截断到 0–24）。
  - `flan_home_list_h_fix`/`ccon_home_list_h_fix` → `layout.main.listOffset`（加上基准 25 后换算，截断到 ±48）。
  - `home_layout_mode`、`side_layout_mode` 进入各页 `layout.preset`，`home_top_menu_at_right` 进入首页 `layout.main.menuAtRight`。装饰几何另写 `decorations`，宿主绑定见槽位文档。
  - `fad_home_top/bottom`、`fad_chat_top/bottom` 进入 `layout.main/chat.listTopFade/listBottomFade`，并标明 `fadeUnit: "px"`。
- **会话列表**：
  - `home_item_title_textcolor`/`home_item_time_textcolor`/`home_item_content_textcolor`/`home_item_excontent_textcolor` → `components.listItem.titleColor`/`timeColor`/`contentColor`/`extraColor`；`home_item_time_bg` → `timeBackground`；`home_card_bg` → `listItem.card.background`。
  - `home_item_tipsbg_sl`/`tipstextcolor_sl` → `badge.color/textColor`；`_ql` → `badge.mutedColor/mutedTextColor`。
  - `home_item_topico_text/textcolor/bg` → `listItem.tag`；`home_item_ico_top` → `icons list.pinned`。
  - `home_item_menusc_*`/`menuwd_*`/`menuzd_*` → `listItem.swipe.delete`/`markUnread`/`pin`。
  - `home_pop_menu_bg/textcolor` → `popupMenu`。
  - `home_top_ico_logo`/`home_top_ico_search` → `icons titleBar.logo`/`titleBar.search`。
  - `home_top_bg_card` → `decorations.main`（顶部卡片）。
  - `home_msgbox_ico(_unmsg)`、`home_popmenu_ico_*` 属于 Kmeer 自绘头部和菜单，忽略或作为 `decorations` 素材。
- **聊天**：
  - `chat_titlebar_bg` → `components.titleBar`（chat，经 `apps.qq`）；`chat_title_bg`/`chat_title_text_color` → `chatTitle.background`（新增）/`textColor`。
  - `chat_titlebar_ico_back/backun/menu` → `icons titleBar.back/backUnread/menu`；`chat_titlebar_ico_typezx/ys/tg/wr/qw/sr/qt` → `chatStatus.online/away/listening/dnd/qme/typing/other`（`ys` 是离线或隐身，映射到 away【推断】）。
  - `chat_unmsg_bg/ico/bg_textcolor/text_color` → `chatTips.unread` 与 `icons chatTips.unread`；`chat_newmsg_*` → `chatTips.newMessage`。
  - `chat_menu_list_bg` → `messageMenu.background`；`chat_morepanel_bg` → `morePanel.background`。
  - `chat_input_bg` → `inputBar.background`；`chat_edit_bg/text_color/hint_text/hint_text_color` → `inputField.*`；`chat_edit_at_text_color` → `inputField.mentionColor`（新增）。
  - `chat_input_ico_menuyy/xc/xj/hb/bq/gd/send/sendun/menuon` → `icons input.voice/album/camera/redPacket/emoji/more/send.normal/send.disabled/panel`；`chat_panel_ico_*` → `icons panel.<条目>`（缩写到宿主条目的对应关系待真机确认）。
  - `chat_bar_font_color` → `surfaces.chat.statusBar.icons`（方向待确认）。
- **气泡**：
  - `bubble`/`bubble_my`：AobaImage 存在时 → `components.bubble.peer/self.image`；AobaString 为颜色时 → `background`（圆角 20dp）。
  - `bubble_press`/`bubble_my_press` → `pressedImage`（Kmeer 未使用，导入时保留）。
  - `bubble_text_color(_my)` → `textColor`；`ex_nick_text_color` → `bubble.*.linkColor`（缺省 `#FFF57882`）；`nick_text_color` → 新增 `bubble.nicknameColor`。
  - `bubble_margin_*`（−5..5 dp，缺省 3）→ 新增 `bubble.inset`（Drawable 内缩）。
  - `auto_9_patch` → 气泡 `autoNinePatch` 和素材 QHD 首选，保留原始图片与 `npTc`。
- **联系人**：`lxr_top_bg_item` → `contacts.topCard.background`；`lxr_top_item_textcolor` → `topCard.textColor`；`lxr_item_textcolor` → `contacts.itemTextColor`；`lxr_top_ico_newfriend/hidelxr/right` → `icons contacts.newFriend/groupNotice/arrow`。
- **侧栏**：
  - `side_menu_bg_top` → `drawerPanel.profileCard`；`side_menu_bg_0..2` → `menuBackgrounds`；`side_menu_text_color`/`side_name_text_color` → `menuTextColor`/`nameTextColor`。
  - `side_bottom_bg_menu`/`side_center_bg_menu` → `bottomBar` 等（Kmeer 代码里未找到读取证据）；`side_top_bg_card` → `decorations.drawer`。
  - `side_bottom_ico_set/help/qun/qb/wj/sc/scan` → `icons drawer.settings/help/groups/wallet/files/favorites/scan`；`side_top_ico_clockin/clockun` → `drawer.checkedIn/checkIn`；`side_top_ico_headbg`/`side_bottom_ico_headbg` → `drawer.avatarFrame`。
  - `side_top_ico_lab`、`side_bottom_ico_mod`（Kmeer 实验室和模块入口）忽略。
- **二级页、设置、对话框、启动**：
  - `qzs_item_bg` → `secondary.itemBackground`；`qzs_top_ico_left/right` → `icons secondary.left/right`。
  - `other_bar_color`/`other_bar_font_color`/`other_float_bg` → `surfaces.secondary.statusBar` 与 titleBar 颜色。
  - `setting_item_bg` → `settingsPage.itemBackground`；`setting_*_ico_*` → `icons settings.*`。
  - `dialog_bg/close/line/button_1..4/*_textcolor` → `components.dialog.*` 与 `icons dialog.close`。
  - `splash_logo_ico`/`splash_login_ico` → `surfaces.splash.logo`/`loginButton`。
- `ring_*` 进入实验性 `effects.audio`，缺少对应音频文件时记入报告。 `lab_*` 属于 Kmeer 实验室页。主题说明写入转换报告，有关联媒体的文件名写入报告来源。

### 6.9 导入流程（实现步骤）

1. 解 ZIP 或直接读 `.cmo.png`，按 6.1 切出 PNG（封面）、前缀、密钥、加密 Realm，前缀不符就拒收。
2. 按 6.2 认证并解密所有页（或交给 SDK）。任何一页 HMAC 失败都整体拒收。明文头必须是 `T-DB`。
3. 按 6.3 只读打开，读取三张表。按 6.4 判定字段集合。
4. 解码 `style_info`，解析主题信息.ini 得到宿主（含分区覆盖）、名称、作者和简介。封面用段 A。
5. 遍历 AobaImage：识别视频主行并拼接分片（6.5 第 6 步）；其余行按 6.5 解码，用魔数判定类型，记录尺寸和是否含 npTc，按 SHA-256 去重写入 `assets/kmeer/<id>.<ext>`。
6. 遍历 AobaString：跳过 `#` 行、元数据行和文件名占位值；按 6.8 生成 `theme.json` 字段。宿主预设作为 `extends` 的父主题，或作为合并时的底层。
7. 生成 Kmeext `manifest.json`：`id` 用 `kmeer.<宿主>.<封面 SHA-256 前 12 位>`；`kind: "sub"`；`targets: ["qq"]`；`license` 写“作者授权（见须知）”；作者和简介来自 ini。
8. 产出导入报告：已映射的槽位、忽略的键、依赖 Kmeer 内置库而缺失的资源、Kmeer 与 Kmeext 行为不同之处（INSIDE 几何、关键词大小写、无连续音量）。
9. 全程只读输入文件、限制内存（视频分片流式拼接到临时文件），不执行主题里的任何内容。

## 7. 风控与反检测对比（核实 + 推断）

Kmeer 是**二次打包（重打包 + 重签名）的 QQ**，不是 Xposed 模块。资料包里与"风控/检测"相关的措施，都是为了让这个改过、重签名的 QQ 能在本地启动并保持改动不被还原，不是对抗腾讯服务端的封号系统。

| 措施 | 实现 | 性质 | 证据 |
|---|---|---|---|
| 签名校验绕过 | `TinkerApplication` 父类改为 `r.k.app`：伪造 `PackageInfo` 签名；`libk.so`（SONAME `libSignatureKiller.so`）内嵌 xhook，hook `open/openat`、读 `/proc/self/maps`，出处 ApkSignatureKillerEx | 让重签名 APK 通过**本地**签名自检 | §1.1；`code/java-loader/r/k/app.java`；`docs/NATIVE_ENTRYPOINTS.json` |
| 关热补丁 | `getTinkerFlags()` 恒 0 | 防官方热补丁覆盖改过的 DEX，非对抗风控 | N28 |
| 删/空上报 | `ChannelReport.eventReport` 删除、`QQBeaconReport.setBeaconPrivacyInfo` 置空 | 去遥测/隐私，间接减少识别数据 | N7、N8 |
| 环境固定 | `ThemeLocator.getThemeId()` 恒 `"1000"`、`SimpleUIUtil.*` 恒 false、`util.al.c()` 恒 true | 固定皮肤状态以对齐布局注入 | §1.1、第 3.6 节 |

**没有找到**：设备指纹伪造、登录环境检测绕过、行为检测对抗、代理/VPN 检测、root 隐藏等针对服务端风控的手段。主题包作者说明里的"三防·防冻结"指的就是上面这套"让改过的 QQ 能跑且不被还原"，不是对抗封号。

### 对 Kmeext 的结论

Kmeext 是 Xposed 模块，**不碰 QQ 的 APK**：不重打包、不重签名、不改 DEX，QQ 保持官方签名、Tinker 正常。因此：

1. Kmeext **不实现**签名绕过、SignatureKiller、关热补丁。从本地完整性校验维度，Xposed 方案天生比二次打包干净。
2. Kmeext 的暴露面是 Xposed 框架本身可被检测（框架存在、方法被 Hook、ClassLoader 异常）。这不在本资料包范围内。应对交给**框架层**（LSPosed/Vector 的作用域隔离与隐藏），而非在 Kmeext 里做对抗。
3. Kmeext 坚持"只加视觉层、不改任何行为逻辑"（上表的 36 项不采纳即体现此原则），这本身就是最低风控暴露面。
4. Kmeext **不做**任何主动对抗腾讯风控的代码：既有封号风险，也超出美化范畴。账号安全建议用户依赖框架隐藏功能，并自行评估第三方框架的风险。
