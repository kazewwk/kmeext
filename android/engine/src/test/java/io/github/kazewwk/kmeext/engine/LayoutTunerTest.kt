package io.github.kazewwk.kmeext.engine

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Rect
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.render.DecorationSpec
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import io.github.kazewwk.kmeext.theme.model.FadeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LayoutTunerTest {
    @Test fun homeAndChatFadesApplyExplicitZeroBeforeThemeAndContractDefaults() {
        val override = KmeerLab.Fade(homeTop = 0, chatBottom = 0)
        val theme = LayoutSpec(listTopFade = 12f, listBottomFade = 15f)
        val home = resolveWechatFade(theme, override, false, 3f)
        assertEquals(FadeUnit.PX, home.fadeUnit)
        assertEquals(0f, home.listTopFade)
        assertEquals(45f, home.listBottomFade)
        val chat = resolveWechatFade(theme, override, true, 3f)
        assertEquals(36f, chat.listTopFade)
        assertEquals(0f, chat.listBottomFade)
        val inherited = resolveWechatFade(LayoutSpec(), null, false, 3f)
        assertEquals(40f, inherited.listTopFade)
        assertEquals(120f, inherited.listBottomFade)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun replacementRestoresTheOldListAndEachEdgeDrawsOnlyTheNewListContent() {
        val app = RuntimeEnvironment.getApplication()
        val first = FrameLayout(app).apply { layout(0, 0, 60, 160) }
        val next = FrameLayout(app).apply { layout(0, 0, 60, 160) }
        val tuner = LayoutTuner()
        val fade = LayoutSpec(listTopFade = 24f, listBottomFade = 32f, fadeUnit = FadeUnit.PX)
        fun colors(list: FrameLayout): List<Int> {
            val bitmap = Bitmap.createBitmap(60, 160, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLUE)
            var count = 0
            LayoutTuner.drawListTopFade(list, canvas) { count++; canvas.drawRect(0f, 0f, 60f, 160f,
                android.graphics.Paint().apply { color = Color.RED }) }
            assertEquals(1, count)
            val pixels = listOf(1, 80, 158).map { bitmap.getPixel(30, it) }
            bitmap.recycle()
            return pixels
        }
        tuner.apply(PageBindings(listContainer = first), fade, includeBottomFade = true)
        val faded = colors(first)
        assertEquals(Color.RED, faded[1])
        assertTrue(Color.blue(faded[0]) > Color.red(faded[0]))
        assertTrue(Color.blue(faded[2]) > Color.red(faded[2]))
        tuner.apply(PageBindings(listContainer = next), fade, includeBottomFade = true)
        assertEquals(listOf(Color.RED, Color.RED, Color.RED), colors(first))
        assertEquals(faded, colors(next))
        tuner.apply(PageBindings(listContainer = next), fade.copy(listTopFade = 0f, listBottomFade = 0f),
            includeBottomFade = true)
        assertEquals(listOf(Color.RED, Color.RED, Color.RED), colors(next))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aWechatBottomFadeEndsAtTheFloatingBarAndClearsTheListBeneathIt() {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val list = FrameLayout(activity)
        val bar = View(activity)
        root.addView(list)
        root.addView(bar)
        activity.setContentView(root)
        root.layout(0, 0, 60, 200)
        list.layout(0, 0, 60, 200)
        bar.layout(0, 140, 60, 200)
        val tuner = LayoutTuner()
        val fade = LayoutSpec(listBottomFade = 40f, fadeUnit = FadeUnit.PX)
        fun colors(): List<Int> {
            val bitmap = Bitmap.createBitmap(60, 200, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.BLUE)
                LayoutTuner.drawListTopFade(list, canvas) {
                    canvas.drawRect(0f, 0f, 60f, 200f, android.graphics.Paint().apply { color = Color.RED })
                }
                return listOf(50, 120, 150, 190).map { bitmap.getPixel(30, it) }
            } finally {
                bitmap.recycle()
            }
        }
        // Without a bar the fade ends at the list's bottom edge, so the rows under the bar stay.
        tuner.apply(PageBindings(listContainer = list), fade, includeBottomFade = true)
        assertEquals(Color.RED, colors()[2])
        tuner.apply(PageBindings(listContainer = list, bottomBar = bar), fade, includeBottomFade = true)
        val (above, fading, under, bottom) = colors()
        assertEquals(Color.RED, above)
        assertTrue(Color.red(fading) in 1..254)
        assertEquals(Color.BLUE, under)
        assertEquals(Color.BLUE, bottom)
        // An avatar kept whole in the fade is still cleared beneath the bar.
        val avatar = View(activity)
        list.addView(avatar)
        avatar.layout(20, 145, 40, 195)
        LayoutTuner.protectWechatFadeContent(list) { sequenceOf(avatar) }.use {
            assertEquals(Color.BLUE, colors()[2])
        }
        // A hidden bar leaves the list as it was.
        bar.visibility = View.GONE
        assertEquals(Color.RED, colors()[2])
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun fadingAScrolledWechatViewportLeavesTheVisibleProtectedChildUnchanged() {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val list = FrameLayout(activity)
        val avatar = View(activity)
        root.addView(list)
        list.addView(avatar)
        activity.setContentView(root)
        root.layout(0, 0, 100, 200)
        list.layout(17, 13, 77, 173)
        avatar.layout(8, 38, 28, 58)
        list.scrollTo(0, 35)

        val tuner = LayoutTuner()
        tuner.apply(PageBindings(listContainer = list),
            LayoutSpec(listTopFade = 24f, fadeUnit = FadeUnit.PX), includeBottomFade = true)
        LayoutTuner.protectWechatFadeContent(list) { sequenceOf(avatar) }.use {
            val bitmap = Bitmap.createBitmap(60, 160, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.BLUE)
                canvas.translate(0f, -list.scrollY.toFloat())
                LayoutTuner.drawListTopFade(list, canvas) {
                    val paint = android.graphics.Paint().apply { color = Color.RED }
                    canvas.drawRect(0f, 35f, 60f, 195f, paint)
                }
                assertEquals(Color.RED, bitmap.getPixel(15, 6))
                assertTrue(Color.blue(bitmap.getPixel(40, 6)) > Color.red(bitmap.getPixel(40, 6)))
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test fun headerHeightAndSystemInsetsDoNotMoveNativeChromeOrTheList() {
        val app = RuntimeEnvironment.getApplication()
        val config = Configuration(app.resources.configuration).apply { densityDpi = 504 }
        val context = app.createConfigurationContext(config)
        for (host in listOf("WeChat", "QQ")) for (statusInset in listOf(0, 87)) {
            val header = FrameLayout(context).apply { setPadding(0, statusInset + 9, 0, 0) }
            val list = FrameLayout(context).apply { setPadding(2, statusInset + 30, 3, 0) }
            val tuner = LayoutTuner()
            val spec = LayoutSpec(headerHeight = 115f, listInset = 10f, listOffset = -8f)
            tuner.apply(PageBindings(listContainer = list, headerContainer = header), spec)
            assertEquals(host, statusInset + 9, header.paddingTop)
            assertEquals(host, statusInset + 5, list.paddingTop)
            assertEquals(host, 34, list.paddingLeft)
            tuner.restoreAll()
            assertEquals(host, statusInset + 30, list.paddingTop)
            tuner.apply(PageBindings(listContainer = list), spec)
            assertEquals(host, statusInset + 5, list.paddingTop)
        }
    }
    @Test fun headerClipAndAvatarsRestoreWhenABindingChanges() {
        val app = RuntimeEnvironment.getApplication()
        val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply { densityDpi = 320 })
        val header = FrameLayout(context).apply {
            layout(0, 0, 100, 60)
            clipBounds = Rect(2, 3, 95, 57)
        }
        val avatar = View(context)
        val tuner = LayoutTuner()
        val spec = LayoutSpec(headerClipTop = 8f, avatarVisible = false)
        val bindings = PageBindings(headerContainer = header)
        tuner.apply(bindings, spec, listOf(avatar))
        tuner.apply(bindings, spec, listOf(avatar))
        assertEquals(Rect(2, 16, 95, 57), header.clipBounds)
        assertEquals(View.INVISIBLE, avatar.visibility)
        tuner.apply(PageBindings(), spec)
        assertEquals(Rect(2, 3, 95, 57), header.clipBounds)
        assertEquals(View.VISIBLE, avatar.visibility)
        assertEquals(20f, LayoutSpec.fadeDpFromKmeerPixels(40, 2f), 0f)
    }

    @Test fun decorationStartsBelowTheStatusBarOnlyWhenTheOverlayExtendsBehindIt() {
        val app = RuntimeEnvironment.getApplication()
        val config = Configuration(app.resources.configuration).apply { densityDpi = 504 }
        val context = app.createConfigurationContext(config)
        val tuner = LayoutTuner()
        val spec = DecorationSpec(AssetRef(path = "header.png"), heightDp = 150f)
        for ((status, origin, expectedTop) in listOf(Triple(0, 0, 0f), Triple(63, 0, 20f), Triple(63, 63, 0f))) {
            val parent = object : FrameLayout(context) {
                override fun getRootWindowInsets() = WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, status, 0, 0)).build()

                override fun getLocationInWindow(location: IntArray) {
                    location[1] = origin
                }
            }
            val decoration = tuner.headerDecoration(parent, 115f, spec)!!
            assertEquals(115f, decoration.heightDp!!, 0f)
            assertEquals(expectedTop, decoration.insetDp.top, 0f)
        }
    }
}
