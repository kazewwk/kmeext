package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import com.tencent.mm.ui.FrostedContentView
import com.tencent.mm.ui.TabIconView
import com.tencent.mm.ui.LauncherUI
import com.tencent.mm.ui.LauncherUIBottomTabView
import com.tencent.mm.ui.conversation.ConversationListView
import io.github.kazewwk.kmeext.engine.BarStyler
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WechatRebindTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun newSnapshotRestylesReplacementRowsAndTabAfterTraversal() {
        val activity = Robolectric.buildActivity(LauncherUI::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        var list = ConversationListView(activity)
        var bar = LauncherUIBottomTabView(activity)
        var time = TextView(activity).apply { text = "10:12" }
        var icon = TabIconView(activity)
        val frosted = FrostedContentView(activity)

        fun attachHostChildren() {
            root.addView(frosted)
            root.addView(list, FrameLayout.LayoutParams(-1, -1))
            list.addView(FrameLayout(activity).apply {
                setBackgroundColor(Color.WHITE)
                addView(time)
            })
            root.addView(bar, FrameLayout.LayoutParams(-1, 100, Gravity.BOTTOM))
            repeat(4) { index ->
                bar.addView(FrameLayout(activity).apply {
                    tag = index
                    isClickable = true
                    addView(if (index == 0) icon else TabIconView(activity))
                })
            }
        }

        fun theme(color: String, inset: Int, tabStyle: String): ThemeView {
            val json = Json.parseToJsonElement("""{
                "layout":{"main":{"listInset":$inset}},
                "icons":{"tab.message":{"tint":"$color"}},
                "components":{"tabBar":{"background":"#004488","style":"$tabStyle","margin":[16,0,16,12]},
                "listItem":{"timeColor":"$color","timeBackground":"$color"}}
            }""").jsonObject
            return ThemeView(HostTarget.WECHAT, false, json, ThemeModel.parse(json), emptyList(), emptyList())
        }

        fun assertReadableTimestamp(themeColor: Int) {
            assertNull(time.background)
            val foreground = time.currentTextColor
            val contrast = io.github.kazewwk.kmeext.theme.model.ColorContrast.ratio(
                io.github.kazewwk.kmeext.theme.model.ThemeColor(foreground),
                io.github.kazewwk.kmeext.theme.model.ThemeColor(Color.WHITE),
            )
            assertTrue("Timestamp contrast was $contrast:1", contrast >= 4.5)
            val expectedHue = FloatArray(3).also { Color.colorToHSV(themeColor, it) }[0]
            val actualHue = FloatArray(3).also { Color.colorToHSV(foreground, it) }[0]
            assertEquals("Timestamp hue after RGB rounding", expectedHue, actualHue, 1f)
        }

        attachHostChildren()
        WechatWindowFixture(activity, temporary.root).use { window ->
            window.update(1, theme("#AA0055", 6, "docked"))
            root.viewTreeObserver.dispatchOnPreDraw()
            assertReadableTimestamp(0xffaa0055.toInt())
            assertTrue(list.paddingLeft > 0)
            assertTrue(window.usesThemedIconTint(icon))
            assertEquals(100, window.nativeFrostedHeight(frosted))

            window.update(2, theme("#FF4488", 12, "floating"))
            val oldTime = time
            root.removeAllViews()
            list = ConversationListView(activity)
            bar = LauncherUIBottomTabView(activity).apply { background = ColorDrawable(Color.BLACK) }
            time = TextView(activity).apply { text = "11:30" }
            icon = TabIconView(activity)
            attachHostChildren()
            assertNull(time.background)
            assertFalse(window.usesThemedIconTint(icon))
            root.viewTreeObserver.dispatchOnPreDraw()

            assertReadableTimestamp(0xffff4488.toInt())
            assertTrue(list.paddingLeft > 0)
            assertTrue(BarStyler.ownsTabBackground(bar))
            assertTrue(window.usesThemedIconTint(icon))
            assertEquals(0, window.nativeFrostedHeight(frosted))
            assertEquals(100, frosted.bottomHeight)
            assertNull(icon.paint.colorFilter)
            assertNull(oldTime.background)
        }
        assertFalse(BarStyler.ownsTabBackground(bar))
        assertEquals(0, list.paddingLeft)
        assertNull(time.background)
    }
}
