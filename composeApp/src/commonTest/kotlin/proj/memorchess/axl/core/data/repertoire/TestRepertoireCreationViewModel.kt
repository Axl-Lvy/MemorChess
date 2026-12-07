package proj.memorchess.axl.core.data.repertoire

import io.kotest.matchers.shouldBe
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.pgn.IllegalPgnMoveException
import proj.memorchess.axl.core.pgn.PgnGame
import proj.memorchess.axl.core.pgn.PgnImportException
import proj.memorchess.axl.core.pgn.PgnImportPreview

class TestRepertoireCreationViewModel {

  private data class Registered(val id: String, val name: String, val color: RepertoireColor?)

  private data class Imported(
    val repertoireId: String,
    val color: RepertoireColor?,
    val games: List<PgnGame>,
  )

  private data class Forked(
    val sourceId: String,
    val newId: String,
    val newName: String,
    val color: RepertoireColor?,
  )

  private fun viewModel(
    scope: TestScope,
    existingIds: suspend () -> Set<String> = { emptySet() },
    registerRepertoire: suspend (String, String, RepertoireColor?) -> Unit = { _, _, _ -> },
    importGames: suspend (String, RepertoireColor?, List<PgnGame>) -> Unit = { _, _, _ -> },
    forkRepertoire: suspend (String, String, String, RepertoireColor?) -> Unit = { _, _, _, _ -> },
    previewGames: suspend (RepertoireColor?, List<PgnGame>) -> PgnImportPreview = { _, _ ->
      PgnImportPreview(totalMoves = 0, movesInCommon = 0)
    },
    checkContext: CoroutineContext = EmptyCoroutineContext,
  ) =
    RepertoireCreationViewModel(
      existingIds = existingIds,
      registerRepertoire = registerRepertoire,
      importGames = importGames,
      forkRepertoire = forkRepertoire,
      previewGames = previewGames,
      scope = scope,
      checkContext = checkContext,
    )

  @Test fun startsIdle() = runTest { viewModel(this).state.value shouldBe CreationState.Idle }

  @Test
  fun createRegistersASlugifiedRepertoireAndReportsDone() = runTest {
    val registered = mutableListOf<Registered>()
    val vm =
      viewModel(
        this,
        registerRepertoire = { id, name, color -> registered += Registered(id, name, color) },
      )

    vm.create(name = "Italian Game!", color = RepertoireColor.WHITE, pgnText = "")
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Done("italian-game")
    registered shouldBe listOf(Registered("italian-game", "Italian Game!", RepertoireColor.WHITE))
  }

  @Test
  fun createRejectsABlankNameWithoutRegistering() = runTest {
    val registered = mutableListOf<Registered>()
    val vm =
      viewModel(
        this,
        registerRepertoire = { id, name, color -> registered += Registered(id, name, color) },
      )

    vm.create(name = "   ", color = null, pgnText = "")
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Failed(CreationError.BlankName)
    registered shouldBe emptyList()
  }

  @Test
  fun createRejectsANameThatSlugifiesToNothing() = runTest {
    val vm = viewModel(this)

    vm.create(name = "!!!", color = null, pgnText = "")
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Failed(CreationError.BlankName)
  }

  @Test
  fun createRejectsASlugAlreadyTakenWithoutRegistering() = runTest {
    val registered = mutableListOf<Registered>()
    val vm =
      viewModel(
        this,
        existingIds = { setOf("italian-game") },
        registerRepertoire = { id, name, color -> registered += Registered(id, name, color) },
      )

    vm.create(name = "Italian Game", color = null, pgnText = "")
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Failed(CreationError.DuplicateId)
    registered shouldBe emptyList()
  }

  @Test
  fun createWithPgnTextImportsThenRegisters() = runTest {
    val calls = mutableListOf<String>()
    val imported = mutableListOf<Imported>()
    val registered = mutableListOf<Registered>()
    val vm =
      viewModel(
        this,
        importGames = { id, color, games ->
          calls += "import"
          imported += Imported(id, color, games)
        },
        registerRepertoire = { id, name, color ->
          calls += "register"
          registered += Registered(id, name, color)
        },
      )

    vm.create(name = "Italian Game", color = RepertoireColor.WHITE, pgnText = "1. e4 e5 *")
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Done("italian-game")
    calls shouldBe listOf("import", "register")
    imported.single().repertoireId shouldBe "italian-game"
    imported.single().color shouldBe RepertoireColor.WHITE
    imported.single().games.size shouldBe 1
    registered shouldBe listOf(Registered("italian-game", "Italian Game", RepertoireColor.WHITE))
  }

  @Test
  fun createWithMalformedPgnTextFailsWithoutRegistering() = runTest {
    val registered = mutableListOf<Registered>()
    val vm =
      viewModel(
        this,
        registerRepertoire = { id, name, color -> registered += Registered(id, name, color) },
      )

    vm.create(name = "Italian Game", color = null, pgnText = "1. e4 (1... c5")

    vm.state.value shouldBe CreationState.Working
    advanceUntilIdle()

    (vm.state.value as CreationState.Failed).error.shouldBeInvalidPgn()
    registered shouldBe emptyList()
  }

  @Test
  fun createWhenImportThrowsFailsWithoutRegistering() = runTest {
    val registered = mutableListOf<Registered>()
    val vm =
      viewModel(
        this,
        importGames = { _, _, _ -> throw PgnImportException("illegal move") },
        registerRepertoire = { id, name, color -> registered += Registered(id, name, color) },
      )

    vm.create(name = "Italian Game", color = null, pgnText = "1. e4 e5 *")
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Failed(CreationError.InvalidPgn("illegal move"))
    registered shouldBe emptyList()
  }

  @Test
  fun forkRegistersAndCopiesTagsThenReportsDone() = runTest {
    val forked = mutableListOf<Forked>()
    val vm =
      viewModel(
        this,
        forkRepertoire = { sourceId, newId, newName, color ->
          forked += Forked(sourceId, newId, newName, color)
        },
      )

    vm.fork(sourceId = "italian-game", newName = "Italian Game copy", color = RepertoireColor.WHITE)
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Done("italian-game-copy")
    forked shouldBe
      listOf(
        Forked("italian-game", "italian-game-copy", "Italian Game copy", RepertoireColor.WHITE),
      )
  }

  @Test
  fun forkRejectsABlankNameWithoutForking() = runTest {
    val forked = mutableListOf<Forked>()
    val vm =
      viewModel(
        this,
        forkRepertoire = { sourceId, newId, newName, color ->
          forked += Forked(sourceId, newId, newName, color)
        },
      )

    vm.fork(sourceId = "italian-game", newName = " ", color = RepertoireColor.WHITE)
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Failed(CreationError.BlankName)
    forked shouldBe emptyList()
  }

  @Test
  fun forkRejectsASlugAlreadyTakenWithoutForking() = runTest {
    val forked = mutableListOf<Forked>()
    val vm =
      viewModel(
        this,
        existingIds = { setOf("italian-game-copy") },
        forkRepertoire = { sourceId, newId, newName, color ->
          forked += Forked(sourceId, newId, newName, color)
        },
      )

    vm.fork(sourceId = "italian-game", newName = "Italian Game copy", color = RepertoireColor.WHITE)
    advanceUntilIdle()

    vm.state.value shouldBe CreationState.Failed(CreationError.DuplicateId)
    forked shouldBe emptyList()
  }

  @Test
  fun blankTextGivesEmptyAfterAReadyCheck() = runTest {
    val vm = viewModel(this)
    vm.checkPgn("1. e4 *", RepertoireColor.WHITE)
    advanceUntilIdle()

    for (blank in listOf("", "  \n ")) {
      vm.checkPgn(blank, RepertoireColor.WHITE)
      advanceUntilIdle()

      vm.pgnState.value shouldBe PgnCheckState.Empty
    }
  }

  @Test
  fun readyCarriesGameCountPreviewAndFirstLine() = runTest {
    val vm =
      viewModel(
        this,
        previewGames = { _, _ -> PgnImportPreview(totalMoves = 394, movesInCommon = 7) },
      )

    vm.checkPgn("1. e4 c6 *\n\n1. d4 *", RepertoireColor.WHITE)
    advanceUntilIdle()

    vm.pgnState.value shouldBe
      PgnCheckState.Ready(
        games = 2,
        preview = PgnImportPreview(totalMoves = 394, movesInCommon = 7),
        firstLine = listOf("e4", "c6"),
      )
  }

  @Test
  fun readyForAGameWithNoMoves() = runTest {
    val vm = viewModel(this)

    vm.checkPgn("[Event \"x\"]\n\n*", null)
    advanceUntilIdle()

    vm.pgnState.value shouldBe
      PgnCheckState.Ready(
        games = 1,
        preview = PgnImportPreview(totalMoves = 0, movesInCommon = 0),
        firstLine = emptyList(),
      )
  }

  @Test
  fun syntaxErrorGivesUnreadableWithLineAndColumn() = runTest {
    val vm = viewModel(this)

    vm.checkPgn("1. e4 ) e5 *", RepertoireColor.WHITE)
    advanceUntilIdle()

    vm.pgnState.value shouldBe
      PgnCheckState.Unreadable(message = "Unmatched ')' (line 1, column 7)", line = 1, column = 7)
  }

  @Test
  fun illegalMoveFromThePreviewGivesIllegalMoveWithGameCount() = runTest {
    val vm =
      viewModel(
        this,
        previewGames = { _, _ ->
          throw IllegalPgnMoveException(
            san = "Ke3",
            ply = 3,
            game = 2,
            line = listOf("e4", "c6", "Ke3"),
            cause = null,
          )
        },
      )

    vm.checkPgn("1. e4 e5 *\n\n1. e4 c6 2. Ke3 *", RepertoireColor.WHITE)
    advanceUntilIdle()

    vm.pgnState.value shouldBe
      PgnCheckState.IllegalMove(
        games = 2,
        game = 2,
        ply = 3,
        san = "Ke3",
        line = listOf("e4", "c6", "Ke3"),
      )
  }

  @Test
  fun checkingShowsWhileThePreviewRuns() = runTest {
    val gate = CompletableDeferred<Unit>()
    val vm =
      viewModel(
        this,
        previewGames = { _, _ ->
          gate.await()
          PgnImportPreview(totalMoves = 1, movesInCommon = 0)
        },
      )

    vm.checkPgn("1. e4 *", RepertoireColor.WHITE)
    runCurrent()

    vm.pgnState.value shouldBe PgnCheckState.Checking
    gate.complete(Unit)
  }

  @Test
  fun colorChangeRunsThePreviewAgain() = runTest {
    val colors = mutableListOf<RepertoireColor?>()
    val vm =
      viewModel(
        this,
        previewGames = { color, _ ->
          colors += color
          PgnImportPreview(totalMoves = 1, movesInCommon = 0)
        },
      )

    vm.checkPgn("1. e4 *", RepertoireColor.WHITE)
    advanceUntilIdle()
    vm.checkPgn("1. e4 *", RepertoireColor.BLACK)
    advanceUntilIdle()

    colors shouldBe listOf(RepertoireColor.WHITE, RepertoireColor.BLACK)
  }

  @Test
  fun secondCheckCancelsTheFirst() = runTest {
    val firstGate = CompletableDeferred<Unit>()
    var calls = 0
    val vm =
      viewModel(
        this,
        previewGames = { _, _ ->
          calls++
          if (calls == 1) {
            firstGate.await()
            PgnImportPreview(totalMoves = 111, movesInCommon = 0)
          } else {
            PgnImportPreview(totalMoves = 222, movesInCommon = 0)
          }
        },
      )

    vm.checkPgn("1. e4 *", RepertoireColor.WHITE)
    runCurrent()
    vm.checkPgn("1. d4 *", RepertoireColor.WHITE)
    advanceUntilIdle()
    firstGate.complete(Unit)
    advanceUntilIdle()

    vm.pgnState.value shouldBe
      PgnCheckState.Ready(
        games = 1,
        preview = PgnImportPreview(totalMoves = 222, movesInCommon = 0),
        firstLine = listOf("d4"),
      )
  }

  @Test
  fun resetReturnsToEmpty() = runTest {
    val vm = viewModel(this)
    vm.checkPgn("1. e4 *", RepertoireColor.WHITE)
    advanceUntilIdle()

    vm.reset()

    vm.pgnState.value shouldBe PgnCheckState.Empty
  }

  @Test
  fun unreadableLineCountsLeadingBlankLines() = runTest {
    val vm = viewModel(this)

    vm.checkPgn("\n\n1. e4 ) e5 *", RepertoireColor.WHITE)
    advanceUntilIdle()

    vm.pgnState.value shouldBe
      PgnCheckState.Unreadable(message = "Unmatched ')' (line 3, column 7)", line = 3, column = 7)
  }

  @Test
  fun theCheckRunsInTheGivenContext() = runTest {
    var seenName: String? = null
    val vm =
      viewModel(
        this,
        previewGames = { _, _ ->
          seenName = currentCoroutineContext()[CoroutineName]?.name
          PgnImportPreview(totalMoves = 1, movesInCommon = 0)
        },
        checkContext = CoroutineName("pgn-check"),
      )

    vm.checkPgn("1. e4 *", RepertoireColor.WHITE)
    advanceUntilIdle()

    seenName shouldBe "pgn-check"
  }

  private fun CreationError.shouldBeInvalidPgn() {
    check(this is CreationError.InvalidPgn) { "expected InvalidPgn, was $this" }
  }
}
