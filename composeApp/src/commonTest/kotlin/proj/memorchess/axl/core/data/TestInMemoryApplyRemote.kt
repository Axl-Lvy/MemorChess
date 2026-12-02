package proj.memorchess.axl.core.data

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5

class TestInMemoryApplyRemote {

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  private fun cardState() =
    CardState(
      dueDate = now,
      lastReview = null,
      firstReview = null,
      stability = 0.0,
      difficulty = 0.0,
      reps = 0,
      lapses = 0,
    )

  private fun node(key: PositionKey, deviceSeq: Long = 1L) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(),
      cardState = cardState(),
      updatedAt = now,
      originDevice = DeviceId("remote-device"),
      deviceSeq = DeviceSeq(deviceSeq),
    )

  @Test
  fun applyRemoteNodeWritesWithoutQueuingOutbox() = runTest {
    val db = InMemoryDatabaseQueryManager()

    db.applyRemoteNode(node(AFTER_E4))

    db.getPosition(AFTER_E4) shouldBe node(AFTER_E4)
    db.getOutbox() shouldBe emptyList()
  }

  @Test
  fun applyRemoteNodePreservesExistingMoves() = runTest {
    val db = InMemoryDatabaseQueryManager()
    db.insertNodes(node(AFTER_E4), node(AFTER_E4_E5))
    db.applyRemoteMove(
      DataMove(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        updatedAt = now,
        holdStamp = null,
      ),
    )

    // A remote node update (e.g. a scheduling change from another device) must not clobber the
    // move just applied.
    db.applyRemoteNode(node(AFTER_E4, deviceSeq = 2L))

    db.getPosition(AFTER_E4)!!.previousAndNextMoves.nextMoves.keys shouldBe setOf("e4")
  }

  @Test
  fun getPositionIncludingDeletedReturnsATombstone() = runTest {
    val db = InMemoryDatabaseQueryManager()
    db.insertNodes(node(AFTER_E4))
    db.deletePosition(
      AFTER_E4,
      originDevice = DeviceId("d"),
      deviceSeq = DeviceSeq(2L),
      updatedAt = now,
    )

    db.getPosition(AFTER_E4) shouldBe null
    db.getPositionIncludingDeleted(AFTER_E4)?.isDeleted shouldBe true
  }

  @Test
  fun applyRemoteMoveWritesWithoutQueuingOutbox() = runTest {
    val db = InMemoryDatabaseQueryManager()
    db.applyRemoteNode(node(AFTER_E4))
    db.applyRemoteNode(node(AFTER_E4_E5))

    db.applyRemoteMove(
      DataMove(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        updatedAt = now,
        holdStamp = null,
      ),
    )

    db.getPosition(AFTER_E4)!!.previousAndNextMoves.nextMoves.keys shouldBe setOf("e4")
    db.getPosition(AFTER_E4_E5)!!.previousAndNextMoves.previousMoves.keys shouldBe setOf("e4")
    db.getOutbox() shouldBe emptyList()
  }

  @Test
  fun applyRemoteMoveWithMissingEndpointIsANoop() = runTest {
    val db = InMemoryDatabaseQueryManager()
    db.insertNodes(node(AFTER_E4))

    db.applyRemoteMove(
      DataMove(
        AFTER_E4,
        AFTER_C4,
        "e4",
        isGood = true,
        updatedAt = now,
        holdStamp = null,
      ),
    )

    db.getPosition(AFTER_E4)!!.previousAndNextMoves.nextMoves shouldBe emptyMap()
  }
}
