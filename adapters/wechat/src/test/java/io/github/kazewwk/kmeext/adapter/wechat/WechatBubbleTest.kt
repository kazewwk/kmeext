package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Color
import android.graphics.Rect
import io.github.kazewwk.kmeext.theme.model.Insets
import android.graphics.drawable.ColorDrawable
import android.widget.FrameLayout
import com.tencent.mm.ui.widget.MMNeat7extView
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

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun bubbleSurfacePaintsOnlyTheAuthoredLayer() {
        val art = ColorDrawable(0x806a7890.toInt())
        val surface = WechatBubbleSurface(art, Rect(4, 6, 4, 6), Rect(12, 14, 12, 14))
        surface.setBounds(0, 0, 80, 64)
        val bitmap = android.graphics.Bitmap.createBitmap(80, 64, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            surface.draw(android.graphics.Canvas(bitmap))
            assertEquals(128, Color.alpha(bitmap.getPixel(40, 32)))
            assertEquals(bitmap.getPixel(40, 32), bitmap.getPixel(6, 18))
            assertEquals(Color.TRANSPARENT, bitmap.getPixel(2, 18))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun authoredPaddingPlusMarginsReservesTextSpaceAndRestoresFixedSlots() {
        val model = ThemeModel()
        val styler = BubbleFixture.styler(context, temporary.root, model)
        val row = FrameLayout(context)
        val bubble = MMNeat7extView(context)
        row.addView(bubble, FrameLayout.LayoutParams(190, 35))
        val native = ColorDrawable(Color.BLUE)
        bubble.background = native
        val authored = Rect(47, 67, 39, 37)
        val unit = context.resources.displayMetrics.density
        for (margin in listOf(-5f, 0f, 5f)) {
            val artwork = ColorDrawable(Color.WHITE)
            bubble.background = artwork
            styler.placeWechatBubble(row, bubble, artwork, Insets(margin, margin, margin, margin), authored)
            val added = kotlin.math.round(unit * margin.coerceAtLeast(0f)).toInt()
            val expected = Rect(47 + added, 67 + added, 39 + added, 37 + added)
            assertEquals(expected, (bubble.background as WechatBubbleSurface).contentPadding)
            assertEquals(35 + expected.top + expected.bottom, bubble.layoutParams.height)
            styler.restore(bubble)
            assertEquals(35, bubble.layoutParams.height)
            assertEquals(0, bubble.paddingTop)
            assertSame(artwork, bubble.background)
        }
    }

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
        assertEquals(listOf(2, 3, 4, 5), listOf(bubble.paddingLeft, bubble.paddingTop, bubble.paddingRight, bubble.paddingBottom))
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

    @Test fun rowPressReachesTheBubbleAndIsReleasedBeforeReuse() {
        val json = Json.parseToJsonElement("""{"components":{"bubble":{"self":{
            "background":{"normal":"#ffffff","pressed":"#ff0000"}
        }}}}""").jsonObject
        val model = ThemeModel.parse(json)
        val theme = ThemeView(HostTarget.WECHAT, false, json, model, emptyList(), emptyList())
        val styler = BubbleFixture.styler(context, temporary.root, model)
        val adapter = WechatBubbles(BubbleFixture.found(mapOf(
            "chat.direction" to Message::class.java.getDeclaredField("sender"),
        )))
        val row = FrameLayout(context).apply { isLongClickable = true }
        val native = ColorDrawable(Color.BLUE)
        val bubble = FrameLayout(context).apply {
            isClickable = true
            background = native
            addView(MMNeat7extView(context))
        }
        row.addView(bubble)
        adapter.bind(row, Message(1))
        adapter.apply(row, styler, theme)
        val installed = bubble.background
        assertTrue(installed.isStateful)

        row.isPressed = true
        adapter.updatePressed(row)
        assertTrue(bubble.isPressed)
        assertTrue(installed.state.contains(android.R.attr.state_pressed))

        adapter.restore(row, null)
        assertSame(native, bubble.background)
        assertFalse(bubble.isPressed)
        adapter.updatePressed(row)
        assertFalse(bubble.isPressed)
    }

    @Test fun rowBackgroundCanBeTheBubbleWhenTheRowIsTheNamedContainer() {
        val adapter = WechatBubbles(BubbleFixture.found(mapOf(
            "chat.direction" to Message::class.java.getDeclaredField("sender"),
        )))
        val row = FrameLayout(context).apply {
            background = ColorDrawable(Color.GREEN)
            addView(MMNeat7extView(context))
            tag = RowTag(this)
        }
        val json = Json.parseToJsonElement("""{"components":{"bubble":{"self":{"background":"#000000"}}}}""").jsonObject
        val model = ThemeModel.parse(json)
        val theme = ThemeView(HostTarget.WECHAT, false, json, model, emptyList(), emptyList())
        val styler = BubbleFixture.styler(context, temporary.root, model)
        val original = row.background
        assertEquals(true, adapter.bind(row, Message(1)))
        adapter.apply(row, styler, theme)
        assertNotSame(original, row.background)
    }

    @Test fun wrapped3220MessageStylesNamedNeatTextAndRepairsOneHostOverwrite() {
        val stages = mutableListOf<String>()
        val adapter = WechatBubbles(BubbleFixture.found(mapOf(
            "chat.message.wrapper" to Item::class.java.getDeclaredField("envelope"),
            "chat.message" to Envelope::class.java.getDeclaredField("message"),
            "chat.direction" to Message::class.java.getDeclaredField("sender"),
        ))) { stages += it }
        val row = FrameLayout(context)
        val sibling = MMNeat7extView(context).apply { background = ColorDrawable(Color.RED) }
        val body = MMNeat7extView(context).apply { background = ColorDrawable(Color.GREEN) }
        row.addView(sibling)
        row.addView(body)
        row.tag = RowTag(body)
        val themeDirectory = generateSequence(java.io.File(".").canonicalFile) { it.parentFile }
            .map { it.resolve("themes/kmeext.sub.sakura") }.first(java.io.File::isDirectory)
        val json = Json.parseToJsonElement("""{
            "components":{"bubble":{"self":{"image":"assets/bubbles/self-normal.9.png"}}}
        }""").jsonObject
        val model = ThemeModel.parse(json)
        val theme = ThemeView(HostTarget.WECHAT, false, json, model, emptyList(), emptyList())
        val styler = BubbleFixture.styler(context, themeDirectory, model)

        assertEquals(true, adapter.bind(row, Item(Envelope(Message(1)))))
        val token = adapter.bindingToken(row)!!
        adapter.verifyAfterLayout(row, token, styler, theme)
        assertFalse(body.background is ColorDrawable)
        assertEquals(Color.RED, (sibling.background as ColorDrawable).color)
        assertTrue(stages.isEmpty())

        val hostReplacement = ColorDrawable(Color.GRAY)
        body.background = hostReplacement
        adapter.verifyAfterLayout(row, token, styler, theme)
        assertNotSame(hostReplacement, body.background)
        assertEquals(listOf("host replaced themed bubble before draw"), stages)
        adapter.restore(row, styler)
        assertSame(hostReplacement, body.background)
        adapter.verifyAfterLayout(row, token, styler, theme)
        assertSame(hostReplacement, body.background)
    }

    @Test fun quoteKeepsItsNativeSurfaceWhileOnlyTheMessageReceivesTheBubble() {
        val json = Json.parseToJsonElement("""{"components":{"bubble":{"peer":{"background":"#ffffff"}}}}""").jsonObject
        val model = ThemeModel.parse(json)
        val theme = ThemeView(HostTarget.WECHAT, false, json, model, emptyList(), emptyList())
        val styler = BubbleFixture.styler(context, temporary.root, model)
        val adapter = WechatBubbles(BubbleFixture.found(mapOf(
            "chat.direction" to Message::class.java.getDeclaredField("sender"),
        )))
        val shared = ColorDrawable(Color.BLUE)
        val quoteFill = ColorDrawable(Color.GRAY)
        val body = MMNeat7extView(context).apply {
            id = 0x7f0a168b
            setPadding(7, 4, 6, 4)
        }
        val reply = android.widget.TextView(context).apply {
            id = 0x7f0a12c4
            text = "Original message"
            background = quoteFill
        }
        val container = FrameLayout(context).apply {
            background = shared
            addView(body)
            addView(reply)
        }
        val row = FrameLayout(context).apply {
            tag = RowTag(container)
            addView(container)
        }

        assertEquals(false, adapter.bind(row, Message(0)))
        adapter.apply(row, styler, theme)
        assertNotNull(body.background)
        assertEquals(7, body.paddingLeft)
        assertSame(quoteFill, reply.background)
        assertNotSame(shared, container.background)

        adapter.restore(row, styler)
        assertNull(body.background)
        assertSame(shared, container.background)
        assertSame(quoteFill, reply.background)
    }

    @Test fun logsOnlyWhenVerboseAndLimitsEachStageIndependently() {
        var enabled = false
        var now = 0L
        val logs = mutableListOf<String>()
        val diagnostics = BubbleDiagnostics({ enabled }, { logs += it }, { now })
        diagnostics.report("holder")
        enabled = true
        diagnostics.report("holder")
        diagnostics.report("holder")
        diagnostics.report("NinePatch")
        now = 10_000L
        diagnostics.report("holder")
        assertEquals(listOf("holder", "NinePatch", "holder"), logs.map { it.substringAfterLast(": ") })
    }

    private class Item(@JvmField val envelope: Envelope)
    private class Envelope(@JvmField val message: Message)

    class RowTag(private val container: android.view.View) {
        fun getMainContainerView() = container
    }

    private class Message(@JvmField val sender: Int)
}
