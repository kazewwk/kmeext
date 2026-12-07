package io.github.kazewwk.kmeext.manager.fake

import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.FeatureIssue
import io.github.kazewwk.kmeext.manager.api.FrameworkCapability
import io.github.kazewwk.kmeext.manager.api.FrameworkRepository
import io.github.kazewwk.kmeext.manager.api.FrameworkState
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.HostRepository
import io.github.kazewwk.kmeext.manager.api.HostState
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.LogEntry
import io.github.kazewwk.kmeext.manager.api.LogRepository
import io.github.kazewwk.kmeext.manager.api.ManagerSettings
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.PreviewAssets
import io.github.kazewwk.kmeext.manager.api.PublishState
import io.github.kazewwk.kmeext.manager.api.ResolvedPreview
import io.github.kazewwk.kmeext.manager.api.SafeModeState
import io.github.kazewwk.kmeext.manager.api.Scheme
import io.github.kazewwk.kmeext.manager.api.SchemeRepository
import io.github.kazewwk.kmeext.manager.api.SettingsRepository
import io.github.kazewwk.kmeext.manager.api.SubThemeExport
import io.github.kazewwk.kmeext.manager.api.ThemeDetails
import io.github.kazewwk.kmeext.manager.api.ThemeKind
import io.github.kazewwk.kmeext.manager.api.ThemeOrigin
import io.github.kazewwk.kmeext.manager.api.ConversionReport
import io.github.kazewwk.kmeext.manager.api.ThemeLibrary
import io.github.kazewwk.kmeext.manager.api.ThemeSummary
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.manager.api.KmeextManager
import io.github.kazewwk.kmeext.manager.api.KmeerLabRepository
import io.github.kazewwk.kmeext.manager.api.KmeerRotationStatus
import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.InputStream

/**
 * In-memory manager used by screenshot tests, Compose previews and UI development.
 * The data mirrors what a real device with QQ and WeChat installed would show.
 */
class FakeKmeextManager(
    frameworkState: FrameworkState = DefaultFramework,
    hosts: List<HostState> = DefaultHosts,
    themes: List<ThemeSummary> = DefaultThemes,
    scopeCleared: Boolean = false,
) : KmeextManager {
    override val legacy = false
    override val frameworkScopeCleared = MutableStateFlow(scopeCleared)
    override suspend fun restoreScopeAndTheme() = Result.success(Unit)
    override suspend fun cleanupHosts() = Result.success(Unit)


    override val framework = object : FrameworkRepository {
        override val state = MutableStateFlow(frameworkState)
        override suspend fun requestScope(app: HostApp) = Result.success(Unit)
    }

    override val hosts = object : HostRepository {
        private val flow = MutableStateFlow(hosts)
        override val hosts: StateFlow<List<HostState>> = flow.asStateFlow()
        override suspend fun refresh() = Unit
        override suspend fun queryStatus() = Unit
        override suspend fun readapt(app: HostApp): Result<Adaptation> {
            val current = flow.value.first { it.app == app }.adaptation
            return Result.success(current)
        }
        override suspend fun reload(app: HostApp) = Result.success(Unit)
        override fun launch(app: HostApp) = Result.success(Unit)
        override suspend fun resetSafeMode(app: HostApp): Result<Unit> {
            flow.update { list -> list.map { if (it.app == app) it.copy(safeMode = SafeModeState.Normal) else it } }
            return Result.success(Unit)
        }
    }

    override val themes = object : ThemeLibrary {
        private val flow = MutableStateFlow(themes)
        override val themes: StateFlow<List<ThemeSummary>> = flow.asStateFlow()
        override suspend fun details(id: String): ThemeDetails? {
            val theme = flow.value.firstOrNull { it.id == id } ?: return null
            val chain = buildList {
                var cur: ThemeSummary? = theme
                while (cur != null) {
                    add(0, cur)
                    cur = cur.parentId?.let { pid -> flow.value.firstOrNull { it.id == pid } }
                }
            }
            return ThemeDetails(
                summary = theme,
                description = Descriptions[id],
                license = if (theme.builtIn) "CC-BY-4.0" else "CC-BY-NC-4.0",
                authorUrl = null,
                chain = chain,
                screenshots = emptyList(),
                conversion = if (theme.origin == ThemeOrigin.KMEER) {
                    ConversionReport(
                        mapped = 112, ignored = 3, unmapped = 2,
                        notes = listOf(
                            "铃声 ring_1、ring_10000 属于非视觉内容，已忽略",
                            "home_top_menu_at_right 会移动可点击控件，已忽略",
                            "side_center_bg_menu 在当前宿主版本中没有对应位置",
                        ),
                    )
                } else {
                    null
                },
                issues = if (theme.warningCount > 0) {
                    listOf(ValidationIssue(ValidationIssue.Severity.WARNING, "theme.json:effects.particles[0].fps", "帧率 90 超出范围，已按 60 处理"))
                } else {
                    emptyList()
                },
            )
        }
        override suspend fun import(source: Uri, onProgress: (Float) -> Unit): ImportResult =
            ImportResult.Failure("演示模式不支持导入", emptyList())
        override suspend fun export(id: String, target: Uri) = Result.success(Unit)
        override suspend fun delete(id: String): Result<Unit> {
            flow.update { list -> list.filterNot { it.id == id } }
            return Result.success(Unit)
        }
        override fun openImage(ref: ImageRef): InputStream? = null
    }

    private val labSettings = MutableStateFlow(KmeerLab())
    private val labPending = MutableStateFlow(false)
    private var publishedLab = KmeerLab().toHostJson()

    override val kmeerLab = object : KmeerLabRepository {
        override val settings = labSettings.asStateFlow()
        override val pendingPublish = labPending.asStateFlow()

        override suspend fun update(transform: (KmeerLab) -> KmeerLab): Result<KmeerLab> {
            val previous = labSettings.value
            val next = transform(previous).normalized()
            labSettings.value = next
            if (scheme.liveSync.value && next.toHostJson() != previous.toHostJson()) scheme.publishNow()
            else labPending.value = next.toHostJson() != publishedLab
            return Result.success(next)
        }
    }

    override val scheme: SchemeRepository = object : SchemeRepository {
        private val flow = MutableStateFlow(
            Scheme(
                name = "樱花 · 玻璃",
                baseId = "kmeext.base.glass",
                layers = listOf(MixLayer("kmeext.sub.sakura")),
                overrides = JsonObject(emptyMap()),
                perConversation = emptyMap(),
                updatedAtMillis = 1_764_900_000_000,
            ),
        )
        private val publishFlow = MutableStateFlow<PublishState>(PublishState.Published(1_764_900_000_000, 42, 3_412_000))
        private val live = MutableStateFlow(true)
        override val active: StateFlow<Scheme> = flow.asStateFlow()
        override val publish: StateFlow<PublishState> = publishFlow.asStateFlow()
        override val previewRevision = MutableStateFlow(0L)
        override val rotationStatus = MutableStateFlow(KmeerRotationStatus())
        override val liveSync: StateFlow<Boolean> = live.asStateFlow()
        override suspend fun preview(app: HostApp, dark: Boolean) = ResolvedPreview(
            app = app,
            dark = dark,
            theme = SampleTheme.resolve(dark, flow.value.overrides),
            assets = NoAssets,
            issues = emptyList(),
        )
        override suspend fun useTheme(themeId: String): Result<Unit> {
            flow.update { it.copy(layers = listOf(MixLayer(themeId))) }
            return Result.success(Unit)
        }
        override suspend fun update(transform: (Scheme) -> Scheme): Result<Scheme> {
            flow.update(transform)
            return Result.success(flow.value)
        }
        override suspend fun importUserAsset(source: Uri, kind: UserAssetKind) = Result.success("user-assets/demo")
        override suspend fun publishNow(): Result<Unit> {
            publishedLab = labSettings.value.toHostJson()
            labPending.value = false
            return Result.success(Unit)
        }
        override suspend fun setLiveSync(enabled: Boolean) {
            live.value = enabled
            if (enabled) publishNow()
        }
        override suspend fun exportAsSubTheme(meta: SubThemeExport, target: Uri) = Result.success(Unit)
    }

    override val settings = object : SettingsRepository {
        override val settings = MutableStateFlow(ManagerSettings())
        override suspend fun update(transform: (ManagerSettings) -> ManagerSettings) = settings.update(transform)
        override suspend fun resetSafeMode() = Result.success(Unit)
        override suspend fun clearAdaptationCache(app: HostApp?) = Result.success(Unit)
        override suspend fun importAdaptationOverride(source: Uri) = Result.success(Unit)
    }

    override val logs = object : LogRepository {
        override suspend fun recent(app: HostApp?, limit: Int) = SampleLogs.filter { app == null || it.app == app }.take(limit)
        override suspend fun export(target: Uri) = Result.success(Unit)
    }

    companion object {
        private const val NOW = 1_764_900_000_000L

        val DefaultFramework: FrameworkState = FrameworkState.Active(
            name = "LSPosed",
            version = "1.11.0",
            apiVersion = 102,
            scope = setOf(HostApp.QQ.packageName, HostApp.WECHAT.packageName),
            capabilities = FrameworkCapability.entries.toSet(),
        )

        val DefaultHosts = listOf(
            HostState(
                app = HostApp.QQ,
                installed = true,
                label = "QQ",
                versionName = "9.2.30",
                versionCode = 11_620,
                inScope = true,
                adaptation = Adaptation(Adaptation.Status.READY, 24, 24, emptyList(), NOW - 3_600_000),
                safeMode = SafeModeState.Normal,
                lastSeenMillis = NOW - 120_000,
                loadedBundleVersion = 42,
            ),
            HostState(
                app = HostApp.WECHAT,
                installed = true,
                label = "微信",
                versionName = "8.0.68",
                versionCode = 2_980,
                inScope = true,
                adaptation = Adaptation(
                    Adaptation.Status.PARTIAL, 19, 21,
                    listOf(
                        FeatureIssue("wechat.chat.bubble", "聊天气泡", "未找到气泡背景设置方法，已回退为宿主原样"),
                        FeatureIssue("wechat.input.panel", "输入框面板", "特征字符串在此版本中不存在"),
                    ),
                    NOW - 7_200_000,
                ),
                safeMode = SafeModeState.Normal,
                lastSeenMillis = NOW - 3_000_000,
                loadedBundleVersion = 41,
            ),
        )

        val DefaultThemes = listOf(
            theme("kmeext.base.glass", "玻璃底包", "Kmeext", ThemeKind.BASE, null, builtIn = true, tags = listOf("玻璃", "极简")),
            theme("kmeext.base.paper", "纸感底包", "Kmeext", ThemeKind.BASE, null, builtIn = true, tags = listOf("纸张", "浅色")),
            theme("kmeext.sub.sakura", "樱花", "Kmeext", ThemeKind.SUB, "kmeext.base.glass", builtIn = true, tags = listOf("粉色", "粒子")),
            theme("io.github.mint.night", "薄荷夜", "mint", ThemeKind.SUB, "kmeext.base.glass", tags = listOf("深色", "视频背景"), warnings = 1),
            theme("io.github.aki.ocean", "海盐汽水", "aki", ThemeKind.SUB, "kmeext.base.glass", tags = listOf("蓝色", "液态玻璃")),
            theme("io.github.lume.amber", "琥珀黄昏", "lume", ThemeKind.SUB, "kmeext.base.paper", targets = setOf(HostApp.QQ), tags = listOf("暖色")),
            theme("kmeer.compat.scarlet", "芙兰（兼容底包）", "Kmeer", ThemeKind.BASE, null, targets = setOf(HostApp.QQ), tags = listOf("Kmeer"), origin = ThemeOrigin.KMEER_COMPAT_BASE),
            theme("kmeer.import.starfall", "星落夜（Kmeer）", "示例作者", ThemeKind.SUB, "kmeer.compat.scarlet", targets = setOf(HostApp.QQ), tags = listOf("视频背景", "漂浮物"), origin = ThemeOrigin.KMEER),
        )

        private fun theme(
            id: String,
            name: String,
            author: String,
            kind: ThemeKind,
            parent: String?,
            builtIn: Boolean = false,
            targets: Set<HostApp> = HostApp.entries.toSet(),
            tags: List<String> = emptyList(),
            warnings: Int = 0,
            origin: ThemeOrigin = ThemeOrigin.KMEEXT,
        ) = ThemeSummary(
            id = id, name = name, author = author, version = "1.0.0", kind = kind, targets = targets,
            parentId = parent, builtIn = builtIn, cover = null, tags = tags,
            sizeBytes = if (kind == ThemeKind.BASE) 860_000 else 4_200_000,
            installedAtMillis = NOW, warningCount = warnings, origin = origin,
        )

        private val Descriptions = mapOf(
            "kmeext.base.glass" to "柔和的玻璃质感底包，覆盖全部界面槽位，适合作为子主题的基础。",
            "kmeext.sub.sakura" to "樱花粉配色、半透明气泡与飘落的花瓣粒子。",
            "io.github.mint.night" to "深色薄荷配色，聊天页使用循环视频背景。",
        )

        private val SampleLogs = listOf(
            LogEntry(NOW - 60_000, HostApp.QQ, LogEntry.Level.INFO, "Bundle", "已加载方案 #42（3.4 MB，17 个素材）"),
            LogEntry(NOW - 70_000, HostApp.QQ, LogEntry.Level.INFO, "Adapter", "QQ 9.2.30：24/24 项已定位（缓存命中）"),
            LogEntry(NOW - 3_000_000, HostApp.WECHAT, LogEntry.Level.WARN, "Adapter", "wechat.chat.bubble 未定位，已跳过"),
            LogEntry(NOW - 3_100_000, HostApp.WECHAT, LogEntry.Level.INFO, "Render", "设备档位 HIGH，液态玻璃已启用"),
        )
    }
}

private object NoAssets : PreviewAssets {
    override fun open(path: String): InputStream? = null
    override fun exists(path: String) = false
}

/** A compact resolved theme used by the fake manager's preview. */
internal object SampleTheme {
    private val json = Json { ignoreUnknownKeys = true }

    private val light = """
    {
      "tokens": {
        "color": {
          "primary": "#FFE86A92", "onPrimary": "#FFFFFFFF", "surface": "#B3FFFFFF",
          "textPrimary": "#FF2A2230", "textSecondary": "#99403446", "textOnBubbleSelf": "#FFFFFFFF",
          "divider": "#14000000", "badge": "#FFFF4D6D", "icon": "#FF5B4C63", "background": "#FFFFF1F5"
        },
        "radius": { "card": 16, "bubble": 18, "bar": 24 },
        "material": { "glass": { "type": "liquid", "blur": 24, "tint": "#40FFFFFF", "refraction": 0.6, "highlight": 0.8 } }
      },
      "surfaces": {
        "global": { "background": { "type": "gradient", "kind": "linear", "angle": 160,
          "stops": [["#FFFFE3EC", 0], ["#FFF6E7FF", 0.55], ["#FFE3F1FF", 1]] }, "transparent": true }
      },
      "components": {
        "titleBar": { "background": { "type": "material", "ref": "glass" }, "textColor": "#FF2A2230" },
        "tabBar": { "background": { "type": "material", "ref": "glass" }, "style": "floating", "radius": 24,
          "labelColor": { "normal": "#99403446", "selected": "#FFE86A92" } },
        "inputBar": { "background": { "type": "material", "ref": "glass" }, "fieldBackground": "#66FFFFFF", "fieldRadius": 20 },
        "bubble": { "self": { "background": { "type": "gradient", "kind": "linear", "angle": 135, "stops": [["#FFFF8FB1", 0], ["#FFE86A92", 1]] },
                              "textColor": "#FFFFFFFF", "radius": 18 },
                    "peer": { "background": { "type": "material", "ref": "glass" }, "textColor": "#FF2A2230", "radius": 18 } },
        "avatar": { "shape": "squircle", "radius": 14, "border": { "width": 1.5, "color": "#FFFFFFFF" } },
        "listItem": { "titleColor": "#FF2A2230", "subtitleColor": "#99403446",
                      "card": { "background": "#8CFFFFFF", "inset": [8, 3, 8, 3] },
                      "timeColor": "#FF9A5B73", "extraColor": "#FFE8456E",
                      "badge": { "color": "#FFFF4D6D", "textColor": "#FFFFFFFF" },
                      "tag": { "text": "SAKURA", "textColor": "#FFFFFFFF", "background": "#FFF28DB0" } },
        "badge": { "color": "#FFFF4D6D", "textColor": "#FFFFFFFF" },
        "chatTips": { "unread": { "background": "#E6FFFFFF", "textColor": "#FFE86A92" } },
        "inputField": { "hintText": { "zh": "和林夏说点什么…" }, "hintColor": "#99403446" }
      },
      "layout": { "main": { "headerHeight": 96, "listInset": 8 } },
      "decorations": { "main": [ { "src": { "type": "gradient", "kind": "linear", "angle": 120,
          "stops": [["#80FF9DBB", 0], ["#40B9A7FF", 1]] }, "anchor": "top", "height": 96 } ] },
      "effects": { "particles": [ { "preset": "sakura", "surfaces": ["main", "chat"], "count": 18 } ] }
    }
    """.trimIndent()

    private val dark = """
    {
      "tokens": { "color": { "textPrimary": "#FFF5E9EF", "textSecondary": "#99F5E9EF", "background": "#FF1A1219", "icon": "#FFE9D6E0" },
                  "material": { "glass": { "tint": "#33221A22" } } },
      "surfaces": { "global": { "background": { "type": "gradient", "kind": "linear", "angle": 160,
          "stops": [["#FF2B1724", 0], ["#FF1D1630", 0.55], ["#FF111C2B", 1]] } } },
      "components": {
        "titleBar": { "textColor": "#FFF5E9EF" },
        "bubble": { "peer": { "textColor": "#FFF5E9EF" } },
        "listItem": { "titleColor": "#FFF5E9EF", "subtitleColor": "#99F5E9EF" },
        "tabBar": { "labelColor": { "normal": "#99F5E9EF", "selected": "#FFFF8FB1" } }
      }
    }
    """.trimIndent()

    fun resolve(dark: Boolean, overrides: JsonObject): JsonObject {
        var result = json.parseToJsonElement(light).jsonObject
        if (dark) result = merge(result, json.parseToJsonElement(this.dark).jsonObject)
        return merge(result, overrides)
    }

    private fun merge(a: JsonObject, b: JsonObject): JsonObject {
        val out = a.toMutableMap()
        for ((k, v) in b) {
            val old = out[k]
            out[k] = if (old is JsonObject && v is JsonObject) merge(old, v) else v
        }
        return JsonObject(out)
    }
}
