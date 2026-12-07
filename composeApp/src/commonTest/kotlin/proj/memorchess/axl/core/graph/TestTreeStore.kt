package proj.memorchess.axl.core.graph

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.depthsFromStart
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceIdentity
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.CountingDatabaseQueryManager
import proj.memorchess.axl.test_util.GatingDatabaseQueryManager
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.test_util.wideRepertoireMoves
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_D5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_NF6
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3

/** Projection columns, the repertoire registry, edge tagging and trainable-row maintenance. */
@OptIn(ExperimentalCoroutinesApi::class)
class TestTreeStore {

  private val start = PositionKey.START_POSITION
  private val posA = AFTER_E4
  private val posB = AFTER_E4_E5
  private val posC = AFTER_E4_E5_NF3

  private val t1 = Instant.parse("2026-01-01T00:00:00Z")
  private val t2 = Instant.parse("2026-01-02T00:00:00Z")

  private fun move(from: PositionKey, san: String, to: PositionKey, createdAt: Instant) =
    DataMove(
      origin = from,
      destination = to,
      move = san,
      marking = MoveMarking.TO_REMEMBER,
      createdAt = createdAt,
    )

  private fun node(
    key: PositionKey,
    depth: Int,
    incoming: List<DataMove>,
    outgoing: List<DataMove>,
  ) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(incoming, outgoing),
      cardState = CardStateFactory.new(),
      depth = depth,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  @Test
  fun classifyingFirstEdgeToRememberSetsHasMoveToRememberTrue() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(
      from = start,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val persisted = database.getPosition(start)
    assertNotNull(persisted)
    assertTrue(
      persisted.hasMoveToRemember,
      "a classified edge to remember must set hasMoveToRemember",
    )
  }

  @Test
  fun deletingLastEdgeToRememberSetsHasMoveToRememberFalse() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(
      from = start,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    assertTrue(database.getPosition(start)!!.hasMoveToRemember)
    store.deleteMove(from = start, move = "e4")
    val afterDelete = database.getPosition(start)
    assertNotNull(afterDelete)
    assertFalse(
      afterDelete.hasMoveToRemember,
      "deleting the last edge to remember must flip hasMoveToRemember back to false",
    )
  }

  @Test
  fun deletingNodeRePersistsSurvivingOrigin() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(
      from = start,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    assertTrue(database.getPosition(start)!!.hasMoveToRemember)
    store.deleteNode(posA)
    val origin = database.getPosition(start)
    assertNotNull(origin)
    assertFalse(
      origin.hasMoveToRemember,
      "deleting the only destination to remember must flip the origin's hasMoveToRemember to false",
    )
  }

  @Test
  fun explorationEdgeDoesNotSetHasMoveToRemember() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    // An exploration edge (unclassified) is not persisted, then classify it to counter.
    store.addMove(
      from = start,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_COUNTER,
      fromDepth = 0,
    )
    val persisted = database.getPosition(start)
    assertNotNull(persisted)
    assertFalse(
      persisted.hasMoveToRemember,
      "an edge to counter must not set hasMoveToRemember",
    )
  }

  @Test
  fun exploringAMoveUsesNoSeqAndWritesNoHold() = runTest {
    val identity = DeviceIdentity.ephemeral()
    val store = testTreeStore(TestDatabases.empty(), deviceIdentity = identity)

    store.addMove(
      from = start,
      move = "e4",
      to = posA,
      marking = EdgeMarking.Unclassified,
      fromDepth = 0,
    )

    store.manualHold(start, posA) shouldBe null
    identity.nextDeviceSeq() shouldBe DeviceSeq(1L)
  }

  @Test
  fun exploringMovesInABatchUsesNoSeq() = runTest {
    val identity = DeviceIdentity.ephemeral()
    val store = testTreeStore(TestDatabases.empty(), deviceIdentity = identity)

    store.addMoves(
      listOf(
        MoveInsertion(start, "e4", posA, marking = EdgeMarking.Unclassified, fromDepth = 0),
        MoveInsertion(posA, "e5", posB, marking = EdgeMarking.Unclassified, fromDepth = 1),
      ),
    )

    store.manualHold(start, posA) shouldBe null
    identity.nextDeviceSeq() shouldBe DeviceSeq(1L)
  }

  @Test
  fun nodeCreatedAtIsEarliestIncomingEdgeCreatedAt() = runTest {
    // posB has two incoming edges to remember with distinct createdAt; the persisted one is the
    // earlier.
    val viaA = move(posA, "Nc3", posB, t2)
    val viaC = move(posC, "Nf3", posB, t1)
    val database = TestDatabases.empty()
    database.insertNodes(
      node(posA, 1, emptyList(), listOf(viaA)),
      node(posC, 1, emptyList(), listOf(viaC)),
      node(posB, 2, listOf(viaA, viaC), emptyList()),
    )
    val store = testTreeStore(database)
    // Trigger a re-persist of posB by adding an outgoing edge from it.
    store.addMove(
      from = posB,
      move = "d4",
      to = start,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 2,
    )
    val persisted = database.getPosition(posB)
    assertNotNull(persisted)
    assertEquals(
      t1,
      persisted.createdAt,
      "createdAt must be the earliest non deleted incoming edge createdAt",
    )
  }

  @Test
  fun rootNodeCreatedAtFallsBackToNow() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    // The start position is persisted as the origin of a classified edge; it has no incoming edges,
    // so createdAt falls back to now and is a set, non throwing value within the call window.
    val before = DateUtil.now()
    store.addMove(
      from = start,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val after = DateUtil.now()
    val persisted = database.getPosition(start)
    assertNotNull(persisted)
    assertTrue(
      persisted.createdAt >= before && persisted.createdAt <= after,
      "root createdAt must fall back to ~now when there are no incoming edges",
    )
  }

  @Test
  fun deletingTheLastTaggedEdgeToRememberClearsTheOriginsTrainableMembership() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val tagStore = testRepertoireTagStore(database)
    store.addMove(
      from = start,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    tagStore.tag(start, posA, "italian-game")

    store.deleteMove(start, "e4")

    assertEquals(
      0,
      database
        .getRepertoireMasterySnapshots(listOf("italian-game"))
        .getValue("italian-game")
        .totalCount,
    )
  }

  @Test
  fun aMoveAddedDuringANeighborWarmSurvivesTheWarm() = runTest {
    // The warm of `to` is triggered from `child` rather than from `from`: resolving `from` would
    // need from -> to to already exist and make the assertion vacuous.
    val from = AFTER_D4_D5
    val to = AFTER_D4
    val child = AFTER_D4_NF6
    val existing =
      DataMove(origin = to, destination = child, move = "e5", marking = MoveMarking.TO_REMEMBER)
    val backing = InMemoryDatabaseQueryManager()
    backing.insertNodes(
      DataNode(
        to,
        PreviousAndNextMoves(emptyList(), listOf(existing)),
        CardStateFactory.new(),
        1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        child,
        PreviousAndNextMoves(listOf(existing), emptyList()),
        CardStateFactory.new(),
        2,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    val database = GatingDatabaseQueryManager(backing, to)
    val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
    val store = testTreeStore(database, scope)

    // Resolving child fans out a warm of `to`, which parks on the gate. addMove waits on that same
    // load before writing `to`, so it runs alongside and the gate opens while both are parked.
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.node(child) }
    val adding =
      backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
        store.addMove(
          from = from,
          move = "e4",
          to = to,
          marking = MoveMarking.TO_REMEMBER,
          fromDepth = 0,
        )
      }
    database.gate.complete(Unit)
    adding.join()

    // Cache side assertions: every backend merges move rows per key, so the disk state is identical
    // with and without the mark and a persisted row assertion cannot fail.
    val resolved = assertNotNull(store.node(to))
    assertEquals(setOf("e4"), resolved.incoming.keys)
    assertEquals(setOf("e5"), resolved.outgoing.keys)
    assertEquals(NodeState.SAVED_TO_REMEMBER, store.computeState(to, arrivedFrom = from))
  }

  @Test
  fun aMissFansOutPrefetchAndAHitDoesNot() = runTest {
    // Both values of Resolution.hit propagated through the facade.
    val child = AFTER_C4
    val edge =
      DataMove(origin = start, destination = child, move = "e4", marking = MoveMarking.TO_REMEMBER)
    val backing = InMemoryDatabaseQueryManager()
    backing.insertNodes(
      DataNode(
        start,
        PreviousAndNextMoves(emptyList(), listOf(edge)),
        CardStateFactory.new(),
        0,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        child,
        PreviousAndNextMoves(listOf(edge), emptyList()),
        CardStateFactory.new(),
        1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    val database = CountingDatabaseQueryManager(backing)
    val store = testTreeStore(database, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

    // hit = false: the miss on start warms child.
    store.node(start)
    assertEquals(1, database.getPositionCalls[child])

    // hit = true: the second resolve of start warms nothing and child resolves from cache.
    store.node(start)
    store.node(child)
    assertEquals(1, database.getPositionCalls[child])
  }

  @Test
  fun deleteNodeWritesTheDatabaseBeforeClearingTheCache() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(
      from = start,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )

    store.deleteNode(posA)

    val persisted = database.getPositionIncludingDeleted(posA)
    assertNotNull(persisted)
    assertTrue(persisted.isDeleted, "the tombstone is durable")
    assertNull(store.node(posA), "the cache no longer serves the deleted position")
  }

  @Test
  fun addMovesPersistsEveryPositionOfABatchLargerThanTheCache() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val moves = wideRepertoireMoves()
    val depths = moves.depthsFromStart()

    store.addMoves(
      moves.map {
        MoveInsertion(
          from = it.from,
          move = it.move,
          to = it.to,
          marking = MoveMarking.TO_REMEMBER,
          fromDepth = depths.getValue(it.from),
        )
      },
    )

    depths.mapValues { (key, _) -> database.getPosition(key)?.depth } shouldBe depths
  }

  @Test
  fun addMoveKeepsTheStateOfAnExistingDestinationOutsideTheCache() = runTest {
    val database = TestDatabases.empty()
    val reviewed = CardStateFactory.new().copy(phase = CardPhase.REVIEW, reps = 3)
    val onward = move(posA, "e5", posB, t1)
    database.insertNodes(
      node(start, depth = 0, incoming = listOf(), outgoing = listOf()),
      node(posA, depth = 1, incoming = listOf(), outgoing = listOf(onward))
        .copy(cardState = reviewed, hasMoveToRemember = true),
      node(posB, depth = 2, incoming = listOf(onward), outgoing = listOf()),
    )
    val store = testTreeStore(database)

    store.addMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    val persisted = database.getPosition(posA)
    persisted?.cardState shouldBe reviewed
    persisted?.hasMoveToRemember shouldBe true
  }
}
