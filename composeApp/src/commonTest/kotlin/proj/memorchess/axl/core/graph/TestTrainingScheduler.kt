package proj.memorchess.axl.core.graph

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import proj.memorchess.axl.core.data.DataMove
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.scheduling.Fsrs6SchedulingAlgorithm
import proj.memorchess.axl.core.scheduling.ReviewGrade
import proj.memorchess.axl.core.streak.StreakMilestone
import proj.memorchess.axl.core.streak.StreakTracker
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.InMemoryDailyActivityStore
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestDatabases
import proj.memorchess.axl.test_util.collectMilestones
import proj.memorchess.axl.test_util.testRepertoireTagStore
import proj.memorchess.axl.test_util.testTreeStore
import proj.memorchess.axl.test_util.wideRepertoireMoves
import proj.memorchess.axl.testpositions.TestPositions.AFTER_C4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_D5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_NF6
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_C5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3_NC6
import proj.memorchess.axl.testpositions.TestPositions.AFTER_NF3
import proj.memorchess.axl.testpositions.TestPositions.EN_PASSANT
import proj.memorchess.axl.testpositions.TestPositions.START
import proj.memorchess.axl.testpositions.TestPositions.after

class TestTrainingScheduler {

  private val startPos = START
  private val posA = AFTER_E4
  private val posB = AFTER_E4_E5
  private val posC = AFTER_E4_E5_NF3

  private fun newScheduler(
    maxNew: Int = Int.MAX_VALUE,
    maxTotal: Int = Int.MAX_VALUE,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
  ): SchedulerFixture {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val tagStore = testRepertoireTagStore(database)
    val scheduler =
      TrainingScheduler(
        database,
        store,
        tagStore,
        Fsrs6SchedulingAlgorithm(),
        timeZone,
        { maxNew },
        { maxTotal },
      )
    return SchedulerFixture(store, scheduler, tagStore)
  }

  private data class SchedulerFixture(
    val store: TreeStore,
    val scheduler: TrainingScheduler,
    val tagStore: RepertoireTagStore,
  )

  /** Same as [newScheduler], with a real [StreakTracker] over an isolated in memory store. */
  private fun newSchedulerWithStreak(
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
  ): Triple<TreeStore, TrainingScheduler, StreakTracker> {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val streakTracker = StreakTracker(InMemoryDailyActivityStore())
    val scheduler =
      TrainingScheduler(
        database = database,
        treeStore = store,
        tagStore = testRepertoireTagStore(database),
        algorithm = Fsrs6SchedulingAlgorithm(),
        timeZone = timeZone,
        maxNewMovesPerDay = { Int.MAX_VALUE },
        maxTotalMovesPerDay = { Int.MAX_VALUE },
        streakTracker = streakTracker,
      )
    return Triple(store, scheduler, streakTracker)
  }

  @Test
  fun gradeRecordsFirstReviewOfTheDayOnTheStreak() = runTest {
    val (store, scheduler, _) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )

    scheduler.grade(startPos, ReviewGrade.GOOD)

    scheduler.cardsCompletedToday() shouldBe 1
    scheduler.streakDays() shouldBe 1
  }

  @Test
  fun gradeOnTheSamePositionTwiceTodayCountsOnceOnTheStreak() = runTest {
    val (store, scheduler, _) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )

    scheduler.grade(startPos, ReviewGrade.AGAIN)
    scheduler.grade(startPos, ReviewGrade.GOOD)

    scheduler.cardsCompletedToday() shouldBe 1
  }

  @Test
  fun gradeOnTwoDistinctPositionsTodayCountsBothOnTheStreak() = runTest {
    val (store, scheduler, _) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = startPos,
      move = "d4",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )

    scheduler.grade(startPos, ReviewGrade.GOOD)
    scheduler.grade(posA, ReviewGrade.GOOD)

    scheduler.cardsCompletedToday() shouldBe 2
  }

  @Test
  fun `a good first grade of the day emits the first day`() = runTest {
    val (store, scheduler, streakTracker) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val received = collectMilestones(streakTracker)

    scheduler.grade(startPos, ReviewGrade.GOOD)

    received shouldBe listOf(StreakMilestone.FirstDay)
  }

  @Test
  fun `a failed first grade of the day emits nothing`() = runTest {
    val (store, scheduler, streakTracker) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val received = collectMilestones(streakTracker)

    scheduler.grade(startPos, ReviewGrade.AGAIN)

    received shouldBe emptyList()
  }

  @Test
  fun `a correct retry after a failed first grade emits the milestone`() = runTest {
    val (store, scheduler, streakTracker) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val received = collectMilestones(streakTracker)

    scheduler.grade(startPos, ReviewGrade.AGAIN)
    scheduler.recordCorrectAnswer()

    received shouldBe listOf(StreakMilestone.FirstDay)
  }

  @Test
  fun `a good grade on the next card after a failed first grade emits the milestone`() = runTest {
    val (store, scheduler, streakTracker) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    val received = collectMilestones(streakTracker)

    scheduler.grade(startPos, ReviewGrade.AGAIN)
    scheduler.grade(posA, ReviewGrade.GOOD)

    received shouldBe listOf(StreakMilestone.FirstDay)
  }

  @Test
  fun `a good grade on a card reviewed on an earlier day emits back on it`() = runTest {
    val (store, scheduler, streakTracker) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val now = DateUtil.now()
    store.updateCardState(posA, reviewCard(now).copy(lastReview = now - 3.days))
    val received = collectMilestones(streakTracker)

    scheduler.grade(posA, ReviewGrade.GOOD)

    received shouldBe listOf(StreakMilestone.BackOnIt)
  }

  @Test
  fun gradeRecordsAPositionSyncedFromAnotherDeviceAsTodaysOnlyLocalReview() = runTest {
    // Lets this device's first local review of the day count, despite a pulled lastReview.
    val (store, scheduler, streakTracker) = newSchedulerWithStreak()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val today = DateUtil.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    val earlierToday = today.atStartOfDayIn(TimeZone.currentSystemDefault()) + 9.hours
    store.updateCardState(posA, reviewCard(earlierToday + 1.days).copy(lastReview = earlierToday))

    scheduler.grade(posA, ReviewGrade.GOOD)

    scheduler.cardsCompletedToday() shouldBe 1
    streakTracker.streakDays() shouldBe 1
  }

  @Test
  fun reviewExactlyAtLocalMidnightDoesNotCountAsANewLocalReview() = runTest {
    val zone = UtcOffset(hours = 1).asTimeZone()
    val (store, scheduler, streakTracker) = newSchedulerWithStreak(zone)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    val today = DateUtil.now().toLocalDateTime(zone).date
    val dayStart = today.atStartOfDayIn(zone)
    // Prime today's streak count on a distinct position so the "store empty for today" fallback
    // cannot fire and mask the boundary check below.
    scheduler.grade(startPos, ReviewGrade.GOOD)
    store.updateCardState(posA, reviewCard(dayStart + 1.days).copy(lastReview = dayStart))

    scheduler.grade(posA, ReviewGrade.GOOD)

    streakTracker.cardsCompletedToday(today) shouldBe 1
  }

  @Test
  fun reviewJustBeforeLocalMidnightYesterdayCountsAsANewLocalReview() = runTest {
    val zone = UtcOffset(hours = 1).asTimeZone()
    val (store, scheduler, streakTracker) = newSchedulerWithStreak(zone)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    val today = DateUtil.now().toLocalDateTime(zone).date
    val dayStart = today.atStartOfDayIn(zone)
    val yesterdayLate = dayStart - 1.minutes
    scheduler.grade(startPos, ReviewGrade.GOOD)
    store.updateCardState(posA, reviewCard(dayStart + 1.days).copy(lastReview = yesterdayLate))

    scheduler.grade(posA, ReviewGrade.GOOD)

    streakTracker.cardsCompletedToday(today) shouldBe 2
  }

  @Test
  fun gradeRecordsUnderTheConfiguredZonesDayNotTheSystemDefault() = runTest {
    // 26h apart, so the system zone matches at most one. Each scheduler must use its own zone.
    val zoneAhead = UtcOffset(hours = 14).asTimeZone()
    val zoneBehind = UtcOffset(hours = -12).asTimeZone()
    val (storeAhead, schedulerAhead, streakAhead) = newSchedulerWithStreak(zoneAhead)
    val (storeBehind, schedulerBehind, streakBehind) = newSchedulerWithStreak(zoneBehind)
    storeAhead.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    storeBehind.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val dayAhead = DateUtil.now().toLocalDateTime(zoneAhead).date
    val dayBehind = DateUtil.now().toLocalDateTime(zoneBehind).date

    schedulerAhead.grade(startPos, ReviewGrade.GOOD)
    schedulerBehind.grade(startPos, ReviewGrade.GOOD)

    streakAhead.cardsCompletedToday(dayAhead) shouldBe 1
    streakAhead.cardsCompletedToday(dayBehind) shouldBe 0
    streakBehind.cardsCompletedToday(dayBehind) shouldBe 1
    streakBehind.cardsCompletedToday(dayAhead) shouldBe 0
  }

  @Test
  fun cardsCompletedTodayAndStreakDaysAreZeroWithoutAStreakTracker() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )

    scheduler.grade(startPos, ReviewGrade.GOOD)

    scheduler.cardsCompletedToday() shouldBe 0
    scheduler.streakDays() shouldBe 0
  }

  @Test
  fun nextDueReturnsPositionWithAnOutgoingEdgeToRemember() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val entry = scheduler.nextDue()
    assertNotNull(entry)
    assertEquals(startPos, entry.positionKey)
  }

  @Test
  fun nextDuePicksMinimumDepth() = runTest {
    val (store, scheduler) = newScheduler()
    // posA via startPos at depth 0, posB via posA at depth 1
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    val entry = scheduler.nextDue()
    assertNotNull(entry)
    assertEquals(startPos, entry.positionKey)
  }

  @Test
  fun nextDueIgnoresPositionsWithoutAMoveToRemember() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_COUNTER,
      fromDepth = 0,
    )
    assertNull(scheduler.nextDue())
  }

  @Test
  fun nextDueSkipsFutureDueDates() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    val futureState = CardStateFactory.new(DateUtil.now() + 5.days)
    store.updateCardState(startPos, futureState)
    assertNull(scheduler.nextDue())
  }

  @Test
  fun nextAfterPrefersReachableDestination() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = startPos,
      move = "d4",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    // Each child has its own next move so it is trainable
    store.addMove(
      from = posA,
      move = "e5",
      to = posC,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.addMove(
      from = posB,
      move = "d5",
      to = posC,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    val entry = scheduler.nextAfter(startPos)
    assertNotNull(entry)
    // Must be one of the immediate children
    assertEquals(true, entry.positionKey == posA || entry.positionKey == posB)
  }

  @Test
  fun pendingCount() = runTest {
    val (store, scheduler) = newScheduler()
    assertEquals(0, scheduler.pendingCount())
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    assertEquals(2, scheduler.pendingCount())
  }

  @Test
  fun readyLearningCardWithEarlierDueComesFirst() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    val now = DateUtil.now()
    // Both are ready (overdue) learning cards. startPos has the smaller depth, but posA is due
    // earlier, so the earliest-due card wins regardless of depth.
    store.updateCardState(startPos, learningCard(now - 1.minutes))
    store.updateCardState(posA, learningCard(now - 5.minutes))
    assertEquals(posA, scheduler.nextDue()?.positionKey)
  }

  @Test
  fun pendingLearningDoesNotPreemptDueReviewCards() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    // startPos is a fresh (review-like) card due today; posA is a learning card not yet due. The
    // review card must be served first rather than re-showing the just-failed card too early.
    store.updateCardState(posA, learningCard(DateUtil.now() + 10.minutes))
    assertEquals(startPos, scheduler.nextDue()?.positionKey)
  }

  @Test
  fun pendingLearningResurfacesEarliestDueWhenNothingElseIsDue() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.addMove(
      from = posB,
      move = "Nf3",
      to = posC,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 2,
    )
    val now = DateUtil.now()
    // No review card is due (startPos pushed far into the future); only sub-day learning cards
    // remain, both not yet due. The earliest-due learning card resurfaces — one minute before ten.
    store.updateCardState(startPos, CardStateFactory.new(now + 5.days))
    store.updateCardState(posA, learningCard(now + 10.minutes))
    store.updateCardState(posB, learningCard(now + 1.minutes))
    assertEquals(posB, scheduler.nextDue()?.positionKey)
  }

  @Test
  fun nextDueServesDueReviewCardsBeforeNewCards() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    // startPos is a brand new card at depth 0; posA is a graduated review card due in the past at
    // depth 1. The due review wins even though the new card is shallower.
    store.updateCardState(posA, reviewCard(DateUtil.now() - 1.days))
    assertEquals(posA, scheduler.nextDue()?.positionKey)
  }

  @Test
  fun nextDuePicksNewCardsByDepthThenCreatedAt() = runTest {
    // New cards order by depth, not creation time: shallower posC wins over the older, deeper posB.
    val t1 = Instant.parse("2026-01-01T00:00:00Z")
    val t2 = Instant.parse("2026-01-02T00:00:00Z")
    val endOfOldLine = AFTER_E4_C5
    val endOfNewLine = AFTER_D4_D5
    val e4 = dataMove(startPos, "e4", posA, t1)
    val e5 = dataMove(posA, "e5", posB, t1)
    val g3 = dataMove(posB, "g3", endOfOldLine, t1)
    val d4 = dataMove(startPos, "d4", posC, t2)
    val d5 = dataMove(posC, "d5", endOfNewLine, t2)
    val database = TestDatabases.empty()
    database.insertNodes(
      dataNode(startPos, 0, emptyList(), listOf(e4, d4), createdAt = t1),
      dataNode(posA, 1, listOf(e4), listOf(e5), createdAt = t1),
      dataNode(posB, 2, listOf(e5), listOf(g3), createdAt = t1),
      dataNode(endOfOldLine, 3, listOf(g3), emptyList(), createdAt = t1, hasMoveToRemember = false),
      dataNode(posC, 1, listOf(d4), listOf(d5), createdAt = t2),
      dataNode(endOfNewLine, 2, listOf(d5), emptyList(), createdAt = t2, hasMoveToRemember = false),
    )
    val store = testTreeStore(database)
    val scheduler =
      TrainingScheduler(
        database,
        store,
        testRepertoireTagStore(database),
        Fsrs6SchedulingAlgorithm(),
        TimeZone.currentSystemDefault(),
        maxNewMovesPerDay = { Int.MAX_VALUE },
        maxTotalMovesPerDay = { Int.MAX_VALUE },
      )
    val now = DateUtil.now()
    store.updateCardState(startPos, CardStateFactory.new(now + 5.days))
    store.updateCardState(posA, CardStateFactory.new(now + 5.days))
    assertEquals(posC, scheduler.nextDue()?.positionKey)
  }

  @Test
  fun newLimitZeroServesNoNewCards() = runTest {
    val (store, scheduler) = newScheduler(maxNew = 0)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    assertEquals(0, scheduler.pendingCount())
    assertNull(scheduler.nextDue())
  }

  @Test
  fun newLimitOneServesExactlyOneNewCard() = runTest {
    val (store, scheduler) = newScheduler(maxNew = 1)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    assertEquals(1, scheduler.pendingCount())
    assertEquals(startPos, scheduler.nextDue()?.positionKey)
  }

  @Test
  fun newLimitExactlyAtBoundaryServesAllNewCards() = runTest {
    val (store, scheduler) = newScheduler(maxNew = 2)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    assertEquals(2, scheduler.pendingCount())
  }

  @Test
  fun newLimitOneAboveBoundaryServesAllNewCards() = runTest {
    val (store, scheduler) = newScheduler(maxNew = 3)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    assertEquals(2, scheduler.pendingCount())
  }

  @Test
  fun largeNewLimitServesEverything() = runTest {
    val (store, scheduler) = newScheduler(maxNew = 1_000_000)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    assertEquals(2, scheduler.pendingCount())
  }

  @Test
  fun totalLimitZeroStillServesInSessionLearningCards() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 0)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    // posA is mid learning and ready. Even with the total cap at zero it must finish its steps,
    // while the brand new startPos card stays blocked.
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes))
    assertEquals(1, scheduler.pendingCount())
    assertEquals(posA, scheduler.nextDue()?.positionKey)
  }

  @Test
  fun totalLimitConsumedByReviewsBeforeNewCards() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    // startPos is a due review; posA is a brand new card. With only one slot left, the review is
    // served and the new card is held back.
    store.updateCardState(startPos, reviewCard(DateUtil.now() - 1.days))
    assertEquals(1, scheduler.pendingCount())
    assertEquals(startPos, scheduler.nextDue()?.positionKey)
  }

  @Test
  fun totalLimitReachedByCardsTrainedTodayServesNothing() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.addMove(
      from = posC,
      move = "Nf3",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    // posC was already trained today (and is not due again), so it consumes the single daily slot
    // and nothing else is served.
    store.updateCardState(posC, reviewedTodayCard())
    assertEquals(0, scheduler.pendingCount())
    assertNull(scheduler.nextDue())
  }

  @Test
  fun totalLimitOneServesExactlyOneCard() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.updateCardState(startPos, reviewCard(DateUtil.now() - 1.days))
    store.updateCardState(posA, reviewCard(DateUtil.now() - 1.days))
    assertEquals(1, scheduler.pendingCount())
  }

  @Test
  fun totalLimitExactlyAtBoundaryServesAllCards() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 2)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.updateCardState(startPos, reviewCard(DateUtil.now() - 1.days))
    store.updateCardState(posA, reviewCard(DateUtil.now() - 1.days))
    assertEquals(2, scheduler.pendingCount())
  }

  @Test
  fun totalLimitOneAboveBoundaryServesAllCards() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 3)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.updateCardState(startPos, reviewCard(DateUtil.now() - 1.days))
    store.updateCardState(posA, reviewCard(DateUtil.now() - 1.days))
    assertEquals(2, scheduler.pendingCount())
  }

  @Test
  fun largeTotalLimitServesEverything() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1_000_000)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.updateCardState(startPos, reviewCard(DateUtil.now() - 1.days))
    store.updateCardState(posA, reviewCard(DateUtil.now() - 1.days))
    assertEquals(2, scheduler.pendingCount())
  }

  @Test
  fun pendingCountReflectsTheNewCap() = runTest {
    val (store, scheduler) = newScheduler(maxNew = 1, maxTotal = 5)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.addMove(
      from = posB,
      move = "Nf3",
      to = posC,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 2,
    )
    assertEquals(1, scheduler.pendingCount())
  }

  @Test
  fun nextAfterServesAnEligibleReachableChild() = runTest {
    val (store, scheduler) = newScheduler()
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    // With budget available, nextAfter returns the first eligible reachable child so the session
    // stays in the current line.
    assertEquals(posA, scheduler.nextAfter(startPos)?.positionKey)
  }

  @Test
  fun nextAfterRespectsTheNewCap() = runTest {
    val (store, scheduler) = newScheduler(maxNew = 0)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    // posA is a brand new card. With the new-card cap at zero, staying in the line must not
    // introduce it: nextAfter honors the cap and returns null for the reachable NEW child.
    assertNull(scheduler.nextAfter(startPos))
  }

  @Test
  fun nextAfterReturnsNullWhenTotalBudgetIsExhausted() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.addMove(
      from = posA,
      move = "e5",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 1,
    )
    store.addMove(
      from = posC,
      move = "Nf3",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    // posC already consumed the single daily slot today, so the total budget is exhausted. Even a
    // reachable, otherwise-eligible child must not be served.
    store.updateCardState(posC, reviewedTodayCard())
    assertNull(scheduler.nextAfter(startPos))
  }

  @Test
  fun nextAfterReturnsNullWhenNoReachableChildIsEligible() = runTest {
    val (store, scheduler) = newScheduler()
    // startPos's only child posA has no outgoing edge to remember, so it is not trainable and not
    // eligible; nextAfter then finds nothing reachable.
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    assertNull(scheduler.nextAfter(startPos))
  }

  @Test
  fun countsResetAtLocalMidnight() = runTest {
    // A fixed offset zone, distinct from UTC, so the rollover is keyed on the configured zone
    // rather than UTC. A named IANA zone would need a timezone database the wasmJs browser lacks.
    val zone = UtcOffset(hours = 1).asTimeZone()
    val (store, scheduler) = newScheduler(maxNew = 1, maxTotal = 1, timeZone = zone)
    val today = LocalDate(2026, 6, 13)
    val yesterdayLate = LocalDateTime(2026, 6, 12, 23, 59).toInstant(zone)
    // posC was introduced and trained yesterday at 23:59 local. After midnight that no longer
    // counts against today's budget.
    store.addMove(
      from = posC,
      move = "Nf3",
      to = posB,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.updateCardState(
      posC,
      CardState(
        dueDate = yesterdayLate + 5.days,
        lastReview = yesterdayLate,
        firstReview = yesterdayLate,
        stability = 10.0,
        difficulty = 5.0,
        reps = 2,
        lapses = 0,
        phase = CardPhase.REVIEW,
        step = 0,
      ),
    )
    val todayMorning = LocalDateTime(2026, 6, 13, 9, 0).toInstant(zone)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.updateCardState(startPos, CardStateFactory.new(todayMorning))
    assertEquals(1, scheduler.pendingCount(today))
    assertEquals(startPos, scheduler.nextDue(today)?.positionKey)
  }

  @Test
  fun emptyRepertoireServesNothing() = runTest {
    val (_, scheduler) = newScheduler()
    assertNull(scheduler.nextDue())
    assertEquals(0, scheduler.pendingCount())
    assertNull(scheduler.nextAfter(startPos))
  }

  @Test
  fun reviewDueExactlyAtNextMidnightIsNotServedToday() = runTest {
    val zone = UtcOffset(hours = 1).asTimeZone()
    val (store, scheduler) = newScheduler(timeZone = zone)
    val today = LocalDate(2026, 6, 13)
    // dueDate sits exactly on the exclusive day boundary (next local midnight). Because the bound
    // is exclusive, the review belongs to the next day and must not be served for today.
    val nextMidnight = LocalDateTime(2026, 6, 14, 0, 0).toInstant(zone)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.updateCardState(startPos, reviewCard(nextMidnight))
    assertNull(scheduler.nextDue(today))
    assertEquals(0, scheduler.pendingCount(today))
  }

  @Test
  fun reviewDueOneSecondBeforeMidnightIsServedToday() = runTest {
    val zone = UtcOffset(hours = 1).asTimeZone()
    val (store, scheduler) = newScheduler(timeZone = zone)
    val today = LocalDate(2026, 6, 13)
    // One second below the exclusive boundary: still due today.
    val justBeforeMidnight = LocalDateTime(2026, 6, 13, 23, 59, 59).toInstant(zone)
    store.addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    store.updateCardState(startPos, reviewCard(justBeforeMidnight))
    assertEquals(startPos, scheduler.nextDue(today)?.positionKey)
    assertEquals(1, scheduler.pendingCount(today))
  }

  @Test
  fun pendingCountDefaultsToTheSchedulersOwnZoneNotTheSystemZone() = runTest {
    // 26h apart: the system zone matches at most one. Each scheduler must use its own day.
    val zoneAhead = UtcOffset(hours = 14).asTimeZone()
    val zoneBehind = UtcOffset(hours = -12).asTimeZone()
    val (storeAhead, schedulerAhead) = newScheduler(maxTotal = 1, timeZone = zoneAhead)
    val (storeBehind, schedulerBehind) = newScheduler(maxTotal = 1, timeZone = zoneBehind)
    for (store in listOf(storeAhead, storeBehind)) {
      store.addMove(
        from = startPos,
        move = "e4",
        to = posA,
        marking = MoveMarking.TO_REMEMBER,
        fromDepth = 0,
      )
      store.addMove(
        from = posA,
        move = "e5",
        to = posB,
        marking = MoveMarking.TO_REMEMBER,
        fromDepth = 1,
      )
      store.addMove(
        from = posC,
        move = "Nf3",
        to = posB,
        marking = MoveMarking.TO_REMEMBER,
        fromDepth = 0,
      )
      store.updateCardState(posC, reviewedTodayCard())
    }

    assertEquals(0, schedulerAhead.pendingCount())
    assertEquals(0, schedulerBehind.pendingCount())
  }

  private fun reviewedTodayCard(): CardState {
    val now = DateUtil.now()
    return CardState(
      dueDate = now + 5.days,
      lastReview = now,
      firstReview = now,
      stability = 10.0,
      difficulty = 5.0,
      reps = 2,
      lapses = 0,
      phase = CardPhase.REVIEW,
      step = 0,
    )
  }

  private fun dataMove(from: PositionKey, san: String, to: PositionKey, createdAt: Instant) =
    DataMove(
      origin = from,
      destination = to,
      move = san,
      marking = MoveMarking.TO_REMEMBER,
      createdAt = createdAt,
    )

  private fun dataNode(
    key: PositionKey,
    depth: Int,
    incoming: List<DataMove>,
    outgoing: List<DataMove>,
    createdAt: Instant = DateUtil.now(),
    hasMoveToRemember: Boolean = true,
  ) =
    DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(incoming, outgoing),
      cardState = CardStateFactory.new(),
      depth = depth,
      hasMoveToRemember = hasMoveToRemember,
      createdAt = createdAt,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )

  private fun reviewCard(due: Instant): CardState =
    CardState(
      dueDate = due,
      lastReview = due - 1.days,
      firstReview = due - 1.days,
      stability = 1.0,
      difficulty = 5.0,
      reps = 1,
      lapses = 0,
      phase = CardPhase.REVIEW,
      step = 0,
    )

  private fun learningCard(due: Instant, lastReview: Instant = due): CardState =
    CardState(
      dueDate = due,
      lastReview = lastReview,
      firstReview = lastReview,
      stability = 1.0,
      difficulty = 5.0,
      reps = 1,
      lapses = 0,
      phase = CardPhase.RELEARNING,
      step = 0,
    )

  @Test
  fun nextAfterOnlyOffersADestinationTaggedWithTheActiveScope() = runTest {
    val (store, scheduler, tagStore) = newScheduler()
    val destinationA = AFTER_E4
    val destinationB = AFTER_D4
    val leafA = AFTER_D4_NF6
    val leafB = AFTER_E4_E5_NF3_NC6
    store.addMove(startPos, "e4", destinationA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.addMove(startPos, "d4", destinationB, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    // Each destination needs its own outgoing edge to remember to be eligible; see
    // nextAfterReturnsNullWhenNoReachableChildIsEligible above.
    store.addMove(destinationA, "e5", leafA, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    store.addMove(destinationB, "d5", leafB, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    tagStore.tag(startPos, destinationA, "italian-game")
    tagStore.tag(startPos, destinationB, "queens-gambit")
    // Each destination must be trainable in scope too, via its own tagged outgoing edge.
    tagStore.tag(destinationA, leafA, "italian-game")
    tagStore.tag(destinationB, leafB, "queens-gambit")

    val next = scheduler.nextAfter(startPos, repertoireId = "italian-game")

    assertEquals(destinationA, next?.positionKey)
  }

  @Test
  fun pendingCountScopedToARepertoireCountsOnlyItsOwnTrainableCards() = runTest {
    val (store, scheduler, tagStore) = newScheduler()
    val destinationA = AFTER_E4
    val destinationB = AFTER_D4
    store.addMove(startPos, "e4", destinationA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.addMove(startPos, "d4", destinationB, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    tagStore.tag(startPos, destinationA, "italian-game")
    tagStore.tag(startPos, destinationB, "queens-gambit")

    assertEquals(1, scheduler.pendingCount(repertoireId = "italian-game"))
  }

  @Test
  fun dueCountScopedToARepertoireCountsOnlyItsOwnTrainableCards() = runTest {
    val (store, scheduler, tagStore) = newScheduler()
    val italianA = AFTER_C4
    val italianLeaf = EN_PASSANT
    val gambitA = AFTER_NF3
    val gambitLeaf = after("c4", "e5")
    store.addMove(startPos, "e4", italianA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.addMove(italianA, "e5", italianLeaf, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    store.addMove(startPos, "d4", gambitA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.addMove(gambitA, "d5", gambitLeaf, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    // Only italianA's own outgoing edge is tagged, so only italianA (not startPos, which reaches
    // it through an untagged edge) is trainable within "italian-game".
    tagStore.tag(italianA, italianLeaf, "italian-game")
    tagStore.tag(gambitA, gambitLeaf, "queens-gambit")

    assertEquals(1, scheduler.dueCount(repertoireId = "italian-game"))
    assertEquals(1, scheduler.dueCount(repertoireId = "queens-gambit"))
  }

  @Test
  fun dueCountWithNoRepertoireReproducesTodaysUnscopedBehaviorExactly() = runTest {
    val (store, scheduler, tagStore) = newScheduler()
    val italianA = AFTER_C4
    val italianLeaf = EN_PASSANT
    val gambitA = AFTER_NF3
    val gambitLeaf = after("c4", "e5")
    store.addMove(startPos, "e4", italianA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.addMove(italianA, "e5", italianLeaf, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    store.addMove(startPos, "d4", gambitA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.addMove(gambitA, "d5", gambitLeaf, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    tagStore.tag(italianA, italianLeaf, "italian-game")
    tagStore.tag(gambitA, gambitLeaf, "queens-gambit")

    // No repertoireId: every trainable due card counts, tagged or not (startPos itself carries no
    // tag of its own), exactly like before repertoire scoping existed.
    assertEquals(3, scheduler.dueCount())
  }

  @Test
  fun dueCountExcludesInSessionCardsWhetherOrNotScoped() = runTest {
    val (store, scheduler, tagStore) = newScheduler()
    val italianA = AFTER_C4
    val italianLeaf = EN_PASSANT
    store.addMove(startPos, "e4", italianA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.addMove(italianA, "e5", italianLeaf, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    tagStore.tag(italianA, italianLeaf, "italian-game")
    // italianA is mid learning (in-session) and ready, not a due review or due new card.
    store.updateCardState(italianA, learningCard(DateUtil.now() - 1.minutes))

    // startPos remains a due new card, uncounted by any scope.
    assertEquals(1, scheduler.dueCount())
    assertEquals(0, scheduler.dueCount(repertoireId = "italian-game"))
  }

  @Test
  fun everyPositionOfARepertoireLargerThanTheCacheBecomesACard() = runTest {
    val (store, scheduler, tagStore) = newScheduler()
    val moves = wideRepertoireMoves()

    RepertoireMoveImporter(store, tagStore).import(moves, repertoireId = "a")

    scheduler.pendingCount() shouldBe moves.map { it.from }.distinct().size
  }

  private val yesterday: Instant
    get() = DateUtil.now() - 1.days

  /**
   * Chain of three cards, `startPos`, `posA` and `posB`, each with an outgoing move to remember.
   */
  private suspend fun TreeStore.addThreeCardChain() {
    addMove(
      from = startPos,
      move = "e4",
      to = posA,
      marking = MoveMarking.TO_REMEMBER,
      fromDepth = 0,
    )
    addMove(from = posA, move = "e5", to = posB, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    addMove(from = posB, move = "Nf3", to = posC, marking = MoveMarking.TO_REMEMBER, fromDepth = 2)
  }

  @Test
  fun carriedOverReadyLearningCardIsNotServedWhenTheTotalCapIsZero() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 0)
    store.addThreeCardChain()
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday))

    assertNull(scheduler.nextDue())
    scheduler.pendingCount() shouldBe 0
  }

  @Test
  fun carriedOverReadyLearningCardIsNotServedWhenTheTotalCapIsExactlyReached() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addThreeCardChain()
    store.updateCardState(posB, reviewedTodayCard())
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday))

    assertNull(scheduler.nextDue())
    scheduler.pendingCount() shouldBe 0
  }

  @Test
  fun carriedOverReadyLearningCardIsServedWhenTheTotalCapHasOneSlotLeft() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 2)
    store.addThreeCardChain()
    store.updateCardState(posB, reviewedTodayCard())
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday))

    scheduler.nextDue()?.positionKey shouldBe posA
    scheduler.pendingCount() shouldBe 1
  }

  @Test
  fun carriedOverPendingLearningCardIsNotServedWhenTheTotalCapIsReached() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addThreeCardChain()
    store.updateCardState(posB, reviewedTodayCard())
    store.updateCardState(posA, learningCard(DateUtil.now() + 10.minutes, lastReview = yesterday))

    assertNull(scheduler.nextDue())
    scheduler.pendingCount() shouldBe 0
  }

  @Test
  fun carriedOverPendingLearningCardIsServedWhenTheTotalCapHasRoom() = runTest {
    val (store, scheduler) = newScheduler(maxNew = 0, maxTotal = 2)
    store.addThreeCardChain()
    store.updateCardState(posB, reviewedTodayCard())
    store.updateCardState(posA, learningCard(DateUtil.now() + 10.minutes, lastReview = yesterday))

    scheduler.nextDue()?.positionKey shouldBe posA
    scheduler.pendingCount() shouldBe 1
  }

  @Test
  fun aNewCardTakesTheLastCapSlotBeforeACarriedOverPendingLearningCard() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 2)
    store.addThreeCardChain()
    store.updateCardState(posB, reviewedTodayCard())
    store.updateCardState(posA, learningCard(DateUtil.now() + 10.minutes, lastReview = yesterday))

    scheduler.nextDue()?.positionKey shouldBe startPos
    scheduler.pendingCount() shouldBe 1
  }

  @Test
  fun learningCardFailedTodayIsServedEvenWhenTheTotalCapIsReached() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addThreeCardChain()
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes))

    scheduler.nextDue()?.positionKey shouldBe posA
    scheduler.pendingCount() shouldBe 1
  }

  @Test
  fun pendingLearningCardFailedTodayIsServedEvenWhenTheTotalCapIsReached() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addThreeCardChain()
    store.updateCardState(
      posA,
      learningCard(DateUtil.now() + 10.minutes, lastReview = DateUtil.now()),
    )

    scheduler.nextDue()?.positionKey shouldBe posA
    scheduler.pendingCount() shouldBe 1
  }

  @Test
  fun carriedOverLearningCardsConsumeTheCapBeforeDueReviews() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addThreeCardChain()
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday))
    store.updateCardState(posB, reviewCard(DateUtil.now() - 1.days))

    scheduler.nextDue()?.positionKey shouldBe posA
    scheduler.pendingCount() shouldBe 1
    scheduler.dueCount() shouldBe 0
  }

  @Test
  fun dueCountKeepsTheRoomLeftAfterCarriedOverLearningCards() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 2)
    store.addThreeCardChain()
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday))
    store.updateCardState(posB, reviewCard(DateUtil.now() - 1.days))
    store.updateCardState(startPos, reviewCard(DateUtil.now() - 1.days))

    scheduler.pendingCount() shouldBe 2
    scheduler.dueCount() shouldBe 1
  }

  @Test
  fun aDayServesAtMostTheTotalCapOfDifferentCarriedOverLearningPositions() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 2)
    store.addThreeCardChain()
    for (position in listOf(startPos, posA, posB)) {
      store.updateCardState(
        position,
        learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday),
      )
    }
    val served = mutableSetOf<PositionKey>()

    repeat(10) {
      val entry = scheduler.nextDue() ?: return@repeat
      served += entry.positionKey
      scheduler.grade(entry.positionKey, ReviewGrade.AGAIN)
    }

    served.size shouldBe 2
    scheduler.pendingCount() shouldBe 2
  }

  @Test
  fun carriedOverLearningCardsAreCappedWhenScopedToARepertoire() = runTest {
    val database = TestDatabases.empty()
    val store = testTreeStore(database)
    val tagStore = testRepertoireTagStore(database)
    fun schedulerWithTotalCap(cap: Int) =
      TrainingScheduler(
        database,
        store,
        tagStore,
        Fsrs6SchedulingAlgorithm(),
        TimeZone.currentSystemDefault(),
        { Int.MAX_VALUE },
        { cap },
      )
    store.addMove(startPos, "e4", posA, marking = MoveMarking.TO_REMEMBER, fromDepth = 0)
    store.addMove(posA, "e5", posB, marking = MoveMarking.TO_REMEMBER, fromDepth = 1)
    tagStore.tag(posA, posB, "italian-game")
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday))
    val capped = schedulerWithTotalCap(0)
    val open = schedulerWithTotalCap(1)

    capped.pendingCount(repertoireId = "italian-game") shouldBe 0
    open.pendingCount(repertoireId = "italian-game") shouldBe 1
    capped.dueCount(repertoireId = "italian-game") shouldBe 0
    assertNull(capped.nextDue(repertoireId = "italian-game"))
    open.nextDue(repertoireId = "italian-game")?.positionKey shouldBe posA
  }

  @Test
  fun nextAfterServesACarriedOverLearningChildWhileTheTotalCapHasRoom() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addThreeCardChain()
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday))

    scheduler.nextAfter(startPos)?.positionKey shouldBe posA
  }

  @Test
  fun nextAfterDoesNotServeACarriedOverLearningChildWhenTheTotalCapIsReached() = runTest {
    val (store, scheduler) = newScheduler(maxTotal = 1)
    store.addThreeCardChain()
    store.updateCardState(posB, reviewedTodayCard())
    store.updateCardState(posA, learningCard(DateUtil.now() - 1.minutes, lastReview = yesterday))

    assertNull(scheduler.nextAfter(startPos))
  }
}
