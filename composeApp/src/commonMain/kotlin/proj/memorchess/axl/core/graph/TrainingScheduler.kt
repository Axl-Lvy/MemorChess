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
 * first reviews and [maxTotalMovesPerDay] for all reviews. A card mid learning steps that was last
 * reviewed on the day is exempt from the caps, like Anki, so a card just failed keeps coming back.
 * One carried over from an earlier day is a new position for the day and counts against
 * [maxTotalMovesPerDay]. The caps are suppliers so setting changes apply to the long lived
 * singleton; pass `{ Int.MAX_VALUE }` for no cap. Training ahead (a future day) gets a fresh budget
 * for that day, like Anki's study ahead.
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
   * Tries in order: ready learning cards, due reviews, due new cards, then pending learning cards,
   * so a just failed card always resurfaces in the same session. Learning cards last reviewed on
   * [day] are exempt from the caps. Those carried over from an earlier day are served only while
   * the total cap has room. The entry stays scheduled until [grade] graduates it.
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
    val learningSince = if (totalRemaining > 0) null else dayStart

    database.nextReadyLearningCard(now, repertoireId, learningSince)?.let {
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
    return database.nextPendingLearningCard(now, repertoireId, learningSince)
  }

  /**
   * An eligible entry reached from [position]'s outgoing edges, or `null`, so the session can stay
   * on the current line. Returns nothing once the total cap is used up, so a learning card failed
   * today is then served by [nextDue] instead.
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
   * Learning cards carried over from an earlier day are counted only up to the total cap.
   *
   * @param repertoireId When not `null`, narrows the tallies to this repertoire. Caps stay global.
   */
  suspend fun pendingCount(
    day: LocalDate = DateUtil.today(timeZone),
    repertoireId: String? = null,
  ): Int {
    val servable = servableCounts(day, repertoireId)
    return servable.learningToday + servable.carriedOverLearning + servable.due
  }

  /**
   * Due reviews and new cards servable on [day] under the caps. Excludes learning cards, which
   * [pendingCount] adds, but the room that carried over learning cards take from the total cap is
   * already deducted.
   *
   * @param repertoireId When not `null`, narrows the tallies to this repertoire. Caps stay global.
   */
  suspend fun dueCount(
    day: LocalDate = DateUtil.today(timeZone),
    repertoireId: String? = null,
  ): Int {
    return servableCounts(day, repertoireId).due
  }

  /**
   * What the caps let through on a day. [learningToday] is exempt from them, the other fields are
   * limited by them.
   */
  private data class Servable(
    val learningToday: Int,
    val carriedOverLearning: Int,
    val reviews: Int,
    val new: Int,
  ) {
    val due: Int
      get() = reviews + new
  }

  /**
   * The cards servable on [day]. Carried over learning cards take the total cap first, although
   * [nextDue] serves one that is not due yet only after reviews and new cards.
   */
  private suspend fun servableCounts(day: LocalDate, repertoireId: String?): Servable {
    val (dayStart, dayEnd) = dayBounds(day)
    val globalCounts = database.getSchedulingCounts(dayStart, dayEnd)
    val scoped = repertoireId?.let { database.getScopedCounts(dayStart, dayEnd, it) }
    val dueReviews = scoped?.dueReviews ?: globalCounts.dueReviews
    val dueNew = scoped?.dueNew ?: globalCounts.dueNew
    val inSession = scoped?.inSession ?: globalCounts.inSession
    val carriedOver = scoped?.carriedOverInSession ?: globalCounts.carriedOverInSession
    val totalRemaining = (maxTotalMovesPerDay() - globalCounts.trainedToday).coerceAtLeast(0)
    val newRemaining = (maxNewMovesPerDay() - globalCounts.introducedToday).coerceAtLeast(0)
    val carriedOverServable = minOf(carriedOver, totalRemaining)
    val reviewsServable = minOf(dueReviews, totalRemaining - carriedOverServable)
    val newBudget =
      minOf(newRemaining, totalRemaining - carriedOverServable - reviewsServable).coerceAtLeast(0)
    return Servable(
      learningToday = inSession - carriedOver,
      carriedOverLearning = carriedOverServable,
      reviews = reviewsServable,
      new = minOf(dueNew, newBudget),
    )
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
