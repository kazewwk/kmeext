package io.github.kazewwk.kmeext.adapter.wechat

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import com.tencent.mm.ui.widget.pulldown.WeUIBounceViewV2
import io.github.kazewwk.kmeext.engine.PageTracker
import io.github.kazewwk.kmeext.engine.RuleEngine
import io.github.kazewwk.kmeext.engine.TransparencyController
import io.github.kazewwk.kmeext.engine.TransparencyPolicy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WechatTransparencyTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val spec = WechatRules.transparency

    @Test fun launcherTransparencyLeavesPanelArtworkToItsOwnBinding() {
        val names = spec.containers.getValue("main").map { it.className }
        assertTrue(names.containsAll(listOf(CONVERSATIONS, WX_PAGER, BOUNCE)))
        assertTrue(names.none { it in setOf("android.view.View", DYNAMIC_BG, GRADIENT_BG, TASK_BOTTOM) })
    }

    @Test fun profileIncludesBounceContainer() {
        assertTrue(spec.containers.getValue("profile").any { it.className == BOUNCE })
    }

    @Test fun matchesBounceSubclass() {
        val rule = spec.containers.getValue("main").single { it.className == BOUNCE }
        assertTrue(RuleEngine.matches(rule, DerivedBounce(context), 2))
        assertFalse(RuleEngine.matches(rule, FrameLayout(context), 2))
    }

    @Test fun contentRootMatchesOnlyAtShallowDepth() {
        val rule = spec.containers.getValue("global").single()
        val root = FrameLayout(context).apply { id = android.R.id.content }
        assertTrue(RuleEngine.matches(rule, root, 3))
        assertFalse(RuleEngine.matches(rule, root, 6))
    }

    @Test fun transparentBounceIsLockedAndRestored() {
        val root = FrameLayout(context)
        val bounce = DerivedBounce(context).apply { setBackgroundColor(Color.GREEN) }
        val other = View(context).apply { setBackgroundColor(Color.RED) }
        root.addView(bounce)
        root.addView(other)
        val original = bounce.background
        val transparency = TransparencyController(spec) { null }
        transparency.apply(root, "main")
        assertTrue(TransparencyController.isLocked(bounce))
        assertNull(bounce.background)
        assertNotNull(other.background)
        transparency.apply(root, "splash")
        assertFalse(TransparencyController.isLocked(bounce))
        assertSame(original, bounce.background)
    }

    @Test fun excludedPageCannotEnableTransparency() {
        val transparency = TransparencyController(spec) { null }
        val page = PageTracker.Page("other", true, true, true, null)
        assertEquals(TransparencyController.Mode.OFF, transparency.mode(page, true, TransparencyPolicy.ALLOW))
    }

    private class DerivedBounce(context: Context) : WeUIBounceViewV2(context)
}
