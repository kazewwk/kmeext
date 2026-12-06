## A. 条件链与根因

**最可能卡在 QQ 宿主侧没有读到有效的 `bundle` 指针，导致 `ThemeRuntime.current` 一直为空。** “已推送 #1”说明管理器侧写入文件、提交远程首选项并更新本地记录成功。宿主是否读到了同一份配置，仍需验证。Provider 不可达已经足以解释首页“尚未运行”、没有进度环和管理器收不到宿主日志。`Delivery.kt:45–56,84–95`、`Framework.kt:62–77`、`HomeScreen.kt:233–239,293–299`

1. **入口 → attach。** Modern 入口只在首包且进程名等于包名时启动，子进程即使显示 `Loaded module` 也会静默返回。主进程里的 `heartbeat` 已排队，说明 `attach` 执行到了末尾。`adaptation.json` 说明首次启动跑过适配。微信缺失的两个 finder 都允许失败，通用窗口挂载也独立于适配结果。`VelumEntry.kt:13–21`、`Engine.kt:225–283,334–389`、`WechatFinders.kt:102,152,167–175`
2. **attach → 配置。** Modern 从 `getRemotePreferences("velum").all` 读取全局 `bundle`。空 map、缺键、类型错误或非法文件名都会静默得到 `null`。读取抛异常才会记录 `configuration unavailable`，初次用默认值，后续保留旧配置。监听注册失败也会静默吞掉，但心跳每 10 秒重读同一个懒加载的首选项对象。短暂读早了通常会自行恢复，持续无效更符合该对象一直看不到新指针。`LibxposedBackend.kt:19,49–57`、`HookBackend.kt:49–84`、`Engine.kt:140–148,286–321`
3. **配置 → 快照。** `DISABLED` 会跳过加载，`REDUCED` 只停视频、玻璃和粒子。普通功能默认开启。首次空指针与初始指针相等，直接静默返回。同指针、已在途的请求和被新请求取代的结果也会静默跳过。有效指针才会经 `openRemoteFile` 取 fd、校验可选 SHA 和版本、解析目标宿主的亮暗视图并发布快照。打开或解析抛异常会记录 `could not open theme bundle`。启动标记 15 秒后删除，事后缺失只能说明标记已清理。`Engine.kt:248–283,313–321`、`SafeHook.kt:13–29`、`SafeMode.kt:15–48`、`ThemeRuntime.kt:56–110`
4. **快照 → 挂载 → 样式。** Activity 生命周期、窗口内容或焦点变化，以及快照发布都会触发装饰。运行时未初始化、Activity 不合格、首次快照为空都会静默返回。之后，排除页或 `DISABLED` 会清层，缺 `android.R.id.content` 或资源对象会跳过构建。通过后会挂 `OverlayLayer`，再按页面、主题内容、功能开关及可见性应用背景、粒子和气泡。查树应看 `OverlayLayer`，`WindowDecorator` 是控制对象。单独关闭背景或粒子仍会挂通用层。`Engine.kt:173–209,270–278,401–413,429–444`、`WindowDecorator.kt:41–56,100–155,169–205,312–319,452–462`、`QqBubbles.kt:172–185`

心跳先重读配置，再异步尝试上报。上报异常被吞掉，管理器手动推送也只走构建与远端提交。因此这两条路径都可以在首页始终“尚未运行”时正常工作。`Engine.kt:142–148`、`StatusReporter.kt:42–53`、`StatusProvider.kt:43–56`、`SchemeRepository.kt:152–168`

## B. 为什么没有模块日志

“详细日志”是布尔开关，默认关，只过滤 `RenderLog.d()`。当前宿主渲染代码没有调用 `d()`。`HostEngine.log()` 和 `SafeHook` 报错会直接尝试调用后端，modern 固定用 `framework.log(Log.WARN, "Velum", …)`。日志调用本身抛错会被吞掉。正常启动、空指针去重和空快照跳过都没有日志，所以完全安静与首选项返回空值吻合。`SettingsRepository.kt:83–99`、`RenderLog.kt:24–48`、`Engine.kt:230–239,422–425`、`SafeHook.kt:81–85`、`LibxposedBackend.kt:49–52`

## C. Claude 的四个最小验证

1. **只读核对 #1。** 查看管理器 `files/manager/delivery/pointers.json` 的 `bundle`、`bundleVersion`、`bundleSha256`，对照远端文件哈希及包内 `resolved.json` 的版本和 QQ 样式。若能读取 Vector 用户 0 的实际 `velum` 首选项组，再比对三键。管理器本地正确而框架侧缺键，指向远端提交或持久化。两边都正确，则优先查宿主取值或开 fd。`sqlite3` 无输出本身无法区分。`DefaultVelumManager.kt:62–64`、`Delivery.kt:45–54,84–95`、`BundleReader.kt:54–66`
2. **打开“详细日志”，按原方式冷启动 QQ，观察至少两个心跳周期。** `configuration unavailable` 指向取配置抛错，`could not open theme bundle` 证明已有指针，继续看 fd、SHA、版本或解析异常。仍然全静默时，空指针仍是首选假设，开关本身不会产生启动日志。`SettingsScreen.kt:185–189`、`Engine.kt:286–294`、`ThemeRuntime.kt:72–77,99–110`
3. **QQ 存活时点首页“重载主题”，错开周期心跳观察。** 若点击后能重复看到一次额外的 Provider 查找失败，可作为 `reloadSeq` 已送达、触发适配报告的旁证。无额外日志则无定论，有效适配缓存通常只读复用，文件时间戳无需变化。该按钮也不会强制重读已经加载的同指针。`HostRepository.kt:127–129`、`Engine.kt:321–330,348–358`、`ThemeRuntime.kt:56–62`
4. **在工作室确认樱花预览，再推送新一代，或开启实时同步。** 保持 QQ 进程存活，回到普通消息列表和聊天页，等两轮心跳并查 `OverlayLayer`。当场生效说明运行中的宿主能收到新发布。仅冷启动后生效则指向运行中首选项更新链路。出现 `OverlayLayer` 但个别样式缺失，转查页面绑定和功能开关。`SchemeRepository.kt:94–98,152–168`、`Engine.kt:270–275`、`WindowDecorator.kt:130–142,200–205`

## D. 修复位置

- **已确认的缺陷是可观测性。** `StatusReporter.kt:42–49` 吞掉所有上报错误，`HomeScreen.kt:298` 把缺心跳显示成“尚未运行”。建议改成“未收到宿主回报”，对持续不可达的上报做退避，并通过框架日志限频记录首次读到空指针、快照发布版本和窗口跳过原因。
- **主题交付故障先核实 Vector 两端看到的配置。** 若确认宿主持有过期首选项对象，应在 `LibxposedBackend.kt:19,50–57` 修复重连或重新订阅，在 `Engine.kt:308–321` 区分空配置与读取异常。若服务端缺键，则在 `Delivery.kt:89–91` 和 `Framework.kt:65–77` 增加提交后的服务端核验。依赖该 Provider 读配置和主题文件的是 **legacy** 后端。`XposedBridgeBackend.kt:109–125`

上一轮笔记位于当前可读工作区之外。本结论依据当前源码和所给真机记录，宿主实际读到的首选项仍未核实。