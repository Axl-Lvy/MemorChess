package proj.memorchess.axl.core.data

import androidx.room.Room
import io.kotest.matchers.shouldBe
import java.io.File
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.SyncJobStore
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestSettings

/** Room-backed coverage of the sync remote-apply surface, mirroring [TestInMemoryApplyRemote]. */
class TestRoomApplyRemote {

  private val database: CustomDatabase = freshDatabase()
  private val manager: DatabaseQueryManager = NonJsLocalDatabaseQueryManager(database)
  private val now = Instant.parse("2026-01-01T00:00:00Z")

  private fun freshDatabase(): CustomDatabase {
    val dbFile =
      File(System.getProperty("java.io.tmpdir"), "room_apply_remote_${UUID.randomUUID()}.db")
    return getRoomDatabase(
      Room.databaseBuilder<CustomDatabase>(name = dbFile.absolutePath),
      SyncJobStore(TestSettings()),
    )
  }

  @AfterTest
  fun tearDown() {
    database.close()
  }

  private fun cardState() = CardState(now, null, null, 0.0, 0.0, 0, 0)

  private fun node(key: String, deviceSeq: Long = 1L) =
    DataNode(
      positionKey = PositionKey(key),
      previousAndNextMoves = PreviousAndNextMoves(),
      cardState = cardState(),
      updatedAt = now,
      originDevice = DeviceId("remote-device"),
      deviceSeq = DeviceSeq(deviceSeq),
    )

  @Test
  fun applyRemoteNodeWritesWithoutQueuingOutbox() = runTest {
    manager.applyRemoteNode(node("a"))

    manager.getPosition(PositionKey("a")) shouldBe node("a")
    manager.getOutbox() shouldBe emptyList()
  }

  @Test
  fun applyRemoteNodePreservesExistingMoves() = runTest {
    manager.insertNodes(node("a"), node("b"))
    manager.applyRemoteMove(
      DataMove(
        PositionKey("a"),
        PositionKey("b"),
        "e4",
        isGood = true,
        updatedAt = now,
        holdStamp = null,
      ),
    )

    manager.applyRemoteNode(node("a", deviceSeq = 2L))

    manager.getPosition(PositionKey("a"))!!.previousAndNextMoves.nextMoves.keys shouldBe setOf("e4")
  }

  @Test
  fun getPositionIncludingDeletedReturnsATombstone() = runTest {
    manager.insertNodes(node("a"))
    manager.deletePosition(
      PositionKey("a"),
      originDevice = DeviceId("d"),
      deviceSeq = DeviceSeq(2L),
      updatedAt = now,
    )

    manager.getPosition(PositionKey("a")) shouldBe null
    manager.getPositionIncludingDeleted(PositionKey("a"))?.isDeleted shouldBe true
  }

  @Test
  fun applyRemoteMoveWritesWithoutQueuingOutbox() = runTest {
    manager.applyRemoteNode(node("a"))
    manager.applyRemoteNode(node("b"))

    manager.applyRemoteMove(
      DataMove(
        PositionKey("a"),
        PositionKey("b"),
        "e4",
        isGood = true,
        updatedAt = now,
        holdStamp = null,
      ),
    )

    manager.getPosition(PositionKey("a"))!!.previousAndNextMoves.nextMoves.keys shouldBe setOf("e4")
    manager.getPosition(PositionKey("b"))!!.previousAndNextMoves.previousMoves.keys shouldBe
      setOf("e4")
    manager.getOutbox() shouldBe emptyList()
  }

  @Test
  fun aMoveKeepsItsOwnAndEffectiveMarkings() = runTest {
    val db = manager
    db.applyRemoteNode(node("a"))
    db.applyRemoteNode(node("b"))
    val move =
      DataMove(
        PositionKey("a"),
        PositionKey("b"),
        "e4",
        isGood = true,
        ownIsGood = null,
        updatedAt = now,
        holdStamp = null,
      )

    db.applyRemoteMove(move)

    val stored = db.getPosition(PositionKey("a"))!!.previousAndNextMoves.nextMoves.getValue("e4")
    stored.isGood shouldBe true
    stored.ownIsGood shouldBe null
  }

  @Test
  fun aSoftDeletedMoveLosesItsManualHold() = runTest {
    val db = manager
    db.applyRemoteNode(node("a"))
    db.applyRemoteNode(node("b"))
    db.applyRemoteMove(
      DataMove(
        PositionKey("a"),
        PositionKey("b"),
        "e4",
        isGood = true,
        ownIsGood = true,
        updatedAt = now,
        holdStamp = null,
      ),
    )

    db.deleteMove(PositionKey("a"), "e4", DeviceId("d"), DeviceSeq(2L), now)

    val stored =
      db
        .getPositionIncludingDeleted(PositionKey("a"))!!
        .previousAndNextMoves
        .nextMoves
        .getValue("e4")
    stored.isDeleted shouldBe true
    stored.ownIsGood shouldBe null
  }

  @Test
  fun aTagKeepsItsMoveAndMarking() = runTest {
    val db = manager
    val tag =
      DataEdgeRepertoireTag(
        PositionKey("a"),
        PositionKey("b"),
        repertoireId = "london",
        move = "d4",
        isGood = false,
        updatedAt = now,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    db.applyRemoteTag(tag)

    db.getTagIncludingDeleted(PositionKey("a"), PositionKey("b"), "london") shouldBe tag
  }

  @Test
  fun aRepertoireKeepsItsInstalledVersion() = runTest {
    val db = manager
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
    val db = manager
    val a = PositionKey("a")
    val b = PositionKey("b")
    val c = PositionKey("c")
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
