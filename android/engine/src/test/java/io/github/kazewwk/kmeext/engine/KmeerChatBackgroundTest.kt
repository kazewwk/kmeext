package io.github.kazewwk.kmeext.engine

import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.model.AssetRef
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.BlurMode
import io.github.kazewwk.kmeext.theme.model.SpriteParticles
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.MessageScope
import io.github.kazewwk.kmeext.theme.model.SpecialBackground
import io.github.kazewwk.kmeext.theme.model.SurfaceStyle
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KmeerChatBackgroundTest {
    private val normal = Background.Color(ThemeColor(0xff112233.toInt()))
    private val special = Background.Color(ThemeColor(0xffaa9988.toInt()))
    private val original = SurfaceStyle(background = normal, dim = 0.1f,
        special = listOf(SpecialBackground(listOf("主题词"), special, scope = MessageScope.INPUT, dim = 0.3f)))

    @Test fun swapsBothBackgroundsAndRespectsDisplayAndEggSwitches() {
        val reversed = original.withKmeerChatBackground(KmeerLab(egg = KmeerLab.Egg(reverse = true)))
        assertEquals(special, reversed.background)
        assertEquals(0.3f, reversed.dim)
        assertEquals(normal, reversed.special.single().background)
        assertEquals(0.1f, reversed.special.single().dim)

        val disabled = original.withKmeerChatBackground(KmeerLab(egg = KmeerLab.Egg(enabled = false)))
        assertFalse(disabled.specialEnabled)
        assertEquals(normal, disabled.background)

        val hidden = original.withKmeerChatBackground(KmeerLab(display = KmeerLab.Display(chatBackground = false)))
        assertFalse(hidden.specialEnabled)
        assertEquals(false, hidden.transparent)
        assertEquals(false, hidden.liveWallpaper)
        assertEquals(Background.None, hidden.background)
    }

    @Test fun kmeerChatLabCanReplaceAndReleaseWallpaperSettings() {
        val image = Background.Image(StateValue(AssetRef(qhd = "wall.png")), follow = true)
        val floating = image.copy(src = StateValue(AssetRef(qhd = "pet.png")), particles = SpriteParticles())
        val source = original.copy(background = Background.Layers(listOf(image, floating)),
            special = original.special.map { it.copy(background = image) })

        val first = source.withKmeerChatBackground(KmeerLab(blur = KmeerLab.Blur(chat = true),
            egg = KmeerLab.Egg(enabled = true, keywords = listOf("颜色/彩蛋"))), kmeer = true)
        assertEquals(BlurMode.KMEER, (first.background as Background.Image).blurMode)
        assertFalse((first.background as Background.Image).follow)
        assertEquals(BlurMode.KMEER, (first.special.single().background as Background.Image).blurMode)
        assertEquals("pet.png", (first.persistentBackground as Background.Image).src.normal?.qhd)

        val changed = source.withKmeerChatBackground(KmeerLab(blur = KmeerLab.Blur(chat = false),
            display = KmeerLab.Display(chatBackground = false), egg = KmeerLab.Egg(enabled = false)), kmeer = true)
        assertEquals(Background.Color(ThemeColor.WHITE), changed.background)
        assertFalse(changed.specialEnabled)
        assertTrue(changed.persistentBackground == first.persistentBackground)

        val restored = source.withKmeerChatBackground(KmeerLab(), kmeer = true)
        assertEquals(BlurMode.DISPLAY, (restored.background as Background.Image).blurMode)
        assertEquals(listOf("主题词"), restored.special.single().keywords)
        assertTrue(restored.specialEnabled)
    }

    @Test fun matchesSlashSeparatedLiteralKeywordsAndFallsBackToThemeThenDefaults() {
        fun matches(surface: SurfaceStyle, text: String) = surface.special.any { it.matches(text, MessageScope.INPUT) }

        val custom = original.withKmeerChatBackground(KmeerLab(egg = KmeerLab.Egg(keywords = listOf("Up/下//"))))
        assertTrue(matches(custom, "test Up test"))
        assertTrue(matches(custom, "天下"))
        assertFalse(matches(custom, "up"))
        assertFalse(matches(custom, "主题词"))
        assertFalse(custom.special.any { it.matches("Up", MessageScope.RECEIVED) })

        val empty = KmeerLab(egg = KmeerLab.Egg(keywords = emptyList()))
        assertTrue(matches(original.withKmeerChatBackground(empty), "主题词"))
        val default = original.copy(special = original.special.map { it.copy(keywords = emptyList()) })
            .withKmeerChatBackground(empty)
        for (keyword in KmeerLab.DEFAULT_EGG_KEYWORDS) assertTrue(matches(default, keyword))
        assertFalse(matches(default, "gHs"))
    }
}
