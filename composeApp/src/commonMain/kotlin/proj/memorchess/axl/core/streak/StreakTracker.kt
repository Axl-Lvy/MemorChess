package proj.memorchess.axl.core.streak

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import proj.memorchess.axl.core.data.DailyActivityRecord
import proj.memorchess.axl.core.data.DailyActivityStore
import proj.memorchess.axl.core.date.DateUtil

/**
 * Tracks the local daily review streak over [DailyActivityStore]. A day counts once it has a
 * review. Streaks are local only and are not synced.
 */
class StreakTracker(private val store: DailyActivityStore) {

  /** Number of positions reviewed for the first time on [day]. */
  suspend fun cardsCompletedToday(day: LocalDate = DateUtil.today()): Int =
    store.getRecord(day)?.cardsReviewed ?: 0

  /**
   * The current streak length in days, as of [day]. A day with no review yet does not break the
   * streak: it still reflects the previous day's length, and falls to `0` once a full day passes.
   */
  suspend fun streakDays(day: LocalDate = DateUtil.today()): Int {
    val today = store.getRecord(day)
    if (today?.isActive == true) return today.streakLength
    val yesterday = store.getRecord(day.minus(1, DateTimeUnit.DAY))
    return if (yesterday?.isActive == true) yesterday.streakLength else 0
  }

  /** Records one reviewed position on [day], extending the streak on the day's first review. */
  suspend fun recordReview(day: LocalDate = DateUtil.today()) {
    val existing = store.getRecord(day)
    val streakLength = existing?.streakLength ?: computeStreakLength(day)
    store.putRecord(
      DailyActivityRecord(
        date = day,
        cardsReviewed = (existing?.cardsReviewed ?: 0) + 1,
        isActive = true,
        streakLength = streakLength,
      ),
    )
  }

  /** Whether each day of the Monday to Sunday week containing [day] is active, oldest first. */
  suspend fun weekActivity(day: LocalDate = DateUtil.today()): List<Boolean> {
    val monday = day.minus(day.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
    return (0..6).map { offset ->
      store.getRecord(monday.plus(offset, DateTimeUnit.DAY))?.isActive == true
    }
  }

  /** Erases all recorded activity. */
  suspend fun eraseAll() {
    store.eraseAll()
  }

  private suspend fun computeStreakLength(day: LocalDate): Int {
    val yesterday = store.getRecord(day.minus(1, DateTimeUnit.DAY))
    return if (yesterday?.isActive == true) yesterday.streakLength + 1 else 1
  }
}
