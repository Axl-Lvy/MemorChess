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
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.START
import proj.memorchess.axl.testpositions.TestPositions.unused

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

  private val keyByName = mutableMapOf<String, PositionKey>()

  /** A real position for each [name], stable within one test and unused by every other. */
  private fun key(name: String): PositionKey = keyByName.getOrPut(name) { unused(1).single() }

  private suspend fun insert(
    keyName: String,
    phase: CardPhase,
    dueDate: Instant,
    hasMoveToRemember: Boolean = true,
    depth: Int = 0,
    createdAt: Instant = Instant.fromEpochSeconds(0),
    lastReview: Instant? = null,
    firstReview: Instant? = null,
    isDeleted: Boolean = false,
  ) {
    // The persistence layer derives hasMoveToRemember from the node's own next moves, so a node
    // that
    // must be trainable needs a real outgoing move to remember rather than a hand set flag.
    val nextMoves =
      if (hasMoveToRemember) {
        listOf(
          DataMove(
            origin = key(keyName),
            destination = key("$keyName-child"),
            move = "e4",
            marking = MoveMarking.TO_REMEMBER,
          ),
        )
      } else {
        emptyList()
      }
    manager.insertNodes(
      DataNode(
        positionKey = key(keyName),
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
        hasMoveToRemember = hasMoveToRemember,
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
      hasMoveToRemember = false,
    )
    insert("new", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(50), depth = 0)
    manager.nextDueReviewCard(dayEnd)?.positionKey shouldBe key("shallow")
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
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe key("d0")
    manager.deletePosition(
      key("d0"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe key("d1early")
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
        positionKey = key("depthOmitted"),
        previousAndNextMoves =
          PreviousAndNextMoves(
            emptyList(),
            listOf(
              DataMove(
                origin = key("depthOmitted"),
                destination = key("depthOmitted-child"),
                move = "e4",
                marking = MoveMarking.TO_REMEMBER,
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
        hasMoveToRemember = true,
        createdAt = Instant.fromEpochSeconds(50),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe key("depth0")
    manager.deletePosition(
      key("depth0"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe key("depth1")
    manager.deletePosition(
      key("depth1"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe key("depthLarge")
    manager.deletePosition(
      key("depthLarge"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    manager.nextDueNewCard(dayEnd)?.positionKey shouldBe key("depthOmitted")
  }

  @Test
  fun nextReadyLearningCard_includesDueEqualToNow() = runTest {
    insert("atNow", CardPhase.LEARNING, dueDate = now)
    manager.nextReadyLearningCard(now)?.positionKey shouldBe key("atNow")
  }

  @Test
  fun nextReadyLearningCard_picksEarliestDueAndCoversRelearning() = runTest {
    insert("late", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(900))
    insert("early", CardPhase.RELEARNING, dueDate = Instant.fromEpochSeconds(100))
    insert("future", CardPhase.LEARNING, dueDate = Instant.fromEpochSeconds(5_000))
    manager.nextReadyLearningCard(now)?.positionKey shouldBe key("early")
  }

  @Test
  fun nextPendingLearningCard_excludesDueEqualToNow() = runTest {
    insert("atNow", CardPhase.LEARNING, dueDate = now)
    insert("future", CardPhase.RELEARNING, dueDate = Instant.fromEpochSeconds(2_000))
    manager.nextPendingLearningCard(now)?.positionKey shouldBe key("future")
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
    var cursor: PositionKey? = null
    while (true) {
      val page = manager.getNodesPage(cursor, limit)
      visited += page.nodes.map { it.positionKey }
      cursor = page.nextCursor ?: break
    }
    return visited
  }

  /** Inserts [count] synthetic nodes, returns their keys in storage order. */
  private suspend fun seedPageable(count: Int): List<PositionKey> {
    val names = (0 until count).map { "page${it.toString().padStart(3, '0')}" }
    names.forEach { insert(it, CardPhase.NEW, dueDate = Instant.fromEpochSeconds(0)) }
    return names.map { key(it) }.sortedWith(PositionKey.ORDER)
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
    first.nextCursor shouldBe first.nodes.last().positionKey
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
    val start = START
    val mid = AFTER_E4
    val end = AFTER_E4_E5
    val e4 = DataMove(start, mid, "e4", marking = MoveMarking.TO_REMEMBER)
    val e5 = DataMove(mid, end, "e5", marking = MoveMarking.TO_REMEMBER)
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
      var cursor: PositionKey? = null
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
      key("page001"),
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
    val keys = pageAllKeys(limit = 1)
    keys.size shouldBe 2
    (key("page001") in keys) shouldBe false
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
    val candidates = listOf(key("learning"), key("dueReview"), key("notDue"))
    manager.findEligibleAmong(candidates, dayEnd)?.positionKey shouldBe key("learning")
    manager.findEligibleAmong(emptyList(), dayEnd) shouldBe null
    manager.findEligibleAmong(listOf(key("notDue")), dayEnd) shouldBe null
  }

  @Test
  fun nextDueNewCard_scopedToARepertoireExcludesAnUntaggedCard() = runTest {
    insert("tagged", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))
    insert("untagged", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))
    manager.replaceTrainableRepertoires(key("tagged"), setOf("italian-game"), null)

    manager.nextDueNewCard(dayEnd, repertoireId = "italian-game")?.positionKey shouldBe
      key("tagged")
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
    manager.replaceTrainableRepertoires(key("tagged"), setOf("italian-game"), null)

    manager.findEligibleAmong(
      listOf(key("untagged"), key("tagged")),
      dayEnd,
      repertoireId = "italian-game",
    ) shouldBe manager.findEligibleAmong(listOf(key("tagged")), dayEnd)
  }

  @Test
  fun getScopedCounts_reportsOnlyTheGivenRepertoiresDueAndInSessionCards() = runTest {
    insert("tagged", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))
    insert("untagged", CardPhase.NEW, dueDate = Instant.fromEpochSeconds(100))
    manager.replaceTrainableRepertoires(key("tagged"), setOf("italian-game"), null)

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

    manager.nextReadyLearningCard(now)?.positionKey shouldBe key("never")
  }

  @Test
  fun nextReadyLearningCard_lastReviewedSinceKeepsOnlyCardsReviewedAtOrAfterIt() = runTest {
    insertLearningCardsAroundToday()

    manager.nextReadyLearningCard(now, lastReviewedSince = today)?.positionKey shouldBe
      key("atStart")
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

    manager.nextPendingLearningCard(now)?.positionKey shouldBe key("never")
    manager.nextPendingLearningCard(now, lastReviewedSince = today)?.positionKey shouldBe
      key("atStart")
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
        hasMoveToRemember = false,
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
    manager.replaceTrainableRepertoires(key("before"), setOf("italian-game"), null)
    manager.replaceTrainableRepertoires(key("atStart"), setOf("italian-game"), null)

    manager.getScopedCounts(today, todayEnd, "italian-game") shouldBe
      ScopedSchedulingCounts(dueReviews = 0, dueNew = 0, inSession = 2, carriedOverInSession = 1)
  }
}
