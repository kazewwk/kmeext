package io.github.kazewwk.velum.adapter.wechat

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
import io.github.kazewwk.velum.engine.BarStyler
import io.github.kazewwk.velum.theme.HostTarget
import io.github.kazewwk.velum.theme.ThemeView
import io.github.kazewwk.velum.theme.model.ThemeModel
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
            list.addView(FrameLayout(activity).apply { addView(time) })
            root.addView(bar, FrameLayout.LayoutParams(-1, 100, Gravity.BOTTOM))
            bar.addView(FrameLayout(activity).apply {
                tag = 0
                isClickable = true
                addView(icon)
            })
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

        attachHostChildren()
        WechatWindowFixture(activity, temporary.root).use { window ->
            window.update(1, theme("#AA0055", 6, "docked"))
            root.viewTreeObserver.dispatchOnPreDraw()
            fun assertReadableTimestamp(themeColor: Int) {
                val background = (time.background as android.graphics.drawable.GradientDrawable).color!!.defaultColor
                val foreground = time.currentTextColor
                val contrast = io.github.kazewwk.velum.theme.model.ColorContrast.ratio(
                    io.github.kazewwk.velum.theme.model.ThemeColor(foreground),
                    io.github.kazewwk.velum.theme.model.ThemeColor(background),
                )
                assertTrue("Timestamp contrast was $contrast:1", contrast >= 4.5)
                val expectedHue = FloatArray(3).also { Color.colorToHSV(themeColor, it) }[0]
                val actualHue = FloatArray(3).also { Color.colorToHSV(foreground, it) }[0]
                assertEquals("Timestamp hue after RGB rounding", expectedHue, actualHue, 1f)
            }
            assertReadableTimestamp(0xffaa0055.toInt())
            assertNotNull(time.background)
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

            assertNotNull(time.background)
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
