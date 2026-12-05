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
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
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
import proj.memorchess.axl.test_util.getTileDescription
import proj.memorchess.axl.ui.assertPieceMoved
import proj.memorchess.axl.ui.assertTileContainsPiece
import proj.memorchess.axl.ui.assertTileIsEmpty
import proj.memorchess.axl.ui.clickOnTile
import proj.memorchess.axl.ui.dragPiece
import proj.memorchess.axl.ui.dragPieceOffBoard
import proj.memorchess.axl.ui.holdPieceAbove
import proj.memorchess.axl.ui.holdPieceWithMouse
import proj.memorchess.axl.ui.playMove
import proj.memorchess.axl.ui.releaseMouse
import proj.memorchess.axl.ui.releasePiece
import proj.memorchess.axl.ui.setKineticContent
import proj.memorchess.axl.ui.util.hasClickLabel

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

  @Test
  fun aPieceDraggedWhileAnotherGlidesBackStaysVisible() = runComposeUiTest {
    showBoard()
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    mainClock.autoAdvance = false
    dragPiece("e2", "e5")
    mainClock.advanceTimeBy(FRAME_MILLIS)

    dragPiece("d2", "d5")
    mainClock.advanceTimeBy(GLIDE_MILLIS)
    mainClock.autoAdvance = true

    assertTileContainsPiece("e2", whitePawn)
    assertTileContainsPiece("d2", whitePawn)
  }

  @Test
  fun aPieceCanBeGrabbedAgainWhileItGlidesBack() = runComposeUiTest {
    showBoard()
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    mainClock.autoAdvance = false
    dragPiece("e2", "e5")
    mainClock.advanceTimeBy(FRAME_MILLIS)

    dragPiece("e2", "e4")
    mainClock.advanceTimeBy(GLIDE_MILLIS)
    mainClock.autoAdvance = true

    assertPieceMoved("e2", "e4", whitePawn)
  }

  @Test
  fun aTapWhileAPieceGlidesBackKeepsItsSelection() = runComposeUiTest {
    showBoard()
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    mainClock.autoAdvance = false
    dragPiece("e2", "e5")
    mainClock.advanceTimeBy(FRAME_MILLIS)

    clickOnTile("g1")
    mainClock.advanceTimeBy(GLIDE_MILLIS)
    mainClock.autoAdvance = true
    clickOnTile("f3")

    assertPieceMoved("g1", "f3", whiteKnight)
  }

  @Test
  fun aPieceGlidingBackDrawsAtTheTileSize() = runComposeUiTest {
    showBoard()
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    mainClock.autoAdvance = false

    dragPiece("e2", "e5")
    mainClock.advanceTimeBy(FRAME_MILLIS)

    draggedWidth() shouldBe (tileWidth() plusOrMinus 1f)
  }

  @Test
  fun aPieceHeldByAFingerDrawsLarger() = runComposeUiTest {
    showBoard()

    holdPieceAbove("e2")

    draggedWidth() shouldBe (tileWidth() * 1.5f plusOrMinus 1f)
    releasePiece()
  }

  @Test
  fun aPieceHeldByTheMouseKeepsTheTileSize() = runComposeUiTest {
    showBoard()

    holdPieceWithMouse("e2", tileFraction = 2f)

    draggedWidth() shouldBe (tileWidth() plusOrMinus 1f)
    releaseMouse()
  }

  @Test
  fun aMouseDragStartsBeforeTheTouchSlop() = runComposeUiTest {
    showBoard()

    holdPieceWithMouse("e2", tileFraction = 0.15f)

    onNodeWithTag("Dragged P").assertExists()
    releaseMouse()
  }

  private fun ComposeUiTest.draggedWidth(): Float =
    onNodeWithTag("Dragged P").fetchSemanticsNode().boundsInRoot.width

  private fun ComposeUiTest.tileWidth(): Float =
    onNode(hasClickLabel(getTileDescription("a1"))).fetchSemanticsNode().boundsInRoot.width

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

  private companion object {
    const val FRAME_MILLIS = 50L
    const val GLIDE_MILLIS = 600L
  }
}
