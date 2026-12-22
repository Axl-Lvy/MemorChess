package proj.memorchess.axl.core.graph

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking

class TestMoveHolders {

  @Test
  fun noHolderLeavesTheMoveUnclassified() {
    effectiveMarking(null, emptyList()) shouldBe EdgeMarking.Unclassified
  }

  @Test
  fun aSingleInstallToCounterGivesToCounter() {
    effectiveMarking(null, listOf(MoveMarking.TO_COUNTER)) shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun aSingleInstallToRememberGivesToRemember() {
    effectiveMarking(null, listOf(MoveMarking.TO_REMEMBER)) shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun toRememberBeatsToCounterAmongInstalls() {
    effectiveMarking(null, listOf(MoveMarking.TO_COUNTER, MoveMarking.TO_REMEMBER)) shouldBe
      MoveMarking.TO_REMEMBER
  }

  @Test
  fun ownMarkingWins() {
    effectiveMarking(MoveMarking.TO_COUNTER, listOf(MoveMarking.TO_REMEMBER)) shouldBe
      MoveMarking.TO_COUNTER
  }

  @Test
  fun ownMarkingAlone() {
    effectiveMarking(MoveMarking.TO_REMEMBER, emptyList()) shouldBe MoveMarking.TO_REMEMBER
  }
}
