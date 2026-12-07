package io.github.kazewwk.kmeext.theme

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.*

class JsonManifestVersionTest {
    @Test fun `JSON accepts comments and trailing commas`() {
        val result = json("{ // 顶层\n \"a\": [1, /*注释*/ 2,], }")
        assertEquals(listOf<JsonElement>(JsonPrimitive(1), JsonPrimitive(2)), result.getValue("a").jsonArray.toList())
        assertEquals(result, json(ThemeJson.format(result)))
        assertFalse(ThemeJson.format(result).contains("注释"))
    }

    @Test fun `JSON limit counts UTF-8 bytes at the boundary`() {
        val full = "\"" + "中".repeat((ThemeJson.MAX_JSON_BYTES - 2) / 3) + "\"" + " ".repeat((ThemeJson.MAX_JSON_BYTES - 2) % 3)
        assertNotNull(ThemeJson.parse(full, "a.json"))
        assertFailsWith<ThemeFormatException> { ThemeJson.parse(full + " ", "a.json") }
        val exact = "1" + " ".repeat(ThemeJson.MAX_JSON_BYTES - 1)
        assertEquals(JsonPrimitive(1), ThemeJson.parse(exact.toByteArray(), "a.json"))
        assertFailsWith<ThemeFormatException> { ThemeJson.parse((exact + " ").toByteArray(), "a.json") }
    }

    @Test fun `malformed UTF-8 and malformed JSON report the file`() {
        val failure = assertFailsWith<ThemeFormatException> {
            ThemeJson.parse(byteArrayOf(0xc0.toByte(), 0xaf.toByte()), "bad.json")
        }
        assertEquals("bad.json", failure.entry)
        assertContains(failure.reason, "UTF-8")
        assertFailsWith<ThemeFormatException> { json("{broken") }
        assertFailsWith<ThemeFormatException> { json("""{"value":word}""") }
        assertFailsWith<ThemeFormatException> { json("[]") }
    }

    @ParameterizedTest
    @ValueSource(strings = ["0.0.0", "1.2.3-rc.2+git.019", "1.0.0-a.9", "9223372036854775808.0.0"])
    fun `valid versions round-trip`(version: String) {
        assertEquals(version, SemVer.parse(version).toString())
    }

    @ParameterizedTest
    @ValueSource(strings = ["1", "1.2", "01.2.3", "1.2.3-01", "1.2.3-rc..2", "1.2.3+", "v1.2.3", "1.2.3+git!", "１.2.3"])
    fun `malformed semver is rejected`(version: String) {
        assertNull(SemVer.parseOrNull(version))
    }

    @Test fun `semver orders prerelease identifiers with numeric precedence`() {
        val order = listOf("alpha", "alpha.1", "alpha.beta", "beta", "beta.2", "beta.11", "rc.1")
            .map { SemVer.parse("1.0.0-$it") } + SemVer.parse("1.0.0")
        assertEquals(order, order.reversed().sorted())
        assertEquals(0, SemVer.parse("1.0.0+a").compareTo(SemVer.parse("1.0.0+b")))
    }

    @ParameterizedTest
    @CsvSource(
        "=1.2.3, 1.2.3+build, 1.2.4",
        ">=1.2.3, 1.2.3, 1.2.2",
        ">1.2.3, 1.2.4, 1.2.3",
        "<=1.2.3, 1.2.3, 1.2.4",
        "<1.2.3, 1.2.2, 1.2.3",
        "^1.2, 1.9.9, 2.0.0",
        "^0.2.1, 0.2.9, 0.3.0",
        "^0.0.2, 0.0.2, 0.0.3",
        "~1.2.3, 1.2.9, 1.3.0",
        "~1, 1.9.9, 2.0.0",
        "*, 0.0.0-alpha, banana",
    )
    fun `ranges accept their members and reject nonmembers`(range: String, yes: String, no: String) {
        assertTrue(VersionRange.parse(range).matches(yes))
        assertFalse(VersionRange.parse(range).matches(no))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", ">=", "^01.2", "~one", ">=1.2.3.4", "<1.2.3-02", "1.0 ||"])
    fun `malformed ranges are rejected`(range: String) {
        assertNull(VersionRange.parseOrNull(range))
    }

    @Test fun `manifest handles required fields and defaults`() {
        val value = ThemeManifest.parse(json(manifest()))
        assertEquals("test.base@1.0.0", value.ref.toString())
        assertEquals(ThemeKind.BASE, value.kind)
        assertEquals(setOf(HostTarget.QQ, HostTarget.WECHAT), value.targets)
        assertEquals(1, value.minEngine)
        assertNull(value.versionCode)
    }

    @ParameterizedTest
    @ValueSource(strings = ["format", "id", "name", "version", "kind", "targets"])
    fun `manifest reports the exact required field`(field: String) {
        val input = JsonObject(json(manifest()) - field)
        val issues = IssueCollector()
        assertNull(ThemeManifest.parse(input, issues))
        assertTrue(issues.errors.any { it.location == "manifest.json:$field" })
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            format, 2
            format, 0
            format, 1.1
            format, '"1"'
            id, '"A.b"'
            id, '"ab"'
            id, '"a..b"'
            name, '{}'
            name, 1
            version, '"1.0"'
            kind, '"extension"'
            targets, '[]'
            targets, '["bad"]'
            versionCode, 0
            versionCode, 1.5
            minEngine, 0
            extends, '{}'
            extends, '{"id":"test.parent"}'
            extends, '{"id":"test.base","version":"*"}'
            extends, '{"id":"test.parent","version":"bad"}'
            cover, '"../cover.webp"'""",
    )
    fun `invalid manifest fields are diagnosed`(field: String, raw: String) {
        val input = JsonObject(json(manifest()) + (field to ThemeJson.parse(raw, field)))
        val issues = IssueCollector()
        ThemeManifest.parse(input, issues)
        assertTrue(issues.errors.any { it.location.startsWith("manifest.json:$field") }, issues.issues.toString())
    }

    @Test fun `sub requires extends and base is allowed to extend another base`() {
        assertFailsWith<ThemeFormatException> { ThemeManifest.parse(json(manifest(kind = "sub"))) }
        val base = ThemeManifest.parse(json(manifest(parent = "test.other", range = "^1.2", kind = "base")))
        assertEquals("test.other", base.extends?.id)
        assertTrue(base.extends!!.version.matches("1.3.0"))
    }

    @Test fun `localized fallback uses locale then English then insertion order`() {
        val text = LocalizedText(linkedMapOf("fr" to "Salut", "zh" to "中文", "zh-HK" to "繁體", "en" to "Hello"))
        assertEquals("繁體", text.get("zh_HK"))
        assertEquals("中文", text.get("zh-CN"))
        assertEquals("Hello", text.get("de"))
        assertEquals("Salut", LocalizedText(text.values - "en").get("de"))
        assertEquals("Plain", LocalizedText.of("Plain").get(null))
        assertEquals("Hello", LocalizedText(mapOf("zh-HK" to "繁體", "en" to "Hello")).get("zh-CN"))
    }

    @Test fun `versionCode takes priority when installed and incoming themes both provide it`() {
        val base = ThemeManifest.parse(json(manifest()))
        val tagged = base.copy(versionCode = 3)
        assertTrue(tagged.copy(versionCode = 4, version = SemVer.parse("0.1.0")).isNewerThan(tagged))
        assertFalse(tagged.copy(versionCode = 2, version = SemVer.parse("9.0.0")).isNewerThan(tagged))
        assertTrue(base.copy(version = SemVer.parse("2.0.0")).isNewerThan(tagged))
    }

    @Test fun `reserved and future engine versions have distinct diagnostics`() {
        val trusted = source(manifest("kmeext.base"))
        assertTrue(ThemeValidator().validate(trusted).errors.any { it.location == "manifest.json:id" })
        assertTrue(ThemeValidator(reservedIds = ReservedIdPolicy.WARN).validate(trusted).warnings.any { it.location.endsWith(":id") })
        assertTrue(ThemeValidator(reservedIds = ReservedIdPolicy.ALLOW).validate(trusted).isValid)
        val future = """${manifest().trimEnd().dropLast(1)},"minEngine":2}"""
        assertTrue(ThemeValidator().validate(source(future)).errors.any { it.location.endsWith(":minEngine") })
        assertTrue(ThemeValidator(engineVersion = 2).validate(source(future)).isValid)
    }

    @Test fun `optional manifest metadata is preserved with diagnostics for malformed optional fields`() {
        val input = json(manifest()).let { JsonObject(it + json("""
            {"author":{"name":"Kmeext","url":9},"description":{"en":"Desc"},"license":"Apache-2.0",
              "cover":"preview/cover.webp","versionCode":2,"tags":["glass",false],"extra":"x"}
        """)) }
        val issues = IssueCollector()
        val meta = assertNotNull(ThemeManifest.parse(input, issues))
        assertEquals("Kmeext", meta.author?.name)
        assertNull(meta.author?.url)
        assertEquals("Desc", meta.description("zh"))
        assertEquals("Apache-2.0", meta.license)
        assertEquals("preview/cover.webp", meta.cover)
        assertEquals(2L, meta.versionCode)
        assertEquals(listOf("glass"), meta.tags)
        assertEquals(setOf("author.url", "tags[1]", "extra"), issues.warnings.map { it.location.substringAfter(':') }.toSet())
    }

    @Test fun `merge handles array and scalar replacement, deletion, and forced object replacement`() {
        val a = json("""{"o":{"a":1,"b":2},"array":[1,2],"other":0,"layer":{"a":true},"keep":1}""")
        val b = json("""{"o":{"b":null,"c":3},"array":[3],"other":{"k":5},"layer":{"${'$'}replace":true,"b":true},"keep":null}""")
        val expected = json("""{"o":{"a":1,"c":3},"array":[3],"other":{"k":5},"layer":{"b":true}}""")
        assertEquals(expected, JsonMerge.merge(a, b))
        assertEquals(json("""{"x":3}"""), JsonMerge.merge(json("""{"x":{"y":1}}"""), json("""{"x":3}""")))
    }

    @Test fun `dark and app deletion markers apply only in the corresponding view`() {
        val a = json("""{"x":{"a":1,"b":2,"dark":{"b":null}},"apps":{"qq":{"x":{"a":null,"c":3}}}}""")
        val b = json("""{"x":{"c":4,"dark":{"d":5}},"apps":{"qq":{"x":{"d":6}}}}""")
        val merged = JsonMerge.merge(a, b)
        val qq = JsonMerge.applyApp(merged, HostTarget.QQ)
        val wx = JsonMerge.applyApp(merged, HostTarget.WECHAT)
        assertEquals(json("""{"x":{"b":2,"c":3,"d":6}}"""), JsonMerge.applyDark(qq, false))
        assertEquals(json("""{"x":{"c":3,"d":5}}"""), JsonMerge.applyDark(qq, true))
        assertEquals(json("""{"x":{"a":1,"b":2,"c":4}}"""), JsonMerge.applyDark(wx, false))
        assertEquals(json("""{"x":{"a":1,"c":4,"d":5}}"""), JsonMerge.applyDark(wx, true))
        assertNotNull(merged.getValue("x").jsonObject["dark"])
    }

    @Test fun `deferred replace works for app overlays and nested dark values`() {
        val body = json("""{"x":{"a":1,"b":2},"apps":{"qq":{"x":{"${'$'}replace":true,"c":3}}},"a":[{"v":1,"dark":{"v":2}}]}""")
        assertEquals(
            json("""{"x":{"c":3},"a":[{"v":2}]}"""),
            JsonMerge.applyDark(JsonMerge.applyApp(JsonMerge.normalize(body), HostTarget.QQ), true),
        )
    }
}
