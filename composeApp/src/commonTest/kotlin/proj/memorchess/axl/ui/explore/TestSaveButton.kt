package proj.memorchess.axl.ui.explore

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertNull
import org.koin.core.component.inject
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.engine.ChessPiece
import proj.memorchess.axl.core.engine.PieceKind
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.testpositions.TestPositions
import proj.memorchess.axl.ui.assertPieceMoved
import proj.memorchess.axl.ui.clickOnSave
import proj.memorchess.axl.ui.pages.Explore
import proj.memorchess.axl.ui.playMove
import proj.memorchess.axl.ui.setTestContent
import proj.memorchess.axl.ui.waitUntilSuspending

@OptIn(ExperimentalTestApi::class)
class TestSaveButton : TestWithKoin() {

  private val afterH3Position = TestPositions.after("h3")
  private val afterH6Position = TestPositions.after("h3", "h6")
  private val database: DatabaseQueryManager by inject()

  private fun runTestFromSetup(block: suspend ComposeUiTest.() -> Unit) = runComposeUiTest {
    koinSetUp()
    try {
      database.eraseAll()
      setTestContent { InitializeApp { Explore() } }
      playMove("h2", "h3")
      assertPieceMoved("h2", "h3", ChessPiece(PieceKind.PAWN, Player.WHITE))
      block()
    } finally {
      koinTearDown()
    }
  }

  @Test
  fun testSaveMarksToRemember() = runTestFromSetup {
    assertNull(database.getPosition(afterH3Position))
    var savedPosition: DataNode? = null
    waitUntilSuspending {
      clickOnSave()
      savedPosition = database.getPosition(afterH3Position)
      savedPosition != null
    }
    check(
      savedPosition!!.previousAndNextMoves.previousMoves.values.all {
        it.marking == MoveMarking.TO_REMEMBER
      },
    )
  }

  @Test
  fun testPropagateSave() = runTestFromSetup {
    playMove("h7", "h6")
    assertPieceMoved("h7", "h6", ChessPiece(PieceKind.PAWN, Player.BLACK))
    assertNull(database.getPosition(afterH3Position))
    assertNull(database.getPosition(afterH6Position))
    var savedLastPosition: DataNode? = null
    var savedFirstPosition: DataNode? = null
    waitUntilSuspending {
      clickOnSave()
      savedLastPosition = database.getPosition(afterH6Position)
      savedFirstPosition = database.getPosition(afterH3Position)
      savedLastPosition != null && savedFirstPosition != null
    }
    check(
      savedLastPosition!!.previousAndNextMoves.previousMoves.values.all {
        it.marking == MoveMarking.TO_REMEMBER
      },
    )
    check(
      savedFirstPosition!!.previousAndNextMoves.previousMoves.values.all {
        it.marking == MoveMarking.TO_COUNTER
      },
    )
  }
}
