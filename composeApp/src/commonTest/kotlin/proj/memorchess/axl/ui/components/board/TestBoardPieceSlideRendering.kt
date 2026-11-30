package proj.memorchess.axl.ui.components.board

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import proj.memorchess.axl.core.config.MOVE_ANIMATION_SPEED_SETTING
import proj.memorchess.axl.core.config.MoveAnimationSpeed
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.interactions.InteractionsManager
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.ui.setKineticContent

/** What [BoardGrid] puts on screen while a move slides, and once it has landed. */
@OptIn(ExperimentalTestApi::class)
class TestBoardPieceSlideRendering : TestWithKoin() {

  @BeforeTest
  fun before() {
    koinSetUp()
  }

  @AfterTest
  fun after() {
    koinTearDown()
  }

  @Test
  fun aCapturedPieceStaysDrawnWhileTheCapturerSlidesUntilItLands() = runComposeUiTest {
    val manager = TestInteractionsManager()
    val state = BoardGridState(inverted = false, interactionsManager = manager)
    setKineticContent { BoardGrid(state = state) }
    manager.playMove("e4")
    manager.playMove("d5")
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    mainClock.autoAdvance = false

    manager.playMove("exd5")
    mainClock.advanceTimeBy(SLIDE_FRAME_MILLIS)

    onNodeWithTag("Sliding P").assertExists()
    onNodeWithTag("Piece p at d5").assertExists()
    onNodeWithTag("Piece P at d5").assertDoesNotExist()

    mainClock.advanceTimeBy(NORMAL_SLIDE_MILLIS)

    onNodeWithTag("Sliding P").assertDoesNotExist()
    onNodeWithTag("Piece p at d5").assertDoesNotExist()
    onNodeWithTag("Piece P at d5").assertExists()
  }

  @Test
  fun aMoveWithNoAnimationSpeedShowsTheFinalPositionWithoutASlidingPiece() = runComposeUiTest {
    val manager = TestInteractionsManager()
    val state = BoardGridState(inverted = false, interactionsManager = manager)
    setKineticContent { BoardGrid(state = state) }
    mainClock.autoAdvance = false

    manager.playMove("e4")
    mainClock.advanceTimeBy(SLIDE_FRAME_MILLIS)

    onNodeWithTag("Sliding P").assertDoesNotExist()
    onNodeWithTag("Piece P at e4").assertExists()
  }

  private class TestInteractionsManager : InteractionsManager(GameEngine()) {
    override suspend fun afterPlayMove(move: String) {
      callCallBacks()
    }
  }

  private companion object {
    const val SLIDE_FRAME_MILLIS = 50L
    const val NORMAL_SLIDE_MILLIS = 600L
  }
}
