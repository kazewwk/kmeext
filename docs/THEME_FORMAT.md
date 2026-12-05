# Velum 主题包格式（format 1）

本文是主题包的规范来源。`core/theme` 的解析、继承、混搭、校验和打包都以本文为准；改格式先改本文。

## 1. 文件结构

主题包是 ZIP 文件，扩展名 `.vtheme`。根目录：

```
manifest.json        必需，元数据
theme.json           必需，样式定义
rules.json           可选，高级选择器规则（第 7 节）
assets/              素材：图片、.9.png、GIF/WebP/APNG、视频、字体、着色器
preview/cover.webp   可选，封面
preview/*.webp       可选，预览截图
```

约束：

- 文件名只允许 `[A-Za-z0-9._/-]`，路径不得以 `/` 开头，不得含 `..`、反斜杠或空段。
- 单个条目解压后 ≤ 64 MiB，整个包解压后 ≤ 256 MiB，条目数 ≤ 4096，压缩比 > 100 的条目拒收（防 ZIP 炸弹）。
- JSON 文件 UTF-8 编码，≤ 1 MiB，允许 `//` 注释和尾逗号（导出时去掉）。

## 2. manifest.json

```json
{
  "format": 1,
  "id": "io.github.author.sakura",
  "name": { "zh": "樱花", "en": "Sakura" },
  "version": "1.2.0",
  "versionCode": 12,
  "kind": "sub",
  "extends": { "id": "velum.base.glass", "version": ">=1.0.0" },
  "targets": ["qq", "wechat"],
  "author": { "name": "author", "url": "https://example.com" },
  "license": "CC-BY-4.0",
  "description": { "zh": "……" },
  "minEngine": 1,
  "cover": "preview/cover.webp",
  "tags": ["anime", "pink"]
}
```

| 字段 | 必需 | 说明 |
| --- | --- | --- |
| `format` | 是 | 固定为 1。读取器遇到更大的值拒收并提示升级 |
| `id` | 是 | `^[a-z0-9]+([._-][a-z0-9]+)*$`，3–96 字符；`velum.` 前缀保留给内置主题 |
| `name` | 是 | 字符串或多语言对象；多语言对象按 当前语言 → `en` → 第一个键 回退 |
| `version` | 是 | 语义化版本 |
| `versionCode` | 否 | 正整数，用于同 id 升级判断，缺省按 `version` 比较 |
| `kind` | 是 | `base`（底包）或 `sub`（子主题） |
| `extends` | sub 必需 | 父主题 id 与版本范围（`=1.2.0`、`>=1.0.0`、`^1.2`、`*`）。base 也可以继承另一个 base |
| `targets` | 是 | `qq`、`wechat` 的非空子集 |
| `minEngine` | 否 | 需要的最低引擎版本，缺省 1 |

底包定义完整的结构和默认样式（每个界面槽位都有合理取值，可单独使用）；子主题只写要改的部分，通常是素材和配色。

## 3. theme.json

顶层五个节，均可省略：

```json
{
  "tokens":     { },
  "surfaces":   { },
  "components": { },
  "effects":    { },
  "apps":       { "qq": { }, "wechat": { } }
}
```

`apps.qq`、`apps.wechat` 的结构与顶层相同（不含 `apps`），只对对应应用生效，合并在顶层之上。

### 3.1 值与引用

- 颜色：`#RGB`、`#ARGB`、`#RRGGBB`、`#AARRGGBB`，或 `rgba(255,122,162,0.6)`。
- 尺寸：数字，单位 dp；字号单位 sp。
- 引用：以 `@` 开头的字符串引用 tokens，例如 `@color/primary`、`@radius/card`、`@material/glass`、`@font/title`。引用可链式，深度 ≤ 8，成环报错。
- 素材：`assets/` 开头的相对路径，按继承链查找（第 5 节）。
- 深色模式：任何对象都可带 `"dark": { … }` 子对象，宿主处于深色模式时合并到该对象之上；`tokens.dark` 同理。

### 3.2 tokens

```json
"tokens": {
  "color": {
    "primary": "#FF7AA2", "onPrimary": "#FFFFFF",
    "surface": "#B3FFFFFF", "surfaceVariant": "#80FFFFFF",
    "textPrimary": "#1F1F1F", "textSecondary": "#80000000", "textOnBubbleSelf": "#FFFFFF",
    "link": "@color/primary", "divider": "#14000000", "badge": "#FF3B30", "icon": "#3C3C3C"
  },
  "radius": { "card": 16, "bubble": 18, "bar": 24 },
  "font": {
    "default": "assets/fonts/body.ttf",
    "title": "assets/fonts/title.otf",
    "scale": 1.0,
    "applyTo": ["chat", "list", "title", "input"]
  },
  "material": {
    "glass":  { "type": "liquid", "blur": 24, "tint": "#33FFFFFF", "saturation": 1.2,
                "refraction": 0.6, "dispersion": 0.15, "highlight": 0.8, "edge": 1.0 },
    "frost":  { "type": "frosted", "blur": 32, "tint": "#66FFFFFF", "noise": 0.04 },
    "clear":  { "type": "none", "tint": "#00000000" }
  },
  "dark": { "color": { "surface": "#99121212", "textPrimary": "#EDEDED" } }
}
```

颜色键可自由增加；第 6 节列出引擎识别的标准键。`material.type` 取 `none`、`frosted`、`liquid`。设备不支持时 `liquid` 降级为 `frosted`，`frosted` 降级为半透明纯色（第 8 节）。

### 3.3 Background 对象

所有可设背景的位置都接受 Background 对象，或字符串简写（颜色值、token 引用、素材路径）。

```json
{ "type": "color",    "color": "@color/surface" }
{ "type": "gradient", "kind": "linear", "angle": 135,
  "stops": [ ["#FFB1C8", 0], ["#A7C7FF", 1] ],
  "animate": { "mode": "hue|shift|breathe", "period": 8000 } }
{ "type": "image",    "src": "assets/bg/main.webp", "scale": "crop", "align": "center",
  "blur": 0, "dim": 0.1, "parallax": 0.04 }
{ "type": "animated", "src": "assets/bg/loop.webp", "fps": 30 }
{ "type": "video",    "src": "assets/bg/loop.mp4", "poster": "assets/bg/loop.webp",
  "loop": true, "speed": 1.0, "scale": "crop" }
{ "type": "slideshow", "items": [ "assets/bg/1.webp", "assets/bg/2.webp" ],
  "advance": "open|interval|swipe", "interval": 15000, "transition": "crossfade", "order": "sequential|random" }
{ "type": "layers",   "layers": [ { "type": "image", "src": "…" }, { "type": "gradient", "…": "…" } ] }
{ "type": "material", "ref": "@material/glass" }
{ "type": "none" }
```

- `scale`：`crop`（等比铺满裁切）、`fit`、`stretch`、`tile`、`none`。`align`：`center`、`top`、`bottom`、`left`、`right` 及组合如 `top-left`。
- `parallax`：随陀螺仪偏移的比例（0–0.15），0 关闭。
- `animated` 支持 GIF、动态 WebP、APNG。`video` 支持设备可硬解的 MP4（H.264/H.265）与 WebM（VP9），始终静音。
- `slideshow` 的 `swipe` 指在主界面左右切 Tab 时换图（对应 Kmeer 的“侧滑换图”）。
- `layers` 自下而上叠加，最多 6 层。
- `material` 只对浮在内容之上的组件有效（顶栏、底栏、输入栏、气泡、卡片、对话框）；用在页面背景上等同于 `tint` 纯色。

### 3.4 surfaces（页面）

```json
"surfaces": {
  "global":   { "background": "assets/bg/global.mp4", "transparent": true, "dim": 0.0 },
  "main":     { "background": { "type": "slideshow", "advance": "swipe", "items": ["…", "…", "…"] } },
  "chat":     { "background": "assets/bg/chat.webp", "perConversation": true },
  "contacts": { }, "drawer": { }, "settings": { }, "profile": { },
  "moments":  { }, "discover": { }, "miniapp": { }
}
```

- `global` 是所有页面的默认值；具体页面的字段合并在 `global` 之上。
- `transparent: true` 让宿主页面的不透明容器变透明，露出 Velum 背景层；为 false 时只换宿主自身背景。
- `perConversation: true` 允许用户在聊天页给单个会话单独设背景（存在用户覆盖层，不写入主题包）。
- 页面键由适配器识别。两款应用共有：`main`、`chat`、`contacts`、`settings`、`profile`；QQ 独有 `drawer`；微信独有 `moments`、`discover`。未识别的页面使用 `global`。

### 3.5 components（组件）

```json
"components": {
  "titleBar": { "background": { "type": "material", "ref": "@material/glass" },
                "textColor": "@color/textPrimary", "iconTint": "@color/icon", "divider": false },
  "tabBar":   { "background": "@material/glass", "style": "docked|floating",
                "radius": "@radius/bar", "margin": [16, 0, 16, 12],
                "labelColor": { "normal": "@color/textSecondary", "selected": "@color/primary" },
                "icons": { "message": { "normal": "assets/icons/msg.png", "selected": "assets/icons/msg_sel.png" },
                           "contacts": { }, "discover": { }, "me": { } },
                "iconTint": "none" },
  "inputBar": { "background": "@material/glass", "fieldBackground": "#40FFFFFF",
                "fieldRadius": 20, "textColor": "@color/textPrimary", "hintColor": "@color/textSecondary",
                "iconTint": "@color/icon", "sendButton": { "background": "@color/primary", "textColor": "@color/onPrimary" } },
  "bubble":   { "self": { "image": "assets/bubble/self.9.png", "textColor": "@color/textOnBubbleSelf",
                          "linkColor": "#FFFFFF", "padding": [14, 10, 14, 10], "maxWidthRatio": 0.72 },
                "peer": { "background": "@material/glass", "radius": "@radius/bubble", "textColor": "@color/textPrimary" },
                "applyTo": ["text", "reply", "link"] },
  "avatar":   { "shape": "circle|squircle|rounded|square", "radius": 12,
                "border": { "width": 1.5, "color": "#FFFFFFFF" }, "frame": "assets/avatar/frame.png", "frameInset": 6 },
  "listItem": { "background": "none", "pressedColor": "#1AFF7AA2", "divider": "@color/divider",
                "titleColor": "@color/textPrimary", "subtitleColor": "@color/textSecondary" },
  "card":     { "background": "@material/frost", "radius": "@radius/card" },
  "dialog":   { "background": "@material/frost", "radius": 24 },
  "badge":    { "color": "@color/badge", "textColor": "#FFFFFF" },
  "statusBar":{ "style": "auto|light|dark", "background": "none" },
  "navBar":   { "style": "auto|light|dark", "background": "none" }
}
```

- 气泡可用 `image`（`.9.png` 或普通图片）或 `background`（Background 对象）二选一，`image` 优先。普通图片需给 `insets: [l, t, r, b]`（像素），引擎按此生成拉伸区域。
- `.9.png` 可以是未编译的源文件（带 1px 黑线边框），引擎在加载时解析边框生成拉伸区和内容区；也接受 aapt 编译过的 NinePatch。
- `tabBar.icons` 的键为 `message`、`contacts`、`discover`（微信“发现”/QQ“动态”）、`me`（微信“我”）、`channel`（QQ 频道，如有）、`video`；未知键忽略。
- 组件尺寸类字段只改视觉（背景范围、圆角、外边距浮动效果），不改变宿主控件的点击区域和布局逻辑。

### 3.6 effects（特效）

```json
"effects": {
  "particles": [
    { "preset": "sakura", "surfaces": ["main", "chat"], "layer": "back|front",
      "count": 24, "sprites": ["assets/fx/petal1.png", "assets/fx/petal2.png"],
      "size": [10, 22], "speed": [20, 60], "direction": 100, "spread": 30,
      "rotation": true, "wind": 0.2, "alpha": [0.6, 1.0], "fps": 30 }
  ],
  "touch": {
    "ripple": "@color/primary",
    "press": { "scale": 0.97, "duration": 120 },
    "burst": { "sprites": ["assets/fx/heart.png"], "count": 8, "surfaces": ["chat"], "trigger": "tap|longpress|send" }
  },
  "transition": { "enter": "none|fade|slide|zoom|blurReveal", "duration": 280, "interpolator": "emphasized" },
  "listAnimation": { "type": "none|fadeUp|scale", "duration": 220, "stagger": 24 },
  "liveWallpaper": { "layers": [ { "src": "assets/lw/far.webp", "depth": 0.2 }, { "src": "assets/lw/near.webp", "depth": 0.8 } ],
                     "sensor": "gyro|scroll|none" }
}
```

- 粒子 `preset`：`snow`、`sakura`、`rain`、`bubbles`、`stars`、`fireflies`、`confetti`、`custom`。给了 `sprites` 时用图片，否则用预设的矢量形状。
- `layer: back` 画在背景层与内容之间，`front` 画在内容之上且不拦截触摸。
- `liveWallpaper` 是基于分层图片和陀螺仪/滚动的视差动态壁纸，作为 `global` 背景之上的一层。

## 4. 合并语义

继承和混搭都按同一套 JSON 合并规则：

1. 对象逐键递归合并，后者覆盖前者。
2. 数组整体替换。
3. 值为 `null` 表示删除该键（恢复为更底层的值或宿主原样）。
4. 对象内写 `"$replace": true` 时整个对象替换而不合并（`$replace` 本身不保留）。
5. 标量直接覆盖。
6. `dark` 子对象在最终取值时才应用，合并阶段按普通对象处理。

应用级合并顺序：顶层 → `apps.<app>`。

## 5. 继承与素材查找

- 子主题通过 `extends` 指向父主题，形成继承链（最多 8 层，检测成环、缺失父主题、版本不满足，均报可读错误）。
- 生效的 theme.json = 底包 ⊕ … ⊕ 子主题（⊕ 为第 4 节合并）。
- 素材按 子主题 → … → 底包 的顺序查找第一个存在的文件。解析完成后，所有素材引用被改写为带主题限定的绝对引用 `<themeId>:<path>`，以便混搭时不同主题的同名素材互不覆盖。
- rules.json 按继承链拼接，子主题规则排在后面（优先级更高）。

## 6. 混搭（Mix Profile）

用户可以把多个主题的不同部分组合成一个方案，存在管理器里，不需要打包：

```json
{
  "format": 1,
  "name": "我的混搭",
  "base": "velum.base.glass",
  "layers": [
    { "theme": "io.github.a.sakura",  "include": ["surfaces.*", "effects.particles"] },
    { "theme": "io.github.b.bubbles", "include": ["components.bubble", "tokens.color.textOnBubbleSelf"] },
    { "theme": "io.github.c.font",    "include": ["tokens.font"] }
  ],
  "overrides": { "components": { "avatar": { "shape": "squircle" } } },
  "perConversation": { "qq:12345": { "background": "user-assets/xxx.webp" } }
}
```

- 每层先按第 5 节解出该主题的完整结果，再只取 `include` 列出的路径（点分路径，支持 `*` 匹配一段、`**` 匹配多段），合并到累计结果上。省略 `include` 表示全部。`exclude` 同语法，在 include 之后剔除。
- `overrides` 是用户在可视化编辑器里做的修改，最后合并。
- 用户素材（编辑器里导入的图片等）放在管理器私有目录，引用前缀 `user-assets/`。

### 标准颜色键

引擎会主动映射到宿主界面的颜色键：`primary`、`onPrimary`、`surface`、`surfaceVariant`、`textPrimary`、`textSecondary`、`textOnBubbleSelf`、`textOnBubblePeer`、`link`、`divider`、`badge`、`icon`、`iconSelected`、`background`。

## 7. rules.json（高级）

给主题作者用于覆盖适配器没有覆盖到的控件。只允许视觉操作。

```json
{
  "rules": [
    {
      "app": "qq",
      "surface": "chat",
      "match": { "class": "*.TitleBarView", "id": "title_bar", "idContains": "title", "text": null, "depth": [0, 12] },
      "apply": { "background": "@material/glass", "alpha": 0.95, "textColor": "@color/textPrimary",
                 "tint": "@color/icon", "radius": 16, "elevation": 0 }
    }
  ]
}
```

- `match` 字段全部为“与”关系：`class`（全名或 `*` 通配，含父类匹配）、`id`（资源条目名，宿主资源名被混淆时无效）、`idContains`、`text`、`contentDescription`、`depth`（在 DecorView 下的深度范围）。
- `apply` 允许：`background`、`foreground`、`alpha`（0.2–1）、`textColor`、`hintColor`、`tint`、`radius`、`elevation`、`font`。不允许改可见性、尺寸、点击行为。
- 规则按顺序匹配，后面的覆盖前面的同名属性。每页规则数上限 128。

## 8. 降级与安全

- `liquid` 需要 Android 13（API 33）以上的 RuntimeShader；`frosted` 需要 Android 12（API 31）以上的 RenderEffect。不满足时依次降级，最终为 `tint` 纯色。
- 视频、动态图、粒子、视差在省电模式、低内存设备、应用退到后台或熄屏时暂停或改为静态 `poster`/首帧。
- 素材加载按屏幕尺寸下采样；单张位图上限为屏幕像素数的 1.5 倍。
- 引擎读取主题时任何字段无效只忽略该字段并记录告警，不影响其他字段。

## 9. 打包产物（运行时 bundle）

管理器把“当前方案”（底包 + 子主题 + 混搭 + 用户覆盖）解析成单一的运行时 bundle 交给宿主进程，宿主不做继承解析：

```
active.vbundle (ZIP，素材条目使用 STORED 不压缩，便于按偏移直接读取和播放视频)
  resolved.json      合并后的完整样式，所有引用已展开，素材引用已改写为 bundle 内路径
  rules.json         合并后的规则
  index.json         素材表：路径、大小、SHA-256、媒体类型、宽高
  a/<sha256>.<ext>   去重后的素材
```

`resolved.json` 带 `bundleVersion`、`generatedAt`、来源主题列表（id@version），宿主据此判断是否需要重载。
