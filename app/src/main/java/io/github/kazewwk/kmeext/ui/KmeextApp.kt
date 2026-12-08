package io.github.kazewwk.kmeext.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.KmeextManager
import io.github.kazewwk.kmeext.ui.home.HomeScreen
import io.github.kazewwk.kmeext.ui.library.LibraryScreen
import io.github.kazewwk.kmeext.ui.library.ThemeDetailScreen
import io.github.kazewwk.kmeext.ui.settings.LogsScreen
import io.github.kazewwk.kmeext.ui.settings.DrawerHelpScreen
import io.github.kazewwk.kmeext.ui.settings.SettingsScreen
import io.github.kazewwk.kmeext.ui.studio.StudioScreen
import io.github.kazewwk.kmeext.ui.theme.AuroraBackground
import io.github.kazewwk.kmeext.ui.theme.GlassLevel
import io.github.kazewwk.kmeext.ui.theme.Space
import io.github.kazewwk.kmeext.ui.theme.Kmeext
import io.github.kazewwk.kmeext.ui.theme.glass

import io.github.kazewwk.kmeext.manager.api.KmeerModule
import io.github.kazewwk.kmeext.ui.library.KmeerModuleScreen
import io.github.kazewwk.kmeext.ui.library.KmeerScanScreen
import io.github.kazewwk.kmeext.ui.library.KmeerDiyScreen
import io.github.kazewwk.kmeext.ui.settings.KmeerLabScreen
import io.github.kazewwk.kmeext.ui.settings.AboutScreen
import kotlinx.coroutines.flow.collectLatest

val LocalManager = staticCompositionLocalOf<KmeextManager> { error("KmeextManager not provided") }
val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState> { error("SnackbarHostState not provided") }

enum class TopDestination(
    val route: String,
    @StringRes val label: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Home("home", R.string.nav_home, Icons.Outlined.AutoAwesome, Icons.Rounded.AutoAwesome),
    Library("library", R.string.nav_library, Icons.Outlined.Palette, Icons.Rounded.Palette),
    Studio("studio", R.string.nav_studio, Icons.Outlined.Brush, Icons.Rounded.Brush),
    Settings("settings", R.string.nav_settings, Icons.Outlined.Tune, Icons.Rounded.Tune),
}

object Routes {
    const val THEME_DETAIL = "theme/{id}"
    const val LOGS = "logs"
    const val MODULE = "module/{host}"
    const val SCAN = "scan"
    const val DIY = "diy"
    const val LAB = "kmeerLab"
    const val ABOUT = "about"
    const val OPEN_THEME_PICKER = "openThemePicker"
    const val DRAWER_HELP = "drawer-help"
    const val OPEN_KMEER_IMPORT = "openKmeerImport"
    fun module(module: KmeerModule) = "module/${module.host}"
    fun themeDetail(id: String) = "theme/$id"
}

/** Height the floating bar occupies, so scrolling content can pad its bottom edge. */
val BottomBarSpace = 96.dp

@Composable
fun KmeextApp(
    manager: KmeextManager,
    startDestination: String = TopDestination.Home.route,
    animateBackground: Boolean = true,
    navController: NavHostController = rememberNavController(),
    onCloseStartDestination: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    val labResetMessage = stringResource(R.string.theme_switch_lab_defaults_restored)
    LaunchedEffect(manager.scheme, labResetMessage) {
        manager.scheme.labOverridesReset.collectLatest { snackbar.showSnackbar(labResetMessage) }
    }
    CompositionLocalProvider(LocalManager provides manager, LocalSnackbar provides snackbar) {
        AuroraBackground(Modifier.fillMaxSize(), animate = animateBackground) {
            val backStack by navController.currentBackStackEntryAsState()
            val currentRoute = backStack?.destination?.route
            val showBar = TopDestination.entries.any { it.route == currentRoute } || currentRoute == null

            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 40 } },
                exitTransition = { fadeOut(tween(120)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(120)) + slideOutVertically(tween(160)) { it / 40 } },
            ) {
                composable(TopDestination.Home.route) {
                    HomeScreen(
                        onOpenStudio = { navController.navigateTop(TopDestination.Studio) },
                        onOpenLibrary = { navController.navigateTop(TopDestination.Library) },
                        onOpenLogs = { navController.navigate(Routes.LOGS) },
                    )
                }
                composable(TopDestination.Library.route) { entry ->
                    val openImport by entry.savedStateHandle
                        .getStateFlow(Routes.OPEN_KMEER_IMPORT, false).collectAsStateWithLifecycle()
                    val openPicker by entry.savedStateHandle
                        .getStateFlow(Routes.OPEN_THEME_PICKER, false).collectAsStateWithLifecycle()
                    LibraryScreen(
                        onOpenTheme = { navController.navigate(Routes.themeDetail(it)) },
                        openKmeerImport = openImport,
                        onKmeerImportOpened = { entry.savedStateHandle[Routes.OPEN_KMEER_IMPORT] = false },
                        openThemePicker = openPicker,
                        onThemePickerOpened = { entry.savedStateHandle[Routes.OPEN_THEME_PICKER] = false },
                        onOpenModule = { navController.navigate(Routes.module(it)) },
                        onOpenScan = { navController.navigate(Routes.SCAN) },
                        onOpenDiy = { navController.navigate(Routes.DIY) },
                    )
                }
                composable(TopDestination.Studio.route) { StudioScreen() }
                composable(TopDestination.Settings.route) {
                    SettingsScreen(
                        onOpenLogs = { navController.navigate(Routes.LOGS) },
                        onOpenLab = { navController.navigate(Routes.LAB) },
                        onOpenAbout = { navController.navigate(Routes.ABOUT) },
                    )
                }
                composable(Routes.MODULE) { entry ->
                    val module = KmeerModule.entries.firstOrNull { it.host == entry.arguments?.getString("host") }
                    if (module != null) KmeerModuleScreen(
                        module, onBack = {
                            if (!navController.popBackStack()) onCloseStartDestination()
                        },
                        onTheme = { navController.navigate(Routes.themeDetail(it)) },
                        onImport = {
                            if (!navController.popBackStack(TopDestination.Library.route, inclusive = false)) {
                                navController.navigateTop(TopDestination.Library)
                            }
                            navController.getBackStackEntry(TopDestination.Library.route)
                                .savedStateHandle[Routes.OPEN_THEME_PICKER] = true
                        },
                    )
                }
                composable(Routes.SCAN) { KmeerScanScreen { navController.popBackStack() } }
                composable(Routes.DIY) {
                    KmeerDiyScreen(
                        onBack = { navController.popBackStack() },
                        onStudio = { navController.navigateTop(TopDestination.Studio) },
                    )
                }
                composable(Routes.LAB) {
                    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
                    KmeerLabScreen {
                        if (navController.previousBackStackEntry != null) navController.popBackStack()
                        else activity?.finish()
                    }
                }
                composable(Routes.ABOUT) { AboutScreen { navController.popBackStack() } }
                composable(Routes.DRAWER_HELP) { DrawerHelpScreen() }
                composable(Routes.THEME_DETAIL) { entry ->
                    ThemeDetailScreen(
                        themeId = entry.arguments?.getString("id").orEmpty(),
                        onBack = { navController.popBackStack() },
                        onOpenStudio = { navController.navigateTop(TopDestination.Studio) },
                        onOpenKmeerImport = {
                            if (!navController.popBackStack(TopDestination.Library.route, inclusive = false)) {
                                navController.navigateTop(TopDestination.Library)
                            }
                            navController.getBackStackEntry(TopDestination.Library.route)
                                .savedStateHandle[Routes.OPEN_KMEER_IMPORT] = true
                        },
                    )
                }
                composable(
                    Routes.LOGS,
                    enterTransition = { EnterTransition.None + fadeIn(tween(220)) },
                    exitTransition = { ExitTransition.None + fadeOut(tween(120)) },
                ) {
                    LogsScreen(onBack = { navController.popBackStack() })
                }
            }

            // Soft fade so list content dissolves before it reaches the floating bar.
            AnimatedVisibility(
                visible = showBar,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(120)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(BottomBarSpace + 48.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Kmeext.colors.window.copy(alpha = 0.92f)))),
                )
            }

            AnimatedVisibility(
                visible = showBar,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
                exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { it / 2 },
            ) {
                FloatingNavBar(
                    current = currentRoute ?: startDestination,
                    onSelect = { navController.navigateTop(it) },
                )
            }

            SnackbarHost(
                snackbar,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (showBar) BottomBarSpace else Space.m),
            ) { data ->
                val colors = MaterialTheme.colorScheme
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurface,
                    actionColor = colors.onSurface,
                    actionContentColor = colors.onSurface,
                    dismissActionContentColor = colors.onSurface,
                )
            }
        }
    }
}

private fun NavHostController.navigateTop(dest: TopDestination) {
    navigate(dest.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun FloatingNavBar(current: String, onSelect: (TopDestination) -> Unit) {
    val colors = Kmeext.colors
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = Space.xl, vertical = Space.s)
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(28.dp), ambientColor = colors.accent.copy(alpha = 0.18f), spotColor = colors.accent.copy(alpha = 0.18f))
            .glass(colors, RoundedCornerShape(28.dp), GlassLevel.Bar)
            .padding(Space.xxs + 2.dp),
        horizontalArrangement = Arrangement.spacedBy(Space.xxs),
    ) {
        TopDestination.entries.forEach { dest ->
            val selected = dest.route == current
            val bg by animateColorAsState(if (selected) colors.accentSoft else colors.accentSoft.copy(alpha = 0f), label = "nav-bg")
            val fg by animateColorAsState(if (selected) colors.accent else colors.textSecondary, label = "nav-fg")
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(bg)
                    .semantics { this.selected = selected }
                    .clickable(role = Role.Tab) { onSelect(dest) }
                    .padding(vertical = Space.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    if (selected) dest.selectedIcon else dest.icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(22.dp),
                )
                Box(Modifier.height(2.dp))
                Text(stringResource(dest.label), style = MaterialTheme.typography.labelSmall, color = fg)
            }
        }
    }
}

/** Standard content padding for top-level scrolling screens. */
@Composable
fun screenPadding(top: androidx.compose.ui.unit.Dp = 0.dp): PaddingValues =
    PaddingValues(start = Space.m, end = Space.m, top = top, bottom = BottomBarSpace + Space.xl)
