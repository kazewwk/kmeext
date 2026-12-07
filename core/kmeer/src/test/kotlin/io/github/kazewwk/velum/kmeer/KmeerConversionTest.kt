package io.github.kazewwk.velum.kmeer

import io.github.kazewwk.velum.theme.LoadedTheme
import io.github.kazewwk.velum.theme.ThemeJson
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
        if (scale == "scroll") assertEquals(JsonPrimitive(true), mode["follow"])
    }

    @ParameterizedTest
    @CsvSource("1,crop,center", "2,crop,left", "3,crop,right", "4,inside,top-left", "5,inside,center",
        "6,inside,bottom-right", "7,crop,top", "8,crop,bottom", "9,fit,top-left", "10,fit,center",
        "11,fit,bottom-right", "12,stretch,center", "0,crop,center")
    fun videoModes(input: Int, scale: String, align: String) {
        val mode = KmeerValues.videoMode(input)
        assertEquals(JsonPrimitive(scale), mode["scale"])
        assertEquals(JsonPrimitive(align), mode["align"])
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
        assertNull(KmeerValues.volume("loud"))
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
    @CsvSource(value = ["#f8f8f8;#FF000000", "#222222;#FFFFFFFF", "#777777;#FF000000"], delimiter = ';')
    fun unsetNicknameUsesAReadableTitleColor(background: String, expected: String) {
        val theme = KmeerTheme(4, KmeerThemeInfo("title", hostModule = "flower"), emptyMap(),
            mapOf("chat_title_bg" to background, "nick_text_color" to "#"))
        val directory = temporary.resolve("nickname")
        KmeerConverter().convert(theme, directory)
        val style = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
        for (app in listOf("qq", "wechat")) {
            assertEquals(JsonPrimitive(expected), style.at("apps", app, "components", "chatTitle", "nickname"))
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
            "bubble" to image(png),
            "dialog_button_4" to image(simple),
            "chat_input_ico_send" to image(simple),
            "chat_input_ico_sendun" to image(png),
            "../../outside" to image(simple),
        )
        val theme = KmeerTheme(4,
            KmeerThemeInfo("测试", hostModule = "flower", hostOverrides = mapOf("drawer" to "flan")),
            resources, mapOf("home_anim_bg.mode" to "8", "home_anim_bg_vol" to "1", "home_main_bg_1.mode" to "4",
                "chat_sp_bg_key" to "a/B", "home_top_height" to "500", "#" to "line one\nline two",
                "ring_1" to "r.mp4", "chat_edit_bg" to "../../escape.9.png"),
            cover = simple)
        val directory = temporary.resolve("theme")
        val report = KmeerConverter().convert(theme, directory)
        val full = ThemeJson.parseObject(Files.readAllBytes(directory.resolve("theme.json")), "theme.json")
        val style = full.at("apps", "qq").jsonObject
        val wechat = full.at("apps", "wechat").jsonObject
        assertEquals(style.at("surfaces", "main", "background"), wechat.at("surfaces", "main", "background"))
        assertEquals(style.at("components", "bubble"), wechat.at("components", "bubble"))
        assertNull((wechat["effects"] as? JsonObject)?.get("particles"))
        assertNull(wechat["layout"])
        val video = style.at("surfaces", "main", "background").jsonObject
        assertEquals(JsonPrimitive("video"), video["type"])
        assertEquals(JsonPrimitive("bottom"), video["align"])
        assertEquals(JsonPrimitive(1), video["volume"])
        assertNotNull(video["poster"])
        val special = style.at("surfaces", "chat", "special").jsonArray.single().jsonObject
        assertEquals(JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("B"))), special["keywords"])
        assertEquals(JsonPrimitive("input"), special["scope"])
        assertEquals(JsonPrimitive(true), special["caseSensitive"])
        assertEquals(JsonPrimitive(0), special["duration"])
        assertEquals(JsonPrimitive("float"), style.at("effects", "particles").jsonArray.single().jsonObject["preset"])
        assertContains(style.at("components", "bubble", "peer", "image").jsonPrimitive.content, ".9.png")
        assertEquals(4, style.at("components", "dialog", "buttons").jsonArray.size)
        assertNotNull(style.at("icons", "input.send", "disabled"))
        assertEquals(JsonPrimitive(320.0), style.at("layout", "main", "headerHeight"))
        assertContains(Files.readString(directory.resolve("theme.json")), "// line two")
        assertContentEquals(simple, Files.readAllBytes(directory.resolve("preview/cover.png")))

        assertEquals(resources.size + theme.settings.size, report.entries.size)
        assertEquals(ConversionStatus.UNMAPPED, report.entries.single { it.id == "../../outside" }.status)
        assertEquals(ConversionStatus.IGNORED, report.entries.single { it.id == "ring_1" }.status)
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
    fun packsWithReportAndRejectsOverwritingAnExistingTheme() {
        val theme = KmeerTheme(1, KmeerThemeInfo("test"), emptyMap(), mapOf("#1" to "author note"))
        val destination = temporary.resolve("test.vtheme")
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
}
