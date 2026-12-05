package io.github.kazewwk.velum.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.kazewwk.velum.manager.api.FrameworkState
import io.github.kazewwk.velum.manager.fake.FakeVelumManager
import io.github.kazewwk.velum.ui.studio.StudioCategory
import io.github.kazewwk.velum.ui.studio.StudioScreen
import io.github.kazewwk.velum.ui.theme.AuroraBackground
import io.github.kazewwk.velum.ui.theme.VelumTheme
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
        compose.setContent { VelumTheme(dark = dark) { content() } }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("build/screenshots/$name-${if (dark) "dark" else "light"}.png")
    }

    private fun app(start: String, manager: FakeVelumManager = FakeVelumManager()): @Composable () -> Unit = {
        VelumApp(manager, startDestination = start, animateBackground = false)
    }

    @Test fun homeLight() = shoot("home", false, app(TopDestination.Home.route))
    @Test fun homeDark() = shoot("home", true, app(TopDestination.Home.route))
    @Test fun homeInactive() = shoot("home-inactive", false, app(TopDestination.Home.route, FakeVelumManager(frameworkState = FrameworkState.Inactive)))
    @Test fun libraryLight() = shoot("library", false, app(TopDestination.Library.route))
    @Test fun libraryDark() = shoot("library", true, app(TopDestination.Library.route))
    @Test fun libraryEmpty() = shoot("library-empty", false, app(TopDestination.Library.route, FakeVelumManager(themes = emptyList())))
    @Test fun detail() = shoot("detail", false, app(Routes.themeDetail("velum.sub.sakura")))
    @Test fun detailKmeer() = shoot("detail-kmeer", false, app(Routes.themeDetail("kmeer.import.starfall")))
    @Test fun detailKmeerDark() = shoot("detail-kmeer", true, app(Routes.themeDetail("kmeer.import.starfall")))
    @Test fun settingsLight() = shoot("settings", false, app(TopDestination.Settings.route))
    @Test fun settingsDark() = shoot("settings", true, app(TopDestination.Settings.route))
    @Test fun logs() = shoot("logs", false, app(Routes.LOGS))

    private fun studio(category: StudioCategory): @Composable () -> Unit = {
        val manager = FakeVelumManager()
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
            VelumTheme(dark = false) {
                val manager = FakeVelumManager()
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
        compose.setContent { VelumTheme(dark = true) { VelumApp(FakeVelumManager(), animateBackground = false) } }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("build/screenshots/home-tablet-dark.png")
    }
}
