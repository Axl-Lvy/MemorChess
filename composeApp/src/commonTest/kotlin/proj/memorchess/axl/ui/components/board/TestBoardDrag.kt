package proj.memorchess.axl.ui.components.board

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import proj.memorchess.axl.core.config.MOVE_ANIMATION_SPEED_SETTING
import proj.memorchess.axl.core.config.MoveAnimationSpeed
import proj.memorchess.axl.core.engine.ChessPiece
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.engine.PieceKind
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.core.interactions.InteractionsManager
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.ui.assertPieceMoved
import proj.memorchess.axl.ui.assertTileContainsPiece
import proj.memorchess.axl.ui.assertTileIsEmpty
import proj.memorchess.axl.ui.clickOnTile
import proj.memorchess.axl.ui.dragPiece
import proj.memorchess.axl.ui.dragPieceOffBoard
import proj.memorchess.axl.ui.holdPieceAbove
import proj.memorchess.axl.ui.playMove
import proj.memorchess.axl.ui.releasePiece
import proj.memorchess.axl.ui.setKineticContent

/** Dragging pieces on [BoardGrid] with a finger. */
@OptIn(ExperimentalTestApi::class)
class TestBoardDrag : TestWithKoin() {

  private val whitePawn = ChessPiece(PieceKind.PAWN, Player.WHITE)
  private val blackPawn = ChessPiece(PieceKind.PAWN, Player.BLACK)
  private val whiteKnight = ChessPiece(PieceKind.KNIGHT, Player.WHITE)

  @BeforeTest
  fun before() {
    koinSetUp()
  }

  @AfterTest
  fun after() {
    koinTearDown()
  }

  @Test
  fun draggingAPawnPlaysTheMove() = runComposeUiTest {
    showBoard()
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)

    dragPiece("e2", "e4")

    onNodeWithTag("Sliding P").assertDoesNotExist()
    assertPieceMoved("e2", "e4", whitePawn)
  }

  @Test
  fun draggingOnAnInvertedBoardPlaysTheMove() = runComposeUiTest {
    showBoard(inverted = true)

    dragPiece("e2", "e4")

    assertPieceMoved("e2", "e4", whitePawn)
  }

  @Test
  fun aHeldPieceIsDrawnAboveTheBoard() = runComposeUiTest {
    showBoard()

    holdPieceAbove("e2")

    onNodeWithTag("Dragged P").assertExists()
    onNodeWithTag("Piece P at e2").assertDoesNotExist()
    releasePiece()
    onNodeWithTag("Dragged P").assertDoesNotExist()
  }

  @Test
  fun anIllegalDropReturnsThePiece() = runComposeUiTest {
    showBoard()

    dragPiece("e2", "e5")

    assertTileContainsPiece("e2", whitePawn)
    assertTileIsEmpty("e5")
  }

  @Test
  fun aDropOffTheBoardReturnsThePiece() = runComposeUiTest {
    showBoard()

    dragPieceOffBoard("e2")

    assertTileContainsPiece("e2", whitePawn)
    onNodeWithTag("Dragged P").assertDoesNotExist()
  }

  @Test
  fun aDragBackToTheOriginKeepsTheSelection() = runComposeUiTest {
    showBoard()

    dragPiece("g1", "g1", viaTile = "g3")
    clickOnTile("f3")

    assertPieceMoved("g1", "f3", whiteKnight)
  }

  @Test
  fun aDragFromAnOpponentPieceDoesNothing() = runComposeUiTest {
    showBoard()

    dragPiece("e7", "e5")

    onNodeWithTag("Dragged p").assertDoesNotExist()
    assertTileContainsPiece("e7", blackPawn)
    assertTileIsEmpty("e5")
  }

  @Test
  fun aDragOnABlockedBoardDoesNothing() = runComposeUiTest {
    val manager = showBoard()
    manager.block()

    dragPiece("e2", "e4")

    assertTileContainsPiece("e2", whitePawn)
    assertTileIsEmpty("e4")
  }

  @Test
  fun tapToMoveStillWorks() = runComposeUiTest {
    showBoard()

    playMove("e2", "e4")

    assertPieceMoved("e2", "e4", whitePawn)
  }

  /** Shows a board in a larger box, so a drop can land below it. */
  private suspend fun ComposeUiTest.showBoard(inverted: Boolean = false): InteractionsManager {
    val manager = TestInteractionsManager()
    val state = BoardGridState(inverted = inverted, interactionsManager = manager)
    setKineticContent {
      Box(Modifier.fillMaxSize()) { BoardGrid(state = state, modifier = Modifier.size(320.dp)) }
    }
    return manager
  }

  private class TestInteractionsManager : InteractionsManager(GameEngine()) {
    override suspend fun afterPlayMove(move: String) {
      callCallBacks()
    }
  }
}
