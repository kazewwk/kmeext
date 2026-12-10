package io.github.kazewwk.kmeext.adapter.qq

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.drawable.ColorDrawable
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import io.github.kazewwk.kmeext.visuallint.Frame
import io.github.kazewwk.kmeext.visuallint.Rule as VisualRule
import io.github.kazewwk.kmeext.visuallint.VisualLint
import io.github.kazewwk.kmeext.visuallint.VisualNinePatchShadow
import io.github.kazewwk.kmeext.visuallint.VisualReport
import io.github.kazewwk.kmeext.visuallint.referenceBubbleEdges
import io.github.kazewwk.kmeext.visuallint.screenshot
import io.github.kazewwk.kmeext.visuallint.withoutFrameworkAnimations
import io.github.kazewwk.kmeext.visuallint.withPressureFont
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.tencent.mobileqq.activity.aio.drawer.DrawerOnlineStatusView
import com.tencent.mobileqq.activity.home.chats.biz.MiniAppRefreshPart
import com.tencent.mobileqq.activity.MultiForwardActivity
import com.tencent.mobileqq.activity.QPublicFragmentActivity
import com.tencent.mobileqq.activity.SplashActivity
import com.tencent.mobileqq.widget.QQSettingMeFloatingViewV3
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import java.awt.image.BufferedImage
import java.io.File
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.time.Duration
import java.util.concurrent.TimeUnit
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.cbrt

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
    private val allScreens = homeScreens + listOf("home-refresh", "home-pull", "home-half", "home-open", "home-menu", "home-menu-closed",
        "chat-disabled", "chat-enabled", "drawer", "login", "splash", "assistant", "forward", "group-todo")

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
            val sharedRun = loaded.filterNot { it.id in setOf("kmeext.compat.rrine", "kmeext.sub.sakura") }
            capture(sharedRun.map { resolvedShot(it.id.substringAfterLast('.'), it, loaded, resolver) })
        }
    }

    @Test fun captureRrine() = captureIsolated("rrine", "kmeer.compat.rrine")

    @Test fun captureSakura() = captureIsolated("sakura", "kmeext.sub.sakura")

    private fun captureIsolated(label: String, id: String) {
        assumeTrue("Run with -PqqShotPhase=before or after", phase != null)
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            val theme = loaded.single { it.id == id }
            capture(listOf(resolvedShot(label, theme, loaded, resolver)))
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
                        val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
                        val search = (0 until content.childCount).map(content::getChildAt)
                            .filterIsInstance<QqHomeHeaderView>().firstOrNull()?.control("搜索")
                            ?: checkNotNull(signals.homeSearch)
                        val list = checkNotNull(fixture.list)
                        val searchPosition = IntArray(2).also(search::getLocationInWindow)
                        val columns = fixture.rows.map { row ->
                            val time = row.fill.tree().filterIsInstance<android.widget.TextView>().single {
                                it.text.toString().matches(Regex("[0-9]{2}:[0-9]{2}"))
                            }
                            listOf(row.avatar, row.name, time).map { view ->
                                IntArray(2).also(view::getLocationInWindow)[0]
                            }
                        }
                        for (column in 0..2) {
                            val x = columns.map { it[column] }
                            assertTrue("Column $column in dark=$dark shifts by more than 1dp: $x",
                                x.max() - x.min() <= fixture.dp(1))
                        }
                        return listOf(searchPosition[1], search.height, list.paddingTop, list.height) + columns.flatten()
                    }
                }
                assertEquals(geometry(false), geometry(true))
            } finally { samples.forEach { it.source.close() } }
        }
    }

    @Test fun kmeerChannelKeepsQQWallpaperTextAndNavigationNative() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.rrine")
        Host(temp.root, theme).use { host ->
            for (dark in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                host.show("home", dark)
                val fixture = host.show("channel", dark)
                host.awaitArtwork()
                val channel = checkNotNull(QqViewSignals(host.activity).channelRoot)
                assertEquals(fixture.secondary, (channel.background as ColorDrawable).color)
                assertEquals(fixture.ink, checkNotNull(fixture.title).currentTextColor)
                assertEquals(View.VISIBLE, fixture.tab.visibility)
                assertNull(host.surface("channel", theme).background)
                val content = host.activity.findViewById<View>(android.R.id.content)
                assertNull(content.control("展开快捷导航"))
                tap(content, fixture.tabButtons[0])
                assertEquals("conversation", fixture.lastClickedTab)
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
        assertTrue("$key source bitmap", source.sameAs(shown))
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
                                val input = layers.getDrawable(0) as? android.graphics.drawable.LayerDrawable ?: layers
                                val field = input.getDrawable(input.numberOfLayers - 1) as android.graphics.drawable.InsetDrawable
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

    @Test fun allFourNativeTabsCanBeTappedOnEveryKmeerBaseN4() = withThemes { loaded ->
        assumeTrue("The original adapter is captured separately", phase != "before")
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val destinations = mapOf("消息" to "conversation", "联系人" to "contacts", "动态" to "leba", "频道" to "频道")
        Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
            for (module in bases) {
                host.publish(resolver.resolve("kmeer.compat.$module"))
                for ((label, key) in destinations) {
                    val switchToMessages = label == "消息" && module in setOf("breeze", "rrine")
                    val fixture = host.show(if (switchToMessages) "contacts" else "home", false)
                    host.awaitArtwork()
                    val content = host.activity.findViewById<View>(android.R.id.content)
                    assertEquals("$module retained tabs", View.INVISIBLE, fixture.tab.visibility)
                    assertEquals(fixture.dp(54), fixture.tab.height)
                    assertEquals(0f, fixture.tab.translationY)
                    assertTrue(fixture.tabButtons.all { it.isEnabled && !it.isShown })
                    if (module in setOf("hana", "ocha", "rrine", "scarlet")) {
                        tap(content, checkNotNull(content.control("展开快捷导航")))
                        host.awaitNavigation()
                    }
                    val isPicker = label == "频道" && module in setOf("usagi", "amai", "breeze")
                    val prefix = when {
                        isPicker -> "QQ 标签："
                        module == "scarlet" -> "QQ "
                        else -> ""
                    }
                    if (isPicker) {
                        val target = checkNotNull(content.control(if (module == "breeze") "联系人" else "消息"))
                        tap(content, target, hold = true)
                        host.awaitNavigation()
                    }
                    val target = checkNotNull(content.control(prefix + label)) { "$module $label" }
                    assertTrue("$module $label must be shown", target.visibleOnScreen())
                    tap(content, target)
                    host.awaitNavigation()
                    assertEquals("$module $label must hit the native QQ target", key, fixture.lastClickedTab)
                    if (key == "频道") {
                        assertEquals("$module uses the native strip on the channel page", View.VISIBLE, fixture.tab.visibility)
                        tap(content, fixture.tabButtons[0])
                        host.awaitNavigation()
                        assertEquals("conversation", fixture.lastClickedTab)
                    }
                    host.assertNoHostErrors("$module $label")
                }
            }
        }
    }

    @Test fun flanSpaceOpensTheNativeQQFeed() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.scarlet")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            val activity = host.activity
            val route = Intent(Intent.ACTION_VIEW, Uri.parse("mqqapi://qzone/to_friend_feeds"))
                .setPackage(activity.packageName)
            val component = ComponentName(activity.packageName, "com.qzone.feed.FriendFeedActivity")
            val manager = shadowOf(activity.packageManager)
            manager.addActivityIfNotPresent(component)
            manager.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("mqqapi")
                addDataAuthority("qzone", null)
            })
            assertEquals(activity.packageName, route.resolveActivity(activity.packageManager)?.packageName)
            host.awaitArtwork()
            val content = activity.findViewById<View>(android.R.id.content)
            tap(content, checkNotNull(content.control("展开快捷导航")))
            host.awaitNavigation()
            tap(content, checkNotNull(content.control("QQ 动态")))
            val opened = checkNotNull(shadowOf(activity).nextStartedActivity)
            assertEquals(route.action, opened.action)
            assertEquals(route.data, opened.data)
            assertEquals(activity.packageName, opened.`package`)
            assertNull(fixture.lastClickedTab)
        }
    }

    @Test fun lingRadialSearchDelegatesToQqN4() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.rrine")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork()
            val content = host.activity.findViewById<View>(android.R.id.content)
            val launcher = checkNotNull(content.control("展开快捷导航"))
            tap(content, launcher)
            host.awaitNavigation()
            val header = (content as ViewGroup).homeHeader()
            val search = checkNotNull(content.control("搜索", exclude = header))
            assertEquals(launcher.qqWindowY() - fixture.dp(80), search.qqWindowY())
            tap(content, search)
            assertEquals("搜索", fixture.lastClickedHostControl)
        }
    }

    @Test fun retainedNativeNavigationFailsOpenAndDoesNotConsumeBackN4() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork()
            val params = fixture.tab.layoutParams
            val back = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK)
            val content = host.activity.findViewById<View>(android.R.id.content)
            // Dispatch on the same content root that receives coordinate events.
            val closedResult = content.dispatchKeyEvent(back)
            tap(content, checkNotNull(content.control("展开快捷导航")))
            host.awaitNavigation()
            assertEquals(closedResult, content.dispatchKeyEvent(back))
            assertEquals(null, fixture.lastClickedTab)
            fixture.tabButtons[2].setOnClickListener(null)
            host.awaitNavigation()
            assertEquals(View.VISIBLE, fixture.tab.visibility)
            assertSame(params, fixture.tab.layoutParams)
            assertEquals(1f, fixture.tab.alpha)
            assertNull(content.control("展开快捷导航"))
            assertNull(content.control("收起快捷导航"))
            tap(content, fixture.tabButtons[1])
            assertEquals("频道", fixture.lastClickedTab)
            host.assertNoHostErrors("restoring QQ tabs")
        }
    }

    @Test fun retainedTabBoundsKeepTheFoldControlAtTheListEdgeN5() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.rrine")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            val content = host.activity.findViewById<View>(android.R.id.content)
            val unfold = checkNotNull(content.control("展开会话列表"))
            assertTrue(unfold is android.widget.ImageView)
            val list = checkNotNull(fixture.list)
            val collapsed = list.height
            val buttonBounds = android.graphics.Rect()
            val listBounds = android.graphics.Rect()
            assertEquals(fixture.dp(100), unfold.width)
            assertEquals(fixture.dp(30), unfold.height)
            assertTrue(unfold.getGlobalVisibleRect(buttonBounds))
            assertTrue(list.getGlobalVisibleRect(listBounds))
            assertTrue("Fold control must stay below the native rows", buttonBounds.top >= listBounds.bottom)
            tap(content, unfold)
            host.awaitNavigation()
            assertTrue("Fold control expands the native QQ list", list.height > collapsed)
            tap(content, checkNotNull(content.control("折叠会话列表")))
            host.awaitNavigation()
            assertEquals("Fold control collapses the native QQ list again", collapsed, list.height)
        }
    }

    @Test fun unreadIsAccessibleWithoutVisibleNavigationBadgesN3c() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.scarlet")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
            fixture.tabButtons[0].contentDescription = "消息，未读 83 条"
            fixture.tabButtons[2].contentDescription = "联系人，未读 24 条"
            host.awaitNavigation()
            assertEquals(View.INVISIBLE, fixture.tab.visibility)
            val box = checkNotNull(content.homeHeader().control("消息盒子，99+条未读"))
            assertTrue(box.tree().filterIsInstance<ImageView>().count { it.visibleOnScreen() } >= 2)
            assertTrue(box.tree().none { it is android.widget.TextView })
            tap(content, checkNotNull(content.control("展开快捷导航")))
            host.awaitNavigation()
            val message = checkNotNull(content.control("QQ 消息，83条未读"))
            assertEquals(listOf("消息"), message.tree().filterIsInstance<android.widget.TextView>().map { it.text.toString() }.toList())
            fixture.tabButtons[0].contentDescription = "消息，未读 2 条"
            host.awaitNavigation()
            assertEquals("QQ 消息，2条未读", message.contentDescription)
        }
    }

    @Test fun flanMenuCoordinatesOpenNativeAndManagerIntentsN4b() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.scarlet")
        Host(temp.root, theme).use { host ->
            val packageManager = shadowOf(host.activity.packageManager)
            registerFlanActivities(host.activity)
            val content = host.activity.findViewById<View>(android.R.id.content)
            fun openMenu() {
                host.show("home", false)
                host.awaitArtwork()
                tap(content, checkNotNull(content.control("展开快捷导航")))
                host.awaitNavigation()
            }
            fun topRow(vararg labels: String): List<View> {
                val cells = labels.map { checkNotNull(content.control("QQ $it")) }
                val row = cells.first().parent as ViewGroup
                assertEquals(cells, (0 until row.childCount).map(row::getChildAt))
                assertTrue(cells.maxOf { it.width } - cells.minOf { it.width } <= 1)
                return cells
            }
            for ((label, target) in flanActivities) {
                openMenu()
                topRow("扫码", "频道", "模块", "设置")
                tap(content, checkNotNull(content.control("QQ $label")))
                val intent = checkNotNull(shadowOf(host.activity).nextStartedActivity)
                assertEquals(target, intent.component)
                when (label) {
                    "扫码" -> {
                        assertEquals("Conversation", intent.getStringExtra("from"))
                        assertTrue(intent.getLongExtra("start_time", 0) > 0)
                    }
                    "模块" -> assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
                    "设置" -> assertEquals("com.tencent.mobileqq.setting.main.MainSettingFragment",
                        intent.getStringExtra("public_fragment_class"))
                }
            }
            packageManager.removeActivity(flanActivities.getValue("模块"))
            openMenu()
            topRow("扫码", "频道", "模块", "设置")
            assertNull(content.control("QQ 添加"))
            val bottom = listOf("消息", "联系人", "动态").map { checkNotNull(content.control("QQ $it")) }
            assertEquals(1, bottom.map(View::getParent).distinct().size)
            assertTrue(bottom.zipWithNext().all { (a, b) -> a.left < b.left })
            tap(content, checkNotNull(content.control("QQ 频道")))
            assertNull(shadowOf(host.activity).nextStartedActivity)
            host.assertNoHostErrors("Flan activity shortcuts")
        }
    }

    @Test fun expandedMenuSurvivesThemeAndNightRoundTrips() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val scarlet = resolver.resolve("kmeer.compat.scarlet")
        val tea = resolver.resolve("kmeer.compat.ocha")
        Host(temp.root, scarlet, stillFrames = true).use { host ->
            host.show("home", false)
            host.awaitArtwork()
            val content = host.activity.findViewById<View>(android.R.id.content)
            fun menu() = content.renderedTree().filterIsInstance<QqKmeerNavigationView>().single()
            checkNotNull(content.control("展开快捷导航")).performClick()
            host.awaitNavigation()
            assertTrue(menu().menuExpanded)

            host.mode(true)
            assertTrue(menu().menuExpanded)
            host.publish(tea)
            host.awaitArtwork()
            assertFalse(menu().menuExpanded)
            host.publish(scarlet)
            host.awaitArtwork()
            assertTrue(menu().menuExpanded)
            host.mode(false)
            assertTrue(menu().menuExpanded)

            checkNotNull(content.control("收起快捷导航")).performClick()
            host.awaitNavigation()
            host.publish(tea)
            host.publish(scarlet)
            host.awaitArtwork()
            assertFalse(menu().menuExpanded)
        }
    }

    @Test fun floatingChannelMatchesTheOtherMenuControlsN4c() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
            for (module in listOf("hana", "ocha", "rrine")) {
                host.publish(resolver.resolve("kmeer.compat.$module"))
                val fixture = host.show("home", false)
                host.awaitArtwork()
                val content = host.activity.findViewById<View>(android.R.id.content)
                val launcher = checkNotNull(content.control("展开快捷导航"))
                val navigation = launcher.parent as View
                tap(content, launcher)
                host.awaitNavigation()
                val radial = module == "rrine"
                val labels = if (radial) listOf("联系人", "搜索", "动态", "频道")
                    else listOf("消息", "联系人", "动态", "频道")
                val entries = labels.map { checkNotNull(navigation.control(it)) }
                val channel = entries.last()
                val size = fixture.dp(if (radial) 80 else 76)
                assertTrue(entries.all { it.width == size && it.height == size })
                assertEquals(listOf(500L, 450L, 400L, 350L), entries.map { it.animate().duration })
                if (radial) {
                    val space = entries[2]
                    assertEquals(space.top, channel.top)
                    assertEquals(size, space.left - channel.left)
                    assertEquals(size, launcher.left - space.left)
                } else {
                    assertTrue(entries.all { it.left == launcher.left })
                    assertEquals(listOf(size, size, size), entries.zipWithNext { a, b -> b.top - a.top })
                    assertEquals(size + fixture.dp(8), launcher.top - channel.top)
                }
                val sample = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                try {
                    // Sample the centre-left of the disc, beyond the edge of the mint artwork.
                    val canvas = Canvas(sample).apply {
                        translate(-(channel.width / 2f - fixture.dp(22)), -channel.height / 2f)
                    }
                    channel.draw(canvas)
                    assertEquals(Color.WHITE, sample.getPixel(0, 0))
                } finally {
                    sample.recycle()
                }
                tap(content, channel)
                assertEquals("频道", fixture.lastClickedTab)
            }
        }
    }

    @Test fun railArtworkAndSelectionStayIndependentN4b() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        Host(temp.root, resolver.resolve("kmeer.compat.usagi")).use { host ->
            for (module in listOf("usagi", "amai", "breeze")) for (dark in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                host.publish(resolver.resolve("kmeer.compat.$module"))
                val breeze = module == "breeze"
                val fixture = host.show(if (breeze) "discover" else "home", dark)
                host.awaitArtwork()
                val content = host.activity.findViewById<View>(android.R.id.content)
                val selected = checkNotNull(content.control(if (breeze) "动态" else "消息"))
                val rail = selected.parents().drop(2).first()
                val dot = rail.tree().single { it.tag == "qq-navigation-selected-dot" }
                assertSame(selected.parent, dot.parent)
                assertEquals(fixture.dp(6), dot.width)
                assertEquals(dot.width, dot.height)
                val image = selected.tree().filterIsInstance<ImageView>().single()
                val drawable = image.drawable as BitmapDrawable
                val slot = if (breeze) "kj" else "xx"
                val original = BitmapFactory.decodeFile(themes.resolve(
                    "kmeer.compat.$module/assets/kmeer/home_tab_ico_$slot.qhd.png").absolutePath)
                val pigment = original.getPixel(original.width / 2, original.height / 2)
                try {
                    assertTrue("$module $dark navigation must keep the supplied pigment", original.sameAs(drawable.bitmap))
                } finally {
                    original.recycle()
                }
                assertNull(drawable.colorFilter)
                assertNull(image.colorFilter)
                assertTrue("$module $dark rail selection contrast", navigationDotContrast(content, dot) >= 3.0)
                val dotColor = checkNotNull((dot.background as GradientDrawable).color).defaultColor
                val sourceHsv = FloatArray(3).also { Color.colorToHSV(pigment, it) }
                val dotHsv = FloatArray(3).also { Color.colorToHSV(dotColor, it) }
                val hueDistance = kotlin.math.abs(sourceHsv[0] - dotHsv[0])
                assertTrue("$module $dark dot hue matches the selected icon", minOf(hueDistance, 360f - hueDistance) < 2f)
                assertTrue("$module $dark dot brightness", if (dark) dotHsv[2] >= sourceHsv[2] else dotHsv[2] < sourceHsv[2])
            }
        }
    }

    private val flanActivities = linkedMapOf(
        "扫码" to ComponentName("com.tencent.mobileqq", "com.tencent.mobileqq.qrscan.activity.ScannerActivity"),
        "模块" to ComponentName("io.github.kazewwk.kmeext", "io.github.kazewwk.kmeext.ui.MainActivity"),
        "设置" to ComponentName("com.tencent.mobileqq", "com.tencent.mobileqq.activity.QPublicFragmentActivity"),
    )

    private fun registerFlanActivities(activity: Activity) {
        val manager = shadowOf(activity.packageManager)
        for ((label, component) in flanActivities) {
            val info = manager.addActivityIfNotPresent(component)
            info.exported = label == "模块"
            manager.addOrUpdateActivity(info)
        }
    }

    private fun tap(root: View, target: View, hold: Boolean = false, verifyPress: Boolean = false) {
        val position = IntArray(2).also(target::getLocationInWindow)
        val origin = IntArray(2).also(root::getLocationInWindow)
        val x = position[0] - origin[0] + target.width / 2f
        val y = position[1] - origin[1] + target.height / 2f
        val down = SystemClock.uptimeMillis()
        fun dispatch(action: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            try {
                root.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
        dispatch(MotionEvent.ACTION_DOWN)
        val main = shadowOf(Looper.getMainLooper())
        if (verifyPress) {
            val artwork = (target as ViewGroup).getChildAt(0)
            main.idleFor(Duration.ofMillis(120))
            assertTrue("The coordinate reached the press target", target.isPressed)
            assertEquals(200L, artwork.animate().duration)
            repeat(16) { main.idleFor(Duration.ofMillis(16)) }
            assertEquals(.8f, artwork.scaleX, .025f)
            assertEquals(.8f, artwork.scaleY, .025f)
        } else main.idleFor(Duration.ofMillis(if (hold) 650 else 32))
        dispatch(MotionEvent.ACTION_UP)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(48))
    }

    @Test fun halfOpenMiniAppsHidesTheHomeUnderlayAndStillChecksVisibleControls() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.ocha")
        Host(temp.root, theme, stillFrames = true).use { host ->
            val fixture = host.show("home-half", false)
            host.awaitArtwork()
            assertFalse(checkNotNull(fixture.list).isShown)
            assertFalse(fixture.root.tree().single { it.isType(QqFinders.SEARCH_BAR) }.isShown)
            assertFalse(fixture.root.tree().first { it.isType(QqPages.TOP_TITLE) }.isShown)
            val decor = host.activity.window.decorView
            val scene = fixture.visualScene(decor, "home-half", kmeerHome = true)
            assertFalse(scene.controls.any { it.role == "search" })
            val weather = scene.controls.first { it.role == "mini-app-0" }.view
            tap(decor, weather)
            assertEquals("天气", fixture.lastClickedHostControl)
            fun v5Failures() = screenshot(decor).let { bitmap ->
                try {
                    io.github.kazewwk.kmeext.visuallint.VisualLint(scene, bitmap).inspect().findings
                        .filter { it.rule == io.github.kazewwk.kmeext.visuallint.Rule.V5 }
                } finally { bitmap.recycle() }
            }
            val visibleFindings = v5Failures()
            assertTrue(visibleFindings.toString(), visibleFindings.isEmpty())
            weather.visibility = View.INVISIBLE
            assertTrue(v5Failures().any { "mini-app-0" in it.measured })
            val restored = host.show("home", false)
            host.awaitArtwork()
            assertTrue(checkNotNull(restored.list).isShown)
        }
    }

    @Test fun pulledKmeerHomeKeepsTheGestureAndHidesTheNativeCaption() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.amai")
        Host(temp.root, theme, stillFrames = true).use { host ->
            val fixture = host.show("home-pull", false)
            host.awaitArtwork()
            val tip = fixture.root.tree().filterIsInstance<TextView>().single { it.text == "松开刷新" }
            val header = tip.parent as View
            assertEquals(0f, header.alpha)
            assertTrue(header.isShown)
            assertTrue(checkNotNull(fixture.list).isShown)
        }
    }

    @Test fun loginSurfacesSurviveNightRoundTrip() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.breeze")
        RuntimeEnvironment.setQualifiers("+night")
        Host(temp.root, theme, stillFrames = true).use { host ->
            host.show("login", true)
            host.awaitArtwork()
            val signals = QqViewSignals(host.activity)
            val button = signals.loginButton as TextView
            fun buttonPlate(): Int {
                val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                return try {
                    val canvas = Canvas(bitmap)
                    canvas.translate(-button.width / 2f, -button.height / 6f)
                    button.draw(canvas)
                    bitmap.getPixel(0, 0)
                } finally {
                    bitmap.recycle()
                }
            }
            val before = buttonPlate()
            assertTrue("The dark button has an opaque theme surface", Color.alpha(before) == 255)
            host.mode(false)
            host.mode(true)
            assertEquals(before, buttonPlate())
            button.isEnabled = false
            assertTrue(ColorContrast.ratio(ThemeColor(button.currentTextColor), ThemeColor(buttonPlate())) >= 4.5)
        }
    }

    @Test fun floatingNavigationDispatchesOnlyItsOwnControls() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork()
            val content = host.activity.findViewById<View>(android.R.id.content)
            val launcher = checkNotNull(content.control("展开快捷导航"))
            assertTrue(launcher.performClick())
            host.awaitArtwork()
            host.mode(true)
            host.mode(false)
            assertNotNull("The active menu survives a night-mode round trip", content.control("收起快捷导航"))
            val first = fixture.rows.first().row
            val position = IntArray(2).also(first::getLocationInWindow)
            val origin = IntArray(2).also(content::getLocationInWindow)
            val now = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                MotionEvent.obtain(now, now, action, (position[0] - origin[0] + fixture.dp(36)).toFloat(),
                    position[1] - origin[1] + first.height / 2f, 0).also {
                    content.dispatchTouchEvent(it)
                    it.recycle()
                }
            }
            host.awaitArtwork()
            assertEquals("静物摄影", fixture.lastClickedHostControl)
            val contacts = checkNotNull(content.control("联系人", exclude = fixture.tab))
            assertTrue(contacts.performClick())
            host.awaitArtwork()
            assertEquals("contacts", fixture.lastClickedTab)
            assertNull(content.control("收起快捷导航"))
        }
    }

    @Test fun loginDrawerAndSecondaryKeepTheirHostActions() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val login = host.show("login", false)
            val button = login.root.tree().filterIsInstance<Button>().single { it.text == "登录" }
            assertTrue(button.performClick())
            assertEquals("登录", login.lastClickedHostControl)
            val drawer = host.show("drawer", false)
            for (name in listOf("个人资料", "编辑签名", "切换账号", "打卡", "扫一扫", "群聊", "QQ钱包", "文件", "收藏")) {
                val label = drawer.root.tree().filterIsInstance<android.widget.TextView>().single { it.text == name }
                val target = label.parents().first(View::hasOnClickListeners)
                assertTrue("$name must remain clickable", target.performClick())
                assertEquals(name, drawer.lastClickedHostControl)
            }
            val assistant = host.show("assistant", false)
            val content = host.activity.findViewById<View>(android.R.id.content)
            val header = checkNotNull(content.findViewWithTag<View>("kmeext-qzs-header"))
            assertEquals(assistant.dp(110), header.height)
            val fold = checkNotNull(header.findViewWithTag<View>("kmeext-qzs-fold"))
            val list = checkNotNull(assistant.list)
            assertEquals(assistant.dp(400), list.height)
            tap(content, fold)
            host.awaitArtwork()
            assertTrue(list.height > assistant.dp(400))
            tap(content, fold)
            host.awaitArtwork()
            assertEquals(assistant.dp(400), list.height)
            tap(content, checkNotNull(header.control("返回")))
            assertEquals("返回", assistant.lastClickedHostControl)
            assertEquals(false, assistant.list?.isVerticalScrollBarEnabled)
        }
    }

    @Test fun miniAppsSwitchKeepsNativeRefreshAndCanReopenWithoutRestart() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home-n8", false)
            val part = checkNotNull(fixture.miniApps)
            val refreshText = fixture.root.tree().filterIsInstance<TextView>().single { it.text == "松开刷新" }
            assertEquals(fixture.muted, refreshText.currentTextColor)
            assertFalse(part.twoLevelEnabled)
            host.requestMiniApps(part, true)
            assertFalse(part.twoLevelEnabled)
            pullMiniApps(fixture)
            assertEquals(1, part.refreshes)
            assertEquals(View.INVISIBLE, fixture.panel?.visibility)

            host.publish(theme, KmeerLab(display = KmeerLab.Display(pullDownMiniApps = true)))
            host.awaitArtwork()
            assertTrue(part.twoLevelEnabled)
            host.requestMiniApps(part, false)
            assertFalse(part.twoLevelEnabled)
            host.requestMiniApps(part, true)
            pullMiniApps(fixture)
            host.awaitArtwork()
            val panel = checkNotNull(fixture.panel)
            assertEquals(View.VISIBLE, panel.visibility)
            val nativeTitle = fixture.root.tree().first { it.isType(QqPages.TOP_TITLE) }
            assertFalse(nativeTitle.isShown)
            assertFalse(checkNotNull(fixture.list).isShown)
            val label = panel.tree().filterIsInstance<TextView>().first { it.text == "天气" }
            for (view in label.parents().drop(1).takeWhile { it !== panel }) {
                val fill = view.background
                val color = when (fill) {
                    is ColorDrawable -> fill.color
                    is GradientDrawable -> fill.color?.defaultColor
                    null -> Color.TRANSPARENT
                    else -> null
                }
                assertEquals("Transparent mini-app surface on ${view.javaClass.simpleName}", Color.TRANSPARENT, color)
            }
            tap(host.activity.findViewById(android.R.id.content), label.parents().first(View::hasOnClickListeners))
            assertEquals("天气", fixture.lastClickedHostControl)

            host.publish(theme)
            host.awaitArtwork()
            assertTrue(part.twoLevelEnabled)
            checkNotNull(fixture.closeMiniApps).invoke()
            host.awaitArtwork()
            assertFalse(part.twoLevelEnabled)
            pullMiniApps(fixture)
            assertEquals(2, part.refreshes)
            // When navigation can no longer mount, the original header and list must be usable.
            fixture.tabButtons[2].setOnClickListener(null)
            host.awaitNavigation()
            assertTrue(nativeTitle.isShown)
            assertTrue(checkNotNull(fixture.list).isShown)
            host.assertNoHostErrors("mini-app switch")
        }
    }

    private fun pullMiniApps(fixture: QqRenderFixture) {
        val refresh = checkNotNull(fixture.miniAppsRefresh)
        val start = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN to 20, MotionEvent.ACTION_MOVE to 240, MotionEvent.ACTION_UP to 240)
            .forEach { (action, y) ->
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, fixture.dp(40).toFloat(),
                    fixture.dp(y).toFloat(), 0)
                try { assertTrue(refresh.dispatchTouchEvent(event)) } finally { event.recycle() }
            }
    }

    @Test fun pageAvatarBackplatesKeepQqProfileNavigation() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val hana = resolver.resolve("kmeer.compat.hana")
        Host(temp.root, hana).use { host ->
            val settings = host.show("settings", false)
            var content = host.activity.findViewById<View>(android.R.id.content)
            host.awaitArtwork(650)
            val image = settings.root.tree().filterIsInstance<ImageView>().first {
                it.contentDescription == "头像" && it.background is QqAvatarPlateDrawable
            }
            assertEquals(settings.dp(70), (image.background as QqAvatarPlateDrawable).size)
            assertEquals(settings.dp(70), image.width)
            assertEquals(settings.dp(50), image.width - image.paddingLeft - image.paddingRight)
            assertEquals(settings.dp(50), image.height - image.paddingTop - image.paddingBottom)
            val original = image.drawable
            assertNotNull(original)
            tap(content, image)
            assertEquals("头像", settings.lastClickedHostControl)
            assertSame(original, image.drawable)

            for ((module, frameDp, portraitDp) in listOf(Triple("hana", 68, 62), Triple("scarlet", 62, 42))) {
                host.publish(resolver.resolve("kmeer.compat.$module"))
                val drawer = host.show("drawer", false)
                content = host.activity.findViewById(android.R.id.content)
                val avatar = checkNotNull(content.findViewWithTag<View>("kmeext-drawer-avatar"))
                val face = checkNotNull(avatar.findViewWithTag<ImageView>("kmeext-drawer-portrait"))
                val native = checkNotNull(QqViewSignals(host.activity).drawer)
                val nativeImage = native.tree().filterIsInstance<ImageView>().first(View::isQqAvatarImage)
                val nativePortrait = nativeImage.drawable
                assertNotNull(nativePortrait)
                assertNotNull(face.drawable)
                assertEquals(drawer.dp(frameDp), avatar.width)
                assertEquals(drawer.dp(portraitDp), face.width)
                assertEquals(drawer.dp(portraitDp), face.height)
                tap(content, avatar)
                assertEquals("qq.fixture.drawer.个人资料", shadowOf(host.activity).nextStartedActivity.action)
                assertSame(nativePortrait, nativeImage.drawable)
                host.assertNoHostErrors(module)
            }
        }
    }

    @Test fun drawerWithoutAQqHelpEntryShowsSettingsOnce() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
            // QQ 9.3.90 (device, 2026-12-10) has no help entry in its drawer.
            host.show("drawer", false) {
                val footer = root.findViewWithTag<ViewGroup>("native-drawer-footer")
                val help = footer.tree().filterIsInstance<TextView>().single { it.text.toString() == "帮助" }
                footer.removeView(help.parent as View)
            }
            val content = host.activity.findViewById<View>(android.R.id.content)
            val layer = checkNotNull(content.findViewWithTag<QqKmeerDrawerView>("kmeext-drawer"))
            val captions = layer.tree().filter(View::isShown).filterIsInstance<TextView>().map { it.text.toString() }
            assertEquals(1, captions.count { it == "设置" })
            val slot = checkNotNull(layer.findViewWithTag<View>("kmeext-drawer:help"))
            assertTrue(slot.tree().filterIsInstance<TextView>().any { it.text.toString() == "个人资料" })
            tap(content, slot)
            assertEquals("qq.fixture.drawer.个人资料", shadowOf(host.activity).nextStartedActivity.action)
            host.assertNoHostErrors("hana")
        }
    }

    @Test fun drawerCoordinatesDispatchThroughQqAndManager() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val theme = resolver.resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            registerFlanActivities(host.activity)
            val fixture = host.show("drawer", false)
            val content = host.activity.findViewById<View>(android.R.id.content)
            val layer = checkNotNull(content.findViewWithTag<QqKmeerDrawerView>("kmeext-drawer"))
            val native = checkNotNull(QqViewSignals(host.activity).drawer)
            assertEquals(0f, native.alpha)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, native.importantForAccessibility)
            fun click(role: String) {
                tap(content, checkNotNull(layer.findViewWithTag<View>("kmeext-drawer:$role")) { role })
            }
            val intents = shadowOf(host.activity)
            val nativeEntries = mapOf("profile" to "个人资料", "signature" to "编辑签名", "checkIn" to "打卡",
                "scan" to "扫一扫", "groups" to "发起群聊", "wallet" to "QQ钱包", "files" to "文件",
                "favorites" to "收藏", "settings" to "设置")
            for ((role, label) in nativeEntries) {
                click(role)
                val next = checkNotNull(intents.nextStartedActivity) { role }
                assertEquals("qq.fixture.drawer.$label", next.action)
                assertEquals(host.activity.packageName, next.`package`)
            }
            for ((role, destination) in mapOf("help" to "帮助", "lab" to "切换账号")) {
                click(role)
                assertEquals("qq.fixture.drawer.$destination", intents.nextStartedActivity.action)
            }
            tap(content, checkNotNull(layer.control("头像")), hold = true)
            assertEquals("qq.fixture.drawer.切换账号", intents.nextStartedActivity.action)
            click("mod")
            val moduleIntent = checkNotNull(intents.nextStartedActivity)
            assertEquals("io.github.kazewwk.kmeext.ui.MainActivity", moduleIntent.component?.className)
            assertEquals("hana", moduleIntent.getStringExtra("io.github.kazewwk.kmeext.drawer.module"))
            for (item in listOf("我的会员", "群聊", "个性装扮")) {
                click("more")
                tap(content, checkNotNull(layer.findViewWithTag<View>("kmeext-drawer-extra:$item")))
                assertEquals("qq.fixture.drawer.${item.removePrefix("QQ ")}", intents.nextStartedActivity.action)
            }
            click("more")
            val back = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK)
            assertTrue(content.dispatchKeyEvent(back))
            assertNull(layer.findViewWithTag<View>("kmeext-drawer-more-panel"))
            assertEquals(View.VISIBLE, native.visibility)
            assertTrue(content.dispatchKeyEvent(back))
            assertEquals(View.INVISIBLE, native.visibility)
            assertEquals("返回", fixture.lastClickedHostControl)
            host.awaitNavigation()
            assertNull(content.findViewWithTag<View>("kmeext-drawer"))
            assertEquals(1f, native.alpha)

            host.show("drawer", false)
            tap(content, checkNotNull(content.findViewWithTag<View>("kmeext-drawer:close")))
            host.awaitNavigation()
            assertNull(content.findViewWithTag<View>("kmeext-drawer"))
            host.assertNoHostErrors("drawer coordinates")
        }
    }

    @Test fun everyBuiltInDrawerKeepsItsActionsReachableByCoordinates() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val initial = resolver.resolve("kmeer.compat.hana")
        Host(temp.root, initial).use { host ->
            val nativeLabels = mapOf(
                "profile" to "个人资料", "signature" to "编辑签名", "checkIn" to "打卡", "scan" to "扫一扫",
                "groups" to "发起群聊", "wallet" to "QQ钱包", "files" to "文件", "favorites" to "收藏", "settings" to "设置",
            )
            val appendixTitles = mapOf("groups" to "发起群聊", "signature" to "编辑签名", "scan" to "扫码", "help" to "帮助")
            for (module in QQ_REPLACEMENT_DRAWERS) {
                host.publish(resolver.resolve("kmeer.compat.$module"))
                host.show("drawer", false)
                val root = host.activity.findViewById<View>(android.R.id.content)
                val drawer = checkNotNull(root.findViewWithTag<View>("kmeext-drawer")) { module }
                val intents = shadowOf(host.activity)
                val close = drawer.findViewWithTag<View>("kmeext-drawer:close")
                assertEquals(module, module in setOf("hana", "amai", "ocha"), close != null)
                verifyDrawerMoreIcon(module, drawer)
                verifyDrawerMorePosition(module, drawer, root)

                fun press(view: View) {
                    view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
                    host.awaitNavigation()
                    assertTrue("$module ${view.tag} at ${view.top}", view.visibleOnScreen())
                    tap(root, view)
                }

                fun pressTag(tag: String) = press(checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer:$tag")) {
                    "$module $tag"
                })

                fun pressExtra(name: String) {
                    pressTag("more")
                    host.awaitNavigation()
                    val extra = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer-extra:$name")) { "$module $name" }
                    press(extra)
                }

                if (module == "rrine") pressTag("expand")
                for ((role, label) in nativeLabels) {
                    val direct = drawer.findViewWithTag<View>("kmeext-drawer:$role")
                    if (direct != null) press(direct) else pressExtra(appendixTitles.getValue(role))
                    val next = checkNotNull(intents.nextStartedActivity) { "$module $role" }
                    assertEquals("$module $role", "qq.fixture.drawer.$label", next.action)
                }
                for ((role, destination) in mapOf("help" to "帮助", "lab" to "切换账号")) {
                    val direct = drawer.findViewWithTag<View>("kmeext-drawer:$role")
                    if (direct != null) press(direct)
                    else if (role == "help") pressExtra(appendixTitles.getValue(role))
                    else continue
                    val next = checkNotNull(intents.nextStartedActivity) { "$module $role" }
                    assertEquals("$module $role", "qq.fixture.drawer.$destination", next.action)
                }
                drawer.findViewWithTag<View>("kmeext-drawer:refresh")?.let { refresh ->
                    val illustration = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer-illustration"))
                    val before = illustration.background
                    press(refresh)
                    assertTrue(before !== illustration.background)
                    assertNull(intents.nextStartedActivity)
                }
                val avatar = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer-avatar"))
                avatar.requestRectangleOnScreen(Rect(0, 0, avatar.width, avatar.height), true)
                tap(root, avatar, hold = true)
                assertEquals("qq.fixture.drawer.切换账号", intents.nextStartedActivity.action)
                for (item in listOf("我的会员", "群聊", "个性装扮")) {
                    pressExtra(item)
                    assertEquals("qq.fixture.drawer.${item.removePrefix("QQ ")}", intents.nextStartedActivity.action)
                }
                assertTrue("$module native back", root.dispatchKeyEvent(
                    android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK)))
                host.awaitNavigation()
                assertNull("$module close", root.findViewWithTag<View>("kmeext-drawer"))
                host.assertNoHostErrors(module)
            }
        }
    }

    private fun verifyDrawerMoreIcon(module: String, drawer: View, builtIn: Boolean = true) {
        val more = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer:more")) { module }
        val icon = more.tree().filterIsInstance<ImageView>().first()
        val drawable = checkNotNull(icon.drawable)
        assertNull("$module drawable filter", drawable.colorFilter)
        assertNull("$module image tint", icon.imageTintList)
        val colors = qqFilledSvgPaths("/kmeext-qq-drawer/$module/side_more.svg").takeLast(2).map { it.second }
        assertTrue("$module needs a distinct plate and glyph", colors[0] != colors[1])
        val area = Rect(drawable.bounds)
        val bitmap = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
        try {
            drawable.setBounds(0, 0, 50, 50)
            drawable.draw(Canvas(bitmap))
            val artwork = (drawable as? io.github.kazewwk.kmeext.render.ArtworkDrawable)?.drawable ?: drawable
            if (module != "rrine" || artwork !is android.graphics.drawable.BitmapDrawable) {
                assertEquals("$module authored plate", colors[0], bitmap.getPixel(25, 15))
                assertEquals("$module authored ink", colors[1], bitmap.getPixel(25, 25))
            }
            if (builtIn) {
                val (role, plateY, inkY) = when (module) {
                    "rrine" -> Triple("checkIn", 16, 25)
                    "usagi" -> Triple("settings", 9, 19)
                    "scarlet" -> Triple("mod", 9, 25)
                    "amai" -> Triple("help", 9, 25)
                    "breeze" -> Triple("groups", 9, 25)
                    else -> Triple("checkIn", 14, 25)
                }
                val peer = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer:$role"))
                    .tree().filterIsInstance<ImageView>().first().drawable
                val peerBounds = Rect(peer.bounds)
                val neighbor = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
                try {
                    peer.setBounds(0, 0, 50, 50)
                    peer.draw(Canvas(neighbor))
                    val outer = Color.luminance(neighbor.getPixel(25, plateY))
                    val glyph = Color.luminance(neighbor.getPixel(25, inkY))
                    assertTrue("$module authored neighbor has distinct ink and plate", kotlin.math.abs(outer - glyph) > .05)
                    assertEquals("$module More bright/dark order", outer > glyph,
                        Color.luminance(colors[0]) > Color.luminance(colors[1]))
                } finally {
                    peer.bounds = peerBounds
                    neighbor.recycle()
                }
            }
        } finally {
            drawable.bounds = area
            bitmap.recycle()
        }
    }

    private fun verifyDrawerMorePosition(module: String, drawer: View, root: View) {
        fun control(role: String) = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer:$role")) { "$module $role" }
        fun x(view: View) = IntArray(2).also(view::getLocationInWindow)[0]
        fun y(view: View) = IntArray(2).also(view::getLocationInWindow)[1]
        val more = control("more")
        val clock = control("checkIn")
        when (module) {
            "hana" -> {
                val lab = control("lab")
                assertEquals(y(lab), y(more))
                assertEquals(lab.width, more.width)
                assertEquals(x(clock) - x(lab), x(lab) - x(more))
            }
            "usagi" -> {
                val settings = control("settings")
                val capsule = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer-profile"))
                assertEquals(y(clock), y(more))
                assertEquals(y(settings), y(more))
                assertEquals(clock.width, more.width)
                val slot = (45 * drawer.resources.displayMetrics.density).toInt()
                // Pixel rounding of independent dp offsets can change a slot by one pixel.
                assertTrue(kotlin.math.abs(x(settings) - x(clock) - slot) <= 1)
                assertTrue(kotlin.math.abs(x(more) - x(settings) - slot) <= 1)
                val inset = (15 * drawer.resources.displayMetrics.density).toInt()
                for (badge in listOf(clock, settings, more)) {
                    assertSame(capsule, badge.parent)
                    assertTrue(x(badge) >= x(capsule) + inset)
                    assertTrue(x(badge) + badge.width <= x(capsule) + capsule.width - inset)
                    assertTrue(y(badge) >= y(capsule) + inset)
                    assertTrue(y(badge) + badge.height <= y(capsule) + capsule.height - inset)
                }
            }
            "ocha" -> {
                assertEquals(y(clock), y(more))
                assertEquals(clock.width, more.width)
                assertTrue(x(more) > x(clock))
            }
            "rrine" -> {
                assertEquals(x(clock), x(more))
                assertEquals(clock.height, more.height)
                assertEquals(y(clock) + clock.height, y(more))
            }
            "scarlet" -> {
                val mod = control("mod") as ViewGroup
                assertEquals(x(mod), x(more))
                val words = (more as ViewGroup).getChildAt(3)
                assertEquals(x(mod.getChildAt(3)), x(words))
            }
            "amai", "breeze" -> {
                val previous = control(if (module == "amai") "help" else "groups")
                assertSame(previous.parent, more.parent)
                assertEquals(previous.height, more.height)
                assertEquals(y(previous) + previous.height, y(more))
            }
        }
        more.requestRectangleOnScreen(Rect(0, 0, more.width, more.height), true)
        tap(root, more)
        assertNotNull("$module overflow", drawer.findViewWithTag<View>("kmeext-drawer-more-panel"))
        assertTrue(root.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK)))
    }

    @Test fun drawerBindingFailureRetainsNativeControls() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("drawer", false) {
                val profile = checkNotNull(root.findViewWithTag<View>("native-drawer-profile"))
                (profile.parent as ViewGroup).removeView(profile)
            }
            val native = checkNotNull(QqViewSignals(host.activity).drawer)
            assertNull(fixture.root.findViewWithTag<View>("kmeext-drawer"))
            assertEquals(1f, native.alpha)
            val wallet = native.tree().filterIsInstance<TextView>().single { it.text == "QQ钱包" }
            tap(fixture.root, wallet)
            assertEquals("qq.fixture.drawer.QQ钱包", shadowOf(host.activity).nextStartedActivity.action)

            host.show("drawer", false)
            val content = host.activity.findViewById<View>(android.R.id.content)
            val nativeDrawer = checkNotNull(QqViewSignals(host.activity).drawer)
            val retainedWallet = nativeDrawer.tree().filterIsInstance<TextView>().single { it.text == "QQ钱包" }
            retainedWallet.parents().first(View::hasOnClickListeners).setOnClickListener { error("Fixture proxy failed") }
            tap(content, checkNotNull(content.findViewWithTag<View>("kmeext-drawer:wallet")))
            host.awaitNavigation()
            assertNull(content.findViewWithTag<View>("kmeext-drawer"))
            assertEquals(1f, nativeDrawer.alpha)
        }
    }

    @Test fun drawerReadsAPlainNicknameBesideThePortraitAfterAColdStart() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            // QQ 9.3.90 right after a cold start: the online status sits in the top bar, apart from the card, and the
            // nickname is plain text beside the portrait.
            val fixture = host.show("drawer", false) {
                val profile = checkNotNull(root.findViewWithTag<FrameLayout>("native-drawer-profile"))
                val status = profile.tree().first { it is DrawerOnlineStatusView }
                profile.removeView(status)
                val drawer = root.tree().first { it is QQSettingMeFloatingViewV3 } as FrameLayout
                val bar = FrameLayout(activity)
                drawer.put(bar, height = 25, start = 24, top = 4)
                bar.addView(status, FrameLayout.LayoutParams(-1, -1))
                val name = profile.tree().filterIsInstance<TextView>().single { it.text == "南星" }
                (name.layoutParams as FrameLayout.LayoutParams).apply {
                    leftMargin = dp(110)
                    topMargin = dp(40)
                }
            }
            val layer = checkNotNull(fixture.root.findViewWithTag<View>("kmeext-drawer")) { "the drawer kept QQ's own" }
            assertTrue(layer.tree().filterIsInstance<TextView>().any { it.text.toString() == "南星" })
        }
    }

    @Test fun pageBuildsKeepTheBarFlagsQqSetsInBetween() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            host.show("main", false)
            val decor = host.activity.window.decorView
            // QQ lays its pages out under the bars on its own while the drawer opens; restoring an older snapshot of
            // the flags pushed the drawer below a black status bar for a frame.
            val layout = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            decor.systemUiVisibility = decor.systemUiVisibility or layout
            host.show("drawer", false)
            assertEquals(layout, decor.systemUiVisibility and layout)
            host.show("main", false)
            assertEquals(layout, decor.systemUiVisibility and layout)
        }
    }

    @Test fun drawerCheckInIconReadsTheLiveQqLabel() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            host.show("drawer", false)
            val nativeClock = checkNotNull(QqViewSignals(host.activity).drawer).tree().filterIsInstance<TextView>()
                .single { it.text == "打卡" }
            val root = host.activity.findViewById<View>(android.R.id.content)
            fun state(text: String, caption: String) {
                nativeClock.text = text
                host.awaitArtwork(100)
                assertEquals(caption, root.findViewWithTag<View>("kmeext-drawer:checkIn")?.contentDescription)
            }
            state("已打卡", "已打卡")
            state("去打卡", "打卡")
        }
    }

    @Test fun rrineDrawerExpandsAndOpensItsQqShortcuts() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.rrine")
        Host(temp.root, theme).use { host ->
            host.show("drawer", false)
            val content = host.activity.findViewById<View>(android.R.id.content)
            val expand = checkNotNull(content.findViewWithTag<View>("kmeext-drawer:expand"))
            val tray = checkNotNull(content.findViewWithTag<View>("kmeext-drawer-group-2"))
            assertEquals(View.GONE, tray.visibility)
            tap(content, expand)
            host.awaitNavigation()
            assertEquals(View.VISIBLE, tray.visibility)
            for ((role, caption) in listOf("wallet" to "QQ钱包", "files" to "文件", "favorites" to "收藏")) {
                tap(content, checkNotNull(tray.findViewWithTag<View>("kmeext-drawer:$role")))
                assertEquals("qq.fixture.drawer.$caption", shadowOf(host.activity).nextStartedActivity.action)
            }
            tap(content, expand)
            assertEquals(View.GONE, tray.visibility)
            host.assertNoHostErrors("Rrine drawer")
        }
    }

    @Test fun raisedDarkCardsKeepTheirHueAndSitSevenLabPointsAboveThePanel() {
        val panel = 0xff271f1b.toInt()
        for (light in listOf(0xfffff7ee.toInt(), 0xffffefef.toInt())) {
            val raised = qqRaisedDarkCardColor(light, panel)
            val before = FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(light, it) }
            val after = FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(raised, it) }
            assertEquals(before[0], after[0], 4f)
            assertTrue(drawerLab(raised)[0] - drawerLab(panel)[0] in 6.0..8.0)
        }
    }

    @Test fun drawerDarkModePreservesEveryComponentShape() {
        val capture = phase == "after" && suffix in setOf("qqnav-n7c", "qqnav-n11")
        val originals = if (capture) KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
            else null
        val output = if (capture) File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
            else null
        val selected = System.getProperty("kmeext.qq.shotThemes").orEmpty().split(',').filter(String::isNotBlank)
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
                val content = host.activity.findViewById<View>(android.R.id.content)
                for (module in QQ_REPLACEMENT_DRAWERS.filter { !capture || selected.isEmpty() || it in selected }) {
                    val theme = resolver.resolve("kmeer.compat.$module")
                    host.publish(theme)
                    var light = emptyMap<String, List<Float>>()
                    var lightMore = emptyMap<String, List<Float>>()
                    var lightExpanded = emptyMap<String, List<Float>>()
                    for (dark in listOf(false, true)) {
                        RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                        host.show("drawer", dark)
                        host.awaitArtwork(650)
                        val drawer = checkNotNull(content.findViewWithTag<View>("kmeext-drawer"))
                        val controls = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer-controls"))
                        val current = componentGeometry(controls)
                        if (dark) {
                            verifyDrawerGeometry(module, light, current)
                            if (module in setOf("breeze", "rrine", "scarlet", "amai")) verifyDrawerDarkPalette(module, drawer)
                        } else light = current
                        verifyDrawerMoreIcon(module, drawer)
                        val mode = if (dark) "dark" else "light"
                        val requested = if (dark) setOf("breeze", "rrine", "scarlet", "amai")
                            else setOf("hana", "ocha", "rrine", "usagi")
                        if (output != null && originals != null && (suffix != "qqnav-n11" || module in requested)) {
                            val reference = host.newFixture("drawer", dark)
                            val source = originals.source(module, "Kmeer $module", qhd = true)
                            // The reference is the original Kmeer palette for both comparisons.
                            KmeerRenderReference(theme, theme.view(HostTarget.QQ), reference, source).assemble("drawer")
                            host.layout(reference.root, content.width, content.height)
                            val plate = checkNotNull(reference.root.findViewWithTag<View>("kmeer-drawer"))
                            val observed = drawerBounds(drawer, "kmeext-drawer")
                            val expected = drawerBounds(plate, "kmeer-drawer")
                            for ((key, bounds) in expected) {
                                val actual = checkNotNull(observed[key]) { "$module: $key" }
                                val expectedBounds = when {
                                    // Sweet extends its final group by the authored 44dp More row.
                                    module == "amai" && key == "-group-0" -> bounds.take(3) + (bounds[3] + reference.dp(44))
                                    // Rabbit shifts the original badge pair one slot inside the capsule.
                                    module == "usagi" && key in setOf(":checkIn", ":settings") ->
                                        listOf(bounds[0] - reference.dp(45)) + bounds.drop(1)
                                    else -> bounds
                                }
                                assertTrue("$module $key: $actual vs $expectedBounds",
                                    actual.zip(expectedBounds).all { (v, w) -> kotlin.math.abs(v - w) <= reference.dp(4) })
                            }
                            save(output.resolve("drawer-$module-$mode.png"), content, reference.root)
                            if (module == "hana" && suffix != "qqnav-n11") {
                                tap(content, checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer:more")))
                                host.awaitNavigation()
                                save(output.resolve("more-hana-$mode.png"), content, reference.root)
                            }
                        }
                        if (module == "rrine") {
                            tap(content, checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer:expand")))
                            host.awaitNavigation()
                            val expanded = componentGeometry(controls)
                            if (dark) verifyDrawerGeometry("$module expanded", lightExpanded, expanded)
                            else lightExpanded = expanded
                        }
                        if (drawer.findViewWithTag<View>("kmeext-drawer-more-panel") == null) {
                            val moreEntry = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer:more"))
                            moreEntry.requestRectangleOnScreen(Rect(0, 0, moreEntry.width, moreEntry.height), true)
                            tap(content, moreEntry)
                            host.awaitNavigation()
                        }
                        val more = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer-more-panel"))
                        val moreGeometry = componentGeometry(more)
                        if (dark) verifyDrawerGeometry("$module 更多", lightMore, moreGeometry) else lightMore = moreGeometry
                        host.assertNoHostErrors("$module $mode drawer")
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
                if (phase == "after" && output != null && suffix != "integ3a") {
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
            save(destination.resolve("$sample-input-light.png"), content, reference.root, caption = sample,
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
        assumeTrue("Use -PqqShotSuffix=fidelity9 or integ3a for the bubble audit", suffix in setOf("fidelity9", "integ3a"))
        captureKmeerChatFidelity(null)
    }

    @Test fun captureIntegratedNavigation() {
        assumeTrue(phase == "after" && suffix == "integ3a")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        withThemes { themes ->
            val resolver = ThemeResolver(InMemoryThemeRepository(themes))
            Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
                for ((screen, module) in listOf("home" to "hana", "drawer" to "scarlet")) {
                    val theme = resolver.resolve("kmeer.compat.$module")
                    host.publish(theme)
                    host.show(screen, false)
                    host.awaitArtwork(650)
                    val content = host.activity.findViewById<View>(android.R.id.content)
                    val reference = host.newFixture(screen, false)
                    val source = originals.source(module, "Kmeer $module", qhd = true)
                    KmeerRenderReference(theme, theme.view(HostTarget.QQ), reference, source).assemble(screen)
                    host.layout(reference.root, content.width, content.height)
                    save(output.resolve("$screen-$module-light.png"), content, reference.root, caption = "$module · light")
                }
            }
        }
    }

    @Test fun captureIntegratedSurfaceRules() {
        assumeTrue(phase == "after" && suffix == "integ3b")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        val prepared = File(checkNotNull(System.getProperty("kmeext.qq.samplesConverted")))
        val samples = mapOf("hana" to "无漂浮", "scarlet" to "静态").map { (module, marker) ->
            val variants = checkNotNull(prepared.resolve(module).listFiles(File::isDirectory)).map { LoadedTheme.load(it.toPath()) }
            variants.single { marker in it.manifest.name.get() }.also { match ->
                variants.filterNot { it === match }.forEach { it.source.close() }
            }
        }
        val captures = setOf("chat-rrine-dark", "contacts-hana-dark", "forward-hana-dark", "drawer-rrine-dark",
            "home-hana-dark", "miniapps-on", "drawer-hana-light", "drawer-rrine-light", "drawer-amai-dark", "drawer-scarlet-light")
        val requestedThemes = System.getProperty("kmeext.qq.shotThemes").orEmpty().split(',').filter(String::isNotBlank)
        val requestedPages = System.getProperty("kmeext.qq.shotPages").orEmpty().split(',').filter(String::isNotBlank)
        val pages = listOf("home", "contacts", "assistant", "forward", "drawer", "chat", "miniapps")
        val issues = mutableListOf<String>()
        try {
            withThemes { loaded ->
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + samples))
                val themes = bases.associateWith { resolver.resolve("kmeer.compat.$it") } +
                    mapOf("miku" to resolver.resolve(samples[0]), "marisa" to resolver.resolve(samples[1]))
                Host(temp.root, themes.getValue("hana")).use { host ->
                    for ((name, theme) in themes.filterKeys { requestedThemes.isEmpty() || it in requestedThemes }) {
                        val module = checkNotNull(theme.view(HostTarget.QQ).model.layout.getValue("main").kmeerModule)
                        val sampleName = when (name) {
                            "miku" -> samples[0].manifest.name.get()
                            "marisa" -> samples[1].manifest.name.get()
                            else -> null
                        }
                        for (dark in listOf(false, true)) {
                            RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                            for (page in pages.filter { requestedPages.isEmpty() || it in requestedPages }) {
                                val key = "$page-$name-${if (dark) "dark" else "light"}"
                                val miniapps = page == "miniapps"
                                val screen = if (miniapps) "home-n8" else page
                                val referenceScreen = if (miniapps) "home-open" else screen
                                host.publish(theme, KmeerLab(display = KmeerLab.Display(pullDownMiniApps = miniapps)))
                                val fixture = host.show(screen, dark)
                                if (miniapps) pullMiniApps(fixture)
                                host.awaitArtwork(500)
                                if (page == "drawer") host.awaitNavigation()
                                val content = host.activity.findViewById<View>(android.R.id.content)
                                val miniCapture = miniapps && name == "hana" && !dark
                                val wxReference = dark && page == "chat" && name == "miku"
                                if (key in captures || miniCapture || wxReference) {
                                    val reference = host.newFixture(referenceScreen, false)
                                    val source = originals.source(module, sampleName, qhd = true)
                                    val renderer = KmeerRenderReference(theme, theme.view(HostTarget.QQ), reference, source)
                                    if (miniapps) renderer.assembleOpenMiniApps() else renderer.assemble(referenceScreen)
                                    host.layout(reference.root, content.width, content.height)
                                    val file = if (miniCapture) "miniapps-on" else key
                                    save(output.resolve("$file.png"), content, reference.root,
                                        bottom = if (miniCapture) fixture.dp(690) else content.height,
                                        caption = "$name · ${if (dark) "dark" else "light"}")
                                }
                                val root = when (page) {
                                    "miniapps" -> checkNotNull(fixture.panel)
                                    "drawer" -> checkNotNull(content.findViewWithTag("kmeext-drawer"))
                                    else -> fixture.root
                                }
                                issues += io.github.kazewwk.kmeext.visuallint.SceneSurfaceChecks.inspect(root, dark)
                                    .map { "$key $it" }
                                host.assertNoHostErrors(key)
                            }
                        }
                    }
                }
            }
        } finally {
            samples.forEach { it.source.close() }
        }
        val report = output.resolve("surface-violations.txt")
        report.writeText(issues.joinToString("\n"))
        assertTrue(issues.take(25).joinToString("\n"), issues.isEmpty())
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

    private fun drawerLab(color: Int) =
        DoubleArray(3).also { androidx.core.graphics.ColorUtils.colorToLAB(color, it) }

    private fun verifyDrawerDarkPalette(module: String, drawer: View) {
        val base = (drawer.background as ColorDrawable).color
        assertEquals("$module opaque drawer blocks home text", 255, Color.alpha(base))
        assertTrue("$module panel L*", drawerLab(base)[0] in 10.0..18.0)
        val rootLocation = IntArray(2).also(drawer::getLocationInWindow)
        val photoTag = when (module) {
            "rrine" -> "kmeext-drawer-lower-artwork"
            "breeze" -> "kmeext-drawer-illustration"
            else -> null
        }
        val photo = photoTag?.let { tag -> drawer.findViewWithTag<View>(tag) }?.let { view ->
            val xy = IntArray(2).also(view::getLocationInWindow)
            val left = xy[0] - rootLocation[0]
            val top = xy[1] - rootLocation[1]
            Rect(left, top, left + view.width, top + view.height)
        }
        val bitmap = Bitmap.createBitmap(drawer.width, drawer.height, Bitmap.Config.ARGB_8888)
        try {
            drawer.draw(Canvas(bitmap))
            val lab = DoubleArray(3)
            var neutral = 0
            var total = 0
            for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) {
                if (photo?.contains(x, y) == true || module == "amai" &&
                    x >= (126 * drawer.resources.displayMetrics.density).toInt()) continue
                androidx.core.graphics.ColorUtils.colorToLAB(bitmap.getPixel(x, y), lab)
                if (lab[0] in 30.0..60.0 && kotlin.math.hypot(lab[1], lab[2]) < 10) neutral++
                total++
            }
            assertTrue("$module mid-gray occupies ${100f * neutral / total}% of non-photo area", neutral <= total * .05)
            if (module == "rrine") {
                for (role in listOf("mod", "settings")) {
                    val card = checkNotNull(drawer.findViewWithTag<View>("kmeext-drawer:$role"))
                    val xy = IntArray(2).also(card::getLocationInWindow)
                    val sample = bitmap.getPixel(xy[0] - rootLocation[0] + card.width / 2,
                        xy[1] - rootLocation[1] + card.height / 8)
                    val delta = drawerLab(sample)[0] - drawerLab(base)[0]
                    assertTrue("rrine card $role ΔL* $delta", delta in 6.0..8.0)
                }
            }
            if (module in setOf("breeze", "rrine", "scarlet")) {
                val y = if (module == "rrine") 348 else if (module == "scarlet") 131 else 105
                val density = drawer.resources.displayMetrics.density
                val row = (y * density).toInt()
                val adjacent = if (module == "breeze") {
                    val gutter = (10 * density).toInt()
                    (row - (12 * density).toInt()..row + (12 * density).toInt() step 4).flatMap { yy ->
                        listOf(gutter, bitmap.width - 1 - gutter).map { x -> drawerLab(bitmap.getPixel(x, yy))[0] }
                    }
                } else (0 until bitmap.width step 4).map { x -> drawerLab(bitmap.getPixel(x, row))[0] }
                assertTrue("$module wallpaper beside panel mean L* ${adjacent.average()}", adjacent.average() <= 22)
            }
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
                val integrationShots = suffix == "integ3a"
                val ninth = suffix == "fidelity9" || integrationShots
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
                                    KmeerRenderReference(theme, theme.view(HostTarget.QQ), it, source, lab = lab).assemble("chat-enabled")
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
                                val selectedShot = if (integrationShots) sampleId in setOf("usagi", "miku") && !dark
                                    else !ninth || sampleId in setOf("miku", "marisa", "breeze", "rrine", "scarlet")
                                if (writeShot && selectedShot) {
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

    private fun verifyDrawerGeometry(module: String, light: Map<String, List<Float>>, dark: Map<String, List<Float>>) {
        assertEquals("$module component tree", light.keys, dark.keys)
        for ((path, before) in light) {
            val after = dark.getValue(path)
            assertEquals("$module $path silhouette samples", before.size, after.size)
            val mismatch = before.indices.firstOrNull { kotlin.math.abs(before[it] - after[it]) > 1f }
            assertNull("$module $path index $mismatch, light=${mismatch?.let(before::get)}, dark=${mismatch?.let(after::get)}", mismatch)
        }
    }

    private fun componentGeometry(root: View): Map<String, List<Float>> = buildMap {
        fun visit(view: View, path: String) {
            if (view.visibility != View.VISIBLE) return
            val name = "$path/${view.tag ?: view.javaClass.simpleName}"
            put(name, listOf(view.left.toFloat(), view.top.toFloat(), view.right.toFloat(), view.bottom.toFloat()) +
                backgroundShape(view))
            if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index), "$path.$index")
        }
        visit(root, "")
    }

    private fun backgroundShape(view: View): List<Float> {
        val background = view.background ?: return emptyList()
        val width = view.width
        val height = view.height
        if (width == 0 || height == 0) return emptyList()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val oldBounds = Rect(background.bounds)
        try {
            background.setBounds(0, 0, width, height)
            // DrawableWrappers and NinePatches can report different fallback outlines for the same mask.
            val radius = if (view.clipToOutline) view.outlineProvider?.let { provider ->
                android.graphics.Outline().also { provider.getOutline(view, it) }.radius
            } ?: 0f else 0f
            background.draw(Canvas(bitmap))
            val row = IntArray(width)
            val edges = (0..32).map { it * (height - 1) / 32 }.toMutableSet()
            // Sample every scanline through each corner, plus the spans through the body.
            for (i in 0 until minOf(120, height / 2)) {
                edges += i
                edges += height - 1 - i
            }
            val centerAlpha = Color.alpha(bitmap.getPixel(width / 2, height / 2))
            // Measure the solid silhouette at half opacity. The low-alpha shadow is not a corner.
            val threshold = maxOf(16, centerAlpha / 2)
            return listOf(radius, centerAlpha.toFloat()) + edges.sorted().flatMap { y ->
                    bitmap.getPixels(row, 0, width, 0, y, width, 1)
                    listOf(row.indexOfFirst { Color.alpha(it) > threshold }.toFloat(),
                        row.indexOfLast { Color.alpha(it) > threshold }.toFloat())
                }
        } finally {
            background.bounds = oldBounds
            bitmap.recycle()
        }
    }

    private fun drawerBounds(root: View, prefix: String): Map<String, List<Int>> {
        val geometry = linkedMapOf<String, List<Int>>()
        fun read(view: View) {
            val tag = (view.tag as? String)?.takeIf { it.startsWith(prefix) }
                ?: view.contentDescription?.toString()?.takeIf { it.startsWith(prefix) }
            if (tag != null && view !== root) {
                val chain = view.parents().takeWhile { it !== root }.toList()
                val x = chain.sumOf { it.left - ((it.parent as? View)?.scrollX ?: 0) }
                val y = chain.sumOf { it.top - ((it.parent as? View)?.scrollY ?: 0) }
                geometry[tag.removePrefix(prefix)] = listOf(x, y, view.width, view.height)
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) read(view.getChildAt(index))
        }
        read(root)
        return geometry
    }

    @Test fun labLayoutAndBackgroundFlowThroughTheRuntime() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fold = KmeerLab.Fold(cutSize = 3, initialFold = true, secondaryFold = false)
            host.publish(theme, KmeerLab(fold = fold, topScale = 50,
                blur = KmeerLab.Blur(home = true, chat = true, side = true, other = true)))
            val short = host.show("home", false)
            val firstHeight = checkNotNull(short.list).height
            val firstTop = checkNotNull(short.list).qqWindowY()
            val pageKeys = mapOf("home" to "main", "chat-enabled" to "chat", "drawer" to "drawer", "forward" to "secondary")
            for ((screen, key) in pageKeys) {
                host.show(screen, false)
                val surface = host.surface(key, theme)
                fun blurred(value: io.github.kazewwk.kmeext.theme.model.Background?): Boolean = when (value) {
                    is io.github.kazewwk.kmeext.theme.model.Background.Image ->
                        value.blurMode == io.github.kazewwk.kmeext.theme.model.BlurMode.KMEER
                    is io.github.kazewwk.kmeext.theme.model.Background.Layers -> value.layers.any(::blurred)
                    else -> false
                }
                assertTrue("$key wallpaper", blurred(surface.background) || surface.special.any { blurred(it.background) })
            }
            val expanded = host.show("assistant", false).list!!.height
            host.publish(theme, KmeerLab(fold = KmeerLab.Fold(cutSize = 6, initialFold = true, secondaryFold = true),
                topScale = 150))
            val tall = host.show("home", false)
            assertTrue(tall.list!!.height < firstHeight)
            assertTrue(tall.list!!.qqWindowY() > firstTop)
            assertNull(host.activity.findViewById<View>(android.R.id.content).control("展开会话列表"))
            val collapsed = host.show("assistant", false).list!!.height
            assertTrue(collapsed < expanded)
        }
    }

    @Test fun qzsBarsAndOtherBlurStayOnTheirIntendedPages() = withThemes { loaded ->
        val theme = n8ThemeWithOtherBar(loaded)
        Host(temp.root, theme).use { host ->
            fun blurred(background: io.github.kazewwk.kmeext.theme.model.Background?): Boolean = when (background) {
                is io.github.kazewwk.kmeext.theme.model.Background.Image ->
                    background.blurMode == io.github.kazewwk.kmeext.theme.model.BlurMode.KMEER
                is io.github.kazewwk.kmeext.theme.model.Background.Layers -> background.layers.any(::blurred)
                else -> false
            }
            host.publish(theme, KmeerLab(blur = KmeerLab.Blur(other = true)))
            val paths = listOf("assistant" to "secondary", "forward" to "secondary", "settings" to "settings",
                "discover" to "discover", "channel" to "channel")
            for ((screen, key) in paths) {
                host.show(screen, false)
                val surface = host.surface(key, theme)
                assertEquals(screen, key == "secondary", blurred(surface.background))
                if (key == "secondary") {
                    assertEquals(io.github.kazewwk.kmeext.theme.model.BarStyle.LIGHT, surface.statusBar?.icons)
                    assertEquals(Color.rgb(32, 33, 36), host.activity.window.statusBarColor)
                    assertEquals(0, host.activity.window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
                }
            }
            // No lab override: the imported blur flag still belongs to QQ's two Qzs pages.
            host.publish(theme)
            host.show("assistant", false)
            assertTrue(blurred(host.surface("secondary", theme).background))
            assertFalse(blurred(host.surface("other", theme).background))
            host.publish(theme, KmeerLab(blur = KmeerLab.Blur(other = false)))
            host.show("forward", false)
            assertFalse(blurred(host.surface("secondary", theme).background))
        }
    }

    private fun n8ThemeWithOtherBar(loaded: List<LoadedTheme>, module: String = "hana"): ResolvedTheme {
        val id = "kmeer.compat.$module"
        val source = loaded.single { it.id == id }
        val apps = source.theme.getValue("apps").jsonObject
        val qq = apps.getValue("qq").jsonObject
        val surfaces = qq.getValue("surfaces").jsonObject
        val other = surfaces.getValue("other").jsonObject
        val backdrop = other.getValue("background").jsonObject
        val layers = backdrop.getValue("layers") as kotlinx.serialization.json.JsonArray
        val setBlur = layers.map { layer ->
            val obj = layer.jsonObject
            if (obj["type"] == JsonPrimitive("image") && obj["z"] == JsonPrimitive(0))
                JsonObject(obj + ("blur" to JsonObject(mapOf("mode" to JsonPrimitive("kmeer"))))) else layer
        }
        val bar = JsonObject(mapOf("icons" to JsonPrimitive("light"), "color" to JsonPrimitive("#202124")))
        val nextOther = JsonObject(other + mapOf("statusBar" to bar,
            "background" to JsonObject(backdrop + ("layers" to kotlinx.serialization.json.JsonArray(setBlur)))))
        val nextSurfaces = JsonObject(surfaces + ("other" to nextOther))
        val edited = JsonObject(source.theme + ("apps" to JsonObject(apps + ("qq" to JsonObject(qq + ("surfaces" to nextSurfaces))))))
        val repository = InMemoryThemeRepository(loaded.filterNot { it === source } +
            LoadedTheme(source.manifest, edited, source.rulesJson, source.source))
        return ThemeResolver(repository).resolve(id)
    }

    @Test fun capturePageMatrixN10() {
        assumeTrue("Run the N10 page matrix", phase == "after" && suffix == "qqnav-n10")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        val audit = output.resolve("audit").apply { mkdirs() }
        val pages = System.getProperty("kmeext.qq.shotPages").orEmpty().split(',').filter(String::isNotBlank)
        val requested = System.getProperty("kmeext.qq.shotThemes").orEmpty().split(',').filter(String::isNotBlank)
        val prepared = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)
        val samples = listOf("hana" to "无漂浮", "scarlet" to "静态").mapNotNull { (module, marker) ->
            prepared?.resolve(module)?.listFiles(File::isDirectory)?.map { LoadedTheme.load(it.toPath()) }
                ?.let { variants ->
                    val selected = variants.single { marker in it.manifest.name.get() }
                    variants.filterNot { it === selected }.forEach { it.source.close() }
                    (if (module == "hana") "miku" else "marisa") to selected
                }
        }.toMap()
        if (requested.isEmpty()) assertEquals("Both converted sample themes are required", setOf("miku", "marisa"), samples.keys)
        val tracked = mutableListOf<String>()
        val issues = mutableListOf<String>()
        try {
            withThemes { loaded ->
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + samples.values))
                val cases = (bases + samples.keys).filter { requested.isEmpty() || it in requested }
                val allPages = listOf("contacts", "drawer", "assistant", "forward", "channel", "miniapps-on", "miniapps-off")
                Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
                    for (name in cases) {
                        val sample = samples[name]
                        val theme = if (sample == null) resolver.resolve("kmeer.compat.$name") else resolver.resolve(sample)
                        val module = theme.view(HostTarget.QQ).model.layout.getValue("main").kmeerModule!!
                        val modes = if (module in setOf("hana", "scarlet", "rrine")) listOf(false, true) else listOf(false)
                        val source = originals.source(module, sample?.manifest?.name?.get(), qhd = true)
                        for (dark in modes) {
                            RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                            for (page in allPages.filter { pages.isEmpty() || it in pages }) {
                                val key = "$page-$name-${if (dark) "dark" else "light"}"
                                val open = page == "miniapps-on"
                                host.publish(theme, KmeerLab(display = KmeerLab.Display(pullDownMiniApps = open)))
                                val fixture = host.show(if (page.startsWith("miniapps")) "home-n8" else page, dark)
                                if (page.startsWith("miniapps")) pullMiniApps(fixture)
                                host.awaitArtwork(480)
                                if (page == "drawer") host.awaitNavigation()
                                val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
                                val refScreen = when (page) {
                                    "miniapps-on" -> "home-open"
                                    "miniapps-off" -> "home"
                                    else -> page
                                }
                                // Kmeer keeps its authored colors in QQ night mode. Its untouched channel follows QQ.
                                val reference = host.newFixture(refScreen, dark && page == "channel")
                                val renderer = KmeerRenderReference(theme, theme.view(HostTarget.QQ, dark), reference, source)
                                if (open) renderer.assembleOpenMiniApps() else renderer.assemble(refScreen)
                                host.layout(reference.root, content.width, content.height)
                                val bars = if (page in setOf("assistant", "forward")) {
                                    val window = host.activity.window
                                    val bit = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                                    val liveInk = if (window.decorView.systemUiVisibility and bit != 0) Color.BLACK else Color.WHITE
                                    val setting = source.setting("other_bar_font_color")
                                    val sourceInk = if (setting == "1") Color.WHITE else Color.BLACK
                                    if (setting in setOf("0", "1")) assertEquals("$key bar icon setting", sourceInk, liveInk)
                                    val color = window.statusBarColor
                                    assertTrue("$key status bar contrast", ColorContrast.ratio(ThemeColor(color), ThemeColor(liveInk)) >= 4.5)
                                    val sourceColor = if (sourceInk == Color.BLACK) Color.WHITE else Color.BLACK
                                    CapturedStatusBar(color, liveInk) to CapturedStatusBar(sourceColor, sourceInk)
                                } else null
                                save(output.resolve("$key.png"), content, reference.root, statusBars = bars)
                                val geometry = QqPageAcceptance(content, reference.root)
                                when (page) {
                                    "contacts" -> geometry.contacts(fixture, clearFlanLauncher = module == "scarlet")
                                    "assistant", "forward" -> geometry.secondary(fixture, reference, page == "assistant")
                                    "channel" -> geometry.channel(fixture, reference)
                                    "drawer" -> {
                                        val live = content.findViewWithTag<View>("kmeext-drawer")
                                        val peer = reference.root.findViewWithTag<View>("kmeer-drawer")
                                        geometry.compare("drawer.panel", live, peer)
                                        if (live != null && peer != null) {
                                            val current = drawerBounds(live, "kmeext-drawer")
                                            drawerBounds(peer, "kmeer-drawer").forEach { (role, box) ->
                                                val more = live.findViewWithTag<View>("kmeext-drawer:more")
                                                if (module == "amai" && role == "-group-0" && more != null) {
                                                    assertTrue(more.isShown && more.isClickable)
                                                    assertEquals(fixture.dp(44), more.height)
                                                    geometry.compare("drawer$role", current[role].orEmpty(), box,
                                                        listOf(0, 0, 0, more.height), "Sweet More row for reachable QQ destinations")
                                                } else geometry.compare("drawer$role", current[role].orEmpty(), box)
                                            }
                                        }
                                    }
                                    else -> {
                                        assertEquals(if (open) View.VISIBLE else View.INVISIBLE, fixture.panel?.visibility)
                                        geometry.miniApps(fixture, reference, open)
                                        assertEquals(View.INVISIBLE, fixture.tab.visibility)
                                        assertEquals(if (open) 0 else 1, fixture.miniApps?.refreshes)
                                    }
                                }
                                val labelled = when (page) {
                                    "contacts" -> fixture.contactRows.asSequence().map { it.name } +
                                        listOfNotNull(content.findViewWithTag<View>("kmeext-contacts-top-cards"),
                                            fixture.contactTabs, fixture.title).asSequence().flatMap { it.qqRenderedViews() }
                                    "drawer" -> content.findViewWithTag<View>("kmeext-drawer")?.qqRenderedViews()?.filter { label ->
                                        // A scroll edge can show part of a card while all of its text is still outside the viewport.
                                        if (label.parents().none { it is android.widget.ScrollView }) true
                                        else android.graphics.Rect().let { label.getGlobalVisibleRect(it) && it.height() >= label.height }
                                    } ?: emptySequence()
                                    "miniapps-on" -> checkNotNull(fixture.panel).tree()
                                    "miniapps-off" -> fixture.rows.asSequence().filter {
                                        insideAuditViewport(it.row, checkNotNull(fixture.list), theme, dark)
                                    }.flatMap { it.row.tree() }
                                    "assistant" -> content.qqRenderedViews().filter { view ->
                                        val list = checkNotNull(fixture.list)
                                        !view.parents().any { it === list } || insideAuditViewport(view, list, theme, dark)
                                    }
                                    else -> fixture.root.tree()
                                }.filter { view -> view.parents().all { it.alpha > 0f } }
                                val report = audit.resolve("$key.tsv")
                                report.delete()
                                auditQqText(report, content, 540, labelled.toList())
                                fun invalidText(file: File) = if (file.exists()) file.readLines().drop(1).filter { line ->
                                    val fields = line.split('\t')
                                    (fields[3].toDoubleOrNull() ?: 0.0) < 4.5 || fields[4] == "true" || fields[5] == "true"
                                } else listOf("No visible text sampled")
                                val invalid = invalidText(report).toMutableList()
                                if (page == "contacts") {
                                    val bar = checkNotNull(fixture.contactTabs)
                                    tap(content, bar.tabRow.getChildAt(1))
                                    host.awaitArtwork()
                                    assertTrue(fixture.contactGroups)
                                    val groupReference = host.newFixture("contacts", false).apply { showContactGroups(true) }
                                    KmeerRenderReference(theme, theme.view(HostTarget.QQ), groupReference, source).assemble("contacts")
                                    host.layout(groupReference.root, content.width, content.height)
                                    val groupGeometry = QqPageAcceptance(content, groupReference.root)
                                    groupGeometry.contacts(fixture)
                                    geometry.points += groupGeometry.points.filter { it.name.startsWith("groups.") }
                                    val groupReport = audit.resolve("$key-groups.tsv")
                                    auditQqText(groupReport, content, 540, fixture.contactRows.filter { it.view.isShown }.map { it.name })
                                    invalid += invalidText(groupReport)
                                    val inactive = fixture.contactRows.single { it.kind == QqContactRowKind.INACTIVE }.name
                                    if (inactive.visibleOnScreen()) {
                                        tap(content, inactive)
                                        assertEquals("展示最近不活跃的群", fixture.lastClickedHostControl)
                                    }
                                    tap(content, bar.tabRow.getChildAt(0))
                                    assertFalse(fixture.contactGroups)
                                }
                                audit.resolve("$key-bounds.tsv").writeText(geometry.report())
                                val diff = geometry.points.filter { it.acceptedDeltaDp == null || it.acceptedDeltaDp > 4f }
                                tracked += listOf(key, geometry.points.size, geometry.points.mapNotNull { it.deltaDp }.maxOrNull(),
                                    geometry.points.mapNotNull { it.acceptedDeltaDp }.maxOrNull(), diff.size, invalid.size)
                                    .joinToString("\t")
                                issues += diff.map { "$key ${it.name}: ${it.actual} / ${it.reference} Δ ${it.deltaDp}dp" }
                                issues += invalid.map { "$key $it" }
                                host.assertNoHostErrors(key)
                            }
                        }
                    }
                }
            }
        } finally { samples.values.forEach { it.source.close() } }
        val batch = (pages + requested).joinToString("-").ifBlank { "all" }
        output.resolve("matrix-$batch.tsv").writeText(
            (listOf("scene\tmeasurements\tmaxDp\tresidualDp\toutOfTolerance\ttextIssues") + tracked).joinToString("\n", postfix = "\n"))
        output.resolve("differences-$batch.txt").writeText(issues.joinToString("\n", postfix = "\n"))
        assertTrue(issues.joinToString("\n"), issues.isEmpty())
    }

    @Test fun miniAppsPullHintAndAssistantHeaderMatchN11() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val hana = resolver.resolve("kmeer.compat.hana")
        val output = n11Output()
        val originals = n11References(output)
        Host(temp.root, hana).use { host ->
            RuntimeEnvironment.setQualifiers("+notnight")
            host.publish(hana, KmeerLab(display = KmeerLab.Display(pullDownMiniApps = true)))
            val miniApps = host.show("home-n8", false)
            pullMiniApps(miniApps)
            host.awaitArtwork(650)
            val hint = checkNotNull(miniApps.panel).tree().filterIsInstance<TextView>()
                .single { it.text.toString() == "下滑查看全部" }
            assertNull(hint.background)
            if (hint.shadowRadius > 0f) {
                val density = hint.resources.displayMetrics.density
                assertEquals(2 * density, hint.shadowRadius, .01f)
                assertEquals(0f, hint.shadowDx, .01f)
                assertEquals(density, hint.shadowDy, .01f)
                assertEquals(102, Color.alpha(hint.shadowColor))
                assertEquals(hint.currentTextColor xor 0x00ffffff, hint.shadowColor or Color.BLACK)
            }
            if (output != null && originals != null) {
                val content = host.activity.findViewById<View>(android.R.id.content)
                val reference = host.newFixture("home-open", false)
                KmeerRenderReference(hana, hana.view(HostTarget.QQ), reference,
                    originals.source("hana", null, qhd = true)).assembleOpenMiniApps()
                host.layout(reference.root, content.width, content.height)
                save(output.resolve("miniapps-on.png"), content, reference.root, bottom = miniApps.dp(690))
                val bitmap = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
                try {
                    content.draw(Canvas(bitmap))
                    val y = hint.qqWindowY() - content.qqWindowY()
                    val paper = ThemeColor(bitmap.getPixel(content.width / 2, y + hint.height / 5))
                    assertTrue("Mini-apps hint contrast on its wallpaper",
                        ColorContrast.ratio(ThemeColor(hint.currentTextColor), paper) >= 4.5)
                } finally { bitmap.recycle() }
            }
            for (module in QQ_REPLACEMENT_DRAWERS) {
                val theme = resolver.resolve("kmeer.compat.$module")
                host.publish(theme)
                val fixture = host.show("assistant", false)
                host.awaitArtwork(480)
                val content = host.activity.findViewById<View>(android.R.id.content)
                val header = checkNotNull(content.findViewWithTag<View>("kmeext-qzs-header")) { module }
                val title = checkNotNull(header.findViewWithTag<TextView>("kmeext-qzs-title"))
                val left = checkNotNull(header.control("返回")) as ImageView
                val right = checkNotNull(header.findViewWithTag<ImageView>("kmeext-qzs-fold"))
                val decor = host.activity.window.decorView
                val original = host.newFixture("assistant", false)
                host.layout(original.root, content.width, content.height)
                val nativeControls = VisualLint.controlGeometry(original.visualScene(original.root, "assistant"))
                assertEquals(left, fixture.visualScene(decor, "assistant").controls.single { it.role == "返回" }.view)
                fun backFindings() = screenshot(decor).let { bitmap ->
                    try {
                        VisualLint(fixture.visualScene(decor, "assistant"), bitmap, nativeControls).inspect()
                            .findings.filter { it.rule == VisualRule.V5 && it.measured.startsWith("返回:") }
                    } finally { bitmap.recycle() }
                }
                val visibleBack = backFindings()
                assertTrue(visibleBack.toString(), visibleBack.isEmpty())
                left.isEnabled = false
                try { assertTrue(backFindings().any { "enabled=false" in it.measured }) }
                finally { left.isEnabled = true }
                val list = checkNotNull(fixture.list)
                val status = content.qqStatusBarHeight()
                val buttonTop = status + (fixture.dp(100) + status) / 2 - fixture.dp(30)
                assertEquals(module, "群助手", title.text.toString())
                assertEquals(module, 22 * title.resources.displayMetrics.scaledDensity, title.textSize, .01f)
                assertEquals(module, fixture.dp(110), header.height)
                assertEquals(module, fixture.dp(110), list.qqWindowY() - content.qqWindowY())
                assertEquals(module, fixture.dp(15), left.left)
                assertEquals(module, fixture.dp(75), title.left)
                assertEquals(module, header.width - fixture.dp(15), right.right)
                for (button in listOf(left, right)) {
                    assertEquals(module, fixture.dp(60), button.width)
                    assertEquals(module, fixture.dp(60), button.height)
                    assertEquals(module, buttonTop, button.top)
                }
                val source = originals?.source(module, null, qhd = true)
                if (source != null) {
                    assertAuthorColor(left, checkNotNull(source.image("qzs_top_ico_left")))
                    assertAuthorColor(right, checkNotNull(source.image("qzs_top_ico_right")))
                }
                if (output != null && source != null && module in setOf("usagi", "hana")) {
                    val reference = host.newFixture("assistant", false)
                    KmeerRenderReference(theme, theme.view(HostTarget.QQ), reference, source).assemble("assistant")
                    host.layout(reference.root, content.width, content.height)
                    val window = host.activity.window
                    val darkIcons = window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR != 0
                    val statusBar = CapturedStatusBar(window.statusBarColor, if (darkIcons) Color.BLACK else Color.WHITE)
                    save(output.resolve("assistant-$module-light.png"), content, reference.root,
                        statusBars = statusBar to statusBar)
                }
                host.assertNoHostErrors("$module assistant")
            }
        }
    }

    private fun n11Output(): File? = if (phase == "after" && suffix == "qqnav-n11") {
        File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
    } else null

    private fun n11References(output: File?): KmeerReferenceAssets? = output?.let {
        KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
    }

    @Test fun secondaryCaptionsStayTransparentAcrossKmeerBases() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
            for (module in bases) {
                host.publish(resolver.resolve("kmeer.compat.$module"))
                for (dark in listOf(false, true)) {
                    RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                    for (screen in listOf("forward", "assistant")) {
                        val fixture = host.show(screen, dark)
                        val content = host.activity.findViewById<View>(android.R.id.content)
                        if (screen == "forward") {
                            val nav = checkNotNull(QqViewSignals(host.activity).secondaryNav)
                            assertEquals("$module forward navigation height", fixture.dp(64), nav.height)
                            tap(content, checkNotNull(nav.control("返回")))
                            assertEquals("返回", fixture.lastClickedHostControl)
                        }
                        assertSecondaryCaptions(content, screen == "assistant")
                        host.assertNoHostErrors("$module $screen dark=$dark")
                    }
                }
            }
        }
    }

    private fun assertSecondaryCaptions(content: View, assistant: Boolean) {
        val titles = if (assistant) setOf("群助手") else setOf("转发的聊天记录")
        val labels = content.qqRenderedViews().filterIsInstance<TextView>().filter { it.text.isNotBlank() }.toList()
        assertTrue("Visible secondary title", labels.any { it.text.toString() in titles })
        assertTrue("Visible secondary entries", labels.any { it.text.toString() !in titles })
        labels.forEach { label ->
            val path = label.parents().takeWhile { view ->
                view !== content && view !is androidx.recyclerview.widget.RecyclerView &&
                    !(assistant && view.isType(QqFinders.SWIPE))
            }
            path.forEach { view ->
                val background = view.background
                if (background != null && !background.bounds.isEmpty) {
                    val sample = Bitmap.createBitmap(128, 32, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(sample)
                        canvas.scale(sample.width.toFloat() / background.bounds.width(),
                            sample.height.toFloat() / background.bounds.height())
                        canvas.translate(-background.bounds.left.toFloat(), -background.bounds.top.toFloat())
                        background.draw(canvas)
                        val pixels = IntArray(sample.width * sample.height)
                        sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
                        assertTrue("${label.text} background on ${view.javaClass.simpleName}: ${background.javaClass.simpleName}",
                            pixels.all { Color.alpha(it) == 0 })
                    } finally { sample.recycle() }
                }
            }
        }
    }

    @Test fun captureContactsAndSecondaryN12() {
        assumeTrue("Run the N12 comparisons", phase == "after" && suffix == "qqnav-n12")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        val prepared = File(checkNotNull(System.getProperty("kmeext.qq.samplesConverted")))
        val cases = listOf(
            Triple("forward", "hana", false), Triple("forward", "usagi", false), Triple("forward", "hana", true),
            Triple("assistant", "usagi", false), Triple("assistant", "rrine", false),
            Triple("contacts", "marisa", false), Triple("contacts", "miku", false), Triple("contacts", "hana", false),
        )
        val samples = listOf(Triple("miku", "hana", "无漂浮"), Triple("marisa", "scarlet", "静态"))
            .associate { (name, module, marker) ->
                val variants = checkNotNull(prepared.resolve(module).listFiles(File::isDirectory)).map { LoadedTheme.load(it.toPath()) }
                val match = variants.single { marker in it.manifest.name.get() }
                variants.filterNot { it === match }.forEach { it.source.close() }
                name to match
            }
        val contrastIssues = mutableListOf<String>()
        try {
            withThemes { loaded ->
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + samples.values))
                Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
                    for ((screen, name, dark) in cases) {
                        val sample = samples[name]
                        val theme = if (sample == null) resolver.resolve("kmeer.compat.$name") else resolver.resolve(sample)
                        val module = checkNotNull(theme.view(HostTarget.QQ).model.layout.getValue("main").kmeerModule)
                        val source = originals.source(module, sample?.manifest?.name?.get(), qhd = true)
                        val key = "$screen-$name-${if (dark) "dark" else "light"}"
                        val qzs = screen != "contacts"
                        RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                        if (screen == "forward") {
                            host.publish(theme, KmeerLab(blur = KmeerLab.Blur(other = false)))
                            host.show(screen, dark)
                            host.awaitArtwork(480)
                            captionRatios(host.activity.findViewById(android.R.id.content), "$key-sharp")
                        }
                        host.publish(theme, if (screen == "assistant") KmeerLab(blur = KmeerLab.Blur(other = true)) else KmeerLab())
                        val fixture = host.show(screen, dark)
                        host.awaitArtwork(480)
                        val content = host.activity.findViewById<View>(android.R.id.content)
                        val reference = host.newFixture(screen, false)
                        KmeerRenderReference(theme, theme.view(HostTarget.QQ, dark), reference, source,
                            if (qzs) mapOf("blur_bg_other" to "true") else emptyMap()).assemble(screen)
                        host.layout(reference.root, content.width, content.height)
                        val status = if (qzs) {
                            val window = host.activity.window
                            val liveInk = if (window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR != 0)
                                Color.BLACK else Color.WHITE
                            val sourceInk = if (source.setting("other_bar_font_color") == "1") Color.WHITE else Color.BLACK
                            CapturedStatusBar(window.statusBarColor, liveInk) to
                                CapturedStatusBar(if (sourceInk == Color.BLACK) Color.WHITE else Color.BLACK, sourceInk)
                        } else null
                        val file = output.resolve("$key.png")
                        save(file, content, reference.root, statusBars = status)
                        if (qzs) {
                            assertSecondaryCaptions(content, screen == "assistant")
                            contrastIssues += captionRatios(content, key)
                                .filter { (_, ratio) -> (ratio.toDoubleOrNull() ?: 0.0) < 4.5 }
                                .map { (label, ratio) -> "$key $label $ratio:1" }
                        } else {
                            assertContactRendering(host.activity, fixture, name)
                            if (sample != null) assertSampleContactRows(file, content, fixture)
                        }
                        host.assertNoHostErrors(key)
                    }
                }
            }
        } finally { samples.values.forEach { it.source.close() } }
        assertTrue(contrastIssues.joinToString("\n"), contrastIssues.isEmpty())
    }

    private fun captionRatios(content: View, key: String): List<Pair<String, String>> {
        val audit = temp.root.resolve("$key.tsv")
        auditQqText(audit, content, 540, content.qqRenderedViews().filter { view ->
            val bounds = Rect()
            view.getGlobalVisibleRect(bounds) && bounds.height() >= view.height
        }.toList())
        val ratios = audit.readLines().drop(1).map { it.split('\t') }.map { it[0] to it[3] }
        println("$key minimum caption contrast ${ratios.mapNotNull { it.second.toDoubleOrNull() }.minOrNull()}")
        return ratios
    }

    private fun assertSampleContactRows(file: File, content: View, fixture: QqRenderFixture) {
        val image = ImageIO.read(file)
        val width = image.width / 2
        val scale = width.toFloat() / content.width
        val top = image.height - (content.height * scale).toInt()
        for (row in fixture.contactRows.filter { it.view.visibleOnScreen() }) {
            val center = top + ((row.view.qqWindowY() - content.qqWindowY() + row.view.height / 2) * scale).roundToInt()
            val ys = maxOf(top, center - 5) until minOf(image.height, center + 5)
            // Both strips lie beyond the names and avatars on these two published wallpapers.
            fun mean(from: Float, to: Float) = ys.flatMap { y ->
                ((width * from).roundToInt() until (width * to).roundToInt()).map { x -> labLightness(image.getRGB(x, y)) }
            }.average()
            val delta = abs(mean(.37f, .47f) - mean(.713f, .813f))
            assertTrue("${file.name} ${row.name.text} list backing ΔL*=$delta", delta <= 3.0)
        }
    }

    @Test fun captureMiniAppsChannelAndQzsStatusN8() {
        assumeTrue("Run only the N8 captures", phase == "after" && suffix == "qqnav" &&
            System.getProperty("kmeext.qq.shotCases") == "n8")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        val audit = output.resolve("audit").apply { mkdirs() }
        val failures = mutableListOf<String>()
        val prepared = File(checkNotNull(System.getProperty("kmeext.qq.samplesConverted"))).resolve("scarlet")
        val samples = checkNotNull(prepared.listFiles(File::isDirectory)).map { LoadedTheme.load(it.toPath()) }
        try {
            withThemes { loaded ->
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + samples))
                val hana = resolver.resolve("kmeer.compat.hana")
                RuntimeEnvironment.setQualifiers("+notnight")
                Host(temp.root, hana).use { host ->
                    fun capture(
                        key: String, actual: QqRenderFixture, reference: QqRenderFixture,
                        bottom: Int? = null, bars: Pair<CapturedStatusBar, CapturedStatusBar>? = null,
                    ) {
                        val content = host.activity.findViewById<View>(android.R.id.content)
                        host.layout(reference.root, content.width, content.height)
                        save(output.resolve("$key.png"), content, reference.root,
                            bottom = bottom ?: content.height, statusBars = bars)
                        val audited = audit.resolve("$key.tsv")
                        val views = if (key == "miniapps-on") checkNotNull(actual.panel).tree() else actual.root.tree()
                        val origin = content.qqWindowY()
                        val frameBottom = bottom ?: content.height
                        val textInFrame = views.filter {
                            val top = it.qqWindowY() - origin
                            top >= 0 && top + it.height <= frameBottom
                        }.toList()
                        auditQqText(audited, content, 540, textInFrame)
                        val invalid = audited.readLines().drop(1).filter { line ->
                            val fields = line.split('\t')
                            val minimum = if (fields[1].toDouble() >= 18) 3.0 else 4.5
                            (fields[3].toDoubleOrNull() ?: 0.0) < minimum || fields[4] == "true" || fields[5] == "true"
                        }
                        failures += invalid.map { "$key: $it" }
                        host.assertNoHostErrors(key)
                    }

                    for (enabled in listOf(false, true)) {
                        host.publish(hana, KmeerLab(display = KmeerLab.Display(pullDownMiniApps = enabled)))
                        val fixture = host.show("home-n8", false)
                        pullMiniApps(fixture)
                        host.awaitArtwork(650)
                        assertEquals(if (enabled) View.VISIBLE else View.INVISIBLE, fixture.panel?.visibility)
                        val reference = host.newFixture(if (enabled) "home-open" else "home", false)
                        val maker = KmeerRenderReference(hana, hana.view(HostTarget.QQ), reference,
                            originals.source("hana", null, qhd = true))
                        if (enabled) maker.assembleOpenMiniApps() else maker.assemble("home")
                        capture(if (enabled) "miniapps-on" else "miniapps-off", fixture, reference,
                            fixture.dp(if (enabled) 690 else 669))
                    }

                    val sample = samples.single { "静态" in it.manifest.name.get() }
                    val scarlet = resolver.resolve(sample.id)
                    host.publish(scarlet)
                    val fixture = host.show("assistant", false)
                    host.awaitArtwork(650)
                    val reference = host.newFixture("assistant", false)
                    val source = originals.source("scarlet", sample.manifest.name.get(), qhd = true)
                    assertEquals("1", source.setting("other_bar_font_color"))
                    KmeerRenderReference(scarlet, scarlet.view(HostTarget.QQ), reference, source).assemble("assistant")
                    val window = host.activity.window
                    val nativeDarkIcons = window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR != 0
                    assertFalse(nativeDarkIcons)
                    val color = window.statusBarColor
                    assertTrue(ColorContrast.ratio(ThemeColor(Color.WHITE), ThemeColor(color)) >= 4.5)
                    capture("assistant-statusbar", fixture, reference, bottom = fixture.dp(356), bars =
                        CapturedStatusBar(color, if (nativeDarkIcons) Color.BLACK else Color.WHITE)
                            to CapturedStatusBar(color, Color.WHITE))

                    val ling = resolver.resolve("kmeer.compat.rrine")
                    host.publish(ling)
                    val channel = host.show("channel", false)
                    host.awaitArtwork(650)
                    val native = host.newFixture("channel", false)
                    KmeerRenderReference(ling, ling.view(HostTarget.QQ), native, originals.source("rrine", null, true))
                        .assemble("channel")
                    capture("channel-native", channel, native)
                }
            }
        } finally { samples.forEach { it.source.close() } }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun captureLabOverrides() = captureLab(false)

    @Test fun captureLabOverridesDark() = captureLab(true)

    private fun captureLab(dark: Boolean) {
        assumeTrue("Run the QQ navigation captures", phase == "after" && suffix == "qqnav")
        withThemes { loaded ->
            val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
            val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory")))
            check(output.isDirectory || output.mkdirs())
            RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
            val mode = if (dark) "-dark" else ""
            val offFade = KmeerLab.Fade(0, 0, 0, 0)
            val onFade = KmeerLab.Fade(140, 240, 300, 300)
            val allBlur = KmeerLab.Blur(home = true, chat = true, side = true, other = true)
            val noBlur = KmeerLab.Blur(home = false, chat = false, side = false, other = false)
            val samples = buildList {
                for (screen in listOf("home", "chat-enabled")) {
                    add(Triple("$screen-fade-off", screen, KmeerLab(fade = offFade)))
                    add(Triple("$screen-fade-on", screen, KmeerLab(fade = onFade)))
                }
                for (rows in 3..6) add(Triple("cut-$rows", "home", KmeerLab(fold = KmeerLab.Fold(rows, true))))
                for (scale in listOf(0, 50, 100, 150)) add(Triple("top-$scale", "home", KmeerLab(topScale = scale)))
                for (screen in listOf("home", "chat-enabled", "drawer", "forward")) {
                    add(Triple("$screen-blur-off", screen, KmeerLab(blur = noBlur)))
                    add(Triple("$screen-blur-on", screen, KmeerLab(blur = allBlur)))
                }
                for (folded in listOf(false, true)) {
                    add(Triple("assistant-fold-$folded", "assistant", KmeerLab(fold = KmeerLab.Fold(4, secondaryFold = folded))))
                }
            }
            Host(temp.root, theme).use { host ->
                val heights = mutableListOf<Int>()
                val offsets = mutableListOf<Int>()
                val secondaryHeights = mutableListOf<Int>()
                for ((name, screen, lab) in samples) {
                    host.publish(theme, lab)
                    val fixture = host.show(screen, dark)
                    host.awaitArtwork()
                    assertEquals("Published Lab overrides for $name", lab.normalized(), host.labOverrides)
                    when {
                        name.startsWith("cut-") -> {
                            val list = checkNotNull(fixture.list)
                            heights += list.height
                            val viewport = IntArray(2).also(list::getLocationInWindow)[1]
                            val bottom = viewport + list.height
                            val visible = fixture.rows.map { entry ->
                                val top = IntArray(2).also(entry.row::getLocationInWindow)[1]
                                top until top + entry.row.height
                            }.filter { it.first in viewport until bottom }
                            assertEquals("Whole conversation rows for $name", lab.fold?.cutSize, visible.size)
                            assertTrue("Trailing conversation is clipped for $name", visible.all { it.last < bottom })
                        }
                        name.startsWith("top-") -> offsets += checkNotNull(fixture.list).qqWindowY()
                        name.startsWith("assistant-fold-") -> secondaryHeights += checkNotNull(fixture.list).height
                    }
                    save(output.resolve("lab-$name$mode.png"), host.activity.findViewById(android.R.id.content), null)
                    host.assertNoHostErrors(name)
                }
                assertEquals("Four measured cut heights: $heights", 4, heights.distinct().size)
                assertEquals("Four measured title spacers: $offsets", 4, offsets.distinct().size)
                assertTrue("Secondary fold must shorten the native viewport", secondaryHeights[1] < secondaryHeights[0])
            }
        }
    }

    @Test fun homePageCardKeepsItsBoundsInDarkMode() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.newFolder(), theme).use { host ->
            fun measure(dark: Boolean): Pair<Pair<Int, Int>, Float> {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                host.publish(theme)
                val fixture = host.show("home", dark)
                host.awaitArtwork(650)
                val list = checkNotNull(fixture.list)
                val content = host.activity.findViewById<View>(android.R.id.content)
                val y = list.qqWindowY() - content.qqWindowY() + fixture.dp(80)
                val pixels = captureTopStrip(content, y + 1)
                return (list.qqWindowY() to list.height) to Color.luminance(pixels[y * content.width + fixture.dp(314)])
            }
            val light = measure(false)
            val dark = measure(true)
            assertEquals(light.first, dark.first)
            assertTrue("The page card pigment remains light in day mode: $light", light.second > .55f)
            assertTrue("The page card pigment follows the dark theme: $dark", dark.second < .35f)
        }
    }

    @Test fun captureN2HomeLayouts() {
        assumeTrue("Run the N2 QQ navigation captures", phase == "after" && suffix == "qqnav")
        val referenceDir = File(checkNotNull(System.getProperty("kmeext.qq.referenceDir")))
        val originals = KmeerReferenceAssets(referenceDir)
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory")))
        val audit = output.resolve("audit").apply { mkdirs() }
        RuntimeEnvironment.setQualifiers("+notnight")
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            Host(temp.newFolder(), resolver.resolve("kmeer.compat.hana")).use { host ->
                for (module in listOf("hana", "scarlet", "amai")) {
                    val theme = resolver.resolve("kmeer.compat.$module")
                    val source = originals.source(module, "Kmeer $module", qhd = true)
                    val topPositions = mutableMapOf<Int, Int>()
                    fun sample(key: String, scale: Int = 100, scrolled: Boolean = false) {
                        host.publish(theme, KmeerLab(topScale = scale))
                        val fixture = host.show("home", false)
                        host.awaitArtwork(650)
                        val list = checkNotNull(fixture.list)
                        val content = host.activity.findViewById<View>(android.R.id.content)
                        val top = list.qqWindowY() - content.qqWindowY()
                        val expectedTop = content.qqStatusBarHeight() + when (module) {
                            "hana" -> fixture.dp(80 + 160 * scale / 100)
                            "scarlet" -> fixture.dp(110) + (content.width / 2.5f).toInt()
                            else -> fixture.dp(280)
                        }
                        val ancestors = list.parents().takeWhile { it !== content }.joinToString {
                            val margins = it.layoutParams as? ViewGroup.MarginLayoutParams
                            "${it.javaClass.simpleName}{top=${it.top}, height=${it.height}, y=${it.qqWindowY()}," +
                                " margin=${margins?.topMargin}/${margins?.bottomMargin}}"
                        }
                        assertEquals("Viewport for $key, content Y=${content.qqWindowY()}, " +
                            "layout=${host.homeLayout}, $ancestors", expectedTop, top)
                        if (scrolled) {
                            val first = fixture.rows.first().row.qqWindowY()
                            val stripBefore = captureTopStrip(content, fixture.dp(20))
                            (list as androidx.recyclerview.widget.RecyclerView).moveFixtureContent(fixture.dp(160))
                            host.awaitArtwork(650)
                            assertEquals(fixture.dp(160), first - fixture.rows.first().row.qqWindowY())
                            assertTrue("Scrolling reveals rows that were below the initial viewport",
                                fixture.rows[6].row.visibleOnScreen())
                            assertTrue("The wallpaper region stays fixed while the native list moves",
                                stripBefore.contentEquals(captureTopStrip(content, fixture.dp(20))))
                        } else topPositions[scale] = list.qqWindowY()
                        if (key == "home-hana-light") {
                            val edgeY = content.qqStatusBarHeight() + fixture.dp(230)
                            val strip = captureTopStrip(content, edgeY + 3)
                            fun lightness(dy: Int): Double {
                                val relative = Color.luminance(strip[(edgeY + dy) * content.width + 3]).toDouble()
                                return if (relative <= .008856) 903.3 * relative else 116 * Math.cbrt(relative) - 16
                            }
                            assertTrue("The rounded upper corner must not jump by 12 L* at the sheet edge",
                                kotlin.math.abs(lightness(-2) - lightness(2)) < 12)
                        }
                        val reference = host.newFixture("home", false)
                        KmeerRenderReference(theme, theme.view(HostTarget.QQ), reference, source,
                            mapOf("top_h_size_f" to scale.toString()))
                            .assemble(if (scrolled) "home-scroll" else "home")
                        host.layout(reference.root, content.width, content.height)
                        save(output.resolve("$key.png"), content, reference.root)
                        val labels = fixture.rows.asSequence().filter { row -> insideAuditViewport(row.row, list, theme, false) }
                            .flatMap { row -> row.row.tree() } + fixture.tab.tree()
                        auditQqText(audit.resolve("$key.tsv"), content, 540, labels.asIterable())
                        host.assertNoHostErrors(key)
                    }
                    sample("home-$module-light")
                    if (module == "hana") {
                        sample("home-hana-scrolled-light", scrolled = true)
                        for (scale in listOf(0, 100, 150)) sample("home-hana-top-$scale-light", scale)
                        assertEquals(host.activity.resources.displayMetrics.density * 160,
                            (topPositions.getValue(100) - topPositions.getValue(0)).toFloat())
                        assertEquals(host.activity.resources.displayMetrics.density * 80,
                            (topPositions.getValue(150) - topPositions.getValue(100)).toFloat())
                    }
                }
            }
        }
    }

    private fun captureTopStrip(content: View, height: Int): IntArray {
        val bitmap = Bitmap.createBitmap(content.width, height, Bitmap.Config.ARGB_8888)
        try {
            content.draw(Canvas(bitmap))
            return IntArray(bitmap.width * height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, height) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun homeHeaderCoordinatesReachTheNativeAvatarSearchBoxAndAdd() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
            for (module in n3bModules) {
                host.publish(resolver.resolve("kmeer.compat.$module"))
                val fixture = host.show("home-header-native", false)
                host.awaitArtwork(650)
                val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
                val header = content.homeHeader()
                val list = checkNotNull(fixture.list)
                val search = checkNotNull(list.tree().firstOrNull { it.isType(QqFinders.SEARCH_BAR) })
                assertEquals("$module retains the search listener", true, search.hasOnClickListeners())
                assertEquals("$module removes the search item from layout", View.GONE, search.visibility)
                assertEquals("$module collapses the original list search", 0, search.layoutParams.height)
                val row = fixture.rows.first().row
                assertTrue("$module search consumes no list space",
                    row.qqWindowY() - list.qqWindowY() < fixture.dp(46))
                val nativeTitle = checkNotNull(QqViewSignals(host.activity).homeTitle)
                assertEquals(View.INVISIBLE, nativeTitle.visibility)
                val actions = listOf("头像" to "QQ侧栏", "搜索" to "搜索",
                    "消息盒子，5条未读" to "QQ消息盒子", "添加" to "QQ加号菜单")
                for ((caption, destination) in actions) {
                    fixture.lastClickedHostControl = null
                    val target = when {
                        caption == "添加" -> {
                            assertNull("$module keeps its extra action in the menu", header.control(caption))
                            openHomeActions(content, module, host)
                            checkNotNull(content.control(if (module == "scarlet") "QQ 添加" else caption))
                        }
                        module == "rrine" && caption == "搜索" -> {
                            assertNull(header.control(caption))
                            openHomeActions(content, module, host)
                            checkNotNull(content.control(caption, exclude = header))
                        }
                        else -> checkNotNull(header.control(caption)) { "$module $caption is missing" }
                    }
                    tap(content, target, verifyPress = caption.startsWith("消息盒子"))
                    assertEquals("$module $caption", destination, fixture.lastClickedHostControl)
                    assertEquals(View.INVISIBLE, nativeTitle.visibility)
                }
                if (module == "usagi") {
                    val fold = checkNotNull(content.control("展开会话列表"))
                    val collapsed = list.height
                    tap(content, fold)
                    host.awaitNavigation()
                    assertTrue("Rabbit fold stays reachable with the header mounted", list.height > collapsed)
                }
                val tab = fixture.tabButtons[0] as ViewGroup
                tab.contentDescription = null
                val badge = View(host.activity).apply { contentDescription = "12" }
                tab.addView(badge, 1, 1)
                host.awaitArtwork()
                assertNotNull(header.control("消息盒子，12条未读"))
                badge.contentDescription = ""
                host.awaitArtwork()
                assertNotNull(header.control("消息盒子，99+条未读"))
            }
        }
    }

    private fun openHomeActions(content: View, module: String, host: Host) {
        if (module in setOf("usagi", "amai", "breeze")) {
            val rail = if (module == "breeze") "联系人" else "消息"
            tap(content, checkNotNull(content.control(rail)), hold = true)
        } else tap(content, checkNotNull(content.control("展开快捷导航")))
        host.awaitNavigation()
    }

    @Test fun homeHeaderMessageChooserHandsFriendMessagesBackToQQ() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork(650)
            val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
            tap(content, checkNotNull(content.homeHeader().control("消息盒子，5条未读")))
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = checkNotNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
            val list = dialog.listView
            host.layout(dialog.window!!.decorView, fixture.dp(411), fixture.dp(520))
            shadowOf(Looper.getMainLooper()).idle()
            val first = checkNotNull(list.getChildAt(0))
            assertTrue(list.performItemClick(first, 0, list.adapter.getItemId(0)))
            assertEquals("conversation", fixture.lastClickedTab)
        }
    }

    @Test fun homeHeaderRestoresQQWhenAnActionDisappearsAndLogsOnce() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork(650)
            val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
            content.homeHeader()
            val title = checkNotNull(QqViewSignals(host.activity).homeTitle)
            val add = checkNotNull(fixture.nativeHomeAdd)
            add.setOnClickListener(null)
            repeat(3) { host.awaitArtwork() }
            assertEquals(View.VISIBLE, title.visibility)
            assertEquals(fixture.dp(46), checkNotNull(QqViewSignals(host.activity).homeSearch).height)
            assertFalse((0 until content.childCount).any { content.getChildAt(it) is QqHomeHeaderView })
            assertEquals(1, host.headerFallbacks)
            add.setOnClickListener { fixture.lastClickedHostControl = "QQ加号菜单" }
            host.awaitArtwork()
            openHomeActions(content, "hana", host)
            tap(content, checkNotNull(content.control("添加")))
            assertEquals("QQ加号菜单", fixture.lastClickedHostControl)
        }
    }

    @Test fun flanTimeCapsuleUsesTheImportedAuthorColorN3c() {
        val folder = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)?.resolve("scarlet")
        assumeTrue("Set KMEEXT_KMEER_SAMPLES to exercise the imported Flan capsule", folder != null)
        withThemes { loaded ->
            val samples = checkNotNull(folder).listFiles(File::isDirectory).orEmpty().map { LoadedTheme.load(it.toPath()) }
            try {
                val imported = samples.single { "[动态3]" in it.manifest.name.get() }
                val theme = ThemeResolver(InMemoryThemeRepository(loaded + imported)).resolve(imported)
                Host(temp.root, theme).use { host ->
                    val fixture = host.show("home", false)
                    host.awaitArtwork(650)
                    val time = fixture.rows.first().fill.tree().filterIsInstance<android.widget.TextView>()
                        .single { it.text.toString() == "09:42" }
                    val capsule = (time.background as android.graphics.drawable.InsetDrawable).drawable as android.graphics.drawable.GradientDrawable
                    assertEquals(0xfffde0a8.toInt(), capsule.color?.defaultColor)
                    assertEquals(fixture.dp(12).toFloat(), capsule.cornerRadius)
                }
            } finally { samples.forEach { it.source.close() } }
        }
    }

    @Test fun flanHomeMatchesKmeerListOriginAndRetainsTheTimeCapsule() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.scarlet")
        Host(temp.root, theme, stillFrames = true).use { host ->
            for (dark in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                val fixture = host.show("home", dark)
                host.awaitArtwork()
                val view = theme.view(HostTarget.QQ, dark)
                val reference = host.newFixture("home", dark)
                KmeerRenderReference(theme, view, reference, null).assemble("home")
                host.layout(reference.root, fixture.root.width, fixture.root.height)
                val liveTop = fixture.rows.first().row.qqWindowY() - fixture.root.qqWindowY()
                val referenceTop = reference.rows.first().row.parents().takeWhile { it !== reference.root }.sumOf { it.top }
                val delta = abs(liveTop - referenceTop) / fixture.root.resources.displayMetrics.density
                assertTrue("Flan first-row delta in dark=$dark is ${delta}dp", delta <= 2f)

                val time = fixture.rows.first().fill.tree().filterIsInstance<TextView>()
                    .single { it.text.toString() == "09:42" }
                val capsule = (time.background as android.graphics.drawable.InsetDrawable)
                    .drawable as android.graphics.drawable.GradientDrawable
                val fill = checkNotNull(capsule.color).defaultColor
                assertEquals(fixture.dp(36), time.paddingStart)
                assertEquals(fixture.dp(12).toFloat(), capsule.cornerRadius)
                if (dark) {
                    fun lightness(color: Int) = 116 * cbrt(ColorContrast.luminance(ThemeColor(color))) - 16
                    val elevation = lightness(fill) - lightness(view.qqHomePanelColor())
                    assertTrue("Flan capsule elevation is $elevation L*", elevation in 6.0..8.0)
                } else assertEquals(0xfff0f0f0.toInt(), fill)
            }
        }
    }

    @Test fun rabbitHomeSearchOnlyShowsTheCenteredCaption() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.usagi")
        Host(temp.root, theme, stillFrames = true).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork()
            val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
            val search = checkNotNull(content.homeHeader().control("搜索"))
            assertTrue(search.tree().none { it is ImageView })
            val hint = search.tree().filterIsInstance<TextView>().single()
            assertEquals("搜索一下", hint.text.toString())
            assertEquals(Gravity.CENTER, hint.gravity)
            assertEquals(search.width, hint.width)
            tap(content, search)
            assertEquals("搜索", fixture.lastClickedHostControl)
        }
    }

    private val n3bModules = listOf("hana", "usagi", "scarlet", "amai", "rrine", "ocha", "breeze")

    @Config(qualifiers = "w411dp-h1000dp-xxhdpi")
    @Test fun homeHeaderGeometryMatchesReferenceForAllSevenBases() = compareHomeHeaders()

    @Config(qualifiers = "w411dp-h1000dp-xxhdpi")
    @Test fun captureN3cHomeHeaders() {
        assumeTrue("Run the N3c header captures", phase == "after" && suffix == "qqnav")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory")))
        compareHomeHeaders(originals, output)
    }

    @Test fun allSevenHomesMeetKmeerGeometryWithinFourDp() = compareHomeHeaders(fullHome = true)

    @Test fun clearSkyReturnsTheSummaryIndentWhenNativeTimeClears() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.breeze")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork()
            val row = fixture.rows.first()
            val labels = row.fill.tree().filterIsInstance<TextView>().toList()
            val summary = labels.single { it.text == "周末的计划发给你了" }
            val native = labels.single { it.text == "09:42" && it.visibility == View.GONE }
            assertTrue(summary.paddingStart > 0)
            native.text = ""
            host.bindConversation(row)
            host.awaitArtwork()
            assertEquals(0, summary.paddingStart)
            assertNull(row.fill.findViewWithTag<View>("qq-kmeer-conversation-clock"))
        }
    }

    @Test fun darkHomeRetainsWordmarksDecorationsAndRaisedCardsN11() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val output = n11Output()
        val originals = n11References(output)
        RuntimeEnvironment.setQualifiers("+night")
        Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
            for (module in QQ_REPLACEMENT_DRAWERS) {
                val theme = resolver.resolve("kmeer.compat.$module")
                host.publish(theme, KmeerLab(fold = KmeerLab.Fold(initialFold = true)))
                val fixture = host.show("home", true)
                host.awaitArtwork(650)
                val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
                val view = theme.view(HostTarget.QQ, true)
                val panel = view.qqHomePanelColor()
                val logo = content.homeHeader().findViewWithTag<ImageView>("qq-home-logo")
                if (module in setOf("hana", "ocha", "scarlet", "amai")) {
                    val original = checkNotNull(logo?.drawable as? BitmapDrawable).bitmap
                    val color = qqMonochromeLogoColor(original)
                    if (module == "amai") {
                        assertNull(color)
                        assertNull(logo.imageTintList)
                    } else {
                        assertNotNull("$module monochrome wordmark", color)
                        if (module == "scarlet") {
                            assertEquals(view.model.color("textPrimary")?.argb, logo.imageTintList?.defaultColor)
                            assertTrue(ColorContrast.ratio(ThemeColor(checkNotNull(logo.imageTintList).defaultColor),
                                ThemeColor(panel)) >= 3)
                        }
                    }
                }
                val bitmap = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
                try {
                    content.draw(Canvas(bitmap))
                    if (module == "scarlet") {
                        val start = fixture.dp(120)
                        val end = checkNotNull(fixture.list).qqWindowY() - content.qqWindowY()
                        var linePixels = 0
                        for (y in start until end step 2) for (x in 0 until bitmap.width step 2) {
                            if (bitmap.getPixel(x, y) == 0xffffe0e0.toInt()) linePixels++
                        }
                        assertTrue("Flan wave retains the authored pink line", linePixels > 100)
                    }
                    if (module == "rrine") {
                        val panelL = drawerLab(panel)[0]
                        fun lAt(x: Int, y: Int) = drawerLab(bitmap.getPixel(x, y))[0]
                        for ((i, row) in fixture.rows.take(4).withIndex()) {
                            val y = row.fill.qqWindowY() - content.qqWindowY() + row.fill.height / 4
                            val delta = lAt(content.width * 2 / 3, y) - panelL
                            assertTrue("Rrine conversation row $i ΔL* $delta", delta in 6.0..8.0)
                        }
                        for (role in listOf("profile", "message")) {
                            val card = checkNotNull(content.findViewWithTag<View>("qq-home-rrine-$role-card"))
                            val xy = IntArray(2).also(card::getLocationInWindow)
                            val origin = IntArray(2).also(content::getLocationInWindow)
                            val delta = lAt(xy[0] - origin[0] + card.width / 2,
                                xy[1] - origin[1] + card.height / 7) - panelL
                            assertTrue("Rrine $role header card ΔL* $delta", delta in 6.0..8.0)
                        }
                    }
                    if (module in setOf("breeze", "ocha", "usagi")) {
                        val row = fixture.rows.first().fill
                        val y = row.qqWindowY() - content.qqWindowY() + row.height / 4
                        val fill = drawerLab(bitmap.getPixel(content.width * 2 / 3, y))[0]
                        val gutter = drawerLab(bitmap.getPixel(fixture.dp(8), y))[0]
                        assertTrue("$module row remains visible against its wallpaper", kotlin.math.abs(fill - gutter) >= 6)
                    }
                } finally { bitmap.recycle() }
                if (output != null && originals != null && module in setOf("scarlet", "rrine")) {
                    val reference = host.newFixture("home", true)
                    KmeerRenderReference(theme, view, reference, originals.source(module, null, qhd = true),
                        mapOf("h_fold" to "true")).assemble("home")
                    host.layout(reference.root, content.width, content.height)
                    save(output.resolve("home-$module-dark.png"), content, reference.root)
                }
                host.assertNoHostErrors("$module dark home")
            }
        }
    }

    @Test fun n11KmeerReleaseSamplesUseTheirArtworkAndNativeControls() {
        val prepared = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)
        assumeTrue("Set KMEEXT_KMEER_SAMPLES to check converted releases", prepared != null)
        val variants = mapOf("hana" to "无漂浮", "scarlet" to "静态")
        val samples = variants.keys.flatMap { module ->
            checkNotNull(prepared).resolve(module).listFiles(File::isDirectory).orEmpty().map { LoadedTheme.load(it.toPath()) }
        }
        try {
            withThemes { loaded ->
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + samples))
                RuntimeEnvironment.setQualifiers("+night")
                Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
                    for ((module, marker) in variants) {
                        val sample = samples.single { marker in it.manifest.name.get() }
                        host.publish(resolver.resolve(sample), KmeerLab(display = KmeerLab.Display(pullDownMiniApps = true)))
                        host.show("drawer", true)
                        host.awaitArtwork()
                        val drawer = checkNotNull(host.activity.findViewById<View>(android.R.id.content)
                            .findViewWithTag<View>("kmeext-drawer"))
                        verifyDrawerMoreIcon(module, drawer, builtIn = false)
                        val assistant = host.show("assistant", true)
                        val content = host.activity.findViewById<View>(android.R.id.content)
                        val header = checkNotNull(content.findViewWithTag<View>("kmeext-qzs-header"))
                        assertEquals("群助手", header.findViewWithTag<TextView>("kmeext-qzs-title")?.text?.toString())
                        assertEquals(assistant.dp(110), checkNotNull(assistant.list).qqWindowY() - content.qqWindowY())
                        val home = host.show("home-n8", true)
                        pullMiniApps(home)
                        host.awaitArtwork()
                        val hint = checkNotNull(home.panel).tree().filterIsInstance<TextView>()
                            .single { it.text.toString() == "下滑查看全部" }
                        assertNull(hint.background)
                        assertEquals(0f, hint.shadowRadius, .01f)
                        host.assertNoHostErrors(sample.manifest.name.get())
                    }
                }
            }
        } finally { samples.forEach { it.source.close() } }
    }

    @Test fun captureHomepageAcceptanceN9() {
        assumeTrue("Run only the N9 captures", phase == "after" && suffix == "qqnav-n9")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        compareHomeHeaders(originals, output, fullHome = true)
    }

    private fun compareHomeHeaders(
        originals: KmeerReferenceAssets? = null, output: File? = null, fullHome: Boolean = false,
    ) = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val audits = output?.resolve("audit")?.apply { mkdirs() }
        val differences = mutableListOf<String>()
        val summary = mutableListOf<HomeAcceptance>()
        Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
            if (!fullHome) host.heightDp = 1000
            for (module in n3bModules) {
                val theme = resolver.resolve("kmeer.compat.$module")
                val source = originals?.source(module, "Kmeer $module", qhd = true)
                val modes = if (module in setOf("hana", "scarlet", "rrine")) listOf(false, true) else listOf(false)
                val measurements = mutableListOf<String>()
                val lightPositions = mutableMapOf<String, Int>()
                for (dark in modes) {
                    RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                    host.publish(theme, KmeerLab(fold = KmeerLab.Fold(initialFold = true)))
                    val fixture = host.show("home", dark)
                    host.awaitArtwork(650)
                    val content = host.activity.findViewById<ViewGroup>(android.R.id.content)
                    val header = content.homeHeader()
                    val list = checkNotNull(fixture.list)
                    val reference = host.newFixture("home", dark)
                    val key = "home-header-$module-${if (dark) "dark" else "light"}"
                    val view = theme.view(HostTarget.QQ, dark)
                    val renderer = KmeerRenderReference(theme, view, reference, source, mapOf("h_fold" to "true"))
                    renderer.assemble("home")
                    host.layout(reference.root, content.width, content.height)
                    val headerContents = (0 until header.childCount).flatMap { header.getChildAt(it).tree().toList() }
                    val expectedRoles = if (module == "rrine") setOf("头像", "消息盒子") else setOf("头像", "搜索", "消息盒子")
                    val headControls = headerContents.filter { it.isClickable }.associateBy {
                        it.contentDescription?.toString()?.substringBefore('，')
                    }
                    assertEquals("$key Kmeer author controls only", expectedRoles, headControls.keys)
                    val referenceFold = reference.root.findViewWithTag<View>("kmeer-rabbit-fold")
                    val box = headControls.getValue("消息盒子")
                    val boxMark = box.tree().filterIsInstance<ImageView>().last()
                    assertEquals("$key unread art is visible", View.VISIBLE, boxMark.visibility)
                    assertTrue("$key unread is not painted as digits", box.tree().none { it is android.widget.TextView })

                    fun bounds(live: View, peer: View, label: String, compareWidth: Boolean = true) {
                        val loc = IntArray(2).also(live::getLocationInWindow)
                        val origin = IntArray(2).also(content::getLocationInWindow)
                        val actual = listOf(loc[0] - origin[0], loc[1] - origin[1], live.width, live.height)
                        val parents = peer.parents().takeWhile { it !== reference.root }.toList()
                        val expected = listOf(parents.sumOf { it.left }, parents.sumOf { it.top }, peer.width, peer.height)
                        val deltas = actual.zip(expected).map { (left, right) -> kotlin.math.abs(left - right) }
                        measurements += listOf(key, label, actual.joinToString(","), expected.joinToString(","), deltas.joinToString(","))
                            .joinToString("\t")
                        if (deltas.withIndex().any { (index, delta) ->
                                (compareWidth || index != 2) && delta > fixture.dp(4)
                            }) differences += "$key $label bounds $actual vs $expected"
                        if (!dark) lightPositions[label] = actual[1]
                        else if (kotlin.math.abs(lightPositions.getValue(label) - actual[1]) > fixture.dp(1)) {
                            differences += "$key $label moved between light and dark"
                        }
                    }

                    val slots = mapOf("头像" to "avatar", "搜索" to "search", "消息盒子" to "messageBox")
                    for ((label, role) in slots) {
                        val live = headControls[label] ?: continue
                        val peer = checkNotNull(reference.root.findViewWithTag<View>(
                            if (module == "usagi" && role == "search") "kmeer-rabbit-search" else "kmeer-head-$role")) {
                            "$key missing source $role"
                        }
                        bounds(live, peer, role)
                        val liveImages = live.tree().filterIsInstance<ImageView>().toList()
                        val sourceImages = peer.tree().filterIsInstance<ImageView>().toList()
                        when (role) {
                            "avatar" -> sourceImages.firstOrNull()?.let { original ->
                                (original.drawable as? BitmapDrawable)?.let { assertAuthorColor(liveImages.first(), it.bitmap) }
                            }
                            else -> liveImages.zip(sourceImages).forEach { (drawn, original) ->
                                (original.drawable as? BitmapDrawable)?.let { assertAuthorColor(drawn, it.bitmap) }
                            }
                        }
                    }
                    if (module in setOf("hana", "scarlet", "ocha")) {
                        val logo = checkNotNull(header.findViewWithTag<ImageView>("qq-home-logo"))
                        val original = checkNotNull(reference.root.findViewWithTag<ImageView>("kmeer-head-logo"))
                        val bitmap = (original.drawable as BitmapDrawable).bitmap
                        if (!dark || logo.imageTintList == null) assertAuthorColor(logo, bitmap)
                        else assertNotNull(qqMonochromeLogoColor(bitmap))
                    }
                    if (referenceFold != null) {
                        val runtimeFold = checkNotNull(content.control("展开会话列表")) as ImageView
                        bounds(runtimeFold, referenceFold, "rabbit fold")
                        assertAuthorColor(runtimeFold, ((referenceFold as ImageView).drawable as BitmapDrawable).bitmap)
                    }
                    bounds(fixture.rows.first().row, reference.rows.first().row, "first row", compareWidth = false)
                    assertTrue("$key shows the first row", fixture.rows.first().row.visibleOnScreen())
                    val bonus = fixture.rows.flatMap { it.row.tree().filterIsInstance<TextView>().toList() }
                        .first { it.text.toString() == "会员" }
                    assertEquals("$key hides QQ membership decoration", View.GONE, bonus.visibility)
                    val time = fixture.rows.first().fill.tree().filterIsInstance<android.widget.TextView>().first {
                        it.text.toString() == "09:42"
                    }
                    if (module == "scarlet") {
                        assertTrue(time.background is android.graphics.drawable.InsetDrawable)
                        assertEquals(fixture.dp(36), time.paddingStart)
                    }
                    if (module == "rrine") assertEquals(fixture.dp(14), fixture.rows.first().name.paddingStart)
                    fun checkNavigationArt(label: String, vararg assets: String) {
                        val target = checkNotNull(content.control(label, exclude = header)) { "$key $label" }
                        val drawn = target.tree().filterIsInstance<ImageView>().first()
                        val asset = checkNotNull(assets.firstNotNullOfOrNull(renderer::bundledIcon)) { "$key $label artwork" }
                        assertAuthorColor(drawn, asset)
                    }
                    if (module in setOf("hana", "ocha", "rrine", "scarlet")) {
                        if (module == "scarlet") checkNavigationArt("展开快捷导航", "tab.expandFlan", "tab.expand")
                        else checkNavigationArt("展开快捷导航", "tab.expand")
                    } else {
                        if (module != "breeze") checkNavigationArt("消息", "tab.message")
                        checkNavigationArt("联系人", "tab.contacts")
                        checkNavigationArt("动态", "tab.discover")
                    }
                    if (fullHome) {
                        host.awaitArtwork(120)
                        val density = content.resources.displayMetrics.density
                        val acceptance = HomeAcceptance(module, dark, density)
                        acceptance.read(content, header, fixture, reference, host.homeCardRoles())
                        if (!dark) summary += acceptance
                        differences += acceptance.errors()
                        audits?.resolve("$key-bounds.tsv")?.writeText(acceptance.tsv())
                    }
                    if (output != null && audits != null) {
                        val filename = if (fullHome) "home-$module-${if (dark) "dark" else "light"}" else key
                        save(output.resolve("$filename.png"), content, reference.root)
                        val rows = fixture.rows.filter { insideAuditViewport(it.row, list, theme, dark) }
                            .flatMap { it.row.tree().toList() }
                        val audit = audits.resolve("$key.tsv")
                        auditQqText(audit, content, 540, headerContents + rows)
                        if (fullHome) {
                            val unreadable = audit.readLines().drop(1).filter { line ->
                                val fields = line.split('\t')
                                val minimum = if (fields[1].toFloat() >= 18f) 3.0 else 4.5
                                (fields[3].toDoubleOrNull() ?: 0.0) < minimum || fields[4] == "true" || fields[5] == "true"
                            }
                            differences += unreadable.map { "$key text $it" }
                        }
                    }
                    if (!fullHome && !dark && module in setOf("hana", "rrine", "ocha", "scarlet")) {
                        openHomeActions(content, module, host)
                        when (module) {
                            "scarlet" -> {
                                checkNavigationArt("QQ 消息", "tab.flanMessage", "tab.message")
                                checkNavigationArt("QQ 联系人", "tab.flanContacts", "tab.contacts")
                                checkNavigationArt("QQ 动态", "tab.flanDiscover", "tab.discover")
                            }
                            "rrine" -> {
                                checkNavigationArt("联系人", "tab.contacts")
                                checkNavigationArt("搜索", "tab.search", "titleBar.search")
                                checkNavigationArt("动态", "tab.discover")
                            }
                            else -> {
                                checkNavigationArt("消息", "tab.message")
                                checkNavigationArt("联系人", "tab.contacts")
                                checkNavigationArt("动态", "tab.discover")
                            }
                        }
                        if (output != null && module in setOf("hana", "rrine")) {
                            val menuReference = host.newFixture("home", false)
                            KmeerRenderReference(theme, view, menuReference, source, mapOf("h_fold" to "true")).assemble("home-menu")
                            host.layout(menuReference.root, content.width, content.height)
                            save(output.resolve("home-menu-$module-light.png"), content, menuReference.root)
                        }
                    }
                    host.assertNoHostErrors(key)
                }
                audits?.resolve("$module-geometry.tsv")?.writeText(
                    (listOf("scene\telement\tKmeextXYWH\tKmeerXYWH\tdeltas") + measurements).joinToString("\n", postfix = "\n"))
            }
        }
        if (fullHome) output?.resolve("geometry-summary.md")?.writeText(HomeAcceptance.summary(summary))
        assertTrue(differences.joinToString("\n"), differences.isEmpty())
    }

    private fun assertAuthorColor(view: ImageView, original: Bitmap) {
        val art = checkNotNull(view.drawable as? BitmapDrawable)
        assertNull(art.colorFilter)
        assertNull(view.colorFilter)
        assertNull(view.imageTintList)
        val output = art.bitmap
        val sourceColor = FloatArray(3)
        val actualColor = FloatArray(3)
        for (y in 0 until original.height step maxOf(1, original.height / 32)) {
            for (x in 0 until original.width step maxOf(1, original.width / 32)) {
                val source = original.getPixel(x, y)
                if (Color.alpha(source) < 240) continue
                val actual = output.getPixel(x * output.width / original.width, y * output.height / original.height)
                Color.colorToHSV(source, sourceColor)
                Color.colorToHSV(actual, actualColor)
                assertEquals("Asset saturation", sourceColor[1], actualColor[1], .03f)
                assertEquals("Asset value", sourceColor[2], actualColor[2], .03f)
                if (sourceColor[1] > .12f) {
                    val distance = kotlin.math.abs(sourceColor[0] - actualColor[0])
                    assertTrue("Asset hue", minOf(distance, 360f - distance) <= 360f * .03f)
                }
            }
        }
    }

    private fun ViewGroup.homeHeader(): QqHomeHeaderView = checkNotNull(
        (0 until childCount).map(::getChildAt).filterIsInstance<QqHomeHeaderView>().singleOrNull()) {
        "Expected the installed Kmeer header"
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
        val fidelityShots = suffix == "fix6"
        val screens = if (fidelityShots) allScreens + "home-scroll" else allScreens
        val pages = screens.filter { pageFilters.isEmpty() || it in pageFilters }
        val selected = themes.filter { filters.isEmpty() || it.label in filters }
        if (selected.isEmpty()) return
        val referenceAssets = System.getProperty("kmeext.qq.referenceDir")?.let { KmeerReferenceAssets(File(it)) }
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory")))
        check(output.isDirectory || output.mkdirs())
        val report = VisualReport(checkNotNull(this.themes.parentFile), local)
        Host(temp.root, selected.first().theme, stillFrames = true).use { host ->
            registerFlanActivities(host.activity)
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
                        val navigationRoot = host.activity.findViewById<View>(android.R.id.content)
                        val launcher = navigationRoot.control("展开快捷导航")
                        if (phase == "after" && screen in setOf("home-menu", "home-menu-closed") && launcher != null) {
                            val previousScale = ValueAnimator.getDurationScale()
                            val setter = ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType)
                            setter.invoke(null, 0f)
                            try {
                                launcher.performClick()
                                host.awaitNavigation()
                                if (screen == "home-menu-closed") {
                                    checkNotNull(navigationRoot.control("收起快捷导航")).performClick()
                                    host.awaitNavigation()
                                    assertNull(navigationRoot.control("联系人", fixture.tab))
                                }
                            } finally {
                                setter.invoke(null, previousScale)
                            }
                        }
                        if (screen == "home-scroll") {
                            (fixture.list as androidx.recyclerview.widget.RecyclerView).moveFixtureContent(fixture.dp(160))
                            host.awaitArtwork()
                        }
                        val standaloneSakura = label == "sakura" && screen.startsWith("chat")
                        val content = if (standaloneSakura) fixture.root
                            else host.activity.findViewById<View>(android.R.id.content)
                        if (standaloneSakura && phase != "before" && dark && screen == "chat-enabled") {
                            assertSakuraGradient(content, fixture)
                        }
                        val reference = if (module != null && suffix !in setOf("dark", "qq4")) host.newFixture(screen, dark).also {
                            val renderer = KmeerRenderReference(theme, theme.view(HostTarget.QQ, dark), it, source)
                            if (screen == "home-half" || screen == "home-open") renderer.assembleOpenMiniApps()
                            else renderer.assemble(screen)
                            host.layout(it.root, content.width, content.height)
                        } else null
                        val postfix = suffix.takeIf { it.isNotEmpty() }?.let { "-$it" }.orEmpty()
                        val filename = if (suffix == "qq4" && screen == "chat-enabled") {
                            "qq-chat-${label.removeSuffix("-static")}-$mode.png"
                        } else "$key-$phase$postfix.png"
                        if (suffix != "lint") save(output.resolve(filename), content, reference?.root)
                        if (fidelityShots) continue
                        val referenceEdges = reference?.let {
                            referenceBubbleEdges(it.visualScene(it.root, screen).bubbles, it.root)
                        }.orEmpty()
                        host.lintMatrix(fixture, content, screen, label, dark, light, report, theme,
                            shot.stress, themes.firstOrNull { it.label != label }?.theme, referenceEdges)
                        if (phase == "after" && suffix == "qqnav") {
                            val signals = QqViewSignals(host.activity)
                            val scope = when (screen) {
                                "home-pull" -> fixture.root.tree()
                                    .filterIsInstance<com.tencent.qqnt.chats.view.ConversationPullRefreshHeaderView>()
                                    .flatMap { it.tree() }
                                "home-half", "home-open" -> fixture.panel?.tree()
                                "drawer" -> signals.drawer?.tree()
                                "login" -> fixture.root.tree().filterIsInstance<android.widget.EditText>()
                                "assistant" -> content.tree().filter { label ->
                                    fixture.list?.let { list ->
                                        !label.parents().any { it === list } || insideAuditViewport(label, list, theme, dark)
                                    } ?: true
                                }
                                "forward" -> content.tree()
                                "group-todo" -> signals.notificationList?.tree()
                                "home" -> fixture.rows.asSequence().filter { row ->
                                    fixture.list?.let { insideAuditViewport(row.row, it, theme, dark) } == true
                                }.flatMap { it.row.tree() } + fixture.tab.tree()
                                else -> null
                            }
                            if (scope != null) {
                                val audits = output.resolve("audit").apply { mkdirs() }
                                auditQqText(audits.resolve("$key.tsv"), content, if (reference == null) 1080 else 540, scope.asIterable())
                            }
                        }
                    }
                }
            }
        }
        report.finish()
    }

    @Test
    @Config(qualifiers = "w411dp-h1000dp-xxhdpi")
    fun foldSizesAndNativeRowGeometryN5() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        Host(temp.root, resolver.resolve("kmeer.compat.usagi")).use { host ->
            host.heightDp = 1000
            for (module in listOf("usagi", "ocha", "rrine", "hana", "scarlet", "amai", "breeze")) {
                val theme = resolver.resolve("kmeer.compat.$module")
                val folds = module in setOf("usagi", "ocha", "rrine")
                val counts = if (folds) 3..6 else 5..5
                for (count in counts) {
                    host.publish(theme, KmeerLab(fold = KmeerLab.Fold(cutSize = count, initialFold = true)))
                    val fixture = host.show("home", false)
                    host.awaitArtwork(650)
                    val content = host.activity.findViewById<View>(android.R.id.content)
                    val list = checkNotNull(fixture.list)
                    val first = fixture.rows.first()
                    assertEquals("$module row height", fixture.dp(80), first.row.height)
                    assertEquals("$module avatar width", fixture.dp(52), first.avatar.width)
                    assertEquals("$module avatar height", fixture.dp(52), first.avatar.height)
                    assertEquals(fixture.dp(14), first.avatar.qqWindowY() - first.row.qqWindowY())
                    fun x(view: View) = IntArray(2).also(view::getLocationInWindow)[0]
                    assertEquals("$module avatar left", fixture.dp(if (module == "breeze") 35 else 38),
                        x(first.avatar) - x(first.row))
                    assertEquals("$module text leading gap", fixture.dp(10),
                        x(first.name) - x(first.avatar) - first.avatar.width)
                    val open = content.control("展开会话列表")
                    if (folds) {
                        checkNotNull(open)
                        assertEquals("$module cut $count", fixture.dp(7 + count * 80), list.height)
                        val collapsed = list.height
                        tap(content, open)
                        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(140))
                        assertEquals("Expanding must honor the 330ms start delay", collapsed, list.height)
                        host.awaitNavigation()
                        assertTrue("$module expanded after 660ms", list.height > collapsed)
                        val close = checkNotNull(content.control("折叠会话列表"))
                        assertTrue("$module fold control is on screen", close.visibleOnScreen())
                        tap(content, close)
                        val stored = host.activity.getSharedPreferences("kmeext_qq_home_fold", 0)
                        assertTrue("$module collapse must reach its handler", stored.getBoolean("$module:true", false))
                        host.awaitNavigation()
                        host.assertNoHostErrors("$module folding cut $count")
                        assertEquals("$module cut $count collapsed after toggling", collapsed, list.height)
                    } else assertNull(open)
                    val labels = first.row.tree().filterIsInstance<android.widget.TextView>().toList()
                    assertEquals(qqHomeTitleSp(module) * first.name.resources.displayMetrics.scaledDensity, first.name.textSize, 1f)
                    val top = labels.singleOrNull { it.text == "TOP" }
                    if (module == "hana") {
                        assertTrue(checkNotNull(top).isShown)
                        assertTrue(top.qqWindowY() > first.name.qqWindowY())
                    } else if (module == "scarlet") {
                        assertNull(top)
                        assertTrue(labels.none { it.text == "置顶" && it.isShown })
                    }
                }
            }
        }
    }

    @Test fun lingMessageBoxBindsItsOwnRowBackgroundN5() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.rrine")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork(650)
            val row = fixture.rows[2]
            fun patch(): IntArray {
                val paint = checkNotNull(row.fill.background)
                val bitmap = Bitmap.createBitmap(180, 80, Bitmap.Config.ARGB_8888)
                return try {
                    val bounds = android.graphics.Rect(paint.bounds)
                    paint.setBounds(0, 0, 180, 80)
                    paint.draw(Canvas(bitmap))
                    paint.bounds = bounds
                    IntArray(180 * 80).also { bitmap.getPixels(it, 0, 180, 0, 0, 180, 80) }
                } finally { bitmap.recycle() }
            }
            val original = patch()
            val title = row.name.text
            row.name.text = "消息盒子"
            host.bindConversation(row)
            assertTrue("The native message-box row must use its dedicated patch", !original.contentEquals(patch()))
            row.name.text = title
            host.bindConversation(row)
            assertTrue("Rebinding an ordinary native row restores the conversation patch", original.contentEquals(patch()))
        }
    }

    @Test fun captureFoldAndRowsN5() {
        assumeTrue("Run the N5 QQ navigation captures", phase == "after" && suffix == "qqnav")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            Host(temp.root, resolver.resolve("kmeer.compat.usagi")).use { host ->
                val lightGeometry = mutableMapOf<String, List<Int>>()
                val lightRows = mutableMapOf<String, List<Int>>()
                for (dark in listOf(false, true)) {
                    RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                    for (module in listOf("usagi", "ocha", "hana")) {
                        val theme = resolver.resolve("kmeer.compat.$module")
                        host.publish(theme, KmeerLab(fold = KmeerLab.Fold(cutSize = 5, initialFold = true)))
                        val fixture = host.show("home-n5", dark)
                        host.awaitArtwork(650)
                        val content = host.activity.findViewById<View>(android.R.id.content)
                        val viewport = checkNotNull(fixture.list)
                        fun render(folded: Boolean, state: String) {
                            val row = fixture.rows.first()
                            val avatar = IntArray(2).also(row.avatar::getLocationInWindow)
                            val bounds = listOf(viewport.qqWindowY(), viewport.height, row.row.height,
                                avatar[0], avatar[1], row.avatar.width, row.avatar.height)
                            val scene = "$module-$state"
                            val rowOutline = rowSilhouette(row.fill)
                            if (dark) {
                                assertEquals("$scene light and dark geometry", lightGeometry.getValue(scene), bounds)
                                val lightOutline = lightRows.getValue(scene)
                                assertEquals("$scene outline samples", lightOutline.size, rowOutline.size)
                                for ((light, current) in lightOutline.zip(rowOutline)) {
                                    assertTrue("$scene light and dark card edges", kotlin.math.abs(light - current) <= fixture.dp(1))
                                }
                            } else {
                                lightGeometry[scene] = bounds
                                lightRows[scene] = rowOutline
                            }
                            val mode = if (dark) "dark" else "light"
                            val key = "home-$module-$state-$mode"
                            val reference = host.newFixture("home-n5", dark)
                            val source = originals.source(module, "Kmeer $module", qhd = true)
                            KmeerRenderReference(theme, theme.view(HostTarget.QQ, dark), reference, source,
                                mapOf("h_fold" to folded.toString(), "cut_size" to "5")).assemble("home")
                            host.layout(reference.root, content.width, content.height)
                            val top = if (module == "hana") (viewport.qqWindowY() - content.qqWindowY() -
                                fixture.dp(15)).coerceAtLeast(0) else 0
                            save(output.resolve("$key.png"), content, reference.root, top)
                            val labels = fixture.rows.asSequence()
                                .filter { insideAuditViewport(it.row, viewport, theme, dark) }.flatMap { it.row.tree() }
                            val audit = output.resolve("audit").apply { mkdirs() }
                            auditQqText(audit.resolve("$key.tsv"), content, 540, labels.asIterable())
                            if (module != "hana") {
                                val caption = if (folded) "展开会话列表" else "折叠会话列表"
                                val icon = checkNotNull(content.control(caption)) as android.widget.ImageView
                                auditBottomIcons(audit.resolve("$key-icons.tsv"), content, mapOf(caption to icon))
                            }
                            host.assertNoHostErrors(key)
                        }
                        if (module == "hana") render(false, "pinned")
                        else {
                            val expand = checkNotNull(content.control("展开会话列表")) { "$module fold control" }
                            val previous = viewport.height
                            render(true, "folded")
                            tap(content, expand)
                            host.awaitNavigation()
                            assertTrue("$module expansion", viewport.height > previous)
                            render(false, "expanded")
                            tap(content, checkNotNull(content.control("折叠会话列表")))
                            host.awaitNavigation()
                        }
                    }
                }
            }
        }
    }

    private fun rowSilhouette(view: View): List<Int> {
        val drawable = view.background ?: return emptyList()
        val width = view.width
        val height = view.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val oldBounds = android.graphics.Rect(drawable.bounds)
        try {
            drawable.setBounds(0, 0, width, height)
            drawable.draw(Canvas(bitmap))
            return listOf(height / 4, height / 2, height * 3 / 4).flatMap { y ->
                val pixels = 0 until width
                val first = pixels.firstOrNull { Color.alpha(bitmap.getPixel(it, y)) >= 64 } ?: -1
                val last = pixels.lastOrNull { Color.alpha(bitmap.getPixel(it, y)) >= 64 } ?: -1
                listOf(first, last)
            }
        } finally {
            drawable.bounds = oldBounds
            bitmap.recycle()
        }
    }

    @Test fun contactsHaveUniformListBackingAndKmeerArrows() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
            for (module in bases) {
                host.publish(resolver.resolve("kmeer.compat.$module"))
                val fixture = host.show("contacts", false)
                host.awaitArtwork()
                assertContactRendering(host.activity, fixture, module)
            }
        }
    }

    private fun assertContactRendering(activity: Activity, fixture: QqRenderFixture, name: String) {
        val pager = checkNotNull(QqViewSignals(activity).contactsPager)
        val backing = Bitmap.createBitmap(pager.width, pager.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(backing)
            canvas.drawColor(0xffaaaaaa.toInt())
            // Isolate the list backing from the authored wallpaper, row artwork, text and avatars.
            pager.background?.draw(canvas)
            for (row in fixture.contactRows.filter { it.view.visibleOnScreen() }) {
                val y = (row.view.qqWindowY() - pager.qqWindowY() + row.view.height / 2).coerceIn(0, backing.height - 1)
                val center = backing.width / 2
                val left = (0 until center).map { x -> labLightness(backing.getPixel(x, y)) }.average()
                val right = (center until backing.width).map { x -> labLightness(backing.getPixel(x, y)) }.average()
                assertTrue("$name ${row.name.text} list backing ΔL*=${abs(left - right)}", abs(left - right) <= 3.0)
            }
        } finally { backing.recycle() }
        val content = activity.findViewById<View>(android.R.id.content)
        for (entry in listOf("friends", "groups")) {
            val card = checkNotNull(content.findViewWithTag<ViewGroup>("kmeext-contact-entry-$entry"))
            val arrow = card.getChildAt(card.childCount - 1) as ImageView
            assertNull("$name $entry preserves the artwork pigment", arrow.colorFilter)
            val bitmap = (arrow.drawable as BitmapDrawable).bitmap
            val opaque = (0 until bitmap.height).flatMap { y -> (0 until bitmap.width).map { x -> bitmap.getPixel(x, y) } }
                .filter { Color.alpha(it) == 255 }
            assertTrue("$name $entry has opaque arrow pixels", opaque.isNotEmpty())
            assertEquals("$name $entry arrow pigment", setOf(0xffaaaaaa.toInt()), opaque.toSet())
        }
    }

    private fun labLightness(pixel: Int): Double {
        val luminance = ColorContrast.luminance(ThemeColor(pixel))
        return if (luminance <= .008856) 903.3 * luminance else 116 * cbrt(luminance) - 16
    }

    @Test fun contactsKeepNativeSwitchingAndMatchRowGeometryN6() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        Host(temp.root, resolver.resolve("kmeer.compat.ocha")).use { host ->
            for (module in bases) {
                val theme = resolver.resolve("kmeer.compat.$module")
                host.publish(theme)
                val fixture = host.show("contacts", false)
                host.awaitArtwork()
                val content = host.activity.findViewById<View>(android.R.id.content)
                val signals = QqViewSignals(host.activity)
                val pager = checkNotNull(signals.contactsPager)
                assertEquals(fixture.dp(50), pager.paddingBottom)
                val tabs = checkNotNull(fixture.contactTabs)
                assertEquals(fixture.dp(32), tabs.height)
                assertTrue(tabs.willNotDraw())
                assertTrue(tabs.tabRow.width < tabs.width / 2)
                tap(content, checkNotNull(content.control("添加好友")))
                assertEquals("添加好友", fixture.lastClickedHostControl)
                val friend = fixture.contactRows.first { it.kind == QqContactRowKind.FRIEND }
                val group = fixture.contactRows.first { it.kind == QqContactRowKind.GROUP }
                val heading = fixture.contactRows.first { it.kind == QqContactRowKind.HEADING }
                val inactive = fixture.contactRows.first { it.kind == QqContactRowKind.INACTIVE }
                assertEquals(fixture.dp(20), heading.view.paddingStart)
                assertEquals(fixture.dp(20), heading.view.paddingEnd)
                assertEquals(fixture.dp(80), friend.view.height)
                assertEquals(fixture.dp(15), friend.view.paddingStart)
                assertEquals(fixture.dp(30), friend.view.paddingEnd)
                val avatar = checkNotNull(friend.avatar)
                val friendOffsets = avatar.layoutParams as android.view.ViewGroup.MarginLayoutParams
                assertEquals(fixture.dp(36), friendOffsets.leftMargin)
                assertEquals((20.5f * avatar.resources.displayMetrics.density).roundToInt(), friendOffsets.topMargin)
                assertEquals(fixture.dp(88), (friend.name.layoutParams as android.view.ViewGroup.MarginLayoutParams).leftMargin)
                val needsCard = module in setOf("ocha", "usagi", "rrine", "breeze")
                assertEquals("$module row artwork", needsCard, rowSilhouette(friend.view).any { it >= 0 })
                val card = checkNotNull(content.findViewWithTag<View>("kmeext-contact-entry-friends"))
                assertEquals(fixture.dp(70), card.height)
                assertEquals(fixture.dp(15), card.left)
                val headerSpace = qqContactHeaderSpace(module, 0, content.width,
                    content.resources.displayMetrics.density).toInt()
                assertEquals("$module header spacer", headerSpace + content.qqStatusBarHeight() +
                    if (module == "ocha") fixture.dp(15) else 0, card.qqWindowY() - content.qqWindowY())
                assertEquals(fixture.dp(40), (card as ViewGroup).getChildAt(0).width)
                tap(content, card)
                assertEquals("新朋友", fixture.lastClickedHostControl)
                val notifications = checkNotNull(content.findViewWithTag<View>("kmeext-contact-entry-groups"))
                val capsulePosition = IntArray(2).also(tabs.tabRow::getLocationInWindow)
                val cardPosition = IntArray(2).also(card::getLocationInWindow)
                val cardPaintInset = (rowSilhouette(card).getOrNull(2) ?: 0).coerceAtLeast(0)
                assertEquals("$module visible card edge", cardPosition[0] + cardPaintInset, capsulePosition[0])
                assertEquals(fixture.dp(8), card.qqWindowY() - capsulePosition[1] - tabs.height)
                assertEquals(fixture.dp(15), pager.qqWindowY() - notifications.qqWindowY() - notifications.height)
                assertContactsSwitchSelection(fixture, 0)
                tap(content, notifications)
                assertEquals("群通知", fixture.lastClickedHostControl)
                tap(content, tabs.tabRow.getChildAt(1))
                host.awaitArtwork()
                assertTrue(fixture.contactGroups && group.view.isShown)
                assertEquals("群聊", fixture.lastClickedHostControl)
                assertContactsSwitchSelection(fixture, 1)
                assertEquals(fixture.dp(80), group.view.height)
                assertEquals(fixture.dp(32), (group.avatar?.layoutParams as android.view.ViewGroup.MarginLayoutParams).leftMargin)
                assertEquals(android.view.Gravity.CENTER, inactive.name.gravity)
                tap(content, group.view)
                assertEquals(group.name.text.toString(), fixture.lastClickedHostControl)
                tap(content, tabs.tabRow.getChildAt(0))
                host.awaitArtwork()
                assertTrue(!fixture.contactGroups && friend.view.isShown)
                assertEquals("分组", fixture.lastClickedHostControl)
                assertContactsSwitchSelection(fixture, 0)
                host.assertNoHostErrors("$module contacts")
            }
        }
    }

    @Test fun captureContactsN6() {
        assumeTrue("Run the N6 QQ contacts captures", phase == "after" && suffix == "qqnav")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            Host(temp.root, resolver.resolve("kmeer.compat.ocha")).use { host ->
                val cases = listOf("ocha" to false, "hana" to false, "rrine" to false, "ocha" to true)
                var lightTeaGeometry: List<Int>? = null
                for ((module, dark) in cases) {
                    RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                    val theme = resolver.resolve("kmeer.compat.$module")
                    host.publish(theme)
                    val fixture = host.show("contacts", dark)
                    host.awaitArtwork(650)
                    val content = host.activity.findViewById<View>(android.R.id.content)
                    val groups = module == "ocha"
                    if (groups) {
                        tap(content, checkNotNull(fixture.contactTabs).tabRow.getChildAt(1))
                        host.awaitArtwork()
                        assertTrue(fixture.contactGroups)
                        val row = fixture.contactRows.first { it.kind == QqContactRowKind.GROUP }
                        val avatar = checkNotNull(row.avatar)
                        val shape = listOf(row.view.width, row.view.height, avatar.left, avatar.top,
                            avatar.width, avatar.height) + rowSilhouette(row.view)
                        if (dark) {
                            val light = checkNotNull(lightTeaGeometry)
                            assertEquals(light.size, shape.size)
                            for (i in light.indices) {
                                assertTrue("Tea contacts item bounds", kotlin.math.abs(light[i] - shape[i]) <= fixture.dp(1))
                            }
                        } else lightTeaGeometry = shape
                    }
                    val reference = host.newFixture("contacts", dark)
                    reference.showContactGroups(groups)
                    val source = originals.source(module, "Kmeer $module", qhd = true)
                    KmeerRenderReference(theme, theme.view(HostTarget.QQ, dark), reference, source).assemble("contacts")
                    host.layout(reference.root, content.width, content.height)
                    val mode = if (dark) "dark" else "light"
                    val key = "contacts-$module-$mode"
                    save(output.resolve("$key.png"), content, reference.root)
                    val rows = fixture.contactRows.asSequence().filter { it.view.visibleOnScreen() }.map { it.name }
                    val controls = sequenceOf(
                        content.findViewWithTag<View>("kmeext-contact-entry-friends"),
                        content.findViewWithTag<View>("kmeext-contact-entry-groups"),
                        fixture.title,
                        content.control("添加好友"),
                        fixture.contactTabs,
                    ).filterNotNull().flatMap { it.tree() }
                    val audit = output.resolve("audit").apply { mkdirs() }
                    auditQqText(audit.resolve("$key.tsv"), content, 540, (rows + controls).asIterable())
                    if (dark) {
                        tap(content, checkNotNull(content.control("添加好友")))
                        assertEquals("添加好友", fixture.lastClickedHostControl)
                    }
                    host.assertNoHostErrors(key)
                }
            }
        }
    }

    @Test fun contactsSwitchRestoresHostStyleWhenNativeTabsChangeN6b() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.ocha")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("contacts", false)
            val content = host.activity.findViewById<View>(android.R.id.content)
            val bar = checkNotNull(fixture.contactTabs)
            val row = bar.tabRow
            assertContactsSwitchSelection(fixture, 0)
            fixture.showContactGroups(true)
            host.awaitArtwork()
            assertContactsSwitchSelection(fixture, 1)

            val extra = TextView(bar.context).apply {
                text = "好友"
                setOnClickListener { fixture.lastClickedHostControl = text.toString() }
            }
            row.addView(extra, android.widget.LinearLayout.LayoutParams(fixture.dp(52), -1))
            host.awaitArtwork()
            assertEquals(fixture.dp(56), bar.height)
            assertFalse(bar.willNotDraw())
            assertNull(row.background)
            val friends = row.getChildAt(0) as TextView
            val groups = row.getChildAt(1) as TextView
            assertNull(groups.background)
            assertSame(Typeface.DEFAULT_BOLD, groups.typeface)
            assertEquals(0xff17243e.toInt(), groups.currentTextColor)
            assertEquals(fixture.dp(16), (friends.layoutParams as ViewGroup.MarginLayoutParams).marginStart)
            tap(content, extra)
            assertEquals("好友", fixture.lastClickedHostControl)
            tap(content, friends)
            assertFalse(fixture.contactGroups)

            row.removeView(extra)
            host.awaitArtwork()
            assertContactsSwitchSelection(fixture, 0)
            bar.currentPosition = -1
            host.awaitArtwork()
            assertEquals(fixture.dp(56), bar.height)
            assertFalse(bar.willNotDraw())
            assertNull(row.background)
            host.assertNoHostErrors("contacts switch fallback")
        }
    }

    @Test fun contactsSwitchOnConvertedHanaN6b() {
        val prepared = System.getProperty("kmeext.qq.samplesConverted")?.let(::File)?.resolve("hana")
        assumeTrue("Set KMEEXT_KMEER_SAMPLES to exercise the converted Hana switch", prepared != null)
        withThemes { loaded ->
            val samples = checkNotNull(prepared).listFiles(File::isDirectory).orEmpty().map { LoadedTheme.load(it.toPath()) }
            try {
                val resolver = ThemeResolver(InMemoryThemeRepository(loaded + samples))
                val sample = samples.single { "无漂浮" in it.manifest.name.get() }
                Host(temp.root, resolver.resolve(sample)).use { host ->
                    val fixture = host.show("contacts", false)
                    val content = host.activity.findViewById<View>(android.R.id.content)
                    val row = checkNotNull(fixture.contactTabs).tabRow
                    for (position in listOf(1, 0)) {
                        tap(content, row.getChildAt(position))
                        host.awaitArtwork()
                        assertEquals(position == 1, fixture.contactGroups)
                        assertContactsSwitchSelection(fixture, position)
                    }
                    host.assertNoHostErrors("converted Hana contacts switch")
                }
            } finally { samples.forEach { it.source.close() } }
        }
    }

    @Test fun captureContactsSwitchN6b() {
        assumeTrue("Run the N6b QQ contacts captures", phase == "after" && suffix == "qqnav-n6b")
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            Host(temp.root, resolver.resolve("kmeer.compat.ocha")).use { host ->
                for ((module, dark) in listOf("ocha" to false, "hana" to false, "rrine" to false, "ocha" to true)) {
                    RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                    val theme = resolver.resolve("kmeer.compat.$module")
                    host.publish(theme)
                    val fixture = host.show("contacts", dark)
                    host.awaitArtwork(650)
                    val content = host.activity.findViewById<View>(android.R.id.content)
                    val row = checkNotNull(fixture.contactTabs).tabRow
                    val pager = checkNotNull(QqViewSignals(host.activity).contactsPager)
                    val mode = if (dark) "dark" else "light"
                    val expectedSurface = if (dark) theme.view(HostTarget.QQ, true).model.color("surface")?.argb
                        else 0xb8ffffff.toInt()
                    assertEquals(expectedSurface, (row.background as GradientDrawable).color?.defaultColor)
                    for ((index, state) in listOf("groups", "group-chats").withIndex()) {
                        tap(content, row.getChildAt(index))
                        host.awaitArtwork()
                        assertEquals(index == 1, fixture.contactGroups)
                        assertContactsSwitchSelection(fixture, index)
                        val reference = host.newFixture("contacts", dark)
                        reference.showContactGroups(index == 1)
                        val source = originals.source(module, "Kmeer $module", qhd = true)
                        KmeerRenderReference(theme, theme.view(HostTarget.QQ, dark), reference, source).assemble("contacts")
                        host.layout(reference.root, content.width, content.height)
                        val viewport = checkNotNull(reference.root.findViewWithTag<View>("kmeer-contacts-viewport"))
                        val viewportBounds = Rect(0, 0, viewport.width, viewport.height)
                        reference.root.offsetDescendantRectToMyCoords(viewport, viewportBounds)
                        val listShift = pager.qqWindowY() - content.qqWindowY() - viewportBounds.top
                        assertTrue("$module $mode $state: list starts ${listShift / content.resources.displayMetrics.density}dp later",
                            listShift <= fixture.dp(40))
                        val key = "contacts-$module-$mode-$state"
                        val audit = temp.root.resolve("$key.tsv")
                        auditQqText(audit, content, 1080, listOf(row.getChildAt(0), row.getChildAt(1)))
                        val labels = audit.readLines().drop(1).map { it.split('\t') }
                        assertEquals(2, labels.size)
                        for (label in labels) {
                            val contrast = label[3]
                            assertTrue("$key ${label[0]}: $contrast:1", label[2].toInt() > 0 && contrast.toDouble() >= 4.5)
                            assertEquals(listOf("false", "false"), label.takeLast(2))
                        }
                        save(output.resolve("$key.png"), content, null)
                        host.assertNoHostErrors(key)
                    }
                }
            }
        }
    }

    private fun assertContactsSwitchSelection(fixture: QqRenderFixture, selected: Int) {
        val row = checkNotNull(fixture.contactTabs).tabRow
        assertEquals(selected, checkNotNull(fixture.contactTabs).currentPosition)
        for (index in 0 until row.childCount) {
            val label = row.getChildAt(index) as TextView
            assertEquals(fixture.dp(16), label.paddingStart)
            assertEquals(fixture.dp(16), label.paddingEnd)
            val textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, label.resources.displayMetrics)
            assertEquals(textSize, label.textSize, .01f)
            assertEquals(index == selected, label.background is InsetDrawable)
            val family = if (index == selected) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
            assertEquals(family, label.typeface)
        }
    }

    @Test fun captureBottomNavigationN4() {
        val n4b = suffix == "qqnav-n4b"
        val n4c = suffix == "qqnav-n4c"
        assumeTrue("Run the QQ navigation captures", phase == "after" && (suffix == "qqnav" || n4b || n4c))
        val originals = KmeerReferenceAssets(File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))))
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory"))).apply { mkdirs() }
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            Host(temp.root, resolver.resolve("kmeer.compat.hana")).use { host ->
                if (n4b) registerFlanActivities(host.activity)
                fun capture(module: String, dark: Boolean = false, expanded: Boolean = false) {
                    RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                    val theme = resolver.resolve("kmeer.compat.$module")
                    host.publish(theme)
                    val fixture = host.show("home", dark)
                    host.awaitArtwork(650)
                    val content = host.activity.findViewById<View>(android.R.id.content)
                    assertEquals("$module retained tabs", View.INVISIBLE, fixture.tab.visibility)
                    if (expanded) {
                        tap(content, checkNotNull(content.control("展开快捷导航")))
                        host.awaitNavigation()
                    }
                    val expectedLauncher = mapOf("hana" to 76, "ocha" to 76, "rrine" to 80, "scarlet" to 80)
                    val expectedRail = mapOf("amai" to 50, "breeze" to 60, "usagi" to 50)
                    val representative = checkNotNull(content.control(when {
                        expanded -> "收起快捷导航"
                        module in expectedLauncher -> "展开快捷导航"
                        else -> "联系人"
                    }))
                    assertEquals(fixture.dp(expectedLauncher[module] ?: expectedRail.getValue(module)), representative.width)
                    assertEquals(representative.width, representative.height)
                    val source = originals.source(module, "Kmeer $module", qhd = true)
                    val reference = host.newFixture("home", dark)
                    KmeerRenderReference(theme, theme.view(HostTarget.QQ, dark), reference, source)
                        .assemble(if (expanded) "home-menu" else "home")
                    host.layout(reference.root, content.width, content.height)
                    val mode = if (dark) "dark" else "light"
                    val key = "bottom-$module" + (if (expanded) "-expanded" else "") + "-$mode"
                    // Keep the crop edge between complete text rows in both panes.
                    val cropDepth = when {
                        n4c && module == "amai" -> 120
                        module in setOf("amai", "scarlet") -> 206
                        else -> 250
                    }
                    val top = if (expanded) 0 else content.height - fixture.dp(cropDepth)
                    save(output.resolve("$key.png"), content, reference.root, top)
                    val viewport = checkNotNull(fixture.list)
                    val visibleRows = if (expanded) emptySequence() else fixture.rows.asSequence()
                    val labels = visibleRows.filter { insideAuditViewport(it.row, viewport, theme, dark) }
                        .flatMap { it.row.tree() }.filter { it.qqWindowY() >= content.qqWindowY() + top }
                    val flanLabels = listOf("扫码", "频道", "模块", "设置", "消息", "联系人", "动态")
                    val navigationLabels = if (expanded && module == "scarlet") flanLabels
                        .mapNotNull { content.control("QQ $it") }.asSequence().flatMap { it.tree() } else emptySequence()
                    val audit = output.resolve("audit").apply { mkdirs() }
                    auditQqText(audit.resolve("$key.tsv"), content, 540, (labels + navigationLabels).asIterable())
                    val iconLabels = when {
                        expanded && module == "scarlet" -> flanLabels.map { "QQ $it" } + "收起快捷导航"
                        expanded -> listOf("消息", "联系人", "动态", "频道", "收起快捷导航")
                        module in expectedLauncher -> listOf("展开快捷导航")
                        module == "breeze" -> listOf("联系人", "动态")
                        else -> listOf("消息", "联系人", "动态")
                    }
                    val icons = iconLabels.filter { n4b || n4c || content.control(it) != null }.associateWith { label ->
                        checkNotNull(content.control(label)).tree().filterIsInstance<android.widget.ImageView>().first()
                    }
                    auditBottomIcons(audit.resolve("$key-icons.tsv"), content, icons)
                    val dot = content.findViewWithTag<View>("qq-navigation-selected-dot")
                    if ((n4b || n4c) && module in setOf("amai", "usagi")) checkNotNull(dot) { "$key rail indicator" }
                    if (dot != null) {
                        val contrast = navigationDotContrast(content, dot)
                        audit.resolve("$key-indicator.tsv").writeText("contrast\n$contrast\n")
                        assertTrue("$key rail indicator contrast", contrast >= 3.0)
                    }
                    host.assertNoHostErrors(key)
                }
                if (n4c) {
                    capture("hana", expanded = true)
                    capture("hana", dark = true, expanded = true)
                    capture("ocha", expanded = true)
                    capture("usagi")
                    capture("usagi", dark = true)
                    capture("amai")
                } else {
                    for (module in bases) capture(module)
                    capture("scarlet", expanded = true)
                    if (n4b) {
                        capture("scarlet", dark = true, expanded = true)
                        capture("hana", expanded = true)
                        capture("usagi", dark = true)
                    } else capture("hana", dark = true)
                }
            }
        }
    }

    private fun navigationDotContrast(pane: View, dot: View): Double {
        val dotPosition = IntArray(2).also(dot::getLocationInWindow)
        val panePosition = IntArray(2).also(pane::getLocationInWindow)
        val x = dotPosition[0] - panePosition[0] + dot.width / 2
        val y = dotPosition[1] - panePosition[1] + dot.height / 2
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        fun sample(): ThemeColor {
            val canvas = Canvas(pixel).apply { translate(-x.toFloat(), -y.toFloat()) }
            pane.draw(canvas)
            return ThemeColor(pixel.getPixel(0, 0))
        }
        return try {
            val foreground = sample()
            dot.alpha = 0f
            pixel.eraseColor(Color.TRANSPARENT)
            ColorContrast.ratio(foreground, sample())
        } finally {
            dot.alpha = 1f
            pixel.recycle()
        }
    }

    private fun auditBottomIcons(file: File, pane: View, icons: Map<String, android.widget.ImageView>) {
        val painted = Bitmap.createBitmap(pane.width, pane.height, Bitmap.Config.ARGB_8888)
        val backing = Bitmap.createBitmap(pane.width, pane.height, Bitmap.Config.ARGB_8888)
        try {
            pane.draw(Canvas(painted))
            val opacity = icons.values.associateWith { it.imageAlpha }
            try {
                icons.values.forEach { it.imageAlpha = 0 }
                pane.draw(Canvas(backing))
            } finally {
                opacity.forEach { (view, alpha) -> view.imageAlpha = alpha }
            }
            val origin = IntArray(2).also(pane::getLocationInWindow)
            file.bufferedWriter().use { writer ->
                writer.appendLine("label\tpeakRatio\tV2")
                for ((label, image) in icons) {
                    val position = IntArray(2).also(image::getLocationInWindow)
                    val startX = position[0] - origin[0]
                    val startY = position[1] - origin[1]
                    var peak = 1.0
                    for (y in maxOf(0, startY) until minOf(pane.height, startY + image.height)) {
                        for (x in maxOf(0, startX) until minOf(pane.width, startX + image.width)) {
                            val foreground = ThemeColor(painted.getPixel(x, y))
                            val background = ThemeColor(backing.getPixel(x, y))
                            if (foreground != background) peak = maxOf(peak, ColorContrast.ratio(foreground, background))
                        }
                    }
                    val artwork = if (label.endsWith("频道")) "pastel vector" else "original artwork exempt"
                    writer.appendLine("$label\t$peak\t$artwork")
                }
            }
        } finally {
            painted.recycle()
            backing.recycle()
        }
    }

    private fun insideAuditViewport(view: View, list: View, theme: ResolvedTheme, dark: Boolean): Boolean {
        val density = list.resources.displayMetrics.density
        val fade = QqKmeerLayoutSpec.from(theme.view(HostTarget.QQ, dark).layoutFields("main"), "main", density)
        val origin = IntArray(2).also(list::getLocationInWindow)[1]
        val top = IntArray(2).also(view::getLocationInWindow)[1] - origin
        // Lab and module gradients intentionally make text fade at the edges of the viewport.
        return top >= (fade.topFade ?: 40f) && top + view.height <= list.height - (fade.bottomFade ?: 120f)
    }

    private fun View.control(label: String, exclude: View? = null): View? {
        if (this === exclude || visibility != View.VISIBLE) return null
        val description = contentDescription?.toString()
        if (isClickable && (description == label || description?.substringBefore('，') == label)) return this
        if (this !is ViewGroup) return null
        return (0 until childCount).firstNotNullOfOrNull { getChildAt(it).control(label, exclude) }
    }

    private data class CapturedStatusBar(val background: Int, val ink: Int)

    private fun save(file: File, kmeext: View, reference: View?, label: String?) {
        save(file, kmeext, reference, caption = label)
    }

    private fun save(
        file: File, kmeext: View, reference: View?, top: Int = 0, bottom: Int = kmeext.height,
        statusBars: Pair<CapturedStatusBar, CapturedStatusBar>? = null, caption: String? = phase, cropTop: Int = top,
    ) {
        val columns = if (reference == null) 1 else 2
        val cleanContacts = suffix == "qqnav-n6b"
        val width = if (cleanContacts || suffix in setOf(
                "r3", "dark", "qq4", "qqnav", "qqnav-n4b", "qqnav-n4c", "qqnav-n7b", "qqnav-n7c", "qqnav-n9", "qqnav-n10", "qqnav-n11", "qqnav-n12",
                "fidelity2", "fidelity3", "qqchat-all", "fidelity5", "fidelity6", "fidelity7", "fidelity9", "integ3a", "integ3b", "fix6",
            )) 1080 / columns
            else if (reference == null) 620 else 600
        val scale = width.toFloat() / kmeext.width
        val height = ((bottom - cropTop) * scale).toInt()
        val captionHeight = if (cleanContacts) 0 else 32
        val statusInContent = suffix in setOf("qqnav-n10", "qqnav-n11", "qqnav-n12")
        val statusHeight = if (statusBars == null || statusInContent) 0 else 32
        val bitmap = Bitmap.createBitmap(width * columns, height + captionHeight + statusHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(0xFF292D37.toInt())
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16f }
            for ((index, content) in listOfNotNull(kmeext, reference).withIndex()) {
                if (captionHeight > 0) canvas.drawText(if (index == 0) "Kmeext · $caption" else "Kmeer · reference",
                    (width * index + 12).toFloat(), 22f, paint)
                if (statusBars != null && !statusInContent) drawCapturedStatusBar(canvas, width, index, captionHeight,
                    if (index == 0) statusBars.first else statusBars.second)
                canvas.save()
                canvas.translate((width * index).toFloat(), (captionHeight + statusHeight).toFloat())
                canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
                canvas.scale(scale, scale)
                canvas.translate(0f, -cropTop.toFloat())
                content.draw(canvas)
                canvas.restore()
                if (statusBars != null && statusInContent) drawCapturedStatusBar(canvas, width, index, captionHeight,
                    if (index == 0) statusBars.first else statusBars.second)
            }
            if (cleanContacts || suffix in setOf("qqnav-n7c", "qqnav-n9", "qqnav-n10", "qqnav-n11", "qqnav-n12", "fix6")) {
                saveComparisonPng(file, bitmap)
            }
            else file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { bitmap.recycle() }
    }

    // Robolectric renders the app content. The status strip visualizes the tested Window state.
    private fun drawCapturedStatusBar(canvas: Canvas, width: Int, index: Int, top: Int, bar: CapturedStatusBar) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.save()
        canvas.translate((width * index).toFloat(), top.toFloat())
        paint.color = bar.background
        canvas.drawRect(0f, 0f, width.toFloat(), 32f, paint)
        paint.color = bar.ink
        paint.textSize = 15f
        canvas.drawText("09:41", 16f, 21f, paint)
        repeat(4) { i ->
            val x = width - 57f + i * 4f
            canvas.drawRoundRect(x, 20f - i * 3.5f, x + 2.8f, 22f, 1f, 1f, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        canvas.drawRoundRect(width - 34f, 11f, width - 14f, 22f, 2f, 2f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(width - 31f, 14f, width - 17f, 19f, 1f, 1f, paint)
        canvas.drawRect(width - 12f, 14f, width - 10f, 19f, paint)
        canvas.restore()
    }

    private fun saveComparisonPng(file: File, bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, w, h, pixels, 0, w) }
        val writer = ImageIO.getImageWritersByFormatName("png").next()
        try {
            file.outputStream().use { output ->
                ImageIO.createImageOutputStream(output).use { stream ->
                    writer.output = stream
                    val options = writer.defaultWriteParam.apply {
                        compressionMode = ImageWriteParam.MODE_EXPLICIT
                        compressionType = compressionTypes.single()
                        compressionQuality = 0f // JDK PNG writer maps this to Deflate level 9.
                    }
                    writer.write(null, IIOImage(image, null, null), options)
                }
            }
        } finally { writer.dispose() }
        check(file.length() < 2 * 1024 * 1024) { "$file exceeds 2 MiB" }
    }

    internal class Host(
        private val folder: File, initial: ResolvedTheme, var heightDp: Int = 891, private val stillFrames: Boolean = false,
    ) : AutoCloseable {
        private val app = RuntimeEnvironment.getApplication()
        private val backend = Backend()
        private lateinit var ctx: EngineContext
        private val qq = QqAdapter()
        private var version = 0L
        private var controller: org.robolectric.android.controller.ActivityController<out Activity> =
            Robolectric.buildActivity(SplashActivity::class.java)
        val activity: Activity get() = controller.get()
        val labOverrides: KmeerLab get() = ctx.kmeerLab.overrides
        val headerFallbacks get() = backend.headerFallbacks
        val homeLayout get() = ctx.theme(activity)?.model?.layout?.get("main")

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
                        "qq.list.miniAppsInit" to MiniAppRefreshPart::class.java.getMethod("onInitView", View::class.java),
                        "qq.list.miniAppsSwitch" to MiniAppRefreshPart::class.java.getMethod("switchTwoLevel", Boolean::class.javaPrimitiveType),
                        "qq.list.draw" to androidx.recyclerview.widget.RecyclerView::class.java.getMethod("draw", Canvas::class.java),
                        "qq.contacts.listDraw" to androidx.viewpager.widget.ViewPager::class.java.getMethod("draw", Canvas::class.java),
                        "qq.contacts.friendChild" to CONTACT_FRIEND,
                        "qq.contacts.troopChild" to CONTACT_GROUP,
                        "qq.contacts.friendGroup" to CONTACT_HEADING,
                    )
                    val identity = AdaptationIdentity(packageName, 17090, 0, 0, "", finderSetVersion, Engine.KMEEXT_VERSION)
                    val matches = FinderMatches(methods.mapValues { (_, method) -> method.descriptor() }, emptyMap())
                    qq.installHostHooks(ctx, AdaptationCache(identity, matches).restore(qq.finders, ctx.hostClassLoader))
                }
            }
            Engine.start(delegate, app, backend)
            val create = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
            backend.hooks.getValue(create).after!!.invoke(HookCall(null, arrayOf(app)), null)
            controller.create().start().resume().visible()
        }

        fun publish(theme: ResolvedTheme, lab: KmeerLab = KmeerLab()) {
            // Robolectric reopens fixture files by path when a pending render duplicates a descriptor.
            backend.settings = prepare(theme, lab)
            ctx.themes.loadInitial(backend.settings)
            assertEquals("The render fixture must display the requested bundle", version, ctx.themes.current?.version)
        }

        private fun prepare(theme: ResolvedTheme, lab: KmeerLab = KmeerLab()): EngineSettings {
            version++
            val file = folder.resolve("bench-$version.kxbundle")
            BundleWriter.write(theme, file.toPath(), app = HostTarget.QQ, bundleVersion = version, kmeerLab = lab)
            return EngineSettings(file.name, bundleVersion = version, render = RenderSettings(quality = RenderQuality.MEDIUM, stillFrames = stillFrames))
        }

        private val voiceArtwork by lazy {
            val hostIcon = System.getProperty("kmeext.qq.hostVoiceIcon")?.let(::File)
            val file = hostIcon ?: File(checkNotNull(System.getProperty("kmeext.qq.referenceDir"))).resolve(qqVoiceFile)
            checkNotNull(BitmapFactory.decodeFile(file.path)) { "Missing QQ native playback artwork at $file" }
        }

        fun newFixture(
            screen: String, dark: Boolean, fidelity: Boolean = false, fullMatrix: Boolean = false, stress: Boolean = false,
        ) = QqRenderFixture(activity, dark, stress).apply {
            val suffix = System.getProperty("kmeext.qq.shotSuffix").orEmpty()
            when {
                screen.startsWith("chat") -> chat(screen == "chat-enabled", fidelity,
                    stickerMatrix = fidelity && (fullMatrix || suffix == "fidelity3"), fullMatrix = fullMatrix,
                    voiceArtwork = if (fidelity && suffix in setOf("fidelity9", "integ3a") ||
                        System.getProperty("kmeext.qq.hostVoiceIcon") != null) voiceArtwork else null)
                screen == "settings" -> settings()
                screen == "login" -> login()
                screen == "splash" -> startup()
                screen in setOf("assistant", "forward") -> secondary(screen == "assistant")
                screen == "group-todo" -> groupTodo()
                else -> home(screen)
            }
        }

        fun mode(dark: Boolean) {
            RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
            ctx.decorate(activity)
            awaitArtwork()
            check(ctx.theme(activity)?.dark == dark)
        }

        fun homeCardRoles(): Map<String, String> = ctx.theme(activity)?.model?.decorationsFor("main").orEmpty().flatMap { card ->
            val role = when (card.kmeerHomeCard) {
                io.github.kazewwk.kmeext.theme.model.KmeerHomeCard.TOP -> "top-card"
                io.github.kazewwk.kmeext.theme.model.KmeerHomeCard.PAGE -> "page-card"
                io.github.kazewwk.kmeext.theme.model.KmeerHomeCard.FOREGROUND -> "page-foreground"
                null -> return@flatMap emptyList()
            }
            card.src.normal?.paths.orEmpty().map { it to role }
        }.toMap()

        fun surface(page: String, theme: ResolvedTheme) = qq.surface(activity, page, theme.view(HostTarget.QQ), null)

        fun rebind(fixture: QqRenderFixture) {
            fixture.rows.forEach(::bindConversation)
            fixture.contactRows.forEach(::bindContact)
            fixture.messages.forEach(::bindMessage)
        }

        private fun bindMessage(message: QqRenderFixture.MessageRow) {
            val binder = Binder(message.row, message.self, message.nativeSkin, message.photo)
            backend.hooks.getValue(SKIN_INFO).after!!.invoke(HookCall(null, arrayOf(activity, binder.item())), Any())
            backend.hooks.getValue(BIND).after!!.invoke(HookCall(binder, emptyArray()), null)
        }

        fun show(
            screen: String, dark: Boolean, fidelity: Boolean = false, fullMatrix: Boolean = false,
            stress: Boolean = false, configure: QqRenderFixture.() -> Unit = {},
        ): QqRenderFixture {
            val type = when (screen) {
                "assistant", "settings" -> QPublicFragmentActivity::class.java
                "forward" -> MultiForwardActivity::class.java
                else -> SplashActivity::class.java
            }
            if (type != activity.javaClass) {
                controller.pause().stop().destroy()
                controller = Robolectric.buildActivity(type)
                controller.create().start().resume().visible()
            }
            (activity as? QPublicFragmentActivity)?.fixtureFragment = if (screen == "settings")
                com.tencent.mobileqq.setting.main.MainSettingFragment() else null
            val fixture = newFixture(screen, dark, fidelity, fullMatrix, stress).apply(configure)
            fixture.systemTips.forEach { tip ->
                backend.hooks.getValue(SYSTEM_TIP).after!!.invoke(HookCall(null, emptyArray()), tip)
            }
            for (view in fixture.root.tree()) {
                fun chain(method: Method, canvas: Canvas, draw: () -> Unit) {
                    val replace = backend.hooks[method]?.replace
                    if (replace == null) draw() else replace(HookCall(view, arrayOf(canvas))) {
                        draw()
                        null
                    }
                }
                when (view) {
                    is androidx.recyclerview.widget.RecyclerView -> {
                        val type = androidx.recyclerview.widget.RecyclerView::class.java
                        view.drawThroughHost = { canvas, draw ->
                            chain(type.getMethod("draw", Canvas::class.java), canvas, draw)
                        }
                        val offsets = type.getMethod("getItemDecorInsetsForChild", View::class.java)
                        view.decorateInsetsThroughHost = { child, insets ->
                            backend.hooks[offsets]?.after?.invoke(HookCall(view, arrayOf(child)), insets)
                                as? android.graphics.Rect ?: insets
                        }
                    }
                    is androidx.viewpager.widget.ViewPager -> view.drawThroughHost = { canvas, draw ->
                        chain(androidx.viewpager.widget.ViewPager::class.java.getMethod("draw", Canvas::class.java), canvas, draw)
                    }
                }
            }
            (fixture.list as? androidx.recyclerview.widget.RecyclerView)?.rebindFixtureItems = {
                fixture.rows.forEach(::bindConversation)
            }
            activity.setContentView(fixture.root)
            fixture.miniApps?.let { part ->
                part.onInitView(fixture.root)
                val method = MiniAppRefreshPart::class.java.getMethod("onInitView", View::class.java)
                backend.hooks.getValue(method).after!!.invoke(HookCall(part, arrayOf(fixture.root)), null)
            }
            settle()
            fixture.rows.forEach(::bindConversation)
            fixture.contactRows.forEach(::bindContact)
            fixture.messages.forEach(::bindMessage)
            settle()
            return fixture
        }

        fun kmeerSummaryChips(): Collection<TextView> {
            val runtime = org.robolectric.util.ReflectionHelpers.getField<QqRuntime>(qq, "runtime")
            val rows = org.robolectric.util.ReflectionHelpers.getField<QqRows>(runtime, "rows")
            return org.robolectric.util.ReflectionHelpers.getField<Map<View, TextView>>(rows, "summaryChips").values
        }

        fun chatSurface() = qq.surface(activity, "chat", checkNotNull(ctx.theme(activity)), ctx.pages.page(activity).conversation)

        fun chatFade(fixture: QqRenderFixture): Pair<Float, Float> {
            val runtime = org.robolectric.util.ReflectionHelpers.getField<QqRuntime>(qq, "runtime")
            val layout = org.robolectric.util.ReflectionHelpers.getField<QqKmeerLayout>(runtime, "kmeerLayout")
            val fades = org.robolectric.util.ReflectionHelpers.getField<Map<View, Any>>(layout, "fades")
            val binding = fades.getValue(checkNotNull(fixture.chatViewport))
            val fade = org.robolectric.util.ReflectionHelpers.getField<QqListFade>(binding, "effect")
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

        fun requestMiniApps(part: MiniAppRefreshPart, enabled: Boolean) {
            val method = MiniAppRefreshPart::class.java.getMethod("switchTwoLevel", Boolean::class.javaPrimitiveType)
            val call = HookCall(part, arrayOf(enabled))
            backend.hooks.getValue(method).before!!.invoke(call)
            part.switchTwoLevel(call.args[0] as Boolean)
        }

        fun bindConversation(row: QqRenderFixture.HomeRow) {
            backend.hooks.getValue(ROW_FILL).after!!.invoke(HookCall(null, arrayOf(Conversation(row.pinned), row.fill)), null)
        }

        fun bindContact(item: QqRenderFixture.ContactRow) {
            val (method, position) = when (item.kind) {
                QqContactRowKind.FRIEND -> CONTACT_FRIEND to 2
                QqContactRowKind.GROUP, QqContactRowKind.INACTIVE -> CONTACT_GROUP to 3
                QqContactRowKind.HEADING -> CONTACT_HEADING to 2
            }
            val args = Array<Any?>(method.parameterCount) { index ->
                if (index == position) item.view else when (method.parameterTypes[index]) {
                    Int::class.javaPrimitiveType -> 0
                    Boolean::class.javaPrimitiveType -> false
                    else -> null
                }
            }
            val callbacks = backend.hooks.getValue(method)
            val call = HookCall(ContactBinder(), args)
            callbacks.before!!.invoke(call)
            callbacks.after!!.invoke(call, item.view)
        }

        fun assertNoHostErrors(scene: String) {
            backend.errors.peek()?.let { throw AssertionError("QQ render scenario $scene", it) }
        }

        fun awaitArtwork(animationMillis: Long = 320) {
            if (ctx.pages.page(activity).key == "chat") settle()
            RenderThreads.io.submit {}.get(15, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(animationMillis))
            settle()
        }

        fun awaitMatrixArtwork() {
            // Pre-draw and layout can enqueue decodes whose results post back to the main looper.
            settle()
            repeat(3) { awaitArtwork(animationMillis = 16) }
        }

        fun awaitNavigation() {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
            settle()
        }

        private fun settle() {
            val decor = activity.window.decorView
            repeat(12) { pass ->
                layout(decor)
                decor.viewTreeObserver.dispatchOnGlobalLayout()
                val cancelDraw = decor.viewTreeObserver.dispatchOnPreDraw()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
                if (pass >= 2 && !cancelDraw && !decor.isLayoutRequested) return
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
            val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
            var headerFallbacks = 0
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
                if ("QQ home header fell back" in message) headerFallbacks++
                if (error != null) errors += AssertionError(message, error)
            }
        }
    }

    class ContactBinder {
        fun friend(group: Int, child: Int, row: View, parent: ViewGroup, listener: View.OnClickListener): View = row
        fun group(group: Int, child: Int, last: Boolean, row: View, parent: ViewGroup): View = row
        fun heading(group: Int, expanded: Boolean, row: View, parent: ViewGroup): View = row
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
        private val CONTACT_FRIEND = ContactBinder::class.java.getMethod("friend",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, View::class.java,
            ViewGroup::class.java, View.OnClickListener::class.java)
        private val CONTACT_GROUP = ContactBinder::class.java.getMethod("group",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            View::class.java, ViewGroup::class.java)
        private val CONTACT_HEADING = ContactBinder::class.java.getMethod("heading",
            Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, View::class.java, ViewGroup::class.java)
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
