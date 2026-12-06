package proj.memorchess.axl.core.graph

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DirtyKey
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.TaggedEdge
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5

/** Uninstalling, reinstalling and updating an installed repertoire through [TreeStore]. */
class TestTreeStoreUninstall {

  private val start = PositionKey.START_POSITION
  private val posA = AFTER_E4
  private val posB = AFTER_D4
  private val posC = AFTER_E4_E5
  private val posD = AFTER_C4

  private val e4 = TaggedEdge(start, posB, "e4")
  private val d4 = TaggedEdge(start, posA, "d4")
  private val nf3 = TaggedEdge(posA, posB, "Nf3")
  private val e5 = TaggedEdge(posB, posC, "e5")
  private val f5 = TaggedEdge(posC, posD, "f5")

  private fun TaggedEdge.installed(marking: MoveMarking, fromDepth: Int) =
    InstalledMove(origin, move, destination, marking, fromDepth)

  private suspend fun InMemoryDatabaseQueryManager.move(edge: TaggedEdge): DataMove? =
    getPositionIncludingDeleted(edge.origin)?.previousAndNextMoves?.nextMoves?.get(edge.move)

  private suspend fun InMemoryDatabaseQueryManager.isLive(edge: TaggedEdge): Boolean =
    move(edge) != null

  private suspend fun installed(
    database: InMemoryDatabaseQueryManager,
    store: TreeStore,
    id: String,
    vararg moves: InstalledMove,
  ) {
    testRepertoireTagStore(database).register(id, id, color = null, installedVersion = 1)
    store.install(id, moves.toList())
  }

  @Test
  fun uninstallDeletesTheMovesOnlyTheRepertoireHeld() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))

    store.uninstall("x")

    store.node(start)!!.outgoing["e4"] shouldBe null
    database.isLive(e4) shouldBe false
    database.getPositionIncludingDeleted(posB)!!.isDeleted shouldBe true
  }

  @Test
  fun uninstallKeepsAManuallyHeldMoveWithItsOwnMarking() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(start, "e4", posB, marking = MoveMarking.TO_COUNTER, fromDepth = 0)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))

    store.uninstall("x")

    database.move(e4)!!.marking shouldBe MoveMarking.TO_COUNTER
    database.getHold(start, posB)!!.marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun uninstallTurnsAMoveAnotherInstallMarksToCounterToCounter() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))
    installed(database, store, "y", e4.installed(MoveMarking.TO_COUNTER, 0))

    store.uninstall("x")

    database.move(e4)!!.marking shouldBe MoveMarking.TO_COUNTER
    store.node(start)!!.outgoing.getValue("e4").marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun uninstallCascadesThroughAPositionOnlyTheRepertoireReached() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(
      database,
      store,
      "x",
      e4.installed(MoveMarking.TO_REMEMBER, 0),
      e5.installed(MoveMarking.TO_REMEMBER, 1),
    )
    installed(
      database,
      store,
      "y",
      d4.installed(MoveMarking.TO_REMEMBER, 0),
      nf3.installed(MoveMarking.TO_REMEMBER, 1),
    )
    store.deleteMove(start, "e4")

    store.uninstall("y")

    database.isLive(e5) shouldBe false
    database.getPositionIncludingDeleted(posB)!!.isDeleted shouldBe true
    database.getPositionIncludingDeleted(posC)!!.isDeleted shouldBe true
  }

  @Test
  fun uninstallQueuesNoEdgeEntryForMovesNeverHeldManually() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(
      database,
      store,
      "x",
      e4.installed(MoveMarking.TO_REMEMBER, 0),
      e5.installed(MoveMarking.TO_REMEMBER, 1),
    )
    database.clearDirty(database.getOutbox())

    store.uninstall("x")

    val keys = database.getOutbox().map { it.key }
    keys.filterIsInstance<DirtyKey.EdgeKey>() shouldBe emptyList()
    database.getHoldIncludingDeleted(start, posB) shouldBe null
    keys shouldContainAll
      listOf(
        DirtyKey.RepertoireKey("x"),
        DirtyKey.TagKey(start, posB, "x"),
        DirtyKey.TagKey(posB, posC, "x"),
        DirtyKey.NodeKey(posB),
        DirtyKey.NodeKey(posC),
      )
  }

  @Test
  fun uninstallingTombstonesTheHoldOfAnOrphanedHeldMove() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))
    store.addMove(posB, "e5", posC, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    database.clearDirty(database.getOutbox())

    store.uninstall("x")

    database.getHoldIncludingDeleted(posB, posC)!!.isDeleted shouldBe true
    database.getOutbox().map { it.key } shouldContain DirtyKey.EdgeKey(posB, posC)
  }

  @Test
  fun uninstallTombstonesTheRegistryRow() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))

    store.uninstall("x")

    testRepertoireTagStore(database).repertoire("x") shouldBe null
    database.getRepertoireIncludingDeleted("x")!!.isDeleted shouldBe true
  }

  @Test
  fun uninstallClearsHasMoveToRememberOfAnOriginLeftWithoutMovesToRemember() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(start, "d4", posA, marking = MoveMarking.TO_COUNTER, fromDepth = 0)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))

    store.uninstall("x")

    database.getPosition(start)!!.hasMoveToRemember shouldBe false
  }

  @Test
  fun previewUninstallCountsWhatUninstallDeletes() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(start, "d4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    installed(
      database,
      store,
      "x",
      d4.installed(MoveMarking.TO_REMEMBER, 0),
      e4.installed(MoveMarking.TO_REMEMBER, 0),
      e5.installed(MoveMarking.TO_REMEMBER, 1),
      f5.installed(MoveMarking.TO_REMEMBER, 2),
    )

    val preview = store.previewUninstall("x")
    store.uninstall("x")

    preview shouldBe 3
    listOf(e4, e5, f5).count { !database.isLive(it) } shouldBe 3
    database.isLive(d4) shouldBe true
  }

  @Test
  fun reinstallAfterUninstallStartsTheMovesFromScratch() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))
    store.updateCardState(posB, CardStateFactory.new().copy(reps = 3))
    store.uninstall("x")

    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))

    store.node(posB)!!.cardState.reps shouldBe 0
    database.isLive(e4) shouldBe true
  }

  @Test
  fun uninstallOfAnOwnRepertoireIsRefused() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    testRepertoireTagStore(database).register("own", "Own", color = null)

    shouldThrow<IllegalArgumentException> { store.uninstall("own") }
    shouldThrow<IllegalArgumentException> { store.uninstall("missing") }
  }

  @Test
  fun uninstallLeavesTheOtherRepertoiresTagsAlone() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))
    installed(database, store, "y", e4.installed(MoveMarking.TO_REMEMBER, 0))

    store.uninstall("x")

    database.getTags(start, posB).map { it.repertoireId } shouldBe listOf("y")
    database.isLive(e4) shouldBe true
  }

  @Test
  fun anUpdateDeletesTheMovesTheNewVersionDropped() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(
      database,
      store,
      "x",
      e4.installed(MoveMarking.TO_REMEMBER, 0),
      e5.installed(MoveMarking.TO_REMEMBER, 1),
    )

    store.install("x", listOf(e4.installed(MoveMarking.TO_REMEMBER, 0)))

    database.isLive(e4) shouldBe true
    database.isLive(e5) shouldBe false
    database.getPositionIncludingDeleted(posC)!!.isDeleted shouldBe true
    database.getTags(posB, posC) shouldBe emptyList()
  }

  @Test
  fun anUpdateGivesKeptMovesTheNewMarkingUnlessTheUserMarkedThem() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(start, "d4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    installed(
      database,
      store,
      "x",
      e4.installed(MoveMarking.TO_REMEMBER, 0),
      d4.installed(MoveMarking.TO_REMEMBER, 0),
    )

    store.install(
      "x",
      listOf(e4.installed(MoveMarking.TO_COUNTER, 0), d4.installed(MoveMarking.TO_COUNTER, 0)),
    )

    database.move(e4)!!.marking shouldBe MoveMarking.TO_COUNTER
    database.move(d4)!!.marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun anUpdateKeepsAPositionTheNewVersionReachesThroughANewMove() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(
      database,
      store,
      "x",
      e4.installed(MoveMarking.TO_REMEMBER, 0),
      e5.installed(MoveMarking.TO_REMEMBER, 1),
    )
    val v2 =
      listOf(
        d4.installed(MoveMarking.TO_REMEMBER, 0),
        nf3.installed(MoveMarking.TO_REMEMBER, 1),
        e5.installed(MoveMarking.TO_REMEMBER, 1),
      )

    val preview = store.previewInstall("x", v2.map { TaggedEdge(it.from, it.to, it.move) })
    store.install("x", v2)

    preview shouldBe 1
    database.isLive(e4) shouldBe false
    database.isLive(e5) shouldBe true
    database.getPosition(posB) shouldNotBe null
  }

  @Test
  fun aSameVersionReinstallRestoresADeletedMoveAndDeletesNothing() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val v1 =
      listOf(e4.installed(MoveMarking.TO_REMEMBER, 0), e5.installed(MoveMarking.TO_REMEMBER, 1))
    installed(database, store, "x", *v1.toTypedArray())
    store.deleteMove(posB, "e5")

    val preview = store.previewInstall("x", v1.map { TaggedEdge(it.from, it.to, it.move) })
    store.install("x", v1)

    preview shouldBe 0
    database.isLive(e4) shouldBe true
    database.isLive(e5) shouldBe true
  }

  @Test
  fun aReinstallKeepsTheUsersOwnMovesTaggedWithTheRepertoire() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val tagStore = testRepertoireTagStore(database)
    installed(database, store, "x", e4.installed(MoveMarking.TO_REMEMBER, 0))
    store.addMove(posB, "e5", posC, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    tagStore.tag(posB, posC, "x")

    store.install("x", listOf(e4.installed(MoveMarking.TO_REMEMBER, 0)))

    tagStore.tagsFor(posB, posC) shouldBe setOf("x")
  }

  @Test
  fun uninstallTombstonesTheRegistryRowAfterReleasingTheHolds() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(
      database,
      store,
      "x",
      e4.installed(MoveMarking.TO_REMEMBER, 0),
      e5.installed(MoveMarking.TO_REMEMBER, 1),
    )
    database.clearDirty(database.getOutbox())

    store.uninstall("x")

    val outbox = database.getOutbox()
    val registrySeq = outbox.single { it.key == DirtyKey.RepertoireKey("x") }.deviceSeq
    val lastTagSeq = outbox.filter { it.key is DirtyKey.TagKey }.maxOf { it.deviceSeq }
    (registrySeq > lastTagSeq) shouldBe true
  }

  @Test
  fun uninstallRemovesAManualHoldTheCascadeCutsOff() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    installed(
      database,
      store,
      "x",
      e4.installed(MoveMarking.TO_REMEMBER, 0),
      e5.installed(MoveMarking.TO_REMEMBER, 1),
    )
    store.addMove(posB, "e5", posC, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    database.clearDirty(database.getOutbox())

    store.uninstall("x")

    database.isLive(e5) shouldBe false
    database.getOutbox().map { it.key } shouldContainAll listOf(DirtyKey.EdgeKey(posB, posC))
  }
}
