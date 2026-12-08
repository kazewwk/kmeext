package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.tencent.mm.ui.widget.MMNeat7extView
import io.github.kazewwk.kmeext.render.KmeerBubbleDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

internal object WechatR4Assertions {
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
