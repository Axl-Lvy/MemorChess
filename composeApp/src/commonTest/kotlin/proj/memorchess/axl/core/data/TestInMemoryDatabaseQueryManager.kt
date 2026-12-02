package proj.memorchess.axl.core.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.drainAllNodes
import proj.memorchess.axl.testpositions.TestPositions.unused

class TestInMemoryDatabaseQueryManager {

  // A three position line start -e4-> key1 -e5-> key2, with the matching incident moves.
  private val key0 = keyAfter()
  private val key1 = keyAfter("e4")
  private val key2 = keyAfter("e4", "e5")
  private val moveE4 = DataMove(key0, key1, "e4", isGood = true, holdStamp = null)
  private val moveE5 = DataMove(key1, key2, "e5", isGood = true, holdStamp = null)

  private fun keyAfter(vararg moves: String): PositionKey {
    val engine = GameEngine()
    moves.forEach { engine.playSanMove(it) }
    return engine.toPositionKey()
  }

  private fun node(
    key: PositionKey,
    previous: List<DataMove>,
    next: List<DataMove>,
    updatedAt: Instant = Instant.fromEpochSeconds(0),
  ) =
    DataNode(
      key,
      PreviousAndNextMoves(previous, next),
      CardStateFactory.new(),
      0,
      updatedAt,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  private suspend fun seededLine(): InMemoryDatabaseQueryManager {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      node(key0, previous = listOf(), next = listOf(moveE4)),
      node(key1, previous = listOf(moveE4), next = listOf(moveE5)),
      node(key2, previous = listOf(moveE5), next = listOf()),
    )
    return database
  }

  @Test
  fun insertsAndReadsBack() = runTest {
    val database = seededLine()
    assertEquals(3, drainAllNodes(database).size)
    assertEquals(setOf("e5"), database.getPosition(key1)?.previousAndNextMoves?.nextMoves?.keys)
  }

  @Test
  fun getPositionReturnsNullForUnknownKey() = runTest {
    assertNull(seededLine().getPosition(keyAfter("d4")))
  }

  @Test
  fun softDeletingALeafKeepsUnrelatedMovesOfOtherNodesLive() = runTest {
    val database = seededLine()
    database.deletePosition(key2, originDevice = TEST_DEVICE, deviceSeq = DeviceSeq(1L))
    assertNull(database.getPosition(key2))
    // key0 never referenced key2, so its e4 move (to key1) survives the cascade untouched.
    assertFalse(
      database.getPosition(key0)!!.previousAndNextMoves.nextMoves.getValue("e4").isDeleted,
    )
    // key1 keeps its incoming e4 live but its outgoing e5, which pointed at key2, is tombstoned.
    val key1Moves = database.getPosition(key1)!!.previousAndNextMoves
    assertFalse(key1Moves.previousMoves.getValue("e4").isDeleted)
    assertTrue(key1Moves.nextMoves.getValue("e5").isDeleted)
  }

  @Test
  fun softDeletingAPositionHidesItFromReads() = runTest {
    val database = seededLine()
    database.deletePosition(key1, originDevice = TEST_DEVICE, deviceSeq = DeviceSeq(1L))
    // A soft deleted position is hidden from every read: the point lookup returns null and the
    // position drops out of the paged live read, leaving the two surviving rows.
    assertNull(database.getPosition(key1))
    assertEquals(2, drainAllNodes(database).size)
  }

  @Test
  fun deletingAMissingPositionIsANoOp() = runTest {
    val database = seededLine()
    database.deletePosition(
      keyAfter("d4"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    assertEquals(3, drainAllNodes(database).size)
  }

  @Test
  fun softDeletingAMoveFlagsItOnBothEnds() = runTest {
    val database = seededLine()
    database.deleteMove(key1, "e5", originDevice = TEST_DEVICE, deviceSeq = DeviceSeq(1L))
    assertTrue(database.getPosition(key1)!!.previousAndNextMoves.nextMoves.getValue("e5").isDeleted)
    assertTrue(
      database.getPosition(key2)!!.previousAndNextMoves.previousMoves.getValue("e5").isDeleted,
    )
  }

  @Test
  fun deletingAMissingMoveIsANoOp() = runTest {
    val database = seededLine()
    database.deleteMove(key0, "Qh5", originDevice = TEST_DEVICE, deviceSeq = DeviceSeq(1L))
    database.deleteMove(
      keyAfter("d4"),
      "d5",
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    assertEquals(setOf("e4"), database.getPosition(key0)!!.previousAndNextMoves.nextMoves.keys)
  }

  @Test
  fun deletingAMoveWhoseDestinationIsAbsentUpdatesOnlyTheOrigin() = runTest {
    val database = InMemoryDatabaseQueryManager()
    // Only the origin exists; its e4 edge points at a key1 node that was never inserted.
    database.insertNodes(node(key0, previous = listOf(), next = listOf(moveE4)))
    database.deleteMove(key0, "e4", originDevice = TEST_DEVICE, deviceSeq = DeviceSeq(1L))
    assertTrue(database.getPosition(key0)!!.previousAndNextMoves.nextMoves.getValue("e4").isDeleted)
    assertNull(database.getPosition(key1))
  }

  @Test
  fun softDeletingOneOfSeveralMovesKeepsTheOthersLive() = runTest {
    val keyD4 = keyAfter("d4")
    val moveD4 = DataMove(key0, keyD4, "d4", isGood = true, holdStamp = null)
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      node(key0, previous = listOf(), next = listOf(moveE4, moveD4)),
      node(key1, previous = listOf(moveE4), next = listOf()),
      node(keyD4, previous = listOf(moveD4), next = listOf()),
    )
    database.deleteMove(key0, "e4", originDevice = TEST_DEVICE, deviceSeq = DeviceSeq(1L))
    // d4 stays live. Only the matching e4 is tombstoned, on both of its ends.
    val originMoves = database.getPosition(key0)!!.previousAndNextMoves.nextMoves
    assertFalse(originMoves.getValue("d4").isDeleted)
    assertTrue(originMoves.getValue("e4").isDeleted)
    assertTrue(
      database.getPosition(key1)!!.previousAndNextMoves.previousMoves.getValue("e4").isDeleted,
    )
  }

  @Test
  fun eraseAllClearsEverything() = runTest {
    val database = seededLine()
    database.eraseAll()
    assertTrue(drainAllNodes(database).isEmpty())
  }

  @Test
  fun lastUpdateIsNullWhenEmpty() = runTest {
    assertNull(InMemoryDatabaseQueryManager().getLastUpdate())
  }

  @Test
  fun lastUpdateIsTheLatestOfNodesAndMoves() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val moveStamp = Instant.fromEpochSeconds(500)
    val nodeStamp = Instant.fromEpochSeconds(200)
    val recentMove =
      DataMove(key0, key1, "e4", isGood = true, updatedAt = moveStamp, holdStamp = null)
    database.insertNodes(
      node(key0, previous = listOf(), next = listOf(recentMove), updatedAt = nodeStamp),
    )
    // The move is newer than its node, so it drives the aggregate.
    assertEquals(moveStamp, database.getLastUpdate())
  }

  @Test
  fun lastUpdateFallsBackToNodeStampWhenItIsLatest() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val nodeStamp = Instant.fromEpochSeconds(900)
    database.insertNodes(node(key0, previous = listOf(), next = listOf(), updatedAt = nodeStamp))
    assertEquals(nodeStamp, database.getLastUpdate())
  }

  private val now = Instant.fromEpochSeconds(1_000)
  private val dayStart = Instant.fromEpochSeconds(0)
  private val dayEnd = Instant.fromEpochSeconds(10_000)

  private val keyByName = mutableMapOf<String, PositionKey>()

  /** A real position for each [name], stable within one test and unused by every other. */
  private fun key(name: String): PositionKey = keyByName.getOrPut(name) { unused(1).single() }

  /** Builds a scheduling node with explicit projection columns and an isolated synthetic key. */
  private fun schedNode(
    keyName: String,
    phase: CardPhase,
    dueDate: Instant,
    hasGoodOutgoing: Boolean = true,
    depth: Int = 0,
    createdAt: Instant = Instant.fromEpochSeconds(0),
    lastReview: Instant? = null,
    firstReview: Instant? = null,
    isDeleted: Boolean = false,
  ): DataNode =
    DataNode(
      positionKey = key(keyName),
      previousAndNextMoves = PreviousAndNextMoves(),
      cardState =
        CardState(
          dueDate = dueDate,
          lastReview = lastReview,
          firstReview = firstReview,
          stability = 0.0,
          difficulty = 0.0,
          reps = 0,
          lapses = 0,
          phase = phase,
          step = 0,
        ),
      depth = depth,
      isDeleted = isDeleted,
      hasGoodOutgoing = hasGoodOutgoing,
      createdAt = createdAt,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  @Test
  fun nextDueReviewCard_picksSmallestDepthAmongDueGoodReviews() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      schedNode("deep", CardPhase.REVIEW, dueDate = Instant.fromEpochSeconds(100), depth = 5),
      schedNode("shallow", CardPhase.REVIEW, dueDate = Instant.fromEpochSeconds(200), depth = 1),
      // Not good: excluded even though shallowest and due.
      schedNode(
        "notgood",
        CardPhase.REVIEW,
        dueDate = Instant.fromEpochSeconds(50),
        depth = 0,
        hasGoodOutgoing = false,
      ),
      // Wrong phase.
      schedNode("new", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(50), depth = 0),
    )
    assertEquals(key("shallow"), database.nextDueReviewCard(dayEnd)?.positionKey)
  }

  @Test
  fun nextDueReviewCard_excludesDueDateEqualToDayEnd() = runTest {
    val database = InMemoryDatabaseQueryManager()
    // dueDate exactly at the exclusive bound belongs to the next day.
    database.insertNodes(schedNode("boundary", CardPhase.REVIEW, dueDate = dayEnd, depth = 0))
    assertNull(database.nextDueReviewCard(dayEnd))
  }

  @Test
  fun nextDueNewCard_ordersByDepthThenCreatedAt() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      schedNode(
        "d1late",
        CardPhase.NEW,
        dueDate = Instant.fromEpochSeconds(100),
        depth = 1,
        createdAt = Instant.fromEpochSeconds(500),
      ),
      schedNode(
        "d1early",
        CardPhase.NEW,
        dueDate = Instant.fromEpochSeconds(100),
        depth = 1,
        createdAt = Instant.fromEpochSeconds(300),
      ),
      schedNode(
        "d0",
        CardPhase.NEW,
        dueDate = Instant.fromEpochSeconds(100),
        depth = 0,
        createdAt = Instant.fromEpochSeconds(900),
      ),
    )
    // Shallowest wins regardless of createdAt.
    assertEquals(key("d0"), database.nextDueNewCard(dayEnd)?.positionKey)
    // Among the depth-1 ties, the earlier createdAt wins once d0 is removed.
    database.deletePosition(
      key("d0"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    assertEquals(key("d1early"), database.nextDueNewCard(dayEnd)?.positionKey)
  }

  @Test
  fun nextReadyLearningCard_includesDueEqualToNow() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(schedNode("atNow", CardPhase.LEARNING, dueDate = now))
    assertEquals(key("atNow"), database.nextReadyLearningCard(now)?.positionKey)
  }

  @Test
  fun nextReadyLearningCard_picksEarliestDueAndCoversRelearning() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      schedNode("late", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(900)),
      schedNode("early", CardPhase.RELEARNING, dueDate = Instant.fromEpochSeconds(100)),
      // Pending (due in the future) must not be picked as ready.
      schedNode("future", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(5_000)),
    )
    assertEquals(key("early"), database.nextReadyLearningCard(now)?.positionKey)
  }

  @Test
  fun nextPendingLearningCard_excludesDueEqualToNow() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      schedNode("atNow", CardPhase.LEARNING, dueDate = now),
      schedNode("future", CardPhase.RELEARNING, dueDate = Instant.fromEpochSeconds(2_000)),
    )
    // Strictly greater than now: the card due exactly at now is ready, not pending.
    assertEquals(key("future"), database.nextPendingLearningCard(now)?.positionKey)
  }

  @Test
  fun nextPendingLearningCard_isNullWhenAllReady() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(schedNode("ready", CardPhase.LEARNING, dueDate = now))
    assertNull(database.nextPendingLearningCard(now))
  }

  @Test
  fun getSchedulingCounts_countsAreDayBounded() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val inWindow = Instant.fromEpochSeconds(5_000)
    database.insertNodes(
      // introducedToday: firstReview in window; also trained today.
      schedNode(
        "introduced",
        CardPhase.REVIEW,
        dueDate = Instant.fromEpochSeconds(100),
        firstReview = inWindow,
        lastReview = inWindow,
        depth = 0,
      ),
      // trainedToday only: lastReview in window, firstReview before window.
      schedNode(
        "trainedOnly",
        CardPhase.REVIEW,
        dueDate = Instant.fromEpochSeconds(200),
        firstReview = Instant.fromEpochSeconds(-100),
        lastReview = inWindow,
        depth = 1,
      ),
      // firstReview at the exclusive upper bound: outside the window.
      schedNode(
        "atBoundary",
        CardPhase.REVIEW,
        dueDate = Instant.fromEpochSeconds(300),
        firstReview = dayEnd,
        lastReview = dayEnd,
        depth = 2,
      ),
      // due new, good.
      schedNode("dueNew", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(400), depth = 3),
      // in session.
      schedNode("learning", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(500), depth = 4),
    )
    val counts = database.getSchedulingCounts(dayStart, dayEnd)
    assertEquals(1, counts.introducedToday)
    assertEquals(2, counts.trainedToday)
    // dueReviews: introduced, trainedOnly, atBoundary all REVIEW and due before dayEnd.
    assertEquals(3, counts.dueReviews)
    assertEquals(1, counts.dueNew)
    assertEquals(1, counts.inSession)
    assertEquals(1, counts.carriedOverInSession)
  }

  @Test
  fun getSchedulingCounts_emptyStoreIsAllZero() = runTest {
    val counts = InMemoryDatabaseQueryManager().getSchedulingCounts(dayStart, dayEnd)
    assertEquals(SchedulingCounts(0, 0, 0, 0, 0, 0), counts)
  }

  @Test
  fun findEligibleAmong_returnsFirstEligibleKeyOrNull() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      // Not in the candidate set even though eligible.
      schedNode("other", CardPhase.LEARNING, dueDate = now),
      // In set, in session: eligible.
      schedNode("learning", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(9_999)),
      // In set, REVIEW due: eligible.
      schedNode("dueReview", CardPhase.REVIEW, dueDate = Instant.fromEpochSeconds(100)),
      // In set but not due and not in session: ineligible.
      schedNode("notDue", CardPhase.REVIEW, dueDate = dayEnd),
    )
    val candidates =
      listOf(key("learning"), key("dueReview"), key("notDue"))
    val result = database.findEligibleAmong(candidates, dayEnd)
    assertEquals(key("learning"), result?.positionKey)
    // Empty candidate set yields null.
    assertNull(database.findEligibleAmong(emptyList(), dayEnd))
    // None eligible yields null.
    assertNull(database.findEligibleAmong(listOf(key("notDue")), dayEnd))
  }

  /** Builds a node with the given outgoing edges; depth is irrelevant to the descendant count. */
  private fun countNode(key: PositionKey, previous: List<DataMove>, next: List<DataMove>) =
    DataNode(
      key,
      PreviousAndNextMoves(previous, next),
      CardStateFactory.new(),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  @Test
  fun pruneImpactOfUnknownKeyIsZero() = runTest {
    assertEquals(0, InMemoryDatabaseQueryManager().pruneImpact(key0).positions)
  }

  @Test
  fun pruneImpactLeafIsOne() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(countNode(key0, previous = listOf(), next = listOf()))
    // The root itself is counted even with no children.
    assertEquals(1, database.pruneImpact(key0).positions)
  }

  @Test
  fun pruneImpactSingleChildIsTwo() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      countNode(key0, previous = listOf(), next = listOf(moveE4)),
      countNode(key1, previous = listOf(moveE4), next = listOf()),
    )
    assertEquals(2, database.pruneImpact(key0).positions)
  }

  @Test
  fun pruneImpactLinearChainCountsEveryNode() = runTest {
    assertEquals(3, seededLine().pruneImpact(key0).positions)
    assertEquals(2, seededLine().pruneImpact(key1).positions)
    assertEquals(1, seededLine().pruneImpact(key2).positions)
  }

  @Test
  fun pruneImpactStopsAtConvergentNode() = runTest {
    // key0 -e4-> key1 -e5-> key2, plus a second parent posB -d4-> key2. Deleting key0's subtree
    // would keep key2 (reachable through posB), so it is not counted.
    val posB = keyAfter("d4")
    val d4 = DataMove(posB, key2, "d4", isGood = true, holdStamp = null)
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      countNode(key0, previous = listOf(), next = listOf(moveE4)),
      countNode(key1, previous = listOf(moveE4), next = listOf(moveE5)),
      countNode(key2, previous = listOf(moveE5, d4), next = listOf()),
      countNode(posB, previous = listOf(), next = listOf(d4)),
    )
    // key0 and key1 are counted; key2 is convergent and excluded.
    assertEquals(2, database.pruneImpact(key0).positions)
  }

  /** A card reviewed once, so its position carries review history. */
  private val reviewedCard =
    CardStateFactory.new().copy(lastReview = Instant.fromEpochSeconds(1_000))

  /** Line key0 -e4-> key1 -e5-> key2 where only the positions in [reviewed] have review history. */
  private suspend fun lineReviewedAt(
    reviewed: Set<PositionKey> = emptySet(),
  ): InMemoryDatabaseQueryManager {
    fun card(key: PositionKey) = if (key in reviewed) reviewedCard else CardStateFactory.new()
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      DataNode(
        key0,
        PreviousAndNextMoves(listOf(), listOf(moveE4)),
        card(key0),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        key1,
        PreviousAndNextMoves(listOf(moveE4), listOf(moveE5)),
        card(key1),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        key2,
        PreviousAndNextMoves(listOf(moveE5), listOf()),
        card(key2),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    return database
  }

  @Test
  fun pruneImpactOfUnknownKeyIsNone() = runTest {
    assertEquals(PruneImpact.NONE, InMemoryDatabaseQueryManager().pruneImpact(key0))
  }

  @Test
  fun pruneImpactWithNoReviewedPositionHasZeroReviewed() = runTest {
    assertEquals(
      PruneImpact(positions = 3, reviewedPositions = 0),
      lineReviewedAt().pruneImpact(key0),
    )
  }

  @Test
  fun pruneImpactCountsASingleReviewedDescendant() = runTest {
    assertEquals(
      PruneImpact(positions = 3, reviewedPositions = 1),
      lineReviewedAt(setOf(key2)).pruneImpact(key0),
    )
  }

  @Test
  fun pruneImpactCountsTheReviewedRoot() = runTest {
    assertEquals(
      PruneImpact(positions = 2, reviewedPositions = 1),
      lineReviewedAt(setOf(key1)).pruneImpact(key1),
    )
  }

  @Test
  fun pruneImpactCountsEveryReviewedPosition() = runTest {
    val database = lineReviewedAt(setOf(key0, key1, key2))
    assertEquals(PruneImpact(positions = 3, reviewedPositions = 3), database.pruneImpact(key0))
  }

  @Test
  fun pruneImpactIgnoresReviewedPositionsAboveTheRoot() = runTest {
    assertEquals(
      PruneImpact(positions = 1, reviewedPositions = 0),
      lineReviewedAt(setOf(key0, key1)).pruneImpact(key2),
    )
  }

  @Test
  fun pruneImpactIgnoresAReviewedConvergentPosition() = runTest {
    // key2 is reachable through posB as well, so a delete from key0 keeps it and its history.
    val posB = keyAfter("d4")
    val d4 = DataMove(posB, key2, "d4", isGood = true, holdStamp = null)
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      countNode(key0, previous = listOf(), next = listOf(moveE4)),
      countNode(key1, previous = listOf(moveE4), next = listOf(moveE5)),
      DataNode(
        key2,
        PreviousAndNextMoves(listOf(moveE5, d4), listOf()),
        reviewedCard,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      countNode(posB, previous = listOf(), next = listOf(d4)),
    )
    assertEquals(PruneImpact(positions = 2, reviewedPositions = 0), database.pruneImpact(key0))
  }

  @Test
  fun pruneImpactReviewedCountCoversOnlyPositionsWithinTheCap() = runTest {
    // Only key2 is reviewed: a cap of 2 stops before it, a cap of 3 reaches it.
    val database = lineReviewedAt(setOf(key2))
    assertEquals(
      PruneImpact(positions = 2, reviewedPositions = 0),
      database.pruneImpact(key0, cap = 2),
    )
    assertEquals(
      PruneImpact(positions = 3, reviewedPositions = 1),
      database.pruneImpact(key0, cap = 3),
    )
  }

  /** Drains the whole store one page of [limit] at a time, returning the visited keys in order. */
  private suspend fun DatabaseQueryManager.pageAllKeys(limit: Int): List<PositionKey> {
    val visited = mutableListOf<PositionKey>()
    var cursor: PositionKey? = null
    while (true) {
      val page = getNodesPage(cursor, limit)
      visited += page.nodes.map { it.positionKey }
      cursor = page.nextCursor ?: break
    }
    return visited
  }

  /** Inserts [count] synthetic nodes, returns their keys in storage order. */
  private suspend fun InMemoryDatabaseQueryManager.seedPageable(count: Int): List<PositionKey> {
    val keys = (0 until count).map { key("page${it.toString().padStart(3, '0')}") }
    insertNodes(*keys.map { countNode(it, previous = listOf(), next = listOf()) }.toTypedArray())
    return keys.sortedWith(PositionKeyCodec.ORDER)
  }

  @Test
  fun getNodesPage_pagingTheWholeStoreVisitsEveryNodeExactlyOnce() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val expected = database.seedPageable(7)
    // A page size that does not divide the store size exercises a non-empty final page.
    val visited = database.pageAllKeys(limit = 3)
    assertEquals(expected, visited)
    assertEquals(7, visited.toSet().size)
  }

  @Test
  fun getNodesPage_lastPageHasNullNextCursor() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.seedPageable(2)
    val first = database.getNodesPage(cursor = null, limit = 2)
    // A full page that exactly drains the store still advertises a cursor; the follow-up page is
    // empty and terminates with a null cursor.
    assertEquals(2, first.nodes.size)
    assertEquals(
      database.getPosition(first.nodes.last().positionKey)!!.positionKey,
      first.nextCursor,
    )
    val second = database.getNodesPage(cursor = first.nextCursor, limit = 2)
    assertTrue(second.nodes.isEmpty())
    assertNull(second.nextCursor)
  }

  @Test
  fun getNodesPage_limitLargerThanStoreReturnsEverythingWithNullCursor() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val expected = database.seedPageable(3)
    val page = database.getNodesPage(cursor = null, limit = 100)
    assertEquals(expected, page.nodes.map { it.positionKey })
    // A partial page (fewer than limit rows) is the last page, so the cursor is null.
    assertNull(page.nextCursor)
  }

  @Test
  fun getNodesPage_storeSizeExactMultipleOfLimitTerminatesOnEmptyPage() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val expected = database.seedPageable(6)
    // Six rows in pages of two: three full pages then an empty terminating page.
    val visited = database.pageAllKeys(limit = 2)
    assertEquals(expected, visited)
  }

  @Test
  fun getNodesPage_emptyStoreReturnsEmptyPageWithNullCursor() = runTest {
    val page = InMemoryDatabaseQueryManager().getNodesPage(cursor = null, limit = 5)
    assertTrue(page.nodes.isEmpty())
    assertNull(page.nextCursor)
  }

  @Test
  fun getNodesPage_carriesEdgesLikeASingleRead() = runTest {
    val database = seededLine()
    val byKey = database.pageAll(limit = 1).associateBy { it.positionKey }
    // The page read reconstructs the same node set and edges as a single point read would.
    assertEquals(setOf("e4"), byKey.getValue(key0).previousAndNextMoves.nextMoves.keys)
    assertEquals(setOf("e4"), byKey.getValue(key1).previousAndNextMoves.previousMoves.keys)
    assertEquals(setOf("e5"), byKey.getValue(key1).previousAndNextMoves.nextMoves.keys)
  }

  @Test
  fun getNodesPage_excludesSoftDeletedRows() = runTest {
    val database = seededLine()
    database.deletePosition(key1, originDevice = TEST_DEVICE, deviceSeq = DeviceSeq(1L))
    val keys = database.pageAllKeys(limit = 1)
    assertEquals(2, keys.size)
    assertTrue(key1 !in keys)
  }

  @Test
  fun getNodesPage_rejectsNonPositiveLimit() = runTest {
    val database = InMemoryDatabaseQueryManager()
    assertFailsWith<IllegalArgumentException> { database.getNodesPage(cursor = null, limit = 0) }
    assertFailsWith<IllegalArgumentException> { database.getNodesPage(cursor = null, limit = -1) }
  }

  /** Drains the whole store one page of [limit] at a time, returning the visited nodes in order. */
  private suspend fun DatabaseQueryManager.pageAll(limit: Int): List<DataNode> {
    val visited = mutableListOf<DataNode>()
    var cursor: PositionKey? = null
    while (true) {
      val page = getNodesPage(cursor, limit)
      visited += page.nodes
      cursor = page.nextCursor ?: break
    }
    return visited
  }

  @Test
  fun pruneImpactIsCappedAtTheRequestedBound() = runTest {
    // A linear chain of 10 nodes: key_0 -> key_1 -> ... -> key_9.
    val keys = (0 until 10).map { key("chain$it x K") }
    val moves =
      (0 until 9).map { DataMove(keys[it], keys[it + 1], "m$it", isGood = true, holdStamp = null) }
    val database = InMemoryDatabaseQueryManager()
    val nodes = keys.mapIndexed { index, key ->
      val incoming = if (index == 0) emptyList() else listOf(moves[index - 1])
      val outgoing = if (index == 9) emptyList() else listOf(moves[index])
      countNode(key, previous = incoming, next = outgoing)
    }
    database.insertNodes(*nodes.toTypedArray())
    val root = keys[0]
    // The chain has 10 nodes, so any cap below 10 binds and returns exactly the cap. Just below, at
    // and just above an arbitrary cap of 5 all return that cap.
    assertEquals(4, database.pruneImpact(root, cap = 4).positions)
    assertEquals(5, database.pruneImpact(root, cap = 5).positions)
    assertEquals(6, database.pruneImpact(root, cap = 6).positions)
    // The whole chain when the cap is generous.
    assertEquals(10, database.pruneImpact(root, cap = 100).positions)
    // Zero (and negative) cap counts nothing.
    assertEquals(0, database.pruneImpact(root, cap = 0).positions)
  }

  @Test
  fun softDeletingAPositionBumpsUpdatedAt() = runTest {
    val database = seededLine()
    // Strictly later than the fixture's default now, so it is the provable new maximum.
    val stamp = proj.memorchess.axl.core.date.DateUtil.now() + kotlin.time.Duration.parse("P365D")
    database.deletePosition(key1, DeviceId("device-a"), DeviceSeq(5L), stamp)
    assertEquals(stamp, database.getLastUpdate())
  }

  @Test
  fun softDeletingAMoveStampsOriginDeviceAndDeviceSeqOnTheSurvivingEndpoint() = runTest {
    val database = seededLine()
    val stamp = Instant.fromEpochSeconds(999_999)
    database.deleteMove(key1, "e5", DeviceId("device-a"), DeviceSeq(5L), stamp)
    val tombstone = database.getPosition(key1)!!.previousAndNextMoves.nextMoves.getValue("e5")
    assertTrue(tombstone.isDeleted)
    assertEquals(DeviceId("device-a"), tombstone.holdStamp?.originDevice)
    assertEquals(DeviceSeq(5L), tombstone.holdStamp?.deviceSeq)
    assertEquals(stamp, tombstone.updatedAt)
  }

  @Test
  fun markDirtyThenGetOutboxReturnsTheKey() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val key = DirtyKey.NodeKey(key1)
    database.markDirty(key, DeviceSeq(1L))
    assertEquals(listOf(OutboxEntry(key, DeviceSeq(1L))), database.getOutbox())
  }

  @Test
  fun markingTheSameKeyDirtyTwiceCollapsesToOneOutboxEntry() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val key = DirtyKey.NodeKey(key1)
    database.markDirty(key, DeviceSeq(1L))
    database.markDirty(key, DeviceSeq(2L))
    assertEquals(listOf(OutboxEntry(key, DeviceSeq(2L))), database.getOutbox())
  }

  @Test
  fun markingTheSameKeyWithALowerSequenceDoesNotRegressTheStoredOne() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val key = DirtyKey.NodeKey(key1)
    database.markDirty(key, DeviceSeq(5L))
    database.markDirty(key, DeviceSeq(1L))
    assertEquals(listOf(OutboxEntry(key, DeviceSeq(5L))), database.getOutbox())
  }

  @Test
  fun clearDirtyRemovesExactlyTheClearedKeys() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val kept = DirtyKey.NodeKey(key1)
    val cleared = DirtyKey.NodeKey(key2)
    database.markDirty(kept, DeviceSeq(1L))
    database.markDirty(cleared, DeviceSeq(1L))
    database.clearDirty(listOf(OutboxEntry(cleared, DeviceSeq(1L))))
    assertEquals(listOf(OutboxEntry(kept, DeviceSeq(1L))), database.getOutbox())
  }

  @Test
  fun clearDirtySurvivesAMarkThatLandsAfterTheEntryWasRead() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val key = DirtyKey.NodeKey(key1)
    database.markDirty(key, DeviceSeq(1L))
    val read = database.getOutbox()
    // A fresh write bumps the key to seq 2 in the gap between reading the outbox and clearing it.
    database.markDirty(key, DeviceSeq(2L))
    database.clearDirty(read)
    // The clear named seq 1, but the stored entry has since moved to seq 2: it must survive.
    assertEquals(listOf(OutboxEntry(key, DeviceSeq(2L))), database.getOutbox())
  }

  @Test
  fun getOutboxOrdersEntriesByAscendingDeviceSeq() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val first = DirtyKey.NodeKey(key0)
    val second = DirtyKey.NodeKey(key1)
    database.markDirty(second, DeviceSeq(9L))
    database.markDirty(first, DeviceSeq(3L))
    assertEquals(
      listOf(OutboxEntry(first, DeviceSeq(3L)), OutboxEntry(second, DeviceSeq(9L))),
      database.getOutbox(),
    )
  }

  @Test
  fun outboxAcceptsAllFiveKeyKinds() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val node = DirtyKey.NodeKey(key0)
    val edge = DirtyKey.EdgeKey(key0, key1)
    val setting = DirtyKey.SettingKey("appTheme")
    val repertoire = DirtyKey.RepertoireKey("italian-game")
    val tag = DirtyKey.TagKey(key0, key1, "italian-game")
    database.markDirty(node, DeviceSeq(1L))
    database.markDirty(edge, DeviceSeq(1L))
    database.markDirty(setting, DeviceSeq(1L))
    database.markDirty(repertoire, DeviceSeq(1L))
    database.markDirty(tag, DeviceSeq(1L))
    assertEquals(
      setOf(node, edge, setting, repertoire, tag),
      database.getOutbox().map { it.key }.toSet(),
    )
  }

  @Test
  fun insertRepertoireQueuesItsOwnRepertoireKey() = runTest {
    val database = InMemoryDatabaseQueryManager()

    database.insertRepertoire(
      DataRepertoire(
        id = "italian-game",
        name = "Italian Game",
        color = null,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    assertEquals(
      setOf(DirtyKey.RepertoireKey("italian-game")),
      database.getOutbox().map { it.key }.toSet(),
    )
  }

  @Test
  fun insertTagQueuesItsOwnTagKey() = runTest {
    val database = InMemoryDatabaseQueryManager()

    database.insertTag(
      DataEdgeRepertoireTag(
        key0,
        key1,
        repertoireId = "italian-game",
        move = "e4",
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    assertEquals(
      setOf(DirtyKey.TagKey(key0, key1, "italian-game")),
      database.getOutbox().map { it.key }.toSet(),
    )
  }

  @Test
  fun softDeletingAPositionCascadesTheTombstoneToIncidentMovesOnBothEnds() = runTest {
    val database = seededLine()
    val stamp = Instant.fromEpochSeconds(1_234)
    database.deletePosition(key1, DeviceId("device-a"), DeviceSeq(5L), stamp)
    // key1's own outgoing e5 and the surviving neighbours' copies of both incident edges are
    // tombstoned, exactly like Room's softDeleteNode + softDeleteMoveFrom + softDeleteMoveTo.
    assertTrue(database.getPosition(key0)!!.previousAndNextMoves.nextMoves.getValue("e4").isDeleted)
    assertTrue(
      database.getPosition(key2)!!.previousAndNextMoves.previousMoves.getValue("e5").isDeleted,
    )
  }

  @Test
  fun deletingMoveThroughTreeStorePersistDoesNotClobberTheTombstoneWrittenByDeleteMove() = runTest {
    // A tombstone must survive a node persist made from a cache that no longer has the edge.
    val database = seededLine()
    database.deleteMove(
      key1,
      "e5",
      DeviceId("device-a"),
      DeviceSeq(1L),
      Instant.fromEpochSeconds(1),
    )
    // Simulate TreeStore.deleteMove's follow up persistNode(from): the cache no longer has the
    // removed edge, so the re-inserted node's nextMoves is empty.
    database.insertNodes(node(key1, previous = listOf(moveE4), next = listOf()))
    val tombstone = database.getPosition(key1)!!.previousAndNextMoves.nextMoves.getValue("e5")
    assertTrue(tombstone.isDeleted)
  }

  @Test
  fun reAddingASoftDeletedMoveRevivesItAsLive() = runTest {
    val database = seededLine()
    database.deleteMove(
      key1,
      "e5",
      DeviceId("device-a"),
      DeviceSeq(1L),
      Instant.fromEpochSeconds(1),
    )

    database.insertNodes(
      node(key1, previous = listOf(moveE4), next = listOf(moveE5)),
      node(key2, previous = listOf(moveE5), next = listOf()),
    )

    assertTrue(
      !database.getPosition(key1)!!.previousAndNextMoves.nextMoves.getValue("e5").isDeleted,
    )
  }

  @Test
  fun insertRepertoireThenGetRepertoireReturnsIt() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val repertoire =
      DataRepertoire(
        id = "italian-game",
        name = "Italian Game",
        color = null,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    database.insertRepertoire(repertoire)

    assertEquals(repertoire, database.getRepertoire("italian-game"))
  }

  @Test
  fun insertTagThenGetTagsReturnsTheLiveTagDeletedTagsExcluded() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val origin = key0
    val destination = key1
    val live =
      DataEdgeRepertoireTag(
        origin,
        destination,
        repertoireId = "italian-game",
        move = "e4",
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    val deleted =
      DataEdgeRepertoireTag(
        origin,
        destination,
        repertoireId = "ruy-lopez",
        move = "e4",
        isDeleted = true,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )

    database.insertTag(live)
    database.insertTag(deleted)

    assertEquals(listOf(live), database.getTags(origin, destination))
  }

  @Test
  fun edgesTaggedWithJoinsTheTagOntoItsMoveForItsSan() = runTest {
    val database = seededLine()
    database.insertTag(
      DataEdgeRepertoireTag(
        key0,
        key1,
        repertoireId = "italian-game",
        move = "e4",
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    val edges = database.edgesTaggedWith("italian-game")

    assertEquals(listOf(TaggedEdge(key0, key1, "e4")), edges)
  }

  @Test
  fun edgesTaggedWithExcludesADeletedTagOrADeletedMove() = runTest {
    val database = seededLine()
    database.insertTag(
      DataEdgeRepertoireTag(
        key0,
        key1,
        repertoireId = "deleted-tag",
        move = "e4",
        isDeleted = true,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    database.deleteMove(
      key1,
      "e5",
      DeviceId("device-a"),
      DeviceSeq(1L),
      Instant.fromEpochSeconds(1),
    )
    database.insertTag(
      DataEdgeRepertoireTag(
        key1,
        key2,
        repertoireId = "deleted-move",
        move = "e4",
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    assertEquals(emptyList(), database.edgesTaggedWith("deleted-tag"))
    assertEquals(emptyList(), database.edgesTaggedWith("deleted-move"))
  }

  @Test
  fun edgesTaggedWithReturnsEmptyForAnUnknownRepertoire() = runTest {
    val database = seededLine()

    assertEquals(emptyList(), database.edgesTaggedWith("never-tagged"))
  }

  @Test
  fun edgesTaggedWithExcludesATagWhoseOriginNodeDoesNotExist() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertTag(
      DataEdgeRepertoireTag(
        key0,
        key1,
        repertoireId = "italian-game",
        move = "e4",
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    assertEquals(emptyList(), database.edgesTaggedWith("italian-game"))
  }

  @Test
  fun replaceTrainableRepertoiresOverwritesThePreviousMembershipSet() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val position = key0
    // TreeStore never writes a trainable row for a position it cannot resolve, so this seam's own
    // "position is live" backstop assumes the position exists.
    database.insertNodes(
      DataNode(
        position,
        PreviousAndNextMoves(),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    database.replaceTrainableRepertoires(
      position,
      setOf("italian-game", "ruy-lopez"),
      lastReview = null,
    )
    database.replaceTrainableRepertoires(position, setOf("ruy-lopez"), lastReview = null)
    val snapshots = database.getRepertoireMasterySnapshots(listOf("italian-game", "ruy-lopez"))

    assertEquals(RepertoireMasterySnapshot(0, 0, null), snapshots.getValue("italian-game"))
    assertEquals(RepertoireMasterySnapshot(0, 1, null), snapshots.getValue("ruy-lopez"))
  }

  @Test
  fun getRepertoireMasterySnapshotsCountsSolidPositionsAndTracksTheLatestReview() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val solidPosition = key0
    val newPosition = key1
    val reviewedAt = Instant.fromEpochSeconds(2_000)
    database.insertNodes(
      DataNode(
        solidPosition,
        PreviousAndNextMoves(),
        CardStateFactory.new().copy(phase = CardPhase.REVIEW, lastReview = reviewedAt),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        newPosition,
        PreviousAndNextMoves(),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    database.replaceTrainableRepertoires(solidPosition, setOf("italian-game"), reviewedAt)
    database.replaceTrainableRepertoires(newPosition, setOf("italian-game"), lastReview = null)

    val snapshot =
      database.getRepertoireMasterySnapshots(listOf("italian-game")).getValue("italian-game")

    assertEquals(
      RepertoireMasterySnapshot(solidCount = 1, totalCount = 2, lastReview = reviewedAt),
      snapshot,
    )
  }

  @Test
  fun getRepertoireMasterySnapshotsReturnsAZeroSnapshotForARepertoireWithNoTrainablePosition() =
    runTest {
      val database = InMemoryDatabaseQueryManager()

      val snapshots = database.getRepertoireMasterySnapshots(listOf("empty-repertoire"))

      assertEquals(RepertoireMasterySnapshot(0, 0, null), snapshots.getValue("empty-repertoire"))
    }

  @Test
  fun getRepertoireMasterySnapshotsExcludesATrainableRowWhoseOwnPositionWasDeleted() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val position = key0
    val reviewedAt = Instant.fromEpochSeconds(2_000)
    database.insertNodes(
      DataNode(
        position,
        PreviousAndNextMoves(),
        CardStateFactory.new().copy(phase = CardPhase.REVIEW, lastReview = reviewedAt),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    database.replaceTrainableRepertoires(position, setOf("italian-game"), reviewedAt)

    database.deletePosition(position, DeviceId("device-a"), DeviceSeq(1L), DateUtil.now())

    val snapshot =
      database.getRepertoireMasterySnapshots(listOf("italian-game")).getValue("italian-game")
    assertEquals(RepertoireMasterySnapshot(0, 0, null), snapshot)
  }

  @Test
  fun nextDueNewCardExcludesACardOutsideTheGivenRepertoire() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val taggedPosition = key("posA b K")
    database.insertNodes(
      schedNode("posA b K", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100)),
      schedNode("posB w K", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100)),
    )
    database.replaceTrainableRepertoires(taggedPosition, setOf("italian-game"), null)

    val result = database.nextDueNewCard(dayEnd, repertoireId = "italian-game")

    assertEquals(taggedPosition, result?.positionKey)
  }

  @Test
  fun nextDueNewCardWithANullRepertoireIdReproducesTheUnscopedResult() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      schedNode("posA b K", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100)),
    )

    assertEquals(
      database.nextDueNewCard(dayEnd),
      database.nextDueNewCard(dayEnd, repertoireId = null),
    )
  }

  @Test
  fun getScopedCountsReportsOnlyTheGivenRepertoiresDueAndInSessionCards() = runTest {
    val database = InMemoryDatabaseQueryManager()
    val taggedPosition = key("posA b K")
    database.insertNodes(
      schedNode("posA b K", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100)),
      schedNode("posB w K", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100)),
    )
    database.replaceTrainableRepertoires(taggedPosition, setOf("italian-game"), null)

    val counts = database.getScopedCounts(dayStart, dayEnd, "italian-game")

    assertEquals(
      ScopedSchedulingCounts(dueReviews = 0, dueNew = 1, inSession = 0, carriedOverInSession = 0),
      counts,
    )
  }

  private val today = Instant.fromEpochSeconds(5_000)
  private val todayEnd = Instant.fromEpochSeconds(15_000)

  private fun learningCardsAroundToday(): Array<DataNode> =
    arrayOf(
      schedNode(
        "before",
        CardPhase.LEARNING,
        dueDate = Instant.fromEpochSeconds(100),
        lastReview = Instant.fromEpochSeconds(4_999),
      ),
      schedNode(
        "atStart",
        CardPhase.RELEARNING,
        dueDate = Instant.fromEpochSeconds(200),
        lastReview = today,
      ),
      schedNode("never", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(50)),
    )

  @Test
  fun nextReadyLearningCard_withoutLastReviewedSinceReturnsEveryCard() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(*learningCardsAroundToday())

    assertEquals(key("never"), database.nextReadyLearningCard(now)?.positionKey)
  }

  @Test
  fun nextReadyLearningCard_lastReviewedSinceKeepsOnlyCardsReviewedAtOrAfterIt() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(*learningCardsAroundToday())

    assertEquals(
      key("atStart"),
      database.nextReadyLearningCard(now, lastReviewedSince = today)?.positionKey,
    )
    assertNull(database.nextReadyLearningCard(now, lastReviewedSince = today + 1.seconds))
  }

  @Test
  fun nextPendingLearningCard_lastReviewedSinceKeepsOnlyCardsReviewedAtOrAfterIt() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(
      schedNode(
        "before",
        CardPhase.LEARNING,
        dueDate = Instant.fromEpochSeconds(2_000),
        lastReview = Instant.fromEpochSeconds(4_999),
      ),
      schedNode(
        "atStart",
        CardPhase.RELEARNING,
        dueDate = Instant.fromEpochSeconds(3_000),
        lastReview = today,
      ),
      schedNode("never", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(1_500)),
    )

    assertEquals(key("never"), database.nextPendingLearningCard(now)?.positionKey)
    assertEquals(
      key("atStart"),
      database.nextPendingLearningCard(now, lastReviewedSince = today)?.positionKey,
    )
    assertNull(database.nextPendingLearningCard(now, lastReviewedSince = today + 1.seconds))
  }

  @Test
  fun getSchedulingCounts_carriedOverInSessionCountsOnlyLearningCardsReviewedBeforeTheDay() =
    runTest {
      val database = InMemoryDatabaseQueryManager()
      database.insertNodes(
        *learningCardsAroundToday(),
        schedNode(
          "review",
          CardPhase.REVIEW,
          dueDate = Instant.fromEpochSeconds(100),
          lastReview = Instant.fromEpochSeconds(1),
        ),
        schedNode(
          "untrainable",
          CardPhase.LEARNING,
          dueDate = Instant.fromEpochSeconds(100),
          hasGoodOutgoing = false,
          lastReview = Instant.fromEpochSeconds(1),
        ),
        schedNode(
          "deleted",
          CardPhase.LEARNING,
          dueDate = Instant.fromEpochSeconds(100),
          lastReview = Instant.fromEpochSeconds(1),
          isDeleted = true,
        ),
      )

      val counts = database.getSchedulingCounts(today, todayEnd)

      assertEquals(3, counts.inSession)
      assertEquals(2, counts.carriedOverInSession)
    }

  @Test
  fun getScopedCounts_carriedOverInSessionIsLimitedToTheRepertoire() = runTest {
    val database = InMemoryDatabaseQueryManager()
    database.insertNodes(*learningCardsAroundToday())
    database.replaceTrainableRepertoires(key("before"), setOf("italian-game"), null)
    database.replaceTrainableRepertoires(key("atStart"), setOf("italian-game"), null)

    assertEquals(
      ScopedSchedulingCounts(dueReviews = 0, dueNew = 0, inSession = 2, carriedOverInSession = 1),
      database.getScopedCounts(today, todayEnd, "italian-game"),
    )
  }
}
