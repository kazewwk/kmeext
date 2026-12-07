package io.github.kazewwk.kmeext.adapter.qq

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import com.tencent.mobileqq.aio.input.AIOInputSendBtn
import com.tencent.aio.widget.bounce.AIORefreshLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class QqChatViewsTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val root = FrameLayout(activity).also(activity::setContentView)
    private val screen = FrameLayout(activity).place(root, 800, 0)
    private val edit = EditText(activity)
    private val icons = FrameLayout(activity)

    @Test fun rejectsFullscreenCommonAncestorContainingMessages() {
        AIORefreshLayout(activity).place(screen, 650, 0)
        edit.place(screen, 50, 650)
        icons.place(screen, 50, 700)
        layout()
        assertNull(chatInputBar(root, edit, icons))
    }

    @Test fun selectsSmallestComposerUnderMessageList() {
        AIORefreshLayout(activity).place(screen, 650, 0)
        val input = FrameLayout(activity).place(screen, 100, 650)
        edit.place(input, 50, 0)
        icons.place(input, 50, 50)
        layout()
        assertSame(input, chatInputBar(root, edit, icons))
    }

    @Test fun rejectsShortComposerOverlappingVisibleMessages() {
        AIORefreshLayout(activity).place(screen, 700, 0)
        val input = FrameLayout(activity).place(screen, 100, 650)
        edit.place(input, 50, 0)
        icons.place(input, 50, 50)
        layout()
        assertNull(chatInputBar(root, edit, icons))
    }

    @Test fun rejectsComposerTallerThanThirtyFivePercent() {
        AIORefreshLayout(activity).place(screen, 510, 0)
        val input = FrameLayout(activity).place(screen, 290, 510)
        edit.place(input, 50, 0)
        icons.place(input, 50, 50)
        layout()
        assertNull(chatInputBar(root, edit, icons))
    }

    @Test fun resolves17090InputRowWhenShortcutsAndTimelineAreSiblings() {
        AIORefreshLayout(activity).place(screen, 765, 0)
        val input = FrameLayout(activity).place(screen, 49, 701)
        val send = AIOInputSendBtn(activity).apply { isEnabled = false }
        edit.place(input, 36, 7)
        send.place(input, 36, 7)
        icons.place(screen, 50, 750)
        layout()
        assertSame(input, chatInputBar(root, edit, icons, send = send))
        assertSame(input, chatInputBar(root, edit, null, send = send))
    }

    @Test fun rejectsAnInputRowPlacedOverTheMiddleOfTheTimeline() {
        AIORefreshLayout(activity).place(screen, 765, 0)
        val input = FrameLayout(activity).place(screen, 49, 290)
        val send = AIOInputSendBtn(activity)
        edit.place(input, 36, 7)
        send.place(input, 36, 7)
        icons.place(screen, 50, 339)
        layout()
        assertNull(chatInputBar(root, edit, icons, send = send))
    }

    @Test fun shortcutLabelsAndTypedSendUseDistinctKmeerSlots() {
        val descriptions = listOf("语音", "相册", "拍照", "红包", "表情", "展开更多功能面板", "折叠更多功能面板")
        val shortcuts = descriptions.map { description ->
            ImageView(activity).place(icons, 15, 0).apply { contentDescription = description }
        }
        val send = AIOInputSendBtn(activity).apply { text = "发送"; isEnabled = false }
        send.place(screen, 40, 750)
        icons.place(screen, 40, 710)
        layout()
        val targets = QqIcons.inputTargets(icons, listOf(send))
        assertEquals(
            listOf("input.send", "input.voice", "input.album", "input.camera", "input.redPacket",
                "input.emoji", "input.more", "input.panel"),
            targets.map { it.key },
        )
        assertSame(send, targets.first().view)
        assertTrue(targets.first().background)
        assertEquals(shortcuts, targets.drop(1).map { it.view })
    }

    private fun layout() {
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 360, 800)
    }

    private fun <T : View> T.place(parent: ViewGroup, height: Int, top: Int): T {
        parent.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply {
            topMargin = top
        })
        return this
    }
}
