package proj.memorchess.axl.ui.components.board

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import org.koin.core.component.inject
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.BoardMove
import proj.memorchess.axl.core.graph.RepertoireTagStore
import proj.memorchess.axl.core.graph.TreeStore
import proj.memorchess.axl.core.interactions.LinesExplorer
import proj.memorchess.axl.test_util.TestWithKoin

class TestBoardMoveHints : TestWithKoin() {
  private val treeStore: TreeStore by inject()
  private val tagStore: RepertoireTagStore by inject()

  private suspend fun explorer(position: PositionKey? = null): LinesExplorer =
    LinesExplorer(position, treeStore, tagStore).also { it.initState() }

  private fun gridOf(explorer: LinesExplorer, inverted: Boolean = false) =
    BoardGridState(inverted, explorer)

  private suspend fun LinesExplorer.click(tile: String) =
    clickOnTile(Pair(tile[1] - '1', tile[0] - 'a'))

  private suspend fun LinesExplorer.play(from: String, to: String) {
    click(from)
    click(to)
  }

  @Test
  fun aFreshBoardShowsNoHints() = test {
    val grid = gridOf(explorer())

    grid.lastMove.shouldBeNull()
    grid.legalTargets shouldBe emptySet()
    grid.captureTargets shouldBe emptySet()
  }

  @Test
  fun selectingAPieceShowsItsLegalTargetsAsDots() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)

    explorer.click("e2")

    grid.legalTargets shouldBe setOf(BoardLocation(2, 4), BoardLocation(3, 4))
    grid.captureTargets shouldBe emptySet()
  }

  @Test
  fun selectingAPieceOfTheOtherSideShowsNoHints() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)

    explorer.click("e7")

    grid.legalTargets shouldBe emptySet()
  }

  @Test
  fun aLegalTargetHoldingAPieceIsACaptureTarget() = test {
    val explorer = explorer(PositionKey.parseOrNull("4k3/8/8/3p4/4P3/8/8/4K3 w -")!!)
    val grid = gridOf(explorer)

    explorer.click("e4")

    grid.legalTargets shouldBe setOf(BoardLocation(4, 4), BoardLocation(4, 3))
    grid.captureTargets shouldBe setOf(BoardLocation(4, 3))
  }

  @Test
  fun anEnPassantTargetIsADotBecauseItsSquareIsEmpty() = test {
    val explorer = explorer(PositionKey.parseOrNull("4k3/8/8/3pP3/8/8/8/4K3 w - d6")!!)
    val grid = gridOf(explorer)

    explorer.click("e5")

    grid.legalTargets shouldBe setOf(BoardLocation(5, 4), BoardLocation(5, 3))
    grid.captureTargets shouldBe emptySet()
  }

  @Test
  fun selectingAnotherPieceReplacesTheTargets() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)
    explorer.click("e2")

    explorer.click("g1")

    grid.legalTargets shouldBe setOf(BoardLocation(2, 5), BoardLocation(2, 7))
  }

  @Test
  fun playingAMoveClearsTheTargetsAndShowsTheLastMove() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)

    explorer.play("e2", "e4")

    grid.legalTargets shouldBe emptySet()
    grid.lastMove shouldBe BoardMove(BoardLocation(1, 4), BoardLocation(3, 4))
  }

  @Test
  fun aMovePlayedByTheOtherSideBecomesTheLastMove() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)
    explorer.play("e2", "e4")

    explorer.play("e7", "e5")

    grid.lastMove shouldBe BoardMove(BoardLocation(6, 4), BoardLocation(4, 4))
  }

  @Test
  fun aMovePlayedInSanBecomesTheLastMove() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)

    explorer.playMove("Nf3")

    grid.lastMove shouldBe BoardMove(BoardLocation(0, 6), BoardLocation(2, 5))
  }

  @Test
  fun anIllegalMoveLeavesTheLastMoveAlone() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)
    explorer.play("e2", "e4")

    explorer.play("e7", "e3")

    grid.lastMove shouldBe BoardMove(BoardLocation(1, 4), BoardLocation(3, 4))
  }

  @Test
  fun goingBackShowsTheMoveBeforeAndNothingAtTheRoot() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)
    explorer.play("e2", "e4")
    explorer.play("e7", "e5")

    explorer.back()

    grid.lastMove shouldBe BoardMove(BoardLocation(1, 4), BoardLocation(3, 4))

    explorer.back()

    grid.lastMove.shouldBeNull()
  }

  @Test
  fun goingForwardShowsTheReplayedMove() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)
    explorer.play("e2", "e4")
    explorer.play("e7", "e5")
    explorer.back()

    explorer.forward()

    grid.lastMove shouldBe BoardMove(BoardLocation(6, 4), BoardLocation(4, 4))
  }

  @Test
  fun jumpingToTheStartAndToTheEndFollowsTheHistory() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)
    explorer.play("e2", "e4")
    explorer.play("e7", "e5")

    explorer.first()

    grid.lastMove.shouldBeNull()

    explorer.last()

    grid.lastMove shouldBe BoardMove(BoardLocation(6, 4), BoardLocation(4, 4))
  }

  @Test
  fun resettingClearsTheLastMove() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)
    explorer.play("e2", "e4")

    explorer.reset()

    grid.lastMove.shouldBeNull()
  }

  @Test
  fun goingBackDropsTheSelectionAndItsTargets() = test {
    val explorer = explorer()
    val grid = gridOf(explorer)
    explorer.play("e2", "e4")
    explorer.play("e7", "e5")
    explorer.click("d2")
    grid.legalTargets shouldBe setOf(BoardLocation(2, 3), BoardLocation(3, 3))

    explorer.back()

    grid.legalTargets shouldBe emptySet()
  }

  @Test
  fun flippingTheBoardKeepsTheLastMove() = test {
    val explorer = explorer()
    explorer.play("e2", "e4")

    gridOf(explorer, inverted = true).lastMove shouldBe
      BoardMove(BoardLocation(1, 4), BoardLocation(3, 4))
  }
}
