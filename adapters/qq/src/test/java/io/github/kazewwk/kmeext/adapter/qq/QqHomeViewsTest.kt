package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.tencent.mobileqq.activity.recent.cur.DragFrameLayout
import com.tencent.qqnt.chats.view.ConversationPullRefreshHeaderView
import com.tencent.qqnt.chats.view.QQChatListTwoLevelHeader
import io.github.kazewwk.kmeext.engine.TransparencyController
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
