package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import com.tencent.mm.ui.widget.MMNeat7extView
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

internal object WechatR4Assertions {
    fun assertBodyClearance(scene: Wechat3220Scene) {
        val roles = mutableSetOf<String>()
        for ((row, _) in scene.messages) {
            val root = (row.tag as Wechat3220Scene.BubbleHolder).getMainContainerView()
            val voice = root.contentDescription == "voice"
            val label = root.tree().filterIsInstance<MMNeat7extView>().firstOrNull()
            if (label == null && !voice) continue
            val bubble = root.tree().first { it.background is KmeerBubbleDrawable }
            val skin = bubble.background as KmeerBubbleDrawable
            val area = skin.paintBounds
            val role = when {
                voice -> "voice"
                root.contentDescription == "quote" -> "quote"
                label?.sampleText?.length == 1 -> "single character"
                label?.sampleText?.startsWith("😀") == true -> "emoji"
                label?.sampleText?.contains('\n') == true -> "numbered paragraph"
                label?.sampleText?.startsWith("The gallery") == true -> "long paragraph"
                else -> "short"
            }

            val body = inkBounds(area.width(), area.height(), 128) { canvas ->
                canvas.translate(-area.left.toFloat(), -area.top.toFloat())
                skin.drawBodyMask(canvas)
            }.apply { offset(area.left, area.top) }
            val bubbleAt = IntArray(2).also(bubble::getLocationInWindow)
            val ink = Rect()
            val labels = if (voice) listOf(bubble, root.findViewById<TextView>(0x7f0a0f7e)) else listOf(checkNotNull(label))
            for (glyph in labels) {
                val at = IntArray(2).also(glyph::getLocationInWindow)
                val border = inkBounds(glyph.width, glyph.height, 96) { canvas ->
                    if (glyph is MMNeat7extView) {
                        val layout = checkNotNull(glyph.lines)
                        canvas.translate(glyph.paddingLeft.toFloat(), glyph.paddingTop.toFloat())
                        layout.draw(canvas)
                    } else {
                        TextView::class.java.getDeclaredMethod("onDraw", Canvas::class.java).apply {
                            isAccessible = true
                        }.invoke(glyph, canvas)
                    }
                }.apply { offset(at[0] - bubbleAt[0], at[1] - bubbleAt[1]) }
                if (voice) assertTrue("The duration and waveform must be distinct", !Rect.intersects(ink, border))
                ink.union(border)
            }
            val margins = listOf(ink.left - body.left, ink.top - body.top, body.right - ink.right, body.bottom - ink.bottom)
            println("Bubble clearance $role L/T/R/B = $margins")
            for ((index, minimum) in listOf(10, 7, 10, 7).withIndex()) {
                assertTrue("$role $margins must leave ${scene.dp(minimum)} pixels at side $index",
                    margins[index] >= scene.dp(minimum))
            }
            if (voice) {
                val duration = root.findViewById<TextView>(0x7f0a0f7e)
                assertEquals(duration.textColors, (bubble as TextView).compoundDrawableTintList)
            }
            roles += role
            if (label != null && label.sampleText.length > 1 && label.lines?.lineCount == 1 && role == "quote") {
                roles += "short"
            }
        }
        assertTrue(roles.containsAll(setOf("voice", "emoji", "quote", "short", "single character", "long paragraph",
            "numbered paragraph")))
    }

    private fun inkBounds(width: Int, height: Int, alpha: Int, draw: (Canvas) -> Unit): Rect {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap))
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val result = Rect()
            for (i in pixels.indices) if (Color.alpha(pixels[i]) >= alpha) {
                val x = i % width
                val y = i / width
                result.union(x, y, x + 1, y + 1)
            }
            check(!result.isEmpty) { "Expected visible ink or body" }
            return result
        } finally {
            bitmap.recycle()
        }
    }

    /** Compare independent sticker and native glyph masks at their actual window positions. */
    fun assertStickerClearance(scene: Wechat3220Scene, dark: Boolean) {
        for (label in scene.messageLabels) {
            val bubble = generateSequence(label as View) { it.parent as? View }
                .first { it.background is KmeerBubbleDrawable }
            val skin = bubble.background as KmeerBubbleDrawable
            val bounds = skin.paintBounds
            val layout = requireNotNull(label.lines)
            val bubbleAt = IntArray(2).also(bubble::getLocationInWindow)
            val labelAt = IntArray(2).also(label::getLocationInWindow)
            val pixels = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(pixels)
                canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                skin.drawStickerMask(canvas)
                val count = pixels.width * pixels.height
                val sticker = IntArray(count)
                pixels.getPixels(sticker, 0, pixels.width, 0, 0, pixels.width, pixels.height)
                assertTrue("Missing authored decoration on ${label.sampleText}", sticker.any { Color.alpha(it) >= 128 })
                pixels.eraseColor(Color.TRANSPARENT)
                canvas.translate((labelAt[0] - bubbleAt[0] + label.paddingLeft).toFloat(),
                    (labelAt[1] - bubbleAt[1] + label.paddingTop).toFloat())
                val prior = layout.paint.color
                try {
                    layout.paint.color = Color.WHITE
                    layout.draw(canvas)
                } finally {
                    layout.paint.color = prior
                }
                val glyph = IntArray(count)
                pixels.getPixels(glyph, 0, pixels.width, 0, 0, pixels.width, pixels.height)
                assertTrue("Missing native glyphs in ${label.sampleText}", glyph.any { Color.alpha(it) >= 128 })
                val overlap = glyph.indices.count { Color.alpha(glyph[it]) >= 128 && Color.alpha(sticker[it]) >= 128 }
                println("${if (dark) "Dark" else "Light"} sticker overlap for ${label.sampleText}: ${overlap}px")
                assertEquals("Sticker crosses glyphs in ${label.sampleText}", 0, overlap)
            } finally {
                pixels.recycle()
            }
        }
    }
}
