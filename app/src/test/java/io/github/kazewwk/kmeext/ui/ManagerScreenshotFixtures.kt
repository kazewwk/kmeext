package io.github.kazewwk.kmeext.ui

import android.net.Uri
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.ConversionCategory
import io.github.kazewwk.kmeext.manager.api.ConversionReport
import io.github.kazewwk.kmeext.manager.api.ConversionReportEntry
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.HostState
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.ImportResult
import io.github.kazewwk.kmeext.manager.api.MixLayer
import io.github.kazewwk.kmeext.manager.api.PreviewAssets
import io.github.kazewwk.kmeext.manager.api.ResolvedPreview
import io.github.kazewwk.kmeext.manager.api.SafeModeState
import io.github.kazewwk.kmeext.manager.api.SchemeRepository
import io.github.kazewwk.kmeext.manager.api.ThemeKind
import io.github.kazewwk.kmeext.manager.api.ThemeLibrary
import io.github.kazewwk.kmeext.manager.api.ThemeOrigin
import io.github.kazewwk.kmeext.manager.api.ThemeSummary
import io.github.kazewwk.kmeext.manager.api.ValidationIssue
import io.github.kazewwk.kmeext.manager.api.KmeextManager
import io.github.kazewwk.kmeext.manager.fake.FakeKmeextManager
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.MixProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

internal const val GLASS_BASE = "kmeext.base.glass"
internal const val SAKURA = "kmeext.sub.sakura"
internal const val KMEER_FIXTURE = "kmeer.import.preview-fixture"
internal const val MISSING_BASE_THEME = "kmeer.import.missing-base"
internal const val DIRECTORY_DETAIL = """java.nio.charset.MalformedInputException: Input length = 1
Entry 18: assets/preview.png
The ZIP directory has an invalid UTF-8 entry name."""

internal fun screenshotManager(
    themeId: String = SAKURA,
    importSucceeds: Boolean = false,
    editBubble: Boolean = false,
    reportedHosts: Boolean = false,
    elderlyQq: Boolean = false,
): KmeextManager {
    val themesDir = File("../themes")
    val compatBases = themesDir.listFiles { file -> file.isDirectory && file.name.startsWith("kmeer.compat.") }
        .orEmpty().sortedBy { it.name }.map { LoadedTheme.load(it.toPath()) }
    val loaded = (listOf(
        LoadedTheme.load(File(themesDir, GLASS_BASE).toPath()),
        LoadedTheme.load(File(themesDir, SAKURA).toPath()),
        fixtureTheme(KMEER_FIXTURE, "海岸微光", "sub", GLASS_BASE, fixtureStyle, fixtureMedia()),
        fixtureTheme(MISSING_BASE_THEME, "晨雾来信", "sub", "kmeer.compat.absent", "{}"),
    ) + compatBases).associateBy { it.id }
    val catalog = loaded.values.map { theme ->
        val m = theme.manifest
        val origin = when {
            m.id.startsWith("kmeer.compat.") -> ThemeOrigin.KMEER_COMPAT_BASE
            m.id == KMEER_FIXTURE || m.id == MISSING_BASE_THEME -> ThemeOrigin.KMEER
            else -> ThemeOrigin.KMEEXT
        }
        ThemeSummary(
            m.id, m.name(), m.author?.name, m.version.toString(), ThemeKind.valueOf(m.kind.name),
            setOf(HostApp.QQ, HostApp.WECHAT), m.extends?.id, origin != ThemeOrigin.KMEER,
            m.cover?.let { ImageRef.ThemeAsset(m.id, it) }, m.tags, 123_000, 0, 0, origin,
        )
    }
    val fake = if (reportedHosts) FakeKmeextManager(themes = catalog, hosts = listOf(
        HostState(HostApp.QQ, true, "QQ", "9.3.90", 17090, true,
            Adaptation(Adaptation.Status.READY, 86, 86, emptyList(), 1_764_900_000_000),
            SafeModeState.Normal, 1_764_900_000_000, 42,
            hostMode = "ELDERLY".takeIf { elderlyQq }, transparencyDisabled = elderlyQq),
        HostState(HostApp.WECHAT, true, "微信", "8.0.80", 3220, true,
            Adaptation(Adaptation.Status.PARTIAL, 37, 39, emptyList(), 1_764_900_000_000),
            SafeModeState(SafeModeState.Level.REDUCED, null, 1_764_900_000_000), 1_764_900_000_000, 42),
    ).let { if (elderlyQq) it.take(1) else it }) else FakeKmeextManager(themes = catalog)
    val repo = ThemeResolver(InMemoryThemeRepository(loaded.values))
    return object : KmeextManager by fake {
        override val themes: ThemeLibrary = object : ThemeLibrary by fake.themes {
            override suspend fun details(id: String) = fake.themes.details(id)?.let {
                if (id != KMEER_FIXTURE) it else it.copy(conversion = ConversionReport(
                    mapped = 88, ignored = 7, unmapped = 9, notes = emptyList(), baseFallback = 34,
                    entries = listOf(
                        ConversionReportEntry("home_item_bg_top", ConversionCategory.IGNORED, "列表复用同一行底，置顶状态使用标记"),
                        ConversionReportEntry("chat_float_img", ConversionCategory.UNMAPPED, "主题和底包均缺少对应的素材文件"),
                    ),
                ))
            }

            override fun openImage(ref: ImageRef) = (ref as? ImageRef.ThemeAsset)?.let {
                loaded[it.themeId]?.source?.open(it.path)
            }

            override suspend fun import(source: Uri, onProgress: (Float) -> Unit): ImportResult = if (importSucceeds) {
                ImportResult.Success(catalog.first { it.id == KMEER_FIXTURE }, null, emptyList())
            } else ImportResult.Failure(
                "压缩包中有无法解码的文件名。",
                listOf(ValidationIssue(ValidationIssue.Severity.ERROR, "import:DIRECTORY", DIRECTORY_DETAIL)),
            )
        }
        override val scheme: SchemeRepository = object : SchemeRepository by fake.scheme {
            override suspend fun preview(app: HostApp, dark: Boolean): ResolvedPreview = withContext(Dispatchers.IO) {
                val target = if (app == HostApp.QQ) HostTarget.QQ else HostTarget.WECHAT
                val resolved = if (editBubble) {
                    repo.resolve(MixProfile("樱花", GLASS_BASE, overrides = active.value.overrides), userAssets = null, selectedSubTheme = SAKURA)
                } else repo.resolve(themeId)
                val view = BundleWriter.preview(resolved, target, dark)
                ResolvedPreview(app, dark, view.theme, object : PreviewAssets {
                    override fun open(path: String) = view.assets[path]?.let { it.source.open(it.path) }
                    override fun exists(path: String) = path in view.assets
                }, emptyList())
            }
        }.also { scheme ->
            if (editBubble) kotlinx.coroutines.runBlocking {
                scheme.update {
                    it.copy(overrides = Json.parseToJsonElement(
                        """{"components":{"bubble":{"self":{"background":"#F2C1D0","image":null,"textColor":"#101010"}}}}""",
                    ).jsonObject)
                }
            }
            if (themeId != SAKURA) {
                kotlinx.coroutines.runBlocking {
                    scheme.update { it.copy(baseId = GLASS_BASE, name = "海岸微光", layers = listOf(MixLayer(themeId))) }
                }
            }
        }
    }
}

private fun fixtureTheme(
    id: String,
    name: String,
    kind: String,
    parent: String,
    style: String,
    media: Map<String, ByteArray> = emptyMap(),
): LoadedTheme = LoadedTheme.load(MemoryThemeSource(
    media + mapOf(
        "manifest.json" to """
            {"format":1,"id":"$id","name":"$name","version":"1.0.0","kind":"$kind",
             "extends":{"id":"$parent","version":"*"},"targets":["qq","wechat"],"author":"Kmeext"}
        """.trimIndent().toByteArray(),
        "theme.json" to style.toByteArray(),
    ),
))

private val fixtureStyle = """
{
  "tokens":{"color":{"textPrimary":"#113742","textSecondary":"#2B4E58","surface":"#E6F5F4",
    "dark":{"textPrimary":"#E9FBFB","textSecondary":"#C4E7E9","surface":"#14323D"}}},
  "surfaces":{
    "main":{"background":{"${'$'}replace":true,"type":"image","src":"assets/coast.png","scale":"scroll","anchor":"top","dim":0.12}},
    "chat":{"background":{"${'$'}replace":true,"type":"image","src":"assets/chat.png","scale":"fit","align":"center"}}
  },
  "components":{
    "avatar":{"frame":"assets/frame.png","dark":{"frame":"assets/frame.png"}},
    "bubble":{
      "self":{"image":{"normal":"assets/self.9.png","dark":{"normal":"assets/self.9.png"}},"textColor":"#214239"},
      "peer":{"image":{"normal":"assets/peer.9.png","dark":{"normal":"assets/peer.9.png"}},"textColor":"#143346"}
    },
    "inputField":{"hintText":"海岸微光"},
    "tabBar":{"style":"docked"}
  },
  "icons":{
    "tab.message":{"normal":"assets/glyph.png","selected":"assets/glyph.png","dark":{"normal":"assets/glyph.png","selected":"assets/glyph.png"}},
    "input.voice":{"normal":"assets/glyph.png","dark":{"normal":"assets/glyph.png"}},
    "input.more":{"normal":"assets/glyph.png","dark":{"normal":"assets/glyph.png"}}
  },
  "effects":{"particles":[{"preset":"float","surfaces":["chat"],"layer":"front","count":2,
    "relativeScale":[0.15,0.24],"sprites":["assets/sprite.png"]}]},
  "apps":{"wechat":{"surfaces":{"main":{"background":{"${'$'}replace":true,"type":"image","src":"assets/coast.png","scale":"crop","align":"bottom"}}}}}
}
""".trimIndent()

private fun fixtureMedia(): Map<String, ByteArray> = mapOf(
    "assets/coast.png" to fixtureLandscape(384, 1440, 0xC5F3EB, 0x3A839D),
    "assets/chat.png" to fixtureLandscape(440, 680, 0xF4E7BC, 0x66ADC2),
    "assets/frame.png" to fixtureImage(72, 72) {
        color = Color(0x2B9AA8)
        stroke = java.awt.BasicStroke(5f)
        drawOval(4, 4, 64, 64)
        fillOval(50, 4, 14, 14)
    },
    "assets/glyph.png" to fixtureImage(48, 48) {
        color = Color(0x267B93)
        fillRoundRect(3, 3, 42, 42, 16, 16)
        color = Color(0xDEF9F3)
        fillOval(12, 19, 24, 14)
        fillOval(18, 12, 12, 16)
    },
    "assets/sprite.png" to fixtureImage(72, 72) {
        color = Color(247, 240, 178, 210)
        fillOval(11, 29, 49, 22)
        color = Color(0x5C9DAD)
        fillOval(32, 19, 20, 16)
    },
    "assets/self.9.png" to fixturePatch(0xBAF1D8),
    "assets/peer.9.png" to fixturePatch(0xE6FAFC),
)

private fun fixtureLandscape(width: Int, height: Int, start: Int, end: Int) = fixtureImage(width, height) {
    paint = GradientPaint(0f, 0f, Color(start), width.toFloat(), height.toFloat(), Color(end))
    fillRect(0, 0, width, height)
    color = Color(255, 255, 255, 90)
    fillOval(width / 7, height / 20, width / 2, width / 2)
    repeat(8) { row ->
        color = Color(17, 91, 112, 30 + row * 7)
        fillOval(-width / 3 + (row % 2) * width / 4, height / 4 + row * height / 10, width * 2, height / 4)
    }
}

private fun fixturePatch(rgb: Int) = fixtureImage(38, 30) {
    color = Color(rgb)
    fillRoundRect(1, 1, 36, 28, 14, 14)
    color = Color.BLACK
    fillRect(11, 0, 16, 1)
    fillRect(0, 11, 1, 8)
}

private fun fixtureImage(width: Int, height: Int, draw: java.awt.Graphics2D.() -> Unit): ByteArray {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        draw()
        dispose()
    }
    return ByteArrayOutputStream().use { output -> ImageIO.write(image, "png", output); output.toByteArray() }
}
