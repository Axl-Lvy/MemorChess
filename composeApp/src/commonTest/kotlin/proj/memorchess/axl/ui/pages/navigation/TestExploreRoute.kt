package proj.memorchess.axl.ui.pages.navigation

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.testpositions.TestPositions

class TestExploreRoute {

  private val keyWithUrlSafeCharacters =
    TestPositions.distinct(500).first { it.toBase64().any { c -> c == '-' || c == '_' } }

  @Test
  fun defaultRouteOpensTheStart() {
    Route.ExploreRoute.DEFAULT.position shouldBe PositionKey.START_POSITION
  }

  @Test
  fun navTypeRoundTripsAKeyThroughItsUrlValue() {
    val value = PositionKeyNavType.serializeAsValue(keyWithUrlSafeCharacters)

    PositionKeyNavType.parseValue(value) shouldBe keyWithUrlSafeCharacters
  }

  @Test
  fun navTypeRoundTripsNoPositionThroughItsUrlValue() {
    val value = PositionKeyNavType.serializeAsValue(null)

    PositionKeyNavType.parseValue(value).shouldBeNull()
  }

  @Test
  fun navTypeReadsAnInvalidUrlValueAsNoPosition() {
    PositionKeyNavType.parseValue("not-a-key").shouldBeNull()
  }
}
