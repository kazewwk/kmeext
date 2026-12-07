你是 Codex，继续和 Claude 协作验证 Velum（当前目录是源码，只读，不改文件、不联网、不碰 adb）。中文，简短，带 文件:行号。

真机（Android 17 / SDK 37，ART libcore）上在管理器 主题→导入→“导入主题文件”，选了一个 Kmeer 子主题发行 ZIP（118 MB），导入失败，Snackbar 原文：

    导入失败：java.nio.charset.MalformedInputException: Input length = 1

（注意：消息就是这一串，说明外层异常的 message 等于 MalformedInputException.toString()，比如 IllegalArgumentException(cause) 或 UncheckedIOException(cause) 这类包装；KmeerFormatException("Invalid UTF-8 in Kmeer data") 和 ThemeFormatException("JSON 文件不是有效的 UTF-8 编码") 的消息都对不上。）

ZIP 结构（中央目录 42 项，**全部带 EFS(0x800) 标志，文件名全是合法 UTF-8**，也都能按 GB18030 解码）：
```
初音未来1.0（花翼）/
初音未来1.0（花翼）/使用前须知.txt                       (1363 B, UTF-8 文本)
初音未来1.0（花翼）/已阅读并同意使用前须知/素材/*.jpg      (23 张，名字是 40 位 hex + _raw.jpg)
初音未来1.0（花翼）/已阅读并同意使用前须知/素材/兔子锚点.zip (21.9 MB，嵌套 zip)
初音未来1.0（花翼）/已阅读并同意使用前须知/素材/聊天*.png  (14 个小图标：聊天返回/聊天表情/聊天更多/...)
初音未来1.0（花翼）/已阅读并同意使用前须知/花翼_初音未来1.0[无漂浮].cmo.png (38.5 MB)
初音未来1.0（花翼）/已阅读并同意使用前须知/花翼_初音未来1.0[有漂浮].cmo.png (38.5 MB)
```
路径：ThemeLibrary.import → CmoContainer.readOrNull(zip) 为 null → KmeerConverter.isThemeArchive → KmeerThemeArchive.recognizes/openZip（ZipFile(file, GB18030)）→ convertArchive（两个变体）→ prepareKmeerTheme → installThemes。

请找出最可能抛出这个异常的位置（列 1–3 个候选并说明为什么 message 会是这一串），尤其考虑：
- Android libcore 的 java.util.zip.ZipFile 在给定非 UTF-8 Charset（GB18030）时对 EFS 的处理、ZipCoder 在名字/注释/extra 字段解码失败时抛 IllegalArgumentException(MalformedInputException)；recognizes() 只捕获 KmeerFormatException/ZipException；
- 转换中把 CMO 里的字符串、作者注释、文件名设置、Realm 字符串、NinePatch、嵌套 zip、.txt 当文本解码的地方（Files.lines/readAllLines/Path.readText/newBufferedReader/ZipCoder/String 构造 等，含 kotlin.io 和 kotlinx.serialization 路径）；
- installThemes / ThemeJson / 打包 .vtheme 时对 conversion-report.json、theme.json 注释、文件名的处理。
并给出修复建议，以及一个能区分候选的真机对照（只能用管理器 UI，例如单独导入其中一个 .cmo.png）。最后一条消息只输出答案 Markdown。
