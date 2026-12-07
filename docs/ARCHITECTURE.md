# Kmeext 架构

## 1. 原则

1. **只加视觉层**。不替换宿主的 Activity/Fragment/适配器，不改点击、导航和数据逻辑。所有改动是：换背景/前景 Drawable、改颜色和字体、插入不拦截触摸的渲染层、包装宿主自己的绘制。
2. **一套主题驱动两款应用**。主题包描述“槽位”（页面、组件、特效），适配器负责把 QQ 或微信的具体控件映射到槽位。
3. **数据驱动适配**。宿主类名靠 DexKit 特征查找，结果按宿主版本缓存；查找失败的功能单独停用，不影响其他功能。
4. **随时可退**。每个 Hook 隔离异常并计数，连续出错自动停用；宿主连续崩溃进入安全模式。

## 2. 模块划分

```
kmeext/
├─ core/theme          纯 Kotlin/JVM：主题模型、解析、校验、继承、混搭、ZIP 导入导出、bundle 读写
├─ core/kmeer          纯 Kotlin/JVM：Kmeer 主题容器（.cmo.png）与适配包默认资源库的读取，转换为 Kmeext 主题
├─ android/render      Android 库：背景（静态/动图/视频/幻灯片/分层/视差）、毛玻璃、液态玻璃、
│                      NinePatch 解析、粒子、触摸反馈、页面过渡、帧率与功耗调度
├─ android/engine      Android 库：宿主侧运行时——加载 bundle、页面识别、槽位样式应用、
│                      规则引擎、Hook 包装与熔断、安全模式、DexKit 查找与缓存框架、日志
├─ adapters/qq         QQ（含 NT）适配：进程筛选、页面映射、finder 定义、Hook 安装
├─ adapters/wechat     微信适配：同上
├─ app                 模块 APK：libxposed 入口 + 管理器（Compose）：主题库、导入导出、
│                      混搭、可视化编辑器、实时预览、宿主状态与日志、设置
└─ tools/finder-verify JVM 工具：在桌面上用 DexKit 对真实 APK 跑 finder，CI 中做适配回归
```

依赖方向：`app → adapters/* → engine → render → core/theme`。`core/theme` 不依赖 Android，可以在 JVM 上做完整单元测试；管理器的预览与宿主运行时共用 `render` 和 `engine`，保证所见即所得。

## 3. 运行时流程（宿主进程）

1. libxposed 回调进入模块入口，按包名选择适配器，只在主 UI 进程启用。
2. 拿到宿主真正的 ClassLoader（QQ、微信都有自己的加载链/热补丁），初始化 DexKit 缓存：命中则直接得到类/方法描述符；未命中时在后台线程查找，查找完成前只启用不依赖混淆类的功能（全局背景、字体、过渡、触摸反馈等）。
3. 通过 libxposed 远程文件读取管理器生成的 `active.kxbundle`，解析 `resolved.json`，建立素材索引；监听远程配置变化实现热重载。
4. 安装两类 Hook：
   - **框架层 Hook**（类名稳定）：Activity 生命周期、`Window`/`DecorView`、`TextView`/`Paint` 字体、触摸分发等。负责背景层插入、透明化、字体、过渡、触摸特效、规则引擎。
   - **宿主层 Hook**（经 DexKit 定位）：聊天气泡、TabBar、标题栏、输入栏、头像、列表项等宿主自定义控件。
5. 每个页面的渲染栈：

```
DecorView
├─ KmeextBackgroundLayer   背景（视频/动图/图片/幻灯片/视差）+ 后层粒子
├─ 宿主内容（透明化后）    其中的顶栏/底栏/输入栏/气泡使用 Kmeext 的 Drawable（毛玻璃/液态玻璃/NinePatch）
└─ KmeextOverlayLayer      前层粒子、触摸特效（不拦截触摸）
```

## 4. 配置与素材传递

- 管理器负责一切重活：解析主题、继承与混搭、校验、生成 `active.kxbundle`，以及（可选）对已安装宿主 APK 预跑 DexKit，把结果写成适配缓存。
- 传递通道：libxposed 远程首选项（小配置、开关、版本号）+ 远程文件（bundle、适配缓存）。宿主进程只读。
- bundle 内素材不压缩存放，宿主按偏移直接解码图片、用文件描述符加偏移播放视频，不再额外解压。

## 5. 稳定性

- `SafeHook`：所有 Hook 回调包一层 try/catch，按功能键计数异常，超过阈值在本次进程内停用该功能并上报。
- 安全模式：宿主启动时写启动标记，稳定运行 15 秒后清除。连续 2 次未清除 → 停用重特效（视频、玻璃、粒子）；连续 3 次 → 停用全部 Hook，仅保留恢复入口，直到用户在管理器里重置。
- 功能分级：自动检测 API 级别、内存等级、低内存设备、省电模式和温控状态，选择 `high/medium/low` 档；用户可手动覆盖。

## 6. 性能策略

- 背景层：位图按屏幕下采样并使用硬件位图；视频硬解，页面不可见/熄屏/后台时暂停并释放；动图限帧。
- 玻璃：API 31+ 用 RenderNode 录制背后内容 + RenderEffect 模糊，按缩放后的尺寸处理，只在内容失效时重录；API 33+ 用 RuntimeShader 做折射/高光/色散。
- 粒子与特效：单一 Choreographer 驱动，统一帧率上限（默认 30fps），不可见时停止回调。
- 适配缓存：DexKit 每个宿主版本只跑一次。

## 7. 相关文档

- 主题包格式：[THEME_FORMAT.md](THEME_FORMAT.md)
- 参考项目研究：[research/](research/)
