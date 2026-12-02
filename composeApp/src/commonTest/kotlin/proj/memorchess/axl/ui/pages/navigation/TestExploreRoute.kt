package proj.memorchess.axl.ui.pages.navigation

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.testpositions.TestPositions

class TestExploreRoute {

  @Test
  fun routeRoundTripsAKey() {
    val key = TestPositions.distinct(500).first { it.toBase64().any { c -> c == '-' || c == '_' } }

    PositionKey.fromBase64OrNull(Route.ExploreRoute.from(key).position!!) shouldBe key
  }

  @Test
  fun defaultRouteOpensTheStart() {
    PositionKey.fromBase64OrNull(Route.ExploreRoute.DEFAULT.position!!) shouldBe
      PositionKey.START_POSITION
  }
}
