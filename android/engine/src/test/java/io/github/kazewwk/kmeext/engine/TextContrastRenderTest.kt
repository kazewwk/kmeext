package io.github.kazewwk.kmeext.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.render.RenderAssets
import io.github.kazewwk.kmeext.render.asset.DirectoryAssetSource
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class TextContrastRenderTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun wechatPeerBubble() = sample("wechat-bubble-sakura-light", "#FFFFFF", "#FFF0F4", "Meet at the station?", 16f, 44)
    @Test fun wechatDarkTitle() = sample("wechat-title-miku-dark", "#202124", "#111111", "Weekend plans", 17f, 56)
    @Test fun qqGlassTitle() = sample("qq-glass-title-miku-light", "#F5F2F9", "#F3EAF3", "Weekend plans", 17f, 56)
    @Test fun managerSnackbar() = sample("import-snackbar-manager-light", "#E7E4E9", "#DBD8DF", "Theme imported", 14f, 48)
    @Test fun wechatFileSize() = sample("wechat-file-rrine-dark", "#434656", "#252A36", "2.4 MB", 13f, 48)

    @Test fun fontSizeAndAlphaFallback() {
        val app = RuntimeEnvironment.getApplication()
        val styles = VisualStyles(RenderAssets(app, DirectoryAssetSource(temp.root)), SpecMapper(), { null }) { throw it }
        val midGray = Color.rgb(142, 142, 142)
        val themed = StateValue(ThemeColor(midGray))
        val label = TextView(app).apply {
            setBackgroundColor(Color.WHITE)
            textSize = 18f
        }
        styles.text(label, themed)
        assertTrue(label.currentTextColor == midGray)
        styles.restore(label)
        label.textSize = 14f
        label.typeface = Typeface.DEFAULT_BOLD
        styles.text(label, themed)
        assertTrue(label.currentTextColor == midGray)
        styles.restore(label)
        label.typeface = Typeface.DEFAULT
        styles.text(label, themed)
        assertTrue(contrast(label.currentTextColor, Color.WHITE) >= 4.5)
        styles.restore(label)
        val native = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(Color.RED, Color.BLUE),
        )
        label.setTextColor(native)
        styles.text(label, StateValue(ThemeColor(0x10ff0000)))
        assertTrue(label.textColors.defaultColor == Color.BLUE)
        assertTrue(label.textColors.getColorForState(intArrayOf(android.R.attr.state_pressed), 0) == Color.RED)
    }

    @Test fun imageIsSampledBehindTheLabelRatherThanAcrossTheWholeDrawable() {
        val app = RuntimeEnvironment.getApplication()
        val bitmap = Bitmap.createBitmap(440, 60, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            Canvas(this).drawRect(0f, 0f, 170f, 60f, android.graphics.Paint().apply { color = Color.BLACK })
        }
        try {
            val row = FrameLayout(app).apply {
                background = android.graphics.drawable.BitmapDrawable(resources, bitmap)
            }
            val styled = TextView(app).apply { text = "Text"; textSize = 14f; gravity = Gravity.CENTER_VERTICAL }
            row.addView(styled, FrameLayout.LayoutParams(120, 60))
            row.measure(View.MeasureSpec.makeMeasureSpec(440, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(60, View.MeasureSpec.EXACTLY))
            row.layout(0, 0, 440, 60)
            val styles = VisualStyles(RenderAssets(app, DirectoryAssetSource(temp.root)), SpecMapper(), { null }) { throw it }
            styles.text(styled, StateValue(ThemeColor(Color.WHITE)))
            assertTrue(styled.currentTextColor == Color.WHITE)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun paintedChatBackdropSitsAboveItsParentsOpaqueFill() {
        val app = RuntimeEnvironment.getApplication()
        val parent = FrameLayout(app).apply { setBackgroundColor(Color.WHITE) }
        val painted = View(app).apply { setBackgroundColor(Color.BLACK) }
        val label = TextView(app).apply {
            text = "群消息"
            textSize = 14f
            gravity = Gravity.CENTER_VERTICAL
        }
        parent.addView(painted, FrameLayout.LayoutParams(-1, -1))
        parent.addView(label, FrameLayout.LayoutParams(180, 72))
        parent.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(170, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, 360, 170)
        val sample = TextContrast({ null }) { painted }
        val ink = sample.color(label, Color.BLACK, Color.BLACK)
        assertTrue(contrast(ink, Color.BLACK) >= 4.5)
    }

    @Test fun qqChatTextCorrectsHueAndReleasesItsTextureShadow() {
        Robolectric.buildActivity(android.app.Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            var textured = false
            val underlay = object : View(activity) {
                private val split = android.graphics.Paint()
                override fun onDraw(canvas: Canvas) {
                    canvas.drawColor(Color.WHITE)
                    if (textured) canvas.drawRect(0f, 0f, 85f, height.toFloat(), split)
                }
            }
            val parent = FrameLayout(activity)
            activity.setContentView(parent)
            val native = Color.rgb(12, 80, 140)
            val label = TextView(activity).apply {
                textSize = 16f
                text = "Kmeer chat"
                setTextColor(native)
            }
            parent.addView(underlay, FrameLayout.LayoutParams(-1, -1))
            parent.addView(label, FrameLayout.LayoutParams(-1, -1))
            parent.measure(View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY))
            parent.layout(0, 0, 420, 120)
            val styles = VisualStyles(RenderAssets(activity, DirectoryAssetSource(temp.root)), SpecMapper(), { null }) { throw it }
            styles.paintedBackdrop = { underlay }
            val requested = StateValue(ThemeColor(0xfff57882.toInt()))
            styles.kmeerText(label, requested, hint = false)
            assertTrue(contrast(label.currentTextColor, Color.WHITE) >= 4.5)
            assertTrue(Color.red(label.currentTextColor) > Color.blue(label.currentTextColor))
            assertEquals(0f, label.shadowRadius)
            textured = true
            styles.kmeerText(label, requested, hint = false)
            val density = label.resources.displayMetrics.density
            assertEquals(2f * density, label.shadowRadius)
            assertEquals(density, label.shadowDy)
            assertEquals(0x66, Color.alpha(label.shadowColor))
            styles.restore(label)
            assertEquals(0f, label.shadowRadius)
            assertEquals(native, label.currentTextColor)
        }
    }

    private fun sample(name: String, fg: String, bg: String, label: String, size: Float, heightDp: Int) {
        val foreground = Color.parseColor(fg)
        val background = Color.parseColor(bg)
        val app = RuntimeEnvironment.getApplication()
        val density = app.resources.displayMetrics.density.toInt()
        val surface = FrameLayout(app).apply { setBackgroundColor(background) }
        val text = TextView(app).apply {
            this.text = label
            textSize = size
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16 * density, 0, 16 * density, 0)
            setTextColor(if (luminance(background) < .18) Color.WHITE else Color.BLACK)
        }
        surface.addView(text, FrameLayout.LayoutParams(-1, -1))
        val width = 310 * density
        val height = heightDp * density
        surface.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        surface.layout(0, 0, width, height)
        val styles = VisualStyles(RenderAssets(app, DirectoryAssetSource(temp.root)), SpecMapper(), { null }) { throw it }
        styles.text(text, StateValue(ThemeColor(foreground)))
        val phase = System.getenv("KMEEXT_STYLE_SHOT_PHASE") ?: "after"
        val score = contrast(text.currentTextColor, background)
        assertTrue("$name ratio: $score", if (phase == "before") score < 4.5 else score >= 4.5)
        System.getenv("KMEEXT_STYLE_SHOTS")?.let { directory ->
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            surface.draw(Canvas(bitmap))
            File(directory, "$name-$phase.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    private fun contrast(a: Int, b: Int): Double {
        val values = listOf(luminance(a), luminance(b)).sorted()
        return (values[1] + .05) / (values[0] + .05)
    }

    private fun luminance(color: Int): Double {
        fun channel(value: Int): Double {
            val c = value / 255.0
            return if (c <= .04045) c / 12.92 else ((c + .055) / 1.055).pow(2.4)
        }
        return .2126 * channel(Color.red(color)) + .7152 * channel(Color.green(color)) + .0722 * channel(Color.blue(color))
    }
}
