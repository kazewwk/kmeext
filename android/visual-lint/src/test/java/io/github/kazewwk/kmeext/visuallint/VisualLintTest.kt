package io.github.kazewwk.kmeext.visuallint

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Shader
import android.os.Looper
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import io.github.kazewwk.kmeext.render.BackgroundLayerView
import io.github.kazewwk.kmeext.render.BackgroundSpec
import io.github.kazewwk.kmeext.render.BlurMode
import io.github.kazewwk.kmeext.render.KmeerAuthorBubblePatch
import io.github.kazewwk.kmeext.render.ListFadeGeometry
import io.github.kazewwk.kmeext.render.RenderAssets
import io.github.kazewwk.kmeext.render.RenderConditions
import io.github.kazewwk.kmeext.render.RenderSettings
import io.github.kazewwk.kmeext.render.decideRenderBudget
import io.github.kazewwk.kmeext.render.RenderThreads
import io.github.kazewwk.kmeext.render.ScaleMode
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.asset.DirectoryAssetSource
import io.github.kazewwk.kmeext.render.NinePatchFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule as JUnitRule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 35], qualifiers = "mdpi", shadows = [VisualNinePatchShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualLintTest {
    @get:JUnitRule val temp = TemporaryFolder()

    private val context get() = RuntimeEnvironment.getApplication()
    private fun root(color: Int = Color.WHITE) = FrameLayout(context).apply { setBackgroundColor(color) }
    private fun box(color: Int) = View(context).apply { setBackgroundColor(color) }

    private fun label(value: String, color: Int = Color.BLACK) = TextView(context).apply {
        text = value
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(color)
    }

    private fun FrameLayout.place(view: View, x: Int, y: Int, width: Int, height: Int) {
        addView(view, FrameLayout.LayoutParams(width, height).apply { leftMargin = x; topMargin = y })
    }

    private fun inspect(scene: VisualScene, original: Map<String, NativeControl> = emptyMap()): Frame {
        val root = scene.root
        root.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 200, 200)
        val bitmap = screenshot(root)
        return try { VisualLint(scene, bitmap, original).inspect() } finally { bitmap.recycle() }
    }

    private fun Frame.expect(rule: Rule, failure: Boolean) =
        assertEquals(findings.joinToString("\n"), failure, findings.any { it.rule == rule })

    @Test fun v1UsesCompositedGlyphAndBackgroundPixels() {
        for ((color, bad) in listOf(Color.BLACK to false, Color.WHITE to true)) {
            val root = root()
            root.place(label("Read me", color), 12, 12, 110, 36)
            inspect(VisualScene(root)).expect(Rule.V1, bad)
        }
    }

    @Test fun v1RequiresHalfOfTheActualGlyphHeight() {
        val root = root()
        val viewport = FrameLayout(context)
        val text = label("H", Color.LTGRAY).apply { textSize = 28f }
        root.place(viewport, 0, 0, 160, 130)
        viewport.place(text, 0, 8, 120, 110)
        val scene = VisualScene(root, viewport = viewport)
        val glyph = inspect(scene).findings.single { it.rule == Rule.V1 }.box
        viewport.clipBounds = Rect(0, 0, 160, glyph.top + (glyph.height() + 1) / 2)
        inspect(scene).expect(Rule.V1, true)
        viewport.clipBounds = Rect(0, 0, 160, glyph.top + 3)
        inspect(scene).expect(Rule.V1, false)
    }

    @Test fun v1MeasuresGlyphsThroughTransparentPartsOfFixedControls() {
        val root = root()
        root.place(label("H", Color.LTGRAY).apply { textSize = 28f }, 0, 8, 120, 110)
        val glyph = inspect(VisualScene(root)).findings.single { it.rule == Rule.V1 }.box
        val control = root(Color.TRANSPARENT)
        val opaque = box(Color.WHITE)
        control.place(opaque, glyph.left, glyph.top + 3, glyph.width(), glyph.height() - 3)
        root.place(control, 0, 0, 140, 150)
        val scene = VisualScene(root, controls = listOf(Control(control, "floating button")))
        inspect(scene).expect(Rule.V1, false)
        opaque.setBackgroundColor(0x55ffffff)
        inspect(scene).expect(Rule.V1, true)
    }

    @Test fun v1KeepsMonochromeInkInAnEmojiMixedLine() {
        val root = root()
        val text = label("Ink 🙂💛🌻😀🙂👋", Color.BLACK)
        root.place(text, 10, 12, 180, 40)
        val scene = VisualScene(root)
        val readable = inspect(scene)
        readable.expect(Rule.V1, false)
        val run = text.hostText(text.layout)
        val masks = textMasks(run, ViewGeometry(root))
        assertTrue("the color emoji must paint visible glyphs", masks.contrastInk.ink().right < masks.glyph.ink().right)
        val outside = textBackdrop(root, listOf(run))
        assertTrue(checkNotNull(contrastOnBackdrop(readable.pixels, outside, masks.glyph, masks.glyph.bounds)) < 4.5)

        text.setTextColor(0xffcccccc.toInt())
        inspect(scene).expect(Rule.V1, true)
        text.text = "♥︎"
        inspect(scene).expect(Rule.V1, true)
    }

    @Test fun v1UsesTheBackgroundUnderTheStrokeOnPatternedSurfaces() {
        val root = root(Color.BLACK)
        val text = label("IIII").apply { textSize = 28f }
        root.place(text, 16, 24, 140, 70)
        val scene = VisualScene(root)
        inspect(scene).expect(Rule.V1, true)
        val glyph = textMask(text.hostText(text.layout), ViewGeometry(root))
        val backdrop = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
            for (y in glyph.bounds.top until glyph.bounds.bottom) for (x in glyph.bounds.left until glyph.bounds.right) {
                if (glyph.alpha(x, y) > 0) setPixel(x, y, Color.WHITE)
            }
        }
        root.background = android.graphics.drawable.BitmapDrawable(root.resources, backdrop)
        val readable = inspect(scene)
        readable.expect(Rule.V1, false)
        val threshold = 3.0  // This fixture uses 28sp text.
        val oldSample = checkNotNull(localContrast(readable.pixels, glyph, glyph.ink()))
        assertTrue("neighbouring pixels give a false alarm: $oldSample", oldSample < threshold)
        System.getenv("KMEEXT_VISUAL_LINT_REPRO")?.let { output ->
            val file = java.io.File(output, "v1-before.png")
            val issue = Finding(Rule.V1, "patterned text fixture", glyph.ink(), "${number(oldSample)}:1 < $threshold:1")
            RedlinePng.write(readable.pixels, listOf(issue), file)
            java.io.File(output, "v1-measurements.tsv").writeText(
                "${issue.measured}\t${readable.measurements.single { it.rule == Rule.V1 }.measured}\n"
            )
        }
        text.setTextColor(Color.WHITE)
        inspect(scene).expect(Rule.V1, true)
    }

    @Test fun v1UsesThePaintedHaloAndReportsTheOutsideContrast() {
        val root = root(Color.BLACK)
        val text = label("██").apply { textSize = 28f }
        root.place(text, 8, 12, 150, 54)
        inspect(VisualScene(root)).expect(Rule.V1, true)
        text.setShadowLayer(2f, 0f, 1f, 0x66ffffff)
        val weak = inspect(VisualScene(root))
        weak.expect(Rule.V1, true)
        assertEquals(1.0, checkNotNull(weak.shadowContrast.single().outside), .01)
        root.setBackgroundColor(0xff555555.toInt())
        val frame = inspect(VisualScene(root))
        val sample = frame.shadowContrast.single()
        assertTrue("expected readable painted halo: $sample", checkNotNull(sample.halo) >= sample.threshold)
        assertTrue("expected weaker outside contrast: $sample", checkNotNull(sample.outside) < sample.threshold)
        frame.expect(Rule.V1, false)
        assertEquals(2f, text.shadowRadius)

        val output = temp.newFolder()
        val report = VisualReport(output)
        val key = SceneKey("test", "halo", "fixture", false, "first")
        report.write(key, frame)
        val json = org.json.JSONObject(output.resolve(".collab/visual-lint/test/${key.name}.json").readText())
        val recorded = json.getJSONArray("shadowContrast").getJSONObject(0)
        assertEquals(checkNotNull(sample.halo), recorded.getDouble("halo"), 0.0)
        assertEquals(checkNotNull(sample.outside), recorded.getDouble("outside"), 0.0)
    }

    @Test fun v1IgnoresTextUnderTheNativeComposer() {
        val root = root()
        val viewport = root(Color.WHITE)
        val composer = box(Color.WHITE)
        root.place(viewport, 0, 0, 200, 200)
        viewport.place(label("Visible"), 10, 10, 100, 36)
        viewport.place(label("Scrolled below the composer"), 10, 145, 180, 45)
        root.place(composer, 0, 130, 200, 70)
        inspect(VisualScene(root, viewport = viewport, chrome = setOf(composer),
            bubbles = listOf(Bubble(root, viewport, emptyList(), false)))).expect(Rule.V1, false)
    }

    @Test fun v1MeasuresActiveTextWithTheModalOpenAndBackgroundTextAfterClosing() {
        val root = root()
        val background = label("Underlying", 0xffdddddd.toInt())
        val panel = root(0xeeffffff.toInt())
        val action = label("Modal action", 0xffdddddd.toInt())
        root.place(background, 10, 10, 120, 40)
        root.place(panel, 0, 0, 200, 200)
        panel.place(action, 10, 90, 120, 40)
        val scene = VisualScene(root, occluders = setOf(panel))
        val open = inspect(scene).findings.single { it.rule == Rule.V1 }
        assertEquals(action.path(), open.element)

        panel.visibility = View.GONE
        val closed = inspect(scene).findings.single { it.rule == Rule.V1 }
        assertEquals(background.path(), closed.element)
    }

    @Test fun v2MeasuresOperationIcon() {
        for ((color, bad) in listOf(Color.BLACK to false, Color.WHITE to true)) {
            val root = root()
            val icon = object : android.widget.ImageView(context) {
                init {
                    setImageDrawable(ColorDrawable(Color.RED))
                    isClickable = true
                }

                override fun onDraw(canvas: android.graphics.Canvas) {
                    val paint = android.graphics.Paint().apply { this.color = color }
                    canvas.drawRect(10f, 10f, 22f, 22f, paint)
                }
            }
            root.place(icon, 16, 16, 32, 32)
            inspect(VisualScene(root, controls = listOf(Control(icon, "return", icon, operationIcon = true)))).expect(Rule.V2, bad)
        }
    }

    @Test fun v2IgnoresTheGroupAssistantMarkerButChecksTheBackIcon() {
        val root = root(Color.WHITE)
        val marker = android.widget.ImageView(context).apply {
            setImageDrawable(ColorDrawable(0xffffe1ec.toInt()))
            isClickable = true
        }
        root.place(marker, 8, 20, 6, 42)
        val control = Control(marker, "group-assistant marker", marker)
        val scene = VisualScene(root, controls = listOf(control))
        val decorative = inspect(scene)
        decorative.expect(Rule.V2, false)
        assertFalse(decorative.measurements.any { it.rule == Rule.V2 })
        inspect(scene.copy(controls = listOf(control.copy(role = "return", operationIcon = true)))).expect(Rule.V2, true)
    }

    @Test fun lowContrastNativeChromeFailsWhileAuthorArtworkKeepsItsPalette() {
        val root = root(Color.WHITE)
        val icon = android.widget.ImageView(context).apply { isClickable = true }
        root.place(icon, 50, 40, 46, 46)
        val scene = VisualScene(root,
            controls = listOf(Control(icon, "return", icon, operationIcon = true)),
            iconGroups = listOf(IconGroup("chrome", listOf(icon))))
        val native = Bitmap.createBitmap(46, 46, Bitmap.Config.ARGB_8888)
        for (y in 8..37) for (x in 19..26) native.setPixel(x, y, 0xffdddddd.toInt())
        icon.setImageDrawable(android.graphics.drawable.BitmapDrawable(root.resources, native))
        inspect(scene).expect(Rule.V2, true)

        val bits = Bitmap.createBitmap(46, 46, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xffd9efd9.toInt())
            for (y in 8..37) for (x in 15..26) setPixel(x, y, Color.WHITE)
        }
        val art = android.graphics.drawable.BitmapDrawable(root.resources, bits)
        icon.setImageDrawable(io.github.kazewwk.kmeext.render.ArtworkDrawable(art))
        val original = inspect(scene)
        original.expect(Rule.V2, false)
        original.expect(Rule.V18, false)
        assertFalse(original.measurements.any { it.rule == Rule.V2 })
        art.setTint(0xff254b32.toInt())
        inspect(scene).apply {
            expect(Rule.V2, false)
            expect(Rule.V18, true)
        }
    }

    @Test fun v2MeasuresTheMarkInsideAFilledIcon() {
        val root = root(Color.BLACK)
        val icon = android.widget.ImageView(context)
        root.place(icon, 12, 12, 130, 130)
        val scene = VisualScene(root, controls = listOf(Control(icon, "add", icon, operationIcon = true)))
        for ((mark, bad) in listOf(Color.BLACK to false, 0xffdddddd.toInt() to true)) {
            val source = Bitmap.createBitmap(130, 130, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.WHITE)
                setPixels(IntArray(15 * 60) { mark }, 0, 15, 56, 35, 15, 60)
            }
            icon.setImageDrawable(android.graphics.drawable.BitmapDrawable(root.resources, source))
            val frame = inspect(scene)
            frame.expect(Rule.V2, bad)
            assertTrue(frame.measurements.single { it.rule == Rule.V2 }.measured.contains("icon plate"))
        }
    }

    @Test fun v3UsesRealTypefaceAndRejectsMojibake() {
        val font = java.io.File.createTempFile("visual-lint-", ".ttf", context.cacheDir)
        val face = try {
            checkNotNull(PressureContent::class.java.getResourceAsStream("/visual-lint/latin-only.ttf")).use { source ->
                font.outputStream().use { source.copyTo(it) }
            }
            checkNotNull(android.graphics.Typeface.Builder(font).build())
        } finally {
            font.delete()
        }
        for ((text, bad) in listOf("A 中文 😀" to false, "Broken \uFFFD" to true,
            "Missing " + String(Character.toChars(0x10ffff)) to true, "锟斤拷" to true, "bad\u0001" to true)) {
            val root = root()
            root.place(label(text).apply { typeface = face }, 10, 10, 160, 52)
            inspect(VisualScene(root)).expect(Rule.V3, bad)
        }
    }

    @Test fun v4FindsTextOutsideBubbleAndUnexpectedEllipsis() {
        for ((x, bad) in listOf(8 to false, 72 to true)) {
            val root = root()
            val bubble = root(Color.LTGRAY)
            val text = label("Text")
            root.place(bubble, 12, 12, 100, 52)
            bubble.place(text, x, 8, 82, 36)
            inspect(VisualScene(root, bubbles = listOf(Bubble(root, bubble, listOf(text), false)))).expect(Rule.V4, bad)
        }
        val root = root()
        val title = label("A long title that ellipsizes").apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        root.place(title, 12, 12, 100, 36)
        inspect(VisualScene(root)).expect(Rule.V4, true)
        inspect(VisualScene(root, ellipsisAllowed = setOf(title))).expect(Rule.V4, false)
    }

    @Test fun v4AllowsWhitespaceConsumedByAWordWrap() {
        val root = root()
        val content = PressureContent.longMessage
        val width = 720
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f }
        val layout = android.text.StaticLayout.Builder.obtain(content, 0, content.length, paint, width)
            .setIncludePad(false).setUseLineSpacingFromFallbacks(true).build()
        val text = object : View(context) {
            override fun onDraw(canvas: android.graphics.Canvas) = layout.draw(canvas)
        }
        root.place(text, 0, 0, width, layout.height)
        val frame = inspect(VisualScene(root, hostText = { listOf(HostText(text, layout, 0, 0)) }))
        val widest = (0 until layout.lineCount).maxOf(layout::getLineWidth)
        assertTrue("$width px available, full line width $widest", widest > width + 1)
        frame.expect(Rule.V4, false)
    }

    @Test fun w5FallbackMetricsExposeClippedLastLineAfterPadding() {
        val content = "Latin 😀中文\nLatin 😀中文\nLatin 😀中文"
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 25f
            typeface = android.graphics.Typeface.create("sans-serif-condensed", 0)
        }
        fun layout(fallback: Boolean) = android.text.StaticLayout.Builder.obtain(content, 0, content.length, paint, 155)
            .setIncludePad(false).setUseLineSpacingFromFallbacks(fallback).build()
        val small = layout(false)
        val complete = layout(true)
        assertTrue("Fallback font must increase the specimen's line height", complete.height > small.height)
        for ((actual, clipped) in listOf(small to true, complete to false)) {
            val root = root()
            val text = View(context).apply { setPadding(8, 7, 8, 7) }
            root.place(text, 0, 0, 171, actual.height + 14)
            inspect(VisualScene(root, hostText = { listOf(HostText(text, actual, 8, 7)) })).expect(Rule.V4, clipped)
        }
    }

    @Test fun w9AndMarisaMeasureClearanceFromFirstVisibleBorder() {
        for ((offset, framed, bad) in listOf(Triple(1, false, true), Triple(12, true, true), Triple(32, true, false))) {
            val root = root()
            val bubble = root()
            val fill = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.WHITE)
                if (framed) setStroke(8, Color.BLACK)
            }
            val skin = if (framed) {
                // A framed author patch supplies an outer body mask and an independent artwork border.
                val drawable = android.graphics.drawable.Drawable::class.java
                Class.forName("io.github.kazewwk.kmeext.render.AuthoredBubblePatch")
                    .getConstructor(drawable, drawable, drawable, Rect::class.java, drawable)
                    .newInstance(fill, null, ColorDrawable(Color.WHITE), null, null) as android.graphics.drawable.Drawable
            } else fill
            bubble.background = io.github.kazewwk.kmeext.render.KmeerBubbleDrawable(skin, 1f,
                io.github.kazewwk.kmeext.render.Insets())
            val text = label("富").apply { gravity = Gravity.TOP or Gravity.LEFT }
            root.place(bubble, 10, 10, 120, 65)
            bubble.place(text, offset, offset / 2, 34, 25)
            inspect(VisualScene(root, bubbles = listOf(Bubble(root, bubble, listOf(text), false)))).expect(Rule.V8c, bad)
        }
    }

    @Test fun w5AndN7bCatchMixedEntryStylesAndRecoloredAuthorIcons() {
        val scene = root()
        val author = android.widget.ImageView(context)
        val sibling = android.widget.ImageView(context)
        val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
            for (y in 20 until 40) for (x in 0 until 40) setPixel(x, y, Color.GREEN)
        }
        fun picture() = android.graphics.drawable.BitmapDrawable(context.resources, bitmap)
        val art = picture()
        author.setImageDrawable(io.github.kazewwk.kmeext.render.ArtworkDrawable(art))
        sibling.setImageDrawable(ColorDrawable(Color.GRAY))
        scene.place(author, 0, 0, 40, 40)
        scene.place(sibling, 40, 0, 40, 40)
        val entries = VisualScene(scene, iconGroups = listOf(IconGroup("search/add", listOf(author, sibling))))
        inspect(entries).expect(Rule.V13, true)
        sibling.setImageDrawable(io.github.kazewwk.kmeext.render.ArtworkDrawable(picture()))
        inspect(entries).apply { expect(Rule.V13, false); expect(Rule.V18, false) }
        art.setTint(Color.BLUE)
        inspect(entries).expect(Rule.V18, true)
        art.setTint(Color.GRAY)
        inspect(entries).expect(Rule.V18, true)
    }

    @Test fun w5AndW7SpotFlatReplacementWhereWallpaperShouldShow() {
        for (color in listOf(0xffffe176.toInt(), 0xff806042.toInt())) {
            val root = root(color)
            val wallpaper = WallpaperArea(Rect(0, 20, 200, 190))
            val scene = VisualScene(root, wallpaper = wallpaper)
            inspect(scene).expect(Rule.V14, true)
            inspect(scene.copy(wallpaper = wallpaper.copy(expected = false))).expect(Rule.V14, false)
            root.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(color, Color.BLUE))
            inspect(scene).expect(Rule.V14, false)
            root.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xffe8cbd5.toInt(), 0xfff8e3ed.toInt()))
            inspect(scene).expect(Rule.V14, false)
        }
    }

    @Test fun v14AllowsABlankImageMarginAndRejectsAnOpaqueReplacement() {
        val root = root()
        val margin = 0xffe6f3fa.toInt()
        val source = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(margin)
            setPixels(IntArray(200 * 68) { if (it % 16 < 8) Color.BLUE else Color.LTGRAY },
                0, 200, 0, 0, 200, 68)
        }
        val backdrop = android.widget.ImageView(context).apply {
            setImageDrawable(android.graphics.drawable.BitmapDrawable(root.resources, source))
        }
        val area = Rect(0, 100, 200, 196)
        root.place(backdrop, 0, 0, 200, 200)
        val scene = VisualScene(root, wallpaper = WallpaperArea(area, backdrop = backdrop))
        val authored = inspect(scene)
        authored.expect(Rule.V14, false)
        assertTrue(authored.measurements.single { it.rule == Rule.V14 }.measured.contains("100.00% of exposed samples"))
        root.place(box(margin), 0, 100, 200, 100)
        inspect(scene).expect(Rule.V14, true)
    }

    @Test fun captionBackingAndDarkGrayFailWhileAllowedSurfacesPass() {
        val root = root(0xff1b1b1b.toInt())
        val caption = label("Caption", Color.WHITE)
        root.place(caption, 50, 10, 58, 38)
        val scene = VisualScene(root, dark = true)
        caption.setBackgroundColor(0xff686868.toInt())
        inspect(scene).apply { expect(Rule.V15, true); expect(Rule.V16, true) }
        caption.background = null
        inspect(scene).apply { expect(Rule.V15, false); expect(Rule.V16, false) }
        root.setBackgroundColor(0xff393939.toInt())
        inspect(scene).expect(Rule.V16, true)
        root.setBackgroundColor(Color.BLACK)
        caption.text = "TOP"
        caption.layoutParams.width = 65
        caption.setBackgroundColor(0xff202020.toInt())
        inspect(scene).expect(Rule.V15, false)
    }

    @Test fun v15ChecksTightPaintedBackingWithinListBoundaries() {
        val root = root(Color.BLACK)
        val panel = root(0xff303030.toInt())
        val row = FrameLayout(context).apply {
            isClickable = true
            background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(Color.DKGRAY))
                addState(intArrayOf(), ColorDrawable(0xff202020.toInt()))
            }
        }
        val plate = root(Color.GRAY)
        val caption = label("Mira Chen", Color.WHITE)
        root.place(panel, 0, 0, 200, 200)
        panel.place(row, 0, 0, 200, 56)
        row.place(plate, 12, 8, 75, 32)
        plate.place(caption, 0, 0, 75, 32)
        val scene = VisualScene(root, viewport = panel, textBackingComponents = setOf(row))
        inspect(scene).expect(Rule.V15, true)
        inspect(scene.copy(textBackingComponents = setOf(row, plate))).expect(Rule.V15, false)
        plate.tag = "qq-kmeer-conversation-clock"
        inspect(scene).expect(Rule.V15, false)
        plate.tag = null
        plate.layoutParams = plate.layoutParams.apply { width = 150 }
        inspect(scene).expect(Rule.V15, false)
    }

    @Test fun lightAndDarkShapesKeepTheSameOutlineWithinOnePixel() {
        fun frame(dark: Boolean, corner: Float, x: Int): Frame {
            val root = root(if (dark) Color.BLACK else Color.WHITE)
            val card = View(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (dark) 0xff211e2b.toInt() else 0xffefe8f5.toInt())
                    cornerRadius = corner
                }
            }
            root.place(card, x, 15, 120, 60)
            return inspect(VisualScene(root, dark = dark, shapes = listOf(card)))
        }
        val day = frame(false, 14f, 9)
        assertTrue(VisualLint.compareModes(day, frame(true, 14f, 10)).isEmpty())
        assertTrue(VisualLint.compareModes(day, frame(true, 4f, 9)).any { it.rule == Rule.V17 })
        assertTrue(VisualLint.compareModes(day, frame(true, 14f, 12)).any { it.rule == Rule.V17 })
    }

    @Test fun v5RequiresNativeCenterHitAndTouchSize() {
        val root = root()
        val control = box(Color.DKGRAY).apply { isClickable = true }
        val overlayParent = root(Color.TRANSPARENT).apply { clipChildren = true }
        val overlay = box(Color.BLACK).apply { setTag(DECORATION_TAG, true) }
        root.place(control, 10, 10, 50, 50)
        root.place(overlayParent, 0, 0, 28, 60)
        overlayParent.place(overlay, 20, 20, 40, 40)
        overlayParent.elevation = 4f
        val scene = VisualScene(root, controls = listOf(Control(control, "return")))
        inspect(scene).expect(Rule.V5, false)
        inspect(scene, mapOf("return" to NativeControl(Rect(0, 0, 51, 50), true, true))).expect(Rule.V5, true)
        overlayParent.clipChildren = false
        root.clipChildren = false
        inspect(scene).expect(Rule.V5, true)
        overlayParent.visibility = View.INVISIBLE
        inspect(scene).expect(Rule.V5, false)
    }

    @Test fun v5DistinguishesUnpaintedDecorFromATouchBlocker() {
        val root = root()
        val control = box(Color.DKGRAY).apply { isClickable = true }
        val overlay = box(Color.DKGRAY).apply { setTag(DECORATION_TAG, true) }
        root.place(control, 10, 10, 50, 50)
        root.place(overlay, 10, 10, 50, 50)
        val scene = VisualScene(root, controls = listOf(Control(control, "return")))
        inspect(scene).expect(Rule.V5, false)
        overlay.setBackgroundColor(Color.BLACK)
        inspect(scene).expect(Rule.V5, true)
        overlay.setBackgroundColor(Color.TRANSPARENT)
        overlay.isClickable = true
        inspect(scene).expect(Rule.V5, true)
    }

    @Test fun v6CountsDecorationPaintOnUnreadBadge() {
        for ((x, bad) in listOf(110 to false, 20 to true)) {
            val root = root()
            val badge = label("99+").apply { setBackgroundColor(Color.LTGRAY) }
            val charm = box(Color.RED).apply { setTag(DECORATION_TAG, true); elevation = 1f }
            root.place(badge, 18, 18, 52, 42)
            root.place(charm, x, 20, 40, 40)
            inspect(VisualScene(root, protected = setOf(badge))).expect(Rule.V6, bad)
        }
    }

    @Test fun v6IsolatesFadeAndDecorationAndIgnoresFourLevelsOfRounding() {
        assertFalse(pixelsVisiblyDiffer(Color.BLACK, 0xff040404.toInt(), tolerance = 4))
        assertTrue(pixelsVisiblyDiffer(Color.BLACK, 0xff040504.toInt(), tolerance = 4))
        var fadeAlpha = 2
        val root = root()
        val list = object : FrameLayout(context) {
            override fun dispatchDraw(canvas: android.graphics.Canvas) {
                super.dispatchDraw(canvas)
                val fade = getTag(ListFadeGeometry.ENGINE_TAG) as? ListFadeGeometry ?: return
                val paint = android.graphics.Paint().apply { color = Color.argb(fadeAlpha, 255, 255, 255) }
                for (band in fade.bands(this)) canvas.drawRect(band, paint)
            }
        }.apply {
            setTag(ListFadeGeometry.ENGINE_TAG, object : ListFadeGeometry {
                override fun bands(view: View) = listOf(Rect(0, view.height - 60, view.width, view.height))
            })
        }
        root.place(list, 0, 0, 150, 80)
        val text = label("Protected")
        list.place(text, 12, 28, 110, 44)
        val charm = box(0x02ffffff).apply { setTag(DECORATION_TAG, true); elevation = 1f }
        root.place(charm, 12, 28, 110, 44)
        val scene = VisualScene(root, viewport = list, protected = setOf(text))
        inspect(scene).expect(Rule.V6, false)

        fadeAlpha = 64
        val fadeFinding = inspect(scene).findings.single { it.rule == Rule.V6 }
        assertTrue(fadeFinding.measured.startsWith("list fade overlaps"))

        fadeAlpha = 2
        charm.setBackgroundColor(Color.RED)
        val decorationFinding = inspect(scene).findings.single { it.rule == Rule.V6 }
        assertTrue(decorationFinding.measured.contains("overlap with"))
    }

    @Test fun v6AllowsAListEdgeFadeOnlyWithinOneScrollRow() {
        var height = 35
        val root = root()
        val list = object : android.widget.ScrollView(context) {
            override fun dispatchDraw(canvas: android.graphics.Canvas) {
                super.dispatchDraw(canvas)
                val fade = getTag(ListFadeGeometry.ENGINE_TAG) as? ListFadeGeometry ?: return
                val viewportHeight = this.height
                for (band in fade.bands(this)) {
                    val paint = android.graphics.Paint().apply {
                        shader = android.graphics.LinearGradient(0f, band.top.toFloat(), 0f,
                            viewportHeight.toFloat(), Color.TRANSPARENT, Color.WHITE, android.graphics.Shader.TileMode.CLAMP)
                    }
                    canvas.drawRect(band, paint)
                }
            }
        }
        list.setTag(ListFadeGeometry.ENGINE_TAG, object : ListFadeGeometry {
            override fun bands(view: View) = listOf(Rect(0, view.height - height, view.width, view.height))
        })
        root.place(list, 0, 0, 160, 120)
        val stack = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL }
        list.addView(stack, FrameLayout.LayoutParams(-1, -2))
        val rows = List(4) {
            FrameLayout(context).also { row -> stack.addView(row, android.widget.LinearLayout.LayoutParams(-1, 60)) }
        }
        val avatar = box(Color.BLUE)
        rows[1].place(avatar, 0, 23, 38, 32)
        val text = label("Edge", Color.LTGRAY)
        rows[1].place(text, 45, 26, 75, 34)
        val scene = VisualScene(root, viewport = list, protected = setOf(avatar))
        inspect(scene).apply { expect(Rule.V1, false); expect(Rule.V6, false) }

        height = 61
        inspect(scene).expect(Rule.V6, true)
        height = 35
        val floating = box(0x77770000)
        root.place(floating, 4, 92, 30, 24)
        val withFloating = scene.copy(controls = listOf(Control(floating, "floating button")))
        inspect(withFloating).expect(Rule.V6, false)
        floating.translationZ = -1f
        inspect(withFloating).expect(Rule.V6, true)
        root.removeView(floating)
        val footer = box(0x55770000)
        root.place(footer, 0, 105, 160, 40)
        inspect(scene.copy(chrome = setOf(footer))).expect(Rule.V6, true)
    }

    @Test fun v7RejectsOneAvatarThreeDpLeft() {
        for ((offset, bad) in listOf(0 to false, 3 to true)) {
            val root = root()
            val columns = (0..2).map { i ->
                val avatar = box(Color.BLUE)
                root.place(avatar, 24 - if (i == 1) offset else 0, 10 + i * 50, 34, 34)
                Column("conversations", "avatar", avatar)
            }
            inspect(VisualScene(root, columns = columns)).expect(Rule.V7, bad)
        }
    }

    @Test fun v8RejectsFourDpMirrorDifference() {
        for ((offset, bad) in listOf(0 to false, 4 to true)) {
            val root = root()
            val bubbles = listOf(false, true).mapIndexed { index, self ->
                val row = root(Color.TRANSPARENT)
                val bubble = root(Color.LTGRAY)
                val text = label("Hello")
                root.place(row, 0, index * 60, 200, 60)
                row.place(bubble, if (self) 86 - offset else 14, 6, 100, 46)
                bubble.place(text, 10, 6, 80, 34)
                Bubble(row, bubble, listOf(text), self)
            }
            inspect(VisualScene(root, bubbles = bubbles)).expect(Rule.V8, bad)
        }
    }

    private fun authoredBubble(sticker: Boolean = false) = root(Color.TRANSPARENT).apply {
        val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.LTGRAY)
            if (sticker) setPixels(IntArray(12 * 12) { Color.RED }, 0, 12, 0, 0, 12, 12)
        }
        background = KmeerAuthorBubblePatch(checkNotNull(NinePatchFactory.create(bitmap,
            autoNinePatch = true, insets = Rect(12, 12, 12, 12))))
    }

    @Test fun v8AuthorInsetsDeferToReferenceEdges() {
        val root = root()
        val bubble = authoredBubble()
        val text = label("偏")
        root.place(bubble, 14, 6, 100, 46)
        bubble.place(text, 0, 0, 48, 24)
        val original = Bubble(root, bubble, listOf(text), self = false)
        inspect(VisualScene(root, bubbles = listOf(original.copy(reference = Rect(16, 6, 114, 52))))).expect(Rule.V8, false)
        inspect(VisualScene(root, bubbles = listOf(original.copy(reference = Rect(17, 6, 114, 52))))).expect(Rule.V8, true)
        inspect(VisualScene(root, bubbles = listOf(original))).expect(Rule.V8, false)
        bubble.background = ColorDrawable(Color.LTGRAY)
        inspect(VisualScene(root, bubbles = listOf(original))).expect(Rule.V8, true)
    }

    @Test fun v8bRejectsCornerStickerOverGlyphsOnly() {
        for ((left, bad) in listOf(0 to true, 28 to false)) {
            val root = root()
            val bubble = authoredBubble(sticker = true)
            val text = label("I")
            root.place(bubble, 14, 6, 100, 46)
            bubble.setPadding(0, 0, 0, 0)
            bubble.place(text, left, 0, 12, 18)
            val entry = Bubble(root, bubble, listOf(text), self = false)
            inspect(VisualScene(root, bubbles = listOf(entry))).expect(Rule.V8b, bad)
        }
    }

    @Test fun v9ScansFullWidthLightnessAndAllowsDesignedDivider() {
        for ((color, bad) in listOf(0xffeeeeee.toInt() to false, Color.BLACK to true)) {
            val root = root()
            val above = box(Color.WHITE)
            val below = box(color)
            root.place(above, 0, 0, 200, 80)
            root.place(below, 0, 80, 200, 120)
            inspect(VisualScene(root, seams = listOf(Seam(above, below)))).expect(Rule.V9, bad)
            inspect(VisualScene(root, seams = listOf(Seam(above, below, designedDivider = true)))).expect(Rule.V9, false)
        }
    }

    @Test fun v10FindsTwoDpMovementAndDarkLightPatch() {
        fun frame(dark: Boolean, x: Int, backdrop: Int): Frame {
            val root = root(backdrop)
            root.place(label("Status", Color.LTGRAY).apply { id = 123 }, x, 10, 96, 30)
            return inspect(VisualScene(root, dark = dark))
        }
        val light = frame(false, 10, Color.WHITE)
        val stable = frame(true, 10, Color.BLACK)
        stable.expect(Rule.V10, false)
        assertTrue(VisualLint.compareModes(light, stable).isEmpty())
        assertTrue(VisualLint.compareModes(light, frame(true, 12, Color.BLACK)).single().measured.contains("2.00dp"))
        frame(true, 10, Color.WHITE).expect(Rule.V10, true)
    }

    @Test fun v10ExcludesBitmapPhotosAndAvatarsButFindsALightButton() {
        val root = root(Color.BLACK)
        val photo = android.widget.ImageView(context).apply {
            setImageDrawable(io.github.kazewwk.kmeext.render.ArtworkDrawable(
                android.graphics.drawable.BitmapDrawable(resources, Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.WHITE)
                }),
            ))
        }
        val avatar = android.widget.ImageView(context).apply { setImageDrawable(ColorDrawable(Color.WHITE)) }
        val button = android.widget.ImageView(context).apply { isClickable = true }
        root.place(photo, 5, 5, 60, 60)
        root.place(avatar, 80, 5, 60, 60)
        root.place(button, 5, 80, 80, 45)
        val scene = VisualScene(root, dark = true, avatars = setOf(avatar))
        inspect(scene).expect(Rule.V10, false)
        button.setImageDrawable(ColorDrawable(Color.WHITE))
        inspect(scene).expect(Rule.V10, true)
    }

    @Test fun v11RejectsTwoTimesWallpaperUpscaleAndArtworkInStretchBand() {
        for ((size, bad) in listOf(200 to false, 100 to true)) {
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val root = root().apply { background = android.graphics.drawable.BitmapDrawable(resources, bitmap) }
            inspect(VisualScene(root)).expect(Rule.V11, bad)
        }
        val source = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        fun sceneWithPatch(): VisualScene {
            val patch = checkNotNull(io.github.kazewwk.kmeext.render.NinePatchFactory.create(
                source, autoNinePatch = true, insets = Rect(4, 4, 4, 4),
            ))
            return VisualScene(root().apply { background = patch })
        }
        assertFalse(stretchCrossesArtwork(source, intArrayOf(4, 12), intArrayOf(4, 12)))
        inspect(sceneWithPatch()).expect(Rule.V11, false)
        source.setPixels(IntArray(16) { Color.BLACK }, 0, 1, 8, 0, 1, 16)
        assertTrue(stretchCrossesArtwork(source, intArrayOf(4, 12), intArrayOf(4, 12)))
        inspect(sceneWithPatch()).expect(Rule.V11, true)
    }

    @Test fun v11ExemptsBlurredResolutionButChecksDistortion() {
        val file = temp.newFile("wall.png")
        val bitmap = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val root = FrameLayout(activity)
            val wall = BackgroundLayerView(activity, RenderAssets(activity, DirectoryAssetSource(file.parentFile!!)))
            root.place(wall, 0, 0, 200, 200)
            activity.setContentView(root)
            wall.onVisible()
            fun capture(radius: Float, mode: ScaleMode, blurMode: BlurMode = BlurMode.DISPLAY, parallax: Float = 0f): Frame {
                wall.setBackgroundSpec(BackgroundSpec.Image(AssetRef("wall.png"),
                    io.github.kazewwk.kmeext.render.Placement(mode), blurDp = radius, blurMode = blurMode, parallax = parallax))
                inspect(VisualScene(root))
                RenderThreads.io.submit {}.get(5, TimeUnit.SECONDS)
                shadowOf(Looper.getMainLooper()).idle()
                return inspect(VisualScene(root)).also { assertEquals(Color.MAGENTA, it.pixels[100, 100]) }
            }
            capture(0f, ScaleMode.CROP).expect(Rule.V11, false)
            capture(7f, ScaleMode.CROP, parallax = .1f).expect(Rule.V11, true)
            capture(8f, ScaleMode.CROP, parallax = .1f).expect(Rule.V11, false)
            capture(0f, ScaleMode.CROP, BlurMode.KMEER, parallax = .1f).expect(Rule.V11, false)
            capture(8f, ScaleMode.STRETCH).expect(Rule.V11, true)
            wall.release()
        }
    }

    @Test fun v11AllowsStretchedSimplePlatesButStillRejectsAnInternalPattern() {
        val root = root()
        val plate = View(context)
        root.place(plate, 12, 12, 104, 10)
        val source = Bitmap.createBitmap(88, 16, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(source)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(22f, 0f, 66f, 0f, Color.DKGRAY, Color.LTGRAY, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(22f, 2f, 66f, 14f, 6f, 6f, paint)
        plate.background = android.graphics.drawable.BitmapDrawable(root.resources, source)
        val scene = VisualScene(root)
        inspect(scene).expect(Rule.V11, false)
        paint.shader = null
        paint.color = Color.MAGENTA
        canvas.drawRect(42f, 5f, 46f, 11f, paint)
        inspect(scene).expect(Rule.V11, true)
    }

    @Test fun v11MeasuresOnlyFixedPatchArtwork() {
        for ((width, bad) in listOf(160 to false, 20 to true)) {
            val root = root()
            val patch = authoredBubble()
            root.place(patch, 0, 0, width, 120)
            inspect(VisualScene(root)).expect(Rule.V11, bad)
        }
    }

    @Test fun v11UsesOneTileForDeclaredBitmapPattern() {
        val root = root()
        val tile = Bitmap.createBitmap(40, 14, Bitmap.Config.ARGB_8888)
        root.background = android.graphics.drawable.BitmapDrawable(root.resources, tile).apply {
            setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        inspect(VisualScene(root)).expect(Rule.V11, false)
    }

    @Test fun v12ComparesTerminalFramesAfterDisablingMotion() {
        val root = root()
        val text = label("Message")
        root.place(text, 10, 10, 100, 40)
        val scene = VisualScene(root)
        val baseline = inspect(scene)
        fun animation() = ValueAnimator.ofFloat(30f, 0f).apply {
            duration = 1000
            addUpdateListener { text.translationX = it.animatedValue as Float }
            start()
        }
        animation().apply {
            currentPlayTime = 500
            assertTrue(VisualLint.compareReuse(baseline, inspect(scene), "intermediate").isNotEmpty())
            cancel()
        }
        val originalScale = ValueAnimator.getDurationScale()
        val settled = withoutFrameworkAnimations(context) {
            assertEquals(0f, ValueAnimator.getDurationScale())
            animation()
            shadowOf(Looper.getMainLooper()).idleFor(64, TimeUnit.MILLISECONDS)
            inspect(scene)
        }
        assertEquals(originalScale, ValueAnimator.getDurationScale())
        assertTrue(VisualLint.compareReuse(baseline, settled, "settled").isEmpty())

        val device = RenderConditions(35)
        val live = decideRenderBudget(device, RenderSettings())
        val still = decideRenderBudget(device, RenderSettings(stillFrames = true))
        assertEquals(live.glassTier, still.glassTier)
        assertEquals(0, still.fps)
        assertFalse(still.animated || still.video || still.particles || still.parallax)
    }

    @Test fun v12ComparesUnchangedPixelsAndRuleResultsAcrossReuse() {
        val root = root()
        val text = label("Before")
        root.place(text, 10, 10, 100, 40)
        val before = inspect(VisualScene(root))
        assertTrue(VisualLint.compareReuse(before, inspect(VisualScene(root)), "rebind").isEmpty())
        text.text = "After"
        val after = inspect(VisualScene(root))
        assertTrue(VisualLint.compareReuse(before, after, "rebind").any { it.rule == Rule.V12 })
        assertTrue(VisualLint.compareReuse(before, after, "rebind", listOf(Rect(10, 10, 110, 50))).isEmpty())
        text.setTextColor(Color.WHITE)
        assertTrue(VisualLint.compareReuse(after, inspect(VisualScene(root)), "rebind",
            listOf(Rect(10, 10, 110, 50))).any { it.measured.contains("V1 changed") })
    }
}
