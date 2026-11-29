package proj.memorchess.axl.core.interactions

import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime
import proj.memorchess.axl.core.scheduling.Retrievability

/**
 * A stored move from the current position.
 *
 * @property review Review state of the card that trains the move, or `null` if none does.
 */
data class Continuation(val move: String, val review: ContinuationReview?)

/** Review state of the card behind a [Continuation]. [recall] is `null` if never reviewed. */
data class ContinuationReview(val recall: Retrievability?, val dueDate: Instant) {

  /** Calendar days from [today] until [dueDate], never negative. */
  fun daysUntilDue(today: LocalDate, timeZone: TimeZone): Int =
    today.daysUntil(dueDate.toLocalDateTime(timeZone).date).coerceAtLeast(0)
}
