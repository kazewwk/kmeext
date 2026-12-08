package io.github.kazewwk.kmeext.adapter.qq

import android.app.Application
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import io.github.kazewwk.kmeext.visuallint.Frame
import io.github.kazewwk.kmeext.visuallint.VisualNinePatchShadow
import io.github.kazewwk.kmeext.visuallint.VisualReport
import io.github.kazewwk.kmeext.visuallint.referenceBubbleEdges
import io.github.kazewwk.kmeext.visuallint.withoutFrameworkAnimations
import io.github.kazewwk.kmeext.visuallint.withPressureFont
import android.widget.ImageView
import android.widget.TextView
import com.tencent.mobileqq.activity.SplashActivity
import io.github.kazewwk.kmeext.engine.AdaptationCache
import io.github.kazewwk.kmeext.engine.AdaptationIdentity
import io.github.kazewwk.kmeext.engine.ConfigSource
import io.github.kazewwk.kmeext.engine.Engine
import io.github.kazewwk.kmeext.engine.EngineContext
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.engine.FinderMatches
import io.github.kazewwk.kmeext.engine.FinderResults
import io.github.kazewwk.kmeext.engine.FinderSpec
import io.github.kazewwk.kmeext.engine.HookBackend
import io.github.kazewwk.kmeext.engine.HookCall
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.HostAdapter
import io.github.kazewwk.kmeext.engine.PageAvatarSource
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import io.github.kazewwk.kmeext.render.KmeerBubbleEdges
import io.github.kazewwk.kmeext.render.ParticleLayerView
import io.github.kazewwk.kmeext.render.RenderQuality
import io.github.kazewwk.kmeext.render.RenderSettings
import io.github.kazewwk.kmeext.render.RenderThreads
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ResolvedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.VisualState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = QqLiveChatTest.QqApplication::class, qualifiers = "w411dp-h891dp-xxhdpi",
    shadows = [QqBenchFileDescriptor::class, VisualNinePatchShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QqRenderBenchTest {
    @get:Rule val temp = TemporaryFolder()

    private val themes = generateSequence(File(".").canonicalFile) { it.parentFile }
        .map { it.resolve("themes") }.first(File::isDirectory)
    private val phase = System.getProperty("kmeext.qq.shotPhase")
    private val suffix = System.getProperty("kmeext.qq.shotSuffix").orEmpty()
    private val bases = listOf("amai", "breeze", "hana", "ocha", "rrine", "scarlet", "usagi")
    private val homeScreens = listOf("home", "contacts", "discover", "channel")
    private val allScreens = homeScreens + listOf("home-refresh", "home-half", "home-open", "chat-disabled", "chat-enabled", "drawer")

    private data class ShotTheme(val label: String, val name: String, val theme: ResolvedTheme, val stress: ResolvedTheme)

    private fun resolvedShot(label: String, theme: LoadedTheme, all: List<LoadedTheme>, resolver: ThemeResolver): ShotTheme {
        val fontTheme = theme.withPressureFont()
        val stressed = ThemeResolver(InMemoryThemeRepository(all.filterNot { it.id == theme.id } + fontTheme)).resolve(fontTheme)
        return ShotTheme(label, theme.manifest.name.get(), resolver.resolve(theme), stressed)
    }

    @Test fun captureBuiltInsAndKmeextExamples() {
        assumeTrue("Run with -PqqShotPhase=before or after", phase != null)
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            capture(loaded.map { resolvedShot(it.id.substringAfterLast('.'), it, loaded, resolver) })
        }
    }

    @Test fun captureReleaseVariants() {
        val prepared = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)
        assumeTrue("Set KMEEXT_KMEER_SAMPLES and -PqqShotPhase to capture release samples", phase != null && prepared != null)
        withThemes { loaded ->
            val candidates = listOf("hana", "scarlet").flatMap { module ->
                checkNotNull(prepared).resolve(module).listFiles(File::isDirectory).orEmpty().map { LoadedTheme.load(it.toPath()) }
            }
            try {
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + candidates))
                capture(candidates.map { theme ->
                    val original = theme.manifest.name.get()
                    val label = if ("初音" in original) {
                        if ("无漂浮" in original) "miku-static" else "miku-floating"
                    } else {
                        val variant = Regex("动态([123])").find(original)?.groupValues?.get(1)
                        if (variant == null) "marisa-static" else if (suffix in setOf("r2", "r3", "dark")) "marisa-dynamic$variant" else "marisa-motion$variant"
                    }
                    resolvedShot(label, theme, loaded + candidates, resolver)
                }, local = true)
            } finally { candidates.forEach { it.source.close() } }
        }
    }

    @Test fun mikuSearchBarAndListKeepTheirGeometryInDarkMode() {
        val folder = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)?.resolve("hana")
        assumeTrue("Set KMEEXT_KMEER_SAMPLES to exercise Miku layout", folder != null)
        withThemes { loaded ->
            val samples = checkNotNull(folder).listFiles(File::isDirectory).orEmpty().map { LoadedTheme.load(it.toPath()) }
            try {
                val miku = samples.single { "无漂浮" in it.manifest.name.get() }
                val theme = ThemeResolver(InMemoryThemeRepository(loaded + samples)).resolve(miku)
                fun geometry(dark: Boolean): List<Int> {
                    RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                    Host(temp.newFolder(), theme).use { host ->
                        val fixture = host.show("home", dark)
                        host.awaitArtwork()
                        val signals = QqViewSignals(host.activity)
                        val search = checkNotNull(signals.homeSearch)
                        val list = checkNotNull(fixture.list)
                        val searchPosition = IntArray(2).also(search::getLocationInWindow)
                        return listOf(searchPosition[1], search.height, list.paddingTop, list.height)
                    }
                }
                assertEquals(geometry(false), geometry(true))
            } finally { samples.forEach { it.source.close() } }
        }
    }

    @Test fun rrineChannelLabelsUseTheDarkPanelAndStayReadable() = withThemes { loaded ->
        RuntimeEnvironment.setQualifiers("+night")
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.rrine")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("channel", true)
            host.awaitArtwork()
            val channel = checkNotNull(QqViewSignals(host.activity).channelRoot)
            val panel = (channel.background as android.graphics.drawable.GradientDrawable).color!!.defaultColor
            assertEquals(theme.view(HostTarget.QQ, true).model.color("surface")?.argb, panel)
            val decor = host.activity.window.decorView
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                decor.draw(Canvas(bitmap))
                val location = IntArray(2)
                for (label in channel.tree().filterIsInstance<android.widget.TextView>()) {
                    label.getLocationInWindow(location)
                    val bg = bitmap.getPixel(location[0] - fixture.dp(3), location[1] + label.height / 2)
                    val contrast = ColorContrast.ratio(ThemeColor(label.currentTextColor), ThemeColor(bg))
                    assertTrue("${label.text}: $contrast:1", contrast >= 4.5)
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test fun mikuNinePatchesKeepEveryMessageLineVisible() {
        val folder = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)?.resolve("hana")
        assumeTrue("Set KMEEXT_KMEER_SAMPLES to exercise the Miku NinePatch", folder != null)
        withThemes { loaded ->
            val samples = checkNotNull(folder).listFiles(File::isDirectory).orEmpty().map { LoadedTheme.load(it.toPath()) }
            try {
                val miku = samples.single { "无漂浮" in it.manifest.name.get() }
                val theme = ThemeResolver(InMemoryThemeRepository(loaded + samples)).resolve(miku)
                // Give the static bench the same viewport in Android metrics and in its layout.
                RuntimeEnvironment.setQualifiers("w411dp-h1040dp-notnight-xxhdpi")
                Host(temp.root, theme, heightDp = 1040).use { host ->
                    val chat = host.show("chat-enabled", false)
                    val first = chat.messages.first().bubble
                    val nativePadding = chat.dp(9)
                    assertTrue(first.paddingLeft >= nativePadding)
                    assertTrue(first.paddingTop >= nativePadding)
                    assertTrue(first.paddingRight >= nativePadding)
                    assertTrue(first.paddingBottom >= nativePadding)
                    for (message in chat.messages) {
                        val text = message.text
                        val layout = checkNotNull(text.layout)
                        val required = text.compoundPaddingTop + layout.height + text.compoundPaddingBottom
                        assertTrue("${text.text} is taller than the available bubble content",
                            message.bubble.height - message.bubble.paddingTop - message.bubble.paddingBottom >= required)
                        val visible = android.graphics.Rect()
                        assertTrue("${text.text} has no visible area (row ${message.row.top}…${message.row.bottom})",
                            text.getLocalVisibleRect(visible))
                        assertTrue("${text.text}: needs ${required}px but only ${visible.height()}px are visible",
                            visible.top == 0 && visible.bottom == text.height && visible.height() >= required)
                    }
                    val icons = checkNotNull(chat.shortcuts).tree().filterIsInstance<android.widget.ImageView>().toList()
                    assertEquals(6, icons.size)
                    for (icon in icons) {
                        assertTrue("${icon.contentDescription} needs either the readable theme glyph or the original glyph",
                            icon.drawable is QqGlyphDrawable || icon.drawable.javaClass.simpleName == "FixtureGlyph")
                        assertTrue(icon.visibleOnScreen())
                    }
                    assertTrue("chat_edit_bg must span the editor and send control",
                        chat.composer?.background is android.graphics.drawable.LayerDrawable)
                }
            } finally { samples.forEach { it.source.close() } }
        }
    }

    @Test fun kmeerBubbleArtworkMatchesSixVariantsAndSevenBases() {
        val folder = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)
        val sourceDir = System.getProperty("kmeext.qq.referenceDir")?.let(::File)
        assumeTrue("Set KMEEXT_KMEER_SAMPLES and -PqqKmeerReferenceDir", folder != null && sourceDir != null)
        val references = KmeerReferenceAssets(checkNotNull(sourceDir))
        withThemes { loaded ->
            val builtIns = loaded.filter { it.id.startsWith("kmeer.compat.") }
            val variants = bases.flatMap { module ->
                checkNotNull(folder).resolve(module).listFiles(File::isDirectory).orEmpty().map {
                    module to LoadedTheme.load(it.toPath())
                }
            }
            try {
                assertEquals(7, builtIns.size)
                assertEquals(6, variants.size)
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + variants.map { it.second }))
                RuntimeEnvironment.setQualifiers("+notnight")
                Host(temp.root, resolver.resolve(builtIns.first())).use { host ->
                    for ((module, item) in builtIns.map { it.id.substringAfterLast('.') to it } + variants) {
                        val theme = resolver.resolve(item)
                        val name = item.manifest.name.get()
                        host.publish(theme)
                        val actual = host.show("chat-enabled", false, fidelity = true)
                        val reference = host.newFixture("chat-enabled", false, fidelity = true)
                        val source = references.source(module, name, qhd = false, tier = "fhd")
                        val trimmedSides = actual.messages.filter {
                            (it.bubble.background as? KmeerBubbleDrawable)?.stickerPaddingLimit()?.let { cap -> cap != Rect() } == true
                        }.map { it.self }.toSet()
                        KmeerRenderReference(theme, theme.view(HostTarget.QQ), reference, source,
                            trimmedBubbleSides = trimmedSides).assemble("chat-enabled")
                        for (self in listOf(false, true)) {
                            val side = if (self) "bubble_my" else "bubble"
                            val skin = actual.messages.first { it.self == self && it.nativeSkin }.bubble.background
                            val expected = reference.messages.first { it.self == self && it.nativeSkin }.bubble.background
                            assertTrue("$name/$side installed the Kmeer skin",
                                skin is io.github.kazewwk.kmeext.render.KmeerBubbleDrawable)
                            val actualPixels = drawBubble(skin)
                            val expectedPixels = drawBubble(expected)
                            try {
                                assertTrue("$name/$side matches the Kmeer artwork", actualPixels.sameAs(expectedPixels))
                            } finally {
                                actualPixels.recycle()
                                expectedPixels.recycle()
                            }
                        }
                        println("$name ($module): bubble and bubble_my match")
                    }
                }
            } finally {
                variants.forEach { it.second.source.close() }
            }
        }
    }

    private fun drawBubble(drawable: android.graphics.drawable.Drawable): Bitmap {
        val bitmap = Bitmap.createBitmap(420, 180, Bitmap.Config.ARGB_8888)
        val previous = drawable.copyBounds()
        try {
            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
            drawable.draw(Canvas(bitmap))
            return bitmap
        } finally {
            drawable.bounds = previous
        }
    }

    @Test fun rabbitChatArtworkKeepsSourceHueAndSaturation() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.usagi")
        Host(temp.root, theme).use { host ->
            for (dark in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                host.publish(theme)
                val fixture = host.show("chat-enabled", dark, fidelity = true)
                host.awaitArtwork()
                val title = checkNotNull(fixture.title).parent as ViewGroup
                val actions = title.tree().filterIsInstance<ImageView>()
                    .mapNotNull { view -> QqIcons.chatAction(view)?.let { it to view } }.toList()
                val tools = QqIcons.inputTargets(fixture.shortcuts, emptyList()).map { it.key to it.view as ImageView }
                assertEquals(2, actions.size)
                assertEquals(6, tools.size)
                for ((key, view) in actions + tools) {
                    val glyph = view.drawable as QqGlyphDrawable
                    view.setColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN)
                    view.imageTintList = android.content.res.ColorStateList.valueOf(Color.BLACK)
                    assertArtworkColor(theme, fixture, key, glyph)
                }
                val send = checkNotNull(fixture.send)
                send.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.BLACK)
                val sendGlyph = send.background as QqGlyphDrawable
                sendGlyph.setColorFilter(android.graphics.LightingColorFilter(0xff808080.toInt(), 0))
                assertArtworkColor(theme, fixture, "input.send", sendGlyph)
                send.isEnabled = false
                assertArtworkColor(theme, fixture, "input.send", sendGlyph, VisualState.DISABLED)
            }
        }
    }

    private fun assertArtworkColor(
        theme: ResolvedTheme, fixture: QqRenderFixture, key: String, glyph: QqGlyphDrawable,
        state: VisualState = VisualState.NORMAL,
    ) {
        val icon = theme.view(HostTarget.QQ).model.icons.getValue(key).forState(state) as IconSpec.Image
        val bytes = checkNotNull(theme.asset(checkNotNull(icon.src.select(fixture.activity.resources.displayMetrics.widthPixels)))).read()
        val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        val shown = (glyph.current as android.graphics.drawable.BitmapDrawable).bitmap
        // The centered title artwork trims a fully transparent outer border.
        val source = Bitmap.createBitmap(bitmap, (bitmap.width - shown.width) / 2,
            (bitmap.height - shown.height) / 2, shown.width, shown.height)
        val expected = drawBubble(QqGlyphDrawable(android.graphics.drawable.BitmapDrawable(fixture.activity.resources, source),
            glyph.intrinsicWidth, inset = if (key == "input.send") fixture.dp(3) else 0))
        val actual = drawBubble(glyph)
        try {
            var count = 0
            val from = FloatArray(3)
            val to = FloatArray(3)
            for (y in 0 until expected.height) for (x in 0 until expected.width) {
                val pixel = expected.getPixel(x, y)
                if (Color.alpha(pixel) < 250) continue
                val rendered = actual.getPixel(x, y)
                Color.colorToHSV(pixel, from)
                Color.colorToHSV(rendered, to)
                val difference = kotlin.math.abs(from[0] - to[0])
                assertTrue("$key ($state) source hue, saturation and value at $x,$y",
                    Color.alpha(rendered) >= 242 && (from[1] < .03f || minOf(difference, 360 - difference) <= 10.8f) &&
                        kotlin.math.abs(from[1] - to[1]) <= .03f && kotlin.math.abs(from[2] - to[2]) <= .03f)
                count++
            }
            assertTrue("$key ($state) must paint opaque source pixels", count > 0)
        } finally {
            expected.recycle()
            actual.recycle()
            if (source !== bitmap) source.recycle()
            bitmap.recycle()
        }
    }

    @Test fun kmeerChatInputUsesTheSameArtworkInBothModes() {
        val folder = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)
        assumeTrue("Set KMEEXT_KMEER_SAMPLES to test the chat strip", folder != null)
        withThemes { loaded ->
            val samples = listOf("hana", "scarlet").flatMap { module ->
                checkNotNull(folder).resolve(module).listFiles(File::isDirectory).orEmpty()
                    .map { LoadedTheme.load(it.toPath()) }
            }
            try {
                val themes = listOf(loaded.single { it.id == "kmeer.compat.hana" },
                    samples.single { "无漂浮" in it.manifest.name.get() },
                    samples.single { "静态" in it.manifest.name.get() })
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + samples))
                Host(temp.root, resolver.resolve(themes.first())).use { host ->
                    for (item in themes) {
                        val theme = resolver.resolve(item)
                        val inputSurfaces = mutableListOf<Bitmap>()
                        val variants = listOf(false, true).map { dark ->
                            RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                            host.publish(theme)
                            val fixture = host.show("chat-enabled", dark, fidelity = true)
                            host.awaitArtwork()
                            val send = checkNotNull(fixture.send)
                            assertEquals("发送", send.text.toString())
                            assertTrue("${item.id} ($dark) send: ${send.background?.javaClass?.simpleName}",
                                send.background is QqGlyphDrawable)
                            assertEquals("发送", send.contentDescription?.toString())
                            assertEquals(fixture.dp(60), send.width)
                            assertEquals(fixture.dp(36), send.height)
                            assertEquals(android.graphics.Color.TRANSPARENT, send.currentTextColor)
                            var clicked = false
                            send.setOnClickListener { clicked = true }
                            assertTrue(send.performClick())
                            assertTrue(clicked)
                            assertTrue(host.longPress(send))
                            assertEquals("语音", fixture.lastClickedShortcut)

                            if ("无漂浮" in item.manifest.name.get()) {
                                val composer = checkNotNull(fixture.composer)
                                val layers = composer.background as android.graphics.drawable.LayerDrawable
                                val field = layers.getDrawable(layers.numberOfLayers - 1) as android.graphics.drawable.InsetDrawable
                                val art = Bitmap.createBitmap(composer.width, composer.height, Bitmap.Config.ARGB_8888)
                                val bounds = layers.copyBounds()
                                try {
                                    layers.setBounds(0, 0, composer.width, composer.height)
                                    field.draw(Canvas(art))
                                } finally {
                                    layers.bounds = bounds
                                }
                                inputSurfaces += art
                            }
                            if ("静态" in item.manifest.name.get()) assertScarletTitleIsTransparent(fixture, dark)
                            val strip = checkNotNull(fixture.shortcuts).tree().filterIsInstance<android.widget.ImageView>()
                                .map { it.drawable }.toList()
                            for (glyph in strip) {
                                assertTrue(glyph is QqGlyphDrawable)
                                val source = glyph.current as android.graphics.drawable.BitmapDrawable
                                val raw = android.graphics.drawable.BitmapDrawable(fixture.activity.resources, source.bitmap)
                                val expected = drawBubble(QqGlyphDrawable(raw, glyph.intrinsicWidth))
                                val painted = drawBubble(glyph)
                                try {
                                    assertTrue("${item.id} tool colors must remain the authored pixels", expected.sameAs(painted))
                                } finally {
                                    expected.recycle()
                                    painted.recycle()
                                }
                            }
                            assertEquals(6, strip.size)
                            (strip + send.background).map { glyph ->
                                assertTrue("${item.id} ($dark) decorates the native QQ control", glyph is QqGlyphDrawable)
                                (glyph.current as android.graphics.drawable.BitmapDrawable).bitmap
                            }
                        }
                        if (inputSurfaces.isNotEmpty()) {
                            val (light, dark) = inputSurfaces
                            try {
                                assertEquals(light.width, dark.width)
                                assertEquals(light.height, dark.height)
                                var visible = 0
                                for (y in 0 until light.height) for (x in 0 until light.width) {
                                    val alpha = Color.alpha(light.getPixel(x, y))
                                    if (alpha >= 128) visible++
                                    assertEquals("Composer outline at $x,$y", alpha, Color.alpha(dark.getPixel(x, y)))
                                }
                                assertTrue("Composer retains its inset capsule", visible in 1 until light.width * light.height)
                                val y = dark.height / 2
                                val left = dark.getPixel(dark.width / 3, y)
                                val right = dark.getPixel(dark.width * 2 / 3, y)
                                assertTrue("Dark composer retains the authored gradient", left != right)
                                assertTrue(ColorContrast.luminance(ThemeColor(left)) <
                                    ColorContrast.luminance(ThemeColor(light.getPixel(light.width / 3, y))))
                            } finally {
                                inputSurfaces.forEach(Bitmap::recycle)
                            }
                        }
                        variants[0].zip(variants[1]).forEachIndexed { index, (light, dark) ->
                            assertTrue("${item.id} icon $index uses the same resource in both modes", light.sameAs(dark))
                        }
                    }
                }
            } finally {
                samples.forEach { it.source.close() }
            }
        }
    }

    @Test fun kmeerSendWithoutArtworkKeepsTheNativeActionWithTheThemeAccent() = withThemes { loaded ->
        val directory = temp.newFolder("no-send-art")
        File(directory, "manifest.json").writeText("""
            {"format":1,"id":"kmeext.test.no-send-art","name":"QQ send fallback","kind":"sub","version":"1.0.0",
             "extends":{"id":"kmeer.compat.hana","version":"^3.14.4"},"targets":["qq"]}
        """.trimIndent())
        File(directory, "theme.json").writeText("""
            {"apps":{"qq":{"icons":{"input.send":"none"},"tokens":{"color":{"accent":"#B83B62"}}}}}
        """.trimIndent())
        val item = LoadedTheme.load(directory.toPath())
        try {
            val theme = ThemeResolver(InMemoryThemeRepository(loaded + item)).resolve(item)
            Host(temp.root, theme).use { host ->
                val fixture = host.show("chat-enabled", false)
                host.awaitArtwork()
                val send = checkNotNull(fixture.send)
                val accent = 0xffb83b62.toInt()
                val fill = send.background as android.graphics.drawable.GradientDrawable
                assertEquals(accent, fill.color?.defaultColor)
                assertEquals("发送", send.text.toString())
                assertTrue(ColorContrast.ratio(ThemeColor(send.currentTextColor), ThemeColor(accent)) >= 4.5)
                var clicked = false
                send.setOnClickListener { clicked = true }
                assertTrue(send.performClick())
                assertTrue(clicked)
                assertTrue(host.longPress(send))
                assertEquals("语音", fixture.lastClickedShortcut)
            }
        } finally {
            item.source.close()
        }
    }

    private fun assertScarletTitleIsTransparent(fixture: QqRenderFixture, dark: Boolean) {
        val strip = checkNotNull(fixture.title).parent as View
        val background = strip.background ?: return
        val pixels = drawBubble(background)
        try {
            assertTrue("Scarlet chat_titlebar_bg must show the wallpaper. Dark=$dark, " +
                "${background.javaClass.simpleName}: ${Integer.toHexString(pixels.getPixel(210, 90))}",
                (0 until pixels.height step 4).all { y ->
                    (0 until pixels.width step 4).all { x -> android.graphics.Color.alpha(pixels.getPixel(x, y)) == 0 }
                })
        } finally {
            pixels.recycle()
        }
    }

    @Test fun sakuraSendRendersArtworkWithoutTheNativeLabel() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeext.sub.sakura")
        Host(temp.root, theme).use { host ->
            for (dark in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                val fixture = host.show("chat-enabled", dark)
                host.awaitArtwork()
                val send = checkNotNull(fixture.send)
                assertTrue("Expected the actual theme send artwork", send.background is QqGlyphDrawable)
                assertEquals(fixture.dp(60), send.width)
                assertEquals(fixture.dp(36), send.height)
                assertEquals("发送", send.text.toString())
                assertEquals("发送", send.contentDescription.toString())
                // QUIButton can refresh native text colors without creating a new button.
                send.setTextColor(Color.RED)
                send.viewTreeObserver.dispatchOnPreDraw()
                val rendered = Bitmap.createBitmap(send.width, send.height, Bitmap.Config.ARGB_8888)
                val graphicOnly = Bitmap.createBitmap(send.width, send.height, Bitmap.Config.ARGB_8888)
                try {
                    send.draw(Canvas(rendered))
                    send.background.draw(Canvas(graphicOnly))
                    assertTrue("The send button must draw artwork", (0 until graphicOnly.width).any { x ->
                        (0 until graphicOnly.height).any { y -> Color.alpha(graphicOnly.getPixel(x, y)) != 0 }
                    })
                    assertTrue("The send region must draw only the theme graphic, dark=$dark (text color=${send.currentTextColor})",
                        rendered.sameAs(graphicOnly))
                } finally {
                    rendered.recycle()
                    graphicOnly.recycle()
                }
                val nativeIcon = android.graphics.drawable.ColorDrawable(Color.GREEN).apply {
                    setBounds(0, 0, fixture.dp(18), fixture.dp(18))
                }
                send.setCompoundDrawablesRelative(nativeIcon, null, null, null)
                host.awaitArtwork()
                assertTrue("Native icon mode owns the send graphics", send.background !is QqGlyphDrawable)
                assertSame(nativeIcon, send.compoundDrawablesRelative[0])
                assertTrue("Native mode retains its text color", Color.alpha(send.currentTextColor) > 0)
                assertEquals(fixture.dp(60), send.width)
                assertEquals(fixture.dp(36), send.height)

                send.setCompoundDrawablesRelative(null, null, null, null)
                host.awaitArtwork()
                assertTrue("Text mode can be restyled on the same button", send.background is QqGlyphDrawable)
                assertEquals(Color.TRANSPARENT, send.currentTextColor)
            }
        }
    }

    @Test fun sakuraDarkGradientShowsThroughTheNativeMessageViewport() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeext.sub.sakura")
        Host(temp.root, theme).use { host ->
            RuntimeEnvironment.setQualifiers("+night")
            val fixture = host.show("chat-enabled", true)
            host.awaitArtwork()
            val viewport = checkNotNull(QqViewSignals(host.activity).chatList)
            assertNull("The selected message viewport must reveal the page wallpaper", viewport.background)
            assertSakuraGradient(fixture.root, fixture)
        }
    }

    private fun assertSakuraGradient(view: View, fixture: QqRenderFixture) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        // Keep the native viewport in the draw while isolating the backdrop from moving petals.
        val particles = view.tree().filterIsInstance<ParticleLayerView>().associateWith { it.visibility }
        try {
            particles.keys.forEach { it.visibility = View.INVISIBLE }
            view.draw(Canvas(bitmap))
            fun band(centerDp: Int): Int {
                val sample = (3..9).flatMap { x ->
                    (centerDp - 4..centerDp + 4).map { y -> bitmap.getPixel(fixture.dp(x), fixture.dp(y)) }
                }.sortedBy(Color::red)
                return sample[sample.size / 2]
            }
            val upper = band(162)
            val lower = band(700)
            for (color in listOf(upper, lower)) {
                assertTrue("Expected an opaque purple gradient, found ${Integer.toHexString(color)}",
                    Color.alpha(color) == 255 && Color.red(color) in 44..59 &&
                        Color.green(color) in 30..43 && Color.blue(color) in 55..75)
            }
            assertTrue("The lower gradient stop must be lighter", Color.red(lower) > Color.red(upper))
        } finally {
            particles.forEach { (layer, visibility) -> layer.visibility = visibility }
            bitmap.recycle()
        }
    }

    @Test fun sakuraDarkInputAndShortcutsMeetContrastOnThePaintedSurface() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeext.sub.sakura")
        Host(temp.root, theme).use { host ->
            RuntimeEnvironment.setQualifiers("+night")
            val fixture = host.show("chat-enabled", true)
            val editor = checkNotNull(fixture.editor)
            host.awaitArtwork()
            val typedText = editor.currentTextColor
            editor.text?.clear()
            editor.isCursorVisible = false
            host.awaitArtwork()
            val hint = editor.currentHintTextColor
            assertTrue("The placeholder must be present", !editor.hint.isNullOrBlank())
            val icons = checkNotNull(fixture.shortcuts).tree().filterIsInstance<android.widget.ImageView>().toList()
            assertEquals(6, icons.size)

            val decor = host.activity.window.decorView
            val painted = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            val backing = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                decor.draw(Canvas(painted))
                editor.setHintTextColor(Color.TRANSPARENT)
                icons.forEach { it.visibility = View.INVISIBLE }
                decor.draw(Canvas(backing))
                val xy = IntArray(2).also(editor::getLocationInWindow)
                val centerY = xy[1] + editor.height / 2
                val startX = xy[0] + editor.compoundPaddingLeft
                fun ratio(fg: Int, bg: Int) =
                    io.github.kazewwk.kmeext.theme.model.ColorContrast.ratio(
                        io.github.kazewwk.kmeext.theme.model.ThemeColor(fg), io.github.kazewwk.kmeext.theme.model.ThemeColor(bg))
                for (offset in listOf(4, 28, 52)) {
                    val background = backing.getPixel(startX + offset, centerY)
                    val contrast = ratio(hint, background)
                    assertTrue("Placeholder contrast $contrast:1 on ${Integer.toHexString(background)} (fg ${Integer.toHexString(hint)})", contrast >= 4.5)
                    assertTrue("Typed input contrast ${ratio(typedText, background)}:1", ratio(typedText, background) >= 4.5)
                }
                for (icon in icons) {
                    icon.getLocationInWindow(xy)
                    var strongest = 1.0
                    for (y in xy[1] until xy[1] + icon.height) for (x in xy[0] until xy[0] + icon.width) {
                        strongest = maxOf(strongest, ratio(painted.getPixel(x, y), backing.getPixel(x, y)))
                    }
                    assertTrue("${icon.contentDescription} icon contrast $strongest:1", strongest >= 3.0)
                }
            } finally {
                painted.recycle()
                backing.recycle()
            }
        }
    }

    @Test fun allFourNativeTabsCanBeTappedOnEveryKmeerBase() {
        assumeTrue("The original adapter is captured separately", phase != "before")
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            val cases = bases.map { resolver.resolve("kmeer.compat.$it") }
            Host(temp.root, cases.first()).use { host ->
                for (theme in cases) {
                    host.publish(theme)
                    for (screen in homeScreens) {
                        val fixture = host.show(screen, false)
                        assertTrue("${theme.sources.last().id} $screen tab bar", fixture.tab.visibleOnScreen())
                        assertEquals(fixture.dp(54), fixture.tab.height)
                        assertEquals(0f, fixture.tab.translationY)
                        if (theme.sources.last().id == "kmeer.compat.rrine" && screen == "home") {
                            val content = host.activity.findViewById<View>(android.R.id.content)
                            val unfold = content.tree().filterIsInstance<Button>().single { it.text == "展开会话" }
                            assertTrue("fold button must be visible", unfold.visibleOnScreen())
                            val list = checkNotNull(fixture.list)
                            val collapsed = list.height
                            assertTrue(unfold.height >= fixture.dp(48))
                            assertEquals(1, unfold.lineCount)
                            val buttonBounds = android.graphics.Rect()
                            val listBounds = android.graphics.Rect()
                            assertTrue(unfold.getGlobalVisibleRect(buttonBounds))
                            assertTrue(list.getGlobalVisibleRect(listBounds))
                            assertTrue("fold button must stay below every row", buttonBounds.top >= listBounds.bottom)
                            assertTrue(unfold.performClick())
                            host.awaitArtwork()
                            assertTrue("tap must expand QQ's native list", checkNotNull(fixture.list).height > collapsed)
                        }
                        for ((index, item) in fixture.tabButtons.withIndex()) {
                            assertTrue("$screen tab $index must stay visible and enabled", item.visibleOnScreen() && item.isEnabled)
                            val location = IntArray(2)
                            item.getLocationInWindow(location)
                            val origin = IntArray(2)
                            val content = host.activity.findViewById<View>(android.R.id.content)
                            content.getLocationInWindow(origin)
                            val now = SystemClock.uptimeMillis()
                            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                                val event = MotionEvent.obtain(now, now, action, location[0] - origin[0] + item.width / 2f,
                                    location[1] - origin[1] + item.height / 2f, 0)
                                content.dispatchTouchEvent(event)
                                event.recycle()
                            }
                            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(48))
                            assertEquals("$screen tab $index must receive a tap",
                                listOf("conversation", "频道", "contacts", "leba")[index], fixture.lastClickedTab)
                        }
                    }
                }
            }
        }
    }

    @Test fun chatLabKeepsNativeGeometryAndDispatchesLongPress() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeext.sub.sakura")
        Host(temp.root, theme).use { host ->
            for (dark in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                host.publish(theme, KmeerLab(chat = KmeerLab.Chat(longPressSendVoice = false)))
                val fixture = host.show("chat-disabled", dark)
                val editor = checkNotNull(fixture.editor)
                val send = checkNotNull(fixture.send)
                val shortcuts = checkNotNull(fixture.shortcuts)
                val camera = shortcuts.tree().single { it.contentDescription == "拍摄" }.parent as View
                val avatars = fixture.messages.associateWith { message ->
                    message.row.tree().single { it.contentDescription == "头像" }
                }
                fun geometry(): List<List<Int>> =
                    (listOf(editor, send, shortcuts, camera, checkNotNull(fixture.title)) +
                        fixture.messages.flatMap { listOf(it.row, it.bubble, it.text) } + avatars.values)
                        .map { view -> IntArray(2).also(view::getLocationInWindow).toList() +
                            listOf(view.width, view.height, view.paddingLeft, view.paddingTop,
                                view.paddingRight, view.paddingBottom) }

                host.awaitArtwork()
                val native = geometry()
                val previousHint = editor.hint.toString()
                assertTrue(camera.performClick())
                assertEquals("拍摄", fixture.lastClickedShortcut)
                var originalCalls = 0
                send.setOnLongClickListener { originalCalls++; true }
                assertTrue(host.longPress(send))
                assertEquals(1, originalCalls)

                for (margin in listOf(-5, 0, 3, 5)) {
                    host.publish(theme, KmeerLab(
                        bubbleMargin = KmeerLab.BubbleMargin(margin, margin, margin, margin),
                        chat = KmeerLab.Chat(hidePeerAvatar = true, hideSelfAvatar = margin == 5,
                            longPressSendVoice = true, inputHint = "写下想说的话"),
                        display = KmeerLab.Display(cameraEntry = false),
                    ))
                    host.awaitArtwork()
                    assertEquals(native, geometry())
                    for ((message, avatar) in avatars) {
                        assertEquals(if (message.self && margin != 5) View.VISIBLE else View.INVISIBLE, avatar.visibility)
                        val text = message.text
                        val layout = checkNotNull(text.layout)
                        assertTrue(layout.height <= text.height)
                        assertTrue((0 until layout.lineCount).all { layout.getLineRight(it) <= text.width })
                    }
                    host.finishCameraFade()
                    assertEquals(View.INVISIBLE, camera.visibility)
                    assertEquals("写下想说的话", editor.hint.toString())
                    assertFalse(editor.hint.contains('\uFFFD'))
                }
                send.isEnabled = true
                assertTrue(host.longPress(send))
                assertEquals("语音", fixture.lastClickedShortcut)
                assertEquals(1, originalCalls)
                assertTrue(editor.requestFocus())

                host.publish(theme, KmeerLab(chat = KmeerLab.Chat(longPressSendVoice = false, inputHint = "")))
                host.awaitArtwork()
                assertEquals(View.VISIBLE, camera.visibility)
                assertEquals(previousHint, editor.hint.toString())
                assertTrue(host.longPress(send))
                assertEquals(2, originalCalls)
                assertTrue(avatars.values.all { it.visibility == View.VISIBLE })
            }
        }
    }

    @Test fun hanaChatTopScaleAndCameraRestoreInTheSameWindow() = withThemes { loaded ->
        RuntimeEnvironment.setQualifiers("+notnight")
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        val output = System.getProperty("kmeext.qq.shotDirectory")?.let(::File)
        Host(temp.root, theme).use { host ->
            val fixture = host.show("chat-disabled", false, fidelity = true)
            fixture.editor?.isCursorVisible = false
            fixture.messages.drop(4).forEach { message ->
                (message.row.parent as? android.view.ViewGroup)?.removeView(message.row)
            }
            val viewport = checkNotNull(fixture.chatViewport) as androidx.recyclerview.widget.RecyclerView
            val bar = checkNotNull(fixture.title)
            val camera = checkNotNull(fixture.shortcuts).tree().single { it.contentDescription == "拍摄" }.parent as View
            fun insets(ime: Boolean) = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, fixture.dp(24), 0, 0))
                .setInsetsIgnoringVisibility(WindowInsets.Type.statusBars(), Insets.of(0, fixture.dp(24), 0, 0))
                .setVisible(WindowInsets.Type.statusBars(), true)
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, if (ime) fixture.dp(260) else 0))
                .setVisible(WindowInsets.Type.ime(), ime).build()
            viewport.testInsets = insets(false)
            host.awaitArtwork()
            val barY = IntArray(2).also(bar::getLocationInWindow)[1]
            val baseBottom = viewport.paddingBottom
            val cameraWidth = camera.width

            fun expectScale(scale: Int) {
                val viewportY = IntArray(2).also(viewport::getLocationInWindow)[1]
                val decorY = IntArray(2).also(host.activity.window.decorView::getLocationInWindow)[1]
                val target = fixture.dp(70) + fixture.dp(24) + fixture.dp(160 * scale / 100)
                assertEquals(fixture.dp(20) + (target - (viewportY - decorY)).coerceAtLeast(0), viewport.paddingTop)
                assertEquals(baseBottom, viewport.paddingBottom)
                assertEquals(barY, IntArray(2).also(bar::getLocationInWindow)[1])
                assertEquals(cameraWidth, camera.width)
            }

            fun capture(scale: Int, shown: Boolean) {
                if (phase == "after" && output != null) {
                    check(output.isDirectory || output.mkdirs())
                    val content = host.activity.findViewById<View>(android.R.id.content)
                    val cameraLabel = if (shown) "相机开" else "相机关"
                    save(output.resolve("hana-top-$scale-camera-${if (shown) "on" else "off"}.png"),
                        content, reference = null, caption = "$scale% · $cameraLabel")
                }
            }

            for (scale in listOf(0, 100, 150)) {
                host.publish(theme, KmeerLab(topScale = scale, display = KmeerLab.Display(cameraEntry = true)))
                host.awaitArtwork()
                assertEquals(View.VISIBLE, camera.visibility)
                assertTrue(camera.isEnabled)
                val originalAlpha = camera.alpha
                expectScale(scale)
                capture(scale, true)

                host.publish(theme, KmeerLab(topScale = scale, display = KmeerLab.Display(cameraEntry = false)))
                assertEquals(View.VISIBLE, camera.visibility)
                assertFalse(camera.isEnabled)
                host.finishCameraFade()
                host.awaitArtwork()
                assertEquals(View.INVISIBLE, camera.visibility)
                assertEquals(0f, camera.alpha, 0f)
                expectScale(scale)
                capture(scale, false)

                host.publish(theme, KmeerLab(topScale = scale))
                host.awaitArtwork()
                assertEquals(View.VISIBLE, camera.visibility)
                assertTrue(camera.isEnabled)
                assertEquals(originalAlpha, camera.alpha)
                assertTrue(camera.performClick())
                assertEquals("拍摄", fixture.lastClickedShortcut)
                expectScale(scale)
            }
            viewport.testInsets = insets(true)
            host.awaitArtwork()
            assertEquals(fixture.dp(20), viewport.paddingTop)
            viewport.testInsets = insets(false)
            host.awaitArtwork()
            expectScale(150)

            host.publish(theme, KmeerLab(display = KmeerLab.Display(cameraEntry = false)))
            assertFalse(camera.isEnabled)
            host.publish(theme)
            host.finishCameraFade()
            host.awaitArtwork()
            assertEquals(View.VISIBLE, camera.visibility)
            assertTrue(camera.isEnabled)
            expectScale(100)
        }
    }

    @Test fun labValuesChangeAndRestoreOnTheSameKmeerChatWindow() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val theme = resolver.resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("chat-enabled", false, fidelity = true)
            val editor = checkNotNull(fixture.editor)
            val send = checkNotNull(fixture.send)
            val camera = checkNotNull(fixture.shortcuts).tree().single { it.contentDescription == "拍摄" }.parent as View
            host.awaitArtwork()
            val defaultHint = editor.hint.toString()
            val defaultFade = host.chatFade(fixture)
            assertTrue(defaultFade.first > 0f && defaultFade.second > 0f)
            val peer = checkNotNull(fixture.messages.first { !it.self }.avatarSlot)
            val self = checkNotNull(fixture.messages.first { it.self }.avatarSlot)
            var nativeLongClicks = 0
            send.setOnLongClickListener { nativeLongClicks++; true }
            val geometry = fixture.messages.first().bubble.run { width to height }
            host.publish(theme, KmeerLab(
                bubbleMargin = KmeerLab.BubbleMargin(-5, -5, -5, -5),
                fade = KmeerLab.Fade(chatTop = 33, chatBottom = 17),
                blur = KmeerLab.Blur(chat = true),
                chat = KmeerLab.Chat(hidePeerAvatar = true, hideSelfAvatar = false,
                    longPressSendVoice = false, inputHint = "第一条提示"),
                egg = KmeerLab.Egg(enabled = true, reverse = false, keywords = listOf("甲/乙")),
                display = KmeerLab.Display(chatBackground = false, cameraEntry = false),
            ))
            host.awaitArtwork()
            assertEquals(33f to 17f, host.chatFade(fixture))
            assertEquals("第一条提示", editor.hint.toString())
            assertEquals(View.GONE, peer.visibility)
            assertEquals(View.VISIBLE, self.visibility)
            host.finishCameraFade()
            assertEquals(View.INVISIBLE, camera.visibility)
            assertTrue(host.longPress(send))
            assertEquals(1, nativeLongClicks)
            assertEquals(io.github.kazewwk.kmeext.theme.model.Background.Color(ThemeColor.WHITE), host.chatSurface().background)

            host.publish(theme, KmeerLab(
                bubbleMargin = KmeerLab.BubbleMargin(5, 5, 5, 5),
                fade = KmeerLab.Fade(chatTop = 5, chatBottom = 64),
                blur = KmeerLab.Blur(chat = false),
                chat = KmeerLab.Chat(hidePeerAvatar = false, hideSelfAvatar = true,
                    longPressSendVoice = true, inputHint = "第二条提示"),
                egg = KmeerLab.Egg(enabled = false, reverse = true, keywords = listOf("丙")),
                display = KmeerLab.Display(chatBackground = true, cameraEntry = true),
            ))
            host.awaitArtwork()
            assertEquals(5f to 64f, host.chatFade(fixture))
            assertEquals("第二条提示", editor.hint.toString())
            assertEquals(View.VISIBLE, peer.visibility)
            assertEquals(View.GONE, self.visibility)
            assertEquals(View.VISIBLE, camera.visibility)
            assertFalse(host.chatSurface().specialEnabled)
            assertTrue(host.longPress(send))
            assertEquals("语音", fixture.lastClickedShortcut)
            assertEquals(1, nativeLongClicks)

            host.publish(theme)
            host.awaitArtwork()
            assertEquals(defaultFade, host.chatFade(fixture))
            assertEquals(defaultHint, editor.hint.toString())
            assertEquals(View.VISIBLE, peer.visibility)
            assertEquals(View.VISIBLE, self.visibility)
            assertTrue(host.chatSurface().specialEnabled)
            assertEquals(geometry, fixture.messages.first().bubble.run { width to height })
        }
    }

    @Test fun captureMikuChatFidelity() = captureKmeerChatFidelity("miku")

    @Test fun captureMarisaChatFidelity() = captureKmeerChatFidelity("marisa")

    @Test fun captureHanaChatFidelity() = captureKmeerChatFidelity("hana")

    @Test fun captureAllKmeerChats() {
        assumeTrue("Use -PqqShotSuffix=qqchat-all to capture the full chat matrix", suffix == "qqchat-all")
        captureKmeerChatFidelity(null)
    }

    @Test fun captureChatFidelitySix() {
        assumeTrue("Use -PqqShotSuffix=fidelity6 for this capture", suffix == "fidelity6")
        captureKmeerChatFidelity(null)
    }

    @Test fun qqAttachmentsKeepNativeBackgroundAndPadding() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.ocha")
        Host(temp.root, theme).use { host ->
            for (dark in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                host.publish(theme)
                val reference = host.newFixture("chat-enabled", dark, fidelity = true)
                val fixture = host.show("chat-enabled", dark, fidelity = true)
                host.awaitArtwork()
                assertNativeAttachmentArtwork(fixture, reference)
                if (!dark) continue
                val file = fixture.messages.single { !it.nativeSkin && !it.photo }
                val background = (file.bubble.background as android.graphics.drawable.GradientDrawable).apply {
                    setColor(0xffcfe6ff.toInt())
                }
                val originalPaint = drawBubble(background)
                try {
                    host.publish(theme)
                    host.awaitArtwork()
                    val darkened = drawBubble(checkNotNull(file.bubble.background))
                    try {
                        val before = originalPaint.getPixel(210, 90)
                        val after = darkened.getPixel(210, 90)
                        assertTrue(Color.blue(after) > Color.green(after) && Color.green(after) > Color.red(after))
                        assertTrue(ColorContrast.luminance(ThemeColor(after)) < ColorContrast.luminance(ThemeColor(before)))
                        assertEquals(Color.alpha(before), Color.alpha(after))
                        assertEquals(Color.alpha(originalPaint.getPixel(0, 0)), Color.alpha(darkened.getPixel(0, 0)))
                    } finally {
                        darkened.recycle()
                    }
                } finally {
                    originalPaint.recycle()
                }
            }
        }
    }

    private fun assertNativeAttachmentArtwork(actual: QqRenderFixture, native: QqRenderFixture) {
        val attachments = actual.messages.zip(native.messages).filter { (row, _) -> !row.nativeSkin }
        assertEquals(2, attachments.size)
        for ((row, reference) in attachments) {
            val art = drawBubble(checkNotNull(row.bubble.background))
            val expected = drawBubble(checkNotNull(reference.bubble.background))
            try {
                assertTrue("${row.text.text}: native background", expected.sameAs(art))
                assertEquals(reference.bubble.paddingLeft, row.bubble.paddingLeft)
                assertEquals(reference.bubble.paddingTop, row.bubble.paddingTop)
                assertEquals(reference.bubble.paddingRight, row.bubble.paddingRight)
                assertEquals(reference.bubble.paddingBottom, row.bubble.paddingBottom)
            } finally {
                art.recycle()
                expected.recycle()
            }
        }
    }

    @Test fun captureChatInputFidelity() {
        assumeTrue("Use -PqqShotSuffix=fidelity7 for this capture", suffix == "fidelity7")
        captureKmeerChatFidelity(null)
    }

    private fun captureChatInput(
        host: Host, fixture: QqRenderFixture, content: ViewGroup, theme: ResolvedTheme, source: KmeerReferenceAssets.Source,
        sample: String, module: String, destination: File,
    ) {
        val mode = if (fixture.dark) "dark" else "light"
        val editor = checkNotNull(fixture.editor)
        host.awaitArtwork(animationMillis = 1150)
        host.awaitArtwork()
        for ((state, text) in listOf("text" to "明天见", "hint" to "")) {
            host.typeChat(editor, text)
            host.awaitArtwork()
            val ratio = minimumEditorContrast(content, editor, hint = text.isEmpty())
            println("CHAT_INPUT|$sample|$mode|$state|$ratio")
            assertTrue("$sample $mode $state contrast $ratio:1", ratio >= 4.5)
        }
        host.typeChat(editor, "@沐雨")
        host.awaitArtwork()
        val reference = host.newFixture("chat-enabled", false, fidelity = true).also {
            val refEditor = checkNotNull(it.editor)
            refEditor.setText("@沐雨")
            refEditor.isCursorVisible = false
            KmeerRenderReference(theme, theme.view(HostTarget.QQ), it, source).assemble("chat-enabled")
            host.layout(it.root, content.width, content.height)
        }
        assertChatInputGeometry(fixture, reference, module, "$sample-$mode")

        val composer = checkNotNull(fixture.composer)
        val crop = Rect(0, 0, composer.width, composer.height)
        content.offsetDescendantRectToMyCoords(composer, crop)
        if (!fixture.dark) {
            save(destination.resolve("$sample-input-light.png"), content, reference.root, sample,
                cropTop = (crop.top - fixture.dp(22)).coerceAtLeast(0))
        }
        if (sample == "marisa") save(destination.resolve("marisa-default-$mode.png"), content, reference.root, "marisa · $mode")
    }

    private fun assertChatInputGeometry(actual: QqRenderFixture, reference: QqRenderFixture, module: String, scene: String) {
        val editor = checkNotNull(actual.editor)
        val original = checkNotNull(reference.editor)
        fun padding(view: View) = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        fun bounds(root: ViewGroup, view: View) = Rect(0, 0, view.width, view.height).also {
            root.offsetDescendantRectToMyCoords(view, it)
        }
        assertEquals("$scene text padding", padding(original), padding(editor))
        assertEquals("$scene editor bounds", bounds(reference.root, original), bounds(actual.root, editor))
        assertEquals("$scene composer bounds", bounds(reference.root, checkNotNull(reference.composer)),
            bounds(actual.root, checkNotNull(actual.composer)))

        val sharedField = module == "hana" || module == "amai"
        fun fieldMask(fixture: QqRenderFixture): Bitmap {
            val layer = checkNotNull(if (sharedField) fixture.composer else fixture.editor)
            val bitmap = Bitmap.createBitmap(layer.width, layer.height, Bitmap.Config.ARGB_8888)
            val background = layer.background
            if (background != null) {
                val old = background.copyBounds()
                try {
                    background.setBounds(0, 0, layer.width, layer.height)
                    background.draw(Canvas(bitmap))
                } finally {
                    background.bounds = old
                }
            }
            return bitmap
        }

        fun paintedBounds(bitmap: Bitmap): Rect {
            val bounds = Rect(bitmap.width, bitmap.height, 0, 0)
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                if (Color.alpha(bitmap.getPixel(x, y)) >= 128) {
                    bounds.set(minOf(bounds.left, x), minOf(bounds.top, y), maxOf(bounds.right, x + 1), maxOf(bounds.bottom, y + 1))
                }
            }
            return if (bounds.isEmpty) Rect() else bounds
        }
        val applied = fieldMask(actual)
        val expected = fieldMask(reference)
        try {
            val ink = paintedBounds(applied)
            val raw = paintedBounds(expected)
            assertEquals("$scene field visibility", raw.isEmpty, ink.isEmpty)
            assertEquals("$scene field outline bounds", raw, ink)
            if (!raw.isEmpty && !actual.dark) {
                if (!scene.startsWith("miku-")) {
                    assertTrue("$scene field must preserve the source shape and color", expected.sameAs(applied))
                }
            }
        } finally {
            applied.recycle()
            expected.recycle()
        }
    }

    private fun minimumEditorContrast(content: ViewGroup, editor: TextView, hint: Boolean): Double {
        val place = Rect(0, 0, editor.width, editor.height).also { content.offsetDescendantRectToMyCoords(editor, it) }
        val composed = Bitmap.createBitmap(place.width(), place.height(), Bitmap.Config.ARGB_8888)
        val behind = Bitmap.createBitmap(place.width(), place.height(), Bitmap.Config.ARGB_8888)
        val mask = Bitmap.createBitmap(place.width(), place.height(), Bitmap.Config.ARGB_8888)
        val textColors = editor.textColors
        val hintColors = editor.hintTextColors
        val shadowRadius = editor.shadowRadius
        val shadowDx = editor.shadowDx
        val shadowDy = editor.shadowDy
        val shadowColor = editor.shadowColor
        val background = editor.background
        val padding = Rect(editor.paddingLeft, editor.paddingTop, editor.paddingRight, editor.paddingBottom)
        fun draw(target: Bitmap) = content.draw(Canvas(target).apply { translate(-place.left.toFloat(), -place.top.toFloat()) })
        try {
            draw(composed)
            editor.setShadowLayer(0f, 0f, 0f, 0)
            editor.background = null
            editor.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            editor.setTextColor(Color.WHITE)
            editor.setHintTextColor(Color.WHITE)
            editor.draw(Canvas(mask))
            editor.background = background
            editor.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            editor.setTextColor(Color.TRANSPARENT)
            editor.setHintTextColor(Color.TRANSPARENT)
            draw(behind)
            var minimum = Double.POSITIVE_INFINITY
            for (y in 0 until place.height()) for (x in 0 until place.width()) {
                if (Color.alpha(mask.getPixel(x, y)) < 253) continue
                val ink = ThemeColor(composed.getPixel(x, y))
                val backdrop = ThemeColor(behind.getPixel(x, y))
                minimum = minOf(minimum, ColorContrast.ratio(ink, backdrop))
            }
            check(minimum.isFinite()) { "Missing editor glyphs (hint=$hint)" }
            return minimum
        } finally {
            if (editor.background !== background) {
                editor.background = background
                editor.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            }
            editor.setTextColor(textColors)
            editor.setHintTextColor(hintColors)
            editor.setShadowLayer(shadowRadius, shadowDx, shadowDy, shadowColor)
            composed.recycle()
            behind.recycle()
            mask.recycle()
        }
    }

    @Test fun kmeerGroupTodoHasNoBackgroundPlate() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val flower = resolver.resolve("kmeer.compat.hana")
        Host(temp.root, flower).use { host ->
            for (id in listOf("hana", "scarlet", "usagi")) {
                host.publish(resolver.resolve("kmeer.compat.$id"))
                val fixture = host.show("chat-enabled", false, fidelity = true, fullMatrix = true)
                host.awaitArtwork()
                assertTransparentGroupTodo(fixture)
            }
        }
    }

    private fun assertTransparentGroupTodo(fixture: QqRenderFixture) {
        val todo = checkNotNull(fixture.todo)
        val label = todo.tree().filterIsInstance<TextView>().single()
        for (view in listOf(todo, label)) {
            val fill = view.background ?: continue
            val bounds = fill.copyBounds()
            fill.setBounds(0, 0, view.width, view.height)
            try {
                assertTrue("Group todo must not paint a plate",
                    inkBounds(view.width, view.height, 1) { fill.draw(it) }.isEmpty)
            } finally {
                fill.bounds = bounds
            }
        }
        if (label.shadowRadius > 0f) {
            assertEquals(fixture.dp(2).toFloat(), label.shadowRadius)
            assertEquals(fixture.dp(1).toFloat(), label.shadowDy)
            assertEquals(102, Color.alpha(label.shadowColor))
        }
        assertTrue(label.performClick())
        assertTrue(fixture.todoOpened)
    }

    @Test fun roomyKmeerBubbleKeepsReferenceGeometry() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.usagi")
        val lab = KmeerLab(bubbleMargin = KmeerLab.BubbleMargin(-5, -5, -5, -5))
        Host(temp.root, theme, heightDp = 1040).use { host ->
            host.publish(theme, lab)
            val actual = host.show("chat-enabled", false, fidelity = true)
            host.awaitArtwork()
            val reference = host.newFixture("chat-enabled", false, fidelity = true)
            KmeerRenderReference(theme, theme.view(HostTarget.QQ), reference, original = null, lab = lab)
                .assemble("chat-enabled")
            host.layout(reference.root, actual.root.width, actual.root.height)
            val (native, themed) = reference.messages.first() to actual.messages.first()
            assertEquals(bubbleBoundsWithinRow(native), bubbleBoundsWithinRow(themed))
            assertEquals(bubbleInkBounds(native.bubble), bubbleInkBounds(themed.bubble))
            fun padding(row: QqRenderFixture.MessageRow) = row.bubble.run {
                Rect(paddingLeft, paddingTop, paddingRight, paddingBottom)
            }
            assertEquals(padding(native), padding(themed))
        }
    }

    private fun bubbleBoundsWithinRow(row: QqRenderFixture.MessageRow): Rect =
        Rect(0, 0, row.bubble.width, row.bubble.height).also {
            row.row.offsetDescendantRectToMyCoords(row.bubble, it)
        }

    @Test fun captureChatBubbleClearance() {
        assumeTrue("Use -PqqShotSuffix=fidelity9 for the bubble audit", suffix == "fidelity9")
        captureKmeerChatFidelity(null)
    }

    private fun auditBubbleClearance(actual: QqRenderFixture, reference: QqRenderFixture, scene: String) {
        val density = actual.activity.resources.displayMetrics.density
        val edgeSampler = KmeerBubbleEdges()
        var measured = 0
        for ((row, raw) in actual.messages.zip(reference.messages)) {
            if (!row.nativeSkin) continue
            val bubble = row.bubble
            val skin = bubble.background as KmeerBubbleDrawable
            val saved = skin.copyBounds()
            val labels = bubble.tree().filterIsInstance<TextView>().toList()
            val role = when {
                row.text.compoundDrawables.any { it != null } -> "voice"
                labels.size > 1 -> "quote"
                row.text.text.any { Character.isSurrogate(it) } -> "emoji"
                row.text.length() == 1 -> "single"
                row.text.layout.lineCount > 1 -> "paragraph"
                else -> "short"
            }
            val visible = Rect()
            assertTrue("$scene $role stays fully in the visible viewport",
                row.text.getLocalVisibleRect(visible) && visible == Rect(0, 0, row.text.width, row.text.height))
            skin.setBounds(0, 0, bubble.width, bubble.height)
            try {
                val paint = skin.paintBounds
                val silhouette = inkBounds(paint.width(), paint.height(), 128) { canvas ->
                    canvas.translate(-paint.left.toFloat(), -paint.top.toFloat())
                    skin.drawBodyMask(canvas)
                }.apply { offset(paint.left, paint.top) }
                val glyph = Rect()
                for (label in labels) {
                    val bounds = inkBounds(label.width, label.height, 96) { canvas ->
                        if (label.compoundDrawables.any { it != null }) label.draw(canvas)
                        else drawGlyphMask(label, canvas)
                    }
                    val xy = Rect().also { bubble.offsetDescendantRectToMyCoords(label, it) }
                    bounds.offset(xy.left, xy.top)
                    glyph.union(bounds)
                }
                val body = requireNotNull(edgeSampler.measure(skin, glyph)) { "$scene has no body or glyph pixels for $role" }
                val clearance = Rect(glyph.left - body.left, glyph.top - body.top,
                    body.right - glyph.right, body.bottom - glyph.bottom)
                val padding = Rect(bubble.paddingLeft - raw.bubble.paddingLeft,
                    bubble.paddingTop - raw.bubble.paddingTop, bubble.paddingRight - raw.bubble.paddingRight,
                    bubble.paddingBottom - raw.bubble.paddingBottom)
                val limit = requireNotNull(skin.bodyPaddingLimit()) { "$scene $role has no padding limit" }
                val edges = listOf("left", "top", "right", "bottom")
                val gaps = listOf(clearance.left, clearance.top, clearance.right, clearance.bottom)
                val additions = listOf(padding.left, padding.top, padding.right, padding.bottom)
                for (edge in edges.indices) {
                    val target = kotlin.math.ceil((if (edge % 2 == 0) 10 else 7) * density).toInt()
                    assertTrue("$scene $role ${edges[edge]} lacks clearance: ${gaps[edge]}px, needs $target px (body $body, glyph $glyph, padding $padding)",
                        gaps[edge] >= target)
                }
                if (scene == "miku-light") {
                    assertEquals("$scene $role sticker does not overlap glyphs", 0,
                        stickerOverlap(bubble, paint, skin))
                }
                if (scene.startsWith("marisa-") && role in setOf("paragraph", "quote")) {
                    assertTrue("$scene $role uses the inner trim on both horizontal sides, got $body within $silhouette",
                        body.left > silhouette.left && body.right < silhouette.right)
                }
                if (scene in setOf("breeze-light", "rrine-light", "scarlet-light")) {
                    assertEquals("$scene theme is a zero-npTc fixture", Rect(), limit)
                    assertTrue("$scene $role can grow past the zero npTc cap", additions.any { it > 0 })
                }
                assertEquals("$scene $role remeasured width", raw.bubble.width + padding.left + padding.right, bubble.width)
                assertEquals("$scene $role remeasured height", raw.bubble.height + padding.top + padding.bottom, bubble.height)
                if (padding == Rect()) {
                    assertEquals("$scene $role unchanged geometry", bubbleBoundsWithinRow(raw), bubbleBoundsWithinRow(row))
                }
                fun report(rect: Rect) = listOf(rect.left, rect.top, rect.right, rect.bottom)
                    .joinToString(",") { "%.2f".format(java.util.Locale.ROOT, it / density) }
                val voice = if (role == "voice") {
                    val icon = row.text.compoundDrawablesRelative.first() as android.graphics.drawable.BitmapDrawable
                    val directory = File(checkNotNull(System.getProperty("kmeext.qq.referenceDir")))
                    val expected = checkNotNull(BitmapFactory.decodeFile(directory.resolve(qqVoiceFile).path))
                    try {
                        assertTrue("Voice icon must match the QQ playback asset", expected.sameAs(icon.bitmap))
                    } finally {
                        expected.recycle()
                    }
                    "|native-play"
                } else ""
                println("BUBBLE_CLEARANCE|$scene|$role|${row.text.text}|${report(clearance)}|${report(padding)}|" +
                    "${skin.bodyPaddingLimit()?.let(::report) ?: "none"}|${bubble.width},${bubble.height}|" +
                    "${raw.bubble.width},${raw.bubble.height}$voice|edge=$body|silhouette=$silhouette")
                measured++
            } finally {
                skin.bounds = saved
            }
        }
        assertEquals("Includes both single-glyph sides and five other message types", 7, measured)
    }

    private fun inkBounds(width: Int, height: Int, alpha: Int, draw: (Canvas) -> Unit): Rect {
        require(width > 0 && height > 0)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap))
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val bounds = Rect()
            for (i in pixels.indices) {
                if (Color.alpha(pixels[i]) < alpha) continue
                val x = i % width
                val y = i / width
                bounds.union(x, y, x + 1, y + 1)
            }
            return bounds
        } finally {
            bitmap.recycle()
        }
    }

    private fun sixthShotArtworkIsVisible(content: View, fixture: QqRenderFixture, sample: String): Boolean {
        val base = wallpaperPixel(content, fixture.dp(6), fixture.dp(238))
        return when {
            sample == "miku" -> Color.blue(base) - Color.red(base) >= 20
            fixture.dark -> Color.red(base) in 114..116
            sample == "usagi" -> {
                val rabbit = wallpaperPixel(content, fixture.dp(222), fixture.dp(870))
                base == Color.WHITE && Color.red(rabbit) - Color.green(rabbit) >= 8
            }
            else -> base == Color.WHITE
        }
    }

    private fun awaitSixthShotArtwork(host: Host, content: View, fixture: QqRenderFixture, sample: String) {
        repeat(6) {
            host.awaitArtwork(animationMillis = 500)
            if (sixthShotArtworkIsVisible(content, fixture, sample)) return
        }
        error("Missing composited chat artwork for $sample (dark=${fixture.dark})")
    }

    private fun assertFlowerTitleUsesEmbeddedArtwork(fixture: QqRenderFixture) {
        val header = checkNotNull(fixture.title).parent as ViewGroup
        for ((label, color) in listOf("返回" to 0xffffa3ac.toInt(), "聊天设置" to 0xffc7daff.toInt())) {
            val button = header.tree().filterIsInstance<ImageView>().single { it.contentDescription == label }
            val pixels = drawBubble(button.drawable as QqGlyphDrawable)
            try {
                assertEquals(label, color, pixels.getPixel(270, 90))
            } finally {
                pixels.recycle()
            }
        }
    }

    private fun assertTeaBackdropHasUniformDim(content: View, fixture: QqRenderFixture) {
        val ys = listOf(90, 138, 152, 180, 233).map(fixture::dp)
        for ((x, expected) in listOf(
            fixture.dp(6) to Color.rgb(115, 115, 115),
            content.width - fixture.dp(6) - 1 to Color.rgb(115, 115, 115),
            fixture.dp(130) to Color.rgb(114, 109, 110),
        )) for (y in ys) {
            val pixel = wallpaperPixel(content, x, y)
            assertTrue("Tea backdrop at ($x,$y) expected ${expected.toUInt().toString(16)} but was ${pixel.toUInt().toString(16)}",
                kotlin.math.abs(Color.red(pixel) - Color.red(expected)) <= 1 &&
                    kotlin.math.abs(Color.green(pixel) - Color.green(expected)) <= 1 &&
                    kotlin.math.abs(Color.blue(pixel) - Color.blue(expected)) <= 1)
        }
    }

    private fun captureKmeerChatFidelity(selected: String?) {
        val destination = System.getProperty("kmeext.qq.shotDirectory")?.let(::File)
        val sourceDir = System.getProperty("kmeext.qq.referenceDir")?.let(::File)
        val converted = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)
        assumeTrue("Capture with -PqqShotPhase=after, source data and converted samples",
            phase == "after" && destination != null && sourceDir != null && converted != null)
        withThemes { loaded ->
            val samples = listOf("hana", "scarlet").flatMap { module ->
                checkNotNull(converted).resolve(module).listFiles(File::isDirectory).orEmpty()
                    .map { LoadedTheme.load(it.toPath()) }
            }
            try {
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + samples))
                val matrix = listOf("usagi", "amai", "ocha", "breeze", "rrine", "hana", "scarlet").map { module ->
                    module to loaded.single { it.id == "kmeer.compat.$module" }
                } + listOf(
                    "miku" to samples.single { "无漂浮" in it.manifest.name.get() },
                    "marisa" to samples.single { "静态" in it.manifest.name.get() },
                )
                val filter = System.getProperty("kmeext.qq.shotThemes").orEmpty().split(',').filter(String::isNotBlank)
                val sixth = suffix == "fidelity6"
                val seventh = suffix == "fidelity7"
                val ninth = suffix == "fidelity9"
                val active = matrix.filter { (id, _) -> (selected == null || id == selected) &&
                    (filter.isEmpty() || id in filter) && (!sixth || id in setOf("usagi", "ocha", "miku")) }
                assumeTrue(active.isNotEmpty())
                val fullMatrix = suffix == "qqchat-all" || sixth || ninth
                val fifth = suffix == "fidelity5"
                val stickerMatrix = suffix == "fidelity3" || fullMatrix
                val requestedCases = System.getProperty("kmeext.qq.shotCases").orEmpty().split(',').filter(String::isNotBlank)
                val references = KmeerReferenceAssets(checkNotNull(sourceDir))
                val heightDp = if (ninth) 1280 else if (stickerMatrix) 1160 else 1040
                val failures = ArrayList<String>()
                RuntimeEnvironment.setQualifiers("w411dp-h${heightDp}dp-notnight-xxhdpi")
                Host(temp.root, resolver.resolve(active.first().second), heightDp = heightDp).use { host ->
                    for ((sampleId, item) in active) {
                        val manifest = item.manifest
                        assertTrue(listOfNotNull(manifest.name.get(), manifest.author?.name, manifest.description?.get())
                            .none { '\uFFFD' in it || '\u25A1' in it })
                        val theme = resolver.resolve(item)
                        val module = when (sampleId) { "miku" -> "hana"; "marisa" -> "scarlet"; else -> sampleId }
                        val source = references.source(module, manifest.name.get(), qhd = false, tier = "fhd")
                        var lightStickers: List<BubbleSample> = emptyList()
                        val modes = when {
                            ninth && sampleId != "rrine" || seventh && sampleId != "marisa" -> listOf(false)
                            sixth && sampleId == "miku" -> listOf(true)
                            sixth && sampleId == "usagi" -> listOf(false)
                            suffix == "fidelity3" && sampleId != "miku" || fifth && sampleId == "miku" -> listOf(false)
                            else -> listOf(false, true)
                        }
                        for (dark in modes) {
                            RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                            val mode = if (dark) "dark" else "light"
                            host.publish(theme)
                            val fixture = host.show("chat-enabled", dark, fidelity = true, fullMatrix = fullMatrix)
                            val editor = checkNotNull(fixture.editor)
                            editor.isCursorVisible = false
                            val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
                            if (seventh) {
                                captureChatInput(host, fixture, content, theme, source, sampleId, module, checkNotNull(destination))
                                continue
                            }
                            fun capture(name: String, lab: KmeerLab, input: String = "@沐雨", writeShot: Boolean = true) {
                                if (requestedCases.isNotEmpty() && name !in requestedCases) return
                                if (sixth && name == "default") awaitSixthShotArtwork(host, content, fixture, sampleId)
                                else host.publish(theme, lab)
                                host.typeChat(editor, input)
                                host.awaitArtwork()
                                host.awaitArtwork(animationMillis = 1150)
                                checkNotNull(host.chatSurface().background) { "Missing themed chat wallpaper for $sampleId-$name-$mode" }
                                val ratio = runCatching {
                                    minimumPaintedBodyContrast(content, fixture, strict = stickerMatrix || fifth)
                                }.onFailure {
                                    save(File(destination, "../.$sampleId-$name-$mode-incomplete.png"), content, null, name)
                                }.getOrElse { if (fullMatrix) 0.0 else throw it }
                                val metric = if (stickerMatrix || fifth) "minimum core pixels" else "20th percentile of core pixels"
                                println("$sampleId-$name-$mode body contrast ($metric) %.2f:1".format(java.util.Locale.ROOT, ratio))
                                checkFidelityRows(fixture)
                                val reference = host.newFixture("chat-enabled", false, fidelity = true, fullMatrix = fullMatrix).also {
                                    it.editor?.setText(input)
                                    it.editor?.isCursorVisible = false
                                    KmeerRenderReference(theme, theme.view(HostTarget.QQ), it, source, lab).assemble("chat-enabled")
                                    host.layout(it.root, content.width, content.height)
                                }
                                if (ninth) {
                                    auditBubbleClearance(fixture, reference, "$sampleId-$mode")
                                    assertChatControls(fixture)
                                    assertTransparentGroupTodo(fixture)
                                    if (sampleId in setOf("miku", "marisa")) {
                                        val label = requireNotNull(fixture.todo).tree().filterIsInstance<TextView>().single()
                                        val score = minimumEditorContrast(content, label, hint = false)
                                        println("GROUP_TODO|$sampleId|$mode|$score")
                                        assertTrue("$sampleId group todo contrast $score:1", score >= 4.5)
                                    }
                                    assertTrue("$sampleId message text contrast $ratio:1", ratio >= 4.5)
                                } else if (fullMatrix) {
                                    failures += chatGeometryFailures("$sampleId-$mode", fixture, reference)
                                    if (ratio < 4.5) failures += "$sampleId-$mode core glyph contrast = $ratio"
                                    assertChatControls(fixture)
                                    if (sixth && sampleId == "ocha" && dark) assertTeaBackdropHasUniformDim(content, fixture)
                                    if (sixth && sampleId == "miku") assertFlowerTitleUsesEmbeddedArtwork(fixture)
                                } else if (sampleId == "miku") {
                                    assertAuthoredStickerClearance("$sampleId-$name-$mode", fixture, reference)
                                    if (stickerMatrix && name == "default") {
                                        val samples = authoredBubbleSamples(fixture)
                                        if (dark) {
                                            assertEquals(lightStickers.size, samples.size)
                                            lightStickers.zip(samples).forEach { (light, night) ->
                                                assertEquals(light.dimensions, night.dimensions)
                                                assertTrue("Darkened sticker pixels", light.sticker.contentEquals(night.sticker))
                                                assertTrue("Light body alpha must follow the source", light.bodyAlpha in 1..254)
                                                assertEquals("Dark body is opaque", 255, night.bodyAlpha)
                                            }
                                        } else lightStickers = samples
                                    }
                                } else if (sampleId == "hana") {
                                    compareBubbleEdges("$sampleId-$name-$mode", fixture, reference)
                                }
                                if (fifth) {
                                    if (name == "default") reportToolContrast(content, fixture, "$sampleId-$mode")
                                    if (sampleId == "marisa") assertNicknameContrast(content, fixture, mode)
                                    if (sampleId == "miku") assertMarginClearance(fixture, lab.bubbleMargin?.top ?: 3)
                                }
                                if (ratio < 4.5) {
                                    save(File(destination, "../.$sampleId-$name-$mode-failed.png"), content, reference.root, name)
                                }
                                if (!fullMatrix) assertTrue("$sampleId-$name-$mode body contrast $ratio:1", ratio >= 4.5)
                                if (sixth) assertTrue("Artwork must stay visible through capture",
                                    sixthShotArtworkIsVisible(content, fixture, sampleId))
                                if (writeShot && (!ninth || sampleId in setOf("miku", "marisa", "breeze", "rrine", "scarlet"))) {
                                    save(checkNotNull(destination).resolve("$sampleId-$name-$mode.png"), content, reference.root,
                                        if (fullMatrix) "$sampleId · $mode" else name)
                                }
                            }
                            capture("default", KmeerLab())
                            if (fullMatrix || sampleId != "miku") continue
                            val short = fixture.messages.first()
                            val originalBodyWidth = short.bubble.width - short.bubble.paddingLeft - short.bubble.paddingRight
                            val originalBodyHeight = short.bubble.height - short.bubble.paddingTop - short.bubble.paddingBottom
                            for (margin in if (fifth) listOf(-5, 0, 3, 5) else listOf(-5, 0, 5)) {
                                if (requestedCases.isNotEmpty() && "margin-$margin" !in requestedCases) continue
                                capture("margin-$margin", KmeerLab(bubbleMargin = KmeerLab.BubbleMargin(margin, margin, margin, margin)),
                                    writeShot = !fifth || margin == 5)
                                assertEquals(originalBodyWidth,
                                    short.bubble.width - short.bubble.paddingLeft - short.bubble.paddingRight)
                                assertEquals(originalBodyHeight,
                                    short.bubble.height - short.bubble.paddingTop - short.bubble.paddingBottom)
                            }
                            if (fifth) continue
                            if ((!stickerMatrix || !dark) && (requestedCases.isEmpty() || "avatars-hidden" in requestedCases)) {
                                capture("avatars-hidden", KmeerLab(chat = KmeerLab.Chat(
                                    hidePeerAvatar = true, hideSelfAvatar = true, inputHint = "写下想说的话")), "")
                                assertTrue(fixture.messages.all { it.avatarSlot?.visibility == View.GONE })
                                assertEquals("写下想说的话", editor.hint.toString())
                            }
                            if (requestedCases.isNotEmpty() && requestedCases.none { it.startsWith("egg-") || it == "background-off" }) continue
                            val both = KmeerLab(egg = KmeerLab.Egg(enabled = true, keywords = listOf("彩蛋触发")))
                            capture("egg-before", both, "")
                            if (requestedCases.isEmpty() || "egg-before" in requestedCases) {
                                assertTrue(fixture.messages.all { it.avatarSlot?.visibility == View.VISIBLE })
                            }
                            val normal = wallpaperPixel(content, fixture.dp(5), fixture.dp(640))
                            for (action in listOf("返回", "聊天设置")) {
                                val native = fixture.root.tree().single { it.contentDescription == action }
                                assertTrue(native.visibleOnScreen())
                                assertTrue(native.performClick())
                                assertEquals(action, fixture.lastClickedChatAction)
                            }
                            capture("egg-after", both, "彩蛋触发")
                            val egg = wallpaperPixel(content, fixture.dp(5), fixture.dp(640))
                            if (requestedCases.isEmpty() || requestedCases.containsAll(listOf("egg-before", "egg-after"))) {
                                assertTrue("The rendered egg wallpaper must change", normal != egg)
                            }
                            capture("egg-reversed", both.copy(egg = both.egg?.copy(reverse = true)), "彩蛋触发")
                            capture("background-off", KmeerLab(display = KmeerLab.Display(chatBackground = false)), "")
                        }
                    }
                }
                assertTrue(failures.joinToString("\n"), failures.isEmpty())
            } finally { samples.forEach { it.source.close() } }
        }
    }

    private fun assertMarginClearance(fixture: QqRenderFixture, margin: Int) {
        for (row in fixture.messages.filter { it.nativeSkin }) {
            val art = row.bubble.background as KmeerBubbleDrawable
            val saved = art.copyBounds()
            art.setBounds(0, 0, row.bubble.width, row.bubble.height)
            try {
                val density = fixture.activity.resources.displayMetrics.density
                fun px(dp: Float) = (dp * density).toInt()
                val horizontal = px(margin.toFloat()) - px(.5f)
                val vertical = px(margin.toFloat()) + px(1.6f)
                val requested = Rect(horizontal, vertical, row.bubble.width - horizontal, row.bubble.height - vertical)
                if (margin <= 3) {
                    assertEquals("Kmeer margin $margin must have 0dp relief", requested, art.paintBounds)
                } else {
                    val footprint = bubbleInkBounds(row.bubble)
                    val gap = kotlin.math.ceil(2 * density).toInt()
                    val metrics = Rect(footprint).apply { inset(gap, gap) }
                    val outside = paintOutside(row.bubble, metrics)
                    println("MARGIN_CHECK|$margin|${row.text.text}|${art.paintBounds}|${outside.joinToString(",")}")
                    assertTrue("${row.text.text}: $gap px margin clearance, overflow $outside", outside.all { it == 0 })
                }
            } finally {
                art.bounds = saved
            }
        }
    }

    private fun assertNicknameContrast(content: View, fixture: QqRenderFixture, mode: String) {
        val labels = fixture.root.tree().filterIsInstance<TextView>()
            .filter { it.javaClass.simpleName == "AIONickTextView" }.toList()
        val image = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        try {
            content.draw(Canvas(image))
            assertEquals("Expected three peer nicknames", 3, labels.size)
            for (label in labels) {
                val halo = label.shadowRadius > 0f && Color.alpha(label.shadowColor) != 0
                if (halo) {
                    val density = label.resources.displayMetrics.density
                    assertEquals(2f * density, label.shadowRadius)
                    assertEquals(0f, label.shadowDx)
                    assertEquals(density, label.shadowDy)
                    assertEquals(0x66, Color.alpha(label.shadowColor))
                }
                val score = nicknameContrast(image, content as ViewGroup, label, halo)
                println("NICKNAME_CONTRAST|$mode|${label.text}|$score")
                assertTrue("$mode ${label.text} contrast $score:1", score >= 4.5)
            }
        } finally {
            image.recycle()
        }
    }

    private fun nicknameContrast(image: Bitmap, parent: ViewGroup, label: TextView, useHalo: Boolean): Double {
        val mask = Bitmap.createBitmap(label.width, label.height, Bitmap.Config.ARGB_8888)
        val halo = if (useHalo) Bitmap.createBitmap(label.width, label.height, Bitmap.Config.ARGB_8888) else null
        try {
            drawGlyphMask(label, Canvas(mask))
            halo?.let { drawGlyphMask(label, Canvas(it), includeShadow = true) }
            val offset = Rect().also { parent.offsetDescendantRectToMyCoords(label, it) }
            fun alpha(bitmap: Bitmap, x: Int, y: Int) =
                if (x in 0 until bitmap.width && y in 0 until bitmap.height) Color.alpha(bitmap.getPixel(x, y)) else 0
            val reach = if (useHalo) kotlin.math.ceil(label.shadowRadius * 3 +
                maxOf(kotlin.math.abs(label.shadowDx), kotlin.math.abs(label.shadowDy))).toInt() + 6 else 6
            val directions = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
            val ratios = ArrayList<Double>()
            for (y in 0 until mask.height) for (x in 0 until mask.width) {
                if (alpha(mask, x, y) < 208) continue
                val ink = ThemeColor(image.getPixel(x + offset.left, y + offset.top))
                val neighbors = ArrayList<Double>(4)
                for ((dx, dy) in directions) for (distance in 1..reach) {
                    val bx = x + dx * distance
                    val by = y + dy * distance
                    val ix = bx + offset.left
                    val iy = by + offset.top
                    if (ix !in 0 until image.width || iy !in 0 until image.height) break
                    if (alpha(mask, bx, by) != 0) continue
                    if (halo == null || alpha(halo, bx, by) >= 4) {
                        neighbors += ColorContrast.ratio(ink, ThemeColor(image.getPixel(ix, iy)))
                    }
                    break
                }
                if (neighbors.isNotEmpty()) {
                    neighbors.sort()
                    ratios += neighbors[neighbors.size / 2]
                }
            }
            if (ratios.isEmpty() && halo != null) return nicknameContrast(image, parent, label, useHalo = false)
            check(ratios.isNotEmpty()) { "Missing nickname glyphs" }
            ratios.sort()
            return ratios[ratios.size / 5]
        } finally {
            halo?.recycle()
            mask.recycle()
        }
    }

    private fun reportToolContrast(content: View, fixture: QqRenderFixture, scene: String) {
        val tools = checkNotNull(fixture.shortcuts).tree().filterIsInstance<android.widget.ImageView>().toList()
        val actual = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        val backdrop = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        try {
            content.draw(Canvas(actual))
            val original = tools.associateWith { it.alpha }
            try {
                tools.forEach { it.alpha = 0f }
                content.draw(Canvas(backdrop))
            } finally {
                original.forEach { (tool, alpha) -> tool.alpha = alpha }
            }
            for (tool in tools) {
                val origin = Rect().also { (content as ViewGroup).offsetDescendantRectToMyCoords(tool, it) }
                val ratios = ArrayList<Double>()
                for (dy in 0 until tool.height) for (dx in 0 until tool.width) {
                    val x = origin.left + dx
                    val y = origin.top + dy
                    val ink = actual.getPixel(x, y)
                    val back = backdrop.getPixel(x, y)
                    if (ink != back) ratios += ColorContrast.ratio(ThemeColor(ink), ThemeColor(back))
                }
                check(ratios.isNotEmpty()) { "Missing theme tool artwork" }
                ratios.sort()
                println("ARTWORK_CONTRAST|$scene|${tool.contentDescription}|${ratios[ratios.size / 5]}")
            }
        } finally {
            actual.recycle()
            backdrop.recycle()
        }
    }

    private data class BubbleSample(val dimensions: Pair<Int, Int>, val sticker: IntArray, val bodyAlpha: Int)

    private fun authoredBubbleSamples(fixture: QqRenderFixture): List<BubbleSample> =
        fixture.messages.filter { it.nativeSkin }.map { row ->
            val art = row.bubble.background as KmeerBubbleDrawable
            val previous = art.copyBounds()
            art.setBounds(0, 0, row.bubble.width, row.bubble.height)
            val bounds = art.paintBounds
            val image = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(image)
                canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                art.drawStickerMask(canvas)
                val mask = IntArray(image.width * image.height)
                image.getPixels(mask, 0, image.width, 0, 0, image.width, image.height)
                image.eraseColor(Color.TRANSPARENT)
                art.draw(canvas)
                val pixels = IntArray(mask.size)
                image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
                val sticker = pixels.filterIndexed { index, _ -> Color.alpha(mask[index]) == 255 }.toIntArray()
                assertTrue("Missing solid decoration pixels", sticker.isNotEmpty())
                BubbleSample(image.width to image.height, sticker,
                    Color.alpha(image.getPixel(image.width / 2, image.height / 2)))
            } finally {
                art.bounds = previous
                image.recycle()
            }
        }

    private fun assertAuthoredStickerClearance(scene: String, actual: QqRenderFixture, reference: QqRenderFixture) {
        for ((row, original) in actual.messages.zip(reference.messages)) {
            if (!row.nativeSkin) continue
            val art = row.bubble.background as? KmeerBubbleDrawable
                ?: error("$scene lost the author skin for ${row.text.text}")
            val limit = requireNotNull(art.stickerPaddingLimit()) { "$scene lost authored corner ink" }
            assertEquals(-1, art.intrinsicWidth)
            assertEquals(-1, art.intrinsicHeight)
            val top = row.bubble.paddingTop - original.bubble.paddingTop
            val bottom = row.bubble.paddingBottom - original.bubble.paddingBottom
            assertTrue("$scene top clearance $top is outside $limit", top in 0..limit.top)
            assertTrue("$scene bottom clearance $bottom is outside $limit", bottom in 0..limit.bottom)
            val left = row.bubble.paddingLeft - original.bubble.paddingLeft
            val right = row.bubble.paddingRight - original.bubble.paddingRight
            assertTrue("$scene left clearance $left is outside $limit", left in 0..limit.left)
            assertTrue("$scene right clearance $right is outside $limit", right in 0..limit.right)

            val previous = art.copyBounds()
            art.setBounds(0, 0, row.bubble.width, row.bubble.height)
            val changed = stickerOverlap(row.bubble, art.paintBounds, art)
            art.bounds = previous
            println("$scene ${row.text.text}: overlap=${changed}px, padding=$top/$bottom of ${limit.top}/${limit.bottom}")
            assertEquals("$scene sticker crosses ${row.text.text}", 0, changed)
        }
    }

    private fun stickerOverlap(owner: View, bounds: Rect, art: KmeerBubbleDrawable): Int {
        val image = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            art.drawStickerMask(canvas, bounds)
            val mask = IntArray(image.width * image.height)
            image.getPixels(mask, 0, image.width, 0, 0, image.width, image.height)
            assertTrue("Missing ornament mask", mask.any { Color.alpha(it) >= 128 })
            image.eraseColor(Color.TRANSPARENT)
            for (label in owner.tree().filterIsInstance<TextView>()) {
                val box = Rect().also { (owner as ViewGroup).offsetDescendantRectToMyCoords(label, it) }
                val saved = canvas.save()
                canvas.translate(box.left.toFloat(), box.top.toFloat())
                drawGlyphMask(label, canvas)
                canvas.restoreToCount(saved)
            }
            val ink = IntArray(mask.size)
            image.getPixels(ink, 0, image.width, 0, 0, image.width, image.height)
            assertTrue("Missing text mask", ink.any { Color.alpha(it) >= 128 })
            return ink.indices.count { Color.alpha(ink[it]) >= 128 && Color.alpha(mask[it]) >= 128 }
        } finally {
            image.recycle()
        }
    }

    private fun drawGlyphMask(label: TextView, canvas: Canvas, includeShadow: Boolean = false) {
        val layout = checkNotNull(label.layout)
        val prior = Paint(layout.paint)
        try {
            layout.paint.color = Color.WHITE
            if (includeShadow) layout.paint.setShadowLayer(label.shadowRadius, label.shadowDx, label.shadowDy,
                (label.shadowColor and 0xff000000.toInt()) or 0x00ffffff)
            else layout.paint.clearShadowLayer()
            canvas.translate((label.compoundPaddingLeft - label.scrollX).toFloat(),
                (label.totalPaddingTop - label.scrollY).toFloat())
            layout.draw(canvas)
        } finally {
            layout.paint.set(prior)
        }
    }

    private fun chatGeometryFailures(scene: String, actual: QqRenderFixture, reference: QqRenderFixture): List<String> {
        val density = actual.activity.resources.displayMetrics.density
        val failures = ArrayList<String>()
        fun rect(root: ViewGroup, view: View) = Rect(0, 0, view.width, view.height).also {
            root.offsetDescendantRectToMyCoords(view, it)
        }
        fun compare(id: String, left: Rect, right: Rect, allowStickerClearance: Boolean = false) {
            val deltas = listOf(left.left - right.left, left.top - right.top, left.right - right.right, left.bottom - right.bottom)
                .map { it / density }
            val value = deltas.joinToString(",")
            println("CHAT_GEOMETRY|$scene|$id|$value")
            if (!allowStickerClearance && deltas.any { kotlin.math.abs(it) > 4f }) failures += "$scene $id $value dp"
        }
        val parts = listOf(
            "header" to (actual.title?.parent as View to reference.title?.parent as View),
            "composer" to (requireNotNull(actual.composer) to requireNotNull(reference.composer)),
            "editor" to (requireNotNull(actual.editor) to requireNotNull(reference.editor)),
            "send" to (requireNotNull(actual.send) to requireNotNull(reference.send)),
            "shortcuts" to (requireNotNull(actual.shortcuts) to requireNotNull(reference.shortcuts)),
            "todo" to (requireNotNull(actual.todo) to requireNotNull(reference.todo)),
        )
        for ((id, part) in parts) {
            compare(id, rect(actual.root, part.first), rect(reference.root, part.second))
        }
        val todo = requireNotNull(actual.todo)
        val rawTodo = requireNotNull(reference.todo)
        assertEquals(rawTodo.paddingTop, todo.paddingTop)
        assertEquals(rawTodo.paddingLeft, todo.paddingLeft)
        assertEquals(rawTodo.paddingRight, todo.paddingRight)
        assertEquals(rawTodo.paddingBottom, todo.paddingBottom)

        val miku = scene.startsWith("miku-")
        if (miku) assertAuthoredStickerClearance(scene, actual, reference)
        actual.messages.zip(reference.messages).forEachIndexed { index, (row, expected) ->
            val visible = bubbleInkBounds(row.bubble)
            val raw = bubbleInkBounds(expected.bubble)
            val a = rect(actual.root, row.bubble)
            val b = rect(reference.root, expected.bubble)
            // A previous Miku row can grow vertically to clear its own sticker.
            // For native attachment cards compare within the row to exclude that scroll offset.
            val yAdjustment = if (miku && !row.nativeSkin) {
                rect(actual.root, row.row).top - rect(reference.root, expected.row).top
            } else 0
            visible.offset(a.left, a.top - yAdjustment)
            raw.offset(b.left, b.top)
            compare("bubble-${index + 1}", visible, raw, allowStickerClearance = miku && row.nativeSkin)
        }
        return failures
    }

    private fun assertChatControls(fixture: QqRenderFixture) {
        for (action in listOf("返回", "聊天设置")) {
            val view = fixture.root.tree().single { it.contentDescription == action }
            assertTrue(action, view.visibleOnScreen() && view.performClick())
            assertEquals(action, fixture.lastClickedChatAction)
        }
        for (action in listOf("拍摄", "红包")) {
            val icon = fixture.root.tree().single { it.contentDescription == action } as android.widget.ImageView
            assertTrue("$action must display theme artwork", icon.drawable is QqGlyphDrawable)
            assertTrue(action, icon.visibleOnScreen() && (icon.parent as View).performClick())
            assertEquals(action, fixture.lastClickedShortcut)
        }
        val editor = checkNotNull(fixture.editor)
        assertTrue(editor.isFocusable && editor.visibleOnScreen())
        assertTrue(editor.hint.isNotBlank())
        assertTrue(checkNotNull(fixture.send).background is QqGlyphDrawable)
        val todo = checkNotNull(fixture.todo).tree().filterIsInstance<TextView>().single()
        assertTrue(todo.visibleOnScreen() && todo.performClick())
        assertTrue(fixture.todoOpened)
    }

    private fun compareBubbleEdges(scene: String, actual: QqRenderFixture, reference: QqRenderFixture) {
        val density = actual.activity.resources.displayMetrics.density
        actual.messages.zip(reference.messages).forEachIndexed { index, (row, expected) ->
            val actualArt = bubbleInkBounds(row.bubble)
            val expectedArt = bubbleInkBounds(expected.bubble)
            val delta = listOf(actualArt.left - expectedArt.left, actualArt.top - expectedArt.top,
                actualArt.right - expectedArt.right, actualArt.bottom - expectedArt.bottom)
            val actualXY = android.graphics.Rect().also { actual.root.offsetDescendantRectToMyCoords(row.bubble, it) }
            val refXY = android.graphics.Rect().also { reference.root.offsetDescendantRectToMyCoords(expected.bubble, it) }
            val dx = actualXY.left - refXY.left
            val dy = actualXY.top - refXY.top
            val actualOutside = paintOutside(row.bubble, actualArt)
            val expectedOutside = paintOutside(expected.bubble, expectedArt)
            println("BUBBLE_QA|$scene|${index + 1}|${delta.joinToString(",") { "%.2f".format(java.util.Locale.ROOT, it / density) }}|" +
                "${actualOutside.joinToString(",")}|${expectedOutside.joinToString(",")}|${dx / density},${dy / density}")
            assertTrue("$scene row ${index + 1} painted bounds $actualArt vs $expectedArt at $dx,$dy",
                delta.withIndex().all { (edge, difference) ->
                    kotlin.math.abs(difference + if (edge % 2 == 0) dx else dy) <= 2f * density
                })
            assertTrue("$scene row ${index + 1} text outside the reference paint bounds",
                actualOutside.zip(expectedOutside).all { (actualEdge, refEdge) -> actualEdge <= refEdge })
        }
    }

    private fun bubbleInkBounds(bubble: View): android.graphics.Rect {
        val border = (8 * bubble.resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(bubble.width + border * 2, bubble.height + border * 2, Bitmap.Config.ARGB_8888)
        val bounds = android.graphics.Rect(bitmap.width, bitmap.height, 0, 0)
        val drawable = checkNotNull(bubble.background)
        val previous = drawable.copyBounds()
        try {
            drawable.setBounds(0, 0, bubble.width, bubble.height)
            drawable.draw(Canvas(bitmap).apply { translate(border.toFloat(), border.toFloat()) })
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                if (Color.alpha(bitmap.getPixel(x, y)) < 128) continue
                bounds.set(minOf(bounds.left, x), minOf(bounds.top, y), maxOf(bounds.right, x + 1), maxOf(bounds.bottom, y + 1))
            }
            assertTrue("Expected a painted bubble", !bounds.isEmpty)
            bounds.offset(-border, -border)
            return bounds
        } finally {
            drawable.bounds = previous
            bitmap.recycle()
        }
    }

    private fun paintOutside(bubble: View, artwork: android.graphics.Rect): List<Int> {
        val host = bubble as ViewGroup
        val outside = IntArray(4)
        for (label in host.tree().filterIsInstance<TextView>()) {
            val position = android.graphics.Rect()
            host.offsetDescendantRectToMyCoords(label, position)
            val layout = checkNotNull(label.layout)
            val x = position.left + label.compoundPaddingLeft
            val y = position.top + label.totalPaddingTop
            for (line in 0 until layout.lineCount) {
                val ink = android.graphics.Rect()
                label.paint.getTextBounds(label.text.toString(), layout.getLineStart(line), layout.getLineVisibleEnd(line), ink)
                ink.offset(x + layout.getLineLeft(line).toInt(), y + layout.getLineBaseline(line))
                outside[0] = maxOf(outside[0], artwork.left - ink.left)
                outside[1] = maxOf(outside[1], artwork.top - ink.top)
                outside[2] = maxOf(outside[2], ink.right - artwork.right)
                outside[3] = maxOf(outside[3], ink.bottom - artwork.bottom)
            }
        }
        return outside.toList()
    }

    private fun checkFidelityRows(fixture: QqRenderFixture) {
        for (row in fixture.messages) {
            val patch = row.bubble.background
            if (patch is io.github.kazewwk.kmeext.render.KmeerBubbleDrawable) {
                assertTrue("An unsupported message must keep its native background", row.nativeSkin)
                assertEquals(-1, patch.intrinsicWidth)
            } else {
                assertTrue("A declined skin must keep the native background",
                    patch is android.graphics.drawable.GradientDrawable)
                assertFalse("Eligible message must keep the authored skin: ${row.text.text}", row.nativeSkin)
            }
            val label = row.text
            val layout = checkNotNull(label.layout)
            assertTrue(layout.height <= label.height)
            assertTrue((0 until layout.lineCount).all { layout.getLineRight(it) <= label.width })
            assertTrue(label.text.toString().codePoints().allMatch { code ->
                !Character.isISOControl(code) && code != 0xfffd && label.paint.hasGlyph(String(Character.toChars(code)))
            })
        }
    }

    private fun wallpaperPixel(view: View, x: Int, y: Int): Int {
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(pixel)
            canvas.translate(-x.toFloat(), -y.toFloat())
            view.draw(canvas)
            pixel.getPixel(0, 0)
        } finally { pixel.recycle() }
    }

    /** Sample the same composed pixels with and without the message glyphs. */
    private fun minimumPaintedBodyContrast(content: View, fixture: QqRenderFixture, strict: Boolean = false): Double {
        val painted = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        val backdrop = Bitmap.createBitmap(painted.width, painted.height, Bitmap.Config.ARGB_8888)
        // Color emoji is artwork; its alpha still contributes to the glyph-clearance audit.
        val messages = fixture.messages.map { it.text }.filterNot { it.text.toString() == "😊🎉" }
        val originalColors = messages.associateWith { it.textColors }
        val visibleColors = messages.associateWith { it.currentTextColor }
        try {
            content.draw(Canvas(painted))
            messages.forEach { it.setTextColor(Color.TRANSPARENT) }
            content.draw(Canvas(backdrop))
            val contentXY = IntArray(2).also(content::getLocationInWindow)
            return messages.minOf { label ->
                val xy = IntArray(2).also(label::getLocationInWindow)
                val left = xy[0] - contentXY[0]
                val top = xy[1] - contentXY[1]
                val foreground = visibleColors.getValue(label)
                val ratios = ArrayList<Double>()
                var minimum = Double.POSITIVE_INFINITY
                var worst = ""
                val glyphInk = if (strict) {
                    val mask = Bitmap.createBitmap(label.width, label.height, Bitmap.Config.ARGB_8888)
                    try {
                        drawGlyphMask(label, Canvas(mask))
                        IntArray(label.width * label.height).also {
                            mask.getPixels(it, 0, label.width, 0, 0, label.width, label.height)
                        }
                    } finally {
                        mask.recycle()
                    }
                } else null
                for (y in top until top + label.height) for (x in left until left + label.width) {
                    val bg = ThemeColor(backdrop.getPixel(x, y))
                    val actual = ThemeColor(painted.getPixel(x, y))
                    val isCore = if (glyphInk != null) {
                        Color.alpha(glyphInk[(y - top) * label.width + x - left]) >= 253
                    } else {
                        val fullCoverage = ColorContrast.composite(ThemeColor(foreground), bg)
                        fun close(a: Int, b: Int) = kotlin.math.abs(a - b) <= 1
                        actual != bg && close(actual.red, fullCoverage.red) &&
                            close(actual.green, fullCoverage.green) && close(actual.blue, fullCoverage.blue)
                    }
                    if (isCore) {
                        val ratio = ColorContrast.ratio(actual, bg)
                        if (!strict) ratios += ratio
                        if (ratio < minimum) {
                            minimum = ratio
                            worst = "at $x,$y with ink $actual over $bg"
                        }
                    }
                }
                assertTrue("No full-coverage glyph pixels for ${label.text}", minimum.isFinite())
                if (minimum < 4.5) println("lowest pixel contrast $minimum for ${label.text}, fg ${Integer.toHexString(foreground)} $worst")
                if (strict) minimum else {
                    ratios.sort()
                    ratios[ratios.size / 5]
                }
            }
        } finally {
            originalColors.forEach { (label, colors) -> label.setTextColor(colors) }
            painted.recycle()
            backdrop.recycle()
        }
    }

    private fun withThemes(block: (List<LoadedTheme>) -> Unit) {
        val loaded = (bases.map { "kmeer.compat.$it" } + listOf("kmeext.base.glass", "kmeext.sub.sakura"))
            .map { LoadedTheme.load(themes.resolve(it).toPath()) }
        try { block(loaded) } finally { loaded.forEach { it.source.close() } }
    }

    private fun capture(themes: List<ShotTheme>, local: Boolean = false) =
        withoutFrameworkAnimations(RuntimeEnvironment.getApplication()) {
            captureStill(themes, local)
        }

    private fun captureStill(themes: List<ShotTheme>, local: Boolean) {
        val filters = System.getProperty("kmeext.qq.shotThemes").orEmpty().split(',').filter { it.isNotBlank() }
        val pageFilters = System.getProperty("kmeext.qq.shotPages").orEmpty().split(',').filter { it.isNotBlank() }
        val cases = System.getProperty("kmeext.qq.shotCases").orEmpty().split(',').filter { it.isNotBlank() }
        val pages = allScreens.filter { pageFilters.isEmpty() || it in pageFilters }
        val selected = themes.filter { filters.isEmpty() || it.label in filters }
        if (selected.isEmpty()) return
        val referenceAssets = System.getProperty("kmeext.qq.referenceDir")?.let { KmeerReferenceAssets(File(it)) }
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory")))
        check(output.isDirectory || output.mkdirs())
        val report = VisualReport(checkNotNull(this.themes.parentFile), local)
        Host(temp.root, selected.first().theme, stillFrames = true).use { host ->
            for ((index, shot) in selected.withIndex()) {
                val (label, name, theme) = shot
                if (index > 0) host.publish(theme)
                val module = theme.sources.firstOrNull { it.id.startsWith("kmeer.compat.") }?.id?.substringAfterLast('.')
                val source = module?.let { referenceAssets?.source(it, name, qhd = true) }
                for (screen in pages) {
                    val light = mutableMapOf<String, Frame>()
                    for (dark in listOf(false, true)) {
                        RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                        val mode = if (dark) "dark" else "light"
                        val key = "$screen-$label-$mode"
                        if (cases.isNotEmpty() && key !in cases) continue
                        val fixture = host.show(screen, dark)
                        host.awaitArtwork()
                        val standaloneSakura = selected.size == 1 && label == "sakura"
                        val content = if (standaloneSakura) fixture.root
                            else host.activity.findViewById<View>(android.R.id.content)
                        if (standaloneSakura && phase != "before" && dark && screen == "chat-enabled") {
                            assertSakuraGradient(content, fixture)
                        }
                        val reference = if (module != null && suffix !in setOf("dark", "qq4")) host.newFixture(screen, dark).also {
                            KmeerRenderReference(theme, theme.view(HostTarget.QQ, dark), it, source).assemble(screen)
                            host.layout(it.root, content.width, content.height)
                        } else null
                        val postfix = suffix.takeIf { it.isNotEmpty() }?.let { "-$it" }.orEmpty()
                        val filename = if (suffix == "qq4" && screen == "chat-enabled") {
                            "qq-chat-${label.removeSuffix("-static")}-$mode.png"
                        } else "$key-$phase$postfix.png"
                        save(output.resolve(filename), content, reference?.root)
                        val referenceEdges = reference?.let {
                            referenceBubbleEdges(it.visualScene(it.root, screen).bubbles, it.root)
                        }.orEmpty()
                        host.lintMatrix(fixture, content, screen, label, dark, light, report, theme,
                            shot.stress, themes.firstOrNull { it.label != label }?.theme, referenceEdges)
                    }
                }
            }
        }
        report.updateSummary()
    }

    private fun save(file: File, kmeext: View, reference: View?, caption: String? = phase, cropTop: Int = 0) {
        val columns = if (reference == null) 1 else 2
        val width = if (suffix in setOf("r3", "dark", "qq4", "fidelity2", "fidelity3", "qqchat-all", "fidelity5", "fidelity6", "fidelity7", "fidelity9")) 1080 / columns else if (reference == null) 620 else 600
        val scale = width.toFloat() / kmeext.width
        val height = ((kmeext.height - cropTop) * scale).toInt()
        val bitmap = Bitmap.createBitmap(width * columns, height + 32, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(0xFF292D37.toInt())
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16f }
            for ((index, content) in listOfNotNull(kmeext, reference).withIndex()) {
                canvas.drawText(if (index == 0) "Kmeext · $caption" else "Kmeer · reference", (width * index + 12).toFloat(), 22f, paint)
                canvas.save()
                canvas.translate((width * index).toFloat(), 32f)
                canvas.scale(scale, scale)
                canvas.clipRect(0, 0, content.width, content.height - cropTop)
                canvas.translate(0f, -cropTop.toFloat())
                content.draw(canvas)
                canvas.restore()
            }
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { bitmap.recycle() }
    }

    internal class Host(
        private val folder: File, initial: ResolvedTheme, var heightDp: Int = 891, private val stillFrames: Boolean = false,
    ) : AutoCloseable {
        private val app = RuntimeEnvironment.getApplication()
        private val backend = Backend()
        private lateinit var ctx: EngineContext
        private val qq = QqAdapter()
        private var version = 0L
        private val controller = Robolectric.buildActivity(SplashActivity::class.java)
        val activity: SplashActivity

        init {
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            backend.settings = prepare(initial)
            val delegate = object : HostAdapter by qq, PageAvatarSource by qq {
                override val finders = emptyList<FinderSpec>()
                override fun installHostHooks(ctx: EngineContext, found: FinderResults) {
                    this@Host.ctx = ctx
                    val methods = mapOf(
                        "qq.bubble.bind" to BIND,
                        "qq.bubble.skinInfo" to SKIN_INFO,
                        "qq.list.draw" to SCROLL_DRAW,
                        "qq.aio.templateTips" to SYSTEM_TIP,
                        "qq.aio.mention" to MENTION,
                        "qq.bubble.item" to Binder::class.java.getMethod("item"),
                        "qq.list.itemBgInject" to ROW_FILL,
                        "qq.list.pinned" to Conversation::class.java.getMethod("isPinned"),
                    )
                    val identity = AdaptationIdentity(packageName, 17090, 0, 0, "", finderSetVersion, Engine.KMEEXT_VERSION)
                    val matches = FinderMatches(methods.mapValues { (_, method) -> method.descriptor() }, emptyMap())
                    qq.installHostHooks(ctx, AdaptationCache(identity, matches).restore(qq.finders, ctx.hostClassLoader))
                }
            }
            Engine.start(delegate, app, backend)
            val create = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
            backend.hooks.getValue(create).after!!.invoke(HookCall(null, arrayOf(app)), null)
            activity = controller.create().start().resume().visible().get()
        }

        fun publish(theme: ResolvedTheme, lab: KmeerLab = KmeerLab()) {
            val previous = backend.settings.bundle
            backend.settings = prepare(theme, lab)
            ctx.themes.loadInitial(backend.settings)
            assertEquals("The render fixture must display the requested bundle", version, ctx.themes.current?.version)
            if (previous != null) folder.resolve(previous).delete()
        }

        private fun prepare(theme: ResolvedTheme, lab: KmeerLab = KmeerLab()): EngineSettings {
            version++
            val file = folder.resolve("bench-$version.kxbundle")
            BundleWriter.write(theme, file.toPath(), app = HostTarget.QQ, bundleVersion = version, kmeerLab = lab)
            return EngineSettings(file.name, bundleVersion = version, render = RenderSettings(quality = RenderQuality.MEDIUM, stillFrames = stillFrames))
        }

        private val voiceArtwork by lazy {
            val directory = File(checkNotNull(System.getProperty("kmeext.qq.referenceDir")))
            checkNotNull(BitmapFactory.decodeFile(directory.resolve(qqVoiceFile).path)) { "Missing QQ native playback artwork" }
        }

        fun newFixture(screen: String, dark: Boolean, fidelity: Boolean = false, fullMatrix: Boolean = false, stress: Boolean = false) = QqRenderFixture(activity, dark, stress).apply {
            val suffix = System.getProperty("kmeext.qq.shotSuffix").orEmpty()
            if (screen.startsWith("chat")) chat(screen == "chat-enabled", fidelity,
                stickerMatrix = fidelity && (fullMatrix || suffix == "fidelity3"), fullMatrix = fullMatrix,
                voiceArtwork = if (fidelity && suffix == "fidelity9") voiceArtwork else null) else home(screen)
        }

        fun show(screen: String, dark: Boolean, fidelity: Boolean = false, fullMatrix: Boolean = false, stress: Boolean = false): QqRenderFixture {
            val fixture = newFixture(screen, dark, fidelity, fullMatrix, stress)
            if (fidelity) {
                fixture.systemTip?.let { tip ->
                    backend.hooks.getValue(SYSTEM_TIP).after!!.invoke(HookCall(null, emptyArray()), tip)
                }
                (fixture.chatViewport as? androidx.recyclerview.widget.RecyclerView)?.drawing = { canvas, draw ->
                    backend.hooks.getValue(SCROLL_DRAW).replace!!.invoke(HookCall(fixture.chatViewport, arrayOf(canvas))) {
                        draw()
                        null
                    }
                }
            }
            activity.setContentView(fixture.root)
            settle()
            rebind(fixture)
            settle()
            return fixture
        }

        fun mode(dark: Boolean) {
            RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
            ctx.decorate(activity)
            awaitArtwork()
            check(ctx.theme(activity)?.dark == dark)
        }

        fun rebind(fixture: QqRenderFixture) {
            fixture.rows.forEach { row ->
                backend.hooks.getValue(ROW_FILL).after!!.invoke(HookCall(null, arrayOf(Conversation(row.pinned), row.fill)), null)
            }
            fixture.messages.forEach { message ->
                val hook = backend.hooks.getValue(BIND)
                val binder = Binder(message.row, message.self, message.nativeSkin, message.photo)
                val item = binder.item()
                backend.hooks.getValue(SKIN_INFO).after!!.invoke(HookCall(null, arrayOf(activity, item)), Any())
                hook.after!!.invoke(HookCall(binder, emptyArray()), null)
            }
        }

        fun chatSurface() = qq.surface(activity, "chat", checkNotNull(ctx.theme(activity)), ctx.pages.page(activity).conversation)

        fun chatFade(fixture: QqRenderFixture): Pair<Float, Float> {
            val runtime = org.robolectric.util.ReflectionHelpers.getField<QqRuntime>(qq, "runtime")
            val layout = org.robolectric.util.ReflectionHelpers.getField<QqKmeerLayout>(runtime, "kmeerLayout")
            val fades = org.robolectric.util.ReflectionHelpers.getField<Map<View, QqListFade>>(layout, "fades")
            val fade = fades.getValue(checkNotNull(fixture.chatViewport))
            return fade.top to fade.bottom
        }

        fun typeChat(editor: android.widget.EditText, value: String) {
            if (!value.startsWith('@')) {
                editor.setText(value)
                return
            }
            val text = SpannableString(value).apply {
                setSpan(ForegroundColorSpan(0xff1561af.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val call = HookCall(null, arrayOf(null, null, null, null, null, editor))
            editor.setText(backend.hooks.getValue(MENTION).after!!.invoke(call, text) as CharSequence)
        }

        fun longPress(view: View): Boolean {
            val method = View::class.java.getMethod("performLongClick")
            val call = HookCall(view, emptyArray())
            backend.hooks.getValue(method).before!!.invoke(call)
            return if (call.returnsEarly) call.earlyResult == true else view.performLongClick()
        }

        fun finishCameraFade() {
            // Run individual frames so the animator records its start time before advancing 200ms.
            repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
            settle()
        }

        fun awaitArtwork(animationMillis: Long = 320) {
            RenderThreads.io.submit {}.get(15, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(animationMillis))
            settle()
        }

        private fun settle() {
            val decor = activity.window.decorView
            repeat(3) {
                layout(decor)
                decor.viewTreeObserver.dispatchOnGlobalLayout()
                decor.viewTreeObserver.dispatchOnPreDraw()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            }
        }

        fun layout(root: View, w: Int = pixels(411), h: Int = pixels(heightDp)) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
        }

        private fun pixels(dp: Int) = (dp * activity.resources.displayMetrics.density).toInt()

        override fun close() {
            controller.pause().stop().destroy()
            ctx.themes.close()
        }

        inner class Backend : HookBackend {
            val hooks = mutableMapOf<Executable, HookCallbacks>()
            var settings = EngineSettings()
            override val config = object : ConfigSource {
                override fun settings() = this@Backend.settings
                override fun openBundle(name: String) =
                    QqBenchFileDescriptor.open(folder.resolve(name))
                override fun openAdaptation(name: String): ParcelFileDescriptor? = null
                override fun listen(onChanged: () -> Unit) = AutoCloseable {}
            }

            override fun hook(member: Executable, callbacks: HookCallbacks): AutoCloseable {
                hooks[member] = callbacks
                return AutoCloseable { hooks.remove(member, callbacks) }
            }

            override fun invokeOriginal(member: Executable, receiver: Any?, args: Array<Any?>): Any? =
                (member as Method).invoke(receiver, *args)

            override fun log(message: String, error: Throwable?) {
                if (error != null) {
                    System.err.println(message)
                    error.printStackTrace()
                    throw AssertionError(message, error)
                }
            }
        }
    }

    class Binder(private val root: View, self: Boolean, nativeSkin: Boolean, photo: Boolean = false) {
        private val message = Message(self, nativeSkin, photo)
        fun getHostView() = root
        fun handleUIState() {}
        fun item() = message
    }

    class Message(private val self: Boolean, private val nativeSkin: Boolean, private val photo: Boolean = false) {
        fun isSelf() = self
        fun getMsgRecord() = Record(nativeSkin, photo)
    }

    class Record(private val nativeSkin: Boolean, private val photo: Boolean) {
        fun getElements() = listOf(when { nativeSkin -> TextElement(); photo -> PicElement(); else -> FileElement() })
    }

    class FileElement { fun getFileElement() = this }
    class PicElement { fun getPicElement() = this }

    class TextElement {
        fun getTextElement() = this
    }

    class SkinFactory {
        fun info(context: android.content.Context, message: Message) = Any()
    }

    class Conversation(private val pinned: Boolean) {
        fun isPinned() = pinned
    }

    class RecentBackground {
        fun bind(item: Conversation, view: View) {}
    }

    class SystemTemplate { fun create(): View? = null }
    class MentionBinding { fun highlight(): SpannableString = SpannableString("") }

    companion object {
        private const val qqVoiceFile = "base-apk/decoded/res/drawable-xxhdpi/qui_play_filled_new.png"
        private val ROW_FILL = RecentBackground::class.java.getMethod("bind", Conversation::class.java, View::class.java)
        private val SKIN_INFO = SkinFactory::class.java.getMethod("info", android.content.Context::class.java, Message::class.java)
        private val SCROLL_DRAW = androidx.recyclerview.widget.RecyclerView::class.java.getMethod("draw", Canvas::class.java)
        private val SYSTEM_TIP = SystemTemplate::class.java.getMethod("create")
        private val MENTION = MentionBinding::class.java.getMethod("highlight")
        private val BIND = Binder::class.java.getMethod("handleUIState")

        private fun Method.descriptor(): String = "${declaringClass.descriptor()}->$name" +
            parameterTypes.joinToString(separator = "", prefix = "(", postfix = ")") { it.descriptor() } + returnType.descriptor()

        private fun Class<*>.descriptor(): String = when (this) {
            Void.TYPE -> "V"
            Boolean::class.javaPrimitiveType -> "Z"
            else -> "L${name.replace('.', '/')};"
        }
    }
}
