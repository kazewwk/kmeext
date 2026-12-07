package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.*
import org.junit.jupiter.api.Test
import kotlin.test.*

class KmeerEffectsModelTest {
    private fun parse(json: String) = ThemeModel.parse(ThemeJson.parseObject(json.toByteArray(), "theme.json"))

    @Test fun `page layers preserve static art under their video and skip hidden foreground`() {
        val model = parse("""
            {"surfaces":{"main":{"background":{"type":"layers","layers":[
                {"type":"video","src":"assets/home.mp4","z":4},
                {"type":"image","src":"assets/home.png","z":1},
                {"type":"image","src":"assets/front.png","z":5,"visible":false}
            ]}},"chat":{"background":"assets/chat.png"},"drawer":{"background":"assets/drawer.png"}}}
        """)
        val home = assertIs<Background.Layers>(model.surface("main").background)
        assertEquals(2, home.layers.size)
        assertIs<Background.Image>(home.layers[0])
        assertIs<Background.Video>(home.layers[1])
        assertEquals("assets/chat.png", assertIs<Background.Image>(model.surface("chat").background).src.normal?.hd)
        assertEquals("assets/drawer.png", assertIs<Background.Image>(model.surface("drawer").background).src.normal?.hd)
    }

    @Test fun `imported audio switch mutes other numbers and keeps explicit native volume`() {
        val model = parse("""
            {"surfaces":{
                "main":{"background":{"type":"video","src":"assets/one.mp4","volumeSwitch":1}},
                "chat":{"background":{"type":"video","src":"assets/two.mp4","volumeSwitch":12}},
                "drawer":{"background":{"type":"video","src":"assets/three.mp4","volume":0.4,"volumeSwitch":1}}
            }}
        """)
        fun volume(page: String) = assertIs<Background.Video>(model.surface(page).background).volume
        assertEquals(1f, volume("main"))
        assertEquals(0f, volume("chat"))
        assertEquals(.4f, volume("drawer"))
    }

    @Test fun `auto patch accepts PNG tiers and voice with no synthetic insets`() {
        val model = parse("""
            {"components":{"bubble":{"applyTo":["voice","text"],"self":{"autoNinePatch":true,
                "image":{"hd":"assets/a.png","qhd":"assets/b.png"},
                "pressedImage":"assets/pressed.png"}}}}
        """)
        assertEquals(listOf("voice", "text"), model.components.bubble?.applyTo)
        val bubble = assertNotNull(model.components.bubble?.self)
        assertEquals("assets/b.png", bubble.imageFor(VisualState.NORMAL)?.select(720))
        assertEquals("assets/pressed.png", bubble.pressedImage?.qhd)
        assertNull(bubble.insets)
    }

    @Test fun `image compatibility options and video geometry survive model mapping`() {
        val model = parse("""
            {"surfaces":{"chat":{"background":{"type":"layers","layers":[
                {"type":"image","src":"assets/base.png","scale":"scroll","anchor":"bottom","follow":true,
                 "shortImageAnchor":"top","blur":{"mode":"kmeer"}},
                {"type":"video","src":"assets/video.mp4","geometry":"kmeer","scale":"inside","enter":"rise"},
                {"type":"image","src":"assets/petal.png","particles":{"mode":"kmeer","spriteScale":1.25}}
            ]}}}}
        """)
        val layers = assertIs<Background.Layers>(model.surface("chat").background).layers
        val image = assertIs<Background.Image>(layers[0])
        assertEquals(ScrollAnchor.BOTTOM, image.anchor)
        assertEquals(ScrollAnchor.TOP, image.shortImageAnchor)
        assertTrue(image.follow)
        assertEquals(BlurMode.KMEER, image.blurMode)
        val video = assertIs<Background.Video>(layers[1])
        assertEquals(VideoGeometry.KMEER, video.geometry)
        assertEquals(LayerEnter.RISE, video.motion.enter)
        assertEquals(SpriteParticles(1.25f), assertIs<Background.Image>(layers[2]).particles)
        assertTrue(model.warnings.isEmpty(), model.warnings.toString())
    }

    @Test fun `invalid component text colors inherit through package and app overrides`() {
        val base = theme(style = """
            {"components":{"chatTitle":{"nickname":{"normal":"#123","focused":"#234"},
                                        "nicknameExtra":"#abc","textColor":"#567"}}}
        """)
        val child = theme("test.child", parent = base.manifest.id, style = """
            {"components":{"chatTitle":{"nickname":{"normal":"#","focused":"invalid","enabledFocused":"#eee",
                                                     "windowFocused":"#789"},
                                        "nicknameExtra":"#","linkColor":{"pressed":"#456"}}},
             "apps":{"wechat":{"components":{"chatTitle":{"textColor":"#"}}}}}
        """)
        val resolved = ThemeResolver(InMemoryThemeRepository(listOf(base, child))).resolve(child)
        for (host in listOf(HostTarget.QQ, HostTarget.WECHAT)) {
            val title = assertNotNull(resolved.view(host).model.components.chatTitle)
            val nickname = assertNotNull(title.nickname)
            assertEquals(ThemeColor.parse("#123"), nickname.normal)
            assertEquals(ThemeColor.parse("#234"), nickname[VisualState.FOCUSED])
            assertEquals(ThemeColor.parse("#eee"), nickname[VisualState.ENABLED_FOCUSED])
            assertEquals(ThemeColor.parse("#789"), nickname[VisualState.WINDOW_FOCUSED])
            assertEquals(ThemeColor.parse("#abc"), title.nicknameExtra?.normal)
            assertEquals(ThemeColor.parse("#567"), title.textColor?.normal)
            assertEquals(ThemeColor.parse("#456"), title.linkColor?.pressed)
        }
    }

    @Test fun `page layout and experiment audio parse and validate`() {
        val style = """
            {"layout":{"drawer":{"preset":2,"listTopFade":40,"headerClipTop":20,"avatarVisible":false}},
             "effects":{"audio":{"ring.1":{"hd":"assets/a.ogg","qhd":"assets/b.wav","preferred":"hd"},
                                "ring.10000":"assets/ring.png","ring.10001":"assets/c.m4a","unknown":"assets/c.m4a"}}}
        """
        val model = parse(style)
        val drawer = model.layout.getValue("drawer")
        assertEquals(2, drawer.preset)
        assertEquals(40f, drawer.listTopFade)
        assertEquals(20f, drawer.headerClipTop)
        assertEquals(false, drawer.avatarVisible)
        assertEquals("assets/a.ogg", model.effects.audio[AudioEvent.RING_1]?.select(1440))
        assertEquals("assets/c.m4a", model.effects.audio[AudioEvent.RING_10001]?.hd)
        assertEquals(setOf("ring.10000", "unknown"), model.warnings.map { it.location.substringAfter("audio.") }.toSet())
        val packageTheme = theme(style = style, assets =
            listOf("a.ogg", "b.wav", "ring.png", "c.m4a").associate { "assets/$it" to it.toByteArray() })
        val preview = BundleWriter.preview(ThemeResolver(InMemoryThemeRepository()).resolve(packageTheme), HostTarget.WECHAT, false)
        val audio = assertNotNull(ThemeModel.parse(preview.theme).effects.audio[AudioEvent.RING_1])
        assertTrue(audio.paths.all { it in preview.assets })
    }

    @Test fun `QQ folded panel and module positions validate lengths and retain anchors`() {
        val model = parse("""
            {"layout":{"main":{"collapsedListHeight":445,"foldControlHeight":40,"foldedByDefault":false,
                      "floatingTabButton":{"size":76,"bottom":40,"end":25},
                      "floatingTabBar":{"height":82,"side":25,"bottom":25,"width":180}},
                       "contacts":{"contactRowHeight":80,"contactCardInset":15,"contactGroupInset":20}}}
        """)
        val home = model.layout.getValue("main")
        assertEquals(445f, home.collapsedListHeight)
        assertEquals(40f, home.foldControlHeight)
        assertEquals(false, home.foldedByDefault)
        assertEquals(FloatingTabButtonSpec(76f, 40f, 25f), home.floatingTabButton)
        assertEquals(FloatingTabBarSpec(82f, 25f, 25f, 180f), home.floatingTabBar)
        assertEquals(80f, model.layout.getValue("contacts").contactRowHeight)
        assertEquals(15f, model.layout.getValue("contacts").contactCardInset)
        assertEquals(20f, model.layout.getValue("contacts").contactGroupInset)
        assertTrue(model.warnings.isEmpty())
    }

    @Test fun `default and user keywords support append override scope and page opt-out`() {
        val surface = parse("""
            {"surfaces":{"chat":{"special":[{"keywords":["one","two","three","four","five","six","seven","EIGHT"],
                "scope":"input","caseSensitive":true,"background":"#fff","display":"swap"}]},
                "drawer":{"specialEnabled":false}}}
        """).surface("chat")
        val events = mutableListOf<SpecialBackground?>()
        val trigger = SpecialBackgroundTrigger({ _, _ -> error("Zero duration must not schedule") }, events::add)
        trigger.enter("chat", surface, mapOf(0 to SpecialKeywordEdit(listOf("custom", "two"))))
        assertTrue(trigger.input("two is part of this sentence"))
        assertTrue(trigger.input("custom"))
        assertEquals(SpecialDisplay.SWAP, events.single()?.display)
        assertFalse(trigger.message("custom", received = true))
        assertFalse(trigger.input("CUSTOM"))
        assertNull(events.last())
        trigger.enter("chat", surface, mapOf(0 to SpecialKeywordEdit(listOf("user"), KeywordEditMode.OVERRIDE)))
        assertFalse(trigger.input("two"))
        assertTrue(trigger.input("user"))
        trigger.enter("chat", surface.copy(specialEnabled = false))
        assertNull(events.last())
        assertFalse(trigger.input("two"))
        trigger.enter("chat", surface, mapOf(0 to SpecialKeywordEdit(emptyList(), KeywordEditMode.OVERRIDE)))
        assertFalse(trigger.input("two"))
    }

    @Test fun `old timer cannot clear a newer overlay and switching conversation restores the base`() {
        val deadlines = mutableListOf<() -> Unit>()
        val events = mutableListOf<SpecialBackground?>()
        var cancellations = 0
        val trigger = SpecialBackgroundTrigger({ delay, expired ->
            assertEquals(2000L, delay)
            deadlines += expired
            AutoCloseable { cancellations++ }
        }, events::add)
        val rule = SpecialBackground(listOf("word"), Background.Color(ThemeColor.BLACK),
            duration = 2, scope = MessageScope.RECEIVED, display = SpecialDisplay.OVERLAY)
        val surface = SurfaceStyle(special = listOf(rule))
        trigger.enter("first", surface)
        assertFalse(trigger.message("word", received = false))
        assertTrue(trigger.message("word", received = true))
        assertTrue(trigger.message("word", received = true))
        assertEquals(1, cancellations)
        deadlines[0]()
        assertEquals(listOf<SpecialBackground?>(rule), events)
        deadlines[1]()
        assertEquals(listOf(rule, null), events)
        assertTrue(trigger.message("word", received = true))
        trigger.enter("second", surface)
        assertNull(events.last())
    }
}
