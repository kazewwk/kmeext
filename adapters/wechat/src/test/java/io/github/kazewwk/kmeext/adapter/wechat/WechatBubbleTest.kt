package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Color
import android.graphics.Rect
import android.graphics.Bitmap
import android.graphics.drawable.NinePatchDrawable
import android.view.View
import io.github.kazewwk.kmeext.render.Insets as RenderInsets
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import io.github.kazewwk.kmeext.render.NinePatchFactory
import io.github.kazewwk.kmeext.render.NinePatchGuides
import io.github.kazewwk.kmeext.theme.KmeerLab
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
        val surface = KmeerBubbleDrawable(art, 2f, RenderInsets(3f, 2f, 3f, 2f))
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

    @Test fun labMarginsKeepTheNativeTextPositionAndSymmetricPadding() {
        val json = Json.parseToJsonElement("""{"components":{"bubble":{
            "peer":{"background":"#ffffff"},"self":{"background":"#ffffff"}
        }}}""").jsonObject
        val model = ThemeModel.parse(json)
        val theme = ThemeView(HostTarget.WECHAT, false, json, model, emptyList(), emptyList())
        val styler = BubbleFixture.styler(context, temporary.root, model)
        val adapter = WechatBubbles(BubbleFixture.found(mapOf(
            "chat.direction" to Message::class.java.getDeclaredField("sender"),
        )))
        for (self in listOf(false, true)) {
            val bubble = MMNeat7extView(context).apply {
                id = 0x7f0a168b
                sampleText = "A"
                background = ColorDrawable(Color.BLUE)
                setPadding(11, 6, 17, 7)
            }
            val row = FrameLayout(context).apply { addView(bubble, FrameLayout.LayoutParams(-2, -2)) }
            val coordinate = mutableListOf<Rect>()
            for (margin in listOf(-5, 0, 5)) {
                adapter.bind(row, Message(if (self) 1 else 0))
                adapter.apply(row, styler, theme, KmeerLab.BubbleMargin(margin, margin, margin, margin))
                row.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.AT_MOST))
                row.layout(0, 0, row.measuredWidth, row.measuredHeight)
                val skin = bubble.background as KmeerBubbleDrawable
                val horizontal = if (self) 11 else 17
                assertEquals(horizontal, bubble.paddingLeft)
                assertEquals(horizontal, bubble.paddingRight)
                assertEquals(requireNotNull(bubble.lines).height + 13, bubble.height)
                assertEquals(-1, skin.intrinsicWidth)
                assertEquals(-1, skin.intrinsicHeight)
                assertFalse(skin.getPadding(Rect()))
                val expectedLeft = (margin * bubble.resources.displayMetrics.density).toInt() -
                    (.5f * bubble.resources.displayMetrics.density).toInt()
                skin.bounds = Rect(0, 0, bubble.width, bubble.height)
                assertEquals(expectedLeft, skin.paintBounds.left)
                coordinate += Rect(bubble.left + bubble.paddingLeft, bubble.top + bubble.paddingTop,
                    bubble.width, bubble.height)
                adapter.restore(row, styler)
                assertEquals(listOf(11, 6, 17, 7), listOf(bubble.paddingLeft, bubble.paddingTop,
                    bubble.paddingRight, bubble.paddingBottom))
                assertTrue(row.clipChildren)
            }
            assertEquals(1, coordinate.distinct().size)
        }
    }

    @Test fun cardWithoutABubbleIsUntouchedAndAFileWithANativeNinePatchCanBeStyled() {
        val json = Json.parseToJsonElement("""{"components":{"bubble":{"peer":{"background":"#ffffff"}}}}""").jsonObject
        val model = ThemeModel.parse(json)
        val theme = ThemeView(HostTarget.WECHAT, false, json, model, emptyList(), emptyList())
        val styler = BubbleFixture.styler(context, temporary.root, model)
        val adapter = WechatBubbles(BubbleFixture.found(mapOf(
            "chat.direction" to Message::class.java.getDeclaredField("sender"),
        )))
        val content = FrameLayout(context).apply {
            id = 0x7f0a1677
            addView(android.widget.TextView(context).apply { id = 0x7f0a69bd; text = "Notes.pdf" })
        }
        val nativeCard = ColorDrawable(Color.BLUE)
        val row = FrameLayout(context).apply { addView(content); tag = RowTag(content) }
        content.background = nativeCard
        adapter.bind(row, Message(0))
        adapter.apply(row, styler, theme)
        assertSame(nativeCard, content.background)

        val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val guide = intArrayOf(4, 8)
        val chunk = NinePatchFactory.buildChunk(12, 12, NinePatchGuides(guide, guide, Rect(2, 2, 2, 2)))
        val nativeSkin = NinePatchDrawable(context.resources, bitmap, chunk, Rect(2, 2, 2, 2), null)
        content.background = nativeSkin
        adapter.bind(row, Message(0))
        adapter.apply(row, styler, theme)
        assertTrue(content.background is KmeerBubbleDrawable)
        adapter.restore(row, styler)
        assertSame(nativeSkin, content.background)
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
        val body = MMNeat7extView(context).apply { id = 0x7f0a168b }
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
        assertEquals(listOf(4, 3, 4, 5), listOf(bubble.paddingLeft, bubble.paddingTop, bubble.paddingRight, bubble.paddingBottom))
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

    @Test fun voiceStylesTheNativeSkinAndRestoresTheCompoundWaveformTint() {
        val json = Json.parseToJsonElement("""{"components":{"bubble":{"self":{
            "background":"#ffffff","textColor":"#112233"
        }}}}""").jsonObject
        val model = ThemeModel.parse(json)
        val theme = ThemeView(HostTarget.WECHAT, false, json, model, emptyList(), emptyList())
        val styler = BubbleFixture.styler(context, temporary.root, model)
        val adapter = WechatBubbles(BubbleFixture.found(mapOf(
            "chat.direction" to Message::class.java.getDeclaredField("sender"),
        )))
        val image = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val guide = intArrayOf(4, 8)
        val npPadding = Rect(2, 2, 2, 2)
        val chunk = NinePatchFactory.buildChunk(12, 12, NinePatchGuides(guide, guide, npPadding))
        val nativeSkin = NinePatchDrawable(context.resources, image, chunk, npPadding, null)
        val ink = ColorDrawable(Color.BLACK).apply { setBounds(0, 0, 12, 12) }
        val originalTint = android.content.res.ColorStateList.valueOf(Color.CYAN)
        val waveform = android.widget.TextView(context).apply {
            id = 0x7f0a10d2
            background = nativeSkin
            setCompoundDrawables(null, null, ink, null)
            compoundDrawableTintList = originalTint
        }
        val duration = android.widget.TextView(context).apply {
            id = 0x7f0a0f7e
            text = "0:12"
        }
        val holder = FrameLayout(context).apply { addView(waveform); addView(duration) }
        val row = FrameLayout(context).apply { addView(holder); tag = RowTag(holder) }
        adapter.bind(row, Message(1))
        adapter.apply(row, styler, theme)
        assertTrue(waveform.background is KmeerBubbleDrawable)
        assertNull(holder.background)
        assertSame(ink, waveform.compoundDrawables[2])
        assertEquals(0xff112233.toInt(), duration.currentTextColor)
        assertEquals(duration.textColors, waveform.compoundDrawableTintList)
        assertNull(adapter.messageText(row))
        adapter.restore(row, styler)
        assertSame(nativeSkin, waveform.background)
        assertEquals(originalTint, waveform.compoundDrawableTintList)
        image.recycle()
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
            addView(MMNeat7extView(context).apply { id = 0x7f0a168b })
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
            addView(MMNeat7extView(context).apply { id = 0x7f0a168b })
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
        val body = MMNeat7extView(context).apply { id = 0x7f0a168b; background = ColorDrawable(Color.GREEN) }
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
        assertEquals(6, body.paddingLeft)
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
