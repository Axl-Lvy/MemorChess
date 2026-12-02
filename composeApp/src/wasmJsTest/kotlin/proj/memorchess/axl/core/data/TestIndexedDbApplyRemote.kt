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
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3

/** IndexedDB coverage of the sync remote-apply surface, mirroring [TestInMemoryApplyRemote]. */
class TestIndexedDbApplyRemote {

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  private fun cardState() = CardState(now, null, null, 0.0, 0.0, 0, 0)

  private fun node(key: PositionKey, deviceSeq: Long = 1L) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(),
      cardState = cardState(),
      updatedAt = now,
      originDevice = DeviceId("remote-device"),
      deviceSeq = DeviceSeq(deviceSeq),
    )

  private fun manager(): DatabaseQueryManager = getPlatformSpecificLocalDatabase()

  @Test
  fun applyRemoteNodeWritesWithoutQueuingOutbox() = runTest {
    val db = manager()
    db.eraseAll()

    db.applyRemoteNode(node(AFTER_E4))

    db.getPosition(AFTER_E4) shouldBe node(AFTER_E4)
    db.getOutbox() shouldBe emptyList()
  }

  @Test
  fun getPositionIncludingDeletedReturnsATombstone() = runTest {
    val db = manager()
    db.eraseAll()
    db.applyRemoteNode(node(AFTER_E4))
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
    val db = manager()
    db.eraseAll()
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
  fun edgesTaggedWithJoinsTheTagOntoItsMoveThroughIndexedDb() = runTest {
    val db = manager()
    db.eraseAll()
    val origin = AFTER_E4
    val destination = AFTER_E4_E5
    db.applyRemoteNode(node(AFTER_E4))
    db.applyRemoteNode(node(AFTER_E4_E5))
    db.applyRemoteMove(
      DataMove(origin, destination, "e4", isGood = true, updatedAt = now, holdStamp = null),
    )
    db.insertTag(
      DataEdgeRepertoireTag(
        origin,
        destination,
        repertoireId = "italian-game",
        move = "e4",
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    db.edgesTaggedWith("italian-game") shouldBe listOf(TaggedEdge(origin, destination, "e4"))
  }

  @Test
  fun edgesTaggedWithExcludesADeletedTagThroughIndexedDb() = runTest {
    val db = manager()
    db.eraseAll()
    val origin = AFTER_E4
    val destination = AFTER_E4_E5
    db.applyRemoteNode(node(AFTER_E4))
    db.applyRemoteNode(node(AFTER_E4_E5))
    db.applyRemoteMove(
      DataMove(origin, destination, "e4", isGood = true, updatedAt = now, holdStamp = null),
    )
    db.insertTag(
      DataEdgeRepertoireTag(
        origin,
        destination,
        repertoireId = "italian-game",
        move = "e4",
        isDeleted = true,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    db.edgesTaggedWith("italian-game") shouldBe emptyList()
  }

  @Test
  fun aMoveKeepsItsOwnAndEffectiveMarkings() = runTest {
    val db = manager()
    db.eraseAll()
    db.applyRemoteNode(node(AFTER_E4))
    db.applyRemoteNode(node(AFTER_E4_E5))
    val move =
      DataMove(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        ownIsGood = null,
        updatedAt = now,
        holdStamp = null,
      )

    db.applyRemoteMove(move)

    val stored = db.getPosition(AFTER_E4)!!.previousAndNextMoves.nextMoves.getValue("e4")
    stored.isGood shouldBe true
    stored.ownIsGood shouldBe null
  }

  @Test
  fun aSoftDeletedMoveLosesItsManualHold() = runTest {
    val db = manager()
    db.eraseAll()
    db.applyRemoteNode(node(AFTER_E4))
    db.applyRemoteNode(node(AFTER_E4_E5))
    db.applyRemoteMove(
      DataMove(
        AFTER_E4,
        AFTER_E4_E5,
        "e4",
        isGood = true,
        ownIsGood = true,
        updatedAt = now,
        holdStamp = null,
      ),
    )

    db.deleteMove(AFTER_E4, "e4", DeviceId("d"), DeviceSeq(2L), now)

    val stored =
      db
        .getPositionIncludingDeleted(AFTER_E4)!!
        .previousAndNextMoves
        .nextMoves
        .getValue("e4")
    stored.isDeleted shouldBe true
    stored.ownIsGood shouldBe null
  }

  @Test
  fun aTagKeepsItsMoveAndMarking() = runTest {
    val db = manager()
    db.eraseAll()
    val tag =
      DataEdgeRepertoireTag(
        AFTER_E4,
        AFTER_E4_E5,
        repertoireId = "london",
        move = "d4",
        isGood = false,
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    db.applyRemoteTag(tag)

    db.getTagIncludingDeleted(AFTER_E4, AFTER_E4_E5, "london") shouldBe tag
  }

  @Test
  fun aRepertoireKeepsItsInstalledVersion() = runTest {
    val db = manager()
    db.eraseAll()
    val repertoire =
      DataRepertoire(
        id = "london",
        name = "London",
        color = null,
        installedVersion = 4,
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    db.applyRemoteRepertoire(repertoire)

    db.getRepertoire("london") shouldBe repertoire
  }

  @Test
  fun getTagsTouchingReturnsLiveTagsFromOrToAPosition() = runTest {
    val db = manager()
    db.eraseAll()
    val a = AFTER_E4
    val b = AFTER_E4_E5
    val c = AFTER_E4_E5_NF3
    db.applyRemoteTag(
      DataEdgeRepertoireTag(
        a,
        b,
        repertoireId = "r",
        move = "e4",
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    db.applyRemoteTag(
      DataEdgeRepertoireTag(
        c,
        a,
        repertoireId = "r",
        move = "d4",
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    db.applyRemoteTag(
      DataEdgeRepertoireTag(
        b,
        c,
        repertoireId = "r",
        move = "c4",
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    db.applyRemoteTag(
      DataEdgeRepertoireTag(
        a,
        c,
        repertoireId = "r",
        move = "f4",
        isDeleted = true,
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    db.getTagsTouching(a).map { it.move }.toSet() shouldBe setOf("e4", "d4")
  }
}
