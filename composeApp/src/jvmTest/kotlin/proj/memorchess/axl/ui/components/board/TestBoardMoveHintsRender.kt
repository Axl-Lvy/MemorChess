package proj.memorchess.axl.ui.components.board

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import org.koin.core.component.inject
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.graph.RepertoireTagStore
import proj.memorchess.axl.core.graph.TreeStore
import proj.memorchess.axl.core.interactions.LinesExplorer
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.ui.setKineticContent

/** Renders a board and reads pixels, so the draw-phase hints are checked on screen. */
@OptIn(ExperimentalTestApi::class)
internal class TestBoardMoveHintsRender : TestWithKoin() {
  private val treeStore: TreeStore by inject()
  private val tagStore: RepertoireTagStore by inject()

  @BeforeTest
  fun before() {
    koinSetUp()
  }

  @AfterTest
  fun after() {
    koinTearDown()
  }

  private suspend fun ComposeUiTest.render(
    position: PositionKey? = null,
    inverted: Boolean = false,
    clicks: List<String>,
  ): Board {
    val explorer = LinesExplorer(position, treeStore, tagStore)
    explorer.initState()
    for (tile in clicks) explorer.clickOnTile(Pair(tile[1] - '1', tile[0] - 'a'))
    setKineticContent {
      Box(Modifier.size(400.dp)) {
        BoardGrid(BoardGridState(inverted, explorer), modifier = Modifier.fillMaxSize())
      }
    }
    return Board(onRoot().captureToImage().toPixelMap(), inverted)
  }

  /** Pixels of a rendered board, addressed by square name. */
  private class Board(private val pixels: PixelMap, private val inverted: Boolean) {
    private val tile = pixels.width / 8

    /** Pixel at [dx], [dy] (as fractions of a tile) from the top-left corner of [square]. */
    fun at(square: String, dx: Float, dy: Float): Color {
      val col = square[0] - 'a'
      val row = square[1] - '1'
      val x = (if (inverted) 7 - col else col) * tile + (dx * tile).toInt()
      val y = (if (inverted) row else 7 - row) * tile + (dy * tile).toInt()
      return pixels[x, y]
    }

    fun corner(square: String) = at(square, 0.05f, 0.05f)

    fun center(square: String) = at(square, 0.5f, 0.5f)
  }

  @Test
  fun aFreshBoardPaintsEqualSquaresAlike() = runComposeUiTest {
    val board = render(clicks = emptyList())

    board.corner("e2") shouldBe board.corner("g2")
    board.corner("e4") shouldBe board.corner("g4")
  }

  @Test
  fun theLastMoveTintsItsOriginAndDestination() = runComposeUiTest {
    val board = render(clicks = listOf("e2", "e4"))

    board.corner("e2") shouldNotBe board.corner("g2")
    board.corner("e4") shouldNotBe board.corner("g4")
    board.corner("g2") shouldBe board.corner("g4")
  }

  @Test
  fun theLastMoveTintFollowsAnInvertedBoard() = runComposeUiTest {
    val board = render(inverted = true, clicks = listOf("e2", "e4"))

    board.corner("e2") shouldNotBe board.corner("g2")
    board.corner("e4") shouldNotBe board.corner("g4")
  }

  @Test
  fun aSelectedPieceDotsItsEmptyDestinations() = runComposeUiTest {
    val board = render(clicks = listOf("e2"))

    // e3 and g3 are both dark, and only e3 is a destination.
    board.center("e3") shouldNotBe board.center("g3")
    board.center("e4") shouldNotBe board.center("c4")
  }

  @Test
  fun aSelectedPieceRingsADestinationHoldingAPiece() = runComposeUiTest {
    val board =
      render(
        position = PositionKey.parseOrNull("4k3/8/8/3p4/4P3/8/8/4K3 w -")!!,
        clicks = listOf("e4"),
      )

    // d5 and b5 are both light; only d5 is a capture, ringed near the top edge of its tile.
    board.at("d5", 0.5f, 0.1f) shouldNotBe board.at("b5", 0.5f, 0.1f)
  }

  @Test
  fun anUnselectedBoardShowsNoDots() = runComposeUiTest {
    val board = render(clicks = emptyList())

    board.center("e3") shouldBe board.center("g3")
  }
}
