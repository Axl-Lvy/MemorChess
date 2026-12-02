package proj.memorchess.axl.core.data

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.testStamp
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.START

/**
 * How every [DatabaseQueryManager] stores a move's manual-hold stamp: absent, present, and the
 * server's erase stamp. Each backend runs it through a subclass.
 */
abstract class MoveHoldStampContract {

  /** A manager over an empty store. */
  protected abstract suspend fun freshManager(): DatabaseQueryManager

  private val now = Instant.parse("2026-01-01T00:00:00Z")
  private val origin = START
  private val destination = AFTER_E4
  private val eraseStamp = WriteStamp(DeviceId.ERASE_ORIGIN, DeviceSeq.ERASE)

  private fun move(holdStamp: WriteStamp?) =
    DataMove(
      origin,
      destination,
      "e4",
      isGood = true,
      ownIsGood = if (holdStamp == null) null else true,
      createdAt = now,
      updatedAt = now,
      holdStamp = holdStamp,
    )

  private fun node(key: PositionKey, previous: List<DataMove>, next: List<DataMove>) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(previous, next),
      cardState = CardState(now, null, null, 0.0, 0.0, 0, 0),
      updatedAt = now,
      createdAt = now,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  private suspend fun DatabaseQueryManager.insertJoinedBy(move: DataMove) =
    insertNodes(
      node(origin, emptyList(), listOf(move)),
      node(destination, listOf(move), emptyList()),
    )

  private suspend fun DatabaseQueryManager.storedMove(): DataMove =
    getPositionIncludingDeleted(origin)!!.previousAndNextMoves.nextMoves.getValue("e4")

  @Test
  fun moveWithoutHoldRoundTripsAsNull() = runTest {
    val manager = freshManager()

    manager.insertJoinedBy(move(holdStamp = null))

    manager.storedMove().holdStamp shouldBe null
  }

  @Test
  fun moveWithHoldRoundTripsItsStamp() = runTest {
    val manager = freshManager()

    manager.insertJoinedBy(move(holdStamp = testStamp(9L)))

    manager.storedMove().holdStamp shouldBe testStamp(9L)
  }

  @Test
  fun deletingAPositionStampsAnIncomingMoveThatHadNoStamp() = runTest {
    val manager = freshManager()
    manager.insertJoinedBy(move(holdStamp = null))
    val deleter = WriteStamp(DeviceId("deleter"), DeviceSeq(7L))

    manager.deletePosition(destination, deleter.originDevice, deleter.deviceSeq)

    manager.storedMove().holdStamp shouldBe deleter
  }

  @Test
  fun moveWithEraseStampKeepsItsStamp() = runTest {
    val manager = freshManager()
    manager.insertJoinedBy(move(holdStamp = testStamp(1L)))

    manager.applyRemoteMove(
      move(holdStamp = eraseStamp).copy(isDeleted = true, ownIsGood = null),
    )

    manager.storedMove().holdStamp shouldBe eraseStamp
  }
}
