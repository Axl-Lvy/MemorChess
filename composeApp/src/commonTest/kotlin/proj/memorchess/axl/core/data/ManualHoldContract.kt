package proj.memorchess.axl.core.data

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.START

/**
 * How every [DatabaseQueryManager] stores manual holds: their own stamped rows, independent of the
 * positions and moves. Each backend runs it through a subclass.
 */
abstract class ManualHoldContract {

  /** A manager over an empty store. */
  protected abstract suspend fun freshManager(): DatabaseQueryManager

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  private fun hold(
    origin: PositionKey = START,
    destination: PositionKey = AFTER_E4,
    move: String = "e4",
    marking: MoveMarking = MoveMarking.TO_REMEMBER,
    isDeleted: Boolean = false,
    seq: Long = 1L,
    device: DeviceId = TEST_DEVICE,
  ) =
    DataManualHold(
      origin = origin,
      destination = destination,
      move = move,
      marking = marking,
      isDeleted = isDeleted,
      updatedAt = now,
      originDevice = device,
      deviceSeq = DeviceSeq(seq),
    )

  private val deleter = DeviceId("deleter")

  private fun node(
    key: PositionKey,
    previous: List<DataMove> = emptyList(),
    next: List<DataMove> = emptyList(),
  ) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(previous, next),
      cardState = CardState(now, null, null, 0.0, 0.0, 0, 0),
      updatedAt = now,
      createdAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  /** Stores START and AFTER_E4 joined by an unheld e4, as a move only a tag holds. */
  private suspend fun DatabaseQueryManager.insertUnheldE4() {
    val move =
      DataMove(
        START,
        AFTER_E4,
        "e4",
        marking = MoveMarking.TO_REMEMBER,
        createdAt = now,
      )
    insertNodes(node(START, next = listOf(move)), node(AFTER_E4, previous = listOf(move)))
  }

  private fun deleterTombstone() =
    hold(isDeleted = true, marking = MoveMarking.TO_COUNTER, seq = 7L, device = deleter)

  @Test
  fun deletingAMoveWritesAHoldTombstoneEvenWithoutAHold() = runTest {
    val manager = freshManager()
    manager.insertUnheldE4()

    manager.deleteMove(START, "e4", deleter, DeviceSeq(7L), now)

    manager.getHoldIncludingDeleted(START, AFTER_E4) shouldBe deleterTombstone()
  }

  @Test
  fun deletingAMoveRemovesItsRow() = runTest {
    val manager = freshManager()
    manager.insertUnheldE4()

    manager.deleteMove(START, "e4", deleter, DeviceSeq(7L), now)

    manager.getPositionIncludingDeleted(START)!!.previousAndNextMoves.nextMoves shouldBe emptyMap()
  }

  @Test
  fun removingADerivedMoveQueuesNothing() = runTest {
    val manager = freshManager()
    manager.insertUnheldE4()
    manager.clearDirty(manager.getOutbox())

    manager.removeDerivedMove(START, AFTER_E4)

    manager.getPositionIncludingDeleted(START)!!.previousAndNextMoves.nextMoves shouldBe emptyMap()
    manager.getOutbox() shouldBe emptyList()
  }

  @Test
  fun deletingAPositionTombstonesTheHoldsOfItsMoves() = runTest {
    val manager = freshManager()
    manager.insertUnheldE4()
    manager.insertHold(hold())

    manager.deletePosition(AFTER_E4, deleter, DeviceSeq(7L), now)

    manager.getHoldIncludingDeleted(START, AFTER_E4) shouldBe deleterTombstone()
  }

  @Test
  fun deletingAPositionTombstonesAHoldWithoutAMoveRow() = runTest {
    val manager = freshManager()
    manager.insertNodes(node(AFTER_E4))
    manager.applyRemoteHold(hold())

    manager.deletePosition(AFTER_E4, deleter, DeviceSeq(7L), now)

    manager.getHoldIncludingDeleted(START, AFTER_E4) shouldBe deleterTombstone()
    manager.getOutbox().map { it.key } shouldContain DirtyKey.EdgeKey(START, AFTER_E4)
  }

  @Test
  fun anInsertedHoldRoundTrips() = runTest {
    val manager = freshManager()

    manager.insertHold(hold(seq = 9L))

    manager.getHold(START, AFTER_E4) shouldBe hold(seq = 9L)
  }

  @Test
  fun insertingAHoldQueuesItsEdge() = runTest {
    val manager = freshManager()

    manager.insertHold(hold(seq = 9L))

    manager.getOutbox() shouldBe
      listOf(OutboxEntry(DirtyKey.EdgeKey(START, AFTER_E4), DeviceSeq(9L)))
  }

  @Test
  fun applyingARemoteHoldQueuesNothing() = runTest {
    val manager = freshManager()

    manager.applyRemoteHold(hold())

    manager.getOutbox() shouldBe emptyList()
  }

  @Test
  fun aTombstoneIsHiddenFromGetHoldButNotFromGetHoldIncludingDeleted() = runTest {
    val manager = freshManager()

    manager.applyRemoteHold(hold(isDeleted = true, marking = MoveMarking.TO_COUNTER))

    manager.getHold(START, AFTER_E4) shouldBe null
    manager.getHoldIncludingDeleted(START, AFTER_E4) shouldBe
      hold(isDeleted = true, marking = MoveMarking.TO_COUNTER)
  }

  @Test
  fun aHoldNeedsNoStoredPosition() = runTest {
    val manager = freshManager()

    manager.insertHold(hold())

    manager.getPositionIncludingDeleted(START) shouldBe null
    manager.getHold(START, AFTER_E4) shouldBe hold()
  }

  @Test
  fun holdsTouchingSeesBothDirectionsAndSkipsTombstones() = runTest {
    val manager = freshManager()
    val incoming = hold()
    val outgoing =
      hold(
        origin = AFTER_E4,
        destination = AFTER_E4_E5,
        move = "e5",
        marking = MoveMarking.TO_COUNTER,
      )
    manager.applyRemoteHold(incoming)
    manager.applyRemoteHold(outgoing)
    manager.applyRemoteHold(hold(origin = AFTER_E4_E5, destination = AFTER_E4, isDeleted = true))

    val touching = manager.getHoldsTouching(AFTER_E4)

    touching shouldContainExactlyInAnyOrder listOf(incoming, outgoing)
  }

  @Test
  fun anEraseStampTombstoneKeepsItsStamp() = runTest {
    val manager = freshManager()
    manager.insertHold(hold())

    manager.applyRemoteHold(
      hold(
        isDeleted = true,
        marking = MoveMarking.TO_COUNTER,
        seq = DeviceSeq.ERASE.value,
        device = DeviceId.ERASE_ORIGIN,
      ),
    )

    val stored = manager.getHoldIncludingDeleted(START, AFTER_E4)!!
    stored.originDevice shouldBe DeviceId.ERASE_ORIGIN
    stored.deviceSeq shouldBe DeviceSeq.ERASE
  }

  @Test
  fun eraseAllRemovesHolds() = runTest {
    val manager = freshManager()
    manager.insertHold(hold())

    manager.eraseAll()

    manager.getHoldIncludingDeleted(START, AFTER_E4) shouldBe null
  }
}
