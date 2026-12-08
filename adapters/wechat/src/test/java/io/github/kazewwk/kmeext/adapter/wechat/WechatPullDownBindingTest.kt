package io.github.kazewwk.kmeext.adapter.wechat

import android.view.View
import com.tencent.mm.ui.LauncherUI
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class WechatPullDownBindingTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun missingBounceFieldOrMismatchedPanelLeavesNativeViewsAndDiagnosesOnce() {
        val json = Json.parseToJsonElement("""{"surfaces":{"main":{"background":"#c6dcdb","transparent":true}}}""").jsonObject
        val theme = ThemeView(HostTarget.WECHAT, false, json, ThemeModel.parse(json), emptyList(), emptyList())
        for (hasField in listOf(false, true)) {
            Robolectric.buildActivity(LauncherUI::class.java).setup().use { controller ->
                val activity = controller.get()
                val scene = Wechat3220Scene(activity, "main", false)
                val decor = activity.window.decorView
                fun frame() {
                    decor.measure(View.MeasureSpec.makeMeasureSpec(scene.dp(411), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(scene.dp(891), View.MeasureSpec.EXACTLY))
                    decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
                    decor.viewTreeObserver.dispatchOnGlobalLayout()
                    decor.viewTreeObserver.dispatchOnPreDraw()
                }
                WechatWindowFixture(activity, temporary.root, true, hasField).use { window ->
                    scene.connect(window)
                    window.update(1, theme)
                    frame()
                    val panel = scene.PullDown()
                    if (hasField) panel.container.findViewById<View>(0x7f0a0474).id = View.NO_ID
                    panel.expose(320)
                    val native = panel.container.background
                    val label = panel.labels.first()
                    val colors = label.textColors
                    repeat(3) { frame() }
                    assertSame(native, panel.container.background)
                    assertSame(colors, label.textColors)
                    assertEquals(View.VISIBLE, panel.artwork.visibility)
                    assertEquals(1, window.diagnostics().count { "pull-down:" in it })
                }
            }
        }
    }
}
