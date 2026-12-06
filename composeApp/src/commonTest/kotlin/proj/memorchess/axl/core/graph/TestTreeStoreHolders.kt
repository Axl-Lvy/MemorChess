package proj.memorchess.axl.core.graph

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.TagMarking
import proj.memorchess.axl.core.data.TaggedEdge
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5

/** Manual holds and install holds written through [TreeStore]. */
class TestTreeStoreHolders {

  private val start = PositionKey.START_POSITION
  private val posA = AFTER_E4
  private val posB = AFTER_E4_E5

  private suspend fun InMemoryDatabaseQueryManager.move(from: PositionKey, san: String): DataMove =
    getPositionIncludingDeleted(from)!!.previousAndNextMoves.nextMoves.getValue(san)

  /** A store whose position writes fail, as when the app is killed before the moves persist. */
  private class FailingPositionWrites(delegate: DatabaseQueryManager) :
    DatabaseQueryManager by delegate {
    override suspend fun insertNodes(vararg positions: DataNode) = error("killed")
  }

  @Test
  fun addMoveQueuesNoHoldWhenItsMoveFailsToPersist() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(FailingPositionWrites(database))

    shouldThrow<IllegalStateException> {
      store.addMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    }

    database.getHold(start, posA) shouldBe null
    database.getOutbox() shouldBe emptyList()
  }

  @Test
  fun addMovesQueuesNoHoldWhenTheMovesFailToPersist() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(FailingPositionWrites(database))

    shouldThrow<IllegalStateException> {
      store.addMoves(
        listOf(MoveInsertion(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)),
      )
    }

    database.getHold(start, posA) shouldBe null
    database.getOutbox() shouldBe emptyList()
  }

  @Test
  fun installWritesMovesWithNoManualHold() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)

    store.install(
      "a",
      listOf(InstalledMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)),
    )

    database.move(start, "e4").marking shouldBe MoveMarking.TO_REMEMBER
    database.getHold(start, posA)?.marking shouldBe null
  }

  @Test
  fun twoInstallsFollowToRememberOverToCounter() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)

    store.install(
      "a",
      listOf(InstalledMove(start, "Nf3", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)),
    )
    store.install(
      "b",
      listOf(InstalledMove(start, "Nf3", posA, marking = MoveMarking.TO_COUNTER, fromDepth = 0)),
    )

    database.move(start, "Nf3").marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun installNeverOverridesAnOwnMarking() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(start, "e4", posA, marking = MoveMarking.TO_COUNTER, fromDepth = 0)

    store.install(
      "a",
      listOf(InstalledMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)),
    )

    database.move(start, "e4").marking shouldBe MoveMarking.TO_COUNTER
    database.getHold(start, posA)?.marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun aSavedMoveIsAManualHold() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)

    store.addMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)

    database.getHold(start, posA)?.marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun holdManuallyPinsTheEffectiveMarking() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val tagStore = testRepertoireTagStore(database)
    store.install(
      "a",
      listOf(InstalledMove(start, "e4", posA, marking = MoveMarking.TO_COUNTER, fromDepth = 0)),
    )

    store.holdManually(tagStore.edgesTaggedWith("a"))

    database.getHold(start, posA)?.marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun forkHoldsEverySourceMoveAndTagsTheForkWithoutMarking() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install(
      "a",
      listOf(
        InstalledMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0),
        InstalledMove(posA, "e5", posB, marking = MoveMarking.TO_COUNTER, fromDepth = 1),
      ),
    )

    store.fork("a", "b", "B", color = null)

    database.getHold(start, posA)?.marking shouldBe MoveMarking.TO_REMEMBER
    database.getHold(posA, posB)?.marking shouldBe MoveMarking.TO_COUNTER
    database.getTags(start, posA).single { it.repertoireId == "b" }.marking shouldBe
      TagMarking.MembershipOnly
  }

  @Test
  fun reinstallingADeletedMoveKeepsTheManualHoldTombstone() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.addMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.deleteMove(start, "e4")
    val tombstone = database.getHoldIncludingDeleted(start, posA)!!

    store.install(
      "a",
      listOf(InstalledMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)),
    )

    database.move(start, "e4").marking shouldBe MoveMarking.TO_REMEMBER
    tombstone.isDeleted shouldBe true
    database.getHoldIncludingDeleted(start, posA) shouldBe tombstone
  }

  @Test
  fun addingAMoveWritesAHoldWithItsMarking() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)

    store.addMove(start, "e4", posA, marking = MoveMarking.TO_COUNTER, fromDepth = 0)

    val hold = database.getHold(start, posA)!!
    hold.marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun anExplorationMoveWritesNoHold() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)

    store.addMove(start, "e4", posA, marking = EdgeMarking.Unclassified, fromDepth = 0)

    database.getHoldIncludingDeleted(start, posA) shouldBe null
  }

  @Test
  fun holdManuallyWritesAHoldForAnInstalledMove() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.install(
      "a",
      listOf(InstalledMove(start, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)),
    )

    store.holdManually(listOf(TaggedEdge(start, posA, "e4")))

    database.getHold(start, posA)!!.marking shouldBe MoveMarking.TO_REMEMBER
  }
}
