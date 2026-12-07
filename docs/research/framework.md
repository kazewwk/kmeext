# 框架层研究：libxposed API 102 / LSPosed 与 Vector / DexKit 2.3.1

要点：①API 102 模块跑不了上游 LSPosed（只实现 API 100），能用的 LSPosed 系框架目前只确认 Vector；②宿主端远程首选项和文件都只读，Vector 管理器端写文件不截断、按用户隔离；③Vector 只加载 APK 内 STORED 的 so，不能照 DexKit 文档开 `useLegacyPackaging`；④DexKit 结果以描述符字符串缓存，桌面可离线验证但需自建 JNI 库。

快照（2026-12-05）：libxposed/api `79b75b4`、service `0cfe0a4`、example `b94ee7e`、JingMatrix/Vector `7afa2b8`、DexKit `57701b7`（2.3.1）。本地只读；标 **GH** 的证据经 `gh api` 读远端（LSPosed/LSPosed master `df74d83e`、libxposed/api tag `100`）。
缩写：`api/…`=`api/api/src/main/java/io/github/libxposed/api`，`svc/…`=`service/service/src/main/java/io/github/libxposed/service`，`ex/…`=`example/app/src/main/java/io/github/libxposed/example`，`V/x/…`=`Vector/xposed/src/main/kotlin/org/matrix/vector/impl`，`V/d/…`=`Vector/daemon/src/main/kotlin/org/matrix/vector/daemon`，`DK/…`=`DexKit/dexkit/src/main/java/org/luckypray/dexkit`。【实】=源码如此，【推】=推断。

## B1. 版本、坐标、入口与回调

- 坐标【实】：`io.github.libxposed:api:102.0.0`，minSdk 26（`api/api/build.gradle.kts:15,35`），模块用 `compileOnly`（`api/README.md:14-17`）。service 源码已是 102.0.1（`service/service/build.gradle.kts:37`，相对 102.0.0 只加 Direct Boot），但 Maven Central 只有 102.0.0（102.0.1 POM 404）。api HEAD 相对 102.0.0 tag 只改 Javadoc（GH compare）。
- 常量 `API_101`、`API_102`、`LIB_API=API_102`（`api/…/XposedInterface.java:37,52,58`）；运行时用 `getApiVersion()`（:445）。
- 入口【实】：继承 `XposedModule`（`api/…/XposedModule.java:8`），public 无参构造；构造之后框架才调 `attachFramework`（`api/…/XposedInterfaceWrapper.java:35-41`），所以构造函数和字段初始化里不能调用 API，初始化放 `onModuleLoaded`（`api/…/package-info.java:10-16`）。Vector 顺序：`newInstance()`→`attachFramework`→`onModuleLoaded`（`V/x/…/core/VectorModuleManager.kt:170-177,76-81`）。
- 回调（`api/…/XposedModuleInterface.java`）【实】：

| 签名 | 时机 | 行 |
|---|---|---|
| `onModuleLoaded(ModuleLoadedParam)` | 载入进程；`isSystemServer()`、`getProcessName()` | 183, 26-41 |
| `@RequiresApi(Q) onPackageLoaded(PackageLoadedParam)` | 默认 ClassLoader 就绪、AppComponentFactory 实例化前 | 186-204 |
| `onPackageReady(PackageReadyParam)` | ACF 已建 ClassLoader、即将创建 Application；`getClassLoader()` | 206-221, 84-99 |
| `onSystemServerStarting(…)` | 取代 system_server 首包回调 | 224-233 |
| `boolean onHotReloading(…)` 默认 false | 旧代码中执行，返回 true 前须停线程、解注册 | 236-267 |
| `onHotReloaded(…)` 默认全部 unhook | 新代码中执行，不重放包回调 | 269-298 |

  API 说每个包名只回调一次。Vector 实际把 onPackageReady 挂在 `createOrUpdateClassLoaderLocked`，每次调用都派发，没有去重（`V/x/…/hookers/LoadedApkHookers.kt:150-180`；`V/x/…/VectorLifecycleManager.kt:63-115`）→【推】onPackageReady 必须幂等。
- 版本差异【实】：API 100（GH `libxposed/api@100`）入口为 `XposedModule(XposedContext, ModuleLoadedParam)` 构造（`…/XposedModule.java:18`），回调 `onPackageLoaded`/`onSystemServerLoaded`（:26,34），hook 为 `hookBefore/hookAfter` 回调式（`…/XposedInterface.java:69,354`）。101 改为无参构造、四段生命周期、拦截链、Invoker、`ExceptionMode`，不再注入 zygote（`XposedInterface.java:26-36`）。102 加热重载、`detach()`、`setId`/`replaceHook`，target≥102 禁止调用 `de.robv.android.xposed`（:39-52；Vector 在类加载器层拦截，`V/x/…/utils/VectorModuleClassLoader.kt:66-70`）。

## B2. Hook、拦截链、Invoker

- 写法：`hook(m).setPriority(p).setExceptionMode(mode).setId(id).intercept { chain -> … }` 返回 `HookHandle`（`XposedInterface.java:396-440,479`；`ex/…/ModuleMainKt.kt:187-221`）。
- Chain：`getArgs()` 不可变，改参用 `proceed(Object[])`，`proceedWith(this[,args])` 换接收者但不做虚分派（:191-297）；返回值即结果，不调 proceed 即替换（:302-314）；Chain 不能跨线程或在 intercept 结束后使用（:187-190）。优先级默认 50，高者先执行（:76-84）。
- ExceptionMode 缺省 PROTECTIVE：hooker 在 proceed 前抛异常则跳过它，在 proceed 后抛则返回已得结果；proceed 本身的异常照常传播（:366-391）。
- Invoker 取代 invokeOrigin：`getInvoker(m).setType(Invoker.Type.ORIGIN).invoke(thiz, args)` 跳过全部 hook；`Type.Chain(maxPriority)` 从链中段开始；`invokeSpecial` 做 super 调用；`CtorInvoker.newInstance(Special)`（:89-185；`ex/…/ModuleMain.java:93-101`）。
- `deoptimize(Executable)`：被调方被内联时对调用方去优化（:502-518）。102 的 `setId` 同 id 原子替换（:426-439），`replaceHook`（:338-359）。
- Vector 拒绝 hook 抽象方法、`Method.invoke`、`Object.getClass` 等（`V/x/…/hooks/VectorNativeHooker.kt:42-77`），失败抛 `HookFailedError`（:126）。
- 与 XposedBridge 相比：没有 before/after、`param.setResult`、XposedHelpers 和资源 hook。

## B3. 元数据

均放 `src/main/resources/META-INF/xposed/`（`package-info.java:20-23`）【实】：
- `java_init.list`：每行一个入口类全名；Vector 读取时 trim，跳过空行和 `#` 行（`V/d/…/data/FileSystem.kt:353-361`）。热重载要求恰好一个 Java 入口（`package-info.java:120-124`；`VectorModuleManager.kt:243-245`）。
- `module.prop`（Properties）：必需 `minApiVersion`、`targetApiVersion`；可选 `staticScope`、`exceptionMode=protective|passthrough`、`autoHotReload`（102+）（`package-info.java:27-45`；示例 `example/app/src/main/resources/META-INF/xposed/module.prop:1-4`）。Vector 只按 `targetApiVersion` 决定加载方式：≥101 现代，否则有 `assets/xposed_init` 走传统，=100 拒载（`FileSystem.kt:333-349,376`）。
- `scope.list`：每行一个包名，`system` 代表 system_server（`package-info.java:49-68`）。框架注入作用域包的所有常规进程，进程里加载的每个包都会回调，需自行按进程名、包名过滤，不需要的进程调 `detach()`（:50-55）。Vector 在 `staticScope=true` 时拒绝作用域外写入，scope.list 为空则忽略 staticScope（`FileSystem.kt:268-299`）。
- R8：`-adaptresourcefilecontents META-INF/xposed/java_init.list` 并 keep 入口无参构造（`api/README.md:19-27`）。API 类打进 APK 会被拒载（`VectorModuleManager.kt:131-137`）。
- 示例打包另有 `excludes += "**"`（`example/app/build.gradle.kts:35-40`），【推】会丢掉 coroutines 的 `META-INF/services` 等资源，Compose 管理器只保留 merges。

## B4. 配置共享与大文件

- 管理器【实】：service 库自带 exported 的 `XposedProvider`（`service/service/src/main/AndroidManifest.xml:5-8`），框架经它送来 binder（`svc/…/XposedProvider.java:61`）；`Application.onCreate` 调一次 `XposedServiceHelper.registerListener`（`svc/…/XposedServiceHelper.java:59-76`；`ex/…/App.kt:49-52`）。`XposedService` 提供作用域增删查（`svc/…/XposedService.java:219-254`），102 的 `getRunningTargets()`/`hotReloadModule`（:268-344），首选项与文件（:379-457）；热重载不用于传配置（:301-304）。
- 管理器端 RemotePreferences 创建时一次拉取整组 map（`svc/…/RemotePreferences.java:44-52`），`commit/apply` 发 diff（:210-245）；监听器存在 WeakHashMap，须自持强引用（:34）。
- 宿主端【实】：`getRemotePreferences` 只读（`XposedInterface.java:566-574`）；Vector 的 `edit()` 直接抛异常，变更经 binder 回调推送（`V/x/…/VectorRemotePreferences.kt:30-71,108-109`），【推】回调在 binder 线程，需切回主线程。`openRemoteFile` 只读（`XposedInterface.java:585-594`；`V/d/…/ipc/InjectedModuleService.kt:62-73`）。先查 `PROP_CAP_REMOTE`（:64-67）。
- Vector 存储【实】：`/data/adb/lspd/modules/<userId>/<模块包名>/files/`（`V/d/…/data/FileSystem.kt:77-80,479-492`）；名字禁止含分隔符及 `.`、`..`（:473-477）；管理器端 `MODE_CREATE|MODE_READ_WRITE`，不截断（`V/d/…/ipc/ModuleAppService.kt:759-771`）；按调用方 userId 存取（:438-445），【推】分身里的宿主读不到主用户写的数据。初始 map 走单个 Bundle（`InjectedModuleService.kt:43-60`），【推】受 binder 事务上限约束。
- 大文件【推】：宿主拿到的是普通文件 fd，可 `FileChannel.map(offset,len)` 交给 ImageDecoder，`setDataSource(fd, offset, len)` 播视频，`Font.Builder(pfd, offset, size)` 加载字体，无需解压复制（对应 ARCHITECTURE §4）。没有 rename 也不截断，所以用“代号文件名 + 首选项指针”切换：写 `kmeext-b-<gen>.kxbundle` → 校验 → `commit()` 指针与 SHA-256 → 宿主打开新 fd 后关闭旧 fd → 管理器延迟删除旧文件（已打开的 fd 不受 unlink 影响）。

## B5. LSPosed 与 Vector

- 上游 LSPosed【GH】：master 最后提交 2024-01-07，最后发布 v1.9.2；`libxposed = "100"`（`LSPosed/LSPosed:gradle/libs.versions.toml:6`）；按 `(XposedInterface, ModuleLoadedParam)` 构造入口（`…/core/src/main/java/org/lsposed/lspd/impl/LSPosedContext.java:113-114`）；有 `java_init.list` 就走现代路径，读不到入口才回退 `assets/xposed_init`（`…/daemon/src/main/java/org/lsposed/lspd/service/ConfigFileManager.java:388-395`）。API 102 入口在上面会 NoSuchMethodException，且不会回退。JingMatrix/LSPosed 已重定向为 JingMatrix/Vector（gh api）。
- Vector【实】：子模块固定 libxposed（`Vector/.gitmodules:16-21`），api 在 `39cac08`（=102.0.0 + 文档提交），service 在 `0cfe0a4`（=102.0.1），README 建议开发者对齐（`Vector/README.md:88-91`）。保留传统 API，删除了 API 100（`FileSystem.kt:344-349`）；Android 8.1–17 Beta，需 Zygisk（`Vector/README.md:26-29`）。开启 dex 混淆时属性含 `PROP_RT_API_PROTECTION`（`InjectedModuleService.kt:35-41`），【推】不要经反射或动态 dex 调 API。
- 兼容要点：onPackageReady 可能重复；so 必须 STORED（`VectorModuleClassLoader.kt:98-110`）；不能带依赖 XposedBridge 的库；多用户隔离；热重载只认单入口。
- 单个 APK 兼容两者只能用传统 API 且不带 `java_init.list`，与 Vector 现代路径冲突，要兼顾须出两个构建变体。

## C1. DexKit 版本与 API

- 【实】`org.luckypray:dexkit:2.3.1`（`DexKit/dexkit-android/build.gradle:13,136`，Central 最新）。`Core/` 为 LGPL-3.0，其余 Apache-2.0（:139-150），均兼容 GPL-3.0。AAR 按 16 KB 页对齐（:61）。
- 创建：`create(apkPath)`（`DK/…/DexKitBridge.kt:639-641`）、`create(Array<ByteArray>)`（:652）、`create(ClassLoader, useMemoryDexFile)`（:668-679，仅 Android）。后者读 loader 自身 `pathList.dexElements` 的 `mCookie` 内存映像，遇 compact dex 回退到文件路径（`DexKit/dexkit/src/main/cpp/native-bridge.cpp:180-290`）。
- 查询：`findClass/findMethod/findField`（:206-232）；`batchFindClassUsingStrings/batchFindMethodUsingStrings` 按组名返回 `Map`（:180,193；`DK/…/query/BatchFindClassUsingStrings.kt:178-219`）；`setThreadNum`（:136-139）。
- 序列化：`MethodData.descriptor`（`DK/…/result/MethodData.kt:55`）；`DexMethod.serialize()` 形如 `Lcom/a/B;->m(ILjava/lang/String;)V`（`DK/…/wrap/DexMethod.kt:161-168`）；`ISerializable.deserialize` 自动区分类、方法、字段（`ISerializable.kt:36`）；还原用 `getMethodInstance(cl)`/`getConstructorInstance`（`DexMethod.kt:142-159`）。
- `DexKitCacheBridge` 是实验性 API（`DK/…/DexKitCacheBridge.kt:53-54`），按 `appTag` 复用 bridge，结果写入自实现 `Cache`（:118-197）。

## C2. 在 Xposed 进程里用 DexKit

- 加载：需模块代码 `System.loadLibrary("dexkit")`（`DexKit/README.md:146-147`）。Vector 只在 APK 内 STORED 的 `lib/<abi>/` 找 so（`VectorModuleManager.kt:100-117`）；DexKit 文档建议的 `useLegacyPackaging true`（`DexKit/doc-source/src/zh-cn/guide/quick-start.md:15-27`）会压缩 so，在 Vector 上正好失败。
- `close()` 释放 native（`DexKitBridge.kt:104-113`），finalize 只兜底（:115-117）；create 代价高，勿重复（`DexKit/AGENTS.md:112`）。
- 耗时【推】：QQ/微信 dex 很大，须在后台线程跑，不能在 onPackageReady（主线程）里同步执行。
- 热补丁【推】：onPackageReady 时宿主热补丁可能尚未注入；运行时查找应在 `attachBaseContext` 后调 `create(cl, true)`，缓存键含补丁指纹。
- 热重载【推】：框架不 dlclose（`XposedModuleInterface.java:286-290`），新一代 ClassLoader 再 loadLibrary 同一路径可能报 already opened。v1 不做热重载。

## C3. 桌面 JVM 运行 DexKit：可行，未实际构建

依据：JVM 源码无 `android.*` import，只有 `create(ClassLoader)` 依赖 `dalvik.system`（`DexKitBridge.kt:669-673`）；JNI 库用 `find_package(JNI)` 按宿主平台构建（`DexKit/dexkit/src/main/cpp/CMakeLists.txt:1-44`），Core 需 C++20 与 zlib（`DexKit/Core/CMakeLists.txt:11,50-53`）；CI 在三平台编出 `libdexkit.{so,dll,dylib}`（`DexKit/.github/workflows/build-native.yml:21-23,159-189`）；桌面样例 `DexKit/main/src/main/java/Main.kt:9-44`。限制：2.3.1 Release 无附件，桌面 jar 不发 Maven；`:dexkit` 配置期依赖 `:demo`，只打 jar 也要 Android SDK（`DexKit/dexkit/build.gradle:113-139`；`DexKit/AGENTS.md:63-66`）。

Linux：
```sh
sudo apt-get install -y clang cmake ninja-build zlib1g-dev openjdk-17-jdk
git clone --depth 1 -b 2.3.1 https://github.com/LuckyPray/DexKit && cd DexKit
# A：绕开 Gradle 只编 JNI → out/libdexkit.so
cmake -S dexkit/src/main/cpp -B out -G Ninja -DCMAKE_BUILD_TYPE=Release && cmake --build out
# Java 侧用 Maven 上 dexkit-2.3.1.aar 的 classes.jar（同一份源码，dexkit-android/build.gradle:90-93）
# + flatbuffers-java-23.5.26（dexkit/build.gradle:72）+ kotlin-stdlib
java -Djava.library.path=out -cp classes.jar:flatbuffers-java-23.5.26.jar:kotlin-stdlib.jar:verify.jar MainKt qq.apk
# B：装 Android SDK 后 ./gradlew :dexkit:cmakeBuild :dexkit:jar
```
Windows：MSYS2 mingw64 装 gcc/cmake/ninja（`DexKit/doc-source/src/zh-cn/guide/run-on-desktop.md:9-26`），【推】另需 zlib；产物 `libdexkit.dll`。jar 与 so 必须同版本（JNI 按符号名绑定、FlatBuffers schema 一致）。

最小查询（未运行）：
```kotlin
System.loadLibrary(if (isWindows) "libdexkit" else "dexkit")
DexKitBridge.create(apk).use { b ->
    b.batchFindClassUsingStrings { addSearchGroup("probe", listOf("宿主中的某个字符串")) }
        .forEach { (k, v) -> println("$k -> ${v.map { it.descriptor }}") }
}
```

## D. 对 Kmeext 的建议

**依赖**
```kotlin
compileOnly("io.github.libxposed:api:102.0.0")        // app、engine、adapters 都用 compileOnly
implementation("io.github.libxposed:service:102.0.0") // 仅管理器；102.0.1 上 Central 后再升
implementation("org.luckypray:dexkit:2.3.1")
android {
    packaging { jniLibs.useLegacyPackaging = false; resources.merges += "META-INF/xposed/*" }
    defaultConfig { ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } }
}
```

**`app/src/main/resources/META-INF/xposed/`**
```
# java_init.list（单入口，不写注释行）
io.github.kazewwk.kmeext.xposed.KmeextEntry
# module.prop
minApiVersion=102
targetApiVersion=102
staticScope=true
exceptionMode=protective
autoHotReload=false
# scope.list
com.tencent.mobileqq
com.tencent.mm
```
minApiVersion 取 102：要用 detach/setId，且唯一实现 101+ 的 Vector 已到 102。

**入口模板**
```kotlin
class KmeextEntry : XposedModule() {              // 构造里不碰 API
    private val started = AtomicBoolean()
    override fun onModuleLoaded(p: ModuleLoadedParam) {
        if (p.isSystemServer || !Adapters.wantsProcess(p.processName)) { detach(); return }
        Engine.bind(this)                         // engine 经 HookBackend 接口访问 libxposed
    }
    override fun onPackageReady(p: PackageReadyParam) {
        if (!p.isFirstPackage || !started.compareAndSet(false, true)) return
        val adapter = Adapters.forPackage(p.packageName) ?: return
        Engine.start(adapter, p.classLoader, p.applicationInfo)
    }
}
```
- `wantsProcess` 默认只放主进程；做 `miniapp` 槽位时加微信 `:appbrand*`【推】。
- SafeHook：`hook(m).setId("kmeext:$feature").setExceptionMode(PROTECTIVE)`；按功能捕获 `HookFailedError` 并停用该功能。
- `HookBackend` 接口隔离 libxposed，将来若出传统 API 变体只需新增后端。

**配置与素材**
- 首选项组 `kmeext`：`bundle`（当前文件名）、`bundleSha256`、`adapt.<pkg>`、功能开关、安全模式重置序号，只放小值。
- 远程文件 `kmeext-b-<gen>.kxbundle`、`kmeext-adapt-<pkg>-<versionCode>-<n>.json`：永远写新名字（或先 `Os.ftruncate`），fsync 后改指针，保留上一代用于回退。
- 宿主：读指针 → 持有 fd → mmap 读 `resolved.json`/`index.json`；监听器强引用，回调切主线程后重载。
- 安全模式启动标记写宿主自身 `cacheDir/kmeext/<cleanupSeq>/`；管理器用 `getRunningTargets()` 显示宿主状态，重置经首选项下发。
- 分身要在该用户装管理器；读不到 bundle 不美化。

**DexKit 缓存**
- 自定义格式，不依赖实验性 CacheBridge：`{schema, pkg, versionCode, apkSha256, patchFingerprint, finderSetVersion, results:{"qq.bubble.bg":"Lx;->a(I)V"}, failures:[…]}`。
- 路径一（首选）：管理器声明 `<queries>`，取宿主 `sourceDir`（+`splitSourceDirs`），`create(path)` 批量跑全部 finder，写远程文件、更新指针。
- 路径二（兜底）：未命中或还原失败时，宿主在 `attachBaseContext` 后后台 `create(cl, true)`；结果存宿主私有目录，并经管理器导出、校验调用方 uid 的 ContentProvider 回传。
- 还原：`ISerializable.deserialize(desc)` → `getMethodInstance(cl)`，失败只停该功能。
- finder 定义放纯 Kotlin/JVM 模块，`tools/finder-verify` 与 Android 端共用；CI 按 C3 方案 A 对收录的宿主 APK 跑全部 finder，断言命中唯一并 diff 描述符快照。

## E. 未能确认

- 除 Vector 外是否还有实现 libxposed 101/102 的 LSPosed 分支。
- APK 未变时的服务端热重载如何处理模块 so；远程文件有无大小上限（Vector 源码未见）。
- QQ/微信热补丁对 ClassLoader 与缓存键的影响；DexKit 在其上的耗时与内存：均未实测。
- service 102.0.1 何时上 Central；MinGW 是否需另装 zlib。

## F. API 100 兼容性追加调查

本节证据多为 GH（`gh api` 或 raw.githubusercontent 读远端，未克隆）。缩写：`LSP@1.9.2/…`=`LSPosed/LSPosed` tag `v1.9.2`；`api@a42f85d/…`=`libxposed/api` 提交 `a42f85d06e`，其下 `…/api/`=`api/src/main/java/io/github/libxposed/api`；`svc@4351a73/…`=`libxposed/service` 提交 `4351a73575`。

### F0. 先纠正一个前提：“API 100”有两套互不兼容的源码

- LSPosed 的 CI **不固定** libxposed 版本：每次构建时检出 libxposed/api、service 的默认分支，`publishToMavenLocal` 后以版本号 `100` 引用（`LSP@1.9.2/.github/workflows/core.yml:43-53,74-83`；`LSP@1.9.2/gradle/libs.versions.toml:6,67-68`）。v1.9.2 于 2023-10-11 发布，当时 api 的最新提交是 `a42f85d`（2023-10-09；下一个提交已是 2024-04-23），service 是 `4351a73`（2023-10-09）。LSPosed master 最后提交 2024-01-07，同样落在这两个提交上。
- tag `100`（`9ae4d6a`，2023-03-21）是**更早的另一套 API**：入口 `XposedModule(XposedContext, …)`，hook 用 lambda 式 `hookBefore/hookAfter`。之后被 `4be04fc` “New hook API”（2023-07-22）和 `844d298` “No XposedContext”（2023-08-15）改掉，版本号仍叫 100。
- LSPosed 1.9.2 实际实现的是后一套：`hook(Method, Class<? extends Hooker>)`、`getFrameworkPrivilege()`、`parseDex()`（`LSP@1.9.2/core/src/main/java/org/lsposed/lspd/impl/LSPosedContext.java:159,169-187,290`），与 `api@a42f85d/…/api/XposedInterface.java` 逐项吻合。**按 tag 100 编译的模块在 LSPosed 1.9.2 上同样加载不了**（`XposedContext` 类已不存在，构造器签名也对不上）。下文“API 100”都指 `a42f85d`。另外，LSPosed 1.9.2 只支持 Android 8.1–14（`LSP@1.9.2/README.md:11-13`）。

### F1. Vector 能否加载 API 100 现代模块：不能

加载路径上的证据【实】：
1. 在 daemon 侧按 `module.prop` 的 `targetApiVersion` 分流，依次为：≥101 走现代路径；有 `assets/xposed_init` 走传统路径；`==100` 判为 `"UNSUPPORTED"`，返回 `ModuleLoad.UnsupportedApi`（`V/d/…/data/FileSystem.kt:344-349,376-378`）。`ConfigCache` 随后记录 “it targets libxposed API 100; skipping”，并在管理器里标为 `MODULE_LOAD_UNSUPPORTED_API`（`V/d/…/data/ConfigCache.kt:304-309`；文案见 `Vector/manager/src/main/res/values-zh-rCN/strings.xml:383`）。没写 targetApiVersion 的模块落入 `"NONE"`，判为 Unusable（`FileSystem.kt:350,380`）。
2. 即使把 target 谎报为 ≥101 混进现代路径，入口也只用无参构造实例化：`moduleClass.getDeclaredConstructor()` + `attachFramework`（`V/x/…/core/VectorModuleManager.kt:170-177`）。API 100 入口只有 `(XposedInterface, ModuleLoadedParam)` 构造器（`api@a42f85d/…/api/XposedModule.java:18`），会抛 NoSuchMethodException 被跳过；若所有入口都失败，模块整体判为加载失败（`VectorModuleManager.kt:181,192-195`）。何况运行时提供的是 102 版 API 类，`hook(Method, Class)`、`MethodUnhooker`、`annotations.XposedHooker` 这些都不存在。
3. Vector 管理器的注释也明确写了这套规则：“refuses a module that declares exactly 100”（`Vector/manager/src/main/kotlin/org/matrix/vector/manager/data/model/InstalledModule.kt:26-31`），并把 101 列为不兼容的断点（`…/XposedApi.kt:20-33`）。

→ 只用 API 100 的 APK **不能**同时跑在 LSPosed 1.9.2 和 Vector 上。

**可行的替代：一个 APK 带两个入口【推，需原型验证】**
- `java_init.list` 写两行，`Entry100` 放在前、`Entry102` 在后；`module.prop` 写 `minApiVersion=100`、`targetApiVersion=102`。Vector 显示的版本取 target，不会报“落后”警告（`InstalledModule.kt:36-41`）。LSPosed 1.9.2 的加载器不读 module.prop（`LSP@1.9.2/daemon/src/main/java/org/lsposed/lspd/service/ConfigFileManager.java:379-399`）。
- 在 LSPosed 1.9.2 上：逐个 `loadClass` 入口类，然后 `getConstructor(XposedInterface, ModuleLoadedParam)`，后者包在逐类的 try 里（`LSPosedContext.java:106-130`）。`Entry102` 没有这个构造器，抛异常后被记录并跳过；`Entry100` 正常实例化。
- 在 Vector 上：逐类 `runCatching`。`Entry100` 没有无参构造，被跳过；`Entry102` 正常加载（`VectorModuleManager.kt:160-182`）。
- 代价：
  - 两个入口意味着不能热重载（`VectorModuleManager.kt:243-245`），但 v1 本来就不做热重载。
  - 两个后端必须放进不同的 Gradle 模块，各自 compileOnly 不同版本的 API jar。engine 只依赖 `HookBackend` 接口，不直接引用 libxposed。
  - R8 会看到两份同名的库类。【推】需要 `-dontwarn io.github.libxposed.**`，并对 100 后端整包 `-keep`，否则可能出现缺类告警或误优化。
  - API 100 的 hooker 依赖运行时注解（`@XposedHooker` 及 `@BeforeInvocation/@AfterInvocation` 静态方法，框架会校验：`LSP@1.9.2/core/src/main/java/org/lsposed/lspd/impl/LSPosedBridge.java:213-264`），所以必须保留这些注解和方法。
- 风险：`loadClass(Entry102)` 在 LSPosed 1.9.2 那一侧位于外层 try 内（`LSPosedContext.java:89,107`）。它理论上只做链接、不初始化类；但如果 ART 在这一步抛错，整个模块都会加载失败。这一点必须真机验证。
- 另一条路是传统 XposedBridge API 单入口：LSPosed 1.9.2 和 Vector 都支持（Vector 视传统 API 为“always supported”，`XposedApi.kt:7-16`），但不能带 `java_init.list`。远程首选项和文件那一套也不可用，本次未调查。

### F2. API 100（a42f85d / LSPosed 1.9.2）与 102 的模块侧差异

| 项 | API 100 | API 102 |
|---|---|---|
| 入口 | `XposedModule(XposedInterface base, ModuleLoadedParam param)`，base 在构造时注入，构造里就能调 API（`…/XposedModule.java:18`；`XposedInterfaceWrapper` 构造见 `…/XposedInterfaceWrapper.java:26-27`） | 无参构造 + `attachFramework`；进程信息从 `onModuleLoaded` 拿 |
| 包回调 | 只有 `onPackageLoaded(PackageLoadedParam)`，内含 `getClassLoader()`、`getDefaultClassLoader()`(Q)、`isFirstPackage()`（`…/XposedModuleInterface.java:50-98`）；LSPosed 在 `createOrUpdateClassLoaderLocked` 之后派发，时机等同传统 handleLoadPackage 和 102 的 onPackageReady（`LSP@1.9.2/core/src/main/java/org/lsposed/lspd/hooker/LoadedApkCreateCLHooker.java:80,133-164`） | `onPackageLoaded`（ACF 之前，无 getClassLoader）+ `onPackageReady` |
| system_server | `onSystemServerLoaded`（:106） | `onSystemServerStarting` |
| hook 注册 | `hook(Method/Constructor, [priority,] Class<? extends Hooker>)` 返回 `MethodUnhooker`（`…/XposedInterface.java:282-325,228-239`）；hooker 是带 `@XposedHooker` 的类，用 public static `@BeforeInvocation`/`@AfterInvocation` 方法，before 的返回值作为 context 传给 after（:162-221）；可以用一个通用 hooker 按 `getMember()` 分发 | `hook(e).setPriority/setExceptionMode/setId.intercept(lambda)` 返回 `HookHandle` |
| 回调能力 | Before：`getArgs()` 可直接改数组、`returnAndSkip`、`throwAndSkip`；After：`getResult/getThrowable/isSkipped/setResult/setThrowable`（:68-160） | `proceed(args)`、`proceedWith(this)`、返回值或抛异常 |
| 异常处理 | 框架捕获 hooker 异常、记录日志并忽略其副作用，不可配置（`LSPosedBridge.java:127-138`） | `ExceptionMode` PROTECTIVE/PASSTHROUGH，可在 module.prop 配全局默认 |
| 优先级 | 默认 50，范围 ±10000（:55-63） | 默认 50，范围 Integer 全域 |
| 调原方法 | `invokeOrigin`、`invokeSpecial`、`newInstanceOrigin`、`newInstanceSpecial`（:366-414） | Invoker（ORIGIN / `Chain(maxPriority)`）+ `invokeSpecial`、`newInstanceSpecial` |
| 去优化 | `deoptimize(Method)` / `deoptimize(Constructor)`（:343,353） | `deoptimize(Executable)`，另有 `hookClassInitializer` |
| 远程首选项与文件 | `getRemotePreferences`、`listRemoteFiles`、`openRemoteFile`（:456-476）；宿主端只读、`edit()` 抛异常、支持变更回调（`LSP@1.9.2/core/src/main/java/org/lsposed/lspd/impl/LSPosedRemotePreferences.java:26,112-113`） | 同左 |
| 其他 | `getFrameworkPrivilege()`（ROOT/CONTAINER/APP/EMBEDDED，:37-50,269）、`parseDex()`（:440）、`log(String)`、`getApplicationInfo()`；minSdk 24 | `getFrameworkProperties()`、`log(priority, tag, msg)`、`getModuleApplicationInfo()`、`detach()`、热重载、`setId`/`replaceHook`；minSdk 26；target 102 禁用 de.robv |

对 Kmeext 意味着什么【推】：
- 视觉层要用的能力 100 都有：before/after 改返回值和参数、调原方法、远程首选项与文件、deoptimize。
- 真正少掉的是 hook 原子替换、`detach`、热重载、ExceptionMode。可以这样补：不需要的进程直接 return 不装 hook；SafeHook 自己 try/catch。
- 最大的损失不在 API 本身：100 在 Vector 上完全不加载，在 LSPosed 上也只覆盖 Android ≤14。所以 100 只适合作为 LSPosed 1.9.2 的**附加入口**，不能作为唯一 API。

### F3. API 100 的二进制可得性

- Maven Central：`io.github.libxposed:api` 只有 101.0.0、101.0.1、102.0.0（repo1 目录列表），没有 100。
- JitPack：tag `100` 的构建为 Error；`a42f85d06`、`e2588ee` 显示 “ok”，但构建详情里 `modules: []`，产物路径一律返回 404 “File not found. Build ok”（`https://jitpack.io/api/builds/com.github.libxposed/api` 及逐个探测）。【推】原因是 publication 把 group 和 version 写死成 `io.github.libxposed` / `100`（`api@a42f85d/api/build.gradle.kts:37-40`），JitPack 找不到按提交号命名的产物。结论：不可用。
- GitHub Packages：构建脚本里声明了 GitHubPackages 仓库（`api@a42f85d/api/build.gradle.kts:73-80`），但该提交的 CI 只执行 `publishToMavenLocal`（`api@a42f85d/.github/workflows/android.yml:39`）。当前 token 无 read:packages 权限，无法列出（403）。即便发布过，GitHub Packages 的 Maven 仓库也必须鉴权才能拉。结论：无证据表明可用。
- LSPosed 仓库没有内置 jar，也没有子模块，靠 CI 现场构建（F0）。
- **自行编译可行**：
  - 许可证是 Apache-2.0（`api@a42f85d/LICENSE`），可与 GPL-3.0 共存。若把 jar 放进 Kmeext 仓库，附上 LICENSE 即可。
  - 源码只有 10 个 Java 文件，只依赖 Android SDK 和 `androidx.annotation`（`api@a42f85d/api/build.gradle.kts:9-13,94-97`）：`XposedInterface`、`XposedInterfaceWrapper`、`XposedModule`、`XposedModuleInterface`、`annotations/{XposedHooker,BeforeInvocation,AfterInvocation}`、`errors/{HookFailedError,XposedFrameworkError}`、`utils/DexParser`。

  编译方法（未执行）：
  ```sh
  git clone https://github.com/libxposed/api && git -C api checkout a42f85d06eac3373d266a534ab3b31a584b30774
  javac -source 8 -target 8 -bootclasspath $ANDROID_HOME/platforms/android-34/android.jar \
        -cp annotation-1.6.0.jar -d out $(find api/api/src/main/java -name '*.java')
  jar cf libxposed-api-100-a42f85d.jar -C out .      # 只能 compileOnly
  ```
  这个 jar 绝不能打进 APK：LSPosed 1.9.2 和 Vector 都会检查 `XposedModule` 是否由框架的类加载器加载，不是就拒载（`LSPosedContext.java:99-103`；`VectorModuleManager.kt:131-137`）。

### F4. service 在 API 100 时代的版本与可用性

- 当时的坐标是 `io.github.libxposed:service:100-1.0.0` 和 `interface:100`（`svc@4351a73/service/build.gradle.kts:42-44`；`svc@4351a73/interface/build.gradle.kts:38-40`），Maven Central 上没有（service 和 interface 都只有 101.0.0、102.0.0）。JitPack 上 tag 100 构建失败。自编同样可行（Apache-2.0）。
- 更省事的做法【推，需真机验证】：管理器直接用 Central 上的 `service:102.0.0` 连 LSPosed 1.9.2，只用首选项和文件接口。依据是 AIDL 对比（`svc@4351a73/interface/src/main/aidl/io/github/libxposed/service/IXposedService.aidl` 对照 `service/interface/src/main/aidl/io/github/libxposed/service/IXposedService.aidl:58-93`）：
  - 包名、接口描述符、`SEND_BINDER="SendBinder"`、extras 键 `"binder"`、provider authority `${applicationId}.XposedService` 都一致（`svc@4351a73/service/src/main/java/io/github/libxposed/service/XposedProvider.java:54-55`；`svc@4351a73/service/src/main/AndroidManifest.xml:5-7`）。
  - 事务码 1–4（`getApiVersion` 返回 100）、10（`getScope`）、20–22（首选项）、30–32（文件）的签名完全相同，可以直接用。
  - 事务码 5 不一致：100 是 `int getFrameworkPrivilege`，102 是 `long getFrameworkProperties`。11、12 的参数也不同（100 收单个 String，102 收 `List<String>`）。所以对 100 框架不能调 `getFrameworkProperties`、`requestScope`、`removeScope`。`getRunningTargets` 和 `hotReloadModule` 本身就有 `requireApi(102)` 守卫（`svc/…/XposedService.java:133-137,271,321`）。
  - 首选项写入格式：LSPosed 1.9.2 的 daemon 只解析 `delete` 和 `put` 两个键（`LSP@1.9.2/daemon/src/main/java/org/lsposed/lspd/service/LSPModuleService.java:200-216`），102 客户端额外发的 `clear` 会被忽略，所以**不要用 `edit().clear()`**。远程文件同样以 `MODE_CREATE|MODE_READ_WRITE` 打开、不截断（:251）。
- 结论：管理器端只要按 `service.apiVersion` 分支（100 时只用首选项和文件），就不需要引入 100 版 service 库。

### F5. 对架构的影响

1. 若必须覆盖 LSPosed 1.9.2：采用 F1 的“单 APK 双入口”。engine 只依赖 `HookBackend`；新增 `xposed100` 后端模块（compileOnly 自编的 `a42f85d` jar，hooker 用单个通用 `@XposedHooker` 类按 Member 分发）；`xposed102` 后端照原方案。动手前先做原型，在 LSPosed 1.9.2（Android ≤14）和 Vector 上各验证一次加载与 hook。
2. 若不覆盖：维持原方案（minApiVersion=102），在 README 写明“需要 Vector 或其他实现 libxposed ≥101 的框架；上游 LSPosed 1.9.2 不支持”。
3. 无论选哪种：管理器统一用 `service:102.0.0`，按 `apiVersion` 降级；不要依赖 tag `100` 的任何源码或产物。

追加的未确认项：双入口方案在两个框架上的实际加载行为，以及 R8 对重复库类的处理；102 版 service 客户端对 LSPosed 1.9.2 daemon 的实际连通性；当时是否有其他发布渠道提供过 a42f85d 的 api 产物。
