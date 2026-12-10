package io.github.kazewwk.kmeext.render

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.asset.AssetSource
import io.github.kazewwk.kmeext.render.asset.DirectoryAssetSource
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.SensorBuilder
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KmeerSceneRenderTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun sceneRendersTheStillImageUnderAnUnreadyVideoAndIgnoresTouches() {
        val root = temp.newFolder()
        savePng(root, "still.png", Color.MAGENTA)
        File(root, "not-ready.mp4").writeText("unavailable video")
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val assets = RenderAssets(activity, DirectoryAssetSource(root))
            val view = BackgroundLayerView(activity, assets)
            view.setBackgroundSpec(BackgroundSpec.Layers(listOf(
                BackgroundLayer(BackgroundSpec.Color(Color.RED), visible = false, z = 30),
                BackgroundLayer(BackgroundSpec.Video(AssetRef("not-ready.mp4")), LayerTiming(enter = LayerEnter.RISE), z = 20),
                BackgroundLayer(BackgroundSpec.Image(AssetRef("still.png")), z = 10),
                BackgroundLayer(BackgroundSpec.Color(Color.BLUE), z = 0),
            )))
            val container = FrameLayout(activity)
            container.addView(view, FrameLayout.LayoutParams(80, 80))
            activity.setContentView(container)
            view.onVisible()
            size(container, 80, 80)
            shadowOf(Looper.getMainLooper()).idle()
            RenderThreads.io.submit {}.get(5, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Color.MAGENTA, draw(view, 80, 80).getPixel(30, 30))
            MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 30f, 30f, 0).let {
                assertFalse(view.dispatchTouchEvent(it))
                it.recycle()
            }
            view.release()
        }
    }

    @Test fun wallpaperMaskLeavesForegroundPixelsIntact() {
        val root = temp.newFolder()
        savePng(root, "poster.png", Color.WHITE)
        File(root, "not-ready.mp4").writeText("unavailable video")
        val foreground = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        Canvas(foreground).drawRect(0f, 0f, 8f, 16f, android.graphics.Paint().apply { color = Color.CYAN })
        File(root, "foreground.png").outputStream().use { foreground.compress(Bitmap.CompressFormat.PNG, 100, it) }
        foreground.recycle()
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val view = BackgroundLayerView(activity, RenderAssets(activity, DirectoryAssetSource(root)))
            val poster = BackgroundSpec.Video(AssetRef("not-ready.mp4"), poster = AssetRef("poster.png"))
            val decoration = BackgroundSpec.Image(AssetRef("foreground.png"), Placement(ScaleMode.STRETCH), dim = .50f)
            view.setBackgroundLayer(BackgroundLayer(BackgroundSpec.Layers(listOf(
                BackgroundLayer(poster, z = 0),
                BackgroundLayer(decoration, z = 20, foreground = true),
            )), wallpaperDim = .40f))
            val container = FrameLayout(activity)
            container.addView(view, FrameLayout.LayoutParams(80, 80))
            activity.setContentView(container)
            view.onVisible()
            size(container, 80, 80)
            shadowOf(Looper.getMainLooper()).idle()
            RenderThreads.io.submit {}.get(5, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            val image = draw(view, 80, 80)
            try {
                assertEquals(Color.CYAN, image.getPixel(12, 40))
                assertEquals(Color.rgb(153, 153, 153), image.getPixel(68, 40))
            } finally {
                image.recycle()
                view.release()
            }
        }
    }

    @Test fun shortWallpaperBlendsIntoTheUndimmedGapBeforeTheSharedMask() {
        val root = temp.newFolder()
        val square = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        square.eraseColor(Color.WHITE)
        File(root, "short.png").outputStream().use { square.compress(Bitmap.CompressFormat.PNG, 100, it) }
        square.recycle()
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val view = BackgroundLayerView(activity, RenderAssets(activity, DirectoryAssetSource(root)))
            val image = BackgroundSpec.Image(AssetRef("short.png"),
                Placement(ScaleMode.SCROLL, anchor = ScrollAnchor.BOTTOM, shortImageAnchor = ScrollAnchor.BOTTOM))
            val scene = BackgroundLayer(BackgroundSpec.Layers(listOf(
                BackgroundLayer(BackgroundSpec.Color(Color.rgb(128, 128, 128))),
                BackgroundLayer(image, z = 1),
            )), wallpaperDim = .40f, shortImageEdgeFadeDp = 24f)
            view.setBackgroundLayer(scene)
            val container = FrameLayout(activity).also { it.addView(view, FrameLayout.LayoutParams(80, 160)) }
            activity.setContentView(container)
            view.onVisible()
            size(container, 80, 160)
            shadowOf(Looper.getMainLooper()).idle()
            RenderThreads.io.submit {}.get(5, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            val rendered = draw(view, 80, 160)
            try {
                val gap = Color.red(rendered.getPixel(40, 79))
                val edge = Color.red(rendered.getPixel(40, 80))
                val ramp = Color.red(rendered.getPixel(40, 82))
                val photo = Color.red(rendered.getPixel(40, 120))
                assertEquals(77, gap)
                assertTrue("Wallpaper edge step: ${edge - gap}", edge - gap in 0..4)
                assertTrue(ramp in (edge + 1) until photo)
                assertEquals(153, photo)
            } finally {
                rendered.recycle()
            }

            view.setBackgroundLayer(scene.copy(shortImageEdgeFadeDp = 0f))
            size(container, 80, 160)
            shadowOf(Looper.getMainLooper()).idle()
            RenderThreads.io.submit {}.get(5, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            val unfaded = draw(view, 80, 160)
            try {
                assertEquals(77, Color.red(unfaded.getPixel(40, 79)))
                assertEquals(153, Color.red(unfaded.getPixel(40, 80)))
                assertEquals(153, Color.red(unfaded.getPixel(40, 120)))
            } finally {
                unfaded.recycle()
                view.release()
            }
        }
    }

    @Test fun foregroundDecorationUsesIntactDensityTierAfterDecodeFailure() {
        val root = temp.newFolder()
        File(root, "broken.png").writeText("unavailable foreground")
        savePng(root, "front.png", Color.CYAN)
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val assets = RenderAssets(activity, DirectoryAssetSource(root))
            val view = DecorationLayerView(activity, assets)
            view.setDecorations(listOf(DecorationSpec(AssetRef(fhd = "front.png", qhd = "broken.png"))))
            val container = FrameLayout(activity)
            container.addView(view, FrameLayout.LayoutParams(80, 80))
            activity.setContentView(container)
            size(container, 80, 80)
            shadowOf(Looper.getMainLooper()).idle()
            RenderThreads.io.submit {}.get(5, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Color.CYAN, draw(view, 80, 80).getPixel(20, 20))
            view.release()
        }
    }

    @Test fun replacedDecorationsKeepTheirArtUntilTheNewArtHasDecoded() {
        val root = temp.newFolder()
        savePng(root, "old.png", Color.CYAN)
        savePng(root, "new.png", Color.MAGENTA)
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val view = DecorationLayerView(activity, RenderAssets(activity, DirectoryAssetSource(root)))
            val old = DecorationSpec(AssetRef(fhd = "old.png"))
            view.setDecorations(listOf(old))
            val container = FrameLayout(activity)
            container.addView(view, FrameLayout.LayoutParams(80, 80))
            activity.setContentView(container)
            size(container, 80, 80)
            shadowOf(Looper.getMainLooper()).idle()
            RenderThreads.io.submit {}.get(5, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertEquals(Color.CYAN, draw(view, 80, 80).getPixel(20, 20))

            // An unchanged spec keeps its layer and its art.
            val kept = view.getChildAt(0)
            view.setDecorations(listOf(old))
            assertSame(kept, view.getChildAt(0))
            assertEquals(Color.CYAN, draw(view, 80, 80).getPixel(20, 20))

            // The old art stays on screen while the new one decodes, then goes.
            view.setDecorations(listOf(DecorationSpec(AssetRef(fhd = "new.png"))))
            size(container, 80, 80)
            assertEquals(Color.CYAN, draw(view, 80, 80).getPixel(20, 20))
            assertEquals(2, view.childCount)
            RenderThreads.io.submit {}.get(5, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, view.childCount)
            assertEquals(Color.MAGENTA, draw(view, 80, 80).getPixel(20, 20))
            view.release()
        }
    }

    @Test fun aDimmedImageLayerKeepsTheGradientVisibleOutsideItsGlow() {
        val root = temp.newFolder()
        val glow = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        Canvas(glow).drawRect(4f, 4f, 12f, 12f, android.graphics.Paint().apply { color = Color.WHITE })
        File(root, "glow.png").outputStream().use { glow.compress(Bitmap.CompressFormat.PNG, 100, it) }
        glow.recycle()
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val view = BackgroundLayerView(activity, RenderAssets(activity, DirectoryAssetSource(root)))
            val gradient = BackgroundSpec.Gradient(listOf(
                GradientStop(0xff2c1e37.toInt(), 0f),
                GradientStop(0xff3b2b4b.toInt(), 1f),
            ), angle = 165f)
            val container = FrameLayout(activity)
            container.addView(view, FrameLayout.LayoutParams(80, 80))
            activity.setContentView(container)
            view.setBackgroundSpec(gradient)
            view.onVisible()
            size(container, 80, 80)
            shadowOf(Looper.getMainLooper()).idle()
            val baseline = draw(view, 80, 80)
            val overlay = BackgroundSpec.Image(AssetRef("glow.png"), Placement(ScaleMode.STRETCH), dim = .50f)
            var ready = false
            view.onPictureReady { ready = true }.use {
                view.setBackgroundSpec(BackgroundSpec.Layers(listOf(BackgroundLayer(gradient), BackgroundLayer(overlay))))
                size(container, 80, 80)
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (!ready && System.nanoTime() < deadline) {
                    shadowOf(Looper.getMainLooper()).idle()
                    if (!ready) Thread.sleep(10)
                }
                assertTrue("Glow bitmap must finish decoding", ready)
            }
            assertEquals(80, view.width)
            assertEquals(80, view.height)
            val rendered = draw(view, 80, 80)
            try {
                assertEquals(baseline.getPixel(8, 8), rendered.getPixel(8, 8))
                assertEquals(baseline.getPixel(40, 70), rendered.getPixel(40, 70))
                assertEquals(Color.rgb(128, 128, 128), rendered.getPixel(40, 40))
            } finally {
                baseline.recycle()
                rendered.recycle()
                view.release()
            }
        }
    }

    @Test fun videoRiseStartsOnlyAtFirstFrameWithASingleFade() {
        val root = temp.newFolder()
        val context = RuntimeEnvironment.getApplication()
        val video = VideoLayer(context, DirectoryAssetSource(root), BackgroundSpec.Video(AssetRef("loop.mp4")),
            emptyList(), LayerTiming(enter = LayerEnter.RISE))
        video.setRunning(true)
        val texture = SurfaceTexture(false)
        try {
            video.onSurfaceTextureUpdated(texture)
            assertEquals(0f, video.alpha, 0f)
            assertEquals(1f, video.scaleY, 0f)
            ReflectionHelpers.setField(video, "prepared", true)
            video.onSurfaceTextureUpdated(texture)
            assertEquals(.96f, video.scaleY, .001f)
            val initial = video.translationY
            assertEquals(-66f * video.resources.displayMetrics.density, initial, .001f)
            val motion = ReflectionHelpers.getField<LayerMotion>(video, "entrance")
            val rise = ReflectionHelpers.getField<ValueAnimator>(motion, "rise")
            val opacity = ReflectionHelpers.getField<ValueAnimator>(motion, "opacity")
            assertEquals(888L, rise.duration)
            assertEquals(999L, opacity.duration)
            rise.currentPlayTime = 175
            assertTrue(video.translationY < initial)
            video.onSurfaceTextureUpdated(texture)
            assertSame(opacity, ReflectionHelpers.getField<ValueAnimator>(motion, "opacity"))
            opacity.currentPlayTime = 425
            assertTrue(video.alpha < .5f)
            opacity.end()
            rise.end()
            assertEquals(1f, video.alpha, .01f)
            assertEquals(0f, video.translationY, .01f)
        } finally {
            video.releasePlayer()
            texture.release()
        }
    }

    @Test fun corruptVideoDataTriesTheNextAvailableTier() {
        val requests = mutableListOf<String>()
        val source = object : AssetSource {
            override fun open(path: String) = null
            override fun exists(path: String) = true
            override fun openFd(path: String): io.github.kazewwk.kmeext.render.asset.AssetFd? {
                requests += path
                return null
            }
        }
        val spec = BackgroundSpec.Video(AssetRef(hd = "hd", fhd = "fhd", qhd = "qhd"))
        val context = RuntimeEnvironment.getApplication()
        val assets = RenderAssets(context, source)
        val video = VideoLayer(context, source, spec, assets.paths(spec.asset.copy(
            preferred = io.github.kazewwk.kmeext.render.asset.AssetTier.QHD)), LayerTiming())
        val texture = SurfaceTexture(false)
        try {
            video.setRunning(true)
            video.onSurfaceTextureAvailable(texture, 80, 80)
            assertEquals(listOf("qhd", "fhd", "hd"), requests)
            assertEquals(0f, video.alpha, 0f)
        } finally {
            video.releasePlayer()
            texture.release()
        }
    }

    @Test fun particlesOnlyKeepAccelerometerListenersOnTheVisiblePage() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val sensors = shadowOf(activity.getSystemService(SensorManager::class.java))
            val sensor = SensorBuilder.newBuilder().setType(Sensor.TYPE_ACCELEROMETER).build()
            sensors.addSensor(sensor)
            val parent = FrameLayout(activity)
            activity.setContentView(parent)
            val particles = ParticleLayerView(activity, ParticleSpec.kmeer(AssetRef("sprite.png")))
            parent.addView(particles)
            size(parent, 80, 80)
            assertEquals(1, sensors.listeners.size)
            particles.onHidden()
            assertTrue(sensors.listeners.isEmpty())
            particles.onVisible()
            assertEquals(1, sensors.listeners.size)
            parent.removeView(particles)
            assertTrue(sensors.listeners.isEmpty())
            particles.release()
        }
    }

    @Test fun forcedPatchPreservesNormalPaddingThroughLongPressVoiceStateAndReuse() {
        val root = temp.newFolder()
        File(root, "bad.png").writeText("bad QHD image")
        savePng(root, "base.png", Color.GREEN, border = true)
        savePng(root, "press.png", Color.RED, border = true)
        savePng(root, "peer.png", Color.CYAN, border = true)
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val row = FrameLayout(activity)
            val voice = View(activity).apply { isDuplicateParentStateEnabled = true }
            row.addView(voice, FrameLayout.LayoutParams(-1, -1))
            var longPressed = false
            row.setOnLongClickListener { longPressed = true; true }
            activity.setContentView(row)
            size(row, 50, 50)
            val assets = RenderAssets(activity, DirectoryAssetSource(root))
            val factory = BubbleDrawableFactory(assets)
            val normal = BubbleFill.Patch(AssetRef(fhd = "base.png", qhd = "bad.png"), autoNinePatch = true)
            val press = BubbleFill.Patch(AssetRef("press.png"), autoNinePatch = true)
            factory.create(voice, BubbleSpec(normal, pressed = press))!!.use { bind ->
                voice.background = bind.drawable
                assertEquals(Rect(2, 1, 3, 2), bind.padding)
                assertEquals(Color.GREEN, draw(voice, 50, 50).getPixel(25, 25))
                val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 20f, 20f, 0)
                row.dispatchTouchEvent(down)
                down.recycle()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout().toLong() + 50))
                assertTrue(longPressed)
                assertEquals(Color.RED, draw(voice, 50, 50).getPixel(25, 25))
                val cancel = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, 20f, 20f, 0)
                row.dispatchTouchEvent(cancel)
                cancel.recycle()
                assertEquals(Color.GREEN, draw(voice, 50, 50).getPixel(25, 25))
            }
            factory.create(voice, BubbleSpec(BubbleFill.Patch(AssetRef("peer.png"), autoNinePatch = true)))!!.use { peer ->
                voice.background = peer.drawable
                assertEquals(Color.CYAN, draw(voice, 50, 50).getPixel(25, 25))
            }
        }
    }

    @Test fun pageLayoutEffectsClipAndRestoreViewsAndFadeOnlyListTop() {
        val context = RuntimeEnvironment.getApplication()
        val header = View(context)
        size(header, 24, 30)
        val original = Rect(1, 2, 20, 28)
        header.clipBounds = original
        clipHeaderTop(header, 8f / header.resources.displayMetrics.density).use {
            assertEquals(Rect(1, 8, 20, 28), header.clipBounds)
        }
        assertEquals(original, header.clipBounds)
        hidePageAvatar(header).use { assertEquals(View.INVISIBLE, header.visibility) }
        assertEquals(View.VISIBLE, header.visibility)
        val result = Bitmap.createBitmap(24, 30, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        ListTopFade().draw(canvas, 24, 30, 12f) { canvas.drawColor(Color.RED) }
        assertTrue(Color.alpha(result.getPixel(12, 0)) < Color.alpha(result.getPixel(12, 6)))
        assertEquals(Color.RED, result.getPixel(12, 16))
        assertEquals(Color.RED, result.getPixel(12, 29))
    }

    private fun size(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    private fun draw(view: View, width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun savePng(root: File, name: String, color: Int, border: Boolean = false) {
        val bitmap = Bitmap.createBitmap(12, 10, Bitmap.Config.ARGB_8888)
        if (border) {
            for (x in 1..10) for (y in 1..8) bitmap.setPixel(x, y, color)
            for (x in 3..7) bitmap.setPixel(x, 0, Color.BLACK)
            for (y in 2..6) bitmap.setPixel(0, y, Color.BLACK)
        } else bitmap.eraseColor(color)
        File(root, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
