package proj.memorchess.axl.ui.components.board

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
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

/**
 * The hints are draw-phase only and expose no semantics, so these check that every hint state
 * composes and draws on each platform. Pixel checks live in the JVM tests.
 */
@OptIn(ExperimentalTestApi::class)
class TestBoardMoveHintsCompose : TestWithKoin() {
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

  private suspend fun explorerAfter(position: PositionKey?, vararg clicks: String): LinesExplorer {
    val explorer = LinesExplorer(position, treeStore, tagStore)
    explorer.initState()
    for (tile in clicks) explorer.clickOnTile(Pair(tile[1] - '1', tile[0] - 'a'))
    return explorer
  }

  @Test
  fun aBoardWithALastMoveAndDotsComposes() = runComposeUiTest {
    val explorer = explorerAfter(null, "e2", "e4", "e7", "e5", "g1")
    setKineticContent {
      BoardGrid(BoardGridState(inverted = false, interactionsManager = explorer))
    }
  }

  @Test
  fun anInvertedBoardWithACaptureRingComposes() = runComposeUiTest {
    val explorer = explorerAfter(PositionKey.parseOrNull("4k3/8/8/3p4/4P3/8/8/4K3 w -")!!, "e4")
    setKineticContent { BoardGrid(BoardGridState(inverted = true, interactionsManager = explorer)) }
  }
}
