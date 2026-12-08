package io.github.kazewwk.kmeext.theme

import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.VisualState
import io.github.kazewwk.kmeext.theme.source.DirectoryThemeSource
import io.github.kazewwk.kmeext.theme.source.RandomAccessInput
import io.github.kazewwk.kmeext.theme.source.ThemeSource
import io.github.kazewwk.kmeext.theme.source.ZipArchive
import io.github.kazewwk.kmeext.theme.source.ZipLimits
import io.github.kazewwk.kmeext.theme.source.ZipThemeSource
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.TimeZone
import javax.imageio.ImageIO
import kotlin.test.*

class ZipBundleTest {
    @TempDir lateinit var temp: Path

    @ParameterizedTest
    @ValueSource(strings = ["../theme.json", "assets/../../one", "/assets/img.png", "assets//x.png", "assets\\x.png", "assets/樱.png", "assets/x?.png", "assets/a..b.png", "C:/assets/p.png", "assets/./p.png"])
    fun `ZIP rejects illegal paths and reports the entry`(name: String) {
        val problem = assertFailsWith<ThemeFormatException> {
            ZipThemeSource.open(makeZip(name to byteArrayOf(1)))
        }
        assertEquals(name, problem.entry)
        assertContains(problem.reason, if ("樱" in name) "ASCII" else "路径")
    }

    @Test
    fun legacyThemeIdExportsAsCanonicalId() {
        val directory = temp.resolve("legacy").also { Files.createDirectory(it) }
        Files.writeString(directory.resolve("manifest.json"), """
            {"format":1,"id":"velum.example.base","name":"Legacy base","version":"1.0.0",
             "kind":"base","targets":["qq"]}
        """.trimIndent())
        Files.writeString(directory.resolve("theme.json"), "{}")
        val archive = temp.resolve("base.kxtheme")
        ThemeExporter.pack(directory, archive)
        ThemeSource.open(archive).use { source ->
            val manifest = ThemeJson.parseObject(source.read(LoadedTheme.MANIFEST), LoadedTheme.MANIFEST)
            assertEquals("kmeext.example.base", manifest.getValue("id").asString)
        }
    }

    @Test fun `ZIP accepts legal paths and standard deflate descriptors`() {
        val data = "original bytes".toByteArray()
        ZipThemeSource.open(makeZip("assets/" to byteArrayOf(), "assets/a-b_1.9.png" to data)).use {
            assertEquals(listOf("assets/a-b_1.9.png"), it.list())
            assertContentEquals(data, it.read("assets/a-b_1.9.png"))
            assertFalse(it.exists("assets/"))
        }
    }

    @Test fun `ZIP counts the entry limit on both sides of the boundary`() {
        val entries = Array(4097) { "assets/file-$it" to byteArrayOf() }
        ZipThemeSource.open(makeZip(*entries.copyOfRange(0, 4096), stored = true)).use { assertEquals(4096, it.list().size) }
        val problem = assertFailsWith<ThemeFormatException> {
            ZipThemeSource.open(makeZip(*entries, stored = true), "many.kxtheme")
        }
        assertEquals("many.kxtheme", problem.entry)
        assertContains(problem.reason, "4096")
    }

    @Test fun `ZIP rejects a compression ratio above 100 using actual output length`() {
        val lowRatio = ByteArray(4096) { (it % 251).toByte() }
        ZipThemeSource.open(makeZip("assets/data" to lowRatio)).use { assertContentEquals(lowRatio, it.read("assets/data")) }
        val failed = assertFailsWith<ThemeFormatException> {
            ZipThemeSource.open(makeZip("assets/data" to ByteArray(100_000)))
        }
        assertContains(failed.reason, "压缩比")
        assertEquals("assets/data", failed.entry)
    }

    @Test fun `ZIP enforces actual single-entry length despite a smaller size in the central directory`() {
        val limits = ZipLimits(maxEntryBytes = 128)
        val allowed = ByteArray(128) { it.toByte() }
        ZipThemeSource.open(makeZip("a.dat" to allowed), limits = limits).use { assertContentEquals(allowed, it.read("a.dat")) }
        val zip = makeZip("a.dat" to ByteArray(129) { it.toByte() })
        val central = zip.indices.first { i ->
            i + 3 < zip.size && zip.sliceArray(i..i + 3).contentEquals(byteArrayOf(0x50, 0x4b, 0x01, 0x02))
        }
        zip[central + 24] = 1
        val error = assertFailsWith<ThemeFormatException> { ZipThemeSource.open(zip, limits = limits) }
        assertContains(error.reason, "解压后超过")
        assertEquals("a.dat", error.entry)
    }

    @Test fun `ZIP read verifies output before allocating for a false huge declaration`() {
        val zip = makeZip("tiny.dat" to byteArrayOf(42))
        val directory = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN)
        val central = directory.getInt(zip.size - 22 + 16)
        directory.putInt(central + 24, Int.MAX_VALUE)
        ZipArchive.open(RandomAccessInput.of(zip), ZipLimits(maxEntryBytes = Int.MAX_VALUE.toLong())).use { archive ->
            val error = assertFailsWith<ThemeFormatException> { archive.read(archive.entries.single()) }
            assertContains(error.reason, "实际解压大小 1")
        }
    }

    @Test fun `ZIP rejects the entry that exceeds actual combined output budget`() {
        val bytes = ByteArray(64) { it.toByte() }
        val zip = makeZip("a.dat" to bytes, "b.dat" to bytes)
        ZipThemeSource.open(zip, limits = ZipLimits(maxTotalBytes = 128)).use { assertEquals(2, it.list().size) }
        val error = assertFailsWith<ThemeFormatException> {
            ZipThemeSource.open(zip, limits = ZipLimits(maxTotalBytes = 127))
        }
        assertContains(error.reason, "整个包")
        assertEquals("b.dat", error.entry)
    }

    @Test fun `ZIP counts JSON bytes and validates UTF-8 before use`() {
        val exact = ("0" + " ".repeat(ThemeJson.MAX_JSON_BYTES - 1)).toByteArray()
        ZipThemeSource.open(makeZip("theme.json" to exact, stored = true)).use {
            assertEquals(ThemeJson.MAX_JSON_BYTES.toLong(), it.size("theme.json"))
        }
        val tooLarge = assertFailsWith<ThemeFormatException> {
            ZipThemeSource.open(makeZip("theme.json" to (exact + 32.toByte()), stored = true))
        }
        assertContains(tooLarge.reason, "1 MiB")
        val invalid = assertFailsWith<ThemeFormatException> {
            ZipThemeSource.open(makeZip("assets/extra.json" to byteArrayOf(0xc1.toByte())))
        }
        assertEquals("assets/extra.json", invalid.entry)
        assertContains(invalid.reason, "UTF-8")
    }

    @Test fun `ZIP enforces CRC and local-header names`() {
        val zip = makeZip("assets/a" to byteArrayOf(5, 6, 7), stored = true)
        val offset = ZipArchive.open(RandomAccessInput.of(zip)).use { it.entry("assets/a")!!.dataOffset.toInt() }
        val crc = zip.copyOf().apply { this[offset] = 42 }
        val name = zip.copyOf().apply { this[30] = 'b'.code.toByte() }
        assertContains(assertFailsWith<ThemeFormatException> { ZipThemeSource.open(crc) }.reason, "CRC")
        assertContains(assertFailsWith<ThemeFormatException> { ZipThemeSource.open(name) }.reason, "条目名")
    }

    @Test fun `directory source blocks symlinks inside an otherwise valid path`() {
        val dir = Files.createDirectory(temp.resolve("theme"))
        val outside = Files.createDirectory(temp.resolve("outside"))
        Files.writeString(outside.resolve("x"), "outside")
        Files.createSymbolicLink(dir.resolve("indirect"), outside)
        Files.writeString(dir.resolve("local"), "inside")
        DirectoryThemeSource(dir).use { source ->
            assertEquals(listOf("local"), source.list())
            assertContentEquals("inside".toByteArray(), source.read("local"))
            assertFalse(source.exists("indirect/x"))
            assertFailsWith<ThemeFormatException> { source.read("indirect/x") }
            assertFailsWith<ThemeFormatException> { source.read("../outside/x") }
        }
    }

    @Test fun `export is reproducible, ordered, timezone independent, and round-trippable`() {
        val dir = Files.createDirectory(temp.resolve("theme"))
        Files.writeString(dir.resolve("manifest.json"), manifest())
        Files.writeString(dir.resolve("theme.json"), "{ // comment\n \"components\": {}, }")
        Files.createDirectories(dir.resolve("assets"))
        Files.write(dir.resolve("assets/z"), byteArrayOf(7))
        Files.write(dir.resolve("assets/A"), byteArrayOf(12))
        val out = temp.resolve("one.kxtheme")
        val other = temp.resolve("two.kxtheme")
        val oldZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            ThemeExporter.pack(dir, out)
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            ThemeExporter.pack(dir, other)
        } finally {
            TimeZone.setDefault(oldZone)
        }
        assertContentEquals(Files.readAllBytes(out), Files.readAllBytes(other))
        ZipArchive.open(RandomAccessInput.of(out)).use { zip ->
            assertEquals(listOf("assets/A", "assets/z", "manifest.json", "theme.json"), zip.entries.map { it.name })
        }
        ZipThemeSource.open(out).use { source ->
            assertFalse(source.read("theme.json").decodeToString().contains("comment"))
            assertEquals(json("""{"components":{}}"""), LoadedTheme.load(source).theme)
        }
    }

    @Test fun `failed export keeps the previous output`() {
        val dir = Files.createDirectory(temp.resolve("invalid"))
        Files.writeString(dir.resolve("manifest.json"), manifest())
        Files.writeString(dir.resolve("theme.json"), "{}")
        Files.writeString(dir.resolve("bad name"), "a bad file")
        val output = temp.resolve("existing.kxtheme")
        Files.writeString(output, "previous")
        assertFailsWith<ThemeFormatException> { ThemeExporter.pack(dir, output) }
        assertEquals("previous", Files.readString(output))
    }

    @Test fun `bundle round trip deduplicates, preserves dimensions and exposes byte offsets`() {
        val png = Files.readAllBytes(Path.of(System.getProperty("kmeext.root"), "themes/kmeext.base.glass/assets/deco/light.png"))
        val loaded = theme(style = """
            {"icons":{"tab.message":{"hd":"assets/one.png","qhd":"assets/kmeer/two.png"}},
             "surfaces":{"main":{"background":"assets/one.png"}}}
        """, assets = mapOf("assets/one.png" to png, "assets/kmeer/two.png" to png, "assets/unused.png" to byteArrayOf(2)))
        val resolved = ThemeResolver(InMemoryThemeRepository()).resolve(loaded)
        val out = temp.resolve("test.kxbundle")
        BundleWriter.write(resolved, out, HostTarget.QQ, Instant.EPOCH, bundleVersion = 42)
        BundleReader.open(out, verify = true).use { bundle ->
            assertEquals(42L, bundle.bundleVersion)
            assertEquals(Instant.EPOCH, bundle.generatedAt)
            assertEquals(listOf(loaded.ref), bundle.sources)
            assertEquals(setOf(HostTarget.QQ), bundle.targets)
            val asset = bundle.assets.values.single()
            assertEquals(256, asset.entry.width)
            assertEquals(64, asset.entry.height)
            assertEquals("image/png", asset.entry.mediaType)
            assertTrue(asset.entry.kmeerArtwork)
            assertEquals(png.size.toLong(), asset.length)
            RandomAccessFile(out.toFile(), "r").use { file ->
                file.seek(asset.offset)
                val actual = ByteArray(asset.length.toInt())
                file.readFully(actual)
                assertContentEquals(png, actual)
            }
            assertContentEquals(png, bundle.readAsset(asset.path, verify = true))
            val icon = assertIs<IconSpec.Image>(bundle.view(HostTarget.QQ).model.icons["tab.message"])
            assertEquals(asset.path, icon.src.hd)
            assertEquals(asset.path, icon.src.qhd)
            assertFailsWith<ThemeFormatException> { bundle.view(HostTarget.WECHAT) }
        }
    }

    @Test fun `bundle validates SHA-256 beyond ZIP CRC and rejects compressed assets`() {
        val hash = "0".repeat(64)
        val path = "a/$hash.png"
        val metadata = arrayOf(
            "resolved.json" to """{"bundleVersion":1,"generatedAt":"1970-01-01T00:00:00Z","sources":["test.theme@1.0.0"],
                 "views":{"qq":{"light":{},"dark":{}}}}""".toByteArray(),
            "rules.json" to """{"rules":[]}""".toByteArray(),
            "index.json" to """{"assets":[{"path":"$path","size":2,"sha256":"$hash","mediaType":"image/png","width":null,"height":null}]}""".toByteArray(),
            path to byteArrayOf(4, 6),
        )
        BundleReader.open(RandomAccessInput.of(makeZip(*metadata, stored = true))).use {
            assertEquals(2L, it.assets.getValue(path).length)
            val invalid = assertFailsWith<ThemeFormatException> { it.verify() }
            assertContains(invalid.reason, "SHA-256")
            assertEquals(path, invalid.entry)
        }
        val compressed = assertFailsWith<ThemeFormatException> {
            BundleReader.open(RandomAccessInput.of(makeZip(*metadata)))
        }
        assertEquals(path, compressed.entry)
        assertContains(compressed.reason, "STORED")
    }

    @Test fun `bundle runtime retains expanded rule variants and user asset offsets`() {
        val style = """{"tokens":{"color":{"text":"#123"},"dark":{"color":{"text":"#ABC"}}},
             "surfaces":{"chat":{"perConversation":true}}}"""
        val rules = """{"rules":[{"app":"qq","surface":"chat","match":{"tag":"top"},
            "apply":{"textColor":"@color/text","alpha":0.9,"dark":{"alpha":0.7}}}]}"""
        val base = theme(style = style, rules = rules)
        val profile = MixProfile("P", base.id, perConversation = json("""{"qq:1":{"background":"user-assets/one.png"}}"""))
        val userBytes = byteArrayOf(3, 7, 8)
        val users = io.github.kazewwk.kmeext.theme.source.MemoryThemeSource(mapOf("user-assets/one.png" to userBytes))
        val resolved = ThemeResolver(InMemoryThemeRepository(listOf(base))).resolve(profile, users)
        val out = temp.resolve("private.kxbundle")
        BundleWriter.write(resolved, out)
        BundleReader.open(out, verify = true).use { bundle ->
            val light = bundle.view(HostTarget.QQ)
            val dark = bundle.view(HostTarget.QQ, true)
            assertEquals(JsonPrimitive("#123"), light.rules.single().apply["textColor"])
            assertEquals(JsonPrimitive("#ABC"), dark.rules.single().apply["textColor"])
            assertEquals(JsonPrimitive(0.7), dark.rules.single().apply["alpha"])
            val key = assertIs<Background.Image>(dark.conversation("qq:1").background).src.normal!!.select(720)!!
            assertContentEquals(userBytes, bundle.readAsset(key))
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["kmeext.base.glass", "kmeext.sub.sakura"])
    fun `both examples validate then bundle and match their original assets`(id: String) {
        val themes = Path.of(System.getProperty("kmeext.root"), "themes")
        val base = LoadedTheme.load(themes.resolve("kmeext.base.glass"))
        val leaf = LoadedTheme.load(themes.resolve(id))
        base.source.use {
            leaf.source.use {
                val repo = InMemoryThemeRepository(listOf(base, leaf))
                val validated = ThemeValidator(repo, ReservedIdPolicy.ALLOW).validate(leaf.source)
                assertTrue(validated.isValid, validated.issues.toString())
                assertTrue(validated.warnings.none { it.location.endsWith(".apply.font") }, validated.warnings.toString())
                val resolved = ThemeResolver(repo).resolve(leaf)
                val out = temp.resolve("$id.kxbundle")
                BundleWriter.write(resolved, out)
                BundleReader.open(out, verify = true).use { bundle ->
                    assertEquals(resolved.sources, bundle.sources)
                    for (app in HostTarget.entries) for (dark in listOf(false, true)) {
                        val expected = resolved.view(app, dark).model
                        val view = bundle.view(app, dark)
                        val actual = view.model
                        assertEquals(expected.color("primary"), actual.color("primary"))
                        assertEquals(expected.layout, actual.layout)
                        assertEquals(expected.icons.keys, actual.icons.keys)
                        fun iconPath(key: String, state: VisualState = VisualState.NORMAL): String =
                            assertIs<IconSpec.Image>(actual.icons.getValue(key).forState(state)).src.select(1280)!!
                        fun image(path: String) = ImageIO.read(ByteArrayInputStream(bundle.readAsset(path)))
                        val avatarPath = actual.components.avatar!!.frame!!.normal!!.select(1280)!!
                        val avatarKeys = setOf("titleBar.avatarFrame", "drawer.avatarFrame", "settings.avatarFrame")
                        assertAll("$id $app dark=$dark",
                            {
                                for (key in actual.icons.keys - avatarKeys) {
                                    val png = image(iconPath(key))
                                    assertEquals(96 to 96, png.width to png.height, key)
                                }
                            },
                            {
                                val plus = image(iconPath("input.more"))
                                assertEquals(96 to 96, plus.width to plus.height)
                                for ((x, y) in listOf(48 to 48, 27 to 48, 48 to 27)) {
                                    assertEquals(255, plus.getRGB(x, y) ushr 24, "More must have plus arms")
                                }
                                assertEquals(0, plus.getRGB(27, 27) ushr 24)
                            },
                            {
                                val tabs = actual.components.tabBar!!.icons
                                val selectedPaths = tabs.values.map { it.selected!!.select(1280)!! }
                                assertEquals(6, selectedPaths.distinct().size)
                                for ((tab, refs) in tabs) {
                                    val normal = refs.normal!!.select(1280)!!
                                    val selected = refs.selected!!.select(1280)!!
                                    assertNotEquals(normal, selected, "Selected tab uses an accent color")
                                    assertEquals(normal, iconPath("tab.${tab.key}"))
                                    assertEquals(selected, iconPath("tab.${tab.key}", VisualState.SELECTED))
                                    val outline = image(normal)
                                    val accent = image(selected)
                                    for (y in 0 until 96) for (x in 0 until 96) {
                                        assertEquals(outline.getRGB(x, y) ushr 24, accent.getRGB(x, y) ushr 24)
                                    }
                                }
                            },
                            {
                                val enabled = image(iconPath("input.send"))
                                val disabled = image(iconPath("input.send", VisualState.DISABLED))
                                assertEquals(96 to 96, disabled.width to disabled.height)
                                for (y in 0 until 96) for (x in 0 until 96) {
                                    assertEquals(enabled.getRGB(x, y) ushr 24, disabled.getRGB(x, y) ushr 24)
                                }
                            },
                            {
                                val frame = image(avatarPath)
                                assertEquals(384 to 384, frame.width to frame.height)
                                assertEquals(0, frame.getRGB(192, 192) ushr 24, "transparent avatar opening")
                                assertEquals(255, frame.getRGB(192, 24) ushr 24, "opaque ring")
                                assertTrue((0 until 45).any { (frame.getRGB(192, it) ushr 24) in 1..254 })
                                for (key in avatarKeys) assertEquals(avatarPath, iconPath(key))
                            },
                            {
                                assertNull(actual.tokens.font, "Readable text uses the host typeface")
                                assertTrue(view.rules.none { "font" in it.apply })
                                assertTrue(bundle.assets.keys.none { it.endsWith(".ttf") || it.endsWith(".otf") })
                            },
                        )
                        val state = VisualState.PRESSED
                        val original = expected.components.bubble!!.self!!.imageFor(state)!!.select(720)!!
                        val packed = actual.components.bubble!!.self!!.imageFor(state)!!.select(720)!!
                        assertContentEquals(resolved.asset(original)!!.read(), bundle.readAsset(packed))
                    }
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["kmeext.base.glass", "kmeext.sub.sakura"])
    fun `page and parallax artwork use their declared light and dark sources on both hosts`(id: String) {
        val themes = Path.of(System.getProperty("kmeext.root"), "themes")
        val base = LoadedTheme.load(themes.resolve("kmeext.base.glass"))
        val leaf = LoadedTheme.load(themes.resolve(id))
        base.source.use {
            leaf.source.use {
                val resolved = ThemeResolver(InMemoryThemeRepository(listOf(base, leaf))).resolve(leaf)
                val path = temp.resolve("$id-wallpapers.kxbundle")
                BundleWriter.write(resolved, path)
                BundleReader.open(path, verify = true).use { bundle ->
                    for (app in HostTarget.entries) for (dark in listOf(false, true)) {
                        val mode = if (dark) "dark" else "light"
                        val source = resolved.view(app, dark).model
                        val runtime = bundle.view(app, dark).model
                        fun assertAsset(original: String, packed: String, expected: LoadedTheme, path: String) {
                            assertEquals("${expected.id}:$path", original, "$id $app $mode")
                            assertContentEquals(expected.source.read(path), bundle.readAsset(packed), "$id $app $mode $path")
                        }

                        val paths = listOf("assets/deco/$mode.png", "assets/fx/prism-wallpaper-$mode.png")
                        val sourceLayers = assertNotNull(source.effects.liveWallpaper).layers
                        val runtimeLayers = assertNotNull(runtime.effects.liveWallpaper).layers
                        assertEquals(paths.size, sourceLayers.size)
                        assertEquals(paths.size, runtimeLayers.size)
                        for (index in paths.indices) {
                            assertAsset(sourceLayers[index].src.normal!!.select(1080)!!,
                                runtimeLayers[index].src.normal!!.select(1080)!!, base, paths[index])
                        }

                        val pages = listOf("global", "main", "chat", "drawer", "splash")
                        for (page in pages) {
                            val original = source.surface(page).background
                            val packed = runtime.surface(page).background
                            val sakuraBloom = id == "kmeext.sub.sakura" && page == "chat"
                            if (sakuraBloom) {
                                assertEquals(false, runtime.surface(page).liveWallpaper)
                                assertEquals(0f, runtime.surface(page).dim)
                            }
                            if (id == "kmeext.sub.sakura" && page == "main") {
                                assertIs<Background.Gradient>(original)
                                assertIs<Background.Gradient>(packed)
                                continue
                            }
                            fun image(background: Background?): Background.Image = when {
                                sakuraBloom -> {
                                    val layers = assertIs<Background.Layers>(background).layers
                                    assertEquals(2, layers.size)
                                    val gradient = assertIs<Background.Gradient>(layers[0])
                                    val stops = if (dark) listOf("#FF2C1E37", "#FF3B2B4B") else listOf("#FFF7DCE8", "#FFE2DBF8")
                                    assertEquals(stops, gradient.stops.map { it.color.normal?.toHex() })
                                    assertIs<Background.Image>(layers[1]).also { assertEquals(if (dark) 0.52f else 0f, it.dim) }
                                }
                                page == "main" -> {
                                    val layers = assertIs<Background.Layers>(background).layers
                                    assertEquals(2, layers.size)
                                    assertIs<Background.Gradient>(layers[1])
                                    assertIs<Background.Image>(layers[0])
                                }
                                else -> assertIs<Background.Image>(background)
                            }

                            val originalAsset = image(original).src.normal!!
                            val packedAsset = image(packed).src.normal!!
                            for ((edge, tier) in listOf(720 to "hd", 1080 to "fhd", 1440 to "qhd")) {
                                val assetPath = if (sakuraBloom) "assets/bg/bloom.png" else "assets/bg/$mode-$tier.png"
                                assertAsset(originalAsset.select(edge)!!, packedAsset.select(edge)!!,
                                    if (sakuraBloom) leaf else base, assetPath)
                            }
                        }
                        assertIs<Background.Color>(runtime.surface("profile").background)
                    }
                }
            }
        }
    }

    @Test fun `CLI validates, packs and bundles paths and reports offsets`() {
        val dir = Files.createDirectory(temp.resolve("test.cli"))
        Files.writeString(dir.resolve("manifest.json"), manifest("test.cli"))
        Files.writeString(dir.resolve("theme.json"), """{"surfaces":{"main":{"background":"assets/a.png"}}}""")
        Files.createDirectories(dir.resolve("assets"))
        Files.write(dir.resolve("assets/a.png"), byteArrayOf(2))
        val stdout = ByteArrayOutputStream()
        val stream = PrintStream(stdout, true, Charsets.UTF_8)
        val packagePath = temp.resolve("cli.kxtheme")
        val bundlePath = temp.resolve("cli.kxbundle")
        fun run(vararg args: String) = ThemeCli.run(args.toList(), stream, stream)
        assertEquals(0, run("validate", dir.toString()))
        assertEquals(0, run("pack", dir.toString(), packagePath.toString()))
        assertEquals(0, run("bundle", "--theme", packagePath.toString(), "--out", bundlePath.toString(), "--app", "wechat"))
        assertEquals(2, run("bundle", "--theme"))
        assertContains(stdout.toString(Charsets.UTF_8), "偏移")
        assertContains(stdout.toString(Charsets.UTF_8), "0 错误")
        assertTrue(Files.isRegularFile(bundlePath))
    }
    @Test fun `literal path-like labels and keywords survive while genuine assets are rewritten`() {
        val loaded = theme(style = """
            {"components":{"inputField":{"hintText":{"en":"assets/no-image-here.png"}},
                           "listItem":{"tag":{"text":"assets/panel.png"}}},
             "surfaces":{"chat":{"special":[{"keywords":["assets/match"],"background":"assets/panel.png"}]}}}
        """, assets = mapOf("assets/panel.png" to byteArrayOf(8)))
        val resolved = ThemeResolver(InMemoryThemeRepository()).resolve(loaded)
        assertTrue(resolved.issues.isEmpty(), resolved.issues.toString())
        val output = temp.resolve("labels.kxbundle")
        BundleWriter.write(resolved, output)
        BundleReader.open(output, verify = true).use { bundle ->
            val view = bundle.view(HostTarget.QQ).model
            assertEquals("assets/no-image-here.png", view.components.inputField?.hintText?.get("en"))
            assertEquals("assets/panel.png", view.components.listItem?.tag?.text?.get("en"))
            assertEquals(listOf("assets/match"), view.surface("chat").special.single().keywords)
        }
    }

    @Test fun `MP4 and WebM media dimensions come from container headers`() {
        fun atom(type: String, bytes: ByteArray): ByteArray =
            java.nio.ByteBuffer.allocate(8 + bytes.size).putInt(8 + bytes.size).put(type.toByteArray()).put(bytes).array()
        val tkhd = java.nio.ByteBuffer.allocate(84).putInt(76, 640 shl 16).putInt(80, 480 shl 16).array()
        assertEquals(640 to 480, AssetMetadata.dimensions("mp4", atom("moov", atom("trak", atom("tkhd", tkhd)))))
        assertNull(AssetMetadata.dimensions("mp4", atom("moov", atom("trak", atom("tkhd", tkhd.copyOf(40))))))
        fun element(id: String, bytes: ByteArray): ByteArray =
            id.chunked(2).map { it.toInt(16).toByte() }.toByteArray() + (0x80 or bytes.size).toByte() + bytes
        val dims = element("b0", byteArrayOf(5, 0)) + element("ba", byteArrayOf(2, -48))
        val webm = element("18538067", element("1654ae6b", element("ae", element("e0", dims))))
        assertEquals(1280 to 720, AssetMetadata.dimensions("webm", webm))
        assertNull(AssetMetadata.dimensions("webm", webm.copyOf(webm.size - 1)))
    }

}
