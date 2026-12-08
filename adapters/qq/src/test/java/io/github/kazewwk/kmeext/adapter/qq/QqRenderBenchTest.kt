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
import android.graphics.drawable.ColorDrawable
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import com.tencent.mobileqq.activity.home.chats.biz.MiniAppRefreshPart
import com.tencent.mobileqq.activity.MultiForwardActivity
import com.tencent.mobileqq.activity.QPublicFragmentActivity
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
import io.github.kazewwk.kmeext.theme.model.ThemeColor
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
    shadows = [QqBenchFileDescriptor::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QqRenderBenchTest {
    @get:Rule val temp = TemporaryFolder()

    private val themes = generateSequence(File(".").canonicalFile) { it.parentFile }
        .map { it.resolve("themes") }.first(File::isDirectory)
    private val phase = System.getProperty("kmeext.qq.shotPhase")
    private val suffix = System.getProperty("kmeext.qq.shotSuffix").orEmpty()
    private val bases = listOf("amai", "breeze", "hana", "ocha", "rrine", "scarlet", "usagi")
    private val homeScreens = listOf("home", "contacts", "discover", "channel")
    private val allScreens = homeScreens + listOf("home-pull", "home-half", "home-open", "home-menu", "home-menu-closed",
        "chat-disabled", "chat-enabled", "drawer", "login", "splash", "assistant", "forward", "group-todo")

    private data class ShotTheme(val label: String, val name: String, val theme: ResolvedTheme)

    @Test fun captureBuiltInsAndKmeextExamples() {
        assumeTrue("Run with -PqqShotPhase=before or after", phase != null)
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            val sharedRun = loaded.filterNot { it.id in setOf("kmeext.compat.rrine", "kmeext.sub.sakura") }
            capture(sharedRun.map { ShotTheme(it.id.substringAfterLast('.'), it.manifest.name.get(), resolver.resolve(it)) })
        }
    }

    @Test fun captureRrine() = captureIsolated("rrine", "kmeer.compat.rrine")

    @Test fun captureSakura() = captureIsolated("sakura", "kmeext.sub.sakura")

    private fun captureIsolated(label: String, id: String) {
        assumeTrue("Run with -PqqShotPhase=before or after", phase != null)
        withThemes { loaded ->
            val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
            val theme = loaded.single { it.id == id }
            capture(listOf(ShotTheme(label, theme.manifest.name.get(), resolver.resolve(theme))))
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
                    ShotTheme(label, original, resolver.resolve(theme))
                })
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
                Host(temp.root, theme).use { host ->
                    val chat = host.show("chat-enabled", false)
                    val first = chat.messages.first().bubble
                    val drawableMargin = chat.dp(3)
                    assertEquals(47 + drawableMargin, first.paddingLeft)
                    assertEquals(39 + drawableMargin, first.paddingRight)
                    assertEquals(67 + drawableMargin, first.paddingTop)
                    assertEquals(37 + drawableMargin, first.paddingBottom)
                    for (message in chat.messages) {
                        val text = message.text
                        val layout = checkNotNull(text.layout)
                        val required = text.compoundPaddingTop + layout.height + text.compoundPaddingBottom
                        val visible = android.graphics.Rect()
                        assertTrue("${text.text} has no visible area (row ${message.row.top}…${message.row.bottom})",
                            text.getLocalVisibleRect(visible))
                        assertTrue("${text.text}: needs ${required}px but only ${visible.height()}px are visible",
                            visible.top == 0 && visible.bottom == text.height && visible.height() >= required)
                        assertTrue("${text.text} is taller than the available bubble content",
                            message.bubble.height - message.bubble.paddingTop - message.bubble.paddingBottom >= required)
                    }
                    val icons = checkNotNull(chat.shortcuts).tree().filterIsInstance<android.widget.ImageView>().toList()
                    assertEquals(6, icons.size)
                    for (icon in icons) {
                        val bitmap = (icon.drawable.current as? android.graphics.drawable.BitmapDrawable)?.bitmap
                        assertTrue("${icon.contentDescription} needs a colorful base-theme glyph", bitmap != null &&
                            (0 until bitmap.width step 5).any { x ->
                                (0 until bitmap.height step 5).any { y ->
                                    val pixel = bitmap.getPixel(x, y)
                                    Color.alpha(pixel) == 255 && (Color.red(pixel) != Color.green(pixel) ||
                                        Color.green(pixel) != Color.blue(pixel))
                                }
                            })
                    }
                    assertTrue("chat_edit_bg must span the editor and send control",
                        chat.composer?.background is android.graphics.drawable.LayerDrawable)
                }
            } finally { samples.forEach { it.source.close() } }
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
        try {
            view.draw(Canvas(bitmap))
            val upper = bitmap.getPixel(fixture.dp(6), fixture.dp(162))
            val lower = bitmap.getPixel(fixture.dp(6), fixture.dp(700))
            for (color in listOf(upper, lower)) {
                assertTrue("Expected an opaque purple gradient, found ${Integer.toHexString(color)}",
                    Color.alpha(color) == 255 && Color.red(color) in 44..59 &&
                        Color.green(color) in 30..43 && Color.blue(color) in 55..75)
            }
            assertTrue("The lower gradient stop must be lighter", Color.red(lower) > Color.red(upper))
        } finally {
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
            for ((label, target) in flanActivities) {
                packageManager.removeActivity(target)
                openMenu()
                assertNull(content.control("QQ $label"))
                topRow(*(listOf("扫码", "频道", "模块", "设置").filter {
                    it == "频道" || content.control("QQ $it") != null
                }.toTypedArray()))
            }
            val channel = checkNotNull(content.control("QQ 频道"))
            val row = channel.parent as View
            assertEquals(row.width - row.paddingLeft - row.paddingRight, channel.width)
            tap(content, channel)
            assertNull(shadowOf(host.activity).nextStartedActivity)
            host.assertNoHostErrors("Flan activity shortcuts")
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

    @Test fun floatingNavigationDispatchesOnlyItsOwnControls() = withThemes { loaded ->
        val theme = ThemeResolver(InMemoryThemeRepository(loaded)).resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
            val fixture = host.show("home", false)
            host.awaitArtwork()
            val content = host.activity.findViewById<View>(android.R.id.content)
            val launcher = checkNotNull(content.control("展开快捷导航"))
            assertTrue(launcher.performClick())
            host.awaitArtwork()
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

    @Test fun drawerCoordinatesDispatchThroughQqWithoutManager() = withThemes { loaded ->
        val resolver = ThemeResolver(InMemoryThemeRepository(loaded))
        val theme = resolver.resolve("kmeer.compat.hana")
        Host(temp.root, theme).use { host ->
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
            for ((role, destination) in mapOf("mod" to "个性装扮", "help" to "帮助", "lab" to "切换账号")) {
                click(role)
                assertEquals("qq.fixture.drawer.$destination", intents.nextStartedActivity.action)
            }
            tap(content, checkNotNull(layer.control("头像")), hold = true)
            assertEquals("qq.fixture.drawer.切换账号", intents.nextStartedActivity.action)
            for (item in listOf("我的会员", "群聊")) {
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
                for ((role, destination) in mapOf("mod" to "个性装扮", "help" to "帮助", "lab" to "切换账号")) {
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
                for (item in listOf("我的会员", "群聊")) {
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
            assertEquals("$module authored plate", colors[0], bitmap.getPixel(25, 15))
            assertEquals("$module authored ink", colors[1], bitmap.getPixel(25, 25))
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
            assertFalse(hint.background is QqCaptionSurface)
            val density = hint.resources.displayMetrics.density
            assertEquals(2 * density, hint.shadowRadius, .01f)
            assertEquals(0f, hint.shadowDx, .01f)
            assertEquals(density, hint.shadowDy, .01f)
            assertEquals(102, Color.alpha(hint.shadowColor))
            assertEquals(hint.currentTextColor xor 0x00ffffff, hint.shadowColor or Color.BLACK)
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
                        assertFalse(hint.background is QqCaptionSurface)
                        assertTrue(hint.shadowRadius > 0f)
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

    private fun capture(themes: List<ShotTheme>) {
        val filters = System.getProperty("kmeext.qq.shotThemes").orEmpty().split(',').filter { it.isNotBlank() }
        val pageFilters = System.getProperty("kmeext.qq.shotPages").orEmpty().split(',').filter { it.isNotBlank() }
        val cases = System.getProperty("kmeext.qq.shotCases").orEmpty().split(',').filter { it.isNotBlank() }
        val pages = allScreens.filter { pageFilters.isEmpty() || it in pageFilters }
        val selected = themes.filter { filters.isEmpty() || it.label in filters }
        if (selected.isEmpty()) return
        val referenceAssets = System.getProperty("kmeext.qq.referenceDir")?.let { KmeerReferenceAssets(File(it)) }
        val output = File(checkNotNull(System.getProperty("kmeext.qq.shotDirectory")))
        check(output.isDirectory || output.mkdirs())
        Host(temp.newFolder(), selected.first().theme).use { host ->
            for ((index, shot) in selected.withIndex()) {
                val (label, name, theme) = shot
                if (index > 0) host.publish(theme)
                val module = theme.sources.firstOrNull { it.id.startsWith("kmeer.compat.") }?.id?.substringAfterLast('.')
                val source = module?.let { referenceAssets?.source(it, name, qhd = true) }
                for (dark in listOf(false, true)) {
                    RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
                    for (screen in pages) {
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
                        val standaloneSakura = label == "sakura" && screen.startsWith("chat")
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

    private fun save(
        file: File, kmeext: View, reference: View?, top: Int = 0, bottom: Int = kmeext.height,
        statusBars: Pair<CapturedStatusBar, CapturedStatusBar>? = null,
    ) {
        val columns = if (reference == null) 1 else 2
        val cleanContacts = suffix == "qqnav-n6b"
        val width = if (cleanContacts || suffix in setOf(
                "r3", "dark", "qq4", "qqnav", "qqnav-n4b", "qqnav-n4c", "qqnav-n7b", "qqnav-n7c", "qqnav-n9", "qqnav-n10", "qqnav-n11", "qqnav-n12",
            )) 1080 / columns
            else if (reference == null) 620 else 600
        val scale = width.toFloat() / kmeext.width
        val height = ((bottom - top) * scale).toInt()
        val captionHeight = if (cleanContacts) 0 else 32
        val statusInContent = suffix in setOf("qqnav-n10", "qqnav-n11", "qqnav-n12")
        val statusHeight = if (statusBars == null || statusInContent) 0 else 32
        val bitmap = Bitmap.createBitmap(width * columns, height + captionHeight + statusHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(0xFF292D37.toInt())
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16f }
            for ((index, content) in listOfNotNull(kmeext, reference).withIndex()) {
                if (captionHeight > 0) canvas.drawText(if (index == 0) "Kmeext · $phase" else "Kmeer · reference",
                    (width * index + 12).toFloat(), 22f, paint)
                if (statusBars != null && !statusInContent) drawCapturedStatusBar(canvas, width, index, captionHeight,
                    if (index == 0) statusBars.first else statusBars.second)
                canvas.save()
                canvas.translate((width * index).toFloat(), (captionHeight + statusHeight).toFloat())
                canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
                canvas.scale(scale, scale)
                canvas.translate(0f, -top.toFloat())
                content.draw(canvas)
                canvas.restore()
                if (statusBars != null && statusInContent) drawCapturedStatusBar(canvas, width, index, captionHeight,
                    if (index == 0) statusBars.first else statusBars.second)
            }
            if (cleanContacts || suffix in setOf("qqnav-n7c", "qqnav-n9", "qqnav-n10", "qqnav-n11", "qqnav-n12")) saveComparisonPng(file, bitmap)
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

    private class Host(private val folder: File, initial: ResolvedTheme) : AutoCloseable {
        private val app = RuntimeEnvironment.getApplication()
        private val backend = Backend()
        private lateinit var ctx: EngineContext
        private val qq = QqAdapter()
        private var version = 0L
        private var controller: org.robolectric.android.controller.ActivityController<out Activity> =
            Robolectric.buildActivity(SplashActivity::class.java)
        val activity: Activity get() = controller.get()
        var heightDp = 891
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
        }

        private fun prepare(theme: ResolvedTheme, lab: KmeerLab = KmeerLab()): EngineSettings {
            version++
            val file = folder.resolve("bench-$version.kxbundle")
            BundleWriter.write(theme, file.toPath(), app = HostTarget.QQ, bundleVersion = version, kmeerLab = lab)
            return EngineSettings(file.name, bundleVersion = version, render = RenderSettings(quality = RenderQuality.MEDIUM))
        }

        fun newFixture(screen: String, dark: Boolean) = QqRenderFixture(activity, dark).apply {
            when {
                screen.startsWith("chat") -> chat(screen == "chat-enabled")
                screen == "settings" -> settings()
                screen == "login" -> login()
                screen == "splash" -> startup()
                screen in setOf("assistant", "forward") -> secondary(screen == "assistant")
                screen == "group-todo" -> groupTodo()
                else -> home(screen)
            }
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

        fun show(screen: String, dark: Boolean, configure: QqRenderFixture.() -> Unit = {}): QqRenderFixture {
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
            val fixture = newFixture(screen, dark).apply(configure)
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
            activity.setContentView(fixture.root)
            fixture.miniApps?.let { part ->
                part.onInitView(fixture.root)
                val method = MiniAppRefreshPart::class.java.getMethod("onInitView", View::class.java)
                backend.hooks.getValue(method).after!!.invoke(HookCall(part, arrayOf(fixture.root)), null)
            }
            settle()
            fixture.rows.forEach(::bindConversation)
            fixture.contactRows.forEach(::bindContact)
            fixture.messages.forEach { message ->
                val hook = backend.hooks.getValue(BIND)
                hook.after!!.invoke(HookCall(Binder(message.row, message.self), emptyArray()), null)
            }
            settle()
            return fixture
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

        fun awaitArtwork(waitMs: Long = 320) {
            RenderThreads.io.submit {}.get(15, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(waitMs))
            settle()
        }

        fun awaitNavigation() {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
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

    class Binder(private val root: View, private val self: Boolean) {
        fun getHostView() = root
        fun handleUIState() {}
        fun item() = QqLiveChatTest.Message(self)
    }

    class Conversation(private val pinned: Boolean) {
        fun isPinned() = pinned
    }

    class RecentBackground {
        fun bind(item: Conversation, view: View) {}
    }

    companion object {
        private val CONTACT_FRIEND = ContactBinder::class.java.getMethod("friend",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, View::class.java,
            ViewGroup::class.java, View.OnClickListener::class.java)
        private val CONTACT_GROUP = ContactBinder::class.java.getMethod("group",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            View::class.java, ViewGroup::class.java)
        private val CONTACT_HEADING = ContactBinder::class.java.getMethod("heading",
            Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, View::class.java, ViewGroup::class.java)
        private val ROW_FILL = RecentBackground::class.java.getMethod("bind", Conversation::class.java, View::class.java)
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
