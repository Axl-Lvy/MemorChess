package proj.memorchess.axl.core.graph

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3
import proj.memorchess.axl.testpositions.TestPositions.START

/** Behavioural tests for the demand paged graph, driven through [TreeStore]. */
class TestOpeningTree {

  private val startPos = START
  private val posA = AFTER_E4
  private val posB = AFTER_E4_E5
  private val posC = AFTER_E4_E5_NF3

  @Test
  fun computeStateWithEmptyIncoming() = runTest {
    val store = testTreeStore(TestDatabases.empty())
    store.ensurePosition(startPos, 0)
    assertEquals(NodeState.FIRST, store.computeState(startPos, null))
  }

  @Test
  fun computeStateUnknownPosition() = runTest {
    val store = testTreeStore(TestDatabases.empty())
    assertEquals(NodeState.UNKNOWN, store.computeState(startPos, null))
  }

  @Test
  fun computeStateSavedGood() = runTest {
    val store = testTreeStore(TestDatabases.empty())
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    assertEquals(NodeState.SAVED_GOOD, store.computeState(posA, startPos))
  }

  @Test
  fun computeStateSavedBad() = runTest {
    val store = testTreeStore(TestDatabases.empty())
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_COUNTER,
      fromDepth = 0,
    )
    assertEquals(NodeState.SAVED_BAD, store.computeState(posA, startPos))
  }

  @Test
  fun computeStateMixedGoodBadReturnsBadState() = runTest {
    val store = testTreeStore(TestDatabases.empty())
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posB,
      move = "d4",
      to = posA,
      marking = MoveMarking.TO_COUNTER,
      fromDepth = 0,
    )
    assertEquals(NodeState.BAD_STATE, store.computeState(posA, startPos))
  }

  @Test
  fun computeStateSavedGoodButUnknownMove() = runTest {
    val store = testTreeStore(TestDatabases.empty())
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    assertEquals(NodeState.SAVED_GOOD_BUT_UNKNOWN_MOVE, store.computeState(posA, posB))
  }

  @Test
  fun ensurePositionUpdatesDepthToMinimum() = runTest {
    val store = testTreeStore(TestDatabases.empty())
    store.ensurePosition(posA, 5)
    assertEquals(5, store.getDepth(posA))
    store.ensurePosition(posA, 2)
    assertEquals(2, store.getDepth(posA))
    store.ensurePosition(posA, 10)
    assertEquals(2, store.getDepth(posA))
  }

  @Test
  fun updateCardStateOnUnknownPositionIsANoOp() = runTest {
    val store = testTreeStore(TestDatabases.empty())
    // posA is not in the graph. The call should log a warning and return without throwing.
    store.updateCardState(posA, CardStateFactory.new())
    assertNull(store.node(posA))
  }
}
