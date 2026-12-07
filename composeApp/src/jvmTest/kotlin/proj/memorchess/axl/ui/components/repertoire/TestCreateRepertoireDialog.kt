package proj.memorchess.axl.ui.components.repertoire

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import proj.memorchess.axl.core.data.repertoire.PgnCheckState
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.pgn.PgnImportPreview
import proj.memorchess.axl.ui.setKineticContent

private const val NAME_FIELD = "createRepertoireDialogNameField"
private const val PGN_FIELD = "createRepertoireDialogPgnField"
private const val SUBMIT = "createRepertoireDialogSubmitButton"
private const val SUMMARY = "createRepertoireDialogSummary"
private const val REPLACE = "createRepertoireDialogReplace"
private const val ERROR = "createRepertoireDialogError"

private val READY =
  PgnCheckState.Ready(
    games = 45,
    preview = PgnImportPreview(totalMoves = 394, movesInCommon = 0),
    firstLine = listOf("e4", "c6", "d4"),
  )

@OptIn(ExperimentalTestApi::class)
internal class TestCreateRepertoireDialog {

  private data class Submitted(val name: String, val color: RepertoireColor?, val pgn: String)

  private suspend fun ComposeUiTest.show(
    pgnState: PgnCheckState = PgnCheckState.Empty,
    errorMessage: String? = null,
    onPgnChange: (String, RepertoireColor?) -> Unit = { _, _ -> },
    onSubmit: (String, RepertoireColor?, String) -> Unit = { _, _, _ -> },
  ) = setKineticContent {
    CreateRepertoireDialog(
      visible = true,
      working = false,
      errorMessage = errorMessage,
      pgnState = pgnState,
      onPgnChange = onPgnChange,
      onSubmit = onSubmit,
      onDismiss = {},
    )
  }

  private fun ComposeUiTest.typeName() {
    onNodeWithTag(NAME_FIELD).performTextInput("Alien Gambit")
  }

  @Test
  fun emptyShowsPasteFieldAndCreateIsOffUntilNamed() = runComposeUiTest {
    show()

    onNodeWithTag(PGN_FIELD).assertExists()
    onNodeWithTag(SUBMIT).assertIsNotEnabled()
    typeName()
    onNodeWithTag(SUBMIT).assertIsEnabled()
  }

  @Test
  fun readyShowsThreeCountersAndTheFirstLine() = runComposeUiTest {
    show(READY)
    typeName()

    onNodeWithTag("createRepertoireDialogStatGames").assertTextContains("45")
    onNodeWithTag("createRepertoireDialogStatMoves").assertTextContains("394")
    onNodeWithTag("createRepertoireDialogStatKnown").assertTextContains("0")
    onNodeWithText("1. e4 c6 2. d4").assertExists()
    onNodeWithTag(SUBMIT).assertTextContains("Create with 394 moves")
    onNodeWithTag(SUBMIT).assertIsEnabled()
  }

  @Test
  fun readyWithOneMoveSaysMoveInTheSingular() = runComposeUiTest {
    show(READY.copy(preview = PgnImportPreview(totalMoves = 1, movesInCommon = 1)))

    onNodeWithTag(SUBMIT).assertTextContains("Create with 1 move")
    onNodeWithTag("createRepertoireDialogStatKnown").assertTextContains("1")
  }

  @Test
  fun readyWithZeroMovesKeepsPlainCreateLabel() = runComposeUiTest {
    show(
      PgnCheckState.Ready(
        games = 1,
        preview = PgnImportPreview(totalMoves = 0, movesInCommon = 0),
        firstLine = emptyList(),
      ),
    )
    typeName()

    onNodeWithTag(SUBMIT).assertTextContains("Create")
    onNodeWithTag(SUBMIT).assertIsEnabled()
    onNodeWithTag("createRepertoireDialogStatMoves").assertTextContains("0")
  }

  @Test
  fun readyWithALongFirstLineCutsItWithAnEllipsis() = runComposeUiTest {
    show(READY.copy(firstLine = List(40) { "Nf3" }))

    onNodeWithTag("createRepertoireDialogFirstLine").assertTextContains("…", substring = true)
  }

  @Test
  fun illegalMoveShowsGameMoveAndKeepsCreateOff() = runComposeUiTest {
    show(
      PgnCheckState.IllegalMove(
        games = 45,
        game = 17,
        ply = 17,
        san = "Bxh7",
        line = listOf("e4", "c6", "d4", "d5", "Nd2", "dxe4", "Nxe4", "Nf6", "Bxh7"),
      ),
    )
    typeName()

    onNodeWithTag(ERROR).assertTextContains("Game 17, move 9: Bxh7 is not legal here.")
    onNodeWithText("Cannot import").assertExists()
    onNodeWithTag(SUBMIT).assertIsNotEnabled()
  }

  @Test
  fun unreadableShowsLineAndColumnAndKeepsCreateOff() = runComposeUiTest {
    show(PgnCheckState.Unreadable("Unmatched ')' (line 1, column 7)", line = 1, column = 7))
    typeName()

    onNodeWithTag(ERROR).assertTextContains("Unmatched ')' (line 1, column 7)")
    onNodeWithTag(SUBMIT).assertIsNotEnabled()
  }

  @Test
  fun checkingKeepsCreateOff() = runComposeUiTest {
    show(PgnCheckState.Checking)
    typeName()

    onNodeWithTag(SUMMARY).assertExists()
    onNodeWithTag(SUBMIT).assertIsNotEnabled()
  }

  @Test
  fun replaceClearsTheTextAndAsksForAnEmptyCheck() = runComposeUiTest {
    val changes = mutableListOf<Pair<String, RepertoireColor?>>()
    show(READY, onPgnChange = { text, color -> changes += text to color })

    onNodeWithTag(REPLACE).performClick()

    changes.last() shouldBe ("" to RepertoireColor.WHITE)
  }

  @Test
  fun changingTheSideCallsOnPgnChangeWithTheNewSide() = runComposeUiTest {
    val changes = mutableListOf<Pair<String, RepertoireColor?>>()
    show(onPgnChange = { text, color -> changes += text to color })
    onNodeWithTag(PGN_FIELD).performTextInput("1. e4 *")

    onNodeWithTag("createRepertoireSideBlack").performClick()

    changes.last() shouldBe ("1. e4 *" to RepertoireColor.BLACK)
  }

  @Test
  fun mixedSideIsReportedAsNull() = runComposeUiTest {
    val changes = mutableListOf<Pair<String, RepertoireColor?>>()
    show(onPgnChange = { text, color -> changes += text to color })
    onNodeWithTag(PGN_FIELD).performTextInput("1. e4 *")

    onNodeWithTag("createRepertoireSideMixed").performClick()

    changes.last() shouldBe ("1. e4 *" to null)
  }

  @Test
  fun submitPassesNameColorAndPgnText() = runComposeUiTest {
    val submitted = mutableListOf<Submitted>()
    show(onSubmit = { name, color, pgn -> submitted += Submitted(name, color, pgn) })
    typeName()
    onNodeWithTag(PGN_FIELD).performTextInput("1. e4 *")
    onNodeWithTag("createRepertoireSideBlack").performClick()

    onNodeWithTag(SUBMIT).performClick()

    submitted shouldBe listOf(Submitted("Alien Gambit", RepertoireColor.BLACK, "1. e4 *"))
  }

  @Test
  fun serverErrorMessageStillShows() = runComposeUiTest {
    show(errorMessage = "A repertoire with that name already exists.")

    onNodeWithText("A repertoire with that name already exists.").assertExists()
  }
}
