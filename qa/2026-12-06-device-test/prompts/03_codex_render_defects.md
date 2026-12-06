你是 Codex，继续和 Claude 协作验证 Velum（当前目录是源码，只读，不改文件、不联网、不碰 adb）。上一轮你的根因分析在 ../codex_rootcause.md。下面是新的真机观察，请逐条从代码里找最可能的根因，并给出修复建议（只描述，不改代码）。中文，简短，每条带 文件:行号；不确定就给出排查顺序。

环境：Android 17/SDK 37，1280x2772 @504dpi，Vector v2.2 modern；主题“樱花”（底包 棱镜玻璃），已推送 #1；系统深色→后来切浅色。

微信 8.0.80（适配 37/39，缺 list.conversation.recycler、transparent.dynamicDraw）——主题“部分生效”：
W1. dumpsys View 树里 OverlayLayer 是 1280x2526，但其子视图 BackgroundLayerView、ParallaxWallpaperView、ParticleLayerView、DecorationLayerView、TouchEffectLayer 全部是 0,0-0,0（零尺寸）。结果：没有渐变背景、没有花瓣粒子。
W2. 顶栏：状态栏下方出现约 160px 的黑色/空白带，然后是一个被撑得很高的玻璃顶栏（主页约 480px 高，聊天页约 300px），“我”页的玻璃顶栏把头像昵称区域盖住。
W3. 图标：主页右上角“+”变成一个小 ⊘ 圆斜杠；其它标签页“+”变成“›”；聊天页右上“…”变成“→”；聊天输入栏的表情按钮变成椭圆斜杠，“+”变成方框斜线 ◪。像是图标资源解析失败的占位/错误映射。
W4. 主页底栏（LauncherUIBottomTabView）通讯录/发现/我 三个图标像是原生图标与替换图标叠画在一起（深浅模式都复现）；切到其它标签页后又正常。
W5. 聊天气泡完全没被替换（仍是微信默认灰/绿），尽管 chat.bind/chat.recycle 都已定位。
W6. 系统深浅切换时微信不重启就跟随切换（好）。
W7. 工作室开“实时同步”，把底栏样式从“贴底”改为“悬浮”：微信不重启（pid 不变）界面立即变化，但变化是“丢样式”——列表行内缩消失、粉色时间标签消失、底栏图标恢复正常，且没有出现悬浮底栏；冷启动后这些样式又全回来，悬浮底栏出现但被压在原生底栏下方/屏幕底边外，只露出一截。

QQ 9.3.90（适配 84/84）——主题完全不生效：
Q1. 冷启动后 View 树里没有任何 Velum 视图（无 OverlayLayer），但主线程有 HostEngine$heartbeat；QQ 主界面是 SplashActivity，View 树里确实有 QQTabLayout、ClipSkinnableRecycleView、MainFragment，所以 QqAdapter 的 HOME 判定应能成立。微信同一时间段同一推送却生效了，因此“宿主没读到 bundle 指针”需要解释为什么只在 QQ 发生。请重点看 QQ 侧：QqAdapter/QqRuntime 的页面判定时机（SplashActivity 在 onCreate/onContentChanged 时可能还是启动页 STARTUP 或被判为 login→excluded，之后切到 HOME 时是否会重新触发装饰）、bootstrap、Activity 合格性判断、QQ 主题模式（简洁/动态主题/super theme）导致的关闭路径、以及 QQ 自身浅色主题与系统深色不一致时的处理。给出最可能的 1–2 个原因和区分方法。
Q2. 另外观察到：启用 Velum 后，QQ 主进程在后台多次被系统以 "Sync transaction while frozen" 杀掉（被广播拉起后约 12 秒又被杀，循环 4 次），整个开机日志里只有 QQ 有这种 kill，微信同时段在后台未被杀。请判断 Velum 是否可能导致（例如 RemotePreferences 监听回调、ContentProvider/Binder 同步调用、heartbeat 等让冻结进程收到同步 binder），还是更像 QQ 自身 MSF→主进程 IPC 与 ROM 冻结策略的问题。

最后一条消息只输出答案 Markdown，按 W1…W7、Q1、Q2 分节。
