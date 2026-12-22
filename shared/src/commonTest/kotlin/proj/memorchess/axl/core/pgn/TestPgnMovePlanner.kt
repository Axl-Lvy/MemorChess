package proj.memorchess.axl.core.pgn

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.engine.Player

class TestPgnMovePlanner {

  private fun plan(pgn: String, perspective: Player?) =
    PgnMovePlanner.plan(PgnParser.parse(pgn), perspective)

  @Test
  fun marksTheMovesOfThePerspectiveToRemember() {
    val planned = plan("1. e4 e5 2. f4", Player.WHITE)

    planned.map { it.move.move to it.move.marking } shouldBe
      listOf(
        "e4" to MoveMarking.TO_REMEMBER,
        "e5" to MoveMarking.TO_COUNTER,
        "f4" to MoveMarking.TO_REMEMBER,
      )
  }

  @Test
  fun withoutAPerspectiveEveryMoveIsToRemember() {
    plan("1. e4 e5", null).map { it.move.marking }.toSet() shouldBe setOf(MoveMarking.TO_REMEMBER)
  }

  @Test
  fun eachMoveKeepsTheLineThatLeadsToIt() {
    val planned = plan("1. e4 e5 (1... c5 2. b4) 2. f4", Player.WHITE)

    planned.map { it.line }.toSet() shouldBe
      setOf(
        listOf("e4"),
        listOf("e4", "e5"),
        listOf("e4", "e5", "f4"),
        listOf("e4", "c5"),
        listOf("e4", "c5", "b4"),
      )
  }

  @Test
  fun aMoveSharedByTwoGamesIsPlannedOnce() {
    val replayed = mutableListOf<Int>()

    val planned =
      PgnMovePlanner.plan(PgnParser.parse("1. e4 e5 *\n\n1. e4 c5 *"), Player.WHITE) {
        replayed += it
      }

    planned.map { it.move.move } shouldBe listOf("e4", "e5", "c5")
    replayed shouldBe listOf(1, 2)
  }

  @Test
  fun anOverDisambiguatedMoveGetsTheBoardSpelling() {
    plan("1. Ngf3", Player.WHITE).single().move.move shouldBe "Nf3"
  }

  @Test
  fun anIllegalMoveIsReported() {
    shouldThrow<IllegalPgnMoveException> { plan("1. e4 e5 2. Ke3", Player.WHITE) }
  }

  @Test
  fun gamesWithoutMovesPlanNothing() {
    PgnMovePlanner.plan(emptyList(), Player.WHITE) shouldBe emptyList()
  }
}
