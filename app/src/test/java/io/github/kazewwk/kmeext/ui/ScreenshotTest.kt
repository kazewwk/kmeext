package io.github.kazewwk.kmeext.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.kazewwk.kmeext.manager.api.Adaptation
import io.github.kazewwk.kmeext.manager.api.FrameworkState
import io.github.kazewwk.kmeext.manager.api.SafeModeState
import io.github.kazewwk.kmeext.manager.fake.FakeKmeextManager
import io.github.kazewwk.kmeext.ui.studio.StudioCategory
import io.github.kazewwk.kmeext.ui.studio.StudioScreen
import io.github.kazewwk.kmeext.ui.theme.AuroraBackground
import io.github.kazewwk.kmeext.ui.theme.KmeextTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Modifier
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the manager screens on the JVM so the UI can be reviewed without a device.
 * Output goes to app/build/screenshots/. Run `./gradlew :app:testModernDebugUnitTest --tests '*ScreenshotTest*'`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun shoot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { KmeextTheme(dark = dark) { content() } }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("build/screenshots/$name-${if (dark) "dark" else "light"}.png")
    }

    private fun app(start: String, manager: FakeKmeextManager = FakeKmeextManager()): @Composable () -> Unit = {
        KmeextApp(manager, startDestination = start, animateBackground = false)
    }

    @Test fun homeLight() = shoot("home", false, app(TopDestination.Home.route))
    @Test fun homeDark() = shoot("home", true, app(TopDestination.Home.route))
    @Test fun homeInactive() = shoot("home-inactive", false, app(TopDestination.Home.route, FakeKmeextManager(frameworkState = FrameworkState.Inactive)))
    @Test fun homeNoHostReport() {
        val hosts = FakeKmeextManager.DefaultHosts.map {
            it.copy(lastSeenMillis = null, adaptation = Adaptation.Unknown, safeMode = SafeModeState.Normal)
        }
        shoot("home-no-host-report", false, app(TopDestination.Home.route, FakeKmeextManager(hosts = hosts)))
        compose.onAllNodesWithText("未收到宿主回报").assertCountEquals(2)
        compose.onAllNodesWithText("未收到回报的宿主可能未运行，或 Kmeext 被隐藏应用列表类模块隔离；主题推送不受影响。").assertCountEquals(1)
    }

    @Test fun homeFrameworkScopeCleared() {
        val framework = (FakeKmeextManager.DefaultFramework as FrameworkState.Active).copy(scope = emptySet())
        val manager = FakeKmeextManager(
            frameworkState = framework,
            hosts = FakeKmeextManager.DefaultHosts.map { it.copy(inScope = false) },
            scopeCleared = true,
        )
        shoot("home-framework-scope-cleared", false, app(TopDestination.Home.route, manager))
        compose.onNodeWithText("一键恢复").assertExists()
        compose.onNodeWithText("通常是模块停用期间重启手机导致。恢复会重新申请作用域并推送当前方案。").assertExists()
    }

    @Test fun settingsConfirmHostCleanup() {
        compose.setContent { KmeextTheme(dark = false) { app(TopDestination.Settings.route)() } }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToNode(hasText("清理宿主残留"))
        compose.onNodeWithText("清理宿主残留").performClick()
        compose.onNode(isDialog()).captureRoboImage("build/screenshots/settings-host-cleanup-confirm-light.png")
        compose.onNodeWithText("清理").assertExists()
    }

    @Test fun libraryLight() = shoot("library", false, app(TopDestination.Library.route))
    @Test fun libraryDark() = shoot("library", true, app(TopDestination.Library.route))
    @Test fun libraryEmpty() = shoot("library-empty", false, app(TopDestination.Library.route, FakeKmeextManager(themes = emptyList())))
    @Test fun detail() = shoot("detail", false, app(Routes.themeDetail("kmeext.sub.sakura")))
    @Test fun detailKmeer() = shoot("detail-kmeer", false, app(Routes.themeDetail("kmeer.import.starfall")))
    @Test fun detailKmeerDark() = shoot("detail-kmeer", true, app(Routes.themeDetail("kmeer.import.starfall")))
    @Test fun settingsLight() = shoot("settings", false, app(TopDestination.Settings.route))
    @Test fun settingsDark() = shoot("settings", true, app(TopDestination.Settings.route))
    @Test fun logs() = shoot("logs", false, app(Routes.LOGS))

    private fun studio(category: StudioCategory): @Composable () -> Unit = {
        val manager = FakeKmeextManager()
        CompositionLocalProvider(LocalManager provides manager, LocalSnackbar provides SnackbarHostState()) {
            AuroraBackground(Modifier.fillMaxSize(), animate = false) { StudioScreen(initialCategory = category) }
        }
    }

    @Test fun studioBackground() = shoot("studio-background", false, studio(StudioCategory.BACKGROUND))
    @Test fun studioMaterialDark() = shoot("studio-material", true, studio(StudioCategory.MATERIAL))
    @Test fun studioBubble() = shoot("studio-bubble", false, studio(StudioCategory.BUBBLE))
    @Test fun studioColors() = shoot("studio-colors", false, studio(StudioCategory.COLORS))
    @Test fun studioEffects() = shoot("studio-effects", false, studio(StudioCategory.EFFECTS))
    @Test fun studioSources() = shoot("studio-sources", false, studio(StudioCategory.SOURCES))
    @Test fun studioList() = shoot("studio-list", false, studio(StudioCategory.LIST))
    @Test fun studioIcons() = shoot("studio-icons", false, studio(StudioCategory.ICONS))
    @Test fun studioLayout() = shoot("studio-layout", false, studio(StudioCategory.LAYOUT))
    @Test fun studioPagesDark() = shoot("studio-pages", true, studio(StudioCategory.PAGES))
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-xhdpi")
class TabletScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun studioTablet() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            KmeextTheme(dark = false) {
                val manager = FakeKmeextManager()
                CompositionLocalProvider(LocalManager provides manager, LocalSnackbar provides SnackbarHostState()) {
                    AuroraBackground(Modifier.fillMaxSize(), animate = false) { StudioScreen(StudioCategory.MATERIAL) }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("build/screenshots/studio-tablet-light.png")
    }

    @Test fun homeTablet() {
        compose.mainClock.autoAdvance = false
        compose.setContent { KmeextTheme(dark = true) { KmeextApp(FakeKmeextManager(), animateBackground = false) } }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("build/screenshots/home-tablet-dark.png")
    }
}
