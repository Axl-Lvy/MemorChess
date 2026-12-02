package proj.memorchess.axl.testpositions

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import kotlin.test.Test
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_D5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_NF6
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_C5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3_NC6
import proj.memorchess.axl.testpositions.TestPositions.AFTER_NF3
import proj.memorchess.axl.testpositions.TestPositions.CASTLED
import proj.memorchess.axl.testpositions.TestPositions.EN_PASSANT
import proj.memorchess.axl.testpositions.TestPositions.KING_MOVED
import proj.memorchess.axl.testpositions.TestPositions.PROMOTED
import proj.memorchess.axl.testpositions.TestPositions.START
import proj.memorchess.axl.testpositions.TestPositions.after
import proj.memorchess.axl.testpositions.TestPositions.distinct
import proj.memorchess.axl.testpositions.TestPositions.unused

class TestTestPositions {

  private val named =
    listOf(
      START,
      AFTER_E4,
      AFTER_E4_E5,
      AFTER_E4_E5_NF3,
      AFTER_E4_E5_NF3_NC6,
      AFTER_E4_C5,
      AFTER_D4,
      AFTER_D4_D5,
      AFTER_D4_NF6,
      AFTER_C4,
      AFTER_NF3,
      EN_PASSANT,
      CASTLED,
      KING_MOVED,
      PROMOTED,
    )

  @Test
  fun namedPositionsAreDistinct() {
    named.toSet() shouldHaveSize named.size
  }

  @Test
  fun startIsTheStartPosition() {
    START shouldBe PositionKey.START_POSITION
  }

  @Test
  fun afterPlaysTheMovesFromTheStart() {
    after("e4", "e5") shouldBe AFTER_E4_E5
  }

  @Test
  fun enPassantKeepsItsSquare() {
    EN_PASSANT.value shouldEndWith " d6"
  }

  @Test
  fun movedKingLosesBothRights() {
    KING_MOVED.value shouldEndWith " b kq"
  }

  @Test
  fun capturedCornerRookLosesItsRight() {
    PROMOTED.value shouldEndWith " b KQk"
  }

  @Test
  fun deepLinesLeadToTheirNamedPositions() {
    TestPositions.DEEP_LINES.map { after(*it.toTypedArray()) } shouldBe
      listOf(EN_PASSANT, CASTLED, KING_MOVED, PROMOTED)
  }

  @Test
  fun distinctIsStableAndUnique() {
    val pool = distinct(2_500)

    pool.toSet() shouldHaveSize 2_500
    distinct(10) shouldBe pool.take(10)
  }

  @Test
  fun distinctWalksBreadthFirstInSquareOrder() {
    val pool = distinct(5_000)

    pool[1].value shouldBe "rnbqkbnr/pppppppp/8/8/8/N7/PPPPPPPP/R1BQKBNR b KQkq"
    pool[21].value shouldBe "rnbqkbnr/1ppppppp/8/p7/8/N7/PPPPPPPP/R1BQKBNR w KQkq"
    pool[2_499].value shouldBe "rnbqkbnr/ppppppp1/8/7p/P1P5/8/1P1PPPPP/RNBQKBNR b KQkq"
    pool[4_999].value shouldBe "rnbqkbnr/pppp1ppp/8/4p3/4P1P1/8/PPPP1P1P/RNBQKBNR b KQkq"
  }

  @Test
  fun unusedPositionsHaveAtMostFivePawnsOnEachStartingRank() {
    unused(500).forEach {
      it.pawnsOnStartingRank('P', 6) shouldBeLessThanOrEqual 5
      it.pawnsOnStartingRank('p', 1) shouldBeLessThanOrEqual 5
    }
  }

  @Test
  fun distinctAndNamedPositionsHaveAtLeastSixPawnsOnEachStartingRank() {
    (distinct(5_000) + named).forEach {
      it.pawnsOnStartingRank('P', 6) shouldBeGreaterThanOrEqual 6
      it.pawnsOnStartingRank('p', 1) shouldBeGreaterThanOrEqual 6
    }
  }

  private fun PositionKey.pawnsOnStartingRank(pawn: Char, fenRow: Int): Int =
    value.substringBefore(' ').split('/')[fenRow].count { it == pawn }

  @Test
  fun unusedNeverRepeats() {
    val first = unused(50)
    val second = unused(50)

    (first + second).toSet() shouldHaveSize 100
  }

  @Test
  fun everyFixtureIsCanonical() {
    distinct(500).forEach { it.isCanonical() shouldBe true }
  }
}
