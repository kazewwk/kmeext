package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.ThemeJson
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KmeerDarkStyleTest {
    @TempDir lateinit var temp: Path

    @Test fun authoredAccentWinsOverTitleAndSampledWallpaper() {
        val dark = converted(mapOf("home_item_tipsbg_sl" to "#FF0000", "home_item_title_textcolor" to "#00FF00"))
        val palette = dark.getValue("tokens").jsonObject.getValue("color").jsonObject
        assertEquals("#CC302121", palette.getValue("surface").jsonPrimitive.content)
        assertEquals("#B8302121", palette.getValue("chrome").jsonPrimitive.content)
        assertEquals("#99543B3B", palette.getValue("divider").jsonPrimitive.content)
        val components = dark.getValue("components").jsonObject
        assertEquals("@color/surface", components.getValue("inputField").jsonObject.getValue("background").jsonPrimitive.content)
        assertEquals("@color/chrome", components.getValue("titleBar").jsonObject.getValue("background").jsonPrimitive.content)
        assertEquals("@color/surface", components.getValue("searchBar").jsonObject.getValue("left").jsonPrimitive.content)
        assertEquals(SurfaceStyle.KNOWN_PAGES, dark.getValue("surfaces").jsonObject.keys)
    }

    @Test fun brightTitleHueLowersPanelLightnessForMutedText() {
        val palette = converted(mapOf("chat_title_text_color" to "#FFFF00"), wallpaper = 0xffffff)
            .getValue("tokens").jsonObject.getValue("color").jsonObject
        val surface = ThemeColor.parse(palette.getValue("surface").jsonPrimitive.content)
        assertEquals("#CC27271B", surface.toHex())
        for ((key, value) in mapOf("textPrimary" to "#FFF3F1F6", "textSecondary" to "#FFC9C4D2", "textTertiary" to "#FF9C96A8")) {
            val text = ThemeColor.parse(palette.getValue(key).jsonPrimitive.content)
            assertEquals(value, text.toHex())
            assertTrue(ColorContrast.ratio(text, ThemeColor(surface.argb or (255 shl 24))) >= 4.5, key)
        }
    }

    @Test fun missingAccentAndTitleUseTheAverageWallpaperHue() {
        val dark = converted(emptyMap())
        val palette = dark.getValue("tokens").jsonObject.getValue("color").jsonObject
        assertEquals("#CC212130", palette.getValue("surface").jsonPrimitive.content)
        assertNull(dark["layout"])
        val main = dark.getValue("surfaces").jsonObject.getValue("main").jsonObject
        assertEquals("0.31", main.getValue("dim").jsonPrimitive.content)
    }

    @Test fun tabArtworkSharesTheAuthorHueAcrossBothHostsAndModes() {
        converted(mapOf("home_item_tipsbg_sl" to "#FFFFFFFF", "home_item_topico_bg" to "#FF99DAF0"), tabArtwork = true)
        val apps = ThemeJson.parseObject(Files.readAllBytes(temp.resolve("converted/theme.json")), "theme.json")
            .getValue("apps").jsonObject
        val palettes = listOf("qq", "wechat").map { host ->
            val light = apps.getValue(host).jsonObject
            val dark = light.getValue("dark").jsonObject
            for (mode in listOf(light, dark)) {
                val tab = mode.getValue("components").jsonObject.getValue("tabBar").jsonObject
                for (key in listOf("labelColor", "iconTint")) {
                    assertEquals("#FF99DAF0", tab.getValue(key).jsonObject.getValue("selected").jsonPrimitive.content)
                }
            }
            dark.getValue("tokens").jsonObject.getValue("color").jsonObject.getValue("surface").jsonPrimitive.content
        }
        assertEquals(palettes.first(), palettes.last())
        val surface = ThemeColor.parse(palettes.first())
        assertTrue(surface.red < surface.green && surface.green < surface.blue)
    }

    @Test fun explicitTabColorWinsAndUnrelatedThemeColorAloneIsNotATabOverride() {
        val unrelated = mapOf("home_item_topico_bg" to "#FF99DAF0")
        converted(unrelated)
        val apps = ThemeJson.parseObject(Files.readAllBytes(temp.resolve("converted/theme.json")), "theme.json")
            .getValue("apps").jsonObject
        val wechat = apps.getValue("wechat").jsonObject
        assertNull(wechat["components"]?.jsonObject?.get("tabBar"))
        val dark = converted(unrelated + ("home_tab_bg" to "#FFAA4488"), tabArtwork = true, outputName = "explicit")
        val tab = dark.getValue("components").jsonObject.getValue("tabBar").jsonObject
        assertEquals("#FFAA4488", tab.getValue("labelColor").jsonObject.getValue("selected").jsonPrimitive.content)
    }

    private fun converted(
        settings: Map<String, String>, wallpaper: Int = 0x0000ff, tabArtwork: Boolean = false,
        outputName: String = "converted",
    ) = run {
        val image = BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 8) for (y in 0 until 8) image.setRGB(x, y, wallpaper)
        val output = ByteArrayOutputStream()
        assertTrue(ImageIO.write(image, "png", output))
        val asset = KmeerResource(mapOf(KmeerDensity.QHD to output.toByteArray()))
        val files = buildMap {
            put("home_main_bg_1", asset)
            put("home_search_bg_left", asset)
            if (tabArtwork) put("home_tab_ico_xx", asset)
        }
        val directory = temp.resolve(outputName)
        KmeerConverter().convert(KmeerTheme(4, KmeerThemeInfo("Hue"), files, settings), directory)
        val style = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
        assertNotNull(style.getValue("apps").jsonObject.getValue("qq").jsonObject["dark"]).jsonObject
    }
}
