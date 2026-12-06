package proj.memorchess.axl.core.graph

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.InMemoryDatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_D5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_NF6
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3

/**
 * A stored depth follows the shortest live path from the start when a [TreeStore] write cuts it.
 */
class TestTreeStoreDepth {

  private val start = PositionKey.START_POSITION
  private val a = AFTER_E4
  private val b = AFTER_E4_E5
  private val c = AFTER_E4_E5_NF3
  private val shortcut = AFTER_D4
  private val target = AFTER_D4_D5
  private val child = AFTER_C4
  private val grandchild = AFTER_D4_NF6

  private suspend fun InMemoryDatabaseQueryManager.depthOf(key: PositionKey): Int? =
    getPosition(key)?.depth

  /** Saves the line [path] from the start, one move to remember per step. */
  private suspend fun TreeStore.saveLine(vararg path: Pair<String, PositionKey>) {
    var from = start
    for ((move, to) in path) {
      addMove(from, move, to, marking = MoveMarking.TO_REMEMBER, fromDepth = getDepth(from))
      from = to
    }
  }

  /** Reaches [target] at depth 4 by a long line and at depth 2 through [shortcut]. */
  private suspend fun TreeStore.saveLongAndShortLines() {
    ensurePosition(start, 0)
    saveLine("e4" to a, "e5" to b, "Nf3" to c, "Nc6" to target, "Bb5" to child)
    saveLine("d4" to shortcut, "d5" to target)
  }

  @Test
  fun savingAShorterLineLowersThePositionAndItsDescendants() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.ensurePosition(start, 0)
    store.saveLine("e4" to a, "e5" to b, "Nf3" to c, "Nc6" to target, "Bb5" to child)

    store.saveLine("d4" to shortcut, "d5" to target)

    listOf(target, child).map { database.depthOf(it) } shouldBe listOf(2, 3)
  }

  @Test
  fun aBatchThatSavesAShorterLineLowersTheDescendantsOutsideTheBatch() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.ensurePosition(start, 0)
    store.saveLine("e4" to a, "e5" to b, "Nf3" to c, "Nc6" to target, "Bb5" to child)

    store.addMoves(
      listOf(
        MoveInsertion(start, "d4", shortcut, marking = MoveMarking.TO_REMEMBER, fromDepth = 0),
        MoveInsertion(shortcut, "d5", target, marking = MoveMarking.TO_REMEMBER, fromDepth = 1),
      ),
    )

    listOf(target, child).map { database.depthOf(it) } shouldBe listOf(2, 3)
  }

  @Test
  fun installingAShorterLineLowersTheDescendantsOutsideTheRepertoire() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.ensurePosition(start, 0)
    store.saveLine("e4" to a, "e5" to b, "Nf3" to c, "Nc6" to target, "Bb5" to child)
    testRepertoireTagStore(database).register("r", "r", color = null, installedVersion = 1)

    store.install(
      "r",
      listOf(
        InstalledMove(start, "d4", shortcut, marking = MoveMarking.TO_REMEMBER, fromDepth = 0),
        InstalledMove(shortcut, "d5", target, marking = MoveMarking.TO_REMEMBER, fromDepth = 1),
      ),
    )

    listOf(target, child).map { database.depthOf(it) } shouldBe listOf(2, 3)
  }

  @Test
  fun deletingTheShortLineRaisesThePositionAndItsDescendants() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.saveLongAndShortLines()

    store.deleteMove(shortcut, "d5")

    listOf(target, child).map { database.depthOf(it) } shouldBe listOf(4, 5)
  }

  @Test
  fun aSecondParentAtTheSameDepthKeepsTheDepth() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.ensurePosition(start, 0)
    store.saveLine("e4" to a, "e5" to target)
    store.saveLine("d4" to shortcut, "d5" to target)

    store.deleteMove(shortcut, "d5")

    database.depthOf(target) shouldBe 2
  }

  @Test
  fun aDescendantWithItsOwnShorterPathIsNotRaised() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.saveLongAndShortLines()
    store.saveLine("c4" to child)

    store.deleteMove(shortcut, "d5")

    listOf(target, child).map { database.depthOf(it) } shouldBe listOf(4, 1)
  }

  @Test
  fun aPositionCutOffFromTheStartSortsLast() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.ensurePosition(start, 0)
    store.saveLine("e4" to a, "e5" to b)

    store.deleteMove(start, "e4")

    listOf(a, b).map { database.depthOf(it) } shouldBe listOf(Int.MAX_VALUE, Int.MAX_VALUE)
  }

  @Test
  fun aMoveSavedFromAPositionCutOffFromTheStartSortsLast() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.ensurePosition(start, 0)
    store.saveLine("e4" to a)
    store.deleteMove(start, "e4")

    store.addMove(a, "e5", b, marking = MoveMarking.TO_REMEMBER, fromDepth = store.getDepth(a))

    database.depthOf(b) shouldBe Int.MAX_VALUE
  }

  @Test
  fun aCycleCutOffFromTheStartSortsLast() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.ensurePosition(start, 0)
    store.saveLine("Nf3" to a, "Nf6" to b, "Ng1" to c)
    store.addMove(c, "Ng8", a, marking = MoveMarking.TO_REMEMBER, fromDepth = store.getDepth(c))

    store.deleteMove(start, "Nf3")

    listOf(a, b, c).map { database.depthOf(it) } shouldBe List(3) { Int.MAX_VALUE }
  }

  @Test
  fun aMoveSavedAfterTheRaiseKeepsTheRaisedDepth() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.saveLongAndShortLines()
    store.deleteMove(shortcut, "d5")

    store.addMove(
      target,
      "a6",
      grandchild,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = store.getDepth(target),
    )

    listOf(target, grandchild).map { database.depthOf(it) } shouldBe listOf(4, 5)
  }

  @Test
  fun deletingTheShortcutPositionRaisesThePositionItReached() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.saveLongAndShortLines()

    store.deleteNode(shortcut)

    listOf(target, child).map { database.depthOf(it) } shouldBe listOf(4, 5)
  }

  @Test
  fun uninstallingTheShortLineRaisesThePositionItReached() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    store.ensurePosition(start, 0)
    store.saveLine("e4" to a, "e5" to b, "Nf3" to c, "Nc6" to target, "Bb5" to child)
    testRepertoireTagStore(database).register("r", "r", color = null, installedVersion = 1)
    store.install(
      "r",
      listOf(
        InstalledMove(start, "d4", shortcut, marking = MoveMarking.TO_REMEMBER, fromDepth = 0),
        InstalledMove(shortcut, "d5", target, marking = MoveMarking.TO_REMEMBER, fromDepth = 1),
      ),
    )
    database.depthOf(target) shouldBe 2

    store.uninstall("r")

    listOf(target, child).map { database.depthOf(it) } shouldBe listOf(4, 5)
  }
}
