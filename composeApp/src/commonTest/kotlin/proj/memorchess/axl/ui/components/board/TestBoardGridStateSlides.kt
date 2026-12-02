package proj.memorchess.axl.ui.components.board

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.config.MOVE_ANIMATION_SPEED_SETTING
import proj.memorchess.axl.core.config.MoveAnimationSpeed
import proj.memorchess.axl.core.config.REDUCE_MOTION_SETTING
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.ChessPiece
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.engine.PieceKind
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.core.interactions.InteractionsManager
import proj.memorchess.axl.test_util.TestWithKoin

/** What the board draws while and after a move slides: the mover, the captured piece, promotion. */
class TestBoardGridStateSlides : TestWithKoin() {

  private val whitePawn = ChessPiece(PieceKind.PAWN, Player.WHITE)
  private val blackPawn = ChessPiece(PieceKind.PAWN, Player.BLACK)
  private val whiteQueen = ChessPiece(PieceKind.QUEEN, Player.WHITE)
  private val blackRook = ChessPiece(PieceKind.ROOK, Player.BLACK)

  @Test
  fun aPlainMoveSlidesAndEmptiesBothTilesUntilItEnds() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter()

    manager.playMove("e4")

    state.slides.toList() shouldBe
      listOf(PieceSlide(square("e2"), square("e4"), whitePawn, capturedAt = null))
    state.displayedPieces[square("e2")] shouldBe null
    state.displayedPieces[square("e4")] shouldBe null
    state.tileToPiece[square("e4")] shouldBe whitePawn
  }

  @Test
  fun finishingASlideShowsTheMovedPieceAndEndsTheSlide() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter()
    manager.playMove("e4")

    state.finishSlide(state.slides.single())

    state.slides.shouldBeEmpty()
    state.displayedPieces[square("e4")] shouldBe whitePawn
    state.displayedPieces[square("e2")] shouldBe null
  }

  @Test
  fun aCapturedPieceStaysOnItsTileUntilTheSlideEnds() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter("e4", "d5")

    manager.playMove("exd5")

    state.slides.single().capturedAt shouldBe square("d5")
    state.displayedPieces[square("d5")] shouldBe blackPawn
    state.displayedPieces[square("e4")] shouldBe null
    state.tileToPiece[square("d5")] shouldBe whitePawn
  }

  @Test
  fun theCapturedPieceIsReplacedByTheCapturerWhenTheSlideEnds() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter("e4", "d5")
    manager.playMove("exd5")

    state.finishSlide(state.slides.single())

    state.displayedPieces[square("d5")] shouldBe whitePawn
  }

  @Test
  fun theEnPassantVictimStaysOnItsTileUntilTheSlideEnds() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter("e4", "a6", "e5", "d5")

    manager.playMove("exd6")

    state.slides.toList() shouldBe
      listOf(PieceSlide(square("e5"), square("d6"), whitePawn, capturedAt = square("d5")))
    state.displayedPieces[square("d5")] shouldBe blackPawn
    state.displayedPieces[square("d6")] shouldBe null
  }

  @Test
  fun theEnPassantVictimDisappearsWhenTheSlideEnds() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter("e4", "a6", "e5", "d5")
    manager.playMove("exd6")

    state.finishSlide(state.slides.single())

    state.displayedPieces[square("d5")] shouldBe null
    state.displayedPieces[square("d6")] shouldBe whitePawn
  }

  @Test
  fun aBlackEnPassantCaptureKeepsItsVictimToo() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter("a3", "d5", "a4", "d4", "e4")

    manager.playMove("dxe3")

    state.slides.single().capturedAt shouldBe square("e4")
    state.displayedPieces[square("e4")] shouldBe whitePawn
  }

  @Test
  fun aPawnMovingPastAnEnemyPawnIsNotAnEnPassantCapture() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter("e4", "a6", "e5", "d6")

    manager.playMove("exd6")

    state.slides.single().capturedAt shouldBe square("d6")
  }

  @Test
  fun aPromotingPawnSlidesAsAPawnAndLeavesItsTargetEmpty() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter(position = PROMOTION_POSITION)
    state.onTileClick(square("h7").toPair())
    state.onTileClick(square("h8").toPair())
    state.applyPromotion(PieceKind.QUEEN)

    manager.needPromotion.value shouldBe false
    state.slides.toList() shouldBe
      listOf(PieceSlide(square("h7"), square("h8"), whitePawn, capturedAt = null))
    state.displayedPieces[square("h8")] shouldBe null
    state.displayedPieces[square("h7")] shouldBe null
  }

  @Test
  fun thePromotedPieceReplacesThePawnWhenTheSlideEnds() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, _) = boardAfter(position = PROMOTION_POSITION)
    state.onTileClick(square("h7").toPair())
    state.onTileClick(square("h8").toPair())
    state.applyPromotion(PieceKind.QUEEN)

    state.finishSlide(state.slides.single())

    state.displayedPieces[square("h8")] shouldBe whiteQueen
  }

  @Test
  fun aPromotionThatCapturesKeepsTheCapturedPieceUntilTheSlideEnds() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, _) = boardAfter(position = PROMOTION_CAPTURE_POSITION)
    state.onTileClick(square("h7").toPair())
    state.onTileClick(square("g8").toPair())
    state.applyPromotion(PieceKind.QUEEN)

    val slide = state.slides.single()

    slide.piece shouldBe whitePawn
    slide.capturedAt shouldBe square("g8")
    state.displayedPieces[square("g8")] shouldBe blackRook
    state.finishSlide(slide)
    state.displayedPieces[square("g8")] shouldBe whiteQueen
  }

  @Test
  fun castlingSlidesTheKingAndTheRookWithoutAnyCapture() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter(position = CASTLING_POSITION)

    manager.playMove("O-O")

    state.slides shouldHaveSize 2
    state.slides.map { it.from to it.to }.toSet() shouldBe
      setOf(square("e1") to square("g1"), square("h1") to square("f1"))
    state.slides.map { it.capturedAt }.toSet() shouldBe setOf(null)
    state.displayedPieces[square("g1")] shouldBe null
    state.displayedPieces[square("f1")] shouldBe null
  }

  @Test
  fun aMoveWithNoAnimationSpeedJumpsStraightToTheFinalPosition() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NONE)
    val (state, manager) = boardAfter("e4", "d5")

    manager.playMove("exd5")

    state.slides.shouldBeEmpty()
    state.displayedPieces[square("d5")] shouldBe whitePawn
    state.displayedPieces[square("e4")] shouldBe null
  }

  @Test
  fun reducedMotionJumpsStraightToTheFinalPositionWhateverTheSpeed() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    REDUCE_MOTION_SETTING.setValue(true)
    val (state, _) = boardAfter(position = PROMOTION_POSITION)
    state.onTileClick(square("h7").toPair())
    state.onTileClick(square("h8").toPair())

    state.applyPromotion(PieceKind.QUEEN)

    state.slides.shouldBeEmpty()
    state.displayedPieces[square("h8")] shouldBe whiteQueen
  }

  @Test
  fun aMoveDuringASlideSettlesTheEarlierOneFirst() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter()
    manager.playMove("e4")

    manager.playMove("d5")

    state.slides.single().to shouldBe square("d5")
    state.displayedPieces[square("e4")] shouldBe whitePawn
  }

  @Test
  fun aResetDuringASlideEndsItAtTheEnginePosition() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter()
    manager.playMove("e4")

    manager.reset()

    state.slides.shouldBeEmpty()
    state.displayedPieces[square("e2")] shouldBe whitePawn
    state.displayedPieces[square("e4")] shouldBe null
  }

  @Test
  fun finishingAnAlreadyEndedSlideChangesNothing() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, manager) = boardAfter("e4", "d5")
    manager.playMove("exd5")
    val slide = state.slides.single()
    manager.playMove("Qxd5")

    state.finishSlide(slide)

    state.slides.single().to shouldBe square("d5")
    state.displayedPieces[square("d5")] shouldBe whitePawn
  }

  @Test
  fun everyTileHasAGridIndexThatMapsBackToIt() = test {
    for (inverted in listOf(false, true)) {
      val state = BoardGridState(inverted, TestInteractionsManager(GameEngine()))
      for (row in 0..7) {
        for (col in 0..7) {
          val location = BoardLocation(row, col)

          state.getBoardLocationAt(state.squareIndexOf(location)) shouldBe location
        }
      }
    }
  }

  @Test
  fun theCornersSitAtTheOppositeEndsOfTheGridWhenInverted() = test {
    val upright = BoardGridState(false, TestInteractionsManager(GameEngine()))
    val inverted = BoardGridState(true, TestInteractionsManager(GameEngine()))

    upright.squareIndexOf(square("a8")) shouldBe 0
    upright.squareIndexOf(square("h1")) shouldBe 63
    inverted.squareIndexOf(square("a8")) shouldBe 63
    inverted.squareIndexOf(square("h1")) shouldBe 0
  }

  private suspend fun boardAfter(
    vararg moves: String,
    position: PositionKey? = null,
  ): Pair<BoardGridState, TestInteractionsManager> {
    val engine = if (position == null) GameEngine() else GameEngine(position)
    val manager = TestInteractionsManager(engine)
    val state = BoardGridState(inverted = false, interactionsManager = manager)
    val previousSpeed = MOVE_ANIMATION_SPEED_SETTING.getValue()
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NONE)
    moves.forEach { manager.playMove(it) }
    MOVE_ANIMATION_SPEED_SETTING.setValue(previousSpeed)
    return state to manager
  }

  private fun square(name: String) = BoardLocation(name[1] - '1', name[0] - 'a')

  private fun BoardLocation.toPair() = row to col

  private class TestInteractionsManager(engine: GameEngine) : InteractionsManager(engine) {
    override suspend fun afterPlayMove(move: String) {
      callCallBacks()
    }
  }

  private companion object {
    val PROMOTION_POSITION = PositionKey.parseOrNull("k7/7P/8/8/8/8/8/K7 w -")!!
    val PROMOTION_CAPTURE_POSITION = PositionKey.parseOrNull("k5r1/7P/8/8/8/8/8/K7 w -")!!
    val CASTLING_POSITION = PositionKey.parseOrNull("r3k2r/8/8/8/8/8/8/R3K2R w KQkq")!!
  }
}
