package proj.memorchess.axl.core.pgn

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataManualHold
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.drainAllNodes
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore

class TestPgnImporter {

  private val database = TestDatabases.empty()
  private val store = testTreeStore(database)
  private val tagStore = testRepertoireTagStore(database)
  private val importer = PgnImporter(store, tagStore)

  private fun keyAfter(vararg moves: String): PositionKey {
    val engine = GameEngine()
    moves.forEach { engine.playSanMove(it) }
    return engine.toPositionKey()
  }

  /** Marking of the persisted [move] leaving [from], or `null` when the move was not stored. */
  private suspend fun markingOf(from: PositionKey, move: String): EdgeMarking? =
    database.getPosition(from)?.previousAndNextMoves?.nextMoves?.get(move)?.marking

  @Test
  fun anInstalledMoveIsNotAlreadyPresentForAPgnImport() = runTest {
    store.install(
      "london",
      listOf(
        proj.memorchess.axl.core.graph.InstalledMove(
          keyAfter(),
          "e4",
          keyAfter("e4"),
          MoveMarking.TO_REMEMBER,
          0,
        ),
      ),
    )

    val summary = importer.import(PgnParser.parse("1. e4 *"), perspective = Player.WHITE)

    assertEquals(1, summary.movesAdded)
    assertEquals(MoveMarking.TO_REMEMBER, database.getHold(keyAfter(), keyAfter("e4"))?.marking)
  }

  @Test
  fun aHoldWithoutAMoveIsNotAlreadyPresent() = runTest {
    database.insertHold(
      DataManualHold(
        origin = keyAfter(),
        destination = keyAfter("e4"),
        move = "e4",
        marking = MoveMarking.TO_REMEMBER,
        updatedAt = Instant.parse("2026-01-01T00:00:00Z"),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    tagStore.register("r", "r", color = null)

    val preview = importer.preview(PgnParser.parse("1. e4 *"), Player.WHITE)
    importer.import(PgnParser.parse("1. e4 *"), perspective = Player.WHITE, repertoireId = "r")

    assertEquals(0, preview.movesInCommon)
    assertEquals(MoveMarking.TO_REMEMBER, markingOf(keyAfter(), "e4"))
  }

  @Test
  fun doubleImportIsIdempotent() = runTest {
    val games = PgnParser.parse("1. e4 e5 2. Nf3 Nc6 *")

    val firstSummary = importer.import(games)
    val databaseAfterFirstImport = drainAllNodes(database).associateBy { it.positionKey }
    val secondSummary = importer.import(games)

    assertEquals(PgnImportSummary(movesAdded = 4, movesAlreadyPresent = 0), firstSummary)
    assertEquals(PgnImportSummary(movesAdded = 0, movesAlreadyPresent = 4), secondSummary)
    assertEquals(databaseAfterFirstImport, drainAllNodes(database).associateBy { it.positionKey })
  }

  @Test
  fun overlapPreservesCardStateAndAddsOnlyNewMoves() = runTest {
    val startKey = keyAfter()
    val afterE4Key = keyAfter("e4")
    store.addMove(
      from = startKey,
      move = "e4",
      to = afterE4Key,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val reviewedState = CardStateFactory.new().copy(stability = 3.5, difficulty = 4.2, reps = 7)
    store.updateCardState(startKey, reviewedState)
    val games = PgnParser.parse("1. e4 e5 *")

    val summary = importer.import(games)

    assertEquals(PgnImportSummary(movesAdded = 1, movesAlreadyPresent = 1), summary)
    val startNode = assertNotNull(database.getPosition(startKey))
    assertEquals(reviewedState, startNode.cardState)
    assertEquals(setOf("e4"), startNode.previousAndNextMoves.nextMoves.keys)
    val afterE4Node = assertNotNull(database.getPosition(afterE4Key))
    assertEquals(setOf("e5"), afterE4Node.previousAndNextMoves.nextMoves.keys)
  }

  @Test
  fun overDisambiguatedMoveIsStoredAsTheMoveTheBoardPlays() = runTest {
    val games = PgnParser.parse("1. Ngf3 *")

    val summary = importer.import(games)

    assertEquals(PgnImportSummary(movesAdded = 1, movesAlreadyPresent = 0), summary)
    val startNode = assertNotNull(database.getPosition(PositionKey.START_POSITION))
    assertEquals(setOf("Nf3"), startNode.previousAndNextMoves.nextMoves.keys)
  }

  @Test
  fun overDisambiguatedMoveMatchesTheSameMoveAlreadyPresent() = runTest {
    importer.import(PgnParser.parse("1. Nf3 *"))

    val summary = importer.import(PgnParser.parse("1. Ngf3 *"))

    assertEquals(PgnImportSummary(movesAdded = 0, movesAlreadyPresent = 1), summary)
  }

  @Test
  fun illegalMoveAbortsWithoutWriting() = runTest {
    val games = PgnParser.parse("1. e4 e5 2. Ke3 *")

    assertFailsWith<PgnImportException> { importer.import(games) }

    assertTrue(drainAllNodes(database).isEmpty())
    assertNull(store.node(PositionKey.START_POSITION))
  }

  @Test
  fun variationsAreImportedWithCorrectDepths() = runTest {
    val games = PgnParser.parse("1. e4 e5 (1... c5 2. Nf3) 2. Nf3 Nc6 *")

    val summary = importer.import(games)

    assertEquals(PgnImportSummary(movesAdded = 6, movesAlreadyPresent = 0), summary)
    val afterE4Node = assertNotNull(database.getPosition(keyAfter("e4")))
    assertEquals(setOf("e5", "c5"), afterE4Node.previousAndNextMoves.nextMoves.keys)
    assertEquals(0, assertNotNull(database.getPosition(keyAfter())).depth)
    assertEquals(1, afterE4Node.depth)
    assertEquals(2, assertNotNull(database.getPosition(keyAfter("e4", "e5"))).depth)
    assertEquals(2, assertNotNull(database.getPosition(keyAfter("e4", "c5"))).depth)
    assertEquals(3, assertNotNull(database.getPosition(keyAfter("e4", "e5", "Nf3"))).depth)
    assertEquals(3, assertNotNull(database.getPosition(keyAfter("e4", "c5", "Nf3"))).depth)
    assertEquals(4, assertNotNull(database.getPosition(keyAfter("e4", "e5", "Nf3", "Nc6"))).depth)
  }

  @Test
  fun multiGamePgnImportsAllGames() = runTest {
    val games = PgnParser.parse("1. e4 e5 *\n\n1. d4 d5 *")

    val summary = importer.import(games)

    assertEquals(PgnImportSummary(movesAdded = 4, movesAlreadyPresent = 0), summary)
    val startNode = assertNotNull(database.getPosition(keyAfter()))
    assertEquals(setOf("e4", "d4"), startNode.previousAndNextMoves.nextMoves.keys)
    assertNotNull(database.getPosition(keyAfter("e4", "e5")))
    assertNotNull(database.getPosition(keyAfter("d4", "d5")))
  }

  @Test
  fun importReportsPerGameProgressReservingTheLastSliceForTheWrite() = runTest {
    // Three single-move games, so planning advances in three equal, observable steps,
    // with a fourth (the already-present lookups plus the write) reserved for after planning.
    val games = PgnParser.parse("1. e4 *\n\n1. d4 *\n\n1. c4 *")
    val reported = mutableListOf<Float>()

    importer.import(games, onProgress = reported::add)

    // The write phase only ever reports the trailing 1f, never mid-planning.
    assertEquals(listOf(0.25f, 0.5f, 0.75f, 1f), reported)
  }

  @Test
  fun importOfOneGameReservesHalfForPlanningAndHalfForTheWrite() = runTest {
    // The lowest non-zero game count, the other boundary from the empty-list case.
    val games = PgnParser.parse("1. e4 e5 *")
    val reported = mutableListOf<Float>()

    importer.import(games, onProgress = reported::add)

    assertEquals(listOf(0.5f, 1f), reported)
  }

  @Test
  fun importOfNoGamesReportsOnlyTheFinalWrite() = runTest {
    val reported = mutableListOf<Float>()

    val summary = importer.import(emptyList(), onProgress = reported::add)

    // Nothing to plan, so the only report is the write completing.
    assertEquals(PgnImportSummary(movesAdded = 0, movesAlreadyPresent = 0), summary)
    assertEquals(listOf(1f), reported)
  }

  @Test
  fun importWithoutAProgressCallbackStillImports() = runTest {
    val games = PgnParser.parse("1. e4 e5 *")

    val summary = importer.import(games)

    // The default no-op callback does not interfere with the import itself.
    assertEquals(PgnImportSummary(movesAdded = 2, movesAlreadyPresent = 0), summary)
  }

  @Test
  fun blackPerspectiveMarksOnlyBlackMovesToRemember() = runTest {
    // The Scandinavian, a black repertoire.
    val games = PgnParser.parse("1. e4 d5 2. exd5 Qxd5 *")

    val summary = importer.import(games, perspective = Player.BLACK)

    // White's moves are stored but not trainable, black's are the repertoire.
    assertEquals(PgnImportSummary(movesAdded = 4, movesAlreadyPresent = 0), summary)
    assertEquals(MoveMarking.TO_COUNTER, markingOf(keyAfter(), "e4"))
    assertEquals(MoveMarking.TO_REMEMBER, markingOf(keyAfter("e4"), "d5"))
    assertEquals(MoveMarking.TO_COUNTER, markingOf(keyAfter("e4", "d5"), "exd5"))
    assertEquals(MoveMarking.TO_REMEMBER, markingOf(keyAfter("e4", "d5", "exd5"), "Qxd5"))
  }

  @Test
  fun whitePerspectiveMarksOnlyWhiteMovesToRemember() = runTest {
    // The London System, a white repertoire.
    val games = PgnParser.parse("1. d4 d5 2. Bf4 *")

    val summary = importer.import(games, perspective = Player.WHITE)

    assertEquals(PgnImportSummary(movesAdded = 3, movesAlreadyPresent = 0), summary)
    assertEquals(MoveMarking.TO_REMEMBER, markingOf(keyAfter(), "d4"))
    assertEquals(MoveMarking.TO_COUNTER, markingOf(keyAfter("d4"), "d5"))
    assertEquals(MoveMarking.TO_REMEMBER, markingOf(keyAfter("d4", "d5"), "Bf4"))
  }

  @Test
  fun perspectiveImportIsIdempotent() = runTest {
    val games = PgnParser.parse("1. e4 d5 2. exd5 Qxd5 *")

    val firstSummary = importer.import(games, perspective = Player.BLACK)
    val secondSummary = importer.import(games, perspective = Player.BLACK)

    // Re-importing the same one sided repertoire adds nothing, including opponent moves.
    assertEquals(PgnImportSummary(movesAdded = 4, movesAlreadyPresent = 0), firstSummary)
    assertEquals(PgnImportSummary(movesAdded = 0, movesAlreadyPresent = 4), secondSummary)
  }

  @Test
  fun previewOnEmptyGraphReportsNoOverlap() = runTest {
    // Nothing imported yet, so none of the repertoire's moves are in common.
    val games = PgnParser.parse("1. e4 d5 2. exd5 Qxd5 *")

    val preview = importer.preview(games, perspective = Player.BLACK)

    assertEquals(PgnImportPreview(totalMoves = 4, movesInCommon = 0), preview)
  }

  @Test
  fun previewReportsPartialOverlap() = runTest {
    // Import the trunk, then preview a repertoire that extends it.
    importer.import(PgnParser.parse("1. e4 d5 *"), perspective = Player.BLACK)
    val games = PgnParser.parse("1. e4 d5 2. exd5 Qxd5 *")

    val preview = importer.preview(games, perspective = Player.BLACK)

    // E4 and d5 already present, exd5 and Qxd5 are new.
    assertEquals(PgnImportPreview(totalMoves = 4, movesInCommon = 2), preview)
  }

  @Test
  fun previewReportsFullOverlapAfterInstall() = runTest {
    val games = PgnParser.parse("1. e4 d5 2. exd5 Qxd5 *")
    importer.import(games, perspective = Player.BLACK)

    val preview = importer.preview(games, perspective = Player.BLACK)

    // A fully installed repertoire has every move in common and writes nothing.
    assertEquals(PgnImportPreview(totalMoves = 4, movesInCommon = 4), preview)
  }

  @Test
  fun previewClassifiesByPerspectiveLikeImport() = runTest {
    // Install for black, then preview the same PGN as a white repertoire.
    val games = PgnParser.parse("1. e4 d5 2. exd5 Qxd5 *")
    importer.import(games, perspective = Player.BLACK)

    // White's moves (e4, exd5) are stored to counter, so none match.
    val preview = importer.preview(games, perspective = Player.WHITE)

    assertEquals(PgnImportPreview(totalMoves = 4, movesInCommon = 0), preview)
  }

  @Test
  fun previewDoesNotWriteAnything() = runTest {
    val games = PgnParser.parse("1. e4 d5 *")

    importer.preview(games, perspective = Player.BLACK)

    assertTrue(drainAllNodes(database).isEmpty())
    assertNull(store.node(PositionKey.START_POSITION))
  }

  @Test
  fun emptyGameImportsNothing() = runTest {
    val games = PgnParser.parse("[Event \"Repertoire\"]\n\n*")

    val summary = importer.import(games)

    assertEquals(PgnImportSummary(movesAdded = 0, movesAlreadyPresent = 0), summary)
    assertTrue(drainAllNodes(database).isEmpty())
    assertNull(store.node(PositionKey.START_POSITION))
  }

  @Test
  fun importTagsEveryPlannedEdgeIncludingOnesAlreadyPresentFromAnotherRepertoire() = runTest {
    val games = PgnParser.parse("1. e4 e5 *")
    val startKey = keyAfter()
    val afterE4Key = keyAfter("e4")

    importer.import(games, perspective = null, repertoireId = "ruy-lopez")
    importer.import(games, perspective = null, repertoireId = "italian-game")

    assertEquals(setOf("ruy-lopez", "italian-game"), tagStore.tagsFor(startKey, afterE4Key))
  }

  @Test
  fun importRejectsExtendingARepertoireWhoseRegisteredColorConflicts() = runTest {
    tagStore.register("scandinavian-black", "Scandinavian", RepertoireColor.BLACK)
    val games = PgnParser.parse("1. e4 d5 *")

    assertFailsWith<PgnImportException> {
      importer.import(games, perspective = Player.WHITE, repertoireId = "scandinavian-black")
    }
  }

  @Test
  fun illegalMoveReportsGameAndPathToTheMove() = runTest {
    val games = PgnParser.parse("1. e4 e5 *\n\n1. e4 c6 2. Ke3 *")

    val error = assertFailsWith<IllegalPgnMoveException> { importer.import(games) }

    error.game shouldBe 2
    error.ply shouldBe 3
    error.san shouldBe "Ke3"
    error.line shouldBe listOf("e4", "c6", "Ke3")
  }

  @Test
  fun illegalMoveInsideAVariationCarriesTheVariationPath() = runTest {
    val games = PgnParser.parse("1. e4 (1. d4 Nf6 2. Qh5) e5 *")

    val error = assertFailsWith<IllegalPgnMoveException> { importer.import(games) }

    error.game shouldBe 1
    error.line shouldBe listOf("d4", "Nf6", "Qh5")
  }
}
