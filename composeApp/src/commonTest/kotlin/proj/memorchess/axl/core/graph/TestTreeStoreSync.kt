package proj.memorchess.axl.core.graph

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DirtyKey
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceIdentity
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.START

/** Proves [TreeStore] marks the outbox dirty and stamps [DeviceIdentity] on every write. */
class TestTreeStoreSync {

  @OptIn(ExperimentalCoroutinesApi::class)
  private fun newStore(
    database: InMemoryDatabaseQueryManager,
    identity: DeviceIdentity = DeviceIdentity.ephemeral(),
  ) = testTreeStore(database, CoroutineScope(UnconfinedTestDispatcher()), identity)

  @Test
  fun addMoveMarksBothEndpointsAndTheEdgeDirty() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    store.ensurePosition(START, 0)

    store.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    val outbox = database.getOutbox().map { it.key }.toSet()
    assertTrue(outbox.contains(DirtyKey.NodeKey(START)))
    assertTrue(outbox.contains(DirtyKey.NodeKey(AFTER_E4)))
    assertTrue(outbox.contains(DirtyKey.EdgeKey(START, AFTER_E4)))
  }

  @Test
  fun installQueuesNoEdgeEntry() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    val start = START
    val k2 = AFTER_E4

    store.install(
      "a",
      listOf(InstalledMove(start, "e4", k2, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)),
    )

    val outbox = database.getOutbox().map { it.key }.toSet()
    assertTrue(outbox.contains(DirtyKey.TagKey(start, k2, "a")))
    assertTrue(outbox.contains(DirtyKey.NodeKey(start)))
    assertTrue(outbox.contains(DirtyKey.NodeKey(k2)))
    assertFalse(outbox.any { it is DirtyKey.EdgeKey })
  }

  @Test
  fun deleteMoveQueuesTheManualHoldTombstoneAndEveryTagTombstone() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    val tagStore = testRepertoireTagStore(database)
    val start = START
    val k2 = AFTER_E4
    store.addMove(start, "e4", k2, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.install(
      "installed",
      listOf(InstalledMove(start, "e4", k2, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)),
    )
    tagStore.tag(start, k2, "own")
    for (entry in database.getOutbox()) database.clearDirty(listOf(entry))

    store.deleteMove(start, "e4")

    val outbox = database.getOutbox().map { it.key }.toSet()
    assertTrue(outbox.contains(DirtyKey.EdgeKey(start, k2)))
    assertTrue(outbox.contains(DirtyKey.TagKey(start, k2, "installed")))
    assertTrue(outbox.contains(DirtyKey.TagKey(start, k2, "own")))
    assertTrue(database.getHoldIncludingDeleted(start, k2)!!.isDeleted)
    assertTrue(database.getTags(start, k2).isEmpty())
  }

  @Test
  fun addMoveStampsThePersistedNodeWithTheStoresDeviceIdentity() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val identity = DeviceIdentity.ephemeral()
    val store = newStore(database, identity)
    store.ensurePosition(START, 0)

    store.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    val persisted = database.getPosition(START)!!
    assertTrue(persisted.originDevice == identity.originDevice)
    assertTrue(persisted.deviceSeq.value > 0L)
  }

  @Test
  fun addMovesMarksEveryTouchedNodeAndEdgeDirty() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    store.ensurePosition(START, 0)

    store.addMoves(
      listOf(
        MoveInsertion(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0),
        MoveInsertion(
          AFTER_E4,
          "e5",
          AFTER_E4_E5,
          marking = MoveMarking.TO_REMEMBER,
          fromDepth = 1,
        ),
      ),
    )

    val outbox = database.getOutbox().map { it.key }.toSet()
    assertTrue(outbox.contains(DirtyKey.NodeKey(START)))
    assertTrue(outbox.contains(DirtyKey.NodeKey(AFTER_E4)))
    assertTrue(outbox.contains(DirtyKey.NodeKey(AFTER_E4_E5)))
    assertTrue(outbox.contains(DirtyKey.EdgeKey(START, AFTER_E4)))
    assertTrue(outbox.contains(DirtyKey.EdgeKey(AFTER_E4, AFTER_E4_E5)))
  }

  @Test
  fun deleteNodeDefaultsToSoftDeleteAndMarksTheNodeAndItsIncidentEdgesDirty() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    store.ensurePosition(START, 0)
    store.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    store.deleteNode(AFTER_E4)

    val outbox = database.getOutbox().map { it.key }.toSet()
    assertTrue(outbox.contains(DirtyKey.NodeKey(AFTER_E4)))
    assertTrue(outbox.contains(DirtyKey.EdgeKey(START, AFTER_E4)))
    assertTrue(outbox.contains(DirtyKey.NodeKey(START)))
  }

  @Test
  fun deleteMoveMarksTheEdgeAndTheSurvivingOriginDirty() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    store.ensurePosition(START, 0)
    store.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    store.deleteMove(START, "e4")

    val outbox = database.getOutbox().map { it.key }.toSet()
    assertTrue(outbox.contains(DirtyKey.EdgeKey(START, AFTER_E4)))
    assertTrue(outbox.contains(DirtyKey.NodeKey(START)))
  }

  @Test
  fun deleteMoveTombstoneSurvivesTheFollowUpPersistOfTheSurvivingOrigin() = runTest {
    // A cache that already dropped the edge must not make persistNode(from) erase the hold
    // tombstone.
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    store.ensurePosition(START, 0)
    store.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    store.deleteMove(START, "e4")

    val raw = database.getPosition(START)!!
    assertTrue(raw.previousAndNextMoves.nextMoves.isEmpty())
    assertTrue(database.getHoldIncludingDeleted(START, AFTER_E4)!!.isDeleted)
  }

  @Test
  fun deleteMoveThroughAColdCacheStillUpdatesHasMoveToRememberAndQueuesTheNode() = runTest {
    // A fresh TreeStore has an empty cache, so deleteMove must resolve the start node itself.
    // Otherwise the follow up persistNode(from) is a no-op and hasMoveToRemember goes stale.
    val database = InMemoryDatabaseQueryManager()
    val store1 = newStore(database)
    store1.ensurePosition(START, 0)
    store1.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    val store2 = newStore(database)
    store2.deleteMove(START, "e4")

    val raw = database.getPosition(START)!!
    assertFalse(raw.hasMoveToRemember)
    assertTrue(database.getOutbox().map { it.key }.contains(DirtyKey.NodeKey(START)))
  }

  @Test
  fun updateCardStateMarksTheNodeDirty() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    store.ensurePosition(START, 0)
    store.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    store.updateCardState(AFTER_E4, CardStateFactory.new())

    assertTrue(database.getOutbox().map { it.key }.contains(DirtyKey.NodeKey(AFTER_E4)))
  }

  @Test
  fun reAddingAMoveThroughTreeStoreAfterDeleteMoveIsVisibleAgain() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val store = newStore(database)
    store.ensurePosition(START, 0)
    store.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.deleteMove(START, "e4")

    store.addMove(START, "e4", AFTER_E4, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    val node = store.node(START)!!
    assertNotNull(node.outgoing["e4"])
  }
}
