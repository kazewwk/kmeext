package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import io.github.kazewwk.kmeext.theme.model.AvatarShape
import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.*

class ResolverMixTest {
    @Test fun `repository returns highest matching version and replacing an exact version is observable`() {
        val old = theme(version = "1.0.0")
        val high = theme(version = "2.0.0")
        val prerelease = theme(version = "2.1.0-beta")
        val repo = InMemoryThemeRepository(listOf(old, high, prerelease))
        assertSame(high, repo.find("test.base", VersionRange.parse("=2.0.0")))
        assertSame(prerelease, repo.find("test.base"))
        assertSame(old, repo.find(old.ref))
        assertEquals(listOf(prerelease, high, old), repo.versions("test.base"))
        val replacement = theme(style = """{"layout":{"main":{"headerHeight":12}}}""")
        assertSame(replacement, repo.add(replacement).find(old.ref))
        assertSame(replacement, repo.remove(old.id, old.version))
        assertNull(repo.find(old.ref))
    }

    @Test fun `eight ancestors including the leaf are accepted and a ninth fails`() {
        val list = (0..8).map { i -> theme("test.t$i", parent = if (i == 0) null else "test.t${i - 1}") }
        val resolver = ThemeResolver(InMemoryThemeRepository(list))
        assertEquals(list.take(8).map { it.ref }, resolver.resolve(list[7]).sources)
        assertContains(assertFailsWith<ThemeResolveException> { resolver.resolve(list[8]) }.reason, "8")
    }

    @Test fun `inheritance cycles and unavailable parents have distinct errors`() {
        val parent = theme("test.parent", parent = "test.leaf")
        val child = theme("test.leaf", parent = "test.parent")
        assertContains(assertFailsWith<ThemeResolveException> {
            ThemeResolver(InMemoryThemeRepository(listOf(parent, child))).resolve(child)
        }.reason, "成环")
        assertContains(assertFailsWith<ThemeResolveException> {
            ThemeResolver(InMemoryThemeRepository()).resolve(child)
        }.reason, "test.parent")
    }

    @Test fun `parent selection enforces range and base parent kind`() {
        val parent = theme("test.parent", version = "2.0.0")
        val repo = InMemoryThemeRepository(listOf(parent))
        val resolver = ThemeResolver(repo)
        val leaf = theme("test.leaf", parent = parent.id, range = "^1.0")
        assertContains(assertFailsWith<ThemeResolveException> { resolver.resolve(leaf) }.reason, "版本不满足")
        val compatible = theme("test.parent", version = "1.3.0", kind = "base")
        repo.add(compatible)
        assertEquals(compatible.ref, resolver.resolve(leaf).sources.first())
        val invalid = theme("test.deep", parent = leaf.id, kind = "base")
        repo.add(leaf)
        assertContains(assertFailsWith<ThemeResolveException> { resolver.resolve(invalid) }.reason, "底包")
    }

    @Test fun `inherited asset paths and every resolution band use nearest source`() {
        val base = theme(style = """
            {"surfaces":{"global":{"background":{"type":"image","src":{
              "hd":"assets/shared.png","fhd":"assets/fhd.png","qhd":"assets/qhd.png"}}}}}
        """, assets = mapOf("assets/shared.png" to byteArrayOf(9), "assets/fhd.png" to byteArrayOf(4), "assets/qhd.png" to byteArrayOf(3)))
        val child = theme("test.child", parent = base.id, assets = mapOf("assets/shared.png" to byteArrayOf(2), "assets/qhd.png" to byteArrayOf(1)))
        val resolved = ThemeResolver(InMemoryThemeRepository(listOf(base))).resolve(child)
        val src = assertIs<Background.Image>(resolved.view(HostTarget.QQ).model.surface("main").background).src.normal!!
        assertEquals("test.child:assets/shared.png", src.hd)
        assertEquals("test.base:assets/fhd.png", src.fhd)
        assertEquals("test.child:assets/qhd.png", src.qhd)
        assertContentEquals(byteArrayOf(1), resolved.asset(src.select(1440)!!)!!.read())
        assertContentEquals(byteArrayOf(4), resolved.asset(src.select(1000)!!)!!.read())
    }

    @Test fun `WeChat Kmeer chrome shares equivalent author slots while WeChat overrides remain authoritative`() {
        val loaded = theme("kmeer.compat.test", style = """
            {"apps":{
              "qq":{"icons":{"titleBar.search":"assets/search.png","input.emoji":"assets/emoji-qq.png",
                              "input.voice":"assets/voice.png","drawer.wallet":"assets/settings.png"},
                    "components":{"inputField":{"hintText":"主题输入","background":"#FFB4C5D6","padding":[30,30,30,30]}}},
              "wechat":{"icons":{"input.emoji":"assets/emoji-wx.png","input.voice":null},
                        "components":{"inputField":{"textColor":"#FF000000"}}}
            }}
        """, assets = listOf("search", "emoji-qq", "voice", "settings", "emoji-wx")
            .associate { "assets/$it.png" to byteArrayOf(1) })
        val resolved = ThemeResolver(InMemoryThemeRepository()).resolve(loaded)
        val qq = resolved.view(HostTarget.QQ).model.icons
        for (dark in listOf(false, true)) {
            val wechat = resolved.view(HostTarget.WECHAT, dark)
            val wx = wechat.model.icons
            val field = assertNotNull(wechat.model.components.inputField)
            assertEquals("主题输入", field.hintText?.get())
            assertEquals(Background.Color(ThemeColor(0xffb4c5d6.toInt())), field.background)
            assertEquals(ThemeColor.BLACK, field.textColor?.normal)
            assertNull(wechat.json["components"]?.jsonObject?.get("inputField")?.jsonObject?.get("padding"))
            assertEquals(qq["titleBar.search"], wx["titleBar.search"])
            assertEquals("kmeer.compat.test:assets/emoji-wx.png", assertIs<IconSpec.Image>(wx["input.emoji"]).src.select(1440))
            assertFalse("input.voice" in wx)
            assertFalse("drawer.wallet" in wx)
        }
        assertTrue("input.voice" in qq && "drawer.wallet" in qq)
    }

    @Test fun `missing resolution band is reported and other bands remain available`() {
        val loaded = theme(style = """{"icons":{"input.send":{"hd":"assets/no.png","qhd":"assets/yes.png"}}}""",
            assets = mapOf("assets/yes.png" to byteArrayOf(1)))
        val theme = ThemeResolver(InMemoryThemeRepository()).resolve(loaded)
        assertTrue(theme.issues.any { it.isError && it.location.endsWith(".hd") })
        val icon = assertIs<IconSpec.Image>(theme.view(HostTarget.QQ).model.icons["input.send"])
        assertEquals("test.base:assets/yes.png", icon.src.select(540))
    }

    @Test fun `rules concatenate in ancestry order and use inherited custom selectors and rewritten apply paths`() {
        val base = theme(rules = """
            {"rules":[{"app":"qq","surface":"main","match":{"srcName":"arrow","tag":"head","depth":[0,4],"text":null},
                "apply":{"background":"assets/a.png","alpha":0.8}}]}
        """, assets = mapOf("assets/a.png" to byteArrayOf(1)))
        val leaf = theme("test.sub", parent = base.id, rules = """
            {"rules":[{"app":"qq","surface":"main","match":{"srcName":"arrow","tag":"head"},"apply":{"alpha":0.9}}]}
        """, assets = mapOf("assets/a.png" to byteArrayOf(2)))
        val result = ThemeResolver(InMemoryThemeRepository(listOf(base))).resolve(leaf)
        val rules = result.view(HostTarget.QQ).rules
        assertEquals(listOf(JsonPrimitive(0.8), JsonPrimitive(0.9)), rules.map { it.apply["alpha"] })
        assertEquals(JsonPrimitive("test.sub:assets/a.png"), rules.first().apply["background"])
        assertEquals(RuleMatch(srcName = "arrow", tag = "head", depth = 0..4), rules.first().match)
        assertTrue(result.view(HostTarget.WECHAT).rules.isEmpty())
    }

    @Test fun `app tokens, dark, and visual state expand at view time`() {
        val style = """
            {"tokens":{"color":{"p":"#AAA","q":"@color/p"},
               "radius":{"small":14},"material":{"glass":{"type":"frosted","tint":"@color/q"}},
               "font":{"title":"assets/title.ttf"},
               "dark":{"color":{"p":"#DDD"}}},
             "components":{"titleBar":{"background":"@material/glass","textColor":"@color/q"},
                "bubble":{"self":{"radius":"@radius/small","textColor":{"normal":"@color/q","pressed":"#120"}}}},
             "apps":{"qq":{"tokens":{"color":{"p":"#CCC"},"dark":{"color":{"p":"#EEE"}}}}}}
        """
        val result = ThemeResolver(InMemoryThemeRepository()).resolve(
            theme(style = style, assets = mapOf("assets/title.ttf" to byteArrayOf(1))))
        val qq = result.view(HostTarget.QQ, true)
        val scene = qq.model.components
        val fill = assertIs<Background.MaterialFill>(scene.titleBar?.background)
        assertEquals(ThemeColor.parse("#EEE"), fill.material.tint.normal)
        assertEquals(ThemeColor.parse("#EEE"), scene.bubble?.self?.textColor?.get(VisualState.DISABLED))
        assertEquals(ThemeColor.parse("#120"), scene.bubble?.self?.textColor?.get(VisualState.PRESSED))
        assertEquals(14f, scene.bubble?.self?.radius)
        assertEquals(ThemeColor.parse("#CCC"), result.view(HostTarget.QQ).model.color("p"))
        assertEquals(ThemeColor.parse("#DDD"), result.view(HostTarget.WECHAT, true).model.color("p"))
        assertEquals("test.base:assets/title.ttf", qq.model.tokens.font?.title?.select(1080))
        assertFalse(ThemeJson.compact(qq.json).contains("@color"))
    }

    @Test fun `eighth reference succeeds and ninth fails with a readable path`() {
        fun chain(depth: Int): String =
            (0..depth).joinToString(",") { i -> """"r$i":"${if (i == depth) "#FFF" else "@color/r${i + 1}"}"""" }
        val tokens8 = json("""{"color":{${chain(7)}}}""")
        assertEquals(JsonPrimitive("#FFF"), ReferenceExpander.resolve("@color/r0", tokens8))
        assertContains(assertFailsWith<ThemeFormatException> {
            ReferenceExpander.resolve("@color/r0", json("""{"color":{${chain(8)}}}"""))
        }.reason, "8")
    }

    @Test fun `token cycle fails, undefined tokens only remove the field`() {
        val cyclical = theme(style = """{"tokens":{"color":{"x":"@color/y","y":"@color/x"}}}""")
        val resolver = ThemeResolver(InMemoryThemeRepository())
        assertContains(assertFailsWith<ThemeResolveException> { resolver.resolve(cyclical).view(HostTarget.QQ) }.reason, "成环")
        val missing = theme(style = """{"components":{"titleBar":{"textColor":"@color/missing","divider":false}}}""")
        val view = resolver.resolve(missing).view(HostTarget.QQ)
        assertNull(view.model.components.titleBar?.textColor)
        assertFalse(view.model.components.titleBar?.divider?.visible ?: true)
        assertTrue(view.issues.any { !it.isError && it.location.endsWith(".textColor") })
        assertFailsWith<ThemeFormatException> { ReferenceExpander.resolve("@nonsense/foo", EMPTY_JSON) }
    }

    @ParameterizedTest
    @CsvSource(
        "surfaces.*, surfaces.main.background, true",
        "surfaces.*, surfaces, false",
        "tokens.**.primary, tokens.primary, true",
        "tokens.**.primary, tokens.color.dark.primary, true",
        "tokens.**.primary, tokens.color.secondary, false",
        "tokens.*.primary, tokens.color.dark.primary, false",
        "**, components.bubble.self.image, true",
        "layout.main, layout.chat.headerHeight, false",
        "icons.tab.*, icons.tab.message.disabled, true",
    )
    fun `glob segment and descendant semantics`(pattern: String, path: String, matches: Boolean) {
        assertEquals(matches, PathGlob(pattern).selects(path.split('.')))
    }

    @Test fun `layer filtering takes full inherited results then overrides finish the mix`() {
        val base = theme(style = """{"components":{"avatar":{"shape":"circle","radius":5}},
            "tokens":{"color":{"primary":"#123","muted":"#BBB"}},"surfaces":{"main":{"background":"#000"}}}""")
        val foreign = theme("test.foreign", style = """{"components":{"avatar":{"radius":17}},
            "tokens":{"color":{"muted":"#CCC"}}}""")
        val leaf = theme("test.layer", parent = foreign.id, style = """{"tokens":{"color":{"primary":"#456"}},
            "surfaces":{"main":{"background":"#FFF"}},"apps":{"qq":{"components":{"avatar":{"radius":18}}}}}""")
        val mix = MixProfile.parse(json("""
            {"format":1,"name":"Example","base":"test.base","layers":[{"theme":"test.layer",
               "include":["tokens.**","components.avatar"],"exclude":["tokens.color.muted"]}],
             "overrides":{"components":{"avatar":{"shape":"squircle"}}}}
        """))
        val resolve = ThemeResolver(InMemoryThemeRepository(listOf(base, foreign, leaf))).resolve(mix)
        assertEquals(AvatarShape.SQUIRCLE, resolve.view(HostTarget.QQ).model.components.avatar?.shape)
        assertEquals(18f, resolve.view(HostTarget.QQ).model.components.avatar?.radius)
        assertEquals(17f, resolve.view(HostTarget.WECHAT).model.components.avatar?.radius)
        assertEquals(ThemeColor.parse("#456"), resolve.view(HostTarget.QQ).model.color("primary"))
        assertEquals(ThemeColor.parse("#BBB"), resolve.view(HostTarget.QQ).model.color("muted"))
        assertEquals("#FF000000", assertIs<Background.Color>(resolve.view(HostTarget.QQ).model.surface("main").background).color.toHex())
    }

    @Test fun `mix asset names stay isolated and user conversations remain app-local`() {
        val base = theme(style = """{"surfaces":{"chat":{"perConversation":true,"background":"assets/shared.png"}}}""",
            assets = mapOf("assets/shared.png" to byteArrayOf(1)))
        val layer = theme("test.layer", style = """{"surfaces":{"main":{"background":"assets/shared.png"}}}""",
            assets = mapOf("assets/shared.png" to byteArrayOf(2)))
        val mix = MixProfile("Example", base.id, listOf(MixLayer(layer.id, listOf("surfaces.main"))),
            perConversation = json("""{"qq:id":{"background":"user-assets/private.png"}}"""))
        val repo = InMemoryThemeRepository(listOf(base, layer))
        val resolver = ThemeResolver(repo)
        val user = MemoryThemeSource(mapOf("user-assets/private.png" to byteArrayOf(3)))
        val result = resolver.resolve(mix, user)
        assertContentEquals(byteArrayOf(1), result.asset("test.base:assets/shared.png")?.read())
        assertContentEquals(byteArrayOf(2), result.asset("test.layer:assets/shared.png")?.read())
        assertEquals("user-assets/private.png",
            assertIs<Background.Image>(result.view(HostTarget.QQ).conversation("qq:id").background).src.normal?.hd)
        assertTrue(result.view(HostTarget.WECHAT).model.perConversation.isEmpty())
        assertTrue(resolver.resolve(mix).issues.any { it.isError && "user-assets/private.png" in it.message })
    }

    @Test fun `invalid glob and invalid mix destinations fail with their field`() {
        assertFailsWith<ThemeFormatException> { MixLayer("test.theme", include = listOf("surfaces.ma*")) }
        assertFailsWith<ThemeFormatException> { MixLayer("test.theme", exclude = listOf("surfaces..other")) }
        assertFailsWith<ThemeFormatException> {
            MixProfile.parse(json("""{"format":2,"name":"X","base":"test.base"}"""))
        }
        val error = assertFailsWith<ThemeFormatException> {
            MixProfile("X", "test.base", perConversation = json("""{"not-an-app:5":{}}"""))
        }
        assertTrue(error.entry.orEmpty().contains("perConversation"))
    }

    @Test fun `inherited app deletion applies only to the targeted app`() {
        val base = theme(style = """{"components":{"card":{"radius":17}}}""")
        val layer = theme("test.layer", style = """{"apps":{"qq":{"components":{"card":{"radius":null}}}}}""")
        val resolver = ThemeResolver(InMemoryThemeRepository(listOf(base, layer)))
        val mix = resolver.resolve(MixProfile("X", base.id, listOf(MixLayer(layer.id, listOf("components.card")))))
        assertNull(mix.view(HostTarget.QQ).model.components.card?.radius)
        assertEquals(17f, mix.view(HostTarget.WECHAT).model.components.card?.radius)
    }
    @Test fun `root dark app overrides are limited to their app and mode`() {
        val input = theme(style = """
            {"components":{"card":{"radius":5}},"apps":{"qq":{"components":{"card":{"radius":6}}}},
             "dark":{"components":{"card":{"radius":7}},
                     "apps":{"qq":{"components":{"card":{"radius":8}}}}}}
        """)
        val resolved = ThemeResolver(InMemoryThemeRepository()).resolve(input)
        assertEquals(6f, resolved.view(HostTarget.QQ).model.components.card?.radius)
        assertEquals(7f, resolved.view(HostTarget.WECHAT, true).model.components.card?.radius)
        assertEquals(8f, resolved.view(HostTarget.QQ, true).model.components.card?.radius)
        assertFalse("apps" in resolved.view(HostTarget.QQ, true).json)
    }

    @Test fun `mix does not recount identical rules from shared ancestors`() {
        val rule = """{"app":"qq","surface":"main","match":{"tag":"shared"},"apply":{"alpha":1}}"""
        val base = theme(rules = """{"rules":[${List(120) { rule }.joinToString(",")}]}""")
        val child = theme("test.child", parent = base.id)
        val repo = InMemoryThemeRepository(listOf(base, child))
        val mixed = ThemeResolver(repo).resolve(MixProfile("Example", base.id, listOf(MixLayer(child.id))))
        assertEquals(120, mixed.view(HostTarget.QQ).rules.size)
        assertTrue(ThemeValidator(repo).validate(mixed).none { it.isError })
    }

}
