package proj.memorchess.axl.core.scheduling

import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Per card scheduling state. Only [dueDate] is read outside the [SchedulingAlgorithm]; the other
 * fields belong to the algorithm.
 *
 * @property firstReview Moment of the first review, stamped once and never changed. Drives the
 *   daily new card count; [lastReview] cannot, since learning steps re-review a card the same day.
 * @property stability FSRS stability of the memory trace, in days.
 * @property difficulty FSRS card difficulty.
 * @property step Index into the active learning ladder, meaningful only while learning; zero
 *   otherwise.
 */
data class CardState(
  val dueDate: Instant,
  val lastReview: Instant?,
  val firstReview: Instant?,
  val stability: Double,
  val difficulty: Double,
  val reps: Int,
  val lapses: Int,
  val phase: CardPhase = CardPhase.NEW,
  val step: Int = 0,
) {

  /** Returns the [dueDate] projected onto the calendar day in [timeZone]. */
  fun dueLocalDate(timeZone: TimeZone): LocalDate = dueDate.toLocalDateTime(timeZone).date

  /** Whether the card is on a sub-day learning step and so stays in the current session. */
  fun isInSession(): Boolean = phase == CardPhase.LEARNING || phase == CardPhase.RELEARNING
}
