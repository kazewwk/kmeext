package io.github.kazewwk.kmeext.engine

import android.content.res.Configuration
import android.graphics.Insets
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.theme.model.Insets as ThemeInsets
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FloatingTabPlacementTest {
    @Test fun floatingBarAndOriginalTouchTargetsShareTheSafeBoundsAt504dpi() {
        val app = RuntimeEnvironment.getApplication()
        val configuration = Configuration(app.resources.configuration).apply { densityDpi = 504 }
        val context = app.createConfigurationContext(configuration)
        for (navInset in listOf(0, 126)) {
            val root = object : FrameLayout(context) {
                override fun getRootWindowInsets() = WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, navInset)).build()
            }
            val bar = object : FrameLayout(context) {
                override fun getLocationInWindow(location: IntArray) {
                    location[0] = x.toInt()
                    location[1] = y.toInt()
                }
            }
            val child = View(context)
            var tapped = false
            child.setOnClickListener { tapped = true }
            child.setOnTouchListener { target, event ->
                if (event.action == MotionEvent.ACTION_UP) target.performClick()
                true
            }
            bar.addView(child, -1, -1)
            root.addView(bar, FrameLayout.LayoutParams(-1, 155, Gravity.BOTTOM))
            fun layout() {
                root.measure(View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2526, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, 1280, 2526)
                root.viewTreeObserver.dispatchOnGlobalLayout()
            }
            layout()
            FloatingTabPlacement(bar, ThemeInsets(16f, 0f, 16f, 12f)).use {
                layout()
                assertEquals(2526 - navInset - 38, (bar.y + bar.height).toInt())
                assertEquals(50, bar.left)
                assertEquals(1230, bar.right)
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(100L, 100L, action, bar.x + 30, bar.y + 30, 0)
                    assertTrue(root.dispatchTouchEvent(event))
                    event.recycle()
                }
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                assertTrue(tapped)
            }
            layout()
            assertEquals(2526f, bar.y + bar.height, 0f)
            assertEquals(0, bar.left)
            assertSame(bar, child.parent)
        }
    }
}
