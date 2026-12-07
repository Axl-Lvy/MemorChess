package proj.memorchess.axl.core.data

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE

/** Tests for [DataNode], focused on its derived-column equality semantics. */
class TestDataNode {

  @Test
  fun derivedColumnsAreExcludedFromEquality() {
    val base =
      DataNode(
        PositionKey.START_POSITION,
        PreviousAndNextMoves(),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    val withDerived = base.copy(hasMoveToRemember = true, createdAt = Instant.fromEpochSeconds(123))
    withDerived shouldBe base
    withDerived.hashCode() shouldBe base.hashCode()
  }

  @Test
  fun omittedDepthDefaultsToTheSentinelThatSortsLastInTheNewCardQueue() {
    val node =
      DataNode(
        PositionKey.START_POSITION,
        PreviousAndNextMoves(),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    // nextDueNewCard orders by depth ascending, so an unset depth must be the largest value, not 0.
    node.depth shouldBe Int.MAX_VALUE
  }
}
