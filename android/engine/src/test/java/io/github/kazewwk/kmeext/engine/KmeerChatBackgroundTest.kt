package io.github.kazewwk.kmeext.engine

import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.model.Background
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
