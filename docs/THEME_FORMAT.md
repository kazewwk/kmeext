# Kmeext 主题包格式（format 1）

本文是主题包的规范来源。`core/theme` 的解析、继承、混搭、校验和打包都以本文为准；改格式先改本文。

## 1. 文件结构

主题包是 ZIP 文件，扩展名 `.kxtheme`。导入时也接受旧的 `.vtheme`，并将主题 ID 与 `extends.id` 中的 `velum.` 前缀映射为 `kmeext.`。根目录：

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
  "extends": { "id": "kmeext.base.glass", "version": ">=1.0.0" },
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
| `id` | 是 | `^[a-z0-9]+([._-][a-z0-9]+)*$`，3–96 字符；`kmeext.` 前缀保留给内置主题 |
| `name` | 是 | 字符串或多语言对象；多语言对象按 当前语言 → `en` → 第一个键 回退 |
| `version` | 是 | 语义化版本 |
| `versionCode` | 否 | 正整数，用于同 id 升级判断，缺省按 `version` 比较 |
| `kind` | 是 | `base`（底包）或 `sub`（子主题） |
| `extends` | sub 必需 | 父主题 id 与版本范围（`=1.2.0`、`>=1.0.0`、`^1.2`、`*`）。base 也可以继承另一个 base |
| `targets` | 是 | `qq`、`wechat` 的非空子集 |
| `minEngine` | 否 | 需要的最低引擎版本，缺省 1 |

底包定义完整的结构和默认样式（每个界面槽位都有合理取值，可单独使用）；子主题只写要改的部分，通常是素材和配色。

## 3. theme.json

顶层八个节，均可省略：

```json
{
  "tokens":      { },
  "surfaces":    { },
  "components":  { },
  "icons":       { },
  "layout":      { },
  "decorations": { },
  "effects":     { },
  "apps":        { "qq": { }, "wechat": { } }
}
```

`apps.qq`、`apps.wechat` 的结构与顶层相同（不含 `apps`），只对对应应用生效，合并在顶层之上。

### 3.1 值与引用

- 颜色：`#RGB`、`#ARGB`、`#RRGGBB`、`#AARRGGBB`，或 `rgba(255,122,162,0.6)`。
- 尺寸：数字，单位 dp；字号单位 sp。
- 引用：以 `@` 开头的字符串引用 tokens，例如 `@color/primary`、`@radius/card`、`@material/glass`、`@font/title`。引用可链式，深度 ≤ 8，成环报错。
- 素材：`assets/` 开头的相对路径，按继承链查找（第 5 节）。
- 素材分辨率档位：任何素材位置都可写成对象 `{ "hd": "…", "fhd": "…", "qhd": "…" }`。引擎按屏幕短边像素选首选档（≤ 720 → hd，≤ 1080 → fhd，其余 → qhd），首选档缺失时按 qhd → fhd → hd 回退。只给字符串等同于三档相同。
- 文本：用户可见的文字（如输入框占位文字、列表标签文字）可写字符串或多语言对象，规则同 manifest 的 `name`。
- 深色模式：任何对象都可带 `"dark": { … }` 子对象，宿主处于深色模式时合并到该对象之上；`tokens.dark` 同理。
- 状态：图片或颜色可写成状态对象 `{ "normal": …, "pressed": …, "selected": …, "disabled": … }`，缺省状态回退到 `normal`。

工作室「配色」的深色模式写入 `theme.json` 顶层的 `darkMode`，混搭方案可以在
`mix.json.overrides.darkMode` 中覆盖。可选值如下。

| 值 | 工作室 | 深色宿主上的效果 |
|---|---|---|
| `automatic` | 自动暗化（默认） | 合并主题的 `dark` 定义。Kmeer 转换器会生成深色配色和页面遮罩。 |
| `sameAsLight` | 与浅色相同 | 使用浅色视图和浅色规则。应用主题字色时仍根据宿主背景校正对比度。 |
| `backgroundOnly` | 只用背景图 | 只应用页面静态图、动图、视频或轮播及其几何和暗化遮罩，文字、控件和导航沿用宿主。 |

`surfaces.<page>.dim` 为 0–1，黑色遮罩绘制在页面背景的上方和前景素材的下方。
图片层可用 `foreground: true` 标记前景，漂浮精灵层自动视为前景。
`surfaces.<page>.special[].dim` 以同样方式控制触发背景。Kmeer 自动暗化默认使用
0.40 遮罩，可取到图片样本时按平均亮度在 0.30–0.55 内调整。原图和视频字节保持原样。
`components.bubble.self/peer.imageDim` 仍可显式指定气泡九宫格的像素暗化，范围为 0–1。
自动生成的深色定义保留气泡原图与前景素材。

Kmeer 深色表面优先延用主题有色强调或标题的色相，再回落到背景图的平均色相。
卡片、行底和输入栏使用 18% HSL 饱和度、16% 亮度与 0.80 不透明度，标题栏和底栏
使用 0.72 不透明度。分隔线亮度为 28%，不透明度为 0.60。正文、次要和弱化文字
分别使用 `#F3F1F6`、`#C9C4D2`、`#9C96A8`。采样区域对比度不足时将表面亮度降到
13%，渲染时仍按实际背景保护文字对比度。自动深色定义沿用浅色布局。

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

- `scale`：`crop`（等比铺满裁切）、`fit`（等比容纳）、`inside`（等比容纳但不放大）、`stretch`（宽高分别填充）、`tile`、`none`、`scroll`（见下）。`align`：`center`、`top`、`bottom`、`left`、`right` 及组合如 `top-left`；`crop`/`fit`/`inside` 都按 `align` 取锚点。视频与图片共用这套取值。
- `scroll`：长图按宽度等比缩放；比视口高时露出 `anchor` 一端（`top` 或 `bottom`，默认 `top`）。`follow: true` 时随页面主列表滚动按比例移动（最多移动到另一端），用于长图卷轴效果。
- `parallax`：随陀螺仪偏移的比例（0–0.15），0 关闭。
- `animated` 支持 GIF、动态 WebP、APNG。`video` 支持设备可硬解的 MP4（H.264/H.265）与 WebM（VP9）。
- `video.volume`：0–1，默认 0（静音）。非 0 时只在该页面可见且宿主处于前台时出声，进入通话、播放语音消息或其他应用请求音频焦点时自动静音。
- `enter`：图层首次出现的动画，`none`、`fade`、`rise`（自上方 66dp 处、纵向 0.96 倍缩放回弹到原位，位移与缩放 888ms、透明度 999ms，回弹插值），可带 `"enterDuration"` 覆盖时长。
- `visibility`：页面切换时图层显隐的透明度动画时长，`{ "show": 800, "hide": 200 }`（毫秒），默认即此值。
- 视频与动图的播放由引擎统一调度：同一时刻只播放可见页面的图层（主页、聊天、侧栏各自独立），其余暂停并在超过 30 秒不可见后释放解码器。
- `slideshow` 的 `swipe` 指在主界面左右切 Tab 时换图（对应 Kmeer 的“侧滑换图”）。
- `layers` 自下而上叠加，最多 6 层。
- 多层背景中的图片 `dim` 只暗化该图片的不透明与半透明像素。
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
- `liveWallpaper: false` 在当前页面关闭主题的视差壁纸层。
- `transparent: true` 让宿主页面的不透明容器变透明，露出 Kmeext 背景层；为 false 时只换宿主自身背景。
- `perConversation: true` 允许用户在聊天页给单个会话单独设背景（存在用户覆盖层，不写入主题包）。
- 页面键由适配器识别。两款应用共有：`main`、`chat`、`contacts`、`settings`、`profile`、`splash`（启动页）、`secondary`（二级列表页，如群助手、服务号列表）、`other`（其余可识别但未单列的页面）；QQ 独有 `drawer`（侧栏）；微信独有 `moments`、`discover`。未识别的页面使用 `global`，`other` 未设置时也回退到 `global`。
- 每个页面可带 `statusBar`：`{ "color": "#…", "icons": "light|dark|auto" }`，只改系统栏颜色与图标深浅。
- `splash` 额外字段：`logo`（图片，覆盖在启动背景中央偏上）、`loginButton`（登录页按钮底图）。

聊天彩蛋背景：消息中出现关键词时临时替换聊天背景，离开该会话后恢复。

```json
"surfaces": {
  "chat": {
    "special": [
      { "keywords": ["生日快乐", "happy birthday"], "match": "contains",
        "background": "assets/bg/birthday.webp", "duration": 0, "scope": "input|received|sent|any",
        "caseSensitive": false }
    ]
  }
}
```

- `scope`：`input`（输入框里正在输入的文字，Kmeer 的彩蛋即此方式）、`received`、`sent`、`any`（默认，已渲染消息与输入框）。
- `duration` 为保持秒数，0 表示直到离开会话或输入框不再包含关键词；`caseSensitive` 默认 false；最多 16 组、每组最多 8 个关键词。
- 切换时原背景 200ms 淡出、彩蛋背景 800ms 淡入（与 `visibility` 默认值一致）。
- 只在内存里匹配当前屏幕上已渲染的消息文本与输入框文字，不保存、不上传任何内容。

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

细分组件（均可省略，字段缺省时沿用宿主原样或上面的通用组件）：

```json
"components": {
  "listItem": {
    "card": { "background": "assets/card/item.9.png", "inset": [10, 4, 10, 4] },
    "titleColor": "#FF000000", "timeColor": "#FF888888", "timeBackground": "#FFFDE0A8",
    "contentColor": "#FF888888", "extraColor": "#FFFF4D4D",
    "badge": { "color": "#FFFF4D4D", "textColor": "#FFFFFFFF", "mutedColor": "#FFBCC2CF", "mutedTextColor": "#FFFFFFFF" },
    "tag":   { "text": "MIKU", "textColor": "#FFFFFFFF", "background": "#FF99DAF0" },
    "swipe": { "delete": { "background": "assets/card/swipe.9.png", "textColor": "#FF000000" },
               "markUnread": { }, "pin": { } }
  },
  "popupMenu":   { "background": "assets/card/popup.9.png", "textColor": "#FF000000" },
  "chatTitle":   { "textColor": "#FFFFFFFF", "nickname": "#FF000000", "nicknameExtra": "#FF888888" },
  "chatTips":    { "unread": { "background": "assets/card/tip.9.png", "textColor": "#FF000000" },
                   "newMessage": { "background": "assets/card/tip.9.png", "textColor": "#FF444444" } },
  "messageMenu": { "background": "#AAA8B6EA" },
  "morePanel":   { "background": "#00000000" },
  "inputField":  { "background": "assets/card/edit.9.png", "textColor": "#FF000000",
                   "hintColor": "#FF888888", "hintText": { "zh": "说点什么吧" } },
  "contacts":    { "itemTextColor": "#FF000000", "topCard": { "background": "assets/card/contact.9.png", "textColor": "#FF000000" } },
  "drawerPanel": { "profileCard": "assets/card/nick.9.png", "menuBackgrounds": ["#FFFFFFFF", "#FFFFFFFF", "#FFFFFFFF"],
                   "menuTextColor": "#FF000000", "nameTextColor": "#FF000000", "bottomBar": "assets/card/side-bottom.9.png" },
  "settingsPage":{ "itemBackground": "assets/card/setting.9.png" },
  "secondary":   { "itemBackground": "assets/card/secondary.9.png" },
  "dialog":      { "background": "assets/dialog/bg.9.png", "divider": "assets/dialog/line.9.png",
                   "titleColor": "#FFFFFFFF", "contentColor": "#FFFFFFFF", "buttonTextColor": "#FFFFFFFF",
                   "button": "assets/dialog/button.9.png", "buttons": ["…", "…", "…", "…"] }
}
```

- `listItem.card.inset` 是卡片背景相对条目边界的内缩（dp），用 Drawable 内缩实现“悬浮卡片”效果，条目的点击区域不变。
- `badge.muted*` 用于免打扰会话的未读数；`tag` 是置顶会话前的自定义标签；`swipe` 对应会话左滑露出的三个操作按钮。
- 气泡可额外给 `pressedImage` 与 `textColor` 状态对象（`{ "normal": …, "pressed": … }`）。
- `dialog.buttons` 按宿主对话框按钮顺序逐个覆盖 `button`，最多 4 个。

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

- 粒子 `preset`：`snow`、`sakura`、`rain`、`bubbles`、`stars`、`fireflies`、`confetti`、`float`、`custom`。给了 `sprites` 时用图片，否则用预设的矢量形状。`float` 是“漂浮物”：默认 16 个精灵、缩放 0.2–1.0、随机速度与透明度，自上而下飘落，出界后回到顶部。
- 粒子 `sensor`：`none`（默认）或 `gyro`，`gyro` 时横向位置随陀螺仪偏移。
- `layer: back` 画在背景层与内容之间，`front` 画在内容之上且不拦截触摸。
- `liveWallpaper` 是基于分层图片和陀螺仪/滚动的视差动态壁纸，作为 `global` 背景之上的一层。

### 3.7 icons（图标）

逐个替换宿主图标。值为图片、状态对象（`normal`/`pressed`/`selected`/`disabled`），或 `{ "tint": "#…" }` 只改着色；`"none"` 表示保留宿主原图。
QQ 聊天的图片图标默认保留原色。单色资源可在图片分档对象声明 `{"qhd":"assets/icon.png","tintable":true}`，允许对比度校正。


```json
"icons": {
  "titleBar.back": "assets/icons/back.png",
  "titleBar.backUnread": "assets/icons/back-unread.png",
  "tab.message": { "normal": "assets/icons/msg.png", "selected": "assets/icons/msg-on.png" },
  "input.send": { "normal": "assets/icons/send.png", "disabled": "assets/icons/send-off.png" },
  "list.pinned": "assets/icons/pin.png",
  "chatStatus.online": "assets/icons/online.png"
}
```

标准键（适配器负责定位；某个宿主版本找不到的键会被忽略并在管理器里提示）：

| 区域 | 键 |
| --- | --- |
| 顶栏 | `titleBar.back`、`titleBar.backUnread`、`titleBar.menu`、`titleBar.search`、`titleBar.add`、`titleBar.logo`、`titleBar.avatarFrame` |
| 底栏 | `tab.message`、`tab.contacts`、`tab.discover`、`tab.me`、`tab.channel`、`tab.video` |
| 加号菜单 | `popup.groupChat`、`popup.addFriend`、`popup.scan`、`popup.fileTransfer`、`popup.pay` |
| 会话列表 | `list.pinned`、`list.unreadDot`、`list.muted` |
| 聊天顶栏状态（QQ） | `chatStatus.online`、`chatStatus.away`、`chatStatus.busy`、`chatStatus.dnd`、`chatStatus.qme`、`chatStatus.listening`、`chatStatus.typing`、`chatStatus.other` |
| 聊天提示 | `chatTips.unread`、`chatTips.newMessage` |
| 输入栏 | `input.voice`、`input.album`、`input.camera`、`input.redPacket`、`input.emoji`、`input.more`、`input.send`、`input.panel` |
| 更多面板 | `panel.<宿主条目>`，可用条目由适配器列出 |
| 侧栏（QQ） | `drawer.settings`、`drawer.help`、`drawer.groups`、`drawer.wallet`、`drawer.files`、`drawer.favorites`、`drawer.scan`、`drawer.checkIn`、`drawer.checkedIn`、`drawer.avatarFrame`、`drawer.back` |
| 联系人 | `contacts.newFriend`、`contacts.groupNotice`、`contacts.arrow` |
| 设置页 | `settings.arrow`、`settings.avatarFrame`、`settings.item.<宿主条目>` |
| 二级页 | `secondary.left`、`secondary.right` |
| 对话框 | `dialog.close` |

### 3.8 layout（安全的布局微调）

只允许下列不影响交互的调整，用容器内边距、占位高度与 Drawable 内缩实现，不移动、隐藏或缩放任何可点击控件：

```json
"layout": {
  "main":   { "headerHeight": 120, "listInset": 10, "listOffset": -20 },
  "chat":   { "headerHeight": 200 },
  "drawer": { "headerHeight": 160 }
}
```

- `headerHeight`（0–320dp）：页面顶部贴边装饰图的可用高度，不含状态栏 inset。未指定时，装饰图按自己的尺寸绘制。此值只用于装饰图层，不改变宿主工具栏的位置、内边距或列表偏移。
- `listInset`（0–24dp）：列表两侧内边距，配合 `listItem.card` 形成悬浮卡片列表。
- `listOffset`（-48–48dp）：列表整体的纵向偏移，用于与装饰图衔接。
- 超出范围的值被截断并记入告警。

### 3.9 decorations（装饰图层）

在页面上叠加不拦截触摸的装饰图片，用于顶部插画卡片、头像框、角落点缀等：

```json
"decorations": {
  "main": [
    { "src": "assets/deco/header.webp", "anchor": "top", "height": 120, "inset": [0, 0, 0, 0],
      "scale": "crop", "layer": "back", "fadeOnScroll": true, "enter": "fade" }
  ],
  "drawer": [ { "src": "assets/deco/drawer-top.9.png", "anchor": "top", "height": 160, "layer": "back" } ]
}
```

- `anchor`：`top`、`bottom`、`top-left`、`top-right`、`bottom-left`、`bottom-right`、`center`；`width`/`height` 缺省时按图片比例与页面宽度计算。
- `layer`：`back`（背景层之上、内容之下）或 `front`（内容之上，不拦截触摸，请避免遮挡文字）。
- `fadeOnScroll`：主列表向下滚动时淡出。
- `yieldTo: "pageBackground"`：子主题或后续混搭层为当前页提供 `surfaces.<page>.background` 时隐藏此继承装饰。按当前宿主和深浅模式取值。同层定义的背景、仅从 `surfaces.global` 继承的背景以及为空或 `none` 的页面背景不会触发隐藏。
- 每个页面最多 8 个装饰。

### 3.10 页面背景叠层与 Kmeer 兼容字段

主页、聊天和侧栏分别写入 `surfaces.main`、`surfaces.chat`、`surfaces.drawer`。背景数组最多六层，数组顺序从后往前绘制。子层可设 `z`（整数，默认 0）和 `visible`（布尔值，默认 true）。按 `z` 由小到大排序，同值保持数组顺序。各层分别使用自己的缩放和锚点。静态图放在视频下层，会在视频首帧前、视频空白区和视频不可用时继续显示。额外的前景图可放在更高的 `z`。独立的前景控件仍可通过 `decorations` 设置。

```json
{
  "type": "layers",
  "layers": [
    { "type": "image", "src": "assets/base.png", "scale": "scroll", "anchor": "bottom", "shortImageAnchor": "bottom", "follow": true, "blur": { "mode": "kmeer" } },
    { "type": "video", "src": "assets/loop.mp4", "z": 10, "scale": "inside", "geometry": "kmeer", "volumeSwitch": 1, "enter": "rise" },
    { "type": "image", "src": "assets/front.png", "z": 20, "scale": "fit", "align": "top" },
    { "type": "image", "src": "assets/sprite.png", "z": 30, "particles": { "mode": "kmeer", "spriteScale": 1 } }
  ]
}
```

- 滚动图片的 `anchor` 决定长图的初始端，`follow: true` 随宿主列表从该端滚向另一端。`shortImageAnchor` 可独立指定短图的 `top` 或 `bottom`，省略时沿用 `anchor`。导入 mode 0 用长图底部、短图顶部，mode 1 用顶部，mode 4 用长图及短图底部。
- `blur: {"mode":"kmeer"}` 将原图宽高分别取整除以 8（每轴至少 1 像素），再施加半径 25 像素的位图模糊。此模式共享解码缓存，不依赖视图尺寸，并受单张图片的像素上限约束。数字形式的 `blur` 沿用原先以 dp 指定半径的行为。
- 视频的 `geometry: "kmeer"` 仅修改 `inside`。视频高度同时不超过视图宽和高时保持原尺寸，否则使用两轴适配比中的较小值。`volumeSwitch` 接受有限数字，1 为满音量，其他值静音。显式 `volume` 优先。视频 `rise` 从第一个可显示的画面开始，位移和缩放默认 888ms，透明度默认 999ms。
- `particles: {"mode":"kmeer","spriteScale":1}` 将图片作为漂浮精灵绘制。16 个精灵使用 0.2–1.0 的随机缩放、40–80dp/s 的下落速度及 100–254 的 8 位透明度。精灵不旋转，出界后从顶部重生。`spriteScale` 乘到原图尺寸上。加速度计第 0 轴除以 20 作为横向偏移量，离页或隐藏时停止更新。

### 3.11 素材选择、气泡和文字

- 档位对象可加 `"preferred": "auto"`、`"hd"`、`"fhd"` 或 `"qhd"`。`auto` 由宿主按目标屏幕密度选择。依次尝试首选档、QHD、FHD、HD 并去掉重复路径。该选项可用于 Kmeer 的指定首选档。渲染器的图片、视频及九宫格在首选媒体读取或解码失败后继续回退。
- `components.bubble.self/peer.autoNinePatch: true` 对普通 PNG 路径也尝试九宫格解析，强制首选 QHD，并用于 `image` 的各状态及 `pressedImage`。优先用有效的 compiled chunk，其次用黑色引导边，最后用显式 `insets`。原始图片像素决定边距和引导坐标。按压图和普通图共用普通图的布局边距。`components.bubble.applyTo` 可包含 `voice`。
- 文字状态另支持 `focused`、`windowFocused` 和 `enabledFocused`。Android 按 `disabled`、`pressed`、`selected`、`enabledFocused`、`focused`、`windowFocused`、`normal` 顺序匹配已定义的状态。气泡的 `textColor` / `linkColor`、标题的 `textColor` / `linkColor`、聊天标题的 `textColor` / `nickname` / `nicknameExtra` / `linkColor` 可分别配置。无效颜色视为未设置。读取主题时会从组件文字色覆盖项中去掉无效字符串，保留底包的有效颜色。运行时缺少正常色时沿用该 View 的原色。

### 3.12 彩蛋、列表布局与实验性音频

- `surfaces.<page>.specialEnabled` 为布尔值，缺省为 true。关闭时清理彩蛋和计时器。规则的 `keywords` 为主题默认词，宿主可按规则传入自定义词，使用追加或覆盖。空的覆盖列表停用该规则。主题默认词和自定义词各最多 8 个，按规则的大小写设置去重。`display: "swap"` 将主背景换为彩蛋背景，退出后恢复。`"overlay"` 显示在主背景上。缺省 `swap`，保持原有页面行为。默认以 800ms 显示、200ms 隐藏。
- `layout.<page>.preset` 保留导入的布局模式整数，供宿主选择视图排列。`listTopFade`、`listBottomFade` 是列表首尾各自的透明过渡长度。`fadeUnit` 缺省为 `dp`，也接受 `px`，宿主绘制时按原单位换算。`headerClipTop` 是头部顶部裁切量（dp）。`avatarVisible` 可控制该页面头像显隐，聊天可用 `selfAvatarVisible`、`peerAvatarVisible` 分别覆盖。均可省略。裁切量与渐隐高度范围为 0–320dp。宿主需提供列表、头部和头像绑定。
- `effects.audio`（实验性）是事件到音频素材的对象，键为 `ring.1`、`ring.10000`、`ring.10001`、`ring.10002`，值为素材路径或档位对象。可用扩展名为 `mp3`、`ogg`、`wav`、`m4a`、`aac`、`flac` 和带音轨的 `mp4`。当前解析并保存这些资源，供后续宿主音频接入。

### 3.13 Kmeer 宿主兼容槽位

- Kmeer 会话行统一使用 `components.listItem.card.background`。优先按普通行背景、首页卡片、置顶行背景、消息盒背景的顺序择一。置顶状态沿用标签和图标。头像框每个可用密度档位的中心必须全透明，默认头像与带实心中心的装饰不参与映射。
- `conversion-report.json` 为每项记录 `mapped`（已映射）、`base`（使用底包）、`ignored`（忽略）或 `unmapped`（真正未映射），并保留原因和可确定的目标槽位。只有实际底包提供对应内容时才记录为 `base`。

- `surfaces.<page>.backgroundVisible` 为 false 时隐藏页面主背景。Kmeer 子主题的层数组在继承时按 `z` 覆盖同层，保留父包的其他层，`"$replace": true` 可替换整个背景。这条例外仅用于 `kmeer.sub.*` 的继承。转换器可写没有 `type` 与 `src` 的同层参数增量，父包有该层时才生效。`specialImagePatch`、`specialTrigger` 分别覆盖继承彩蛋的图片参数、分组触发词，`specialReverse` 对调主背景和彩蛋。解析产物使用普通的 `background` 和 `special` 字段。
- `layout.<page>.kmeerModule` 记录底包的模块 ID。`layout.main.collapsedListHeight` 是折叠列表高度（dp），`layout.main.menuAtRight` 是首页菜单按钮的方向。`decorations.<page>[].topInsetWidthRatio` 以页面宽度乘此比例并加到装饰的上内缩。
- `components.bubble.self/peer.drawableInset` 为四边有符号 dp 偏移，作用在气泡 Drawable。Kmeer 宿主按 `C1917.draw` 分别取整配置值和固定修正，四边向内修正依次为 −0.5、+1.6、−0.5、+1.6 dp。气泡图片的 `insets` 依然是源图像素，文字 padding 独立设置。
- `components.searchBar.left/center/right` 是搜索条三段背景。`components.listItem.pinnedBackground`、`timeDivider`、`messageBoxBackground` 分别用于置顶会话项、时间前分隔线和消息盒子容器。`components.inputBar.buttonsBackground` 用于输入栏快捷按钮区。
- `components.drawerPanel.foregroundStart/foregroundEnd` 是抽屉左右前景，`profileCardTop/profileCardBottom` 是资料区域的上下卡片，`menuDivider` 是分组分隔线。`actions` 按动作名（`checkIn`、`scan`、`settings`、`help`、`wallet`、`groups`、`favorites`、`files`）接受 `VisualStyle`。
- 增补的图标键有 `tab.expand`、`list.unpinned/expand/collapse/expandBottom/unreadDotActive`、`drawer.expand/refresh/helpArrow/walletArrow/groupsArrow/favoritesArrow/filesArrow`。宿主按其有对应界面的控件读取。接线清单见 [Kmeer 槽位](research/kmeer-slots.md#第二阶段槽位的-qq-绑定)。

- QQ 首页 `layout.main.foldedByDefault` 是设备尚无已保存选择时的初始折叠态。`foldControlHeight` 用 dp 标明已经包含在 `collapsedListHeight` 里的独立控件条高度，茶模块为 40。导入器按 `5 + 80 × 行数 + 控件条高度` 输出 NT 折叠高度。
- `layout.main.floatingTabButton` 可提供 `size`、`bottom` 和可选 `end`（均为 dp）。省略 `end` 时居中，并在导航安全区上方计算底部间距。`layout.main.floatingTabBar` 可指定 `height`、`bottom`、`side` 和可选的固定 `width`（均为 dp）；固定宽度时使用右侧锚点，省略时按两侧间距填充。
- `layout.contacts.contactRowHeight`、`contactCardInset`、`contactGroupInset` 分别为联系人行高度、卡片起始缩进、分组标题横向间距，均用 dp。字段缺省时沿用宿主或已知 Kmeer 模块的默认值。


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
  "base": "kmeext.base.glass",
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

- `match` 字段全部为“与”关系：`class`（全名或 `*` 通配，含父类匹配）、`id`（资源条目名，宿主资源名被混淆时无效）、`idContains`、`srcName`（ImageView 当前图片的资源条目名）、`text`、`contentDescription`、`tag`（View tag 的字符串值）、`depth`（在 DecorView 下的深度范围）。微信的资源条目名大多被混淆，规则应优先使用 `class`、`contentDescription` 与 `srcName`。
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
active.kxbundle (ZIP，素材条目使用 STORED 不压缩，便于按偏移直接读取和播放视频)
  resolved.json      合并后的完整样式，所有引用已展开，素材引用已改写为 bundle 内路径
  rules.json         合并后的规则
  index.json         素材表：路径、大小、SHA-256、媒体类型、宽高
  a/<sha256>.<ext>   去重后的素材
```

`resolved.json` 带 `bundleVersion`、`generatedAt`、来源主题列表（id@version），宿主据此判断是否需要重载。由管理器导入的 MP4/WebM 视频可作为单个不超过 200 MiB 的 STORED bundle 条目；导出为 `.kxtheme` 时按第 1 节的 64 MiB 单条目上限校验。
