package proj.memorchess.axl.core.data

import androidx.room.Room
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import java.io.File
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.SyncJobStore
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestSettings

/** Room-backed soft-delete and sync outbox coverage, on an isolated SQLite database. */
class TestRoomOutboxAndSoftDelete {

  private val database: CustomDatabase = freshDatabase()
  private val manager: DatabaseQueryManager = NonJsLocalDatabaseQueryManager(database)

  private fun freshDatabase(): CustomDatabase {
    val dbFile = File(System.getProperty("java.io.tmpdir"), "room_outbox_${UUID.randomUUID()}.db")
    return getRoomDatabase(
      Room.databaseBuilder<CustomDatabase>(name = dbFile.absolutePath),
      SyncJobStore(TestSettings()),
    )
  }

  @AfterTest
  fun tearDown() {
    database.close()
  }

  @Test
  fun softDeletingANodeStampsUpdatedAt() = runTest {
    val key = PositionKey("k1")
    manager.insertNodes(
      DataNode(
        key,
        PreviousAndNextMoves(emptyList(), emptyList()),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    manager.deletePosition(
      key,
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(7L),
      updatedAt = Instant.fromEpochSeconds(1_000),
    )

    manager.getLastUpdate() shouldBe Instant.fromEpochSeconds(1_000)
  }

  @Test
  fun reAddingASoftDeletedNodeRevivesItAsLive() = runTest {
    val key = PositionKey("k1")
    val node =
      DataNode(
        key,
        PreviousAndNextMoves(emptyList(), emptyList()),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    manager.insertNodes(node)
    manager.deletePosition(key, DeviceId("device-a"), DeviceSeq(1L), Instant.fromEpochSeconds(1))

    manager.insertNodes(node)

    manager.getPosition(key).shouldNotBeNull()
  }

  @Test
  fun markDirtyThenGetOutboxRoundTripsThroughRoom() = runTest {
    val key = DirtyKey.NodeKey(PositionKey("k1"))

    manager.markDirty(key, DeviceSeq(1L))

    manager.getOutbox() shouldBe listOf(OutboxEntry(key, DeviceSeq(1L)))
  }

  @Test
  fun reMarkingTheSameKeyDirtyKeepsTheHigherSequenceAndDoesNotDuplicateTheRow() = runTest {
    val key = DirtyKey.EdgeKey(PositionKey("k1"), PositionKey("k2"))

    manager.markDirty(key, DeviceSeq(1L))
    manager.markDirty(key, DeviceSeq(2L))

    manager.getOutbox() shouldBe listOf(OutboxEntry(key, DeviceSeq(2L)))
  }

  @Test
  fun clearDirtyRemovesExactlyTheClearedKeys() = runTest {
    val kept = DirtyKey.SettingKey("appTheme")
    val cleared = DirtyKey.NodeKey(PositionKey("k1"))
    manager.markDirty(kept, DeviceSeq(1L))
    manager.markDirty(cleared, DeviceSeq(1L))

    manager.clearDirty(listOf(OutboxEntry(cleared, DeviceSeq(1L))))

    manager.getOutbox() shouldBe listOf(OutboxEntry(kept, DeviceSeq(1L)))
  }

  @Test
  fun clearDirtySurvivesAMarkThatLandsAfterTheEntryWasRead() = runTest {
    val key = DirtyKey.NodeKey(PositionKey("k1"))
    manager.markDirty(key, DeviceSeq(1L))
    val read = manager.getOutbox()

    manager.markDirty(key, DeviceSeq(2L))
    manager.clearDirty(read)

    manager.getOutbox() shouldBe listOf(OutboxEntry(key, DeviceSeq(2L)))
  }

  @Test
  fun outboxRoundTripsAllFiveKeyKindsThroughRoom() = runTest {
    val node = DirtyKey.NodeKey(PositionKey("k1"))
    val edge = DirtyKey.EdgeKey(PositionKey("k1"), PositionKey("k2"))
    val setting = DirtyKey.SettingKey("appTheme")
    val repertoire = DirtyKey.RepertoireKey("italian-game")
    val tag = DirtyKey.TagKey(PositionKey("k1"), PositionKey("k2"), "italian-game")

    manager.markDirty(node, DeviceSeq(1L))
    manager.markDirty(edge, DeviceSeq(1L))
    manager.markDirty(setting, DeviceSeq(1L))
    manager.markDirty(repertoire, DeviceSeq(1L))
    manager.markDirty(tag, DeviceSeq(1L))

    manager.getOutbox().map { it.key } shouldContainExactlyInAnyOrder
      listOf(node, edge, setting, repertoire, tag)
  }

  @Test
  fun insertRepertoireThenGetRepertoireRoundTripsThroughRoom() = runTest {
    // Room stores Instant at second precision, so updatedAt must already be whole seconds.
    val repertoire =
      DataRepertoire(
        id = "italian-game",
        name = "Italian Game",
        color = null,
        updatedAt = Instant.fromEpochSeconds(1_000),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    manager.insertRepertoire(repertoire)

    manager.getRepertoire("italian-game") shouldBe repertoire
    manager.getOutbox().map { it.key } shouldBe listOf(DirtyKey.RepertoireKey("italian-game"))
  }

  @Test
  fun insertTagThenGetTagsRoundTripsThroughRoom() = runTest {
    val origin = PositionKey("k1")
    val destination = PositionKey("k2")
    val tag =
      DataEdgeRepertoireTag(
        origin,
        destination,
        repertoireId = "italian-game",
        move = "e4",
        updatedAt = Instant.fromEpochSeconds(1_000),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    manager.insertTag(tag)

    manager.getTags(origin, destination) shouldBe listOf(tag)
    manager.getOutbox().map { it.key } shouldBe
      listOf(DirtyKey.TagKey(origin, destination, "italian-game"))
  }

  @Test
  fun edgesTaggedWithJoinsTheTagOntoItsMoveThroughRoom() = runTest {
    val origin = PositionKey("k1")
    val destination = PositionKey("k2")
    val move = DataMove(origin, destination, "e4", isGood = true, holdStamp = null)
    manager.insertNodes(
      DataNode(
        origin,
        PreviousAndNextMoves(emptyList(), listOf(move)),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        destination,
        PreviousAndNextMoves(listOf(move), emptyList()),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    manager.insertTag(
      DataEdgeRepertoireTag(
        origin,
        destination,
        repertoireId = "italian-game",
        move = "e4",
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    manager.edgesTaggedWith("italian-game") shouldBe listOf(TaggedEdge(origin, destination, "e4"))
  }

  @Test
  fun edgesTaggedWithExcludesADeletedTagThroughRoom() = runTest {
    val origin = PositionKey("k1")
    val destination = PositionKey("k2")
    val move = DataMove(origin, destination, "e4", isGood = true, holdStamp = null)
    manager.insertNodes(
      DataNode(
        origin,
        PreviousAndNextMoves(emptyList(), listOf(move)),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        destination,
        PreviousAndNextMoves(listOf(move), emptyList()),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    manager.insertTag(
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

    manager.edgesTaggedWith("italian-game") shouldBe emptyList()
  }

  @Test
  fun softDeletingAPositionQueuesTheNodeAndIncidentEdgesInTheSameTransaction() = runTest {
    val origin = PositionKey("k1")
    val destination = PositionKey("k2")
    val move = DataMove(origin, destination, "e4", isGood = true, holdStamp = null)
    manager.insertNodes(
      DataNode(
        origin,
        PreviousAndNextMoves(emptyList(), listOf(move)),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        destination,
        PreviousAndNextMoves(listOf(move), emptyList()),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    // The insertNodes calls above already queued both nodes; clear that so this assertion is
    // specific to what deletePosition itself queues.
    manager.clearDirty(manager.getOutbox())

    manager.deletePosition(origin, DeviceId("device-a"), DeviceSeq(9L), Instant.fromEpochSeconds(1))

    manager.getOutbox() shouldContainExactlyInAnyOrder
      listOf(
        OutboxEntry(DirtyKey.NodeKey(origin), DeviceSeq(9L)),
        OutboxEntry(DirtyKey.EdgeKey(origin, destination), DeviceSeq(9L)),
      )
    // The cascade reached the MoveEntity row itself through the public API, not only the outbox.
    manager.getPosition(destination)!!.previousAndNextMoves.previousMoves.shouldBeEmpty()
  }

  @Test
  fun softDeletingAMoveQueuesItsEdgeInTheSameTransaction() = runTest {
    val origin = PositionKey("k1")
    val destination = PositionKey("k2")
    val move = DataMove(origin, destination, "e4", isGood = true, holdStamp = null)
    manager.insertNodes(
      DataNode(
        origin,
        PreviousAndNextMoves(emptyList(), listOf(move)),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        destination,
        PreviousAndNextMoves(listOf(move), emptyList()),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    manager.clearDirty(manager.getOutbox())

    manager.deleteMove(
      origin,
      "e4",
      DeviceId("device-a"),
      DeviceSeq(3L),
      Instant.fromEpochSeconds(1),
    )

    manager.getOutbox() shouldBe
      listOf(OutboxEntry(DirtyKey.EdgeKey(origin, destination), DeviceSeq(3L)))
  }

  @Test
  fun eraseAllClearsTheOutbox() = runTest {
    manager.markDirty(DirtyKey.NodeKey(PositionKey("k1")), DeviceSeq(1L))

    manager.eraseAll()

    manager.getOutbox() shouldBe emptyList()
  }

  @Test
  fun eraseAllClearsRepertoiresAndTags() = runTest {
    val origin = PositionKey("k1")
    val destination = PositionKey("k2")
    manager.insertRepertoire(
      DataRepertoire(
        id = "italian-game",
        name = "Italian Game",
        color = null,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    manager.insertTag(
      DataEdgeRepertoireTag(
        origin,
        destination,
        repertoireId = "italian-game",
        move = "e4",
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    manager.eraseAll()

    manager.getRepertoire("italian-game") shouldBe null
    manager.getTags(origin, destination).shouldBeEmpty()
  }
}
