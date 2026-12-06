package io.github.kazewwk.velum.adapter.wechat

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.FrameLayout
import com.tencent.mm.ui.widget.MMNeat7extView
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WechatBubbleTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun highContrastPreservesHostText() = assertNull(WechatBubbleContrast.replacement(Color.BLACK, Color.WHITE))
    @Test fun lightBubbleSelectsDarkText() =
        assertEquals(Color.BLACK, WechatBubbleContrast.replacement(Color.WHITE, Color.WHITE))
    @Test fun darkBubbleSelectsLightText() =
        assertEquals(Color.WHITE, WechatBubbleContrast.replacement(Color.BLACK, Color.BLACK))
    @Test fun themeTextColorUsedWhenItPassesContrast() =
        assertEquals(0xff112244.toInt(), WechatBubbleContrast.replacement(Color.WHITE, Color.WHITE, 0xff112244.toInt()))
    @Test fun lowContrastThemeColorFallsBack() =
        assertEquals(Color.BLACK, WechatBubbleContrast.replacement(Color.WHITE, Color.WHITE, 0xffeeeeee.toInt()))

    @Test fun rebindingAndRecyclingRestoreBackgroundTextAndPadding() {
        val json = Json.parseToJsonElement("""{"components":{"bubble":{"peer":{"background":"#ffffff",
            "padding":[12,9,12,9]},"self":{"background":"#000000"}}}}""").jsonObject
        val model = ThemeModel.parse(json)
        val theme = ThemeView(HostTarget.WECHAT, false, json, model, emptyList(), emptyList())
        val styler = BubbleFixture.styler(context, temporary.root, model)
        val adapter = WechatBubbles(BubbleFixture.found(mapOf(
            "chat.direction" to Message::class.java.getDeclaredField("sender"),
            "chat.renderedText" to MMNeat7extView::class.java.getMethod("renderedText"),
        )))
        val row = FrameLayout(context)
        val bubble = FrameLayout(context).apply {
            background = ColorDrawable(Color.BLUE)
            setPadding(2, 3, 4, 5)
        }
        val original = bubble.background
        val body = MMNeat7extView(context)
        val reply = MMNeat7extView(context)
        bubble.addView(body)
        bubble.addView(reply)
        row.addView(bubble)

        assertEquals(false, adapter.bind(row, Message(0)))
        assertEquals("rendered sample", adapter.messageText(row))
        adapter.apply(row, styler, theme)
        assertNotSame(original, bubble.background)
        assertEquals(Color.BLACK, body.getCurrentTextColor())
        assertEquals(Color.BLACK, reply.getCurrentTextColor())
        assertTrue(bubble.paddingLeft > 2)
        adapter.restore(row, styler)
        assertSame(original, bubble.background)
        assertEquals(Color.WHITE, body.getCurrentTextColor())
        assertEquals(Color.WHITE, reply.getCurrentTextColor())
        assertEquals(listOf(2, 3, 4, 5), listOf(bubble.paddingLeft, bubble.paddingTop, bubble.paddingRight, bubble.paddingBottom))
        assertNull(adapter.messageText(row))

        assertEquals(true, adapter.bind(row, Message(1)))
        adapter.apply(row, styler, theme)
        assertEquals(Color.WHITE, body.getCurrentTextColor())
        adapter.restore(row, styler)
        assertSame(original, bubble.background)
    }

    private class Message(@JvmField val sender: Int)
}
