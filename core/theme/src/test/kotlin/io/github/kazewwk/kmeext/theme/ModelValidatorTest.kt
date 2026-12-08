package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.params.provider.Arguments
import kotlin.test.*

class ModelValidatorTest {
    @ParameterizedTest
    @CsvSource(
        "#123, #FF112233",
        "#8123, #88112233",
        "#12AbCd, #FF12ABCD",
        "#55123456, #55123456",
        "'rgba(255,122,162,0.6)', #99FF7AA2",
        "'rgba(1, 2, 3, 0)', #00010203",
    )
    fun `all supported color formats parse as ARGB`(input: String, expected: String) {
        assertEquals(expected, ThemeColor.parse(input).toHex())
    }

    @ParameterizedTest
    @ValueSource(strings = ["red", "#12", "#12345", "#GGF", "#１２３", "rgba(256,0,0,1)", "rgba(0,0,0,1.01)", "rgba(0,0,0,-0.2)"])
    fun `invalid color values are rejected`(input: String) {
        assertNull(ThemeColor.parseOrNull(input))
    }

    @ParameterizedTest
    @CsvSource("0, hd","720, hd","721, fhd","1080, fhd","1081, qhd","2160, qhd")
    fun `asset resolution selection respects device boundaries`(px: Int, band: String) {
        assertEquals(band, AssetRef(hd = "hd", fhd = "fhd", qhd = "qhd").select(px))
        assertEquals("same", AssetRef("same").select(px))
    }

    @Test fun `asset fallback always prefers qhd then fhd then hd and does not invent a path`() {
        assertEquals("qhd", AssetRef(fhd = "fhd", qhd = "qhd").select(720))
        assertEquals("fhd", AssetRef(hd = "hd", fhd = "fhd").select(1440))
        assertEquals("hd", AssetRef(hd = "hd").select(1024))
        assertNull(AssetRef().select(720))
    }

    @Test fun `background shorthand handles color, media paths, tiers, and none`() {
        val model = model("""
            {"surfaces":{
              "global":{"background":"#123"},
              "main":{"background":"assets/pic.png"},
              "chat":{"background":"assets/loop.gif"},
              "splash":{"background":"assets/video.webm"},
              "profile":{"background":{"fhd":"assets/video.mp4","qhd":"assets/video.webm"}},
              "other":{"background":"none"},
              "contacts":{"background":123}
            }}
        """)
        assertIs<Background.Color>(model.global?.background)
        assertIs<Background.Image>(model.surface("main").background)
        assertIs<Background.Animated>(model.surface("chat").background)
        assertIs<Background.Video>(model.surface("splash").background)
        assertIs<Background.Video>(model.surface("profile").background)
        assertIs<Background.None>(model.surface("other").background)
        assertNull(model.surfaces.getValue("contacts").background)
        assertTrue(model.warnings.any { it.location == "theme.json:surfaces.contacts.background" })
    }

    @Test fun `animated gradient and animated image parse their options`() {
        val model = model("""
            {"surfaces":{"main":{"background":{
               "type":"gradient","kind":"radial","angle":145,"stops":[["#123",0],["#789",1]],
               "animate":{"mode":"breathe","period":5000}}},"chat":{"background":{"type":"animated",
                "src":{"hd":"assets/a.apng","qhd":"assets/b.webp"},"fps":25}}}}
        """)
        val gradient = assertIs<Background.Gradient>(model.surface("main").background)
        assertEquals(GradientKind.RADIAL, gradient.kind)
        assertEquals(145f, gradient.angle)
        assertEquals(2, gradient.stops.size)
        assertEquals(GradientAnimation(GradientAnimationMode.BREATHE, 5000), gradient.animate)
        val animated = assertIs<Background.Animated>(model.surface("chat").background)
        assertEquals(25, animated.fps)
        assertEquals("assets/b.webp", animated.src.normal?.select(900))
    }

    @Test fun `scroll, inside, video playback and motion fields are represented`() {
        val style = model("""
            {"surfaces":{
              "main":{"background":{"type":"image","src":"assets/img.png","scale":"scroll",
              "anchor":"bottom","follow":true,"parallax":0.15,"align":"left-top","blur":4,"dim":0.2}},
              "chat":{"background":{"type":"video","src":"assets/video.mp4","poster":{"hd":"assets/poster.png"},
               "scale":"inside","align":"bottom-right","speed":0.75,"volume":0.4,"loop":false,
               "enter":"rise","enterDuration":888,"visibility":{"show":950,"hide":250}}}
            }}
        """)
        val image = assertIs<Background.Image>(style.surface("main").background)
        assertEquals(ScaleMode.SCROLL, image.scale)
        assertEquals(ScrollAnchor.BOTTOM, image.anchor)
        assertTrue(image.follow)
        assertEquals(Alignment.TOP_LEFT, image.align)
        assertEquals(.15f, image.parallax)
        assertEquals(4f, image.blur)
        assertEquals(.2f, image.dim)
        val video = assertIs<Background.Video>(style.surface("chat").background)
        assertEquals(ScaleMode.INSIDE, video.scale)
        assertEquals(Alignment.BOTTOM_RIGHT, video.align)
        assertEquals(.4f, video.volume)
        assertEquals(.75f, video.speed)
        assertFalse(video.loop)
        assertEquals("assets/poster.png", video.poster?.normal?.select(960))
        assertEquals(LayerMotion(LayerEnter.RISE, 888, LayerVisibility(950, 250)), video.motion)
    }

    @Test fun `invalid background subfields keep unrelated valid data and defaulted values`() {
        val style = model("""
            {"surfaces":{"main":{"background":{"type":"video","src":"assets/video.mp4","scale":"small",
              "volume":2,"enter":"bounce","visibility":{"show":-1,"hide":500}}},
              "chat":{"background":{"type":"image","src":"assets/photo.png","scale":"scroll","anchor":"side","follow":"yes"}},
              "profile":{"background":{"type":"gradient","stops":[["#BAD",1]]}}}}
        """)
        val video = assertIs<Background.Video>(style.surface("main").background)
        assertEquals(0f, video.volume)
        assertEquals(LayerEnter.NONE, video.motion.enter)
        assertEquals(LayerVisibility(800, 500), video.motion.visibility)
        assertEquals(ScaleMode.CROP, video.scale)
        val image = assertIs<Background.Image>(style.surface("chat").background)
        assertEquals(ScrollAnchor.TOP, image.anchor)
        assertFalse(image.follow)
        assertNull(style.surface("profile").background)
        assertEquals(setOf("scale", "volume", "enter", "show", "anchor", "follow", "stops"),
            style.warnings.map { it.location.substringAfterLast('.') }.toSet())
    }

    @Test fun `slideshow, layers, and page material fallback are typed`() {
        val style = model("""
            {"components":{"card":{"background":{"type":"material","ref":{"type":"liquid","tint":"#456","refraction":0.6}}}},
             "surfaces":{"main":{"background":{"type":"layers","layers":[{"type":"material","ref":{"type":"frosted","tint":"#123"}},
               {"type":"slideshow","advance":"swipe","interval":1000,"transition":"crossfade","order":"random",
                "items":["assets/a.png",{"hd":"assets/b.png","qhd":"assets/c.png"}]}]}}}}
        """)
        val layers = assertIs<Background.Layers>(style.surface("main").background)
        assertEquals(ThemeColor.parse("#123"), assertIs<Background.Color>(layers.layers[0]).color)
        val slide = assertIs<Background.Slideshow>(layers.layers[1])
        assertEquals(SlideshowAdvance.SWIPE, slide.advance)
        assertEquals(SlideshowOrder.RANDOM, slide.order)
        assertEquals(1000L, slide.interval)
        assertEquals("assets/c.png", slide.items[1].normal?.select(1080))
        assertEquals(.6f, assertIs<Background.MaterialFill>(style.components.card?.background).material.refraction)
    }

    @Test fun `surfaces combine global fields and handle splash, special, status bar, and other`() {
        val style = model("""
            {"surfaces":{"global":{"transparent":true,"dim":0.15,"background":"#987","statusBar":{"icons":"auto","color":"#555"}},
              "splash":{"logo":{"qhd":"assets/logo.png"},"loginButton":"assets/login.png"},
              "chat":{"perConversation":true,"statusBar":{"icons":"light"},"special":[{"keywords":["祝福","HAPPY"],
               "background":"#F81","duration":5,"scope":"received"}]},
              "secondary":{"statusBar":{"icons":"dark"}},"other":{"dim":0.9}}}
        """)
        assertTrue(style.surface("splash").transparent == true)
        assertEquals("assets/logo.png", style.surface("splash").logo?.normal?.select(720))
        assertEquals("assets/login.png", style.surface("splash").loginButton?.normal?.select(1200))
        val special = style.surface("chat").special.single()
        assertTrue(special.matches("happy birthday", received = true))
        assertFalse(special.matches("happy birthday", received = false))
        assertFalse(special.matches("miss", received = true))
        assertEquals(5L, special.duration)
        assertEquals(BarStyle.LIGHT, style.surface("chat").statusBar?.icons)
        assertEquals(ThemeColor.parse("#555"), style.surface("chat").statusBar?.color?.normal)
        assertEquals(BarStyle.DARK, style.surface("secondary").statusBar?.icons)
        assertEquals(.9f, style.surface("other").dim)
        assertEquals(.15f, style.surface("unrecognized").dim)
    }

    @ParameterizedTest
    @CsvSource("input, INPUT", "received, RECEIVED", "sent, SENT", "any, ANY")
    fun `special scopes and case sensitivity validate and match`(scope: String, expected: MessageScope) {
        val json = """{"surfaces":{"chat":{"special":[{"keywords":["Pika"],"background":"#fff",
            "scope":"$scope","caseSensitive":true}]}}}"""
        assertTrue(ThemeValidator().validate(source(theme = json)).issues.isEmpty())
        val rule = model(json).surface("chat").special.single()
        assertEquals(expected, rule.scope)
        assertTrue(rule.caseSensitive)
        for (source in listOf(MessageScope.INPUT, MessageScope.RECEIVED, MessageScope.SENT)) {
            assertEquals(expected == MessageScope.ANY || expected == source, rule.matches("Pika!", source))
            assertFalse(rule.matches("pika!", source))
        }
    }

    @Test fun `special defaults apply and invalid field values report their paths`() {
        val valid = """{"surfaces":{"chat":{"special":[{"keywords":["Pika"],"background":"#fff"}]}}}"""
        val malformed = valid.replace("\"#fff\"", """"#fff","scope":"INPUT","caseSensitive":"true"""")
        val result = ThemeValidator().validate(source(theme = malformed))
        assertEquals(setOf("theme.json:surfaces.chat.special[0].scope", "theme.json:surfaces.chat.special[0].caseSensitive"),
            result.warnings.map { it.location }.toSet())
        val defaults = model(valid).surface("chat").special.single()
        assertEquals(MessageScope.ANY, defaults.scope)
        assertFalse(defaults.caseSensitive)
        assertTrue(defaults.matches("pika!", MessageScope.INPUT))
        assertEquals(defaults, model(malformed).surface("chat").special.single())
    }

    @Test fun `stateful colors and icon forms use normal fallback and support disabled`() {
        val style = model("""
            {"components":{"tabBar":{"labelColor":{"normal":"#123","selected":"#FFF"},"icons":{
             "message":{"normal":"assets/a.png","pressed":{"fhd":"assets/b.png"}},"bogus":"assets/a.png"}}},
             "icons":{"input.send":{"normal":"assets/a.png","disabled":"none","pressed":{"tint":"#F12"}},
             "settings.item.foo":{"tint":"#456"},"panel.file":"none","strange.key":"assets/a.png"}}
        """)
        val send = assertIs<IconSpec.States>(style.icons["input.send"])
        assertEquals(IconSpec.None, send.forState(VisualState.DISABLED))
        assertIs<IconSpec.Image>(send.forState(VisualState.SELECTED))
        assertEquals(ThemeColor.parse("#F12"), assertIs<IconSpec.Tint>(send.forState(VisualState.PRESSED)).color.normal)
        assertEquals(ThemeColor.parse("#456"), assertIs<IconSpec.Tint>(style.icons["settings.item.foo"]).color.normal)
        assertEquals(IconSpec.None, style.icons["panel.file"])
        assertNull(style.icons["strange.key"])
        assertEquals(
            ThemeColor.parse("#123"),
            style.components.tabBar?.labelColor?.get(VisualState.DISABLED),
        )
        assertEquals("assets/b.png", style.components.tabBar?.icons?.get(TabIcon.MESSAGE)?.get(VisualState.PRESSED)?.select(720))
        assertTrue(style.warnings.any { it.location.endsWith("icons.strange.key") })
        assertTrue(style.warnings.any { it.location.endsWith("tabBar.icons.bogus") })
    }

    @Test fun `image tinting requires an explicit declaration`() {
        val icons = model("""
            {"icons":{"input.voice":{"qhd":"assets/voice.png","tintable":true},
                      "input.album":{"qhd":"assets/album.png"}}}
        """).icons
        assertTrue(assertIs<IconSpec.Image>(icons["input.voice"]).tintable)
        assertFalse(assertIs<IconSpec.Image>(icons["input.album"]).tintable)
    }

    @Test fun `bubble patch state and ordinary-image inset requirements preserve fallbacks`() {
        val style = model("""
            {"components":{"bubble":{
              "self":{"image":{"normal":"assets/self.9.png","pressed":"assets/old.9.png"},
                 "pressedImage":"assets/new.9.png","textColor":{"normal":"#456","pressed":"#123"}},
              "peer":{"image":"assets/ordinary.png","background":"#321"}}}}
        """)
        val self = style.components.bubble?.self
        assertEquals("assets/new.9.png", self?.imageFor(VisualState.PRESSED)?.select(900))
        assertEquals("assets/self.9.png", self?.imageFor(VisualState.DISABLED)?.select(900))
        assertEquals(ThemeColor.parse("#123"), self?.textColor?.get(VisualState.PRESSED))
        assertNull(style.components.bubble?.peer?.image)
        assertIs<Background.Color>(style.components.bubble?.peer?.background)
        assertTrue(style.warnings.any { it.location.endsWith("peer.image") })
        val withInsets = model("""{"components":{"bubble":{"peer":{"image":"assets/ordinary.png","insets":[1,2,3,4]}}}}""")
        assertNotNull(withInsets.components.bubble?.peer?.image)
        assertTrue(withInsets.warnings.isEmpty())
    }

    @Test fun `layout clamps values and validates type while decorations keep typed options`() {
        val style = model("""
            {"layout":{"main":{"headerHeight":321,"listInset":-3,"listOffset":-49},
                       "chat":{"listInset":"bad","listOffset":48}},
             "decorations":{"drawer":[{"src":"assets/deco.png","anchor":"bottom-right","width":120,"height":50,
               "inset":[1,2,3,4],"scale":"inside","layer":"front","fadeOnScroll":true,"enter":"fade"}]}}
        """)
        assertEquals(LayoutSpec(320f, 0f, -48f), style.layout["main"])
        assertEquals(LayoutSpec(listOffset = 48f), style.layout["chat"])
        assertEquals(4, style.warnings.size)
        val deco = style.decorations.getValue("drawer").single()
        assertEquals(Alignment.BOTTOM_RIGHT, deco.anchor)
        assertEquals(120f, deco.width)
        assertEquals(50f, deco.height)
        assertEquals(Insets(1f, 2f, 3f, 4f), deco.inset)
        assertEquals(ScaleMode.INSIDE, deco.scale)
        assertEquals(ParticleLayer.FRONT, deco.layer)
        assertEquals(LayerEnter.FADE, deco.enter)
        assertTrue(deco.fadeOnScroll)
    }

    @Test fun `particles support float defaults, gyro, and other typed effects`() {
        val style = model("""
            {"effects":{"particles":[{"preset":"float","sensor":"gyro","surfaces":["main"]},
                {"preset":"snow","sensor":"scroll","fps":0,"count":201}],
              "touch":{"ripple":"#123","press":{"scale":0.8,"duration":90},
                "burst":{"count":8,"trigger":"send","sprites":[{"qhd":"assets/f.png"}],"surfaces":["chat"]}},
              "transition":{"enter":"blurReveal","duration":300,"interpolator":"emphasized"},
              "listAnimation":{"type":"scale","duration":200,"stagger":10},
              "liveWallpaper":{"sensor":"scroll","layers":[{"src":"assets/lw.png","depth":0.8}]}}}
        """)
        val (floating, snow) = style.effects.particles
        assertEquals(ParticlePreset.FLOAT, floating.preset)
        assertEquals(ParticleSensor.GYRO, floating.sensor)
        assertEquals(FloatRange(.2f, 1f), floating.relativeScale)
        assertEquals(16, floating.count)
        assertEquals(ParticleSensor.NONE, snow.sensor)
        assertEquals(30, snow.fps)
        assertEquals(24, snow.count)
        assertEquals(PressEffect(.8f, 90), style.effects.touch?.press)
        assertEquals(BurstTrigger.SEND, style.effects.touch?.burst?.trigger)
        assertEquals(TransitionEnter.BLUR_REVEAL, style.effects.transition?.enter)
        assertEquals(ListAnimationType.SCALE, style.effects.listAnimation?.type)
        assertEquals(WallpaperSensor.SCROLL, style.effects.liveWallpaper?.sensor)
        assertEquals(.8f, style.effects.liveWallpaper?.layers?.single()?.depth)
        assertEquals(3, style.warnings.size)
    }

    @Test fun `validator reports unknown keys and missing assets and cover independently`() {
        val meta = manifest().trimEnd().dropLast(1) + ""","cover":"preview/cover.webp"}"""
        val style = """{"extras":{},"apps":{"unknown":{},"qq":{"bad":{}}},"icons":{"oops":"none"},
             "surfaces":{"chat":{"background":"assets/missing.png"}}}"""
        val invalid = ThemeValidator().validate(source(meta, style))
        assertTrue(invalid.errors.any { it.location == "manifest.json:cover" })
        assertTrue(invalid.errors.any { it.location.endsWith("chat.background") })
        assertEquals(setOf("extras", "apps.unknown", "apps.qq.bad", "icons.oops"), invalid.warnings.map {
            it.location.substringAfter(':')
        }.toSet())
        val good = ThemeValidator().validate(source(meta, style, assets = mapOf(
            "preview/cover.webp" to byteArrayOf(1), "assets/missing.png" to byteArrayOf(2))))
        assertTrue(good.isValid, good.issues.toString())
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("strictLimits")
    fun `validator distinguishes accepted and rejected limits`(field: String, accepted: String, rejected: String) {
        val validator = ThemeValidator()
        assertTrue(validator.validate(source(theme = accepted, assets = fixtureAssets)).isValid)
        val invalid = validator.validate(source(theme = rejected, assets = fixtureAssets))
        assertTrue(invalid.errors.any { it.location.contains(field) }, invalid.issues.toString())
    }

    @ParameterizedTest
    @CsvSource("0.2, 0.19","1, 1.01")
    fun `rules alpha bounds are strict`(accepted: String, rejected: String) {
        val yes = ThemeValidator().validate(source(rules = """{"rules":[${rule(accepted)}]}"""))
        assertTrue(yes.isValid, yes.issues.toString())
        assertTrue(ThemeValidator().validate(source(rules = """{"rules":[${rule(rejected)}]}""")).errors.any {
            it.location.endsWith("apply.alpha")
        })
    }

    @ParameterizedTest
    @ValueSource(strings = ["visibility","height","width","onClick","clickable","padding"])
    fun `rules reject nonvisual apply keys even in dark branches`(key: String) {
        val rules = """{"rules":[{"app":"qq","surface":"main","match":{"class":"*","id":"id"},
            "apply":{"alpha":1,"dark":{"$key":true}}}]}"""
        val issues = ThemeValidator().validate(source(rules = rules))
        assertTrue(issues.errors.any { it.location.endsWith("apply.dark.$key") })
    }

    @Test fun `rules cap each app and page while allowing additional independent pages`() {
        fun rules(count: Int) = """{"rules":[${List(count) { rule("1") }.joinToString(",")},
            ${rule("1", page = "chat")},${rule("1", target = "wechat") }]}"""
        val validator = ThemeValidator()
        assertTrue(validator.validate(source(rules = rules(128))).isValid)
        val invalid = validator.validate(source(rules = rules(129)))
        assertTrue(invalid.errors.any { "128" in it.message })
    }

    @Test fun `rules validate object shape, matches, and apply type`() {
        val malformed = """{"rules":[9,{"app":"other","surface":"","match":{"new":"foo","depth":[6,3]},"apply":false}]}"""
        val result = ThemeValidator().validate(source(rules = malformed))
        for (key in listOf("rules[0]", ".app", ".surface", ".match.new", ".match.depth", ".apply")) {
            assertTrue(result.errors.any { it.location.endsWith(key) }, result.issues.toString())
        }
    }

    @Test fun `explicit background layers take precedence over inherited density shorthand`() {
        val base = json("""{"components":{"titleBar":{"background":{"qhd":"assets/base.png"}}}}""")
        val patch = json("""{"components":{"titleBar":{"background":{"type":"layers","layers":["#000",{"qhd":"assets/override.png"}]}}}}""")
        val theme = ThemeModel.parse(JsonMerge.merge(base, patch))
        val layers = assertIs<Background.Layers>(theme.components.titleBar?.background)
        assertEquals(ThemeColor.BLACK, assertIs<Background.Color>(layers.layers.first()).color)
        assertEquals("assets/override.png", assertIs<Background.Image>(layers.layers.last()).src.normal?.qhd)
    }

    private fun model(input: String) = ThemeModel.parse(json(input))

    companion object {
        private val fixtureAssets = mapOf("assets/valid.png" to byteArrayOf(7))

        private fun rule(alpha: String, page: String = "main", target: String = "qq"): String =
            """{"app":"$target","surface":"$page","match":{"tag":"t"},"apply":{"alpha":$alpha}}"""

        private fun limits(field: String, style: (Int) -> String, bound: Int, invalid: Int) =
            Arguments.of(field, style(bound), style(invalid))

        @JvmStatic fun strictLimits(): List<Arguments> {
            fun items(n: Int, item: String) = List(n) { item }.joinToString(",")
            fun layers(n: Int) = """{"surfaces":{"main":{"background":{"type":"layers","layers":[${items(n, "\"#000\"")}]}}}}"""
            fun decorations(n: Int) = """{"decorations":{"main":[${items(n, """{"src":"assets/valid.png"}""")}]}}"""
            fun groups(n: Int) = """{"surfaces":{"chat":{"special":[${items(n, """{"keywords":["x"],"background":"#000"}""")}]}}}"""
            fun words(n: Int) = """{"surfaces":{"chat":{"special":[{"keywords":[${items(n, "\"x\"")}],"background":"#000"}]}}}"""
            fun buttons(n: Int) = """{"components":{"dialog":{"buttons":[${items(n, "\"#000\"")}]}}}"""
            fun particles(key: String, n: Int) = """{"effects":{"particles":[{"$key":$n}]}}"""
            fun image(key: String, n: Double) = """{"surfaces":{"main":{"background":{"type":"image","src":"assets/valid.png","$key":$n}}}}"""
            fun video(n: Double) = """{"surfaces":{"main":{"background":{"type":"video","src":"assets/valid.png","volume":$n}}}}"""
            return listOf(
                Arguments.of("parallax", image("parallax", 0.0), image("parallax", -.01)),
                Arguments.of("parallax", image("parallax", .15), image("parallax", .151)),
                Arguments.of("volume", video(1.0), video(1.01)),
                limits("background.layers", ::layers, 6, 7),
                limits("decorations.main", ::decorations, 8, 9),
                limits("chat.special", ::groups, 16, 17),
                limits("special[0].keywords", ::words, 8, 9),
                limits("dialog.buttons", ::buttons, 4, 5),
                limits("particles[0].fps", { particles("fps", it) }, 1, 0),
                limits("particles[0].fps", { particles("fps", it) }, 60, 61),
                limits("particles[0].count", { particles("count", it) }, 1, 0),
                limits("particles[0].count", { particles("count", it) }, 200, 201),
            )
        }
    }
}
