package proj.memorchess.axl.core.interaction

import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.*
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import org.koin.core.component.inject
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.DirtyKey
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.TagMarking
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.graph.InstalledMove
import proj.memorchess.axl.core.graph.RepertoireTagStore
import proj.memorchess.axl.core.graph.TreeStore
import proj.memorchess.axl.core.interactions.LinesExplorer
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.SyncApplier
import proj.memorchess.axl.test_util.TestWithKoin

class TestLinesExplorer : TestWithKoin() {
  private lateinit var interactionsManager: LinesExplorer
  private val treeStore: TreeStore by inject()
  private val tagStore: RepertoireTagStore by inject()
  private val database: DatabaseQueryManager by inject()
  private val syncApplier: SyncApplier by inject()

  private suspend fun initialize() {
    syncApplier.eraseAll()
    interactionsManager = LinesExplorer(treeStore = treeStore, tagStore = tagStore)
    interactionsManager.initState()
  }

  override suspend fun setUp() {
    initialize()
  }

  @Test fun testPrevious() = test { previousWorkflow() }

  @Test
  fun testForward() = test {
    previousWorkflow()
    interactionsManager.forward()
    assertPawnOnE4()
  }

  @Test
  fun testDelete() = test {
    previousWorkflow()
    interactionsManager.delete()
    interactionsManager.forward()
    assertPawnOnE2()
  }

  private suspend fun previousWorkflow() {
    clickOnTile("e2")
    clickOnTile("e4")
    assertPawnOnE4()
    interactionsManager.back()
    assertPawnOnE2()
  }

  @Test
  fun testSave() = test {
    val startPosition = interactionsManager.engine.toPositionKey()
    clickOnTile("e2")
    clickOnTile("e4")
    interactionsManager.save()

    val storedNode = database.getPosition(startPosition)
    val savedMove = storedNode?.previousAndNextMoves?.nextMoves?.values?.find { it.move == "e4" }
    assertEquals(MoveMarking.TO_REMEMBER, savedMove?.marking, "Move should be saved to remember")
  }

  @Test
  fun testSaveToRememberThenToCounter() = test {
    val startPosition = interactionsManager.engine.toPositionKey()
    clickOnTile("e2")
    clickOnTile("e4")
    val secondPosition = interactionsManager.engine.toPositionKey()
    clickOnTile("e7")
    clickOnTile("e5")
    val thirdPosition = interactionsManager.engine.toPositionKey()
    clickOnTile("b1")
    clickOnTile("c3")
    interactionsManager.save()

    verifyStoredNode(startPosition, MoveMarking.TO_REMEMBER, "e4")
    verifyStoredNode(secondPosition, MoveMarking.TO_COUNTER, "e5")
    verifyStoredNode(thirdPosition, MoveMarking.TO_REMEMBER, "Nc3")
  }

  @Test
  fun testSideMoveNotSaved() = test {
    val startPosition = interactionsManager.engine.toPositionKey()
    clickOnTile("e2")
    clickOnTile("e3")
    interactionsManager.back()
    clickOnTile("e2")
    clickOnTile("e4")
    interactionsManager.save()
    verifyStoredNode(startPosition, MoveMarking.TO_REMEMBER, "e4")
    val dataNode = database.getPosition(startPosition)
    val savedSideMove = dataNode?.previousAndNextMoves?.nextMoves?.values?.find { it.move == "e3" }
    // e3 was never classified, so it is not persisted.
    assertNull(savedSideMove)
  }

  @Test
  fun testSelectTile() = test {
    clickOnTile("e3")
    assertNull(interactionsManager.selectedTile, "No piece should be selected on an empty tile.")
    clickOnTile("e2")
    assertEquals(interactionsManager.selectedTile, Pair(1, 4))
    clickOnTile("d2")
    assertEquals(
      Pair(1, 3),
      interactionsManager.selectedTile,
      "Piece from the same player has been selected. Selected tile should be updated.",
    )
    clickOnTile("d4")
    assertNull(interactionsManager.selectedTile, "After a move, the selected tile should be null.")
    clickOnTile("d2")
    assertNull(interactionsManager.selectedTile, "Selected a tile from the wrong player.")
    clickOnTile("e7")
    assertEquals(Pair(6, 4), interactionsManager.selectedTile)
    clickOnTile("d5")
    assertNull(interactionsManager.selectedTile, "Invalid move should reset selected tile.")
  }

  private suspend fun verifyStoredNode(
    positionKey: PositionKey,
    marking: MoveMarking,
    move: String,
  ) {
    val dataNode = database.getPosition(positionKey)
    val savedMove = dataNode?.previousAndNextMoves?.nextMoves?.values?.find { it.move == move }
    assertEquals(marking, savedMove?.marking, "Move classification mismatch")
  }

  private fun assertPawnOnE4() {
    assertPawnOnTile("e4", "e2")
  }

  private fun assertPawnOnE2() {
    assertPawnOnTile("e2", "e4")
  }

  private fun assertPawnOnTile(pawnTile: String, emptyTile: String) {
    val pawnRow = pawnTile[1] - '1'
    val pawnCol = pawnTile[0] - 'a'
    val emptyRow = emptyTile[1] - '1'
    val emptyCol = emptyTile[0] - 'a'
    interactionsManager.engine.pieceAt(pawnRow, pawnCol)?.let { assertEquals("P", it.toString()) }
      ?: error("No piece found on $pawnTile")
    assertNull(interactionsManager.engine.pieceAt(emptyRow, emptyCol))
  }

  private suspend fun clickOnTile(tile: String) {
    val col = tile[0] - 'a'
    val row = tile[1] - '1'
    clickOnTile(Pair(row, col))
  }

  private suspend fun clickOnTile(coords: Pair<Int, Int>) {
    interactionsManager.clickOnTile(coords)
  }

  @Test
  fun testCalculatePruneImpact_SimpleLine() = test {
    // The count runs DB side over persisted positions, so the line is saved first.
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.playMove("Nf3")
    interactionsManager.save()
    interactionsManager.back()
    val count = interactionsManager.calculatePruneImpact().positions
    assertEquals(2, count)
  }

  @Test
  fun testCalculatePruneImpact_ConvergingNodes() = test {
    // Line 1, saved so its positions are persisted.
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.playMove("Nf3")
    interactionsManager.save()
    interactionsManager.reset()
    // Line 2, transposing into the same position, also saved.
    interactionsManager.playMove("Nf3")
    interactionsManager.playMove("e5")
    interactionsManager.playMove("e4")
    interactionsManager.save()
    interactionsManager.back()
    val count1 = interactionsManager.calculatePruneImpact().positions
    assertEquals(1, count1, "Should only delete the current node, the next one is still reachable")
  }

  @Test
  fun testCreateLinesExplorerFromCustomPosition() = test {
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.save()
    val customPosition = interactionsManager.engine.toPositionKey()

    val explorerFromCustom = LinesExplorer(customPosition, treeStore, tagStore)
    assertEquals(customPosition, explorerFromCustom.engine.toPositionKey())
  }

  @Test
  fun testGoBackFromStartPosition() = test {
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.save()
    val customPosition = interactionsManager.engine.toPositionKey()

    val explorerFromCustom = LinesExplorer(customPosition, treeStore, tagStore)
    assertEquals(customPosition, explorerFromCustom.engine.toPositionKey())
    explorerFromCustom.back()
    interactionsManager.back()
    assertEquals(
      explorerFromCustom.engine.toPositionKey(),
      interactionsManager.engine.toPositionKey(),
    )
  }

  @Test
  fun testFirstThenLastRestoresLine() = test {
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.playMove("Nf3")
    val end = interactionsManager.engine.toPositionKey()

    interactionsManager.first()

    assertEquals(PositionKey.START_POSITION, interactionsManager.engine.toPositionKey())
    assertEquals(0, interactionsManager.depth)

    interactionsManager.last()

    assertEquals(end, interactionsManager.engine.toPositionKey())
    assertEquals(listOf("e4", "e5", "Nf3"), interactionsManager.playedMoves())
  }

  @Test
  fun testFirstStaysOnCustomRoot() = test {
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.save()
    val customPosition = interactionsManager.engine.toPositionKey()
    val explorerFromCustom = LinesExplorer(customPosition, treeStore, tagStore)
    explorerFromCustom.initState()
    explorerFromCustom.playMove("Nf3")

    explorerFromCustom.first()
    explorerFromCustom.first()

    assertEquals(customPosition, explorerFromCustom.engine.toPositionKey())
  }

  @Test
  fun testFirstAtRootAndLastAtEndDoNothing() = test {
    interactionsManager.playMove("e4")
    var callbacks = 0
    interactionsManager.registerCallBack { callbacks++ }

    interactionsManager.last()

    assertEquals(0, callbacks)
    assertPawnOnE4()

    interactionsManager.first()
    interactionsManager.first()

    assertEquals(1, callbacks)
    assertEquals(PositionKey.START_POSITION, interactionsManager.engine.toPositionKey())
  }

  @Test
  fun testLastAfterNewMoveDoesNothing() = test {
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.back()
    interactionsManager.playMove("c5")
    val afterNewMove = interactionsManager.engine.toPositionKey()

    interactionsManager.last()

    assertEquals(afterNewMove, interactionsManager.engine.toPositionKey())
  }

  @Test
  fun testNoPreviousMove() = test {
    interactionsManager.back()
    assertEquals(PositionKey.START_POSITION, interactionsManager.engine.toPositionKey())
  }

  @Test
  fun testRootNodeWithPreviousMoves() = test {
    interactionsManager.playMove("Nf3")
    interactionsManager.save()
    interactionsManager.playMove("Nf6")
    interactionsManager.save()
    interactionsManager.playMove("Ng1")
    interactionsManager.save()
    interactionsManager.playMove("Ng8")
    interactionsManager.save()

    assertEquals(PositionKey.START_POSITION, interactionsManager.engine.toPositionKey())
    interactionsManager.reset()
    assertEquals(PositionKey.START_POSITION, interactionsManager.engine.toPositionKey())
  }

  @Test
  fun testBlocked() = test {
    interactionsManager.block()
    clickOnTile("e2")
    clickOnTile("e4")
    assertEquals(interactionsManager.engine.toPositionKey(), PositionKey.START_POSITION)
    interactionsManager.unblock()
    clickOnTile("e2")
    clickOnTile("e4")
    assertNotEquals(interactionsManager.engine.toPositionKey(), PositionKey.START_POSITION)
  }

  @Test
  fun aScopedSessionTagsAGenuinelyNewMoveWithItsScopeOnSave() = test {
    val origin = PositionKey.START_POSITION
    val explorer =
      LinesExplorer(treeStore = treeStore, tagStore = tagStore, repertoireScope = "italian-game")
    explorer.initState()
    explorer.playMove("e4")
    val destination = explorer.engine.toPositionKey()
    assertEquals(emptySet(), tagStore.tagsFor(origin, destination))

    explorer.save()

    assertEquals(setOf("italian-game"), tagStore.tagsFor(origin, destination))
    assertEquals(TagMarking.MembershipOnly, database.getTags(origin, destination).single().marking)
  }

  @Test
  fun aScopedSessionLeavesAnAbandonedNewMoveUntagged() = test {
    val origin = PositionKey.START_POSITION
    val explorer =
      LinesExplorer(treeStore = treeStore, tagStore = tagStore, repertoireScope = "italian-game")
    explorer.initState()
    explorer.playMove("e4")
    val abandoned = explorer.engine.toPositionKey()
    explorer.back()
    explorer.playMove("d4")

    explorer.save()

    assertEquals(emptySet(), tagStore.tagsFor(origin, abandoned))
    assertEquals(setOf("italian-game"), tagStore.tagsFor(origin, keyAfter("d4")))
  }

  @Test
  fun aMoveToRememberCarriesTheCurrentPositionCard() = test {
    interactionsManager.playMove("e4")
    interactionsManager.save()
    interactionsManager.back()
    val now = DateUtil.now()
    val card =
      CardStateFactory.new(now)
        .copy(lastReview = now - 1.days, stability = 3.0, dueDate = now + 2.days)
    treeStore.updateCardState(PositionKey.START_POSITION, card)

    val review = interactionsManager.getNextMoves().single().review.shouldNotBeNull()

    review.dueDate shouldBe card.dueDate
    review.recall.shouldNotBeNull()
  }

  @Test
  fun anOpponentMoveCarriesTheDestinationCard() = test {
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.playMove("Nf3")
    interactionsManager.save()
    interactionsManager.back()
    interactionsManager.back()
    val now = DateUtil.now()
    val card = CardStateFactory.new(now).copy(dueDate = now + 5.days)
    treeStore.updateCardState(keyAfter("e4", "e5"), card)

    val e5 = interactionsManager.getNextMoves().single { it.move == "e5" }

    e5.review.shouldNotBeNull().dueDate shouldBe card.dueDate
  }

  @Test
  fun aMoveIntoAPositionWithoutMovesToRememberHasNoReview() = test {
    treeStore.addMove(
      from = PositionKey.START_POSITION,
      move = "d4",
      to = keyAfter("d4"),
      marking = MoveMarking.TO_COUNTER,
      fromDepth = 0,
    )

    val d4 = interactionsManager.getNextMoves().single { it.move == "d4" }

    d4.review.shouldBeNull()
  }

  @Test
  fun aNeverReviewedCardHasADueDateButNoRecall() = test {
    interactionsManager.playMove("e4")
    interactionsManager.save()
    interactionsManager.back()

    val review = interactionsManager.getNextMoves().single().review.shouldNotBeNull()

    review.recall.shouldBeNull()
  }

  @Test
  fun aCardInALearningStepIsDueNowWithFullRecall() = test {
    interactionsManager.playMove("e4")
    interactionsManager.save()
    interactionsManager.back()
    val now = DateUtil.now()
    val card =
      CardStateFactory.new(now)
        .copy(
          lastReview = now,
          stability = 0.5,
          dueDate = now + 10.minutes,
          phase = CardPhase.LEARNING,
        )
    treeStore.updateCardState(PositionKey.START_POSITION, card)

    val review = interactionsManager.getNextMoves().single().review.shouldNotBeNull()

    review.recall.shouldNotBeNull().value shouldBe (1.0 plusOrMinus 1e-3)
  }

  private fun keyAfter(vararg sans: String): PositionKey =
    GameEngine().apply { sans.forEach { playSanMove(it) } }.toPositionKey()

  private fun installed(marking: MoveMarking, vararg sans: String): InstalledMove =
    InstalledMove(
      from = keyAfter(*sans.dropLast(1).toTypedArray()),
      move = sans.last(),
      to = keyAfter(*sans),
      marking = marking,
      fromDepth = sans.size - 1,
    )

  private suspend fun storedMove(vararg sans: String): DataMove =
    database
      .getPositionIncludingDeleted(keyAfter(*sans.dropLast(1).toTypedArray()))!!
      .previousAndNextMoves
      .nextMoves
      .getValue(sans.last())

  /** The marking of the user's manual hold on the move that ends [sans], or `null` without one. */
  private suspend fun ownMarking(vararg sans: String): MoveMarking? =
    database.getHold(keyAfter(*sans.dropLast(1).toTypedArray()), keyAfter(*sans))?.marking

  @Test
  fun replayingAnInstalledMoveHoldsNothing() = test {
    treeStore.install("london", listOf(installed(MoveMarking.TO_REMEMBER, "e4")))
    for (entry in database.getOutbox()) database.clearDirty(listOf(entry))
    interactionsManager.initState()

    interactionsManager.playMove("e4")

    assertEquals(null, ownMarking("e4"))
    assertTrue(database.getOutbox().none { it.key is DirtyKey.EdgeKey })
  }

  @Test
  fun savingThroughAnInstalledLineHoldsTheWholePath() = test {
    treeStore.install(
      "london",
      listOf(
        installed(MoveMarking.TO_REMEMBER, "e4"),
        installed(MoveMarking.TO_REMEMBER, "e4", "e5"),
        installed(MoveMarking.TO_REMEMBER, "e4", "e5", "Nf3"),
      ),
    )
    interactionsManager.initState()
    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.playMove("Nf3")
    interactionsManager.playMove("Nc6")

    interactionsManager.save()

    assertEquals(MoveMarking.TO_REMEMBER, ownMarking("e4"))
    assertEquals(MoveMarking.TO_REMEMBER, ownMarking("e4", "e5"))
    assertEquals(MoveMarking.TO_REMEMBER, ownMarking("e4", "e5", "Nf3"))
    assertEquals(MoveMarking.TO_REMEMBER, ownMarking("e4", "e5", "Nf3", "Nc6"))
  }

  @Test
  fun anOffPathInstalledMoveIsNotHeldOnSave() = test {
    // 1. Nf3 d5 2. d4 and 1. d4 d5 2. Nf3 reach the same position.
    treeStore.install(
      "london",
      listOf(
        installed(MoveMarking.TO_REMEMBER, "d4"),
        installed(MoveMarking.TO_COUNTER, "d4", "d5"),
        installed(MoveMarking.TO_COUNTER, "d4", "d5", "Nf3"),
      ),
    )
    interactionsManager.initState()
    interactionsManager.playMove("Nf3")
    interactionsManager.playMove("d5")
    interactionsManager.playMove("d4")

    interactionsManager.save()

    val transposition = storedMove("d4", "d5", "Nf3")
    assertEquals(null, ownMarking("d4", "d5", "Nf3"))
    assertEquals(MoveMarking.TO_COUNTER, transposition.marking)
    assertEquals(MoveMarking.TO_REMEMBER, ownMarking("Nf3", "d5", "d4"))
  }

  @Test
  fun anOffPathManualMoveTurnsToRememberOnSave() = test {
    interactionsManager.initState()
    interactionsManager.playMove("d4")
    interactionsManager.playMove("d5")
    interactionsManager.playMove("Nf3")
    interactionsManager.playMove("Nf6")
    interactionsManager.save()
    treeStore.addMove(
      keyAfter("d4", "d5"),
      "Nf3",
      keyAfter("d4", "d5", "Nf3"),
      MoveMarking.TO_COUNTER,
      2,
    )
    val explorer = LinesExplorer(treeStore = treeStore, tagStore = tagStore)
    explorer.initState()
    explorer.playMove("Nf3")
    explorer.playMove("d5")
    explorer.playMove("d4")

    explorer.save()

    assertEquals(MoveMarking.TO_REMEMBER, ownMarking("d4", "d5", "Nf3"))
  }

  @Test
  fun savingBelowANonStartRootHoldsTheLineAboveIt() = test {
    treeStore.install(
      "london",
      listOf(
        installed(MoveMarking.TO_REMEMBER, "e4"),
        installed(MoveMarking.TO_COUNTER, "e4", "e5"),
      ),
    )
    val explorer =
      LinesExplorer(position = keyAfter("e4", "e5"), treeStore = treeStore, tagStore = tagStore)
    explorer.initState()
    explorer.playMove("Nf3")

    explorer.save()

    assertEquals(MoveMarking.TO_REMEMBER, ownMarking("e4"))
    assertEquals(MoveMarking.TO_COUNTER, ownMarking("e4", "e5"))
    assertEquals(MoveMarking.TO_REMEMBER, ownMarking("e4", "e5", "Nf3"))
  }

  @Test
  fun aScopedSessionDoesNotReTagAMoveThatAlreadyExisted() = test {
    val origin = PositionKey.START_POSITION
    interactionsManager.playMove("e4")
    interactionsManager.save() // persists the edge, unscoped
    val destination = interactionsManager.engine.toPositionKey()
    val explorer =
      LinesExplorer(treeStore = treeStore, tagStore = tagStore, repertoireScope = "italian-game")
    explorer.initState()

    explorer.playMove("e4") // replays the already-existing edge

    assertEquals(emptySet(), tagStore.tagsFor(origin, destination))
  }

  @Test
  fun getNextMovesExcludesMovesTaggedWithADifferentRepertoireWhenScoped() = test {
    val origin = PositionKey.START_POSITION
    interactionsManager.playMove("e4")
    interactionsManager.save()
    val destination = interactionsManager.engine.toPositionKey()
    tagStore.tag(origin, destination, "ruy-lopez")
    val explorer =
      LinesExplorer(treeStore = treeStore, tagStore = tagStore, repertoireScope = "italian-game")
    explorer.initState()

    assertEquals(emptyList(), explorer.getNextMoves().map { it.move })
  }

  @Test
  fun playMoveOnAnIllegalSanDoesNotCrash() = test {
    val startPosition = interactionsManager.engine.toPositionKey()

    // Simulates a move suggested by an external source (e.g. the Lichess opening explorer panel)
    // that does not apply to the current position.
    interactionsManager.playMove("Qxe4")

    assertEquals(
      startPosition,
      interactionsManager.engine.toPositionKey(),
      "An illegal move must be rejected, not applied.",
    )
  }

  @Test
  fun playMoveStripsCheckMarkersBeforeStoringTheEdge() = test {
    // Simulates a checking move suggested by an external source (e.g. the Lichess opening
    // explorer panel), which includes the "+" marker chess-core itself does not persist.
    interactionsManager.playMove("f3")
    interactionsManager.playMove("e5")
    interactionsManager.playMove("g4")
    val beforeMate = interactionsManager.engine.toPositionKey()

    interactionsManager.playMove("Qh4#")

    val storedMove = treeStore.node(beforeMate)?.outgoing?.keys
    assertEquals(setOf("Qh4"), storedMove, "The stored move must not carry the mate marker.")
  }

  @Test
  fun playMoveStoresAnOverDisambiguatedMoveAsTheBoardSpellsIt() = test {
    val start = interactionsManager.engine.toPositionKey()

    interactionsManager.playMove("Ngf3")

    assertEquals(setOf("Nf3"), treeStore.node(start)?.outgoing?.keys)
  }

  @Test
  fun playedMovesTracksTheOrderedPathFromRootToCurrent() = test {
    assertEquals(emptyList(), interactionsManager.playedMoves())
    assertEquals(0, interactionsManager.depth)

    interactionsManager.playMove("e4")
    interactionsManager.playMove("e5")
    interactionsManager.playMove("Nf3")
    assertEquals(listOf("e4", "e5", "Nf3"), interactionsManager.playedMoves())
    assertEquals(3, interactionsManager.depth)

    interactionsManager.back()
    assertEquals(listOf("e4", "e5"), interactionsManager.playedMoves())
    assertEquals(2, interactionsManager.depth)

    interactionsManager.forward()
    assertEquals(listOf("e4", "e5", "Nf3"), interactionsManager.playedMoves())
    assertEquals(3, interactionsManager.depth)

    interactionsManager.reset()
    assertEquals(emptyList(), interactionsManager.playedMoves())
    assertEquals(0, interactionsManager.depth)
  }

  @Test
  fun getNextMovesIsUnaffectedByScopeWhenUnscoped() = test {
    val origin = PositionKey.START_POSITION
    interactionsManager.playMove("e4")
    interactionsManager.save()
    val destination = interactionsManager.engine.toPositionKey()
    tagStore.tag(origin, destination, "ruy-lopez")
    interactionsManager.back() // save() left navigation at the destination; getNextMoves() below
    // must read the origin's own outgoing moves.

    assertEquals(listOf("e4"), interactionsManager.getNextMoves().map { it.move })
  }

  @Test
  fun savingFromADeepLinkKeepsTheStoredDepthOfTheStartingPosition() = test {
    for (move in listOf("e4", "e5", "Nf3")) interactionsManager.playMove(move)
    interactionsManager.save()
    val deepLink = keyAfter("e4", "e5", "Nf3")
    val explorer = LinesExplorer(position = deepLink, treeStore = treeStore, tagStore = tagStore)
    explorer.initState()

    explorer.playMove("Nc6")
    explorer.save()

    database.getPosition(deepLink)?.depth shouldBe 3
    database.getPosition(keyAfter("e4", "e5", "Nf3", "Nc6"))?.depth shouldBe 4
  }

  @Test
  fun savingATranspositionKeepsTheDepthOfAnOffLineOrigin() = test {
    val longLine = listOf("Nf3", "Nh6", "Nh4", "Ng8", "e4", "Nf6", "Nf3", "Nc6")
    for (move in longLine) interactionsManager.playMove(move)
    interactionsManager.save()
    val offLineOrigin = keyAfter("Nf3", "Nh6", "Nh4", "Ng8", "e4", "Nf6")
    val transposition = keyAfter("Nf3", "Nf6", "e4")
    database.getPosition(offLineOrigin)?.depth shouldBe 6
    interactionsManager.reset()

    for (move in listOf("Nf3", "Nf6", "e4")) interactionsManager.playMove(move)
    interactionsManager.save()

    database.getPosition(transposition)?.depth shouldBe 3
    database.getPosition(offLineOrigin)?.depth shouldBe 6
  }

  private val longLine = listOf("Nf3", "Nh6", "Nh4", "Ng8", "e4", "Nf6", "Nf3", "Nc6")
  private val shortLine = listOf("Nf3", "Nf6", "e4")

  @Test
  fun savingAShorterTranspositionLowersTheDepthOfThePositionsAfterIt() = test {
    for (move in longLine) interactionsManager.playMove(move)
    interactionsManager.save()
    val afterTransposition = keyAfter(*(shortLine + "Nc6").toTypedArray())
    database.getPosition(afterTransposition)?.depth shouldBe 8
    interactionsManager.reset()

    for (move in shortLine) interactionsManager.playMove(move)
    interactionsManager.save()

    database.getPosition(afterTransposition)?.depth shouldBe 4
  }

  @Test
  fun deletingTheShorterTranspositionRaisesThePositionsAfterIt() = test {
    for (move in longLine) interactionsManager.playMove(move)
    interactionsManager.save()
    interactionsManager.reset()
    for (move in shortLine) interactionsManager.playMove(move)
    interactionsManager.save()
    interactionsManager.reset()
    for (move in shortLine.take(2)) interactionsManager.playMove(move)

    interactionsManager.delete()

    database.getPosition(keyAfter(*shortLine.toTypedArray()))?.depth shouldBe 7
    database.getPosition(keyAfter(*(shortLine + "Nc6").toTypedArray()))?.depth shouldBe 8
  }

  @Test
  fun droppingALegalMovePlaysIt() = test {
    val start = interactionsManager.engine.toPositionKey()
    interactionsManager.startDrag(square("e2"))

    val played = interactionsManager.dropPiece(square("e2"), square("e4"))

    played shouldBe true
    interactionsManager.engine.toPositionKey() shouldBe
      GameEngine(start).apply { playSanMove("e4") }.toPositionKey()
    interactionsManager.selectedTile.shouldBeNull()
  }

  @Test
  fun droppingAnIllegalMoveChangesNothing() = test {
    val start = interactionsManager.engine.toPositionKey()
    interactionsManager.startDrag(square("e2"))

    val played = interactionsManager.dropPiece(square("e2"), square("e5"))

    played shouldBe false
    interactionsManager.engine.toPositionKey() shouldBe start
  }

  @Test
  fun startDragOnAnOpponentPieceIsRefused() = test {
    val started = interactionsManager.startDrag(square("e7"))

    started shouldBe false
    interactionsManager.selectedTile.shouldBeNull()
  }

  @Test
  fun startDragSelectsThePiece() = test {
    val started = interactionsManager.startDrag(square("g1"))

    started shouldBe true
    interactionsManager.selectedTile shouldBe Pair(0, 6)
    interactionsManager.legalTargets shouldBe setOf(square("f3"), square("h3"))
  }

  @Test
  fun droppingAPawnOnTheLastRankOpensThePromotion() = test {
    val explorer =
      LinesExplorer(PositionKey.parseOrNull("k7/7P/8/8/8/8/8/K7 w -")!!, treeStore, tagStore)
    explorer.initState()
    explorer.startDrag(square("h7"))

    val played = explorer.dropPiece(square("h7"), square("h8"))

    played shouldBe true
    explorer.needPromotion.value shouldBe true
  }

  private fun square(name: String) = BoardLocation(name[1] - '1', name[0] - 'a')
}
