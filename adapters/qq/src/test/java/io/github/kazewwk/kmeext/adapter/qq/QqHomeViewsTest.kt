package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import com.tencent.mobileqq.activity.recent.DrawerFrame
import com.tencent.mobileqq.activity.recent.cur.DragFrameLayout
import com.tencent.mobileqq.springhb.widget.HongBaoSmartRefreshLayout
import com.tencent.qqnt.chats.view.ClipSkinnableRecycleView
import com.tencent.qqnt.chats.view.ConversationPullRefreshHeaderView
import com.tencent.qqnt.chats.view.QQChatListTwoLevelHeader
import io.github.kazewwk.kmeext.engine.TransparencyController
import io.github.kazewwk.kmeext.render.ArtworkDrawable
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.InMemoryThemeRepository
import io.github.kazewwk.kmeext.theme.LoadedTheme
import io.github.kazewwk.kmeext.theme.ThemeJson
import io.github.kazewwk.kmeext.theme.ThemeResolver
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import io.github.kazewwk.kmeext.theme.source.MemoryThemeSource
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QqHomeViewsTest {
    @Test fun authorMonochromeGroupUsesInkAndKeepsTinyAccents() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        fun icon(accentRows: Int, color: Int = Color.BLACK): ImageView {
            val source = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
            source.eraseColor(color)
            for (y in 0 until accentRows) for (x in 0 until 10) source.setPixel(x, y, Color.RED)
            return ImageView(activity).apply {
                setImageDrawable(ArtworkDrawable(
                    BitmapDrawable(resources, source),
                ))
            }
        }
        fun pixel(view: ImageView, y: Int): Int {
            val art = view.drawable as ArtworkDrawable
            return (art.drawable as BitmapDrawable).bitmap.getPixel(5, y)
        }
        val search = icon(0)
        val bell = icon(1)
        qqApplyMonochromeIconInk(listOf(search, bell), Color.WHITE, Color.BLACK)
        assertEquals(Color.WHITE, pixel(search, 5))
        assertEquals(Color.WHITE, pixel(bell, 5))
        assertEquals(Color.RED, pixel(bell, 0))
        assertNull(search.background)
        assertNull(bell.background)

        val illustration = icon(2)
        val other = icon(0)
        qqApplyMonochromeIconInk(listOf(illustration, other), Color.WHITE, Color.BLACK)
        assertEquals(Color.BLACK, pixel(illustration, 5))
        assertEquals(Color.BLACK, pixel(other, 5))
        val blue = icon(0, Color.BLUE)
        qqApplyMonochromeIconInk(listOf(blue, other), Color.WHITE, Color.BLACK)
        assertEquals(Color.BLUE, pixel(blue, 5))
        assertEquals(Color.BLACK, pixel(other, 5))
    }

    @Test fun wallpaperMountCoversHomeAndTwoLevelAndClearsOnlyPanelBackdrops() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity).also(activity::setContentView)
        val home = DragFrameLayout(activity)
        val panel = QQChatListTwoLevelHeader(activity)
        val nativeUnderlay = View(activity).apply { setBackgroundColor(Color.BLUE) }
        val refreshRoot = ConversationPullRefreshHeaderView(activity).apply { setBackgroundColor(Color.WHITE) }
        val tile = View(activity).apply { setBackgroundColor(Color.RED) }
        host.addView(home)
        host.addView(panel)
        panel.addView(nativeUnderlay, ViewGroup.LayoutParams(-1, -1))
        panel.addView(refreshRoot, ViewGroup.LayoutParams(-1, -2))
        refreshRoot.addView(tile, ViewGroup.LayoutParams(40, 40))

        val signals = QqViewSignals(activity)
        assertSame(home, signals.bindings("main").backgroundContainer)
        val bindings = signals.bindings("main", homeArtwork = true)
        assertSame(host, bindings.backgroundContainer)
        assertTrue(bindings.transparentViews.containsAll(listOf(panel, nativeUnderlay, refreshRoot)))
        val original = refreshRoot.background
        val controller = TransparencyController(QqPages.transparency) { null }
        controller.apply(host, "main", bindings.transparentViews)
        assertNull(nativeUnderlay.background)
        assertNull(refreshRoot.background)
        assertNotNull(tile.background)
        controller.restoreAll()
        assertSame(original, refreshRoot.background)
    }

    @Test fun homeLayersMountInQqsDrawerFrameOnlyWhereTheHomeBranchCoversTheContentRoot() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val frame = DrawerFrame(activity).also(activity::setContentView)
        val home = DragFrameLayout(activity)
        frame.addView(home, FrameLayout.LayoutParams(-1, -1))
        frame.addView(FrameLayout(activity), FrameLayout.LayoutParams(-1, -1))
        shadowOf(Looper.getMainLooper()).idle()
        val content = activity.findViewById<FrameLayout>(android.R.id.content)
        assertTrue(home.height > 0)
        // QQ's drawer and the scrim its frame draws cover the home branch, so layers there slide under the drawer.
        assertSame(home, QqViewSignals(activity).homeMount)

        // Home layers measure their geometry on the content root; a home branch that does not cover it keeps them there.
        home.layoutParams = FrameLayout.LayoutParams(-1, -1).apply { topMargin = 40 }
        shadowOf(Looper.getMainLooper()).idle()
        assertSame(content, QqViewSignals(activity).homeMount)

        // A home branch outside QQ's drawer frame is not under the drawer either.
        frame.removeView(home)
        content.addView(home, FrameLayout.LayoutParams(-1, -1))
        shadowOf(Looper.getMainLooper()).idle()
        assertSame(content, QqViewSignals(activity).homeMount)
    }

    @Test fun twoLevelHeaderBehindTheListOpensOnlyWhenTheListIsPulledAway() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity).also(activity::setContentView)
        val refresh = HongBaoSmartRefreshLayout(activity)
        host.addView(refresh, FrameLayout.LayoutParams(-1, -1))
        // QQ 9.3.90 (device dump 2026-12-09): MiniOldStyleHeaderNew is laid out full-screen and VISIBLE
        // behind ClipSkinnableRecycleView#ob7 while the panel is closed.
        val panel = QQChatListTwoLevelHeader(activity)
        refresh.addView(panel, FrameLayout.LayoutParams(-1, -1))
        val list = ClipSkinnableRecycleView(activity)
        refresh.addView(list, FrameLayout.LayoutParams(-1, -1))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(panel.height > 0)
        assertFalse(QqViewSignals(activity).twoLevelOpen)
        assertEquals(0, QqViewSignals(activity).refreshHeaderOffset)

        // Kmeext's own artwork margin is not the second floor, and neither is a list Kmeext hid.
        (list.layoutParams as FrameLayout.LayoutParams).topMargin = panel.height / 2
        list.requestLayout()
        list.visibility = View.INVISIBLE
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(QqViewSignals(activity).twoLevelOpen)

        list.visibility = View.VISIBLE
        list.translationY = panel.height * 0.9f
        assertTrue(QqViewSignals(activity).twoLevelOpen)
        list.translationY = 0f
        assertFalse(QqViewSignals(activity).twoLevelOpen)
    }

    @Test fun inheritedDecorationsYieldOnlyToAChildHomeBackground() {
        val base = LoadedTheme.load(MemoryThemeSource(mapOf(
            "manifest.json" to """{"format":1,"id":"test.base","name":"Base","version":"1.0.0",
                "kind":"base","targets":["qq"]}""".encodeToByteArray(),
            "theme.json" to """
                {"surfaces":{"main":{"transparent":true,"background":"#112233"}},
                 "decorations":{"global":[{"src":"assets/global.png"}],
                 "main":[{"src":"assets/prism.png","yieldTo":"pageBackground"},
                         {"src":"assets/custom.png"},{"src":"assets/front.png","layer":"front"}]}}
            """.trimIndent().encodeToByteArray(),
            "assets/global.png" to byteArrayOf(1),
            "assets/prism.png" to byteArrayOf(2),
            "assets/custom.png" to byteArrayOf(3),
            "assets/front.png" to byteArrayOf(4),
        )))
        fun homeDecorations(childStyle: String): List<String?> {
            val child = LoadedTheme.load(MemoryThemeSource(mapOf(
                "manifest.json" to """{"format":1,"id":"test.sub","name":"Sub","version":"1.0.0",
                    "kind":"sub","extends":{"id":"test.base","version":"*"},"targets":["qq"]}""".encodeToByteArray(),
                "theme.json" to childStyle.encodeToByteArray(),
                "assets/wallpaper.png" to byteArrayOf(5),
            )))
            val model = ThemeResolver(InMemoryThemeRepository(listOf(base, child)))
                .resolve(child).view(HostTarget.QQ).model
            assertTrue(model.hasHomeArtwork())
            return model.decorationsFor("main").map { it.src.normal?.hd?.substringAfterLast('/') }
        }

        assertEquals(listOf("global.png", "prism.png", "custom.png", "front.png"), homeDecorations("{}"))
        assertEquals(
            listOf("global.png", "custom.png", "front.png"),
            homeDecorations("""{"surfaces":{"main":{"background":{"type":"image","src":"assets/wallpaper.png"}}}}"""),
        )
    }

    @Test fun timestampUsesCustomFillAndSkipsInheritedSurfaceChip() {
        fun theme(fill: String): ThemeModel = ThemeModel.parse(ThemeJson.parseObject(
            """{"tokens":{"color":{"surface":"#ECF5FF"}},"components":{"listItem":{$fill}}}""".encodeToByteArray(), "test-theme.json",
        ))
        assertFalse(theme("").hasQqTimeBackground())
        assertFalse(theme(""""timeBackground":"#ECF5FF"""").hasQqTimeBackground())
        assertTrue(theme(""""timeBackground":"#FFFDE0A8"""").hasQqTimeBackground())
    }
}
