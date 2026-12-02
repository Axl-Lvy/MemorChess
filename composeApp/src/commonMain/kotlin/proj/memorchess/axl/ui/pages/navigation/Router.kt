package proj.memorchess.axl.ui.pages.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.toRoute
import kotlin.reflect.typeOf
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.ui.components.navigation.NavigationBarItemContent
import proj.memorchess.axl.ui.components.navigation.wipeReveal
import proj.memorchess.axl.ui.pages.Explore
import proj.memorchess.axl.ui.pages.RepertoireLibrary
import proj.memorchess.axl.ui.pages.RepertoireView
import proj.memorchess.axl.ui.pages.Settings
import proj.memorchess.axl.ui.pages.Today
import proj.memorchess.axl.ui.pages.Training
import proj.memorchess.axl.ui.theme.KineticMotion

/** A route string's ordinal and whether it is one of the bottom nav tab destinations. */
private data class RouteClass(val ordinal: Int, val isTabRoute: Boolean)

/**
 * Maps a raw destination route to its tab ordinal. Only [NavigationBarItemContent] entries count as
 * tabs. The repertoire viewer shares Library's ordinal for wipe direction, and any other route
 * falls back to Training's.
 */
private fun classifyRoute(route: String): RouteClass {
  val tabItem =
    NavigationBarItemContent.entries.firstOrNull {
      route.contains(it.destination.getLabel(), ignoreCase = true)
    }
  if (tabItem != null) return RouteClass(tabItem.index, isTabRoute = true)
  return if (route.contains("repertoireview", ignoreCase = true))
    RouteClass(NavigationBarItemContent.Library.index, isTabRoute = false)
  else RouteClass(NavigationBarItemContent.Training.index, isTabRoute = false)
}

/**
 * Position of this entry's destination along the navigation bar, which sets the wipe direction.
 * Tolerates the explore route's query suffix.
 */
internal fun NavBackStackEntry.routeOrdinal(): Int =
  classifyRoute(destination.route.orEmpty()).ordinal

/**
 * Whether a navigation between [fromRoute] and [toRoute] (raw destination route strings) stays
 * within the bottom nav tab destinations declared by [NavigationBarItemContent].
 */
internal fun isTabToTabTransition(fromRoute: String, toRoute: String): Boolean =
  classifyRoute(fromRoute).isTabRoute && classifyRoute(toRoute).isTabRoute

/**
 * Tab [Route] named by a wasmJs `location.hash` such as `#library`, falling back to
 * [Route.TodayRoute].
 */
internal fun routeFromHash(hash: String): Route {
  val serialName = hash.removePrefix("#").substringBefore('?')
  return NavigationBarItemContent.entries
    .map { it.destination }
    .firstOrNull { it.getLabel().equals(serialName, ignoreCase = true) } ?: Route.TodayRoute
}

/**
 * Enter transition for a push between two back stack entries: [KineticMotion.tabEnter]'s slide and
 * fade when both ends are bottom nav tabs, otherwise the plain curtain [KineticMotion.holdEnter].
 */
private fun tabAwareEnter(from: NavBackStackEntry, to: NavBackStackEntry): EnterTransition =
  if (isTabToTabTransition(from.destination.route.orEmpty(), to.destination.route.orEmpty()))
    KineticMotion.tabEnter(fromRight = to.routeOrdinal() > from.routeOrdinal())
  else KineticMotion.holdEnter()

/**
 * Exit transition mirroring [tabAwareEnter]: a fade alone between two tabs, otherwise the plain
 * curtain hold.
 */
private fun tabAwareExit(from: NavBackStackEntry, to: NavBackStackEntry): ExitTransition =
  if (isTabToTabTransition(from.destination.route.orEmpty(), to.destination.route.orEmpty()))
    KineticMotion.tabExit()
  else KineticMotion.holdExit()

/**
 * Full-size [Box] around [content], wipe-revealed per [revealFromRight] unless [tabToTabTransition]
 * is true, in which case [tabAwareEnter]/[tabAwareExit] already handle the motion and no wipe is
 * layered on top.
 */
@Composable
private fun AnimatedVisibilityScope.RevealBox(
  tabToTabTransition: Boolean,
  revealFromRight: Boolean,
  content: @Composable () -> Unit,
) {
  val revealModifier = if (tabToTabTransition) Modifier else wipeReveal(revealFromRight)
  Box(modifier = Modifier.fillMaxSize().then(revealModifier)) { content() }
}

/**
 * Renders the navigation graph. Screens change with a curtain wipe, except between two bottom nav
 * tabs, which slide and fade.
 *
 * @param startDestination Initial route. wasmJs seeds it from the URL hash.
 */
@Composable
fun Router(
  navController: NavHostController,
  modifier: Modifier = Modifier,
  startDestination: Route = Route.TodayRoute,
) {
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route.orEmpty()
  val currentOrdinal = backStackEntry?.routeOrdinal() ?: 1
  val currentEntryId = backStackEntry?.id
  var previousRoute by remember { mutableStateOf(currentRoute) }
  var previousOrdinal by remember { mutableStateOf(currentOrdinal) }
  var previousEntryId by remember { mutableStateOf(currentEntryId) }
  var revealFromRight by remember { mutableStateOf(true) }
  var tabToTabTransition by remember { mutableStateOf(false) }
  // Freeze the direction when the ordinal changes so the whole wipe runs one way. Library and
  // RepertoireView share an ordinal, so the direction holds between them.
  if (currentOrdinal != previousOrdinal) {
    revealFromRight = currentOrdinal > previousOrdinal
    previousOrdinal = currentOrdinal
  }
  // Keyed on the entry id, not the route string, which every instance of a destination shares.
  if (currentEntryId != previousEntryId) {
    tabToTabTransition = isTabToTabTransition(previousRoute, currentRoute)
    previousRoute = currentRoute
    previousEntryId = currentEntryId
  }

  NavHost(
    navController = navController,
    startDestination = startDestination,
    modifier = modifier,
    enterTransition = { tabAwareEnter(initialState, targetState) },
    exitTransition = { tabAwareExit(initialState, targetState) },
    popEnterTransition = { tabAwareEnter(initialState, targetState) },
    popExitTransition = { tabAwareExit(initialState, targetState) },
  ) {
    composable<Route.TodayRoute> { RevealBox(tabToTabTransition, revealFromRight) { Today() } }
    composable<Route.TrainingRoute> {
      val repertoireId = it.toRoute<Route.TrainingRoute>().repertoireId
      RevealBox(tabToTabTransition, revealFromRight) { Training(repertoireId) }
    }
    composable<Route.LibraryRoute> {
      RevealBox(tabToTabTransition, revealFromRight) { RepertoireLibrary() }
    }
    composable<Route.RepertoireViewRoute> {
      val repertoireId = it.toRoute<Route.RepertoireViewRoute>().repertoireId
      RevealBox(tabToTabTransition, revealFromRight) { RepertoireView(repertoireId) }
    }
    composable<Route.SettingsRoute> {
      RevealBox(tabToTabTransition, revealFromRight) { Settings() }
    }
    composable<Route.ExploreRoute>(typeMap = EXPLORE_TYPE_MAP) {
      val route = it.toRoute<Route.ExploreRoute>()
      RevealBox(tabToTabTransition, revealFromRight) { Explore(route.position, route.repertoireId) }
    }
  }
}

private val EXPLORE_TYPE_MAP = mapOf(typeOf<PositionKey?>() to PositionKeyNavType)
