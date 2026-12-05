package proj.memorchess.axl.core.data

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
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
    isGood: Boolean = true,
    isDeleted: Boolean = false,
    seq: Long = 1L,
    device: DeviceId = TEST_DEVICE,
  ) =
    DataManualHold(
      origin = origin,
      destination = destination,
      move = move,
      isGood = isGood,
      isDeleted = isDeleted,
      updatedAt = now,
      originDevice = device,
      deviceSeq = DeviceSeq(seq),
    )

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

    manager.applyRemoteHold(hold(isDeleted = true, isGood = false))

    manager.getHold(START, AFTER_E4) shouldBe null
    manager.getHoldIncludingDeleted(START, AFTER_E4) shouldBe hold(isDeleted = true, isGood = false)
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
    val outgoing = hold(origin = AFTER_E4, destination = AFTER_E4_E5, move = "e5", isGood = false)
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
        isGood = false,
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
