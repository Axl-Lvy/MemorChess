package proj.memorchess.axl.core.data

import androidx.room.Room
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import java.io.File
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.SyncJobStore
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestSettings

/** Room-backed coverage of the bounded scheduling queries, matching the in-memory reference. */
class TestRoomSchedulingQueries {

  private val database: CustomDatabase = freshDatabase()
  private val manager: DatabaseQueryManager = NonJsLocalDatabaseQueryManager(database)

  private val now = Instant.fromEpochSeconds(1_000)
  private val dayStart = Instant.fromEpochSeconds(0)
  private val dayEnd = Instant.fromEpochSeconds(10_000)

  private fun freshDatabase(): CustomDatabase {
    val dbFile = File(System.getProperty("java.io.tmpdir"), "room_sched_${UUID.randomUUID()}.db")
    return getRoomDatabase(
      Room.databaseBuilder<CustomDatabase>(name = dbFile.absolutePath),
      SyncJobStore(TestSettings()),
    )
  }

  @AfterTest
  fun tearDown() {
    database.close()
  }

  private suspend fun insert(
    keyName: String,
    phase: CardPhase,
    dueDate: Instant,
    hasGoodOutgoing: Boolean = true,
    depth: Int = 0,
    createdAt: Instant = Instant.fromEpochSeconds(0),
    lastReview: Instant? = null,
    firstReview: Instant? = null,
    isDeleted: Boolean = false,
  ) {
    // The persistence layer derives hasGoodOutgoing from the node's own next moves, so a node that
    // must be trainable needs a real good outgoing move rather than a hand set flag.
    val nextMoves =
      if (hasGoodOutgoing) {
        listOf(
          DataMove(
            origin = PositionKey(keyName),
            destination = PositionKey("$keyName-child"),
            move = "e4",
            isGood = true,
            holdStamp = null,
          ),
        )
      } else {
        emptyList()
      }
    manager.insertNodes(
      DataNode(
        positionKey = PositionKey(keyName),
        previousAndNextMoves = PreviousAndNextMoves(emptyList(), nextMoves),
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
      ),
    )
  }

  @Test
  fun nextDueReviewCard_picksSmallestDepthAmongDueGoodReviews() = runTest {
    insert("deep", CardPhase.REVIEW, dueDate = Instant.fromEpochSeconds(100), depth = 5)
    insert("shallow", CardPhase.REVIEW, dueDate = Instant.fromEpochSeconds(200), depth = 1)
    insert(
      "notgood",
      CardPhase.REVIEW,
      dueDate = Instant.fromEpochSeconds(50),
      depth = 0,
      hasGoodOutgoing = false,
    )
    insert("new", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(50), depth = 0)
    manager.nextDueReviewCard(dayEnd)?.positionKey shouldBe PositionKey("shallow")
  }

  @Test
  fun nextDueReviewCard_excludesDueDateEqualToDayEnd() = runTest {
    insert("boundary", CardPhase.REVIEW, dueDate = dayEnd, depth = 0)
    manager.nextDueReviewCard(dayEnd) shouldBe null
  }

  @Test
  fun nextDueNewCard_ordersByDepthThenCreatedAt() = runTest {
    insert(
      "d1late",
      CardPhase.NEW,
      dueDate = Instant.fromEpochSeconds(100),
      depth = 1,
      createdAt = Instant.fromEpochSeconds(500),
    )
    insert(
      "d1early",
      CardPhase.NEW,
      dueDate = Instant.fromEpochSeconds(100),
      depth = 1,
      createdAt = Instant.fromEpochSeconds(300),
    )
    insert(
      "d0",
      CardPhase.NEW,
      dueDate = Instant.fromEpochSeconds(100),
      depth = 0,
      createdAt = Instant.fromEpochSeconds(900),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe PositionKey("d0")
    manager.deletePosition(
      PositionKey("d0"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe PositionKey("d1early")
  }

  @Test
  fun nextDueNewCard_ordersZeroOneAndALargeDepthAscending_sentinelDepthSortsLast() = runTest {
    insert(
      "depth0",
      CardPhase.NEW,
      dueDate = Instant.fromEpochSeconds(100),
      depth = 0,
      createdAt = Instant.fromEpochSeconds(100),
    )
    insert(
      "depth1",
      CardPhase.NEW,
      dueDate = Instant.fromEpochSeconds(100),
      depth = 1,
      createdAt = Instant.fromEpochSeconds(100),
    )
    insert(
      "depthLarge",
      CardPhase.NEW,
      dueDate = Instant.fromEpochSeconds(100),
      depth = 1_000_000,
      createdAt = Instant.fromEpochSeconds(100),
    )
    // Depth uses the real default, and createdAt is earliest, so the sentinel must win on depth.
    manager.insertNodes(
      DataNode(
        positionKey = PositionKey("depthOmitted"),
        previousAndNextMoves =
          PreviousAndNextMoves(
            emptyList(),
            listOf(
              DataMove(
                origin = PositionKey("depthOmitted"),
                destination = PositionKey("depthOmitted-child"),
                move = "e4",
                isGood = true,
                holdStamp = null,
              ),
            ),
          ),
        cardState =
          CardState(
            dueDate = Instant.fromEpochSeconds(100),
            lastReview = null,
            firstReview = null,
            stability = 0.0,
            difficulty = 0.0,
            reps = 0,
            lapses = 0,
          ),
        hasGoodOutgoing = true,
        createdAt = Instant.fromEpochSeconds(50),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe PositionKey("depth0")
    manager.deletePosition(
      PositionKey("depth0"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe PositionKey("depth1")
    manager.deletePosition(
      PositionKey("depth1"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe PositionKey("depthLarge")
    manager.deletePosition(
      PositionKey("depthLarge"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe PositionKey("depthOmitted")
  }

  @Test
  fun nextReadyLearningCard_includesDueEqualToNow() = runTest {
    insert("atNow", CardPhase.LEARNING, dueDate = now)
    manager.nextReadyLearningCard(now)?.positionKey shouldBe PositionKey("atNow")
  }

  @Test
  fun nextReadyLearningCard_picksEarliestDueAndCoversRelearning() = runTest {
    insert("late", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(900))
    insert("early", CardPhase.RELEARNING, dueDate = Instant.fromEpochSeconds(100))
    insert("future", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(5_000))
    manager.nextReadyLearningCard(now)?.positionKey shouldBe PositionKey("early")
  }

  @Test
  fun nextPendingLearningCard_excludesDueEqualToNow() = runTest {
    insert("atNow", CardPhase.LEARNING, dueDate = now)
    insert("future", CardPhase.RELEARNING, dueDate = Instant.fromEpochSeconds(2_000))
    manager.nextPendingLearningCard(now)?.positionKey shouldBe PositionKey("future")
  }

  @Test
  fun nextPendingLearningCard_isNullWhenAllReady() = runTest {
    insert("ready", CardPhase.LEARNING, dueDate = now)
    manager.nextPendingLearningCard(now) shouldBe null
  }

  @Test
  fun getSchedulingCounts_countsAreDayBounded() = runTest {
    val inWindow = Instant.fromEpochSeconds(5_000)
    insert(
      "introduced",
      CardPhase.REVIEW,
      dueDate = Instant.fromEpochSeconds(100),
      firstReview = inWindow,
      lastReview = inWindow,
      depth = 0,
    )
    insert(
      "trainedOnly",
      CardPhase.REVIEW,
      dueDate = Instant.fromEpochSeconds(200),
      firstReview = Instant.fromEpochSeconds(-100),
      lastReview = inWindow,
      depth = 1,
    )
    insert(
      "atBoundary",
      CardPhase.REVIEW,
      dueDate = Instant.fromEpochSeconds(300),
      firstReview = dayEnd,
      lastReview = dayEnd,
      depth = 2,
    )
    insert("dueNew", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(400), depth = 3)
    insert("learning", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(500), depth = 4)
    manager.getSchedulingCounts(dayStart, dayEnd) shouldBe
      SchedulingCounts(
        introducedToday = 1,
        trainedToday = 2,
        dueReviews = 3,
        dueNew = 1,
        inSession = 1,
        carriedOverInSession = 1,
      )
  }

  @Test
  fun getSchedulingCounts_emptyStoreIsAllZero() = runTest {
    manager.getSchedulingCounts(dayStart, dayEnd) shouldBe SchedulingCounts(0, 0, 0, 0, 0, 0)
  }

  /** Drains the whole store one page of [limit] at a time, returning the visited keys in order. */
  private suspend fun pageAllKeys(limit: Int): List<PositionKey> {
    val visited = mutableListOf<PositionKey>()
    var cursor: String? = null
    while (true) {
      val page = manager.getNodesPage(cursor, limit)
      visited += page.nodes.map { it.positionKey }
      cursor = page.nextCursor ?: break
    }
    return visited
  }

  /** Inserts [count] synthetic nodes whose keys sort deterministically, returns them ascending. */
  private suspend fun seedPageable(count: Int): List<PositionKey> {
    val keys = (0 until count).map { PositionKey("page${it.toString().padStart(3, '0')}") }
    keys.forEach { insert(it.value, CardPhase.NEW, dueDate = Instant.fromEpochSeconds(0)) }
    return keys.sortedBy { it.value }
  }

  @Test
  fun getNodesPage_pagingTheWholeStoreVisitsEveryNodeExactlyOnce() = runTest {
    val expected = seedPageable(7)
    val visited = pageAllKeys(limit = 3)
    visited shouldBe expected
    visited.toSet().size shouldBe 7
  }

  @Test
  fun getNodesPage_lastPageHasNullNextCursor() = runTest {
    seedPageable(2)
    val first = manager.getNodesPage(cursor = null, limit = 2)
    first.nodes.size shouldBe 2
    first.nextCursor shouldBe first.nodes.last().positionKey.value
    val second = manager.getNodesPage(cursor = first.nextCursor, limit = 2)
    second.nodes.isEmpty() shouldBe true
    second.nextCursor shouldBe null
  }

  @Test
  fun getNodesPage_limitLargerThanStoreReturnsEverythingWithNullCursor() = runTest {
    val expected = seedPageable(3)
    val page = manager.getNodesPage(cursor = null, limit = 100)
    page.nodes.map { it.positionKey } shouldBe expected
    page.nextCursor shouldBe null
  }

  @Test
  fun getNodesPage_storeSizeExactMultipleOfLimitTerminatesOnEmptyPage() = runTest {
    val expected = seedPageable(6)
    pageAllKeys(limit = 2) shouldBe expected
  }

  @Test
  fun getNodesPage_emptyStoreReturnsEmptyPageWithNullCursor() = runTest {
    val page = manager.getNodesPage(cursor = null, limit = 5)
    page.nodes.isEmpty() shouldBe true
    page.nextCursor shouldBe null
  }

  @Test
  fun getNodesPage_carriesEdgesLikeASingleRead() = runTest {
    // A two move line start -e4-> mid -e5-> end with the incident edges persisted.
    val start = PositionKey("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq")
    val mid = PositionKey("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq")
    val end = PositionKey("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq")
    val e4 = DataMove(start, mid, "e4", isGood = true, holdStamp = null)
    val e5 = DataMove(mid, end, "e5", isGood = true, holdStamp = null)
    manager.insertNodes(
      DataNode(
        start,
        PreviousAndNextMoves(listOf(), listOf(e4)),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        mid,
        PreviousAndNextMoves(listOf(e4), listOf(e5)),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        end,
        PreviousAndNextMoves(listOf(e5), listOf()),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    val byKey = buildList {
      var cursor: String? = null
      while (true) {
        val page = manager.getNodesPage(cursor, limit = 1)
        addAll(page.nodes)
        cursor = page.nextCursor ?: break
      }
    }
      .associateBy { it.positionKey }
    byKey.getValue(start).previousAndNextMoves.nextMoves.keys shouldBe setOf("e4")
    byKey.getValue(mid).previousAndNextMoves.previousMoves.keys shouldBe setOf("e4")
    byKey.getValue(mid).previousAndNextMoves.nextMoves.keys shouldBe setOf("e5")
  }

  @Test
  fun getNodesPage_excludesSoftDeletedRows() = runTest {
    seedPageable(3)
    manager.deletePosition(
      PositionKey("page001"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    val keys = pageAllKeys(limit = 1)
    keys.size shouldBe 2
    (PositionKey("page001") in keys) shouldBe false
  }

  @Test
  fun getNodesPage_rejectsNonPositiveLimit() = runTest {
    shouldThrow<IllegalArgumentException> { manager.getNodesPage(cursor = null, limit = 0) }
    shouldThrow<IllegalArgumentException> { manager.getNodesPage(cursor = null, limit = -1) }
  }

  @Test
  fun findEligibleAmong_returnsFirstEligibleKeyOrNull() = runTest {
    insert("other", CardPhase.LEARNING, dueDate = now)
    insert("learning", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(9_999))
    insert("dueReview", CardPhase.REVIEW, dueDate = Instant.fromEpochSeconds(100))
    insert("notDue", CardPhase.REVIEW, dueDate = dayEnd)
    val candidates =
      listOf(PositionKey("learning"), PositionKey("dueReview"), PositionKey("notDue"))
    manager.findEligibleAmong(candidates, dayEnd)?.positionKey shouldBe PositionKey("learning")
    manager.findEligibleAmong(emptyList(), dayEnd) shouldBe null
    manager.findEligibleAmong(listOf(PositionKey("notDue")), dayEnd) shouldBe null
  }

  @Test
  fun nextDueNewCard_scopedToARepertoireExcludesAnUntaggedCard() = runTest {
    insert("tagged", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))
    insert("untagged", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))
    manager.replaceTrainableRepertoires(PositionKey("tagged"), setOf("italian-game"), null)

    manager.nextDueNewCard(dayEnd, repertoireId = "italian-game")?.positionKey shouldBe
      PositionKey("tagged")
  }

  @Test
  fun nextDueNewCard_withANullRepertoireIdReproducesTheUnscopedResult() = runTest {
    insert("a", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))

    manager.nextDueNewCard(dayEnd) shouldBe manager.nextDueNewCard(dayEnd, repertoireId = null)
  }

  @Test
  fun findEligibleAmong_scopedToARepertoireExcludesAnUntaggedCandidate() = runTest {
    insert("tagged", CardPhase.REVIEW, dueDate = Instant.fromEpochSeconds(100))
    insert("untagged", CardPhase.REVIEW, dueDate = Instant.fromEpochSeconds(100))
    manager.replaceTrainableRepertoires(PositionKey("tagged"), setOf("italian-game"), null)

    manager.findEligibleAmong(
      listOf(PositionKey("untagged"), PositionKey("tagged")),
      dayEnd,
      repertoireId = "italian-game",
    ) shouldBe manager.findEligibleAmong(listOf(PositionKey("tagged")), dayEnd)
  }

  @Test
  fun getScopedCounts_reportsOnlyTheGivenRepertoiresDueAndInSessionCards() = runTest {
    insert("tagged", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))
    insert("untagged", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))
    manager.replaceTrainableRepertoires(PositionKey("tagged"), setOf("italian-game"), null)

    manager.getScopedCounts(dayStart, dayEnd, "italian-game") shouldBe
      ScopedSchedulingCounts(dueReviews = 0, dueNew = 1, inSession = 0, carriedOverInSession = 0)
  }

  private val today = Instant.fromEpochSeconds(5_000)
  private val todayEnd = Instant.fromEpochSeconds(15_000)

  private suspend fun insertLearningCardsAroundToday() {
    insert(
      "before",
      CardPhase.LEARNING,
      dueDate = Instant.fromEpochSeconds(100),
      lastReview = Instant.fromEpochSeconds(4_999),
    )
    insert(
      "atStart",
      CardPhase.RELEARNING,
      dueDate = Instant.fromEpochSeconds(200),
      lastReview = today,
    )
    insert("never", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(50))
  }

  @Test
  fun nextReadyLearningCard_withoutLastReviewedSinceReturnsEveryCard() = runTest {
    insertLearningCardsAroundToday()

    manager.nextReadyLearningCard(now)?.positionKey shouldBe PositionKey("never")
  }

  @Test
  fun nextReadyLearningCard_lastReviewedSinceKeepsOnlyCardsReviewedAtOrAfterIt() = runTest {
    insertLearningCardsAroundToday()

    manager.nextReadyLearningCard(now, lastReviewedSince = today)?.positionKey shouldBe
      PositionKey("atStart")
    manager.nextReadyLearningCard(now, lastReviewedSince = today + 1.seconds) shouldBe null
  }

  @Test
  fun nextPendingLearningCard_lastReviewedSinceKeepsOnlyCardsReviewedAtOrAfterIt() = runTest {
    insert(
      "before",
      CardPhase.LEARNING,
      dueDate = Instant.fromEpochSeconds(2_000),
      lastReview = Instant.fromEpochSeconds(4_999),
    )
    insert(
      "atStart",
      CardPhase.RELEARNING,
      dueDate = Instant.fromEpochSeconds(3_000),
      lastReview = today,
    )
    insert("never", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(1_500))

    manager.nextPendingLearningCard(now)?.positionKey shouldBe PositionKey("never")
    manager.nextPendingLearningCard(now, lastReviewedSince = today)?.positionKey shouldBe
      PositionKey("atStart")
    manager.nextPendingLearningCard(now, lastReviewedSince = today + 1.seconds) shouldBe null
  }

  @Test
  fun getSchedulingCounts_carriedOverInSessionCountsOnlyLearningCardsReviewedBeforeTheDay() =
    runTest {
      insertLearningCardsAroundToday()
      insert(
        "review",
        CardPhase.REVIEW,
        Instant.fromEpochSeconds(100),
        lastReview = Instant.fromEpochSeconds(1),
      )
      insert(
        "untrainable",
        CardPhase.LEARNING,
        Instant.fromEpochSeconds(100),
        hasGoodOutgoing = false,
        lastReview = Instant.fromEpochSeconds(1),
      )
      insert(
        "deleted",
        CardPhase.LEARNING,
        Instant.fromEpochSeconds(100),
        lastReview = Instant.fromEpochSeconds(1),
        isDeleted = true,
      )

      val counts = manager.getSchedulingCounts(today, todayEnd)

      counts.inSession shouldBe 3
      counts.carriedOverInSession shouldBe 2
    }

  @Test
  fun getScopedCounts_carriedOverInSessionIsLimitedToTheRepertoire() = runTest {
    insertLearningCardsAroundToday()
    manager.replaceTrainableRepertoires(PositionKey("before"), setOf("italian-game"), null)
    manager.replaceTrainableRepertoires(PositionKey("atStart"), setOf("italian-game"), null)

    manager.getScopedCounts(today, todayEnd, "italian-game") shouldBe
      ScopedSchedulingCounts(dueReviews = 0, dueNew = 0, inSession = 2, carriedOverInSession = 1)
  }
}
