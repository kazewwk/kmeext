package io.github.kazewwk.kmeext.adapter.wechat

import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.BlurMode
import io.github.kazewwk.kmeext.theme.model.SpecialBackground
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class WechatLabTest {
    @Test fun blurOverridesOnlyItsPageAndLeavesForegroundArtworkAlone() {
        val wallpaper = image("assets/wall.png")
        val foreground = image("assets/frame.png").copy(foreground = true)
        val surface = SurfaceStyle(background = Background.Layers(listOf(wallpaper, foreground)))
        val lab = KmeerLab(blur = KmeerLab.Blur(home = true, chat = false, other = true))
        val theme = theme("{}")
        for ((page, expected) in listOf("main" to BlurMode.KMEER, "chat" to BlurMode.DISPLAY, "profile" to BlurMode.KMEER)) {
            val layers = lab.applyWechatSurface(page, theme, surface).background as Background.Layers
            assertEquals(page, expected, (layers.layers[0] as Background.Image).blurMode)
            assertEquals(foreground, layers.layers[1])
        }
        assertEquals(surface.background, KmeerLab().applyWechatSurface("main", theme, surface).background)
    }

    @Test fun chatBackgroundOffOnAndInheritedFollowTheSameResolvedSurface() {
        val theme = theme("""{"surfaces":{"chat":{"backgroundVisible":false,
            "background":{"type":"image","src":"assets/chat.png"},"transparent":true}}}""")
        val style = theme.model.surface("chat")
        val off = KmeerLab(display = KmeerLab.Display(chatBackground = false)).applyWechatSurface("chat", theme, style)
        assertEquals(Background.None, off.background)
        assertFalse(off.specialEnabled)
        assertEquals(false, off.transparent)
        val on = KmeerLab(display = KmeerLab.Display(chatBackground = true)).applyWechatSurface("chat", theme, style)
        assertTrue(on.background is Background.Image)
        assertEquals(Background.None, KmeerLab().applyWechatSurface("chat", theme, style).background)
    }

    @Test fun reverseSwapsArtworkAndCustomWordsStillControlTheReturnToTheNormalImage() {
        val normal = image("assets/base.png")
        val alternate = image("assets/egg.png")
        val style = SurfaceStyle(background = normal, special = listOf(SpecialBackground(listOf("miku"), alternate)))
        val theme = theme("{}")
        val reversed = KmeerLab(egg = KmeerLab.Egg(reverse = true, keywords = listOf("星光")))
            .applyWechatSurface("chat", theme, style)
        assertEquals(alternate, reversed.background)
        assertEquals(normal, reversed.special.single().background)
        assertEquals(listOf("星光"), reversed.special.single().keywords)
        val disabled = KmeerLab(egg = KmeerLab.Egg(enabled = false, reverse = true))
            .applyWechatSurface("chat", theme, style)
        assertEquals(normal, disabled.background)
        assertTrue(disabled.special.isEmpty())
    }

    private fun image(path: String) = Background.Image(StateValue(AssetRef(qhd = path)))
    private fun theme(text: String): ThemeView {
        val json = Json.parseToJsonElement(text).jsonObject
        return ThemeView(HostTarget.WECHAT, false, json, ThemeModel.parse(json), emptyList(), emptyList())
    }
}
