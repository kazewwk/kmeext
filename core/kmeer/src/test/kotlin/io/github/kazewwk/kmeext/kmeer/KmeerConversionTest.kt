package io.github.kazewwk.kmeext.kmeer

import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*

class KmeerConversionTest {
    @TempDir
    lateinit var temporary: Path

    @Test
    fun decodesKnownShiftedBase64() {
        assertEquals("abc", KmeerStringCodec.decode("ZXKk").decodeToString())
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "a", "ab", "你好", "abc\u0000世界"])
    fun stringCodecRoundTrips(value: String) {
        assertContentEquals(value.toByteArray(), KmeerStringCodec.decode(KmeerStringCodec.encode(value.toByteArray())))
    }

    @ParameterizedTest
    @ValueSource(strings = ["你好", "!!!=", "a"])
    fun rejectsInvalidResourceText(value: String) {
        assertFailsWith<KmeerFormatException> { KmeerStringCodec.decode(value) }
    }

    @Test
    fun preservesResolutionAndFallbackOrder() {
        val low = byteArrayOf(1)
        val high = byteArrayOf(2)
        val image = KmeerResource(mapOf(KmeerDensity.HD to low, KmeerDensity.QHD to high))
        assertContentEquals(low, image.preferred(KmeerDensity.HD))
        assertContentEquals(high, image.preferred(KmeerDensity.FHD))
        assertContentEquals(high, image.preferred(KmeerDensity.QHD))
    }

    @Test
    fun libraryCoverPrefersCardThenTopThenModuleIcon() {
        val card = samplePng()
        val top = samplePng(sourceNinePatch = true)
        val shared = mapOf("theme_card_bg_flower" to image(card))
        val local = mapOf("theme_top_bg_flower" to image(top), "mod_card_ico_flower" to image(card))
        assertContentEquals(card, selectLibraryCover("flower", local, shared))
        assertContentEquals(top, selectLibraryCover("flower", local, emptyMap()))
        assertContentEquals(card, selectLibraryCover("flower", local - "theme_top_bg_flower", emptyMap()))
        assertNull(selectLibraryCover("rabbit", local, shared))
    }

    @Test
    fun themeInfoPreservesOverridesAndMultilineDescription() {
        val info = KmeerThemeInfo.parse("\uFEFF主题名称=名字=a\r\n作者=作者\r\n宿主模块=flower\n主页宿主=flan\n聊天宿主=rabbit\n侧栏宿主=tea\n资源简介=甲<换行>乙")
        assertEquals("名字=a", info.name)
        assertEquals("作者", info.author)
        assertEquals("flower", info.hostModule)
        assertEquals(mapOf("main" to "flan", "chat" to "rabbit", "drawer" to "tea"), info.hostOverrides)
        assertEquals("甲\n乙", info.description)
    }

    @ParameterizedTest
    @CsvSource("0,scroll,bottom", "1,scroll,top", "2,crop,center", "3,stretch,-", "4,scroll,bottom", "99,crop,center")
    fun staticModes(input: Int, scale: String, alignment: String) {
        val mode = KmeerValues.staticMode(input)
        assertEquals(scale, mode["scale"]?.jsonPrimitive?.content)
        assertEquals(alignment.takeUnless { it == "-" }, (mode["anchor"] ?: mode["align"])?.jsonPrimitive?.content)
        if (scale == "scroll") {
            assertEquals(JsonPrimitive(true), mode["follow"])
            assertEquals(JsonPrimitive(if (input == 4) "bottom" else "top"), mode["shortImageAnchor"])
        }
    }

    @ParameterizedTest
    @CsvSource("1,crop,center", "2,crop,left", "3,crop,right", "4,inside,top-left", "5,inside,center",
        "6,inside,bottom-right", "7,crop,top", "8,crop,bottom", "9,fit,top-left", "10,fit,center",
        "11,fit,bottom-right", "12,stretch,center", "0,crop,center")
    fun videoModes(input: Int, scale: String, align: String) {
        val mode = KmeerValues.videoMode(input)
        assertEquals(JsonPrimitive(scale), mode["scale"])
        assertEquals(JsonPrimitive(align), mode["align"])
        assertEquals(JsonPrimitive("kmeer"), mode["geometry"])
    }

    @ParameterizedTest
    @CsvSource(value = ["#a1B;#FFAA11BB", "#1AbC;#11AABBCC", "#abcdef;#FFABCDEF", "#80ffeeAA;#80FFEEAA",
        "0x80402010;#80402010", "rgba(255,0,0,.5);#80FF0000", "#;INVALID", "#zyx;INVALID"], delimiter = ';')
    fun colorFormats(input: String, output: String) {
        assertEquals(output.takeUnless { it == "INVALID" }, KmeerValues.color(input))
    }

    @Test
    fun audioSwitchAndKeywordSyntax() {
        assertEquals(0, KmeerValues.volume(null))
        assertEquals(1, KmeerValues.volume("1"))
        assertEquals(0, KmeerValues.volume("0"))
        assertEquals(0, KmeerValues.volume("loud"))
        assertEquals(0, KmeerValues.volume("2"))
        assertEquals(listOf(" Miku ", "miku", " 花翼 "), KmeerValues.keywords(" Miku /miku// 花翼 /miku/"))
    }

    @Test
    fun resolvesAllHostAliasesToLibraryIds() {
        val expected = listOf("usagi", "hana", "amai", "ocha", "scarlet", "breeze", "rrine")
        listOf("rabbit", "flower", "sweet", "tea", "flan", "ccon", "ling").zip(expected).forEach { (host, module) ->
            assertEquals("kmeer.compat.$module", KmeerSlots.baseId(host))
            assertEquals("kmeer.compat.$module", KmeerSlots.baseId(module))
        }
        assertEquals("kmeer.compat.usagi", KmeerSlots.baseId(" "))
        assertNull(KmeerConverter.compatibilityBase("another"))
    }

    @ParameterizedTest
    @CsvSource(value = ["#f8f8f8;#E6666666", "#222222;#E6666666", "#777777;#E6666666"], delimiter = ';')
    fun unsetNicknameUsesKmeerStatesIndependentlyOfTitleColor(background: String, expected: String) {
        val theme = KmeerTheme(4, KmeerThemeInfo("title", hostModule = "flower"), emptyMap(),
            mapOf("chat_title_bg" to background, "nick_text_color" to "#"))
        val directory = temporary.resolve("nickname")
        KmeerConverter().convert(theme, directory)
        val style = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
        for (app in listOf("qq", "wechat")) {
            assertEquals(JsonPrimitive(expected), style.at("apps", app, "components", "chatTitle", "nickname", "normal"))
        }
    }

    @Test
    fun importsOpaqueAvatarBackplatesInTheirOwnPageSlots() {
        val slots = mapOf(
            "home_head_ico_frame" to "homeHeader.avatarFrame",
            "side_top_ico_headbg" to "drawer.avatarFrame",
            "side_bottom_ico_headbg" to "drawer.footerAvatarFrame",
            "setting_top_ico_headbg" to "settings.avatarFrame",
        )
        val source = samplePng()
        val directory = temporary.resolve("avatar-backplates")
        val theme = KmeerTheme(4, KmeerThemeInfo("头像底板", hostModule = "flower"),
            slots.mapValues { image(source) }, emptyMap())
        KmeerConverter().convert(theme, directory)
        val style = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
        val qq = style.at("apps", "qq").jsonObject
        for (key in slots.values) assertNotNull(qq.at("icons", key, "qhd"))
        assertNull((qq["components"] as? JsonObject)?.get("avatar"))
    }

    @Test
    fun drawerCardPanelAndFootersHaveIndependentDestinations() {
        val slots = mapOf(
            "side_center_bg_menu" to "menuCardBackground",
            "side_bottom_bg_up" to "lowerPanelBackground",
            "side_bottom_bg_downleft" to "footerLeftBackground",
            "side_bottom_bg_downright" to "footerRightBackground",
        )
        val theme = KmeerTheme(4, KmeerThemeInfo("侧栏", hostModule = "flower"),
            slots.mapValues { image(samplePng(sourceNinePatch = true)) },
            mapOf("side_layout_mode" to "1", "side_menu_bg_0" to "#ccfff1eb"))
        val directory = temporary.resolve("drawer-surfaces")
        KmeerConverter().convert(theme, directory)
        val style = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
        val qq = style.at("apps", "qq").jsonObject
        assertEquals(JsonPrimitive(1), qq.at("layout", "drawer", "preset"))
        val panel = qq.at("components", "drawerPanel").jsonObject
        for (key in slots.values) assertNotNull(panel.at(key, "qhd"))
        assertEquals(JsonArray(listOf(JsonPrimitive("#CCFFF1EB"))), panel.at("menuBackgrounds"))
    }

    @Test
    fun otherBarIconsFollowKmeerAndAreCopiedToSecondary() {
        for ((raw, mode) in listOf("1" to "light", "0" to "dark")) {
            val directory = temporary.resolve("qzs-bar-$raw")
            val theme = KmeerTheme(4, KmeerThemeInfo("二级页", hostModule = "flower"), emptyMap(),
                mapOf("other_bar_font_color" to raw, "other_bar_color" to "#202124"))
            KmeerConverter().convert(theme, directory)
            val design = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
            val qq = design.at("apps", "qq").jsonObject
            val statusBar = qq.at("surfaces", "other", "statusBar").jsonObject
            assertEquals(JsonPrimitive(mode), statusBar.at("icons"))
            assertEquals(JsonPrimitive("#FF202124"), statusBar.at("color"))
            assertEquals(statusBar, qq.at("surfaces", "secondary", "statusBar"))
            assertEquals(JsonPrimitive(mode), qq.at("dark", "surfaces", "secondary", "statusBar", "icons"))
        }
    }

    @Test
    fun convertsFeaturesAndWritesAnAuditableReport() {
        val png = samplePng(sourceNinePatch = true)
        val simple = samplePng()
        val mp4 = byteArrayOf(0, 0, 0, 16) + "ftypisom".toByteArray() + ByteArray(4)
        val resources = mapOf(
            "home_main_bg_1" to image(simple),
            "home_anim_bg" to image(mp4),
            "chat_main_bg_sp" to image(simple),
            "side_float_img" to image(simple),
            "ring_1" to image("RIFF".toByteArray() + ByteArray(4) + "WAVE".toByteArray()),
            "home_search_bg_left" to image(simple),
            "home_item_bg_top" to image(simple),
            "home_msgbox_bg" to image(png),
            "home_msgbox_ico" to image(simple),
            "home_msgbox_ico_unmsg" to image(simple),
            "home_top_ico_user" to image(simple),
            "home_popmenu_ico_open" to image(simple),
            "home_popmenu_ico_xx" to image(simple),
            "home_popmenu_ico_lxr" to image(simple),
            "home_popmenu_ico_kj" to image(simple),
            "home_popmenu_ico_mod" to image(simple),
            "home_popmenu_ico_set" to image(simple),
            "home_tab_ico_search" to image(simple),
            "home_item_bg_untop" to image(simple),
            "home_card_bg" to image(png),
            "bubble" to image(png),
            "bubble_my" to image(png),
            "dialog_button_4" to image(simple),
            "chat_input_ico_send" to image(simple),
            "chat_input_ico_sendun" to image(png),
            "../../outside" to image(simple),
        )
        val theme = KmeerTheme(4,
            KmeerThemeInfo("测试", hostModule = "flower", hostOverrides = mapOf("drawer" to "flan")),
            resources, mapOf("home_anim_bg.mode" to "8", "home_anim_bg_vol" to "1", "home_main_bg_1.mode" to "4",
                "chat_sp_bg_key" to "a/B", "home_top_height" to "500", "#" to "line one\nline two",
                "auto_9_patch" to "1", "cb_show" to "0", "blur_bg_home" to "true", "fad_home_top" to "40",
                "fad_home_bottom" to "120", "hide_my_head" to "1", "cut_size" to "3",
                "bubble_text_color" to "#eeeeee", "bubble_margin_left" to "4",
                "ex_nick_text_color" to "#115577", "chat_edit_bg" to "../../escape.9.png"),
            cover = simple)
        val directory = temporary.resolve("theme")
        val report = KmeerConverter().convert(theme, directory)
        val full = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
        val style = full.at("apps", "qq").jsonObject
        val wechat = full.at("apps", "wechat").jsonObject
        val wechatWallpaper = wechat.at("surfaces", "main", "background", "layers").jsonArray.first().jsonObject
        assertEquals(JsonPrimitive(true), wechatWallpaper["follow"])
        assertEquals(JsonPrimitive("bottom"), wechatWallpaper["shortImageAnchor"])
        assertEquals(style.at("components", "bubble"), wechat.at("components", "bubble"))
        assertNull((wechat["effects"] as? JsonObject)?.get("particles"))
        assertEquals(JsonPrimitive(40), wechat.at("layout", "main", "listTopFade"))
        assertNull(wechat.at("layout", "main").jsonObject["headerHeight"])
        val layers = style.at("surfaces", "main", "background", "layers").jsonArray.map { it.jsonObject }
        assertEquals(listOf(JsonPrimitive(-1), JsonPrimitive(0), JsonPrimitive(10)), layers.map { it["z"] })
        assertEquals(listOf(JsonPrimitive(true), JsonPrimitive(true), JsonPrimitive(true)), layers.map { it["visible"] })
        assertEquals(JsonPrimitive("#FFFFFFFF"), layers[0]["color"])
        assertEquals(JsonPrimitive("bottom"), layers[1]["shortImageAnchor"])
        assertEquals(JsonPrimitive(false), layers[1]["follow"])
        assertEquals(JsonPrimitive(222), layers[1]["enterDuration"])
        assertEquals(JsonPrimitive("kmeer"), layers[1].at("blur", "mode"))
        val video = layers[2]
        assertEquals(JsonPrimitive("video"), video["type"])
        assertEquals(JsonPrimitive("bottom"), video["align"])
        assertEquals(JsonPrimitive(1), video["volumeSwitch"])
        assertEquals(JsonPrimitive("rise"), video["enter"])
        assertEquals(JsonPrimitive("kmeer"), video["geometry"])
        val special = style.at("surfaces", "chat", "special").jsonArray.single().jsonObject
        assertEquals(JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("B"))), special["keywords"])
        assertEquals(JsonPrimitive("input"), special["scope"])
        assertEquals(JsonPrimitive(true), special["caseSensitive"])
        assertEquals(JsonPrimitive(0), special["duration"])
        assertEquals(JsonPrimitive("swap"), special["display"])
        assertEquals(JsonPrimitive(false), style.at("surfaces", "chat", "specialEnabled"))
        val sprite = style.at("surfaces", "drawer", "background", "layers").jsonArray.single().jsonObject
        assertEquals(JsonPrimitive("kmeer"), sprite.at("particles", "mode"))
        val bubble = style.at("components", "bubble", "peer").jsonObject
        assertEquals(JsonPrimitive(true), bubble["autoNinePatch"])
        assertContains(bubble.at("image", "qhd").jsonPrimitive.content, ".9.png")
        assertEquals(JsonPrimitive("qhd"), bubble.at("image", "preferred"))
        assertEquals(JsonPrimitive("#FFEEEEEE"), bubble.at("textColor", "enabledFocused"))
        assertEquals(JsonPrimitive("#FF115577"), bubble.at("linkColor", "windowFocused"))
        assertEquals(JsonArray(listOf(4, 3, 3, 3).map(::JsonPrimitive)), bubble["drawableInset"])
        assertEquals(JsonPrimitive("px"), style.at("layout", "main", "fadeUnit"))
        assertEquals(JsonPrimitive(40), style.at("layout", "main", "listTopFade"))
        assertEquals(JsonPrimitive(120), style.at("layout", "main", "listBottomFade"))
        assertEquals(JsonPrimitive(245), style.at("layout", "main", "collapsedListHeight"))
        assertEquals(JsonPrimitive(false), style.at("layout", "chat", "selfAvatarVisible"))
        for (role in listOf("expandFlan", "flanMessage", "flanContacts", "flanDiscover", "flanModule", "flanSettings", "search")) {
            assertNotNull(style.at("icons", "tab.$role"))
        }
        assertNull(style.at("icons").jsonObject["popup.mod"])
        assertNotNull(style.at("icons", "titleBar.user"))
        assertNotNull(style.at("icons", "homeHeader.messageBox"))
        assertNotNull(style.at("icons", "homeHeader.messageBoxUnread"))
        assertNull(style.at("icons").jsonObject["list.unreadDot"])
        assertNull(style.at("icons").jsonObject["list.unreadDotActive"])
        assertNull((style.at("components").jsonObject["avatar"] as? JsonObject)?.get("frame"))
        assertNotNull(style.at("components", "searchBar", "left"))
        assertNotNull(style.at("components", "listItem", "card", "background"))
        assertNotNull(style.at("components", "listItem", "pinnedBackground"))
        assertNotNull(style.at("components", "listItem", "messageBoxBackground"))
        assertNotNull(style.at("icons", "homeHeader.messageBoxCard"))
        val card = style.at("decorations", "main").jsonArray.single().jsonObject
        assertEquals(JsonPrimitive("page"), card["kmeerHomeCard"])
        assertEquals(JsonPrimitive("back"), card["layer"])
        assertNull(style.at("dark", "components", "bubble", "peer").jsonObject["imageDim"])
        assertNull(style.at("dark", "components", "bubble", "peer").jsonObject["image"])
        assertContains(style.at("effects", "audio", "ring.1", "qhd").jsonPrimitive.content, ".wav")
        assertEquals(4, style.at("components", "dialog", "buttons").jsonArray.size)
        assertNotNull(style.at("icons", "input.send", "disabled"))
        assertEquals(JsonPrimitive(320), style.at("layout", "main", "headerHeight"))
        assertEquals(JsonPrimitive(320), style.at("layout", "main", "kmeerTopHeight"))
        assertContains(Files.readString(directory.resolve("theme.json")), "// line two")
        assertContentEquals(simple, Files.readAllBytes(directory.resolve("preview/cover.png")))

        assertEquals(resources.size + theme.settings.size, report.entries.size)
        assertEquals(ConversionStatus.UNMAPPED, report.entries.single { it.id == "../../outside" }.status)
        assertEquals(ConversionStatus.MAPPED, report.entries.single { it.id == "ring_1" }.status)
        assertTrue(report.entries.all { it.reason.isNotBlank() })
        assertEquals(report.toJson(), ThemeJson.parse(Files.readString(directory.resolve("conversion-report.json")), "report"))
        val parents = ThemeJson.parse(Files.readString(directory.resolve("kmeer-parents.json")), "parents").jsonObject
        assertEquals(JsonPrimitive("kmeer.compat.scarlet"), parents["drawer"])
        assertFalse(Files.exists(temporary.resolve("outside")))
    }

    @Test
    fun retainsCompiledNinePatchBytesAndDensityPaths() {
        val source = samplePng()
        val compiled = source.copyOf(source.size - 12) + chunk("npTc", ByteArray(32)) + chunk("IEND")
        val theme = KmeerTheme(1, KmeerThemeInfo("density"), mapOf(
            "bubble" to image(samplePng(true)),
            "bubble_my" to KmeerResource(mapOf(KmeerDensity.HD to compiled, KmeerDensity.QHD to samplePng(true)))
        ), emptyMap())
        val out = temporary.resolve("theme")
        KmeerConverter().convert(theme, out)
        val loaded = LoadedTheme.load(out)
        try {
            val ref = loaded.theme.at("apps", "qq", "components", "bubble", "self", "image", "hd").jsonPrimitive.content
            assertTrue(ref.endsWith(".9.png"))
            assertContentEquals(compiled, Files.readAllBytes(out.resolve(ref)))
        } finally {
            loaded.source.close()
        }
    }

    @Test
    fun incompleteBubblePairLeavesBothSkinsToTheBase() {
        val theme = KmeerTheme(1, KmeerThemeInfo("one side", hostModule = "flan"),
            mapOf("bubble" to image(samplePng(true))), emptyMap())
        val out = temporary.resolve("incomplete")
        KmeerConverter().convert(theme, out)
        val style = ThemeJson.parseObject(Files.readAllBytes(out.resolve("theme.json")), "theme.json")
        val bubbles = style.at("apps", "qq", "components", "bubble").jsonObject
        for (side in listOf("peer", "self")) {
            val bubble = bubbles.getValue(side).jsonObject
            assertNull(bubble["image"])
            assertNull(bubble["background"])
        }
    }

    @Test
    fun packsWithReportAndRejectsOverwritingAnExistingTheme() {
        val theme = KmeerTheme(1, KmeerThemeInfo("test"), emptyMap(), mapOf("#1" to "author note"))
        val destination = temporary.resolve("test.kxtheme")
        KmeerConverter().convert(theme, destination)
        val opened = LoadedTheme.load(destination)
        try {
            assertTrue(opened.source.exists("conversion-report.json"))
            assertEquals("kmeer.compat.usagi", opened.manifest.extends?.id)
        } finally {
            opened.source.close()
        }
        assertFailsWith<KmeerFormatException> { KmeerConverter().convert(theme, destination) }
    }

    @Test
    fun rejectsAmbiguousOrMissingLibraryMember() {
        val archive = temporary.resolve("empty.zip")
        java.util.zip.ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("../assets/lolita"))
            zip.write(byteArrayOf(42))
        }
        assertContains(assertFailsWith<KmeerFormatException> { KmeerLibraryImporter().read(archive) }.message!!, "exactly one")
    }

    private fun image(bytes: ByteArray) = KmeerResource(mapOf(KmeerDensity.QHD to bytes))

    private fun JsonObject.at(vararg path: String): kotlinx.serialization.json.JsonElement =
        path.fold(this as kotlinx.serialization.json.JsonElement) { value, key -> value.jsonObject.getValue(key) }
    @Test
    fun teaFoldHeightIncludesTheControlStripExactlyOnce() {
        val theme = KmeerTheme(4, KmeerThemeInfo("Tea fold", hostModule = "tea"), emptyMap(),
            mapOf("cut_size" to "5", "h_fold" to "false"))
        val directory = temporary.resolve("tea-fold")
        KmeerConverter().convert(theme, directory)
        val qq = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
            .at("apps", "qq").jsonObject
        assertEquals(JsonPrimitive(445), qq.at("layout", "main", "collapsedListHeight"))
        assertEquals(JsonPrimitive(40), qq.at("layout", "main", "foldControlHeight"))
        assertEquals(JsonPrimitive(false), qq.at("layout", "main", "foldedByDefault"))
    }

}
