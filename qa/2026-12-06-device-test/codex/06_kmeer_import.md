**首查外层 ZIP 的条目注释。** 题述 42 个中央目录文件名在 UTF‑8 和 GB18030 下都合法，单凭 `ZipFile(..., GB18030)` 解释不了这条报错。EFS 指示条目名和条目注释使用 UTF‑8。普通 extra 字段按二进制处理，只有目标实现实际解码了其中的文本字段才值得追查。当前源码无法确认这台 SDK 37 设备的具体解码分支。

1. **识别时枚举 ZIP。** `recognizes()` 打开 ZIP、查找 `manifest.json`，再枚举到第一个合法 `.cmo.png`。如果 libcore 在构造 `ZipEntry` 时解码了此前某条目的坏注释，`ZipCoder` 抛出的 `IllegalArgumentException(cause)` 会穿过这里只捕获 `KmeerFormatException` 和 `ZipException` 的逻辑。它的 `message` 正好是 `cause.toString()`，管理器直接将其填入 Snackbar。`KmeerThemeArchive.kt:68–76,98–100`、`ThemeLibrary.kt:187`、`LibraryScreen.kt:124`
2. **转换时重新枚举 ZIP。** `open()` 会构造全部 42 个 `ZipEntry`，包括之后不会读取内容的 `.txt` 和嵌套 ZIP。如果坏注释位于第一个 CMO 之后，识别可以通过，转换会在解析任一 CMO 前以同样的消息失败。整个 ZIP 的归档注释通常由 `getComment()` 单独读取，这条链路没有调用。`KmeerThemeArchive.kt:79–95`、`KmeerConverter.kt:34–50`

**转换和安装的排除依据。** Realm 字符串、文件名设置和 `style_info` 的严格解码统一包装为 `Invalid UTF-8 in Kmeer data`。文件名设置用于字符串匹配，`.txt` 和嵌套 ZIP 的内容跳过，NinePatch 走 PNG 字节和像素检查。作者注释以 UTF‑8 写入 `theme.json`，素材落盘用哈希名。`MiniRealmReader.kt:208–217,315`、`KmeerTheme.kt:63–75`、`KmeerInput.kt:30–35`、`KmeerThemeArchive.kt:25–50,66`、`KmeerAssets.kt:43–51,75–89`、`KmeerConverter.kt:156–161,265–269`

`prepareKmeerTheme` 用 Kotlin `File.readText()` 读取生成的 manifest 和 mix 建议，再交给 kotlinx.serialization 解析字符串。安装会校验 `theme.json` 和 `conversion-report.json`，编码错误走 `ThemeFormatException`。这条 UI 链路以目录安装，`.vtheme` 打包分支未执行。沿途也没有 `Files.lines/readAllLines/newBufferedReader` 这类文本读取点可解释该包装。`KmeerImport.kt:12–47`、`Storage.kt:49–52`、`ThemeValidator.kt:29–36,78–84`、`ThemeJson.kt:93–105`、`ThemeLibrary.kt:190–195,283–288`、`KmeerConverter.kt:165–181`

**修复建议。** 让识别和转换共用一次 ZIP 目录解析，只解码所需的条目名。EFS 用 UTF‑8，GB18030 留给无 EFS 的旧包，跳过未使用的注释。若继续用 `ZipFile`，在 ZIP 边界捕获并保留字符编码异常的 cause，同时报告失败阶段和可用的条目序号。`KmeerThemeArchive.kt:68–100`

**真机对照。** 在同一个“导入主题文件”入口，分别选已经解出的 `[无漂浮].cmo.png` 和 `[有漂浮].cmo.png`。两份都能导入而原 ZIP 仍报原文，优先查外层 ZIP 枚举和散素材分支。任一单文件复现原文，就转查该变体走的共享导入链。这个对照可以区分 ZIP 专属路径和共享路径，无法单独区分两次 ZIP 枚举。`ThemeLibrary.kt:139–157`