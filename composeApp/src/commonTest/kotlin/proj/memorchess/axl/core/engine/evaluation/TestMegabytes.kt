package proj.memorchess.axl.core.engine.evaluation

import io.kotest.matchers.shouldBe
import kotlin.test.Test

class TestMegabytes {

  private fun shown(bytes: Long): Pair<Long, Int> =
    Megabytes.of(bytes).let { it.whole to it.tenths }

  @Test
  fun zeroIsZero() {
    shown(0) shouldBe (0L to 0)
  }

  @Test
  fun oneByteShowsAsATenth() {
    shown(1) shouldBe (0L to 1)
  }

  @Test
  fun justBelowHalfATenthShowsAsATenth() {
    shown(49_999) shouldBe (0L to 1)
  }

  @Test
  fun halfATenthRoundsUpToATenth() {
    shown(50_000) shouldBe (0L to 1)
  }

  @Test
  fun justBelowOneAndAHalfTenthsRoundsDown() {
    shown(149_999) shouldBe (0L to 1)
  }

  @Test
  fun oneAndAHalfTenthsRoundsUp() {
    shown(150_000) shouldBe (0L to 2)
  }

  @Test
  fun smallNetwork() {
    shown(3_519_630) shouldBe (3L to 5)
  }

  @Test
  fun bigNetwork() {
    shown(108_919_594) shouldBe (108L to 9)
  }

  @Test
  fun bothNetworks() {
    shown(112_439_224) shouldBe (112L to 4)
  }

  @Test
  fun justBelowTheCarryRoundsDown() {
    shown(999_949_999) shouldBe (999L to 9)
  }

  @Test
  fun roundingCarriesIntoTheWholePart() {
    shown(999_950_000) shouldBe (1000L to 0)
  }

  @Test
  fun largeValue() {
    shown(10_000_000_000) shouldBe (10_000L to 0)
  }
}
