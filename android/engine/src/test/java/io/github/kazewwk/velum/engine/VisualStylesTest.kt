package io.github.kazewwk.velum.engine

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.view.ViewOverlay
import android.widget.FrameLayout
import io.github.kazewwk.velum.render.GlassTier
import io.github.kazewwk.velum.render.RenderAssets
import io.github.kazewwk.velum.render.RenderBudget
import io.github.kazewwk.velum.render.RenderQuality
import io.github.kazewwk.velum.render.asset.DirectoryAssetSource
import io.github.kazewwk.velum.theme.model.Background
import io.github.kazewwk.velum.theme.model.Material
import io.github.kazewwk.velum.theme.model.MaterialType
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VisualStylesTest {
    @get:Rule val temp = TemporaryFolder()
    private val app by lazy { RuntimeEnvironment.getApplication() }
    private val styles by lazy {
        VisualStyles(RenderAssets(app, DirectoryAssetSource(temp.root)), SpecMapper(), { null }) { throw it }
    }
    private val fill = Background.MaterialFill(Material(MaterialType.FROSTED, blur = 12f))

    @Test fun timedOutGlassDropsOverlayAndKeepsNativeBackground() {
        val view = View(app)
        val original = ColorDrawable(Color.BLUE)
        view.background = original
        view.layout(0, 0, 160, 60)
        styles.budget = RenderBudget(RenderQuality.MEDIUM, GlassTier.L1, 60, true, true, true, true)
        styles.background(view, fill)
        assertFalse(overlayIsEmpty(view))
        assertFalse(InstalledVisualBackground.isInstalled(view))
        assertSame(original, view.background)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1800))
        assertTrue(overlayIsEmpty(view))
        assertFalse(InstalledVisualBackground.isInstalled(view))
        assertSame(original, view.background)
        styles.restore(view)
    }

    @Test fun replacingPendingGlassCancelsItsTimeoutWithoutRestoringOverTheNewStyle() {
        val view = View(app)
        val original = ColorDrawable(Color.BLUE)
        val replacement = ColorDrawable(Color.RED)
        view.background = original
        styles.budget = RenderBudget(RenderQuality.MEDIUM, GlassTier.L1, 60, true, true, true, true)
        styles.background(view, fill)
        styles.setDrawable(view, replacement)
        assertTrue(overlayIsEmpty(view))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1800))
        assertSame(replacement, view.background)
        assertTrue(InstalledVisualBackground.isInstalled(view))
        styles.restore(view)
        assertSame(original, view.background)
    }

    @Test fun recordsOnlyTheViewWithTheReplacementAndClearsItOnRestore() {
        val parent = FrameLayout(app)
        val child = View(app).also(parent::addView)
        val original = ColorDrawable(Color.BLUE)
        parent.background = original
        styles.setDrawable(parent, ColorDrawable(Color.RED))
        assertTrue(InstalledVisualBackground.isInstalled(parent))
        assertFalse(InstalledVisualBackground.isInstalled(child))

        styles.restore(parent)
        assertSame(original, parent.background)
        assertFalse(InstalledVisualBackground.isInstalled(parent))
    }

    private fun overlayIsEmpty(view: View): Boolean =
        ViewOverlay::class.java.getDeclaredMethod("isEmpty").apply { isAccessible = true }.invoke(view.overlay) as Boolean
}
