package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QqKmeerSlotsTest {
    private val activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }

    @Test fun focusStatesUseNativeOrderingAndPressedTakesPrecedence() {
        val colors = StateValue(normal = ThemeColor(Color.BLACK), pressed = ThemeColor(Color.RED),
            focused = ThemeColor(Color.BLUE), windowFocused = ThemeColor(Color.GREEN),
            enabledFocused = ThemeColor(Color.YELLOW)).stateColors()!!
        val enabled = android.R.attr.state_enabled
        val focus = android.R.attr.state_focused
        val window = android.R.attr.state_window_focused
        assertEquals(Color.BLUE, colors.getColorForState(intArrayOf(focus), 0))
        assertEquals(Color.GREEN, colors.getColorForState(intArrayOf(enabled, window), 0))
        assertEquals(Color.YELLOW, colors.getColorForState(intArrayOf(enabled, focus, window), 0))
        assertEquals(Color.RED, colors.getColorForState(intArrayOf(android.R.attr.state_pressed, enabled, focus, window), 0))
    }

    @Test fun chatScrollTravelsAwayFromItsFirstDrawableEnd() {
        val chat = QqScrollProgress(canStartAtBottom = true)
        assertEquals(0f, chat.fromTop(null), 0f)
        assertEquals(0f, chat.fromTop(1f), 0f)
        assertEquals(.25f, chat.fromTop(.75f), 0f)
        assertEquals(1f, chat.fromTop(0f), 0f)
        val home = QqScrollProgress(canStartAtBottom = false)
        assertEquals(.75f, home.fromTop(.75f), 0f)
        assertEquals(1f, home.fromTop(1f), 0f)
    }

    @Test fun pressForwardingKeepsNativeStateAndUsesTheLongClickOwner() {
        val row = FrameLayout(activity).apply { isLongClickable = true }
        val bubble = FrameLayout(activity)
        val text = View(activity).apply { isClickable = true }
        row.addView(bubble)
        bubble.addView(text)
        assertSame(row, bubblePressSource(row, bubble, text))
        val press = QqBubblePress(bubble)
        press.sync(true)
        assertTrue(bubble.isPressed)
        press.restore()
        assertFalse(bubble.isPressed)
        bubble.isPressed = true
        val reused = QqBubblePress(bubble)
        reused.sync(false)
        assertFalse(bubble.isPressed)
        reused.restore()
        assertTrue(bubble.isPressed)
    }

    @Test fun foldedPreferenceIsRememberedPerModuleAndOldTeaHeightsGainTheirStripOnce() {
        val prefs = activity.getSharedPreferences("fold-prefs", 0)
        QqFoldPreference(prefs, "ocha").setFolded(false)
        assertFalse(QqFoldPreference(prefs, "ocha").folded(true))
        assertTrue(QqFoldPreference(prefs, "usagi").folded(true))
        assertTrue(LayoutSpec(kmeerModule = "rrine").qqFoldedByDefault())
        assertFalse(LayoutSpec(kmeerModule = "hana").qqFoldedByDefault())
        assertTrue(LayoutSpec(kmeerModule = "ocha").qqFoldedByDefault())
        assertEquals(445f, foldedHeightDp(LayoutSpec(kmeerModule = "ocha", collapsedListHeight = 405f)))
        assertEquals(445f, foldedHeightDp(LayoutSpec(kmeerModule = "ocha", collapsedListHeight = 445f, foldControlHeight = 40f)))
        assertEquals(405f, foldedHeightDp(LayoutSpec(kmeerModule = "usagi", collapsedListHeight = 405f)))
    }

    @Test fun portraitFrameNeedsATransparentCenterAndChromeTextMeetsContrastInBothModes() {
        val frame = android.graphics.Bitmap.createBitmap(81, 81, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            assertTrue(qqFrameHasOpenCenter(frame))
            frame.setPixel(40, 40, android.graphics.Color.WHITE)
            assertFalse(qqFrameHasOpenCenter(frame))
        } finally { frame.recycle() }

        for ((foreground, background) in listOf(
            android.graphics.Color.WHITE to 0xfff0f0f2.toInt(),
            0xff202124.toInt() to 0xff202126.toInt(),
        )) {
            val protected = qqReadableColor(foreground, background)
            val a = android.graphics.Color.luminance(protected)
            val b = android.graphics.Color.luminance(background)
            assertTrue((maxOf(a, b) + .05f) / (minOf(a, b) + .05f) >= 4.5f)
        }
    }

    @Test fun threeSearchFillsOnlyTargetTheRealSearchChildren() {
        val search = Search(activity)
        val parts = qqSearchParts(search)
        assertSame(search.back, parts.left)
        assertSame(search.input, parts.center)
        assertSame(search.clear, parts.right)
    }

    @Test fun drawerTrailingArrowIsDistinctFromLeadingIconAndRole() {
        val menu = FrameLayout(activity)
        val leading = ImageView(activity).apply { contentDescription = "帮助" }
        val end = ImageView(activity).apply { contentDescription = "进入" }
        menu.addView(leading)
        menu.addView(end)
        assertEquals("help", leading.qqDrawerRole())
        assertSame(end, qqTrailingArrow(menu, leading))
        assertFalse(leading.isQqMessageBox())
        end.contentDescription = "消息盒子"
        assertTrue(end.isQqMessageBox())
    }

    class Search(context: Context) : FrameLayout(context) {
        val back = ImageView(context).also(::addView)
        val input = EditText(context).also(::addView)
        val clear = ImageView(context).also(::addView)
        fun getBackView() = back
        fun getInputBg() = input
        fun getClearView() = clear
    }
}
