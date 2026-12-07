package proj.memorchess.axl.ui.components.board

import androidx.compose.ui.geometry.Offset
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import proj.memorchess.axl.core.config.MOVE_ANIMATION_SPEED_SETTING
import proj.memorchess.axl.core.config.MoveAnimationSpeed
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.ChessPiece
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.engine.PieceKind
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.core.interactions.InteractionsManager
import proj.memorchess.axl.test_util.TestWithKoin

/** What the board shows while a piece is dragged, and after it is dropped. */
class TestBoardGridStateDrag : TestWithKoin() {

  private val whitePawn = ChessPiece(PieceKind.PAWN, Player.WHITE)
  private val whiteQueen = ChessPiece(PieceKind.QUEEN, Player.WHITE)
  private val whiteRook = ChessPiece(PieceKind.ROOK, Player.WHITE)

  @Test
  fun startingADragHidesThePieceOnItsOrigin() = test {
    val (state, _) = boardAfter()

    val started = state.startDrag(square("e2"), Offset.Zero, isTouch = false)

    started shouldBe true
    state.displayedPieces[square("e2")] shouldBe null
    state.drag?.from shouldBe square("e2")
  }

  @Test
  fun aDragOnAnOpponentPieceDoesNotStart() = test {
    val (state, _) = boardAfter()

    val started = state.startDrag(square("e7"), Offset.Zero, isTouch = false)

    started shouldBe false
    state.drag.shouldBeNull()
    state.displayedPieces[square("e7")] shouldBe ChessPiece(PieceKind.PAWN, Player.BLACK)
  }

  @Test
  fun aLegalDropShowsThePieceOnItsDestinationWithoutASlide() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, _) = boardAfter()
    state.startDrag(square("e2"), Offset.Zero, isTouch = false)

    state.drop(square("e4"))

    state.slides.shouldBeEmpty()
    state.displayedPieces[square("e4")] shouldBe whitePawn
    state.displayedPieces[square("e2")] shouldBe null
    state.drag.shouldBeNull()
  }

  @Test
  fun aDroppedCastleStillSlidesTheRook() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, _) = boardAfter(position = CASTLING_POSITION)
    state.startDrag(square("e1"), Offset.Zero, isTouch = false)

    state.drop(square("g1"))

    state.slides.toList() shouldBe
      listOf(PieceSlide(square("h1"), square("f1"), whiteRook, capturedAt = null))
  }

  @Test
  fun aDroppedCaptureShowsOnlyTheCapturer() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, _) = boardAfter("e4", "d5")
    state.startDrag(square("e4"), Offset.Zero, isTouch = false)

    state.drop(square("d5"))

    state.slides.shouldBeEmpty()
    state.displayedPieces[square("d5")] shouldBe whitePawn
  }

  @Test
  fun theDroppedPieceStaysOnItsDestinationWhileTheMoveIsGraded() = test {
    val grading = CompletableDeferred<Unit>()
    val manager = GatedInteractionsManager(grading)
    val state = BoardGridState(inverted = false, interactionsManager = manager)
    state.startDrag(square("e2"), Offset.Zero, isTouch = false)

    launch { state.drop(square("e4")) }
    runCurrent()

    state.displayedPieces[square("e4")] shouldBe whitePawn
    state.displayedPieces[square("e2")] shouldBe null
    grading.complete(Unit)
  }

  @Test
  fun aPromotionDropKeepsThePawnOnTheLastRankUntilTheChoice() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    val (state, _) = boardAfter(position = PROMOTION_POSITION)
    state.startDrag(square("h7"), Offset.Zero, isTouch = false)
    state.drop(square("h8"))

    state.displayedPieces[square("h8")] shouldBe whitePawn

    state.applyPromotion(PieceKind.QUEEN)

    state.slides.shouldBeEmpty()
    state.displayedPieces[square("h8")] shouldBe whiteQueen
  }

  @Test
  fun anIllegalDropPutsThePieceBackAndClearsTheSelection() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NONE)
    val (state, _) = boardAfter()
    state.startDrag(square("e2"), Offset.Zero, isTouch = false)

    state.drop(square("e5"))

    state.displayedPieces[square("e2")] shouldBe whitePawn
    state.drag.shouldBeNull()
    state.selectedTile.shouldBeNull()
  }

  @Test
  fun aDropOutsideTheBoardPutsThePieceBack() = test {
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NONE)
    val (state, _) = boardAfter()
    state.startDrag(square("e2"), Offset.Zero, isTouch = false)

    state.drop(null)

    state.displayedPieces[square("e2")] shouldBe whitePawn
    state.drag.shouldBeNull()
    state.selectedTile.shouldBeNull()
  }

  @Test
  fun aDropOnTheOriginKeepsTheSelection() = test {
    val (state, _) = boardAfter()
    state.startDrag(square("e2"), Offset.Zero, isTouch = false)

    state.drop(square("e2"))

    state.displayedPieces[square("e2")] shouldBe whitePawn
    state.drag.shouldBeNull()
    state.selectedTile shouldBe Pair(1, 4)
  }

  @Test
  fun aResetDuringADragEndsIt() = test {
    val (state, manager) = boardAfter()
    state.startDrag(square("e2"), Offset.Zero, isTouch = false)

    manager.reset()

    state.drag.shouldBeNull()
    state.displayedPieces[square("e2")] shouldBe whitePawn
  }

  @Test
  fun locationAtMapsGridUnitsToSquares() = test {
    val (upright, _) = boardAfter()
    val inverted = BoardGridState(inverted = true, TestInteractionsManager(GameEngine()))

    upright.locationAt(Offset(0.5f, 0.5f)) shouldBe square("a8")
    upright.locationAt(Offset(7.5f, 7.5f)) shouldBe square("h1")
    upright.locationAt(Offset(8f, 1f)).shouldBeNull()
    upright.locationAt(Offset(-0.1f, 1f)).shouldBeNull()
    upright.locationAt(Offset(1f, 8f)).shouldBeNull()
    inverted.locationAt(Offset(0.5f, 0.5f)) shouldBe square("h1")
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

  private class TestInteractionsManager(engine: GameEngine) : InteractionsManager(engine) {
    override suspend fun afterPlayMove(move: String) {
      callCallBacks()
    }
  }

  /** Publishes a played move only once [grading] completes, like a trainer grading the card. */
  private class GatedInteractionsManager(private val grading: CompletableDeferred<Unit>) :
    InteractionsManager(GameEngine()) {
    override suspend fun afterPlayMove(move: String) {
      grading.await()
      callCallBacks()
    }
  }

  private companion object {
    val PROMOTION_POSITION = PositionKey.parseOrNull("k7/7P/8/8/8/8/8/K7 w -")!!
    val CASTLING_POSITION = PositionKey.parseOrNull("r3k2r/8/8/8/8/8/8/R3K2R w KQkq")!!
  }
}
