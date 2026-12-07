package io.github.kazewwk.velum.adapter.qq

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.tencent.mobileqq.activity.recent.cur.DragFrameLayout
import com.tencent.qqnt.chats.view.ConversationPullRefreshHeaderView
import com.tencent.qqnt.chats.view.QQChatListTwoLevelHeader
import io.github.kazewwk.velum.engine.TransparencyController
import io.github.kazewwk.velum.theme.ThemeJson
import io.github.kazewwk.velum.theme.model.ThemeModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QqHomeViewsTest {
    @Test fun wallpaperMountCoversHomeAndTwoLevelAndClearsOnlyPanelBackdrops() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity).also(activity::setContentView)
        val home = DragFrameLayout(activity)
        val panel = QQChatListTwoLevelHeader(activity)
        val nativeUnderlay = View(activity).apply { setBackgroundColor(android.graphics.Color.BLUE) }
        val refreshRoot = ConversationPullRefreshHeaderView(activity).apply { setBackgroundColor(android.graphics.Color.WHITE) }
        val tile = View(activity).apply { setBackgroundColor(android.graphics.Color.RED) }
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

    @Test fun dedicatedWallpaperDropsOnlyTheInheritedGlassTopDecoration() {
        val sample = "a/e3c8878a5a21989e4251d87c640d988361c3506cef6f376f6f13c488d8480b93.png"
        val json = """
            {"surfaces":{"main":{"transparent":true,"background":{"type":"image","src":"a/wallpaper.png"}}},
             "decorations":{"global":[{"src":"a/global.png"}],
             "main":[{"src":"$sample"},{"src":"a/custom.png"},{"src":"a/front.png","layer":"front"}]}}
        """.trimIndent()
        val model = ThemeModel.parse(ThemeJson.parseObject(json.encodeToByteArray(), "test-theme.json"))
        assertTrue(model.hasHomeArtwork())
        assertEquals(listOf("a/global.png", "a/custom.png"), model.homeBackdropDecorations()!!.map { it.src.normal!!.hd })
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
