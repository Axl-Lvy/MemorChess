package proj.memorchess.axl.core.pgn

import io.kotest.matchers.shouldBe
import kotlin.test.Test

class TestPgnMoveText {

  @Test
  fun formatsWhiteAndBlackMovesWithNumbers() {
    formatMoveText(listOf("e4", "c6", "d4")) shouldBe "1. e4 c6 2. d4"
  }

  @Test
  fun emptyListGivesEmptyText() {
    formatMoveText(emptyList()) shouldBe ""
  }

  @Test
  fun keepsTheTextWhenItFitsExactlyAndCutsOneCharacterLess() {
    val sans = listOf("e4", "c6", "d4", "d5")
    val full = "1. e4 c6 2. d4 d5"

    formatMoveText(sans, maxLength = full.length) shouldBe full
    formatMoveText(sans, maxLength = full.length - 1) shouldBe "1. e4 c6 2. d4…"
  }

  @Test
  fun cutsAtAMoveBoundaryEvenWhenTheLimitFallsInsideAMove() {
    formatMoveText(listOf("e4", "c6", "Nf3"), maxLength = 13) shouldBe "1. e4 c6…"
  }

  @Test
  fun firstLineFollowsTheMainlineOnly() {
    val game = PgnParser.parse("1. e4 (1. d4 d5) c6 (1... e5) 2. d4 *").single()

    game.firstLine() shouldBe listOf("e4", "c6", "d4")
  }

  @Test
  fun firstLineOfAGameWithoutMovesIsEmpty() {
    PgnParser.parse("[Event \"x\"]\n\n*").single().firstLine() shouldBe emptyList()
  }
}
