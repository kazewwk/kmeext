package io.github.kazewwk.kmeext.render

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.asset.DirectoryAssetSource
import java.io.File
import kotlin.math.roundToInt

/** Private debug activity. All sample assets are generated into the app's cache. */
class RenderLabActivity : Activity() {
    private lateinit var content: LinearLayout
    private lateinit var assets: RenderAssets
    private lateinit var directory: File
    private lateinit var outer: ScrollView
    private val backgrounds = ArrayList<BackgroundLayerView>()
    private val glass = ArrayList<GlassDrawable>()
    private val bubbles = ArrayList<BubbleDrawableFactory.Result>()
    private val particles = ArrayList<ParticleLayerView>()
    private val bursts = ArrayList<TouchEffectLayer>()
    private lateinit var decoration: DecorationLayerView
    private lateinit var wallpaper: ParallaxWallpaperView
    private var running = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        directory = File(cacheDir, "render-lab").apply { mkdirs() }
        assets = RenderAssets(this, DirectoryAssetSource(directory))
        generateImages()
        outer = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xff121728.toInt())
            setPadding(dp(16), dp(12), dp(16), dp(28))
        }
        outer.addView(content)
        setContentView(outer)
        backgroundSamples()
        glassSamples()
        bubbleSamples()
        avatarSamples()
        effectSamples()
        outer.setOnScrollChangeListener { _, _, y, _, _ ->
            val progress = y.toFloat() / (content.height - outer.height).coerceAtLeast(1)
            for (view in backgrounds) view.setScrollProgress(progress)
            decoration.setScrollProgress(progress)
            wallpaper.setScrollProgress(progress)
        }
    }

    private fun backgroundSamples() {
        title("Backgrounds")
        addScene("Color", BackgroundSpec.Color(0xff503981.toInt()))
        val stops = listOf(GradientStop(0xffef83b8.toInt(), 0f), GradientStop(0xff8189ff.toInt(), 1f))
        for (kind in GradientKind.entries) {
            addScene(kind.name, BackgroundSpec.Gradient(stops, kind, 135f,
                GradientAnimation(GradientMotion.entries[kind.ordinal])))
        }
        addScene("Image · crop / blur / dim", BackgroundSpec.Image(ref("gradient.png"), blurDp = 8f, dim = .2f))
        addScene("Image · inside / bottom-right",
            BackgroundSpec.Image(ref("small.png"), Placement(ScaleMode.INSIDE, Alignment.BOTTOM_RIGHT)))
        addScene("Image · scroll / bottom", BackgroundSpec.Image(ref("long.png"), Placement(ScaleMode.SCROLL,
            anchor = ScrollAnchor.BOTTOM, follow = true)))
        addScene("Animated GIF", BackgroundSpec.Animated(ref("motion.gif"), fps = 18))
        val video = addScene("Video · poster and first-frame fade",
            BackgroundSpec.Image(ref("gradient.png")))
        RenderThreads.io.execute {
            val path = File(directory, "loop.mp4")
            if (LabMedia.writeVideo(path)) RenderThreads.main.post {
                if (!isDestroyed) video.setBackgroundSpec(BackgroundSpec.Video(ref("loop.mp4"), ref("gradient.png")))
            }
        }
        val slide = addScene("Slideshow · swipe this panel", BackgroundSpec.Slideshow(
            listOf(ref("gradient.png"), ref("long.png")), SlideAdvance.SWIPE))
        (slide.parent as FrameLayout).setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f
            override fun onTouch(view: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> downX = event.x
                    MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(event.x - downX) > dp(14))
                        view.parent.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP -> {
                        val delta = event.x - downX
                        if (kotlin.math.abs(delta) > dp(22)) slide.onSwipe(if (delta < 0f) 1 else -1)
                        view.performClick()
                    }
                }
                return true
            }
        })
        val layers = BackgroundSpec.Layers(listOf(
            BackgroundLayer(BackgroundSpec.Image(ref("gradient.png"))),
            BackgroundLayer(BackgroundSpec.Gradient(listOf(GradientStop(0x33ffffff, 0f), GradientStop(0x88000000.toInt(), 1f)))),
        ))
        addScene("Two layers · rise", layers, LayerTiming(LayerEnter.RISE))
        addScene("None", BackgroundSpec.None)
    }

    private fun glassSamples() {
        title("Glass tiers over scrolling host content")
        val panel = FrameLayout(this)
        val bg = scene(BackgroundSpec.Image(ref("gradient.png")))
        panel.addView(bg, FrameLayout.LayoutParams(-1, -1))
        val scroll = ScrollView(this).apply {
            setOnTouchListener { view, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) view.parent.requestDisallowInterceptTouchEvent(true)
                false
            }
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val palette = intArrayOf(0xffda467f.toInt(), 0xff4d72d8.toInt(), 0xff388d63.toInt(), 0xffcb722a.toInt())
        repeat(28) { index ->
            list.addView(label("Color row ${index + 1}").apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, 0, 0)
                setBackgroundColor(palette[index % palette.size])
            }, LinearLayout.LayoutParams(-1, dp(35)))
        }
        scroll.addView(list)
        panel.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (tier in GlassTier.entries) {
            val cell = label(tier.name).apply { gravity = Gravity.CENTER }
            row.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
            cell.background = GlassDrawable(cell, bg, MaterialSpec(MaterialKind.LIQUID, tint = 0x5599ceff),
                tier, CornerRadii(20f, 8f, 20f, 8f), Insets(2f, 1f, 2f, 1f), includeHost = true)
                .also { glass.add(it) }
        }
        panel.addView(row, FrameLayout.LayoutParams(-1, dp(58), Gravity.BOTTOM))
        content.addView(panel, LinearLayout.LayoutParams(-1, dp(210)))
    }

    private fun bubbleSamples() {
        title("Bubbles")
        val factory = BubbleDrawableFactory(assets)
        val fills = listOf(
            "NinePatch" to BubbleFill.Patch(ref("bubble.9.png")),
            "Color and gradient" to BubbleFill.Color(0xff495c9c.toInt()),
            "Frosted glass" to BubbleFill.Glass(MaterialSpec(tint = 0x6699ceff)),
        )
        val panel = FrameLayout(this)
        val bg = scene(BackgroundSpec.Image(ref("gradient.png")))
        panel.addView(bg, FrameLayout.LayoutParams(-1, -1))
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        for ((name, fill) in fills) {
            val cell = label(if (name == "Color and gradient") "Color / gradient on press" else name).apply {
                isClickable = true
            }
            val pressed = if (fill is BubbleFill.Color) BubbleFill.Gradient(BackgroundSpec.Gradient(
                listOf(GradientStop(0xffac367c.toInt(), 0f), GradientStop(0xff453ca8.toInt(), 1f)), angle = 90f)) else null
            factory.create(cell, BubbleSpec(fill, 12f, if (fill is BubbleFill.Patch) null else Insets(12f, 7f, 12f, 7f), pressed),
                bg, GlassTier.select(android.os.Build.VERSION.SDK_INT, RenderQuality.HIGH))?.let {
                bubbles.add(it)
                cell.background = it.drawable
                cell.setPadding(it.padding.left, it.padding.top, it.padding.right, it.padding.bottom)
            }
            column.addView(cell, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
        }
        panel.addView(column)
        content.addView(panel, LinearLayout.LayoutParams(-1, -2))
    }

    private fun avatarSamples() {
        title("Avatars and frames")
        val styler = AvatarStyler(assets)
        val row = LinearLayout(this)
        for (shape in AvatarShape.entries) {
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val avatar = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(assets.bitmap(ref("gradient.png"), dp(64), dp(64)))
                contentDescription = shape.name
            }
            column.addView(avatar, LinearLayout.LayoutParams(dp(56), dp(56)))
            column.addView(label(shape.name, 11f))
            row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
            styler.apply(avatar, AvatarSpec(shape, borderWidthDp = 2f, frame = ref("frame.png")))
        }
        content.addView(row)
    }

    private fun effectSamples() {
        title("Particles and touch burst")
        wallpaper = ParallaxWallpaperView(this, assets).apply {
            setWallpaper(WallpaperSpec(listOf(WallpaperLayerSpec(ref("gradient.png"), .2f),
                WallpaperLayerSpec(ref("frame.png"), .8f)), WallpaperSensor.SCROLL))
        }
        val panel = FrameLayout(this)
        panel.addView(wallpaper, FrameLayout.LayoutParams(-1, -1))
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (preset in ParticlePreset.entries) {
            val slot = FrameLayout(this)
            val layer = ParticleLayerView(this, ParticleSpec(preset,
                sprites = if (preset == ParticlePreset.FLOAT || preset == ParticlePreset.CUSTOM) listOf(ref("frame.png")) else emptyList()), assets)
            particles.add(layer)
            slot.addView(layer, FrameLayout.LayoutParams(-1, -1))
            slot.addView(label(preset.name).apply { gravity = Gravity.CENTER })
            column.addView(slot, LinearLayout.LayoutParams(-1, dp(58)))
        }
        panel.addView(column, FrameLayout.LayoutParams(-1, -2))
        decoration = DecorationLayerView(this, assets).apply {
            setDecorations(listOf(DecorationSpec(ref("frame.png"), Alignment.TOP_RIGHT, widthDp = 45f,
                fadeOnScroll = true, timing = LayerTiming(LayerEnter.FADE))))
        }
        panel.addView(decoration, FrameLayout.LayoutParams(-1, -1))
        content.addView(panel, LinearLayout.LayoutParams(-1, -2))
        val touch = FrameLayout(this)
        val button = label("Tap for a burst").apply {
            gravity = Gravity.CENTER
            isClickable = true
            background = RippleFactory.create(0x66ffffff, dp(16).toFloat())
        }
        touch.addView(button, FrameLayout.LayoutParams(-1, -1))
        val overlay = TouchEffectLayer(this, TouchBurstSpec(), assets).also { bursts.add(it) }
        touch.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        val press = PressScaleHelper(button)
        button.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> press.setPressed(true)
                MotionEvent.ACTION_UP -> { press.setPressed(false); overlay.burst(event.x, event.y) }
                MotionEvent.ACTION_CANCEL -> press.setPressed(false)
            }
            false
        }
        content.addView(touch, LinearLayout.LayoutParams(-1, dp(96)))
    }

    private fun generateImages() {
        fun save(name: String, w: Int, h: Int, paint: (Bitmap, Canvas) -> Unit) {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            paint(bitmap, Canvas(bitmap))
            File(directory, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        fun gradient(name: String, w: Int, h: Int, start: Int, end: Int) {
            save(name, w, h) { _, canvas ->
                val brush = Paint().apply {
                    shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), start, end, Shader.TileMode.CLAMP)
                }
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), brush)
            }
        }
        gradient("gradient.png", 340, 200, 0xff2c9bcb.toInt(), 0xffce477f.toInt())
        gradient("small.png", 42, 28, 0xfff79e70.toInt(), 0xffb49aff.toInt())
        gradient("long.png", 300, 780, 0xfff69abb.toInt(), 0xff315cbd.toInt())
        save("bubble.9.png", 42, 30) { image, canvas ->
            val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff775fcb.toInt() }
            canvas.drawRoundRect(1f, 1f, 41f, 29f, 9f, 9f, brush)
            for (x in 13..29) image.setPixel(x, 0, Color.BLACK)
            for (y in 11..19) image.setPixel(0, y, Color.BLACK)
            for (x in 11..31) image.setPixel(x, 29, Color.BLACK)
            for (y in 8..22) image.setPixel(41, y, Color.BLACK)
        }
        save("frame.png", 72, 72) { _, canvas ->
            val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffffd47a.toInt() }
            canvas.drawCircle(55f, 19f, 9f, brush)
            canvas.drawCircle(48f, 13f, 3f, brush)
        }
        LabMedia.writeGif(File(directory, "motion.gif"))
    }

    override fun onStart() {
        super.onStart()
        running = true
        backgrounds.forEach { it.onVisible() }
        particles.forEach { it.onVisible() }
        decoration.onVisible()
        wallpaper.onVisible()
    }

    override fun onStop() {
        running = false
        backgrounds.forEach { it.onHidden() }
        particles.forEach { it.onHidden() }
        bursts.forEach { it.clear() }
        decoration.onHidden()
        wallpaper.onHidden()
        super.onStop()
    }

    override fun onDestroy() {
        glass.forEach { it.close() }
        bubbles.forEach { it.close() }
        backgrounds.forEach { it.release() }
        particles.forEach { it.release() }
        bursts.forEach { it.release() }
        decoration.release()
        wallpaper.release()
        super.onDestroy()
    }

    private fun addScene(name: String, spec: BackgroundSpec, timing: LayerTiming = LayerTiming()): BackgroundLayerView {
        val panel = FrameLayout(this)
        val bg = scene(spec, timing)
        panel.addView(bg, FrameLayout.LayoutParams(-1, -1))
        panel.addView(label(name).apply { setPadding(dp(8), dp(4), dp(8), dp(4)); setBackgroundColor(0x77121728) })
        content.addView(panel, LinearLayout.LayoutParams(-1, dp(92)).apply { bottomMargin = dp(5) })
        return bg
    }

    private fun scene(spec: BackgroundSpec, timing: LayerTiming = LayerTiming()) = BackgroundLayerView(this, assets).apply {
        setBackgroundSpec(spec, timing)
        backgrounds.add(this)
        if (running) onVisible()
    }

    private fun label(text: String, size: Float = 16f) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.WHITE)
    }

    private fun title(text: String) {
        content.addView(label(text, 21f).apply { setPadding(0, dp(18), 0, dp(7)) })
    }

    private fun ref(path: String) = AssetRef(path)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}
