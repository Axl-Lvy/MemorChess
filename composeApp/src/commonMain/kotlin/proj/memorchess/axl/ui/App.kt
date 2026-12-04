package proj.memorchess.axl.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.compose.rememberNavController
import kotlin.time.Duration
import org.koin.compose.KoinApplication
import org.koin.compose.koinInject
import org.koin.dsl.koinConfiguration
import proj.memorchess.axl.core.config.MINIMUM_LOADING_TIME_SETTING
import proj.memorchess.axl.core.sync.SyncEngine
import proj.memorchess.axl.core.update.AppUpdateController
import proj.memorchess.axl.initKoinModules
import proj.memorchess.axl.ui.components.loading.LoadingWidget
import proj.memorchess.axl.ui.components.navigation.BottomNavigationBar
import proj.memorchess.axl.ui.components.navigation.KineticDesktopRail
import proj.memorchess.axl.ui.components.navigation.KineticSideBar
import proj.memorchess.axl.ui.components.navigation.KineticTopBar
import proj.memorchess.axl.ui.components.navigation.NavigationBarItemContent
import proj.memorchess.axl.ui.components.update.UpdateDialog
import proj.memorchess.axl.ui.layout.MainLayout
import proj.memorchess.axl.ui.pages.navigation.DelegateNavigator
import proj.memorchess.axl.ui.pages.navigation.LocalNavigator
import proj.memorchess.axl.ui.pages.navigation.Navigator
import proj.memorchess.axl.ui.pages.navigation.Route
import proj.memorchess.axl.ui.pages.navigation.Router
import proj.memorchess.axl.ui.theme.AppTheme
import proj.memorchess.axl.ui.theme.LocalKineticTypography
import proj.memorchess.axl.ui.theme.fontFamilies

/** Starts Koin with the process-scoped modules, then renders [App]. */
@Composable
fun KoinStarterApp() {
  KoinApplication(configuration = koinConfiguration { modules(*initKoinModules()) }) { App() }
}

/**
 * Renders the top level chrome and the [Router]. The [Navigator] is composition scoped, not a Koin
 * singleton, which avoided init order races. It is provided through [LocalNavigator].
 *
 * @param startRoute Initial route. Defaults to [Route.TodayRoute]; wasmJs reads it from the URL.
 * @param onNavHostReady Invoked once the [Navigator] is ready; wasmJs binds browser history here.
 */
@Composable
fun App(startRoute: Route = Route.TodayRoute, onNavHostReady: suspend (Navigator) -> Unit = {}) {
  MINIMUM_LOADING_TIME_SETTING.setValue(Duration.ZERO)
  val syncEngine: SyncEngine = koinInject()
  LaunchedEffect(Unit) { syncEngine.start() }
  val updateController: AppUpdateController = koinInject()
  LaunchedEffect(Unit) { updateController.checkOnStart() }
  // Acknowledge on resume so the tombstone watermark keeps moving, on every platform.
  LifecycleResumeEffect(Unit) {
    syncEngine.onAppForeground()
    onPauseOrDispose {}
  }
  val navController = rememberNavController()
  val navigator = remember(navController) { DelegateNavigator(navController) }
  CompositionLocalProvider(LocalNavigator provides navigator) {
    AppTheme {
      val navBackStackEntry by navigator.currentBackStackEntryAsState()
      val currentRoute =
        navBackStackEntry?.destination?.route?.substringBefore("?") ?: Route.TodayRoute.getLabel()
      val sortedNavItems = remember { NavigationBarItemContent.entries.sortedBy { it.index } }
      // Same tags as the bottom bar; MainLayout shows only one of the two, so they never collide.
      val railItemModifier: (NavigationBarItemContent) -> Modifier = {
        Modifier.testTag("bottom_navigation_bar_item_${it.destination.getLabel()}")
      }
      // Gate the tree on font resolution: the first frame can paint text before the families load.
      val fontFamilyResolver = LocalFontFamilyResolver.current
      val fontFamilies = LocalKineticTypography.current.fontFamilies()
      LoadingWidget(
        suspendingFunction = { fontFamilies.forEach { fontFamilyResolver.preload(it) } },
      ) {
        MainLayout(
          topBar = {
            // Only composed on narrow portrait. Wide windows show the desktop rail instead.
            KineticTopBar(
              navItems = emptyList(),
              activeRoute = currentRoute,
              onNavigate = {},
              compact = true,
            )
          },
          bottomBar = { BottomNavigationBar(currentRoute, NavigationBarItemContent.entries) },
          sideBar = {
            KineticSideBar(
              items = sortedNavItems,
              currentRoute = currentRoute,
              onSelect = { navigator.navigateTo(it.destination) },
              itemModifier = railItemModifier,
            )
          },
          desktopRail = {
            KineticDesktopRail(
              items = sortedNavItems,
              currentRoute = currentRoute,
              onSelect = { navigator.navigateTo(it.destination) },
              itemModifier = railItemModifier,
            )
          },
        ) { innerPadding ->
          Router(
            modifier = Modifier.padding(innerPadding),
            navController = navController,
            startDestination = startRoute,
          )
        }
      }
      UpdateDialog(updateController)
      LaunchedEffect(navigator) { onNavHostReady(navigator) }
    }
  }
}
