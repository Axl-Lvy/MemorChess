package proj.memorchess.axl.core.data

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.test_util.TEST_DEVICE

/** IndexedDB coverage of the learning card queries and counts, mirroring the Room tests. */
class TestIndexedDbSchedulingQueries {

  private val now = Instant.fromEpochSeconds(1_000)
  private val today = Instant.fromEpochSeconds(5_000)
  private val todayEnd = Instant.fromEpochSeconds(15_000)

  private suspend fun freshDatabase(): DatabaseQueryManager =
    getPlatformSpecificLocalDatabase().also { it.eraseAll() }

  private fun learningNode(
    keyName: String,
    phase: CardPhase,
    due: Long,
    lastReview: Instant?,
    hasGoodOutgoing: Boolean = true,
    isDeleted: Boolean = false,
  ): DataNode {
    val key = PositionKey(keyName)
    val nextMoves =
      if (hasGoodOutgoing) {
        listOf(
          DataMove(key, PositionKey("$keyName-child"), "e4", isGood = true, holdStamp = null),
        )
      } else {
        emptyList()
      }
    return DataNode(
      positionKey = key,
      previousAndNextMoves = PreviousAndNextMoves(emptyList(), nextMoves),
      cardState =
        CardState(
          dueDate = Instant.fromEpochSeconds(due),
          lastReview = lastReview,
          firstReview = lastReview,
          stability = 0.0,
          difficulty = 0.0,
          reps = 0,
          lapses = 0,
          phase = phase,
          step = 0,
        ),
      isDeleted = isDeleted,
      originDevice = TEST_DEVICE,
      deviceSeq = DeviceSeq(1L),
    )
  }

  private suspend fun DatabaseQueryManager.insertReadyLearningCardsAroundToday() =
    insertNodes(
      learningNode("before", CardPhase.LEARNING, 100, Instant.fromEpochSeconds(4_999)),
      learningNode("atStart", CardPhase.RELEARNING, 200, today),
      learningNode("never", CardPhase.LEARNING, 50, null),
    )

  @Test
  fun nextReadyLearningCardWithoutLastReviewedSinceReturnsEveryCard() = runTest {
    val db = freshDatabase()
    db.insertReadyLearningCardsAroundToday()

    db.nextReadyLearningCard(now)?.positionKey shouldBe PositionKey("never")
  }

  @Test
  fun nextReadyLearningCardLastReviewedSinceKeepsOnlyCardsReviewedAtOrAfterIt() = runTest {
    val db = freshDatabase()
    db.insertReadyLearningCardsAroundToday()

    db.nextReadyLearningCard(now, lastReviewedSince = today)?.positionKey shouldBe
      PositionKey("atStart")
    db.nextReadyLearningCard(now, lastReviewedSince = today + 1.seconds) shouldBe null
  }

  @Test
  fun nextPendingLearningCardLastReviewedSinceKeepsOnlyCardsReviewedAtOrAfterIt() = runTest {
    val db = freshDatabase()
    db.insertNodes(
      learningNode("before", CardPhase.LEARNING, 2_000, Instant.fromEpochSeconds(4_999)),
      learningNode("atStart", CardPhase.RELEARNING, 3_000, today),
      learningNode("never", CardPhase.LEARNING, 1_500, null),
    )

    db.nextPendingLearningCard(now)?.positionKey shouldBe PositionKey("never")
    db.nextPendingLearningCard(now, lastReviewedSince = today)?.positionKey shouldBe
      PositionKey("atStart")
    db.nextPendingLearningCard(now, lastReviewedSince = today + 1.seconds) shouldBe null
  }

  @Test
  fun getSchedulingCountsCarriedOverInSessionCountsOnlyLearningCardsReviewedBeforeTheDay() =
    runTest {
      val db = freshDatabase()
      val longAgo = Instant.fromEpochSeconds(1)
      db.insertReadyLearningCardsAroundToday()
      db.insertNodes(
        learningNode("review", CardPhase.REVIEW, 100, longAgo),
        learningNode("untrainable", CardPhase.LEARNING, 100, longAgo, hasGoodOutgoing = false),
        learningNode("deleted", CardPhase.LEARNING, 100, longAgo, isDeleted = true),
      )

      val counts = db.getSchedulingCounts(today, todayEnd)

      counts.inSession shouldBe 3
      counts.carriedOverInSession shouldBe 2
    }

  @Test
  fun getScopedCountsCarriedOverInSessionIsLimitedToTheRepertoire() = runTest {
    val db = freshDatabase()
    db.insertReadyLearningCardsAroundToday()
    db.replaceTrainableRepertoires(PositionKey("before"), setOf("italian-game"), null)
    db.replaceTrainableRepertoires(PositionKey("atStart"), setOf("italian-game"), null)

    db.getScopedCounts(today, todayEnd, "italian-game") shouldBe
      ScopedSchedulingCounts(dueReviews = 0, dueNew = 0, inSession = 2, carriedOverInSession = 1)
  }
}
