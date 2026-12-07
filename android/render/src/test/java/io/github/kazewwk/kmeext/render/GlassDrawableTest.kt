package io.github.kazewwk.kmeext.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassDrawableTest {
    // Robolectric's older host Skia does not support child shader .eval().
    // https://github.com/robolectric/robolectric/issues/9691
    @Config(sdk = [35])
    @Test fun runtimeLensCompilesWithAllUniforms() {
        val shader = RuntimeShader(GLASS_LENS)
        shader.setFloatUniform("size", 160f, 60f)
        shader.setFloatUniform("pad", 8f, 8f)
        shader.setFloatUniform("cornerRadii", 9f, 13f, 21f, 4f)
        shader.setFloatUniform("refractionHeight", 18f)
        shader.setFloatUniform("dispersion", .15f)
        assertNotNull(RenderEffect.createRuntimeShaderEffect(shader, "content"))
    }

    @Config(sdk = [35])
    @Test fun runtimeVideoTileCompiles() {
        val shader = RuntimeShader(VIDEO_TILE)
        shader.setFloatUniform("origin", 5f, 7f)
        shader.setFloatUniform("period", 40f, 25f)
        assertNotNull(RenderEffect.createRuntimeShaderEffect(shader, "video"))
    }

    @Test fun visibleSurfacePreventsCapture() {
        val context = RuntimeEnvironment.getApplication()
        val root = FrameLayout(context)
        val inner = FrameLayout(context).also(root::addView)
        val surface = SurfaceView(context).also(inner::addView)
        assertTrue(containsCaptureSurface(root))
        inner.visibility = View.INVISIBLE
        assertFalse(containsCaptureSurface(root))
        inner.visibility = View.VISIBLE
        surface.visibility = View.GONE
        assertFalse(containsCaptureSurface(root))
    }

    @Config(sdk = [27])
    @Test fun oldSdkFallsBackToL1AndHandshakeTimeoutToTint() {
        val target = View(RuntimeEnvironment.getApplication())
        val drawable = GlassDrawable(target, null, MaterialSpec(tint = 0xff385878.toInt(), edgeDp = 0f), GlassTier.L3)
        assertEquals(GlassTier.L1, drawable.effectiveTier)
        var restored = 0
        drawable.startHandshake({ fail("Glass had no capture") }, { restored++ })
        val looper = shadowOf(android.os.Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(1799))
        assertEquals(0, restored)
        looper.idleFor(Duration.ofMillis(1))
        assertEquals(1, restored)
        assertEquals(GlassTier.L0, drawable.effectiveTier)
        val output = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 24, 24)
        drawable.draw(Canvas(output))
        assertEquals(0xff385878.toInt(), output.getPixel(12, 12))
        drawable.close()
    }
}
