package proj.memorchess.axl.core.data

import kotlinx.datetime.LocalDate

/**
 * The review activity of one local calendar day.
 *
 * @property cardsReviewed Positions first reviewed on [date].
 * @property isActive Whether [date] counts towards the streak.
 * @property streakLength Consecutive active days ending on [date], or `0` when inactive.
 */
data class DailyActivityRecord(
  val date: LocalDate,
  val cardsReviewed: Int,
  val isActive: Boolean,
  val streakLength: Int,
)
