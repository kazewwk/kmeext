package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeValidator
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.LayerEnter
import io.github.kazewwk.kmeext.theme.model.ScrollAnchor
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VideoGeometry
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@EnabledIfEnvironmentVariable(named = "KMEEXT_KMEER_SAMPLES", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KmeerSamplesTest {
    companion object {
        @TempDir
        @JvmStatic
        lateinit var output: Path
    }

    private val samples by lazy { Path.of(System.getenv("KMEEXT_KMEER_SAMPLES")) }
    private val adaptation by lazy {
        val archive = listOf("adaptation-3.14.4-qq9.3.70.zip", "美化适配文件3.14.4(适用9.3.70）.zip")
            .map(samples::resolve).firstOrNull(Files::isRegularFile)
        assertNotNull(archive, "Add the original 3.14.4 adaptation ZIP to $samples")
    }
    private val bases by lazy { KmeerLibraryImporter().import(adaptation, output.resolve("bases")) }

    private fun sampleArchive(host: String): Path =
        samples.resolve(if (host == "flower") "初音未来1.0（花翼）.zip" else "魔理沙1.0（芙兰）.zip")

    private val convertedArchives by lazy {
        assertEquals(7, bases.size)
        listOf("flower", "flan").associateWith { host ->
            KmeerConverter().convertArchive(sampleArchive(host), output.resolve(host), output.resolve("bases"))
        }
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource(
        "flower,无漂浮,30,108,0",
        "flower,有漂浮,33,105,0",
        "flan,静态,36,120,0",
        "flan,动态1,37,119,1",
        "flan,动态2,38,118,2",
        "flan,动态3,39,117,3",
    )
    fun variants(host: String, variant: String, resources: Int, settings: Int, videos: Int) {
        assertEquals(7, bases.size)
        val archive = sampleArchive(host)
        val report = convertedArchives.getValue(host).entries.single { "[$variant]" in it.key }.value
        val theme = KmeerThemeArchive.open(archive).use { zip ->
            zip.read(zip.members.single { "[$variant]" in it }, output.resolve("assets-$host-$variant"))
        }
        assertEquals(if (host == "flower") 29 else 0, theme.looseMedia.size)
        assertEquals(if (host == "flower") 13 else 0, theme.looseMedia.values.map { it.member }.toSet().size)
        assertTrue(theme.notices.isEmpty(), theme.notices.toString())
        assertEquals(1L, theme.schemaVersion)
        assertEquals(host, theme.info.hostModule)
        assertEquals(resources, theme.resources.size)
        assertEquals(settings, theme.settings.size)
        assertEquals(videos, theme.resources.values.count { Media.detect(it.variants.values.first())?.video == true })
        assertNotNull(theme.cover)
        assertEquals(
            if (host == "flower") "初音未来1.0[$variant]" else "魔理沙[$variant]1.0",
            theme.info.name,
        )
        assertEquals("bilibili@暝决", theme.info.author)
        val description = assertNotNull(theme.info.description)
        assertTrue(description.contains(if (host == "flower") "她好美" else "雾雨魔理沙"))
        val ini = assertNotNull(theme.infoIni).kmeerText().text
        assertTrue(ini.contains("主题名称=${theme.info.name}"))
        assertTrue(ini.contains("作者=bilibili@暝决"))
        assertTrue(ini.contains("资源简介="))
        assertTrue('�' !in ini)
        for ((id, loose) in theme.looseMedia) {
            assertEquals(theme.settings.getValue(id).substringAfterLast('/').substringAfterLast('\\'),
                loose.member.substringAfterLast('/'))
            assertTrue('�' !in loose.member)
        }
        val knownVideos = mapOf(
            "home_anim_bg" to "47c59aab8ea699b42aa413df8e06a1fa42b5c05aeac24c69eb499a9f0123ff90",
            "chat_anim_bg" to "5668155059fc56fde3133d5bbe44c3a78e35e4ffe2a384f3714432a58e813d3e",
            "side_anim_bg" to "bab521d36c36929a764eb15b42baa11b5f9baf5eed3dccc7d0efd74048c71921",
        )
        for ((id, digest) in knownVideos) {
            theme.resources[id]?.preferred(KmeerDensity.QHD)?.let { assertEquals(digest, KmeerAssets.hash(it)) }
        }

        val target = output.resolve(host).resolve(report.themeId)
        val loaded = bases.values.map { LoadedTheme.load(output.resolve("bases").resolve(it.themeId)) }
        try {
            val repo = InMemoryThemeRepository(loaded)
            val result = ThemeValidator(repo).validate(target)
            assertTrue(result.isValid, result.errors.joinToString())
            assertEquals(KmeerSlots.baseId(host), result.manifest?.extends?.id)
            LoadedTheme.load(target).source.use { source ->
                val loadedTheme = LoadedTheme.load(source)
                val export = KmeerExportMapping.from(loadedTheme, output.resolve("export-$host-$variant"))
                val original = theme.looseMedia.mapValues { (_, loose) ->
                    KmeerResource(mapOf(KmeerDensity.QHD to loose.bytes))
                } + theme.resources
                assertEquals(theme.settings, export.theme.settings)
                assertEquals(theme.info, export.theme.info)
                assertContentEquals(theme.infoIni, export.theme.infoIni)
                assertContentEquals(theme.preview, export.theme.preview)
                assertContentEquals(theme.cover, export.theme.cover)
                assertEquals(original.keys, export.checklist.resourceIds)
                assertTrue(export.checklist.omissions.isEmpty(), export.checklist.omissions.toString())
                for ((id, resource) in original) {
                    val written = export.theme.resources.getValue(id).variants
                    assertEquals(resource.variants.keys, written.keys, id)
                    for ((density, bytes) in resource.variants) assertContentEquals(bytes, written.getValue(density), id)
                }
                val resolved = ThemeResolver(repo).resolve(loadedTheme)
                for (app in HostTarget.entries) {
                    val light = resolved.view(app)
                    val darkView = resolved.view(app, true)
                    if (app == HostTarget.QQ && host == "flower") {
                        assertTrue(light.model.icons["drawer.lab"] is IconSpec.Image, "$variant Lab artwork")
                    }
                    val lightChat = light.model.surface("chat")
                    val darkChat = darkView.model.surface("chat")
                    assertEquals(lightChat.background, darkChat.background)
                    assertTrue((darkChat.dim ?: 0f) in .30f..0.55f)
                    assertEquals(true, lightChat.transparent)
                    assertTrue(light.json != darkView.json)
                    assertEquals(light.json["layout"], darkView.json["layout"], "$variant ${app.key}: layout fields")
                    assertEquals(light.model.layout, darkView.model.layout)
                    assertEquals(light.model.icons, darkView.model.icons)
                    assertEquals(light.model.decorations, darkView.model.decorations)
                    assertEquals(light.model.effects.particles, darkView.model.effects.particles)
                    assertEquals(light.model.components.avatar, darkView.model.components.avatar)
                    assertEquals(light.model.components.listItem?.tag?.background, darkView.model.components.listItem?.tag?.background)
                    for ((before, after) in listOf(light.model.components.bubble?.self to darkView.model.components.bubble?.self,
                        light.model.components.bubble?.peer to darkView.model.components.bubble?.peer)) {
                        assertEquals(before?.image, after?.image)
                        assertEquals(before?.pressedImage, after?.pressedImage)
                        assertEquals(0f, assertNotNull(after).imageDim)
                    }
                    for (page in SurfaceStyle.KNOWN_PAGES) {
                        val surface = darkView.model.surface(page)
                        assertNotNull(surface.background, "$variant ${app.key}: $page")
                        assertTrue(surface.background != Background.None)
                        assertTrue((surface.dim ?: 0f) in .30f..0.55f, page)
                        val layers = (surface.background as? Background.Layers)?.layers.orEmpty()
                        assertTrue(layers.filterIsInstance<Background.Image>().filter { it.aboveWallpaperMask }.all { it.dim == 0f })
                    }
                    val pinned = darkView.model.components.listItem?.pinnedBackground
                    if (app == HostTarget.QQ && host == "flower") assertNotNull(pinned) else assertNull(pinned)
                    assertNull(darkView.model.components.listItem?.messageBoxBackground)
                    for (dark in listOf(false, true)) {
                        val rendered = resolved.view(app, dark).model
                        assertNotNull(rendered.surface("chat").background)
                        val pages = if (app == HostTarget.QQ) listOf("main", "chat", "drawer") else listOf("main", "chat")
                        val expected = videos - if (app == HostTarget.WECHAT && "side_anim_bg" in theme.resources) 1 else 0
                        val movies = pages.flatMap { (rendered.surface(it).background as? Background.Layers)?.layers.orEmpty() }
                            .filterIsInstance<Background.Video>()
                        assertEquals(expected, movies.size)
                        assertTrue(movies.all { it.geometry == VideoGeometry.KMEER && it.motion.enter == LayerEnter.RISE })
                        for ((prefix, page) in mapOf("home" to "main", "chat" to "chat", "side" to "drawer")) {
                            if (page in pages && "${prefix}_float_img" in theme.resources) {
                                val layers = (rendered.surface(page).background as Background.Layers).layers
                                assertTrue(layers.filterIsInstance<Background.Image>().any { it.particles != null })
                            }
                        }
                    }
                }
            }
        } finally {
            loaded.forEach { it.source.close() }
        }
        assertEquals(resources + settings, report.entries.size)
        val style = readJson(target.resolve("theme.json")).getValue("apps").jsonObject.getValue("qq").jsonObject
        if (host == "flower") {
            val special = style.getValue("surfaces").jsonObject.getValue("chat").jsonObject
                .getValue("special").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive("input"), special["scope"])
            assertEquals(JsonPrimitive(true), special["caseSensitive"])
            assertEquals(JsonPrimitive(0), special["duration"])
            assertEquals(ConversionStatus.BASE, report.entries.single { it.id == "dialog_bg" }.status)
            assertEquals(ConversionStatus.MAPPED, report.entries.single { it.id == "home_top_ico_user" }.status)
            assertTrue(report.entries.count {
                it.source == "setting" && it.status == ConversionStatus.MAPPED && it.reason.startsWith("Imported loose ZIP")
            } >= 29)
        }
        printSummary(theme.info.name, report)
    }

    @Test
    fun solidBubbleClearsTheInheritedImageAndKeepingVideoModeDoesNotInventVideo() {
        val theme = KmeerTheme(4, KmeerThemeInfo("solid", hostModule = "flan"), emptyMap(),
            mapOf("bubble" to "#123456", "bubble_my" to "#123456", "chat_main_bg_1.mode" to "4", "chat_anim_bg.mode" to "5"))
        val outputTheme = output.resolve("solid")
        KmeerConverter().convert(theme, outputTheme, output.resolve("bases"))
        val parent = LoadedTheme.load(output.resolve("bases/kmeer.compat.scarlet"))
        val child = LoadedTheme.load(outputTheme)
        try {
            val resolved = ThemeResolver(InMemoryThemeRepository(listOf(parent))).resolve(child).view(HostTarget.QQ)
            val bubble = assertNotNull(resolved.model.components.bubble?.peer)
            assertNull(bubble.image)
            assertEquals(Background.Color(ThemeColor.parse("#123456")), bubble.background)
            val chat = resolved.model.surface("chat").background as Background.Layers
            assertTrue(chat.layers.none { it is Background.Video })
            val image = chat.layers.filterIsInstance<Background.Image>().first()
            assertEquals(ScrollAnchor.BOTTOM, image.shortImageAnchor)
        } finally {
            parent.source.close()
            child.source.close()
        }
    }

    @Test
    fun adaptationLibrary() {
        val modules = mapOf(
            "rabbit" to "usagi", "flower" to "hana", "sweet" to "amai", "tea" to "ocha",
            "flan" to "scarlet", "ccon" to "breeze", "ling" to "rrine",
        )
        assertEquals(modules.values.toSet(), bases.keys)
        val shared = KmeerLibraryImporter().read(adaptation).getValue("usagi").resources
        for ((host, module) in modules) {
            val report = bases.getValue(module)
            val path = output.resolve("bases").resolve(report.themeId)
            val result = ThemeValidator().validate(path)
            assertTrue(result.isValid, result.errors.joinToString())
            assertEquals("kmeer.compat.$module", result.manifest?.id)
            assertEquals("3.14.4", result.manifest?.version.toString())
            assertEquals("Kmeer", result.manifest?.author?.name)
            val cover = assertNotNull(result.manifest?.cover, "Missing cover for $module")
            val original = shared.getValue("theme_card_bg_$host").preferred(KmeerDensity.QHD)
            assertContentEquals(original, Files.readAllBytes(path.resolve(cover)), "Cover bytes changed for $module")
            assertTrue(report.counts.getValue(ConversionStatus.MAPPED) > 0)
            val style = readJson(path.resolve("theme.json"))
            val dark = style.getValue("apps").jsonObject.getValue("qq").jsonObject.getValue("dark").jsonObject
            assertEquals(SurfaceStyle.KNOWN_PAGES, dark.getValue("surfaces").jsonObject.keys)
            if (module == "hana") {
                val sample = DesktopKmeerPngReader.sample(Files.readAllBytes(path.resolve("assets/kmeer/home_main_bg_1.qhd.webp")))
                assertNotNull(sample, "CLI must sample WebP wallpaper color and luminance")
                val expected = (30 + 25 * sample.luminance).toInt().coerceIn(30, 55) / 100.0
                assertEquals(JsonPrimitive(expected), dark.getValue("surfaces").jsonObject.getValue("main").jsonObject["dim"])
            }
            val catalog = readJson(path.resolve("kmeer-resources.json"))
            assertTrue(catalog.isNotEmpty())
            assertTrue("tao_zi" !in catalog)
            assertTrue(report.entries.filter { it.reasonCode == "kmeer_account_required" && it.id !in catalog }.all {
                it.reason == "账户关联行，未读取素材列" && it.status == ConversionStatus.IGNORED
            })
            val onDisk = readJson(path.resolve("conversion-report.json"))
            assertEquals(JsonPrimitive(report.authorizationSkipped), onDisk["authorizationSkipped"])
            for (asset in catalog.values.flatMap { it.jsonObject.values }) {
                val file = path.resolve(asset.jsonObject.getValue("file").jsonPrimitive.content)
                assertTrue(Files.isRegularFile(file))
                assertNotNull(asset.jsonObject["npTc"])
            }
            printSummary(module, report)
        }
    }

    private fun readJson(path: Path) = ThemeJson.parseObject(Files.readAllBytes(path), path.toString())

    private fun printSummary(name: String, report: ConversionReport) {
        val examples = report.entries.filter { it.status == ConversionStatus.UNMAPPED }.take(4)
            .joinToString { it.id }
        println("$name ${report.counts} authorizationSkipped=${report.authorizationSkipped} " +
            "unverified=${report.entries.count { it.reasonCode == "kmeer_access_unverified" }} unmappedExamples=[$examples]")
    }
}
