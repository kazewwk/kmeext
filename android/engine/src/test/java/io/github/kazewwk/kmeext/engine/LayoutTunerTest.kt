package io.github.kazewwk.kmeext.engine

import android.content.res.Configuration
import android.graphics.Insets
import android.graphics.Rect
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.render.DecorationSpec
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.theme.model.LayoutSpec
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LayoutTunerTest {
    @Test fun headerHeightAndSystemInsetsDoNotMoveNativeChromeOrTheList() {
        val app = RuntimeEnvironment.getApplication()
        val config = Configuration(app.resources.configuration).apply { densityDpi = 504 }
        val context = app.createConfigurationContext(config)
        for (host in listOf("WeChat", "QQ")) for (statusInset in listOf(0, 87)) {
            val header = FrameLayout(context).apply { setPadding(0, statusInset + 9, 0, 0) }
            val list = FrameLayout(context).apply { setPadding(2, statusInset + 30, 3, 0) }
            val tuner = LayoutTuner()
            val spec = LayoutSpec(headerHeight = 115f, listInset = 10f, listOffset = -8f)
            tuner.apply(PageBindings(listContainer = list, headerContainer = header), spec)
            assertEquals(host, statusInset + 9, header.paddingTop)
            assertEquals(host, statusInset + 5, list.paddingTop)
            assertEquals(host, 34, list.paddingLeft)
            tuner.restoreAll()
            assertEquals(host, statusInset + 30, list.paddingTop)
            tuner.apply(PageBindings(listContainer = list), spec)
            assertEquals(host, statusInset + 5, list.paddingTop)
        }
    }
    @Test fun headerClipAndAvatarsRestoreWhenABindingChanges() {
        val app = RuntimeEnvironment.getApplication()
        val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply { densityDpi = 320 })
        val header = FrameLayout(context).apply {
            layout(0, 0, 100, 60)
            clipBounds = Rect(2, 3, 95, 57)
        }
        val avatar = View(context)
        val tuner = LayoutTuner()
        val spec = LayoutSpec(headerClipTop = 8f, avatarVisible = false)
        val bindings = PageBindings(headerContainer = header)
        tuner.apply(bindings, spec, listOf(avatar))
        tuner.apply(bindings, spec, listOf(avatar))
        assertEquals(Rect(2, 16, 95, 57), header.clipBounds)
        assertEquals(View.INVISIBLE, avatar.visibility)
        tuner.apply(PageBindings(), spec)
        assertEquals(Rect(2, 3, 95, 57), header.clipBounds)
        assertEquals(View.VISIBLE, avatar.visibility)
        assertEquals(20f, LayoutSpec.fadeDpFromKmeerPixels(40, 2f), 0f)
    }

    @Test fun decorationStartsBelowTheStatusBarOnlyWhenTheOverlayExtendsBehindIt() {
        val app = RuntimeEnvironment.getApplication()
        val config = Configuration(app.resources.configuration).apply { densityDpi = 504 }
        val context = app.createConfigurationContext(config)
        val tuner = LayoutTuner()
        val spec = DecorationSpec(AssetRef(path = "header.png"), heightDp = 150f)
        for ((status, origin, expectedTop) in listOf(Triple(0, 0, 0f), Triple(63, 0, 20f), Triple(63, 63, 0f))) {
            val parent = object : FrameLayout(context) {
                override fun getRootWindowInsets() = WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, status, 0, 0)).build()

                override fun getLocationInWindow(location: IntArray) {
                    location[1] = origin
                }
            }
            val decoration = tuner.headerDecoration(parent, 115f, spec)!!
            assertEquals(115f, decoration.heightDp!!, 0f)
            assertEquals(expectedTop, decoration.insetDp.top, 0f)
        }
    }
}
