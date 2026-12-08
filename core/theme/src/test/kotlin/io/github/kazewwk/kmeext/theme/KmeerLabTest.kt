package io.github.kazewwk.kmeext.theme

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class KmeerLabTest {
    @Test fun defaultsAndThemeFallbacksResolvePerField() {
        val empty = KmeerLab()
        assertNull(empty.fade)
        assertNull(empty.bubbleMargin)
        assertNull(empty.egg)

        val defaults = empty.withDefaults()
        assertEquals(KmeerLab.Blur(false, false, false, false), defaults.blur)
        assertEquals(KmeerLab.Fade(40, 120, 160, 120), defaults.fade)
        assertEquals(KmeerLab.BubbleMargin(3, 3, 3, 3), defaults.bubbleMargin)
        assertEquals(100, defaults.topScale)
        assertEquals(KmeerLab.Fold(5, true, true), defaults.fold)
        assertEquals(KmeerLab.Chat(false, false, true, null), defaults.chat)
        assertEquals(KmeerLab.Egg(true, false, KmeerLab.DEFAULT_EGG_KEYWORDS), defaults.egg)
        assertEquals(KmeerLab.Display(true, true, false), defaults.display)
        assertEquals(KmeerLab.Rotation(false, 0, KmeerLab.Rotation.Scope.ALL), defaults.rotation)
        assertEquals(KmeerLab.Experimental(false), defaults.experimental)

        val overrides = KmeerLab(fade = KmeerLab.Fade(homeTop = 0), egg = KmeerLab.Egg(enabled = false, keywords = emptyList()))
        val theme = KmeerLab(
            blur = KmeerLab.Blur(chat = true),
            fade = KmeerLab.Fade(homeTop = 66, homeBottom = 77),
            topScale = 50,
            chat = KmeerLab.Chat(inputHint = "Theme hint"),
            egg = KmeerLab.Egg(keywords = listOf("Theme keyword")),
        )
        val effective = overrides.withDefaults(theme)
        assertEquals(KmeerLab.Blur(false, true, false, false), effective.blur)
        assertEquals(KmeerLab.Fade(0, 77, 160, 120), effective.fade)
        assertEquals(100, effective.topScale)
        assertEquals(KmeerLab.Chat(false, false, true, "Theme hint"), effective.chat)
        assertEquals(KmeerLab.Egg(false, false, emptyList()), effective.egg)
    }

    @Test fun normalizesRangesAfterEditingOrReadingJson() {
        val invalid = KmeerLab(
            fade = KmeerLab.Fade(homeTop = -1, homeBottom = 400, chatBottom = 15),
            bubbleMargin = KmeerLab.BubbleMargin(top = -9, bottom = 9, left = -3, right = 0),
            topScale = Int.MAX_VALUE,
            fold = KmeerLab.Fold(cutSize = 9, secondaryFold = false),
            rotation = KmeerLab.Rotation(intervalHours = -7),
        )
        val bounded = invalid.copy(
            fade = KmeerLab.Fade(homeTop = 0, homeBottom = 300, chatBottom = 15),
            bubbleMargin = KmeerLab.BubbleMargin(-5, 5, -3, 0),
            topScale = 150,
            fold = KmeerLab.Fold(cutSize = 6, secondaryFold = false),
            rotation = KmeerLab.Rotation(intervalHours = 0),
        )
        assertEquals(bounded, invalid.normalized())
        assertEquals(bounded, KmeerLab.fromJson(Json.encodeToJsonElement(KmeerLab.serializer(), invalid)))
        assertEquals(50, KmeerLab(topScale = 37).normalized().topScale)
        assertEquals(0, KmeerLab(topScale = Int.MIN_VALUE).normalized().topScale)
        assertEquals(3, KmeerLab(fold = KmeerLab.Fold(cutSize = 0)).normalized().fold?.cutSize)
        assertEquals(100, KmeerLab(rotation = KmeerLab.Rotation(intervalHours = 101)).normalized().rotation?.intervalHours)
    }

    @Test fun jsonPreservesOverridesAndOmitsRotationFromHostProjection() {
        val settings = KmeerLab(
            blur = KmeerLab.Blur(home = false, other = true),
            fade = KmeerLab.Fade(homeTop = 60, chatBottom = 25),
            bubbleMargin = KmeerLab.BubbleMargin(top = -2, right = 5),
            topScale = 0,
            fold = KmeerLab.Fold(4, false, true),
            chat = KmeerLab.Chat(true, false, false, ""),
            egg = KmeerLab.Egg(true, true, listOf("assets/egg.png", "彩蛋")),
            display = KmeerLab.Display(false, true, pullDownMiniApps = true),
            rotation = KmeerLab.Rotation(true, 48, KmeerLab.Rotation.Scope.MODULE),
            experimental = KmeerLab.Experimental(true),
        )
        assertEquals(settings, KmeerLab.fromJson(Json.parseToJsonElement(settings.toJson().toString())))
        assertEquals(Json.parseToJsonElement("""{"enabled":true,"intervalHours":48,"scope":"module"}"""), settings.toJson()["rotation"])
        assertFalse("rotation" in settings.toHostJson())
        assertEquals(settings.copy(rotation = null), KmeerLab.fromHostJson(settings.toJson()))
        assertEquals(KmeerLab(), KmeerLab.fromJson(Json.parseToJsonElement("""{"blur":null,"fade":{"homeTop":null}}""")))
    }
}
