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

    private fun converted(settings: Map<String, String>, wallpaper: Int = 0x0000ff) = run {
        val image = BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 8) for (y in 0 until 8) image.setRGB(x, y, wallpaper)
        val output = ByteArrayOutputStream()
        assertTrue(ImageIO.write(image, "png", output))
        val asset = KmeerResource(mapOf(KmeerDensity.QHD to output.toByteArray()))
        val files = mapOf("home_main_bg_1" to asset, "home_search_bg_left" to asset)
        val directory = temp.resolve("converted")
        KmeerConverter().convert(KmeerTheme(4, KmeerThemeInfo("Hue"), files, settings), directory)
        val style = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
        assertNotNull(style.getValue("apps").jsonObject.getValue("qq").jsonObject["dark"]).jsonObject
    }
}
