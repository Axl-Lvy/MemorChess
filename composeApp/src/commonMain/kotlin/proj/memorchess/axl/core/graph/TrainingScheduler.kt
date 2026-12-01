package proj.memorchess.axl.core.graph

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.SchedulingCounts
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.ReviewGrade
import proj.memorchess.axl.core.scheduling.SchedulingAlgorithm
import proj.memorchess.axl.core.streak.StreakTracker

/**
 * Spaced repetition driver for the opening tree.
 *
 * Works only through the bounded scheduling queries of [DatabaseQueryManager], so its cost does not
 * grow with the repertoire. Reviews are written back through [TreeStore].
 *
 * Two daily caps bound a session, counted per calendar day in [timeZone]: [maxNewMovesPerDay] for
 * first reviews and [maxTotalMovesPerDay] for all reviews. Cards mid learning steps are exempt from
 * the caps, like Anki. The caps are suppliers so setting changes apply to the long lived singleton;
 * pass `{ Int.MAX_VALUE }` for no cap. Training ahead (a future day) gets a fresh budget for that
 * day, like Anki's study ahead.
 *
 * [streakTracker] is optional: when present, [grade] feeds it and [streakDays] and
 * [cardsCompletedToday] read from it.
 */
class TrainingScheduler(
  private val database: DatabaseQueryManager,
  private val treeStore: TreeStore,
  private val tagStore: RepertoireTagStore,
  private val algorithm: SchedulingAlgorithm,
  private val timeZone: TimeZone = TimeZone.currentSystemDefault(),
  private val maxNewMovesPerDay: () -> Int,
  private val maxTotalMovesPerDay: () -> Int,
  private val streakTracker: StreakTracker? = null,
) {

  /**
   * The next entry to train on [day], or `null` when nothing is left.
   *
   * Tries in order: ready learning cards (exempt from caps), due reviews, due new cards, then
   * pending learning cards (exempt), so a just failed card always resurfaces in the same session.
   * The entry stays scheduled until [grade] graduates it.
   *
   * @param repertoireId When not `null`, narrows every tier to this repertoire. Caps stay global.
   */
  suspend fun nextDue(
    day: LocalDate = DateUtil.today(timeZone),
    repertoireId: String? = null,
  ): TrainingEntry? {
    val now = DateUtil.now()
    val (dayStart, dayEnd) = dayBounds(day)
    val counts = database.getSchedulingCounts(dayStart, dayEnd)
    val newRemaining = (maxNewMovesPerDay() - counts.introducedToday).coerceAtLeast(0)
    val totalRemaining = (maxTotalMovesPerDay() - counts.trainedToday).coerceAtLeast(0)

    database.nextReadyLearningCard(now, repertoireId)?.let {
      return it
    }
    if (totalRemaining > 0) {
      database.nextDueReviewCard(dayEnd, repertoireId)?.let {
        return it
      }
    }
    if (newRemaining > 0 && totalRemaining > 0) {
      database.nextDueNewCard(dayEnd, repertoireId)?.let {
        return it
      }
    }
    return database.nextPendingLearningCard(now, repertoireId)
  }

  /**
   * An eligible entry reached from [position]'s outgoing edges, or `null`, so the session can stay
   * on the current line. Respects the daily caps.
   *
   * @param repertoireId When not `null`, only destinations tagged with this repertoire count.
   */
  suspend fun nextAfter(
    position: PositionKey,
    day: LocalDate = DateUtil.today(timeZone),
    repertoireId: String? = null,
  ): TrainingEntry? {
    val node = treeStore.node(position) ?: return null
    val destinations =
      if (repertoireId == null) {
        node.outgoing.values.map { it.to }
      } else {
        node.outgoing.values
          .filter { repertoireId in tagStore.tagsFor(it.from, it.to) }
          .map { it.to }
      }
    val (dayStart, dayEnd) = dayBounds(day)
    val counts = database.getSchedulingCounts(dayStart, dayEnd)
    val totalRemaining = (maxTotalMovesPerDay() - counts.trainedToday).coerceAtLeast(0)
    if (totalRemaining <= 0) return null
    val newRemaining = (maxNewMovesPerDay() - counts.introducedToday).coerceAtLeast(0)
    val candidate = database.findEligibleAmong(destinations, dayEnd, repertoireId) ?: return null
    if (candidate.cardState.phase == CardPhase.NEW && newRemaining <= 0) return null
    return candidate
  }

  /**
   * Entries still to train on [day]: in-session cards plus the due reviews and new cards allowed.
   *
   * @param repertoireId When not `null`, narrows the tallies to this repertoire. Caps stay global.
   */
  suspend fun pendingCount(
    day: LocalDate = DateUtil.today(timeZone),
    repertoireId: String? = null,
  ): Int {
    val (dayStart, dayEnd) = dayBounds(day)
    val globalCounts = database.getSchedulingCounts(dayStart, dayEnd)
    val scoped = repertoireId?.let { database.getScopedCounts(dayEnd, it) }
    val (reviewsServable, newServable) =
      servableCounts(
        globalCounts,
        dueReviews = scoped?.dueReviews ?: globalCounts.dueReviews,
        dueNew = scoped?.dueNew ?: globalCounts.dueNew,
      )
    val inSession = scoped?.inSession ?: globalCounts.inSession
    return inSession + reviewsServable + newServable
  }

  /**
   * Due reviews and new cards servable on [day] under the caps. Excludes
   * [SchedulingCounts.inSession], whose cards were already counted when first graded, so a caller
   * adding that number separately does not double count. Cards left mid learning from an earlier
   * day are excluded too, since the counts cannot tell the two cases apart.
   *
   * @param repertoireId When not `null`, narrows the tallies to this repertoire. Caps stay global.
   */
  suspend fun dueCount(
    day: LocalDate = DateUtil.today(timeZone),
    repertoireId: String? = null,
  ): Int {
    val (dayStart, dayEnd) = dayBounds(day)
    val globalCounts = database.getSchedulingCounts(dayStart, dayEnd)
    val scoped = repertoireId?.let { database.getScopedCounts(dayEnd, it) }
    val (reviewsServable, newServable) =
      servableCounts(
        globalCounts,
        dueReviews = scoped?.dueReviews ?: globalCounts.dueReviews,
        dueNew = scoped?.dueNew ?: globalCounts.dueNew,
      )
    return reviewsServable + newServable
  }

  /** Due reviews and due new cards servable under the caps, as a pair. */
  private fun servableCounts(
    caps: SchedulingCounts,
    dueReviews: Int = caps.dueReviews,
    dueNew: Int = caps.dueNew,
  ): Pair<Int, Int> {
    val totalRemaining = (maxTotalMovesPerDay() - caps.trainedToday).coerceAtLeast(0)
    val newRemaining = (maxNewMovesPerDay() - caps.introducedToday).coerceAtLeast(0)
    val reviewsServable = minOf(dueReviews, totalRemaining)
    val newBudget = minOf(newRemaining, totalRemaining - reviewsServable).coerceAtLeast(0)
    val newServable = minOf(dueNew, newBudget)
    return reviewsServable to newServable
  }

  /**
   * Records a review of [position] and feeds [streakTracker] on the position's first review of the
   * day, or on any review while the tracker has nothing for the day, so a position last reviewed on
   * another device via sync still reaches the streak. A grade other than [ReviewGrade.AGAIN] also
   * counts as a correct answer for the streak milestone.
   */
  suspend fun grade(position: PositionKey, grade: ReviewGrade) {
    val node = treeStore.node(position) ?: return
    val now = DateUtil.now()
    val previousLastReview = node.cardState.lastReview
    val nextState = algorithm.schedule(node.cardState, grade, now)
    treeStore.updateCardState(position, nextState)
    if (streakTracker != null) {
      val day = now.toLocalDateTime(timeZone).date
      val (dayStart, _) = dayBounds(day)
      val alreadyReviewedToday = previousLastReview != null && previousLastReview >= dayStart
      if (!alreadyReviewedToday || streakTracker.cardsCompletedToday(day) == 0) {
        streakTracker.recordReview(day, cardSeenBefore = previousLastReview != null)
      }
      if (grade != ReviewGrade.AGAIN) streakTracker.recordCorrectAnswer(day)
    }
  }

  /** Counts a correct answer that is not graded, such as a retry, for the streak milestone. */
  fun recordCorrectAnswer() {
    streakTracker?.recordCorrectAnswer(DateUtil.now().toLocalDateTime(timeZone).date)
  }

  /** Positions first reviewed today, or `0` without a [streakTracker]. */
  suspend fun cardsCompletedToday(): Int =
    streakTracker?.cardsCompletedToday(DateUtil.now().toLocalDateTime(timeZone).date) ?: 0

  /** Current review streak in days, or `0` without a [streakTracker]. */
  suspend fun streakDays(): Int =
    streakTracker?.streakDays(DateUtil.now().toLocalDateTime(timeZone).date) ?: 0

  /** The half open window `[dayStart, dayEndExclusive)` covering [day] in [timeZone]. */
  private fun dayBounds(day: LocalDate): Pair<Instant, Instant> {
    val dayStart = day.atStartOfDayIn(timeZone)
    val dayEndExclusive = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(timeZone)
    return dayStart to dayEndExclusive
  }
}
