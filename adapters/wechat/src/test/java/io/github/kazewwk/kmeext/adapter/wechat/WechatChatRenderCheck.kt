package io.github.kazewwk.kmeext.adapter.wechat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.tencent.mm.ui.widget.MMNeat7extView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.ceil
import kotlin.math.floor

internal object WechatChatRenderCheck {
    fun bubbles(scene: Wechat3220Scene, decor: View, checkContrast: Boolean) {
        var peerPadding = false
        for ((row, self) in scene.messages) {
            val labels = row.tree().filter { it is MMNeat7extView || it is TextView }.toList()
            val quote = labels.firstOrNull { it.id == 0x7f0a12c4 }
            val content = labels.firstOrNull { it.background is WechatBubbleSurface }
            if (quote != null && content != null) {
                val surface = content.background as WechatBubbleSurface
                if (surface.bounds.isEmpty) surface.setBounds(0, 0, content.width, content.height)
                val area = surface.visibleBounds
                if (area.isEmpty) continue
                val rowPixels = Bitmap.createBitmap(content.width, 1, Bitmap.Config.ARGB_8888)
                val edge = try {
                    val canvas = Canvas(rowPixels)
                    canvas.translate(0f, -area.centerY().toFloat())
                    surface.draw(canvas)
                    if (self) (rowPixels.width - 1 downTo 0).first { Color.alpha(rowPixels.getPixel(it, 0)) >= 128 } + 1
                    else (0 until rowPixels.width).first { Color.alpha(rowPixels.getPixel(it, 0)) >= 128 }
                } finally {
                    rowPixels.recycle()
                }
                val expected = windowPosition(content)[0] + edge
                val actual = windowPosition(quote)[0] + if (self) quote.width else 0
                assertTrue("Quote edge differs from the visible patch: expected $expected, got $actual",
                    kotlin.math.abs(expected - actual) <= scene.dp(1))
            }
            for (label in labels) {
                val bubble = generateSequence(label) { it.parent as? View }
                    .firstOrNull { it.background is WechatBubbleSurface }
                    ?: label.takeIf { it.id == 0x7f0a12c4 && it.background != null } ?: continue
                val surface = bubble.background as? WechatBubbleSurface
                val text = label.textLayout() ?: error("Message text was not measured")
                val labelAt = windowPosition(label)
                val bubbleAt = windowPosition(bubble)
                if (surface != null && surface.bounds.isEmpty) surface.setBounds(0, 0, bubble.width, bubble.height)
                val region = surface?.visibleBounds ?: Rect(0, 0, bubble.width, bubble.height)
                val artworkPadding = Rect()
                surface?.drawable?.getPadding(artworkPadding)
                if (!self && artworkPadding == Rect(47, 67, 39, 37)) peerPadding = true
                for (line in 0 until text.lineCount) {
                    val ink = Rect(
                        floor(text.getLineLeft(line)).toInt() + label.paddingLeft,
                        text.getLineTop(line) + label.textTop(),
                        ceil(text.getLineRight(line)).toInt() + label.paddingLeft,
                        text.getLineBottom(line) + label.textTop(),
                    )
                    val labelRegion = ink.copy()
                    ink.offset(labelAt[0] - bubbleAt[0], labelAt[1] - bubbleAt[1])
                    assertTrue("Text line $line ${text.text} exceeds visible patch $region with $artworkPadding: $ink",
                        ink.left >= region.left + artworkPadding.left &&
                            ink.top >= region.top + artworkPadding.top &&
                            ink.right <= region.right - artworkPadding.right &&
                            ink.bottom <= region.bottom - artworkPadding.bottom)
                    assertTrue("The host clipped a measured line: ${text.text}",
                        labelRegion.right <= label.width && labelRegion.bottom <= label.height)
                }
                assertEquals(text.text.length, text.getLineEnd(text.lineCount - 1))
            }
        }
        assertTrue("The original Miku peer padding was not used", peerPadding)
        if (checkContrast) {
            val labels = scene.messages.flatMap { (row, _) ->
                row.tree().filter { it is MMNeat7extView || it is TextView }.toList()
            }
            verifyPaintedContrast(decor, labels.filter { label ->
                val clip = Rect()
                label.getLocalVisibleRect(clip) && clip.contains(0, 0, label.width, label.height)
            })
        }
    }

    fun title(scene: Wechat3220Scene, decor: View) {
        val controls = scene.title.tree().filter {
            it is TextView && it.text.isNotBlank() || it is ImageView && it.contentDescription in setOf("Back", "Chat info")
        }.toList()
        assertEquals(3, controls.size)
        verifyPaintedContrast(decor, controls)
    }

    fun notices(decor: View, labels: List<TextView>) =
        verifyPaintedContrast(decor, labels)

    fun navigationIcon(decor: View, view: ImageView) =
        verifyPaintedContrast(decor, listOf(view), minimum = 3.0)

    fun darkWallpaper(decor: View) {
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        try {
            decor.draw(Canvas(bitmap))
            for (band in 0 until 5) {
                var bright = 0
                var count = 0
                for (y in bitmap.height * band / 5 until bitmap.height * (band + 1) / 5 step 4) {
                    for (x in 0 until bitmap.width step 4) {
                        if (ColorUtils.calculateLuminance(bitmap.getPixel(x, y)) > .66) bright++
                        count++
                    }
                }
                println("Dark wallpaper band $band: $bright bright pixels of $count samples")
                assertTrue("Large pale region in dark wallpaper band $band: $bright of $count samples", bright < count * .02)
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun verifyPaintedContrast(decor: View, targets: List<View>, minimum: Double = 4.5) {
        val withInk = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val withoutInk = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val restores = mutableListOf<() -> Unit>()
        try {
            decor.draw(Canvas(withInk))
            for (target in targets) when (target) {
                is MMNeat7extView -> {
                    target.hideInk = true
                    restores += { target.hideInk = false }
                }
                is TextView -> {
                    val colors = target.textColors
                    target.setTextColor(Color.TRANSPARENT)
                    restores += { target.setTextColor(colors) }
                }
                is ImageView -> {
                    val alpha = target.alpha
                    target.alpha = 0f
                    restores += { target.alpha = alpha }
                }
            }
            decor.draw(Canvas(withoutInk))
            restores.forEach { it() }
            restores.clear()
            for (target in targets) {
                val p = windowPosition(target)
                val limits = RectF(0f, 0f, target.width.toFloat(), target.height.toFloat())
                if (target is ImageView && target.drawable?.bounds?.isEmpty == false) {
                    limits.set(target.drawable.bounds)
                    target.imageMatrix.mapRect(limits)
                }
                val ink = when (target) {
                    is TextView -> target.currentTextColor
                    is MMNeat7extView -> target.getCurrentTextColor()
                    else -> null
                }
                val label = target.textLayout()?.text ?: target.contentDescription
                val strokes = mutableMapOf<Int, MutableList<Int>>()
                for (y in (p[1] + floor(limits.top).toInt()).coerceAtLeast(0) until
                    (p[1] + ceil(limits.bottom).toInt()).coerceAtMost(decor.height)) {
                    for (x in (p[0] + floor(limits.left).toInt()).coerceAtLeast(0) until
                        (p[0] + ceil(limits.right).toInt()).coerceAtMost(decor.width)) {
                        val color = withInk.getPixel(x, y)
                        val behind = withoutInk.getPixel(x, y)
                        if (colorDistance(color, behind) > 36 && (ink == null || colorDistance(ink, color) <= 3)) {
                            strokes.getOrPut(color, ::mutableListOf).add(behind)
                        }
                    }
                }
                val solid = strokes.maxByOrNull { it.value.size } ?: error("No solid strokes drawn for $label")
                val ratio = solid.value.minOf { ColorUtils.calculateContrast(solid.key, it) }
                println("$label rendered at $ratio:1 (required $minimum:1)")
                assertTrue("$label rendered at $ratio:1 (required $minimum:1)", ratio >= minimum)
            }
        } finally {
            restores.forEach { it() }
            withInk.recycle()
            withoutInk.recycle()
        }
    }

    private fun View.textLayout(): android.text.Layout? = when (this) {
        is MMNeat7extView -> lines
        is TextView -> layout
        else -> null
    }

    private fun View.textTop(): Int = if (this is TextView) totalPaddingTop else paddingTop
    private fun windowPosition(view: View) = IntArray(2).also(view::getLocationInWindow)
    private fun Rect.copy() = Rect(this)
    private fun colorDistance(a: Int, b: Int) = maxOf(
        kotlin.math.abs(Color.red(a) - Color.red(b)),
        kotlin.math.abs(Color.green(a) - Color.green(b)),
        kotlin.math.abs(Color.blue(a) - Color.blue(b)),
    )
}
