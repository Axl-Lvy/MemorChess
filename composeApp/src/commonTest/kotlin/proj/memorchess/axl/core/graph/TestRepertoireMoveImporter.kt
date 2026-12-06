package proj.memorchess.axl.core.graph

import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.EdgeMarking
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.repertoire.RepertoireMove
import proj.memorchess.axl.core.data.repertoire.depthsFromStart
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.pgn.PgnImportException
import proj.memorchess.axl.core.pgn.PgnImportPreview
import proj.memorchess.axl.core.pgn.PgnImportSummary
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.test_util.wideRepertoireMoves

class TestRepertoireMoveImporter {

  private val database = TestDatabases.empty()
  private val store = testTreeStore(database)
  private val tagStore = testRepertoireTagStore(database)
  private val importer = RepertoireMoveImporter(store, tagStore)

  /** Plays [sans] from the start; even plies are marked to remember, odd plies to counter. */
  private fun line(vararg sans: String): List<RepertoireMove> {
    val engine = GameEngine()
    return sans.mapIndexed { ply, san ->
      val from = engine.toPositionKey()
      val played = engine.playSanMove(san)
      RepertoireMove(
        from,
        played,
        engine.toPositionKey(),
        marking = if (ply % 2 == 0) MoveMarking.TO_REMEMBER else MoveMarking.TO_COUNTER,
      )
    }
  }

  private suspend fun markingOf(move: RepertoireMove): EdgeMarking? =
    database.getPosition(move.from)?.previousAndNextMoves?.nextMoves?.get(move.move)?.marking

  private suspend fun isLive(move: RepertoireMove): Boolean =
    database
      .getPositionIncludingDeleted(move.from)
      ?.previousAndNextMoves
      ?.nextMoves
      ?.get(move.move) != null

  @Test
  fun importWritesEveryMoveWithTheAuthorMarking() = runTest {
    val moves = line("e4", "e5", "Nf3")

    val summary = importer.import(moves, repertoireId = "a")

    assertEquals(PgnImportSummary(movesAdded = 3, movesAlreadyPresent = 0), summary)
    assertEquals(
      listOf<EdgeMarking?>(
        MoveMarking.TO_REMEMBER,
        MoveMarking.TO_COUNTER,
        MoveMarking.TO_REMEMBER,
      ),
      moves.map { markingOf(it) },
    )
  }

  @Test
  fun importKeepsAnExistingMoveToRememberWhenTheAuthorMarksItToCounter() = runTest {
    val e4 = line("e4").single()
    importer.import(listOf(e4), repertoireId = "a")

    val summary =
      importer.import(listOf(e4.copy(marking = MoveMarking.TO_COUNTER)), repertoireId = "b")

    assertEquals(MoveMarking.TO_REMEMBER, markingOf(e4))
    assertEquals(PgnImportSummary(movesAdded = 0, movesAlreadyPresent = 1), summary)
  }

  @Test
  fun importUpgradesAnExistingMoveToCounterWhenTheAuthorMarksItToRemember() = runTest {
    val e4 = line("e4").single()
    importer.import(listOf(e4.copy(marking = MoveMarking.TO_COUNTER)), repertoireId = "a")

    val summary = importer.import(listOf(e4), repertoireId = "b")

    assertEquals(MoveMarking.TO_REMEMBER, markingOf(e4))
    assertEquals(PgnImportSummary(movesAdded = 1, movesAlreadyPresent = 0), summary)
  }

  @Test
  fun importKeepsAnOwnMarking() = runTest {
    val e4 = line("e4").single()
    store.addMove(
      e4.from,
      e4.move,
      e4.to,
      marking = MoveMarking.TO_COUNTER,
      fromDepth = 0,
    )

    val summary = importer.import(listOf(e4), repertoireId = "a")

    assertEquals(MoveMarking.TO_COUNTER, markingOf(e4))
    assertEquals(PgnImportSummary(movesAdded = 0, movesAlreadyPresent = 1), summary)
  }

  @Test
  fun importCreatesNoManualHold() = runTest {
    val e4 = line("e4").single()

    importer.import(listOf(e4), repertoireId = "a")

    assertNull(database.getHold(e4.from, e4.to))
  }

  @Test
  fun importTagsEveryMoveWithTheRepertoire() = runTest {
    val moves = line("e4", "e5")
    importer.import(moves.take(1), repertoireId = "other")

    importer.import(moves, repertoireId = "italian")

    moves.forEach {
      assertEquals(
        true,
        "italian" in tagStore.tagsFor(it.from, it.to),
      )
    }
  }

  @Test
  fun importOfACycleTerminates() = runTest {
    val moves = line("Nf3", "Nf6", "Ng1", "Ng8")

    val summary = importer.import(moves, repertoireId = "a")

    assertEquals(4, summary.movesAdded)
  }

  @Test
  fun importRejectsAMoveFromAnUnreachableOriginWithoutWriting() = runTest {
    val detached = line("d4", "d5")[1]

    assertFailsWith<PgnImportException> {
      importer.import(line("e4") + detached, repertoireId = "a")
    }

    assertNull(markingOf(line("e4").single()))
  }

  @Test
  fun previewCountsAnExistingMoveToRememberMarkedToCounterByTheAuthorAsPresent() = runTest {
    val e4 = line("e4").single()
    importer.import(listOf(e4), repertoireId = "a")

    val preview =
      importer.preview(listOf(e4.copy(marking = MoveMarking.TO_COUNTER)), repertoireId = "b")

    assertEquals(PgnImportPreview(totalMoves = 1, movesInCommon = 1), preview)
  }

  @Test
  fun previewCountsAnExistingMoveToCounterMarkedToRememberByTheAuthorAsMissing() = runTest {
    val e4 = line("e4").single()
    importer.import(listOf(e4.copy(marking = MoveMarking.TO_COUNTER)), repertoireId = "a")

    val preview = importer.preview(listOf(e4), repertoireId = "b")

    assertEquals(PgnImportPreview(totalMoves = 1, movesInCommon = 0), preview)
  }

  @Test
  fun previewDoesNotWrite() = runTest {
    val e4 = line("e4").single()

    importer.preview(listOf(e4), repertoireId = "b")

    assertNull(markingOf(e4))
  }

  @Test
  fun importReportsProgressEndingAtOne() = runTest {
    val reported = mutableListOf<Float>()

    importer.import(line("e4", "e5"), repertoireId = "a", onProgress = reported::add)

    assertEquals(1f, reported.last())
  }

  @Test
  fun previewCountsTheMovesAnUpdateDeletes() = runTest {
    val v1 = line("e4", "e5", "Nf3")
    importer.import(v1, repertoireId = "x")
    val v2 = v1.take(1)

    val preview = importer.preview(v2, repertoireId = "x")
    importer.import(v2, repertoireId = "x")

    assertEquals(2, preview.movesToDelete)
    assertEquals(listOf(true, false, false), v1.map { isLive(it) })
  }

  @Test
  fun previewOfAnUpdateCountsAKeptMoveWithANewMarkingAsChanged() = runTest {
    val e4 = line("e4").single()
    importer.import(listOf(e4), repertoireId = "x")

    val preview =
      importer.preview(listOf(e4.copy(marking = MoveMarking.TO_COUNTER)), repertoireId = "x")

    assertEquals(PgnImportPreview(totalMoves = 1, movesInCommon = 0, movesToDelete = 0), preview)
  }

  @Test
  fun previewOfAFirstInstallDeletesNothing() = runTest {
    val preview = importer.preview(line("e4", "e5"), repertoireId = "x")

    assertEquals(0, preview.movesToDelete)
  }

  @Test
  fun importPersistsEveryPositionOfARepertoireLargerThanTheCache() = runTest {
    val moves = wideRepertoireMoves()

    importer.import(moves, repertoireId = "a")

    val depths = moves.depthsFromStart()
    depths.size shouldBeGreaterThan OpeningTree.MAX_CACHE_NODES
    depths.mapValues { (key, _) -> database.getPosition(key)?.depth } shouldBe depths
  }

  @Test
  fun importKeepsTheCardStateOfAnExistingPositionOutsideTheCache() = runTest {
    val e4 = line("e4").single()
    val reviewed = CardStateFactory.new().copy(phase = CardPhase.REVIEW, reps = 3)
    database.insertNodes(
      DataNode(
        e4.to,
        PreviousAndNextMoves(),
        reviewed,
        depth = 1,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    val coldImporter = RepertoireMoveImporter(testTreeStore(database), tagStore)

    coldImporter.import(listOf(e4), repertoireId = "a")

    database.getPosition(e4.to)?.cardState shouldBe reviewed
  }
}
