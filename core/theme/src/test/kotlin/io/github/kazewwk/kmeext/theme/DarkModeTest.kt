package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DarkModeTest {
    @Test fun studioPolicyAppliesToResolvedViewsAndLeavesLightUntouched() {
        val base = theme(style = """
            {
              "tokens":{"color":{"surface":"#FFF0F4","dark":{"surface":"#251927"}}},
              "surfaces":{"chat":{"transparent":true,"background":{"type":"layers","layers":[
                {"type":"image","src":"assets/sample.png","z":0},
                {"type":"color","color":"#40FFEEFF","z":1}
              ]},"dark":{"dim":0.40}}},
              "components":{"titleBar":{"textColor":"#402630","dark":{"textColor":"#FFF0F4"}}}
            }
        """.trimIndent(), assets = mapOf("assets/sample.png" to byteArrayOf(0)))
        val resolver = ThemeResolver(InMemoryThemeRepository(listOf(base)))
        fun resolved(policy: String) = resolver.resolve(MixProfile("Dark mode", base.id, overrides = json("""{"darkMode":"$policy"}""")))
        val auto = resolved("automatic")
        val same = resolved("sameAsLight")
        val background = resolved("backgroundOnly")
        for (host in HostTarget.entries) {
            assertEquals(auto.view(host).model.components.titleBar, same.view(host, true).model.components.titleBar)
            assertNotEquals(auto.view(host).model.components.titleBar, auto.view(host, true).model.components.titleBar)
            assertEquals(auto.view(host).model.components.titleBar, background.view(host).model.components.titleBar)
            val dark = background.view(host, true)
            assertNull(dark.model.components.titleBar)
            val chat = dark.model.surface("chat")
            assertEquals(.4f, chat.dim)
            assertEquals(true, chat.transparent)
            assertTrue((chat.background as Background.Layers).layers.single() is Background.Image)
        }
    }

    @Test fun sampleThemeDarkViewsCoverTheirLightFields() {
        val root = Path.of("../../themes")
        val glass = LoadedTheme.load(root.resolve("kmeext.base.glass"))
        val sakura = LoadedTheme.load(root.resolve("kmeext.sub.sakura"))
        try {
            val resolver = ThemeResolver(InMemoryThemeRepository(listOf(glass, sakura)))
            for (theme in listOf(glass, sakura)) for (host in HostTarget.entries) {
                val resolved = resolver.resolve(theme)
                val light = resolved.view(host)
                val dark = resolved.view(host, true)
                for (section in listOf("tokens", "components", "surfaces", "icons", "layout")) {
                    val lightFields = light.json[section] as? JsonObject ?: continue
                    val darkFields = assertNotNull(dark.json[section] as? JsonObject)
                    assertTrue(darkFields.keys.containsAll(lightFields.keys), "${theme.id} ${host.key}: $section")
                }
                val text = assertNotNull(dark.model.color("textPrimary"))
                val surface = assertNotNull(dark.model.color("surface"))
                assertTrue(ColorContrast.ratio(text, ColorContrast.composite(surface, ThemeColor.BLACK)) >= 4.5)
                assertFalse(light.model.color("surface") == dark.model.color("surface"))
                assertNotNull(dark.model.components.bubble?.peer?.image)
                assertEquals(light.json["layout"], dark.json["layout"])
                assertEquals(light.model.layout, dark.model.layout)
                assertEquals(0f, dark.model.components.bubble?.peer?.imageDim)
                assertEquals(0f, dark.model.components.bubble?.self?.imageDim)
                for (page in SurfaceStyle.KNOWN_PAGES) {
                    val backdrop = dark.model.surface(page)
                    assertNotNull(backdrop.background, "${theme.id} ${host.key}: $page")
                    val dimRange = if (theme.id == sakura.id && page == "chat") 0f..0f else .30f..0.55f
                    assertTrue((backdrop.dim ?: 0f) in dimRange, page)
                }
            }
        } finally {
            glass.source.close()
            sakura.source.close()
        }
    }

    @Test fun sakuraChatUsesOpaqueDarkGradientWithItsOwnGlow() {
        val root = Path.of("../../themes")
        val glass = LoadedTheme.load(root.resolve("kmeext.base.glass"))
        val sakura = LoadedTheme.load(root.resolve("kmeext.sub.sakura"))
        glass.source.use {
            sakura.source.use {
                val resolved = ThemeResolver(InMemoryThemeRepository(listOf(glass, sakura))).resolve(sakura)
                for (host in HostTarget.entries) {
                    val model = resolved.view(host, true).model
                    val chat = model.surface("chat")
                    val layers = assertIs<Background.Layers>(chat.background).layers
                    assertEquals(2, layers.size)
                    val gradient = assertIs<Background.Gradient>(layers.first())
                    assertEquals(listOf("#FF2C1E37", "#FF3B2B4B"), gradient.stops.map { it.color.normal?.toHex() })
                    assertEquals(listOf(0f, 1f), gradient.stops.map { it.position })
                    assertEquals(.52f, assertIs<Background.Image>(layers.last()).dim)
                    assertEquals(0f, chat.dim)
                    assertEquals(false, chat.liveWallpaper)
                    assertNull(model.surface("main").liveWallpaper)
                    assertNotNull(model.effects.liveWallpaper)
                }
            }
        }
    }
}
