package io.github.kazewwk.kmeext.adapter.wechat

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.tencent.mm.ui.LauncherUI
import io.github.kazewwk.kmeext.engine.EngineSettings
import io.github.kazewwk.kmeext.kmeer.KmeerConverter
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import io.github.kazewwk.kmeext.render.RenderThreads
import io.github.kazewwk.kmeext.render.WallpaperDarkening
import io.github.kazewwk.kmeext.render.wallpaperTailRow
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.engine.TransparencyController
import io.github.kazewwk.kmeext.engine.BarStyler
import java.util.concurrent.TimeUnit
import io.github.kazewwk.kmeext.theme.BundleReader
import io.github.kazewwk.kmeext.theme.BundleWriter
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.visuallint.VisualNinePatchShadow
import io.github.kazewwk.kmeext.visuallint.withPressureFont
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.visuallint.Finding
import io.github.kazewwk.kmeext.visuallint.Frame
import io.github.kazewwk.kmeext.visuallint.SceneKey
import io.github.kazewwk.kmeext.visuallint.VisualLint
import io.github.kazewwk.kmeext.visuallint.VisualReport
import io.github.kazewwk.kmeext.visuallint.VisualScene
import io.github.kazewwk.kmeext.visuallint.WallpaperArea
import io.github.kazewwk.kmeext.theme.model.Background
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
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

internal object TestBundleSettings {
    @JvmStatic fun settings(name: String?) = EngineSettings(bundle = name, verbose = true)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", shadows = [VisualNinePatchShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WechatScreenshotTest {
    @get:Rule val temporary = TemporaryFolder()
    internal val project get() = Path.of(System.getProperty("kmeext.root"))
    internal val themes get() = project.resolve("themes")
    private val samples get() = System.getenv("KMEEXT_KMEER_SAMPLES") ?: System.getenv("VELUM_KMEER_SAMPLES")
    private val convertedSamples get() = System.getProperty("kmeext.wechat.samplesConverted")?.let(Path::of)
    private val output get() = Files.createDirectories(project.resolve(".collab/shots/wx"))
    private fun phase(): String {
        ShadowChoreographer.setPaused(true)
        val phase = System.getenv("KMEEXT_WECHAT_SHOT_PHASE")
        assumeNotNull(phase)
        return requireNotNull(phase).also {
            require(it in setOf("before", "after", "after-r2", "after-r3", "after-r4", "after-r6", "after-r7", "after-r8",
                "after-r9", "after-r10", "after-integ3a"))
        }
    }

    @Test fun sakura() = render("sakura", "kmeext.sub.sakura")
    @Test fun prism() = render("glass", "kmeext.base.glass")
    @Test fun rrine() = render("rrine", "kmeer.compat.rrine")
    @Test fun miku() {
        phase()
        val directory = mikuDirectory()
        val theme = LoadedTheme.load(directory)
        try {
            assertEquals("初音未来1.0[无漂浮]", theme.manifest.name())
            assertEquals("bilibili@暝决", theme.manifest.author?.name)
            assertTrue(theme.manifest.description().orEmpty().contains("自由纯净"))
            render("miku", theme.id, directory)
        } finally {
            theme.source.close()
        }
    }

    @Test fun r3P0() {
        val phase = phase()
        assumeTrue(phase == "after-r3")
        val directory = mikuDirectory()
        val source = LoadedTheme.load(directory)
        source.source.use {
            assertEquals("初音未来1.0[无漂浮]", source.manifest.name())
            assertEquals("bilibili@暝决", source.manifest.author?.name)
            assertTrue(source.manifest.description().orEmpty().contains("自由纯净"))
        }
        val bundle = bundle(directory.fileName.toString(), "miku-r3-p0", directory)
        scene("main", dark = true) { scene, window, decor ->
            window.publish(bundle)
            snapshot(decor, "main-miku-dark-p0-$phase")
            WechatChatRenderCheck.darkWallpaper(decor)
            val panel = scene.PullDown()
            drag(scene, 320)
            frame(decor)
            WechatChatRenderCheck.darkWallpaper(decor)
            panel.remove()
        }
        scene("main", dark = false) { scene, window, decor ->
            window.publish(bundle)
            frame(decor)
            val panel = scene.PullDown()
            val nativeFilter = panel.back.colorFilter
            val appDrawables = panel.appIcons.map { it.drawable }
            drag(scene, 320)
            snapshot(decor, "pull-down-miku-half-light-p0-$phase")
            WechatChatRenderCheck.navigationIcon(decor, panel.back)
            appDrawables.zip(panel.appIcons).forEach { (drawable, icon) -> assertSame(drawable, icon.drawable) }
            tap(panel.container, panel.appIcons.first())
            assertEquals("Station", panel.clickedApp)
            assertTrue(panel.appOpen)
            tap(panel.container, panel.back)
            assertTrue(!panel.appOpen)
            drag(scene, -320)
            frame(decor)
            assertSame(nativeFilter, panel.back.colorFilter)
            panel.remove()
        }
        scene("chat", dark = false) { scene, window, decor ->
            val timestamp = requireNotNull(scene.timestamp)
            val systemNotice = TextView(decor.context).apply {
                text = "A message was recalled"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(0xff929292.toInt())
            }
            (timestamp.parent as ViewGroup).addView(systemNotice, 1,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scene.dp(36)))
            window.publish(bundle)
            snapshot(decor, "chat-miku-top-light-p0-$phase", height = scene.dp(309))
            WechatChatRenderCheck.notices(decor, listOf(timestamp, systemNotice))
            WechatChatRenderCheck.title(scene, decor)
            tap(decor, scene.title.tree().first { it.contentDescription == "Back" })
            assertTrue(scene.backClicked)
        }
    }

    @Config(shadows = [VisualNinePatchShadow::class, WechatWallpaperFdShadow::class])
    @Test fun w5BuiltIns() {
        phase()
        check(!System.getenv("KMEEXT_W5_STAGE").isNullOrBlank())
        for (name in listOf("usagi", "hana", "amai", "ocha", "scarlet", "breeze", "rrine")) {
            val id = "kmeer.compat.$name"
            w5Matrix(name, id, themes.resolve(id), local = false)
        }
    }

    @Config(shadows = [VisualNinePatchShadow::class, WechatWallpaperFdShadow::class])
    @Test fun w5Samples() {
        phase()
        check(!System.getenv("KMEEXT_W5_STAGE").isNullOrBlank())
        val miku = mikuDirectory()
        val marisa = Path.of(checkNotNull(System.getenv("KMEEXT_W5_MARISA")))
        w5Matrix("miku", miku.fileName.toString(), miku, local = true)
        w5Matrix("marisa", marisa.fileName.toString(), marisa, local = true)
    }

    @Test fun r4DarkWallpaper() {
        assumeTrue(phase() == "after-r4")
        val directory = mikuDirectory()
        val theme = bundle(directory.fileName.toString(), "miku-r4-dark-wallpaper", directory)
        scene("main", dark = true) { scene, window, decor ->
            window.publish(theme)
            val list = requireNotNull(WechatViews { null }.pageList(decor, "main"))
            val last = list.getChildAt(list.childCount - 1)
            snapshot(decor, "main-miku-dark", r4 = true)
            val wallpaper = requireNotNull(window.wallpaper() as? BackgroundLayerView)
            val frame = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(frame)
                canvas.drawColor(Color.BLACK)
                wallpaper.drawForContrast(canvas)
                fun measure(top: Int, bottom: Int): WallpaperDarkening.Lightness {
                    val pixels = ArrayList<Int>()
                    for (y in top until bottom step 4) for (x in 0 until frame.width step 4) {
                        pixels.add(frame.getPixel(x, y))
                    }
                    return WallpaperDarkening.measure(pixels.toIntArray())
                }
                val all = measure(0, frame.height)
                canvas.drawColor(Color.BLACK)
                decor.draw(canvas)
                val top = windowTop(last) + last.height + scene.dp(2)
                val bottom = windowTop(scene.tabs) - scene.dp(4)
                assertTrue("Fixture must expose a wallpaper region below the list", bottom - top > frame.height / 50)
                val below = measure(top, bottom)
                println("Miku wallpaper L*: whole=$all belowList=$below")
                assertTrue("Wallpaper sampling drew no image", all.mean > 0)
                assertTrue("Wallpaper exceeds mean L* 30", all.mean <= 30)
                assertTrue("A wallpaper area exceeds L* 50", all.brightestArea <= 50)
                assertTrue("Visible wallpaper below the list is too bright", below.mean <= 30 && below.brightestArea <= 50)
            } finally {
                frame.recycle()
            }
        }
    }

    @Config(shadows = [WechatWallpaperFdShadow::class])
    @Test fun r7DarkListWallpaperAndTailFade() {
        assumeTrue(phase() == "after-r7")
        val miku = mikuDirectory()
        val mikuBundle = bundle(miku.fileName.toString(), "miku-r7", miku)
        val sakuraBundle = bundle("kmeext.sub.sakura", "sakura-r7")
        for ((name, installed) in listOf("miku" to mikuBundle, "sakura" to sakuraBundle)) {
            val pages = if (name == "miku") listOf("main", "contacts", "discover", "profile") else listOf("main")
            for (page in pages) scene(page, dark = true) { scene, window, decor ->
                window.publish(installed)
                if (page in setOf("main", "contacts")) {
                    snapshot(decor, "$page-$name-dark", subdirectory = "r7")
                } else {
                    repeat(3) {
                        RenderThreads.io.submit {}.get(30, TimeUnit.SECONDS)
                        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
                        frame(decor)
                    }
                }
                val views = WechatViews { null }
                val outer = requireNotNull(views.pageList(decor, page))
                val list = views.scrollingList(outer) ?: outer
                val row = requireNotNull(list.wallpaperTailRow())
                val selected = window.selected()
                val surface = wechatRowSurface(row, selected, selected, secondary = page != "main")
                val edge = windowTop(row) + row.height - ((surface.inset?.bottom ?: 0f) *
                    decor.resources.displayMetrics.density).toInt()
                val limit = windowTop(scene.tabs) - scene.dp(4)
                val view = requireNotNull(window.wallpaper() as? BackgroundLayerView)
                val host = decor.tree().single { it.background?.javaClass?.simpleName == "WechatListEnd" }
                verifyW7Wallpaper(name, page, decor, view, host, edge, limit, scene)
                if (name == "miku" && page == "main") {
                    val scroll = scene.dp(28)
                    list.scrollTo(0, scroll)
                    frame(decor)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                    frame(decor)
                    verifyW7Wallpaper(name, "$page after scrolling", decor, view, host, edge - scroll, limit, scene)
                }
            }
        }
    }

    private fun verifyW7Wallpaper(
        name: String, page: String, decor: View, wallpaper: BackgroundLayerView, host: View,
        edge: Int, limit: Int, scene: Wechat3220Scene,
    ) {
        val limits = WallpaperDarkening.Limits.ADJACENT_TO_DARK_SURFACE
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        fun measure(top: Int, bottom: Int): WallpaperDarkening.Lightness {
            val pixels = ArrayList<Int>()
            for (y in top until bottom step 3) for (x in 0 until bitmap.width step 3) {
                pixels += bitmap.getPixel(x, y)
            }
            return WallpaperDarkening.measure(pixels.toIntArray())
        }
        fun difference(a: Int, b: Int): Int =
            kotlin.math.abs(Color.red(a) - Color.red(b)) + kotlin.math.abs(Color.green(a) - Color.green(b)) +
                kotlin.math.abs(Color.blue(a) - Color.blue(b))
        try {
            (wallpaper.parent as? View)?.background?.let { (it as? ColorDrawable)?.color }?.let(canvas::drawColor)
                ?: canvas.drawColor(Color.BLACK)
            wallpaper.drawForContrast(canvas)
            val whole = measure(0, bitmap.height)
            assertTrue("$name $page wallpaper must meet L* 22/40, was $whole", whole.mean > 0 && whole.within(limits))

            canvas.drawColor(Color.BLACK)
            decor.draw(canvas)
            val opening = edge + scene.dp(24)
            assertTrue("$name $page must expose a measurable opening", limit - opening > bitmap.height / 50)
            val visible = measure(opening, limit)
            println("W7 $name $page wallpaper $whole, below the transition $visible")
            assertTrue("$name $page opening must meet L* 22/40, was $visible", visible.within(limits))

            val xs = listOf(bitmap.width / 4, bitmap.width / 2, bitmap.width * 3 / 4)
            val ys = listOf(edge + scene.dp(1), edge + scene.dp(12), edge + scene.dp(25))
            val withFade = xs.map { x -> ys.map { y -> bitmap.getPixel(x, y) } }
            val seam = xs.maxOf { x -> difference(bitmap.getPixel(x, edge - 1), bitmap.getPixel(x, edge)) }
            assertTrue("$name $page must blend at the last row without a divider, RGB difference $seam", seam <= 8)
            val background = host.background
            try {
                host.background = null
                canvas.drawColor(Color.BLACK)
                decor.draw(canvas)
            } finally {
                host.background = background
            }
            val changes = ys.indices.map { index ->
                xs.indices.sumOf { x -> difference(withFade[x][index], bitmap.getPixel(xs[x], ys[index])) }
            }
            println("W7 $name $page fade samples at 1/12/25dp $changes")
            assertTrue("$name $page row tint must taper into the wallpaper: $changes",
                changes[0] > changes[1] && changes[1] > changes[2] && changes[2] <= 3)
        } finally {
            bitmap.recycle()
        }
    }

    @Config(shadows = [WechatWallpaperFdShadow::class])
    @Test fun r8LightWallpaperMatchesTheAuthorsArtwork() {
        assumeTrue(phase() == "after-r8")
        val miku = mikuDirectory()
        val installed = bundle(miku.fileName.toString(), "miku-r8-wallpaper", miku)
        scene("main", dark = false) { scene, window, decor ->
            window.publish(installed)
            settleArtwork(decor)
            val image = BundleReader.open(installed.toPath()).use { bundle ->
                val main = bundle.view(HostTarget.WECHAT).model.surface("main").background as Background.Layers
                val artwork = main.layers.filterIsInstance<Background.Image>().single()
                val path = requireNotNull(artwork.src.normal?.select(decor.width))
                val bytes = bundle.readAsset(path)
                requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            }

            val actual = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            val reference = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                val matte = image.getPixel(image.width / 2, image.height - 1)
                val line = IntArray(image.width)
                val lastPaintedRow = (image.height - 1 downTo 0).first { y ->
                    image.getPixels(line, 0, image.width, 0, y, image.width, 1)
                    line.any { it != matte }
                }
                val height = lastPaintedRow + 1
                val scale = maxOf(decor.width.toFloat() / image.width, decor.height.toFloat() / height)
                val dx = (decor.width - image.width * scale) / 2f
                val dy = (decor.height - height * scale) / 2f
                Canvas(reference).drawBitmap(image, Rect(0, 0, image.width, height),
                    RectF(dx, dy, dx + image.width * scale, dy + height * scale), Paint(Paint.FILTER_BITMAP_FLAG))
                decor.draw(Canvas(actual))
                val last = scene.conversationRows.last()
                val top = windowTop(last) + last.height + scene.dp(4)
                val bottom = windowTop(scene.tabs) - scene.dp(4)
                fun statistics(bitmap: Bitmap): Pair<List<Double>, Double> {
                    val sums = DoubleArray(3)
                    val squares = DoubleArray(3)
                    var count = 0
                    for (y in top until bottom step 4) for (x in 0 until bitmap.width step 4) {
                        val pixel = bitmap.getPixel(x, y)
                        val channels = intArrayOf(Color.red(pixel), Color.green(pixel), Color.blue(pixel))
                        for ((index, channel) in channels.withIndex()) {
                            sums[index] += channel.toDouble()
                            squares[index] += (channel * channel).toDouble()
                        }
                        count++
                    }
                    assertTrue("The list must expose a wallpaper sample", count > 0)
                    val means = sums.map { it / count }
                    return means to squares.indices.sumOf { squares[it] / count - means[it] * means[it] } / 3
                }
                val (actualMean, variance) = statistics(actual)
                val (referenceMean) = statistics(reference)
                println("W8 light wallpaper variance $variance, mean $actualMean, source mean $referenceMean")
                assertTrue("The opening below the list must contain the illustration", variance > 150)
                for (channel in actualMean.indices) {
                    assertEquals("Light wallpaper must keep the source color", referenceMean[channel], actualMean[channel], 6.0)
                }
            } finally {
                image.recycle()
                actual.recycle()
                reference.recycle()
            }
        }
    }

    @Config(shadows = [WechatWallpaperFdShadow::class])
    @Test fun r8IconSetsAndVisuals() {
        assumeTrue(phase() == "after-r8")
        val miku = mikuDirectory()
        val themes = listOf("miku" to bundle(miku.fileName.toString(), "miku-r8", miku),
            "sakura" to bundle("kmeext.sub.sakura", "sakura-r8"))
        val views = WechatViews { null }
        for ((name, installed) in themes) for (dark in listOf(false, true)) {
            for (page in listOf("main", "contacts", "chat")) scene(page, dark, geometryChat = true) { scene, window, decor ->
                val title = requireNotNull(views.title(decor, page))
                val titleIcons = views.titleIcons(title, page)
                val footer = views.footer(decor).takeIf { page == "chat" }
                val composer = footer?.let(views::inputIcons).orEmpty()
                val original = (titleIcons + composer).associate { it.view to (it.view as ImageView).drawable }
                window.publish(installed)
                snapshot(decor, "$page-$name-${mode(dark)}", subdirectory = "r8")

                val nativeCount = titleIcons.count { (it.view as ImageView).drawable === original[it.view] }
                assertTrue("The title must render native or authored artwork as a set",
                    nativeCount == 0 || nativeCount == titleIcons.size)
                if (name == "miku") {
                    assertEquals("Miku title buttons must use native artwork", titleIcons.size, nativeCount)
                    composer.forEach { assertSame(original[it.view], (it.view as ImageView).drawable) }
                }
                if (page != "chat") {
                    val tabs = views.tabItems(scene.tabs)
                    val native = tabs.map { window.usesThemedIconTint(it.icon as com.tencent.mm.ui.TabIconView) }
                    assertEquals("The four tabs must use the same artwork policy", 1, native.distinct().size)
                    if (name == "miku") assertTrue("Miku must render four native tinted tabs", native.all { it })
                    val frame = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                    try {
                        decor.draw(Canvas(frame))
                        val contrast = WechatChromeRenderCheck.verify(scene, decor, frame)
                        val selected = tabs.single { it.page == page }
                        val ratio = contrast.getValue(selected.icon).minimum
                        assertTrue("$name/$page/${mode(dark)} selected icon must reach 4.5:1, was $ratio", ratio >= 4.5)
                    } finally {
                        frame.recycle()
                    }
                }
                if (dark && page in setOf("main", "contacts")) {
                    val list = requireNotNull(views.pageList(decor, page)).let { views.scrollingList(it) ?: it }
                    val row = requireNotNull(list.wallpaperTailRow())
                    val selected = window.selected()
                    val surface = wechatRowSurface(row, selected, selected, secondary = page != "main")
                    val edge = windowTop(row) + row.height - ((surface.inset?.bottom ?: 0f) *
                        decor.resources.displayMetrics.density).toInt()
                    val view = requireNotNull(window.wallpaper() as? BackgroundLayerView)
                    val host = decor.tree().single { it.background?.javaClass?.simpleName == "WechatListEnd" }
                    verifyW7Wallpaper(name, page, decor, view, host, edge, windowTop(scene.tabs) - scene.dp(4), scene)
                }
            }
        }
        // Inspect the rest of the secondary pages and task panel using the unmodified native drawables.
        val mikuBundle = themes.first().second
        for (page in listOf("contacts", "discover", "profile")) scene(page, dark = false) { _, window, decor ->
            val list = requireNotNull(views.pageList(decor, page))
            val actions = (0 until list.childCount).flatMap { views.rowIcons(list.getChildAt(it), page) }
                .associate { it.view as ImageView to (it.view as ImageView).drawable }
            assertTrue("$page must contain native action icons", actions.isNotEmpty())
            window.publish(mikuBundle)
            snapshot(decor, "$page-miku-light", subdirectory = "r8/review")
            actions.forEach { (view, original) -> assertSame("$page action artwork", original, view.drawable) }
        }
        for ((name, installed) in themes) scene("main", dark = false) { scene, window, decor ->
            window.publish(installed)
            frame(decor)
            val panel = scene.PullDown()
            val artwork = (panel.appIcons + panel.back).associateWith { it.drawable }
            drag(scene, 760)
            snapshot(decor, "pull-down-$name-light", subdirectory = "r8/review")
            artwork.forEach { (icon, native) -> assertSame("$name task panel artwork", native, icon.drawable) }
        }
    }

    @Config(shadows = [WechatWallpaperFdShadow::class])
    @Test fun r8LightHomeAtlas() {
        assumeTrue(phase() == "after-r8")
        val miku = mikuDirectory()
        val marisa = Path.of(checkNotNull(System.getenv("KMEEXT_W5_MARISA")))
        val local = mapOf("miku" to miku, "marisa" to marisa)
        val tiles = Files.createDirectories(project.resolve(".collab/plan/wx-w8/tiles"))
        val views = WechatViews { null }
        for (name in listOf("usagi", "hana", "amai", "ocha", "scarlet", "breeze", "rrine", "miku", "marisa")) {
            val id = local[name]?.fileName?.toString() ?: "kmeer.compat.$name"
            val installed = bundle(id, "$name-r8-atlas", local[name] ?: themes.resolve(id))
            scene("main", dark = false) { scene, window, decor ->
                val title = requireNotNull(views.title(decor, "main"))
                val artwork = views.titleIcons(title, "main").map { it.view as ImageView }.associateWith { it.drawable }
                assertEquals("Expected the two launcher title controls", 2, artwork.size)
                window.publish(installed)
                settleArtwork(decor)
                val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                try {
                    decor.draw(Canvas(bitmap))
                    WechatScreenshotPng.write(bitmap, tiles.resolve("$name.png"))
                    assertTrue("All $name tab glyphs must come from WeChat", views.tabItems(scene.tabs)
                        .all { window.usesThemedIconTint(it.icon as com.tencent.mm.ui.TabIconView) })
                    artwork.forEach { (icon, native) -> assertSame("$name title artwork", native, icon.drawable) }
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    @Config(shadows = [VisualNinePatchShadow::class, WechatWallpaperFdShadow::class])
    @Test fun r9LongBubbleText() {
        assumeTrue(phase() == "after-r9")
        val directory = mikuDirectory()
        val theme = bundle(directory.fileName.toString(), "miku-r9-chat", directory, pressure = true)
        for (dark in listOf(false, true)) scene("chat", dark, geometryChat = true, audit = true) { scene, window, decor ->
            val shortBubbles = scene.messageLabels.take(2).associateWith { it.parent as View }
            val nativeHeights = shortBubbles.values.associateWith(View::getHeight)
            val file = requireNotNull(scene.fileSize).parent as View
            val fileBackground = file.background
            window.publish(theme)
            val retries = settleArtwork(decor)
            assertTrue("Sticker padding must cancel drawing until the new layout", retries > 0)
            assertTrue("At least one short message must grow to clear its sticker", shortBubbles.values.any {
                it.height > nativeHeights.getValue(it)
            })
            shortBubbles.forEach { (label, bubble) ->
                assertEquals("Measure the message again with the new padding",
                    bubble.paddingTop + label.height + bubble.paddingBottom, bubble.height)
            }

            val face = window.pressureTypeface()
            scene.root.tree().filterIsInstance<TextView>().forEach { it.setTypeface(face, it.typeface?.style ?: 0) }
            scene.messageLabels.forEach { it.setPressureTypeface(face) }
            window.refresh()
            settleArtwork(decor)
            assertSame(fileBackground, file.background)
            val paragraph = scene.messageLabels.single { it.sampleText.startsWith("The gallery opens on Friday.") }
            val multiline = scene.messageLabels.last()
            assertTrue(requireNotNull(paragraph.lines).lineCount >= 4)
            assertTrue(requireNotNull(multiline.lines).lineCount >= 22)
            for ((row, _) in scene.messages) {
                val content = (row.tag as Wechat3220Scene.BubbleHolder).getMainContainerView()
                for (label in content.tree().filter { it in scene.messageLabels || it is TextView }) {
                    val skin = label.takeIf { it.background is KmeerBubbleDrawable }
                    WechatChatRenderCheck.lastLineFits(label, skin ?: content)
                }
            }

            val (lastRow, lastIsSelf) = scene.messages.last()
            multiline.sampleText = multiline.sampleText.lineSequence().take(3).joinToString("\n")
            multiline.requestLayout()
            window.bind(lastRow, lastIsSelf)
            settleArtwork(decor)
            val viewport = requireNotNull(scene.auditViewport)
            val footerTop = windowTop(requireNotNull(scene.auditFooter))
            val scroll = (windowTop(lastRow) + lastRow.height + scene.dp(10) - footerTop).coerceAtLeast(0)
            viewport.scrollTo(0, scroll)
            snapshot(decor, "chat-miku-${mode(dark)}", subdirectory = "r9")
            val titleBottom = windowTop(scene.title) + scene.title.height
            for (label in listOf(paragraph, multiline)) {
                val at = windowTop(label)
                assertTrue("Show the entire message in the screenshot", at >= titleBottom && at + label.height <= footerTop)
                WechatChatRenderCheck.lastLineFits(label, label.parent as View)
            }
        }
    }

    @Config(qualifiers = "w411dp-h960dp-xxhdpi", shadows = [VisualNinePatchShadow::class, WechatWallpaperFdShadow::class])
    @Test fun r10BubbleClearance() {
        assumeTrue(phase() == "after-r10")
        val directory = mikuDirectory()
        val miku = bundle(directory.fileName.toString(), "miku-r10-chat", directory, pressure = true)
        val sakura = bundle("kmeext.sub.sakura", "sakura-r10-chat", pressure = true)
        for ((name, dark) in listOf("miku" to false, "miku" to true, "sakura" to false)) {
            verifyBubbleClearance(if (name == "miku") miku else sakura, dark, "chat-$name-${mode(dark)}", "r10")
        }
    }

    @Config(qualifiers = "w411dp-h1280dp-xxhdpi", shadows = [VisualNinePatchShadow::class, WechatWallpaperFdShadow::class])
    @Test fun integratedKmeerBubbleClearance() {
        assumeTrue(phase() == "after-integ3a")
        val folder = checkNotNull(convertedSamples)
        val marisa = Files.list(folder.resolve("scarlet")).use { paths ->
            paths.filter(Files::isDirectory).toList().single { path ->
                val theme = LoadedTheme.load(path)
                try { "静态" in theme.manifest.name.get() } finally { theme.source.close() }
            }
        }
        val directories = listOf("usagi", "amai", "ocha", "breeze", "rrine", "hana", "scarlet").map {
            it to themes.resolve("kmeer.compat.$it")
        } + listOf("miku" to mikuDirectory(), "marisa" to marisa)
        for ((theme, path) in directories) {
            println("Checking WeChat bubble clearance for $theme")
            val file = bundle(path.fileName.toString(), "integ3a-$theme", path, pressure = true)
            verifyBubbleClearance(file, false, "chat-miku-light".takeIf { theme == "miku" }, "integ3a-raw")
        }
    }

    private fun verifyBubbleClearance(bundle: java.io.File, dark: Boolean, capture: String?, outputFolder: String) {
        scene("chat", dark, geometryChat = true, audit = true) { scene, window, decor ->
            checkNotNull(scene.apkVoiceAssets) { "Point KMEEXT_WECHAT_VOICE_ASSETS at the local 3220 extractions" }
            val footer = requireNotNull(scene.auditFooter)
            val toggle = footer.tree().filterIsInstance<ImageView>().single { it.contentDescription == "Voice" }
            val nativeVoice = toggle.drawable
            // Keep one genuinely short message independent of how the authored
            // quote skin wraps the other reply under the pressure font.
            val shortReply = scene.messageLabels.first { it.sampleText == "I will bring the printouts." }
            shortReply.sampleText = "Got it."
            shortReply.requestLayout()
            val multiline = scene.messageLabels.last()
            multiline.sampleText = multiline.sampleText.lineSequence().take(3).joinToString("\n")
            multiline.requestLayout()
            val numberedBubble = multiline.parent as View
            numberedBubble.layoutParams = numberedBubble.layoutParams.apply { width += scene.dp(24) }
            val voiceRow = scene.messages.single { (row, _) ->
                (row.tag as Wechat3220Scene.BubbleHolder).getMainContainerView().contentDescription == "voice"
            }.first
            val voice = (voiceRow.tag as Wechat3220Scene.BubbleHolder).getMainContainerView()
            voice.layoutParams = voice.layoutParams.apply { width = scene.dp(120) }
            window.publish(bundle)
            settleArtwork(decor)
            val face = window.pressureTypeface()
            scene.root.tree().filterIsInstance<TextView>().forEach { it.setTypeface(face, it.typeface?.style ?: 0) }
            scene.messageLabels.forEach { it.setPressureTypeface(face) }
            window.refresh()
            settleArtwork(decor)
            val lastRow = scene.messages.last().first
            val scroll = (windowTop(lastRow) + lastRow.height + scene.dp(9) - windowTop(footer)).coerceAtLeast(0)
            requireNotNull(scene.auditViewport).scrollTo(0, scroll)
            if (capture != null) snapshot(decor, capture, subdirectory = outputFolder)
            WechatR4Assertions.assertBodyClearance(scene)
            val paragraph = scene.messageLabels.single { it.sampleText.startsWith("The gallery opens on Friday.") }
            for (label in listOf(scene.messageLabels[1], paragraph, multiline)) {
                val top = windowTop(label)
                assertTrue("The whole paragraph must be visible in r10",
                    top >= windowTop(scene.title) + scene.title.height && top + label.height <= windowTop(footer))
                WechatChatRenderCheck.lastLineFits(label, label.parent as View)
            }
            assertSame(nativeVoice, toggle.drawable)
            tap(decor, toggle)
            assertEquals("Keyboard", toggle.contentDescription)
            assertNotSame(nativeVoice, toggle.drawable)
            tap(decor, toggle)
            assertSame(nativeVoice, toggle.drawable)
        }
    }

    @Test fun r4AuthorBubbles() {
        assumeTrue(phase() == "after-r4")
        val directory = mikuDirectory()
        val theme = bundle(directory.fileName.toString(), "miku-r4-bubbles", directory,
            lab = KmeerLab(fade = KmeerLab.Fade(chatTop = 0, chatBottom = 0), bubbleMargin = KmeerLab.BubbleMargin(0, 0, 0, 0)))
        for (dark in listOf(false, true)) scene("chat", dark, geometryChat = true) { scene, window, decor ->
            val file = requireNotNull(scene.fileSize).parent as View
            val nativeCard = file.background
            window.publish(theme)
            snapshot(decor, "chat-miku-${mode(dark)}", r4 = true)
            assertSame(nativeCard, file.background)
            assertEquals(listOf("好", "嗯"), scene.messageLabels.take(2).map { it.sampleText })
            assertTrue(scene.messageLabels.any { (it.lines?.lineCount ?: 0) >= 4 })
            WechatR4Assertions.assertStickerClearance(scene, dark)
            assertEquals(setOf(false, true), WechatChatRenderCheck.bubbles(scene, decor, checkContrast = true))
        }
    }

    @Test fun r4SakuraDark() {
        assumeTrue(phase() == "after-r4")
        val theme = bundle("kmeext.sub.sakura", "sakura-r4-dark",
            lab = KmeerLab(fade = KmeerLab.Fade(chatTop = 0, chatBottom = 0)))
        scene("chat", dark = true, geometryChat = true) { scene, window, decor ->
            window.publish(theme)
            snapshot(decor, "chat-sakura-dark", r4 = true)
            WechatChatRenderCheck.bubbles(scene, decor, checkContrast = true)
        }
    }

    @Test fun r3BubbleGeometry() {
        val phase = phase()
        assumeTrue(phase == "after-r3")
        val directory = mikuDirectory()
        val themes = listOf(-5, 0, 5).associateWith { margin ->
            bundle(directory.fileName.toString(), "miku-bubble-$margin", directory,
                lab = KmeerLab(fade = KmeerLab.Fade(chatTop = 0, chatBottom = 0),
                    bubbleMargin = KmeerLab.BubbleMargin(margin, margin, margin, margin)))
        }
        for (dark in listOf(false, true)) scene("chat", dark, geometryChat = true) { scene, window, decor ->
            val file = requireNotNull(scene.fileSize).parent as View
            val nativeCard = file.background
            val originalHeights = scene.messageLabels.take(2).map { (it.parent as View).height }
            val coordinates = mutableListOf<List<IntRange>>()
            for ((margin, selected) in themes) {
                window.publish(selected)
                val tag = if (margin > 0) "plus-$margin" else if (margin < 0) "minus-${-margin}" else "zero"
                snapshot(decor, "chat-miku-${mode(dark)}-bubble-$tag-$phase")
                assertSame(nativeCard, file.background)
                val labels = scene.messageLabels
                assertEquals(listOf("好", "嗯"), labels.take(2).map { it.sampleText })
                assertTrue(labels.any { (it.lines?.lineCount ?: 0) >= 4 })
                labels.take(2).forEachIndexed { i, label ->
                    val bubble = label.parent as View
                    val expected = requireNotNull(label.lines).height + bubble.paddingTop + bubble.paddingBottom
                    assertTrue(kotlin.math.abs(bubble.height - expected) <= scene.dp(1))
                    val limit = (bubble.background as? io.github.kazewwk.kmeext.render.KmeerBubbleDrawable)
                        ?.stickerPaddingLimit() ?: Rect()
                    assertTrue(bubble.height - originalHeights[i] in 0..(limit.top + limit.bottom + scene.dp(1)))
                    assertEquals(bubble.paddingLeft, bubble.paddingRight)
                }
                coordinates += labels.map { label ->
                    val at = IntArray(2).also(label::getLocationInWindow)
                    at[0] + label.paddingLeft until at[0] + label.width - label.paddingRight
                }
                assertEquals(setOf(false, true), WechatChatRenderCheck.bubbles(scene, decor, checkContrast = true))
            }
            assertEquals("Lab margins changed horizontal message geometry", 1, coordinates.distinct().size)
        }
    }

    @Test fun p1ComposerPalette() {
        val phase = phase()
        assumeTrue(phase == "after-r3")
        val directory = mikuDirectory()
        val installed = bundle(directory.fileName.toString(), "miku-composer", directory, legacyField = true)
        scene("chat", dark = true) { scene, window, decor ->
            window.publish(installed)
            snapshot(decor, "chat-miku-dark-composer-$phase", height = scene.dp(210), bottomOnly = true)
            val views = WechatViews { null }
            val footer = requireNotNull(views.footer(decor))
            val field = requireNotNull(views.edit(footer))
            val theme = window.selected().model
            val expected = requireNotNull(theme.color("surface")).argb
            assertEquals(0xcc271d1b.toInt(), (theme.components.inputField?.background as Background.Color).color.argb)
            assertTrue(Color.blue(expected) > Color.red(expected))
            assertEquals(expected, (field.background as GradientDrawable).color?.defaultColor)
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                decor.draw(Canvas(bitmap))
                for (bar in listOf(scene.title, footer)) {
                    val at = IntArray(2).also(bar::getLocationInWindow)
                    val pixel = bitmap.getPixel(at[0] + bar.width / 2, at[1] + scene.dp(8))
                    assertTrue("Bar samples must retain the author's blue hue", Color.blue(pixel) > Color.red(pixel))
                }
                WechatChromeRenderCheck.verify(scene, decor, bitmap)
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test fun p1SecondaryRows() {
        val phase = phase()
        assumeTrue(phase == "after-r3")
        val directory = mikuDirectory()
        val installed = bundle(directory.fileName.toString(), "miku-secondary", directory)
        for (dark in listOf(false, true)) for (page in listOf("contacts", "discover", "profile")) {
            scene(page, dark) { _, window, decor ->
                val list = requireNotNull(decor.findViewById<ViewGroup>(android.R.id.list))
                val originals = (0 until list.childCount).map(list::getChildAt)
                fun bounds() = originals.map { Rect(it.left, it.top, it.right, it.bottom) }
                val nativePositions = bounds()
                window.publish(installed)
                snapshot(decor, "$page-miku-${mode(dark)}-$phase")
                assertEquals(nativePositions, bounds())
                for (row in originals) {
                    val surface = requireNotNull(row.background).current as GradientDrawable
                    val fill = requireNotNull(surface.color).defaultColor
                    assertEquals(if (dark) 204 else 202, Color.alpha(fill))
                }
                val firstFill = (originals.first().background.current as GradientDrawable).color!!.defaultColor
                println("$page ${mode(dark)} surface #${firstFill.toUInt().toString(16)}")
                if (dark) assertEquals(window.selected().model.color("surface")?.argb, firstFill)
                val labels = originals.flatMap { row -> WechatViews { null }.contactLabels(row) }
                WechatChatRenderCheck.notices(decor, labels)
            }
        }
    }

    @Test fun p1TabPalette() {
        val phase = phase()
        assumeTrue(phase == "after-r3")
        val miku = mikuDirectory()
        val themes = listOf("miku" to bundle(miku.fileName.toString(), "miku-tabs", miku),
            "sakura" to bundle("kmeext.sub.sakura", "sakura-tabs"))
        for ((name, installed) in themes) for (dark in listOf(false, true)) scene("main", dark) { scene, window, decor ->
            val views = WechatViews { null }
            val items = views.tabItems(scene.tabs).sortedBy { it.index }
            val selected = requireNotNull(items.first().label)
            val item = items.first().container as FrameLayout
            val badgeBackground = GradientDrawable().apply {
                setColor(0xffc6283b.toInt())
                cornerRadius = scene.dp(7).toFloat()
            }
            val badge = TextView(decor.context).apply {
                text = "9"
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = badgeBackground
            }
            item.addView(badge, FrameLayout.LayoutParams(scene.dp(14), scene.dp(14), Gravity.TOP or Gravity.END))
            window.publish(installed)
            snapshot(decor, "main-$name-${mode(dark)}-tabs-$phase", height = scene.dp(142), bottomOnly = true)
            val ink = selected.currentTextColor
            if (name == "miku") assertTrue(Color.blue(ink) > Color.red(ink))
            else assertTrue(Color.red(ink) > Color.green(ink))
            assertSame(badgeBackground, badge.background)
            assertEquals(0xffc6283b.toInt(), badgeBackground.color?.defaultColor)
            assertEquals(Color.WHITE, badge.currentTextColor)
            println("$name ${mode(dark)} selected label #${ink.toUInt().toString(16)}")
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                decor.draw(Canvas(bitmap))
                WechatChromeRenderCheck.verify(scene, decor, bitmap)
            } finally {
                bitmap.recycle()
            }
            for (tab in items) {
                tap(scene.tabs, tab.container)
                assertEquals(tab.index, scene.tabClicked)
            }
        }
        scene("main", dark = false) { scene, window, decor ->
            val selected = requireNotNull(WechatViews { null }.tabItems(scene.tabs).first { it.index == 0 }.label)
            val native = selected.textColors
            window.publish(bundle("kmeer.compat.hana", "compat-selected"))
            frame(decor)
            assertNotSame(native, selected.textColors)
            assertTrue(ColorUtils.calculateContrast(selected.currentTextColor, Color.WHITE) >= 4.5)
        }
    }

    @Config(shadows = [WechatWallpaperFdShadow::class])
    @Test fun r6TabHierarchyAndGestureSurface() {
        assumeTrue(phase() == "after-r6")
        val miku = mikuDirectory()
        val installed = mapOf(
            "miku" to bundle(miku.fileName.toString(), "w6-miku", miku),
            "sakura" to bundle("kmeext.sub.sakura", "w6-sakura"),
        )
        val cases = listOf(
            Triple("miku", "main", false), Triple("miku", "main", true),
            Triple("miku", "contacts", false), Triple("sakura", "main", false),
        )
        for ((theme, page, dark) in cases) scene(page, dark) { scene, window, decor ->
            window.publish(installed.getValue(theme))
            snapshot(decor, "$page-$theme-${mode(dark)}", subdirectory = "r6")
            val tabs = WechatViews { null }.tabItems(scene.tabs)
            val selected = tabs.single { it.page == page }
            val inactive = tabs.filter { it !== selected }
            val weights = tabs.map { item ->
                requireNotNull(item.label).let { it.typeface.weight to it.paint.isFakeBoldText }
            }.distinct()
            assertEquals("Tab labels must use the same weight", 1, weights.size)
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                decor.draw(Canvas(bitmap))
                val ink = tabs.associate { it.icon as View to requireNotNull(it.label).currentTextColor }
                val ratios = WechatChromeRenderCheck.verify(scene, decor, bitmap, ink)
                val active = listOf(requireNotNull(selected.label), selected.icon)
                    .minOf { ratios.getValue(it).minimum }
                val rest = inactive.flatMap { listOf(requireNotNull(it.label), it.icon) }
                    .maxOf { ratios.getValue(it).maximum }
                assertTrue("$theme/$page/${mode(dark)} selected $active must reach 4.5 and beat $rest", active >= 4.5 && active > rest)
                val activeInk = requireNotNull(selected.label).currentTextColor
                if (theme == "miku") assertTrue(Color.blue(activeInk) > Color.red(activeInk))
                if (theme == "sakura") assertTrue(Color.red(activeInk) > Color.green(activeInk))
                inactive.forEach {
                    val gray = requireNotNull(it.label).currentTextColor
                    assertTrue(gray != Color.BLACK && gray != Color.WHITE)
                }
                val gestureTop = bitmap.height - scene.dp(scene.systemBottom)
                val gesture = bitmap.getPixel(scene.dp(12), bitmap.height - 2)
                println("W6 $theme $page ${mode(dark)} active #${activeInk.toUInt().toString(16)} " +
                    "contrast $active > $rest gesture #${gesture.toUInt().toString(16)}")
                assertEquals(255, Color.alpha(gesture))
                fun delta(a: Int, b: Int) = maxOf(kotlin.math.abs(Color.red(a) - Color.red(b)),
                    kotlin.math.abs(Color.green(a) - Color.green(b)), kotlin.math.abs(Color.blue(a) - Color.blue(b)))
                val gestureLab = DoubleArray(3).also { ColorUtils.colorToLAB(gesture, it) }
                val edgeLab = DoubleArray(3)
                for (x in listOf(scene.dp(12), bitmap.width - scene.dp(12))) {
                    for (y in gestureTop + 2 until bitmap.height step 3) {
                        assertTrue("Wallpaper at gesture margin ($x,$y)", delta(gesture, bitmap.getPixel(x, y)) <= 2)
                    }
                    // A translucent tab material retains its local tint as it meets the opaque inset.
                    ColorUtils.colorToLAB(bitmap.getPixel(x, gestureTop - 1), edgeLab)
                    val seam = ColorUtils.distanceEuclidean(gestureLab, edgeLab)
                    assertTrue("Tab and gesture surfaces differ by ΔE $seam", seam <= 5.0)
                }
                if (dark) assertTrue("Dark gesture surface is too light", ColorUtils.calculateLuminance(gesture) < .1)
            } finally {
                bitmap.recycle()
            }
            for (tab in tabs) {
                tap(scene.tabs, tab.container)
                assertEquals(tab.index, scene.tabClicked)
            }
        }
    }

    private fun mikuDirectory(): Path {
        System.getenv("KMEEXT_WECHAT_MIKU_THEME")?.let { return Path.of(it) }
        val samples = samples
        assumeNotNull(samples)
        convertedSamples?.resolve("hana")?.let { folder ->
            val paths = Files.list(folder).use { stream -> stream.filter(Files::isDirectory).toList() }
            return paths.single { candidate ->
                val source = LoadedTheme.load(candidate)
                try { "无漂浮" in source.manifest.name.get() } finally { source.source.close() }
            }
        }
        val converted = temporary.root.toPath().resolve("miku")
        val reports = KmeerConverter().convertArchive(Path.of(samples, "初音未来1.0（花翼）.zip"), converted, themes)
        val report = reports.entries.single { "[无漂浮]" in it.key }.value
        return converted.resolve(report.themeId)
    }

    @Test fun integratedSurfaceRules() {
        ShadowChoreographer.setPaused(true)
        val destination = System.getenv("KMEEXT_INTEG3B_WECHAT_SHOTS")
        assumeNotNull(destination)
        val out = Files.createDirectories(Path.of(checkNotNull(destination)))
        val names = listOf("sakura" to themes.resolve("kmeext.sub.sakura"), "miku" to mikuDirectory()) +
            listOf("usagi", "amai", "ocha", "breeze", "rrine", "hana", "scarlet").map {
                it to themes.resolve("kmeer.compat.$it")
            }
        val issues = mutableListOf<String>()
        for ((name, directory) in names) {
            val theme = bundle(directory.fileName.toString(), "integ3b-$name", directory)
            for (dark in listOf(false, true)) for (page in listOf("main", "chat", "pull")) {
                scene(if (page == "pull") "main" else page, dark, geometryChat = page == "chat") { scene, window, decor ->
                    window.publish(theme)
                    frame(decor)
                    val pulled = if (page == "pull") scene.PullDown().also { drag(scene, 760) } else null
                    settleArtwork(decor)
                    val key = "$page-$name-${mode(dark)}"
                    if (key == "chat-miku-dark" || key == "main-sakura-dark") {
                        val frame = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                        try { decor.draw(Canvas(frame)); WechatScreenshotPng.write(frame, out.resolve("$key.png")) }
                        finally { frame.recycle() }
                    }
                    issues += io.github.kazewwk.kmeext.visuallint.SceneSurfaceChecks.inspect(pulled?.container ?: decor, dark)
                        .map { "$key $it" }
                }
            }
        }
        Files.writeString(out.resolve("surface-violations.txt"), issues.joinToString("\n"))
        assertTrue(issues.take(25).joinToString("\n"), issues.isEmpty())
    }

    @Test fun pullDown() {
        val phase = phase()
        val miku = mikuDirectory()
        val examples = listOf(
            Triple("miku", miku.fileName.toString(), miku),
            Triple("sakura", "kmeext.sub.sakura", themes.resolve("kmeext.sub.sakura")),
            Triple("glass", "kmeext.base.glass", themes.resolve("kmeext.base.glass")),
        )
        for ((name, id, directory) in examples) {
            val theme = bundle(id, "pull-down-$name", directory)
            for (dark in listOf(false, true)) scene("main", dark) { scene, window, decor ->
                window.publish(theme)
                frame(decor)
                val panel = scene.PullDown()
                val icons = panel.appIcons.map { it.drawable }
                val native = panel.backdrop.background
                var previousHeight = 0
                for ((stage, height) in listOf("start" to 72, "half" to 320, "full" to 760)) {
                    drag(scene, height - previousHeight)
                    previousHeight = height
                    snapshot(decor, "pull-down-$name-$stage-${mode(dark)}-$phase")
                    icons.zip(panel.appIcons).forEach { (icon, view) -> assertSame(icon, view.drawable) }
                    if (phase.startsWith("after")) {
                        val tint = (panel.backdrop.background as ColorDrawable).color
                        assertEquals(if (dark) 179 else 199, Color.alpha(tint))
                        assertEquals(View.INVISIBLE, panel.artwork.visibility)
                        if (stage == "half") assertTrue(panel.appIcons.drop(4).take(4).all {
                            (it.parent as View).alpha == 0f
                        })
                        for (label in panel.labels) for (back in listOf(Color.BLACK, Color.WHITE)) {
                            assertTrue(ColorUtils.calculateContrast(
                                label.currentTextColor, ColorUtils.compositeColors(tint, back),
                            ) >= 4.5)
                        }
                    }
                    if (height >= 320) {
                        tap(panel.container, panel.appIcons.first())
                        assertEquals("Station", panel.clickedApp)
                        assertTrue(panel.appOpen)
                        tap(panel.container, panel.back)
                        assertTrue(!panel.appOpen)
                    }
                }
                drag(scene, -previousHeight)
                frame(decor)
                assertEquals(View.VISIBLE, panel.artwork.visibility)
                assertSame(native, panel.backdrop.background)
                for (tab in WechatViews { null }.tabItems(scene.tabs)) {
                    tap(scene.tabs, tab.container)
                    assertEquals(tab.index, scene.tabClicked)
                }
                panel.remove()
                frame(decor)
                if (name == "miku" && !dark) {
                    val replacement = scene.PullDown()
                    val original = replacement.container.background
                    val label = replacement.labels.first()
                    val originalColor = label.textColors
                    drag(scene, 320)
                    frame(decor)
                    assertNotSame(original, replacement.container.background)
                    replacement.remove()
                    frame(decor)
                    assertSame(original, replacement.container.background)
                    assertSame(originalColor, label.textColors)
                    val active = scene.PullDown()
                    val nativeSurface = active.container.background
                    val nativeColors = active.labels.first().textColors
                    drag(scene, 320)
                    frame(decor)
                    val replacementSurface = active.container.background
                    window.publish(bundle("kmeext.base.glass", "active-panel-theme-switch"))
                    frame(decor)
                    assertNotSame(replacementSurface, active.container.background)
                    window.tab(scene.pagerAdapter, 1)
                    shadowOf(Looper.getMainLooper()).idle()
                    frame(decor)
                    assertSame(nativeSurface, active.container.background)
                    assertSame(nativeColors, active.labels.first().textColors)
                    active.remove()
                    frame(decor)
                }
            }
        }
    }

    @Test fun lab() {
        val phase = phase()
        val miku = mikuDirectory()
        val id = miku.fileName.toString()
        val base = KmeerLab(
            blur = KmeerLab.Blur(home = false, chat = false, other = false),
            fade = KmeerLab.Fade(chatTop = 0, chatBottom = 0),
            bubbleMargin = KmeerLab.BubbleMargin(0, 0, 0, 0),
        )
        val baseTheme = bundle(id, "lab-base", miku, lab = base, profileWallpaper = true)
        val blur = bundle(id, "lab-blur", miku, lab = base.copy(blur = KmeerLab.Blur(home = true, chat = true, other = true)),
            profileWallpaper = true)
        val chatCases = listOf(
            "fade-top" to base.copy(fade = KmeerLab.Fade(chatTop = 200, chatBottom = 0)),
            "fade-bottom" to base.copy(fade = KmeerLab.Fade(chatTop = 0, chatBottom = 200)),
            "bubble-margins" to base.copy(bubbleMargin = KmeerLab.BubbleMargin(5, 5, 5, 5)),
            "bubble-negative" to base.copy(bubbleMargin = KmeerLab.BubbleMargin(-5, -5, -5, -5)),
            "bubble-left" to base.copy(bubbleMargin = KmeerLab.BubbleMargin(0, 0, 5, 0)),
            "bubble-top" to base.copy(bubbleMargin = KmeerLab.BubbleMargin(5, 0, 0, 0)),
            "bubble-right" to base.copy(bubbleMargin = KmeerLab.BubbleMargin(0, 0, 0, 5)),
            "bubble-bottom" to base.copy(bubbleMargin = KmeerLab.BubbleMargin(0, 5, 0, 0)),
            "hide-peer" to base.copy(chat = KmeerLab.Chat(hidePeerAvatar = true)),
            "hide-self" to base.copy(chat = KmeerLab.Chat(hideSelfAvatar = true)),
            "egg-off" to base.copy(egg = KmeerLab.Egg(enabled = false)),
            "egg-reverse" to base.copy(egg = KmeerLab.Egg(reverse = true)),
            "egg-words" to base.copy(egg = KmeerLab.Egg(keywords = listOf("starlight"))),
            "wallpaper-off" to base.copy(display = KmeerLab.Display(chatBackground = false)),
            "wallpaper-on" to base.copy(display = KmeerLab.Display(chatBackground = true)),
        ).associate { (name, lab) -> name to bundle(id, "lab-$name", miku, lab = lab) }
        for (dark in listOf(false, true)) {
            for (page in listOf("main", "profile", "chat")) scene(page, dark, tallChat = true) { scene, window, decor ->
                val mode = mode(dark)
                window.publish(baseTheme)
                snapshot(decor, "lab-$page-base-$mode-$phase")
                if (page == "chat" && phase.startsWith("after")) WechatChatRenderCheck.bubbles(scene, decor, true)
                window.publish(blur)
                snapshot(decor, "lab-$page-blur-$mode-$phase")
                if (page == "chat") {
                    val input = scene.root.tree().filterIsInstance<EditText>().first()
                    window.publish(baseTheme)
                    frame(decor)
                    val baseWallpaper = window.wallpaper()
                    input.setText("miku")
                    if (phase.startsWith("after")) assertNotSame(baseWallpaper, window.wallpaper())
                    snapshot(decor, "lab-chat-egg-on-$mode-$phase")
                    input.setText("starlight")
                    if (phase.startsWith("after")) assertSame(baseWallpaper, window.wallpaper())
                    snapshot(decor, "lab-chat-egg-default-words-$mode-$phase")
                    input.setText("")
                    for ((name, bundle) in chatCases) {
                        window.publish(bundle)
                        frame(decor)
                        val wallpaper = window.wallpaper()
                        input.setText(when (name) {
                            "egg-off" -> "miku"
                            "egg-words" -> "starlight"
                            else -> ""
                        })
                        if (phase.startsWith("after")) {
                            if (name == "egg-off") assertSame(wallpaper, window.wallpaper())
                            if (name == "egg-words") assertNotSame(wallpaper, window.wallpaper())
                        }
                        snapshot(decor, "lab-chat-$name-$mode-$phase")
                        if (phase.startsWith("after")) {
                            if (name.startsWith("bubble-")) WechatChatRenderCheck.bubbles(scene, decor, true)
                            when (name) {
                                "hide-peer", "hide-self" -> for ((row, self) in scene.messages) {
                                    val visible = if (self == (name == "hide-self")) View.INVISIBLE else View.VISIBLE
                                    row.tree().filterIsInstance<com.tencent.mm.ui.widget.AvatarImageView>().forEach {
                                        assertEquals(visible, it.visibility)
                                    }
                                }
                                "wallpaper-off" -> {
                                    assertNull(window.wallpaper())
                                    WechatChatRenderCheck.title(scene, decor)
                                }
                                "wallpaper-on" -> assertTrue(window.wallpaper() != null)
                            }
                        }
                        input.setText("")
                    }
                    window.publish(baseTheme)
                    frame(decor)
                    assertTrue(window.wallpaper() != null)
                    assertTrue(scene.avatars.all { it.visibility == View.VISIBLE })

                    val hostImage = scene.root.findViewById<android.widget.ImageView>(0x7f0a0f6d)
                    val pixels = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                    val custom = android.graphics.drawable.BitmapDrawable(hostImage.resources, pixels)
                    try {
                        hostImage.setImageDrawable(custom)
                        window.publish(chatCases.getValue("wallpaper-on"))
                        frame(decor)
                        assertNull(window.wallpaper())
                        assertSame(custom, hostImage.drawable)
                    } finally {
                        hostImage.setImageDrawable(null)
                        pixels.recycle()
                    }
                }
            }
        }
    }

    @Test fun floatingLiveAndCold() {
        val phase = phase()
        val normal = bundle("kmeext.sub.sakura", "normal")
        val floating = bundle("kmeext.sub.sakura", "floating", floating = true)
        for (dark in listOf(false, true)) for (cold in listOf(false, true)) {
            scene("main", dark) { scene, window, decor ->
                window.publish(if (cold) floating else normal)
                frame(decor)
                if (!cold) window.publish(floating)
                val action = if (cold) "floatingcold" else "floatinglive"
                val shot = snapshot(decor, "main-sakura-$action-${mode(dark)}-$phase", scene.visualScene(decor))
                val taps = mutableListOf<Finding>()
                if (phase.startsWith("after")) {
                    assertTrue(BarStyler.ownsTabBackground(scene.tabs))
                    val location = IntArray(2)
                    scene.tabs.getLocationInWindow(location)
                    assertTrue(location[1] + scene.tabs.height < decor.height - scene.dp(scene.systemBottom))
                    val items = WechatViews { null }.tabItems(scene.tabs).sortedBy { it.index }
                    assertEquals(4, items.size)
                    for (item in items) {
                        tap(decor, item.container)
                        if (item.index != scene.tabClicked) taps += VisualLint.rejectedTap(decor, item.container,
                            "native tab ${item.index} did not receive its center tap (last tab ${scene.tabClicked})")
                    }
                }
                VisualReport(project.toFile()).write(SceneKey("wechat", "main", "sakura", dark, action), shot, taps)
            }
        }
    }

    private fun render(name: String, id: String, directory: Path = themes.resolve(id)) {
        val phase = phase()
        val bundle = bundle(id, name, directory)
        for (dark in listOf(false, true)) for (page in WechatRules.tabPages + "chat") {
            if (phase == "after-r3" && name == "sakura" && (page != "chat" || !dark)) continue
            if (phase == "after-r3" && name == "glass" && (page != "main" || dark)) continue
            if (phase == "after-r4" && (!dark || !(page == "main" && name in setOf("sakura", "glass") ||
                        page == "profile" && name == "sakura"))
            ) continue
            scene(page, dark, geometryChat = phase == "after-r3" && name == "miku" && page == "chat") { scene, window, decor ->
                val oldTitleTop = windowTop(scene.title)
                val oldTitleHeight = scene.title.height
                val back = scene.title.tree().firstOrNull { it.contentDescription == "Back" }
                val nativeBack = back?.let { receivesBackTap(decor, scene, it) } == true
                window.publish(bundle)
                assertEquals(page, window.page().key)
                assertEquals(HostTarget.WECHAT, window.selected().app)
                assertEquals(dark, window.selected().dark)
                val checkChrome = phase == "after-r3" &&
                    (name == "miku" && (page == "main" || page == "chat" && dark) ||
                        name == "rrine" && page == "main" && dark)
                if (phase == "after-r4" && page == "chat" && name == "sakura") {
                    // Scroll past the file bubble so the centered glow is visible in the capture.
                    scene.root.findViewById<View>(0x7f0a0fc8).scrollBy(0, scene.dp(120))
                }
                val shot = snapshot(decor, "$page-$name-${mode(dark)}-$phase", scene.visualScene(decor))
                val taps = mutableListOf<Finding>()
                if (phase.startsWith("after")) {
                    assertEquals(oldTitleTop, windowTop(scene.title))
                    assertEquals(oldTitleHeight, scene.title.height)
                    assertTrue(TransparencyController.isLocked(scene.root))
                    if (page == "profile") assertNull(scene.title.background)
                    if (phase in setOf("after-r2", "after-r3", "after-r4")) {
                        @Suppress("DEPRECATION")
                        val windowChrome = (scene.root.context as android.app.Activity).window
                        @Suppress("DEPRECATION")
                        assertEquals(0, windowChrome.navigationBarColor)
                        @Suppress("DEPRECATION")
                        assertEquals(0, windowChrome.statusBarColor)
                        if (page == "profile") {
                            val list = scene.root.findViewById<ViewGroup>(android.R.id.list)
                            for (i in 0 until list.childCount) assertTrue(
                                io.github.kazewwk.kmeext.engine.InstalledVisualBackground.isInstalled(list.getChildAt(i)))
                        }
                        if (page == "chat") {
                            val quote = scene.root.findViewById<android.widget.TextView>(0x7f0a12c4)
                            assertTrue(quote.layout.lineCount <= 2)
                            assertEquals(0, quote.layout.getEllipsisCount(quote.layout.lineCount - 1))
                            if (name == "miku") assertTrue(io.github.kazewwk.kmeext.engine.InstalledVisualBackground.isInstalled(
                                (quote.parent as View).findViewById<View>(0x7f0a168b)))
                        }
                    }
                    if (page == "chat") {
                        if (name == "miku") {
                            WechatChatRenderCheck.bubbles(scene, decor, checkContrast = false)
                            WechatChatRenderCheck.title(scene, decor)
                        }
                    }
                    if (back != null && nativeBack && !receivesBackTap(decor, scene, back)) {
                        taps += VisualLint.rejectedTap(decor, back, "native Back did not receive its center tap after styling")
                    }
                }
                VisualReport(project.toFile(), directory.parent != themes).write(
                    SceneKey("wechat", page, name, dark, "bench"), shot, taps,
                )
                if (page == "chat" && name == "miku") {
                    scene.root.tree().filterIsInstance<EditText>().first().setText("miku")
                    val egg = snapshot(decor, "chat-miku-egg-${mode(dark)}-$phase", scene.visualScene(decor))
                    VisualReport(project.toFile(), localSample = true).write(
                        SceneKey("wechat", page, name, dark, "egg"), egg,
                    )
                    if (phase.startsWith("after")) WechatChatRenderCheck.title(scene, decor)
                }
                if (checkChrome) {
                    val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                    try {
                        decor.draw(Canvas(bitmap))
                        WechatChromeRenderCheck.verify(scene, decor, bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
                val diagnostics = output.resolve("$page-$name-${mode(dark)}-$phase.txt")
                Files.write(diagnostics, window.diagnostics())
            }
        }
    }

    @After fun summarizeVisualLint() {
        VisualReport(project.toFile()).updateSummary()
        VisualReport(project.toFile(), localSample = true).updateSummary()
    }

    @Test fun visualLintBuiltIns() {
        phase()
        val report = VisualReport(project.toFile())
        val installed = Files.list(themes).use { stream -> stream.filter(Files::isDirectory).sorted().toList() }
        for (path in installed) {
            val id = path.fileName.toString()
            matrix(id.substringAfterLast('.'), id, path, report)
        }
        report.finish()
    }

    @Test fun visualLintUsesSettledWallpaperBoundsAndStillRejectsASolidFill() {
        scene("main", false) { scene, _, decor ->
            val fill = View(decor.context).apply { setBackgroundColor(Color.WHITE) }
            decor.addView(fill, ViewGroup.LayoutParams(-1, -1))
            var ready = false
            val gate = android.view.ViewTreeObserver.OnPreDrawListener { ready }
            decor.viewTreeObserver.addOnPreDrawListener(gate)
            val offset = scene.dp(12)
            val before = scene.title.bottom
            val finish = Runnable {
                scene.title.translationY = offset.toFloat()
                ready = true
            }
            decor.postDelayed(finish, 32)
            try {
                val measured = snapshot(decor, null) {
                    assertTrue(ready)
                    val top = scene.title.bottom + scene.title.translationY.toInt()
                    scene.visualScene(decor).copy(wallpaper = WallpaperArea(Rect(0, top, decor.width, top + scene.dp(56))))
                }
                val finding = measured.findings.single { it.rule.name == "V14" }
                assertEquals(before + offset, finding.box.top)
                ready = false
                org.junit.Assert.assertThrows(IllegalStateException::class.java) { frame(decor) }
            } finally {
                decor.removeCallbacks(finish)
                decor.viewTreeObserver.removeOnPreDrawListener(gate)
            }
        }
    }

    @Test fun visualLintLocalSamples() {
        phase()
        val report = VisualReport(project.toFile(), localSample = true)
        val samples = samples
        assumeNotNull(samples)
        convertedSamples?.let { folder ->
            for ((module, family) in listOf("hana" to "miku", "scarlet" to "marisa")) {
                val variants = Files.list(folder.resolve(module)).use { stream ->
                    stream.filter(Files::isDirectory).sorted().toList()
                }
                for ((index, path) in variants.withIndex()) {
                    matrix("$family-${index + 1}", path.fileName.toString(), path, report)
                }
            }
            report.finish()
            return
        }
        for ((archive, family) in listOf("初音未来1.0（花翼）.zip" to "miku", "魔理沙1.0（芙兰）.zip" to "marisa")) {
            val converted = temporary.root.toPath().resolve(family)
            val reports = KmeerConverter().convertArchive(Path.of(samples, archive), converted, themes)
            for ((index, entry) in reports.entries.sortedBy { it.key }.withIndex()) {
                val id = entry.value.themeId
                matrix("$family-${index + 1}", id, converted.resolve(id), report)
            }
        }
        report.finish()
    }

    internal fun bundle(
        id: String, name: String, directory: Path = themes.resolve(id), floating: Boolean = false,
        lab: KmeerLab = KmeerLab(), profileWallpaper: Boolean = false, legacyField: Boolean = false, pressure: Boolean = false,
    ): java.io.File {
        val installed = Files.list(themes).use { stream -> stream.filter(Files::isDirectory).map(LoadedTheme::load).toList() }
        val extra = if (directory.parent != themes) LoadedTheme.load(directory) else null
        val sources = installed + listOfNotNull(extra)
        try {
            val repository = InMemoryThemeRepository(sources)
            if (pressure) repository.add(checkNotNull(repository.find(id)).withPressureFont())
            if (floating) {
                val selected = repository.find(id)!!
                val json = selected.theme
                val apps = json["apps"]?.jsonObject.orEmpty()
                val wechat = apps["wechat"]?.jsonObject.orEmpty()
                val components = wechat["components"]?.jsonObject.orEmpty()
                val tab = components["tabBar"]?.jsonObject.orEmpty()
                val updated = JsonObject(tab + ("style" to JsonPrimitive("floating")))
                repository.add(LoadedTheme(selected.manifest, JsonObject(json + ("apps" to JsonObject(apps +
                    ("wechat" to JsonObject(wechat + ("components" to JsonObject(components + ("tabBar" to updated)))))))),
                    selected.rulesJson, selected.source))
            }
            if (profileWallpaper) {
                val selected = repository.find(id)!!
                val json = selected.theme
                val apps = json["apps"]?.jsonObject.orEmpty()
                val wechat = apps["wechat"]?.jsonObject.orEmpty()
                val surfaces = wechat["surfaces"]?.jsonObject.orEmpty()
                val home = checkNotNull(surfaces["main"])
                val updatedSurfaces = JsonObject(surfaces + ("profile" to home))
                val updatedWechat = JsonObject(wechat + ("surfaces" to updatedSurfaces))
                repository.add(LoadedTheme(selected.manifest, JsonObject(json + ("apps" to JsonObject(apps + ("wechat" to updatedWechat)))),
                    selected.rulesJson, selected.source))
            }
            if (legacyField) {
                val selected = checkNotNull(repository.find(id))
                val apps = selected.theme.getValue("apps").jsonObject
                val wechat = apps.getValue("wechat").jsonObject
                val dark = wechat.getValue("dark").jsonObject
                val components = dark.getValue("components").jsonObject
                val field = components.getValue("inputField").jsonObject
                val updatedField = JsonObject(field + ("background" to JsonPrimitive("#CC271D1B")))
                val updatedDark = JsonObject(dark + ("components" to JsonObject(components + ("inputField" to updatedField))))
                val updatedApps = JsonObject(apps + ("wechat" to JsonObject(wechat + ("dark" to updatedDark))))
                repository.add(LoadedTheme(selected.manifest, JsonObject(selected.theme + ("apps" to updatedApps)),
                    selected.rulesJson, selected.source))
            }
            if (pressure) repository.add(checkNotNull(repository.find(id)).withPressureFont())
            val file = temporary.root.toPath().resolve("$name.kxbundle")
            BundleWriter.write(ThemeResolver(repository).resolve(id), file, HostTarget.WECHAT,
                generatedAt = Instant.EPOCH, bundleVersion = if (floating) 2 else 1, kmeerLab = lab)
            return file.toFile()
        } finally {
            sources.forEach { it.source.close() }
        }
    }

    internal fun scene(
        page: String, dark: Boolean, tallChat: Boolean = false, geometryChat: Boolean = false, audit: Boolean = false,
        stress: Boolean = false, pull: String? = null, stillFrames: Boolean = false,
        block: (Wechat3220Scene, WechatWindowFixture, ViewGroup) -> Unit,
    ) {
        RuntimeEnvironment.setQualifiers("+${if (dark) "night" else "notnight"}")
        Robolectric.buildActivity(LauncherUI::class.java).setup().use { controller ->
            val activity = controller.get()
            assertEquals(dark, activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES)
            val scene = Wechat3220Scene(activity, page, dark, tallChat, geometryChat, audit, stress, pull)
            val decor = activity.window.decorView as ViewGroup
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(34))
            frame(decor)
            scene.dispatchGestureInset(decor)
            WechatWindowFixture(activity, temporary.root, true, true, stillFrames).use { window ->
                scene.connect(window)
                block(scene, window, decor)
            }
        }
    }

    private fun windowTop(view: View): Int = IntArray(2).also(view::getLocationInWindow)[1]

    internal fun receivesBackTap(decor: ViewGroup, scene: Wechat3220Scene, back: View): Boolean {
        scene.backClicked = false
        tap(decor, back)
        return scene.backClicked
    }

    internal fun drag(scene: Wechat3220Scene, delta: Int) {
        val start = scene.dp(if (delta > 0) 12 else 805).toFloat()
        val x = scene.dp(200).toFloat()
        val down = SystemClock.uptimeMillis()
        for ((action, y, time) in listOf(
            Triple(MotionEvent.ACTION_DOWN, start, down),
            Triple(MotionEvent.ACTION_MOVE, start + scene.dp(delta), down + 24),
            Triple(MotionEvent.ACTION_UP, start + scene.dp(delta), down + 48),
        )) {
            val event = MotionEvent.obtain(down, time, action, x, y, 0)
            try { scene.root.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    internal fun tap(decor: ViewGroup, target: View) {
        val point = IntArray(2)
        val origin = IntArray(2)
        target.getLocationInWindow(point)
        decor.getLocationInWindow(origin)
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            if (action == MotionEvent.ACTION_UP) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
            val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, point[0] - origin[0] + target.width / 2f,
                point[1] - origin[1] + target.height / 2f, 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            try {
                decor.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(160))
    }

    internal fun frame(decor: ViewGroup): Int {
        val density = decor.resources.displayMetrics.density
        fun measure(dp: Int) = View.MeasureSpec.makeMeasureSpec((density * dp).toInt(), View.MeasureSpec.EXACTLY)
        val maxFrames = 64
        repeat(maxFrames) { retries ->
            decor.measure(measure(411), measure(decor.resources.configuration.screenHeightDp))
            decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
            decor.viewTreeObserver.dispatchOnGlobalLayout()
            // Match ViewRootImpl when a listener cancels drawing to request a new layout.
            if (!decor.viewTreeObserver.dispatchOnPreDraw()) {
                if (retries >= 12) println("WeChat fixture settled after $retries canceled pre-draw frames")
                return retries
            }
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(16))
            // One queued message keeps a listener that vetoes every frame bounded.
            shadowOf(Looper.getMainLooper()).runOneTask()
        }
        error("Pre-draw did not settle after $maxFrames frames")
    }

    internal fun snapshot(
        decor: ViewGroup, name: String?, scene: VisualScene,
        native: Map<String, io.github.kazewwk.kmeext.visuallint.NativeControl> = emptyMap(),
    ): Frame = snapshot(decor, name, native) { scene }

    internal fun snapshot(
        decor: ViewGroup, name: String?,
        native: Map<String, io.github.kazewwk.kmeext.visuallint.NativeControl> = emptyMap(),
        warmSoftware: Boolean = false,
        scene: () -> VisualScene,
    ): Frame {
        settleArtwork(decor, warmSoftware)
        val finalScene = scene()
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        try {
            decor.draw(Canvas(bitmap))
            if (name != null) WechatScreenshotPng.write(bitmap, output.resolve("$name.png"))
            return VisualLint(finalScene, bitmap, native).inspect()
        } finally {
            bitmap.recycle()
        }
    }

    internal fun settleArtwork(decor: ViewGroup, warmSoftware: Boolean = false): Int {
        var retries = frame(decor)
        repeat(if (warmSoftware) 6 else 3) { pass ->
            if (warmSoftware && pass == 3) {
                // Prime the bitmap Canvas path after the hardware-accelerated
                // fixture has installed the wallpaper and its native glass.
                val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                try {
                    decor.draw(Canvas(bitmap))
                } finally {
                    bitmap.recycle()
                }
            }
            // Image surfaces and particle sprites decode on the renderer's single FIFO worker.
            RenderThreads.io.submit {}.get(60, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
            retries += frame(decor)
        }
        return retries
    }

    private fun snapshot(
        decor: ViewGroup, name: String, height: Int? = null, bottomOnly: Boolean = false, r4: Boolean = false,
        subdirectory: String? = null,
    ) {
        settleArtwork(decor)
        val bitmap = Bitmap.createBitmap(decor.width, height ?: decor.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            if (bottomOnly) canvas.translate(0f, (bitmap.height - decor.height).toFloat())
            decor.draw(canvas)
            val folder = (subdirectory ?: "r4".takeIf { r4 })?.let { Files.createDirectories(output.resolve(it)) } ?: output
            WechatScreenshotPng.write(bitmap, folder.resolve("$name.png"))
        } finally {
            bitmap.recycle()
        }
    }

    private fun mode(dark: Boolean) = if (dark) "dark" else "light"
}
