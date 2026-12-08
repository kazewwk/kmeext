package io.github.kazewwk.kmeext.ui

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.manager.api.HostApp
import io.github.kazewwk.kmeext.manager.api.PreviewAssets
import io.github.kazewwk.kmeext.manager.fake.FakeKmeextManager
import io.github.kazewwk.kmeext.ui.preview.MockHostScreen
import io.github.kazewwk.kmeext.ui.preview.PreviewPage
import io.github.kazewwk.kmeext.ui.preview.parsePreviewStyle
import io.github.kazewwk.kmeext.ui.studio.MaterialPanel
import io.github.kazewwk.kmeext.ui.studio.PanelContext
import io.github.kazewwk.kmeext.ui.studio.rememberStudioState
import io.github.kazewwk.kmeext.ui.theme.KmeextTheme
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN")
class ManagerUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun resolvedLiquidInputBarSwitchIsOn() {
        val theme = Json.parseToJsonElement(
            """{"components":{"inputBar":{"background":{"type":"liquid"}}}}""",
        ).jsonObject
        val repository = FakeKmeextManager().scheme
        compose.setContent {
            KmeextTheme {
                val state = rememberStudioState(repository.active.value.overrides, repository, rememberCoroutineScope())
                MaterialPanel(PanelContext(state, theme, HostApp.QQ, { _, _ -> }, { _, _, _ -> }))
            }
        }
        compose.onNodeWithText("输入栏").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On),
        )
    }

    @Test fun labDisplayCanEnableMiniApps() {
        val manager = FakeKmeextManager()
        compose.setContent {
            KmeextTheme { KmeextApp(manager, startDestination = Routes.LAB, animateBackground = false) }
        }
        val toggle = compose.onNodeWithText("下拉进入小程序")
        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        toggle.performScrollTo().performClick()
        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        compose.runOnIdle { assertEquals(true, manager.kmeerLab.settings.value.display?.pullDownMiniApps) }
    }

    @Test fun chatPreviewReadsTheChatWallpaper() {
        val opened = AtomicBoolean()
        val assets = object : PreviewAssets {
            override fun open(path: String) = null.also { if (path == "a/chat.png") opened.set(true) }
            override fun exists(path: String) = path == "a/chat.png"
        }
        val theme = Json.parseToJsonElement(
            """{"surfaces":{"global":{"background":"#112244"},"chat":{"background":"a/chat.png"}}}""",
        ).jsonObject
        compose.setContent {
            KmeextTheme {
                MockHostScreen(parsePreviewStyle(theme), HostApp.QQ, PreviewPage.CHAT, assets, Modifier.size(240.dp, 480.dp), animate = false)
            }
        }
        compose.waitUntil(3_000) { opened.get() }
    }
}
