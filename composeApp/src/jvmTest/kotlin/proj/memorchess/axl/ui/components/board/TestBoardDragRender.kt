package proj.memorchess.axl.ui.components.board

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import proj.memorchess.axl.core.config.MOVE_ANIMATION_SPEED_SETTING
import proj.memorchess.axl.core.config.MoveAnimationSpeed
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.interactions.InteractionsManager
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.test_util.getTileDescription
import proj.memorchess.axl.ui.setKineticContent
import proj.memorchess.axl.ui.util.hasClickLabel

/** Renders a board during a drag and reads pixels, so the draw-phase hover fill is checked. */
@OptIn(ExperimentalTestApi::class)
internal class TestBoardDragRender : TestWithKoin() {

  @BeforeTest
  fun before() {
    koinSetUp()
  }

  @AfterTest
  fun after() {
    koinTearDown()
  }

  @Test
  fun aPieceGlidingBackLeavesNoHoverFill() = runComposeUiTest {
    val state = BoardGridState(inverted = false, interactionsManager = TestInteractionsManager())
    setKineticContent {
      Box(Modifier.size(400.dp)) { BoardGrid(state, modifier = Modifier.fillMaxSize()) }
    }
    MOVE_ANIMATION_SPEED_SETTING.setValue(MoveAnimationSpeed.NORMAL)
    mainClock.autoAdvance = false

    mouseDrag(tileCenter("e2"), tileCenter("e5"))
    mainClock.advanceTimeBy(FRAME_MILLIS)

    val pixels = onRoot().captureToImage().toPixelMap()
    val tile = pixels.width / 8
    fun corner(square: String) =
      pixels[(square[0] - 'a') * tile + tile / 20, (7 - (square[1] - '1')) * tile + tile / 20]
    corner("e5") shouldBe corner("c5")
    corner("e4") shouldBe corner("c4")
  }

  private fun ComposeUiTest.tileCenter(tile: String): Offset =
    onNode(hasClickLabel(getTileDescription(tile))).fetchSemanticsNode().boundsInRoot.center

  private fun ComposeUiTest.mouseDrag(from: Offset, to: Offset) {
    onRoot().performMouseInput {
      moveTo(from)
      press()
      for (step in 1..DRAG_STEPS) moveTo(lerp(from, to, step / DRAG_STEPS.toFloat()))
      release()
    }
  }

  private class TestInteractionsManager : InteractionsManager(GameEngine()) {
    override suspend fun afterPlayMove(move: String) {
      callCallBacks()
    }
  }

  private companion object {
    const val FRAME_MILLIS = 16L
    const val DRAG_STEPS = 10
  }
}
