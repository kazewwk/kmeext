package io.github.kazewwk.kmeext.render

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class StateDrawableFactoryTest {
    private val colors = VisualStates(Color.RED, Color.BLUE, Color.GREEN, Color.GRAY)
    private val enabled = intArrayOf(STATE_ENABLED)
    private val pressed = intArrayOf(STATE_ENABLED, STATE_PRESSED)
    private val selected = intArrayOf(STATE_ENABLED, STATE_SELECTED)

    @Test fun usesNormalAsDefaultColor() = assertEquals(Color.RED, StateDrawableFactory.colors(colors).defaultColor)
    @Test fun matchesPressedColor() = assertEquals(Color.BLUE, StateDrawableFactory.colors(colors).getColorForState(pressed, 0))
    @Test fun matchesSelectedColor() = assertEquals(Color.GREEN, StateDrawableFactory.colors(colors).getColorForState(selected, 0))
    @Test fun disabledPrecedesPressed() = assertEquals(Color.GRAY,
        StateDrawableFactory.colors(colors).getColorForState(intArrayOf(STATE_PRESSED), 0))

    @Test fun missingPressedFallThroughToSelectedOnlyWhenSelected() {
        val list = StateDrawableFactory.colors(VisualStates(Color.RED, selected = Color.GREEN))
        assertEquals(Color.RED, list.getColorForState(pressed, 0))
        assertEquals(Color.GREEN, list.getColorForState(intArrayOf(STATE_ENABLED, STATE_PRESSED, STATE_SELECTED), 0))
    }

    @Test fun drawableUsesCorrectPrecedenceAndRestoresNormal() {
        val normal = ColorDrawable(Color.RED)
        val down = ColorDrawable(Color.BLUE)
        val selection = ColorDrawable(Color.GREEN)
        val disabled = ColorDrawable(Color.GRAY)
        val drawable = StateDrawableFactory.drawables(VisualStates(normal, down, selection, disabled))
        assertSame(disabled, drawable.current)
        drawable.state = pressed
        assertSame(down, drawable.current)
        drawable.state = selected
        assertSame(selection, drawable.current)
        drawable.state = enabled
        assertSame(normal, drawable.current)
    }

    @Test fun cardInsetsContentWithoutChangingDrawablePadding() {
        val content = ColorDrawable(Color.RED)
        val drawable = InsetCardDrawable(content, Rect(2, 3, 4, 5))
        drawable.setBounds(0, 0, 70, 60)
        assertEquals(Rect(2, 3, 66, 55), content.bounds)
        val padding = Rect(1, 1, 1, 1)
        assertFalse(drawable.getPadding(padding))
        assertTrue(padding.isEmpty)
        assertEquals(0, drawable.minimumWidth)
    }

    @Test fun focusedLinkAndTextColorsUseSpecificStateBeforeWindowFocus() {
        val text = android.widget.TextView(org.robolectric.RuntimeEnvironment.getApplication())
        val fallback = android.content.res.ColorStateList.valueOf(Color.GRAY)
        val states = VisualStates<Int?>(null, pressed = Color.GREEN, disabled = Color.RED,
            focused = Color.CYAN, enabledFocused = Color.MAGENTA, windowFocused = Color.YELLOW)
        text.setLinkTextColor(StateDrawableFactory.textColors(states, fallback))
        val list = text.linkTextColors
        assertEquals(Color.GRAY, list.defaultColor)
        assertEquals(Color.RED, list.getColorForState(intArrayOf(STATE_FOCUSED), 0))
        assertEquals(Color.GREEN, list.getColorForState(intArrayOf(STATE_ENABLED, STATE_FOCUSED, STATE_PRESSED), 0))
        assertEquals(Color.MAGENTA, list.getColorForState(intArrayOf(STATE_ENABLED, STATE_FOCUSED, STATE_WINDOW_FOCUSED), 0))
        assertEquals(Color.YELLOW, list.getColorForState(intArrayOf(STATE_ENABLED, STATE_WINDOW_FOCUSED), 0))
        val focused = StateDrawableFactory.textColors(states.copy(enabledFocused = null), fallback)
        assertEquals(Color.CYAN, focused.getColorForState(intArrayOf(STATE_ENABLED, STATE_FOCUSED, STATE_WINDOW_FOCUSED), 0))
    }
}
