package proj.memorchess.axl.core.graph

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DirtyKey
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceIdentity
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.resolve
import proj.memorchess.axl.core.sync.toNodeSyncRow
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4

/** Tests for [TreeStore.importGraph], which persists a file written by [GraphSerializer]. */
class TestTreeStoreImport {

  private val start = PositionKey.START_POSITION
  private val posA = GameEngine.afterMove(start, "e4").toPositionKey()
  private val posB = AFTER_D4

  /** The device that wrote the file, which an import must not keep. */
  private val fileDevice = DeviceId("file-device")

  /** A two-node graph joined by one edge, as an exported file. */
  private fun importedGraph(updatedAt: Instant): String {
    val edge =
      DataMove(
        origin = start,
        destination = posA,
        move = "e4",
        isGood = true,
        updatedAt = updatedAt,
        holdStamp = null,
      )
    return GraphSerializer.serialize(
      listOf(
        DataNode(
          positionKey = start,
          previousAndNextMoves =
            PreviousAndNextMoves(previousMoves = listOf(), nextMoves = listOf(edge)),
          cardState = CardStateFactory.new(),
          depth = 0,
          updatedAt = updatedAt,
          originDevice = fileDevice,
          deviceSeq = DeviceSeq(900L),
        ),
        DataNode(
          positionKey = posA,
          previousAndNextMoves =
            PreviousAndNextMoves(previousMoves = listOf(edge), nextMoves = listOf()),
          cardState = CardStateFactory.new(),
          depth = 1,
          updatedAt = updatedAt,
          originDevice = fileDevice,
          deviceSeq = DeviceSeq(901L),
        ),
      ),
    )
  }

  @Test
  fun importGraphHoldsEveryImportedMoveManually() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)

    store.importGraph(GraphSerializer.parse(importedGraph(Instant.parse("2026-01-01T00:00:00Z"))))

    database.getPosition(start)!!.previousAndNextMoves.nextMoves.getValue("e4").ownIsGood shouldBe
      true
  }

  @Test
  fun importGraphStampsEveryNodeAndEdgeWithThisDevice() = runTest {
    val database = TestDatabases.empty()
    val identity = DeviceIdentity.ephemeral()
    val store = testTreeStore(database, deviceIdentity = identity)

    store.importGraph(GraphSerializer.parse(importedGraph(Instant.parse("2026-01-01T00:00:00Z"))))

    val origin = database.getPosition(start)!!
    val destination = database.getPosition(posA)!!
    origin.originDevice shouldBe identity.originDevice
    origin.deviceSeq.value shouldBeGreaterThan 0L
    destination.originDevice shouldBe identity.originDevice

    // Each endpoint carries a copy of the edge; both must share one stamp, not one per node.
    val fromOrigin = origin.previousAndNextMoves.nextMoves.getValue("e4")
    val fromDestination = destination.previousAndNextMoves.previousMoves.getValue("e4")
    fromOrigin.holdStamp!!.originDevice shouldBe identity.originDevice
    fromOrigin.holdStamp!!.deviceSeq.value shouldBeGreaterThan 0L
    fromDestination.holdStamp shouldBe fromOrigin.holdStamp
  }

  @Test
  fun importGraphDropsTheStalePreImportEntriesTheCacheHeld() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    // Explored before the import, so start is resident carrying only its own edge.
    store.addMove(start, "d4", posB, isGood = true, fromDepth = 0)
    store.node(start)!!.outgoing.keys shouldBe setOf("d4")

    store.importGraph(GraphSerializer.parse(importedGraph(Instant.parse("2026-01-01T00:00:00Z"))))

    // insertNodes merges both edges; a resident start must not serve the pre-import node.
    store.node(start)!!.outgoing.keys shouldBe setOf("d4", "e4")
  }

  @Test
  fun importGraphQueuesTheImportedEdgeForSync() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)

    store.importGraph(GraphSerializer.parse(importedGraph(Instant.parse("2026-01-01T00:00:00Z"))))

    database.getOutbox().map { it.key } shouldContain DirtyKey.EdgeKey(start, posA)
  }

  @Test
  fun importGraphOutboxEntriesSortAfterThisDevicesEarlierRealWrites() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val posD = AFTER_C4
    store.addMove(from = start, move = "d4", to = posD, isGood = true, fromDepth = 0)
    val beforeImport = database.getOutbox().maxOf { it.deviceSeq.value }

    store.importGraph(GraphSerializer.parse(importedGraph(Instant.parse("2026-01-01T00:00:00Z"))))

    val afterImport = database.getOutbox().associateBy { it.key }
    afterImport.getValue(DirtyKey.NodeKey(posA)).deviceSeq.value shouldBeGreaterThan beforeImport
    afterImport.getValue(DirtyKey.EdgeKey(start, posA)).deviceSeq.value shouldBeGreaterThan
      beforeImport
  }

  @Test
  fun twoDevicesImportingDifferentContentForTheSamePositionConverge() = runTest {
    val older = Instant.parse("2026-01-01T00:00:00Z")
    val newer = Instant.parse("2026-01-02T00:00:00Z")

    fun singleNodeGraph(updatedAt: Instant, depth: Int) =
      GraphSerializer.serialize(
        listOf(
          DataNode(
            positionKey = start,
            previousAndNextMoves = PreviousAndNextMoves(),
            cardState = CardStateFactory.new(),
            depth = depth,
            updatedAt = updatedAt,
            originDevice = fileDevice,
            deviceSeq = DeviceSeq(1L),
          ),
        ),
      )

    val databaseA = TestDatabases.empty()
    testTreeStore(databaseA).importGraph(GraphSerializer.parse(singleNodeGraph(older, depth = 0)))
    val databaseB = TestDatabases.empty()
    testTreeStore(databaseB).importGraph(GraphSerializer.parse(singleNodeGraph(newer, depth = 5)))

    val nodeA = databaseA.getPosition(start)!!
    val nodeB = databaseB.getPosition(start)!!

    // Distinct devices must get distinct identities, not the file writer's.
    nodeA.originDevice shouldNotBe nodeB.originDevice

    // Newer content wins the same way from either side, so the two devices converge.
    val resolutionFromA = resolve(nodeA.toNodeSyncRow(), nodeB.toNodeSyncRow())
    val resolutionFromB = resolve(nodeB.toNodeSyncRow(), nodeA.toNodeSyncRow())
    resolutionFromA.row.originDevice shouldBe nodeB.originDevice
    resolutionFromB.row.originDevice shouldBe nodeB.originDevice
  }

  @Test
  fun importingAFileWritesOneHoldPerEdgeWithTheFilesUpdatedAt() = runTest {
    val database = TestDatabases.empty()
    val identity = DeviceIdentity.ephemeral()
    val store = testTreeStore(database, deviceIdentity = identity)
    val fileTime = Instant.parse("2026-01-01T00:00:00Z")

    store.importGraph(GraphSerializer.parse(importedGraph(fileTime)))

    val hold = database.getHold(start, posA)!!
    hold.isGood shouldBe true
    hold.updatedAt shouldBe fileTime
    hold.originDevice shouldBe identity.originDevice
  }
}
