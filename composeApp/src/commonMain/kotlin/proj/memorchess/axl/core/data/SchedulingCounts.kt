package proj.memorchess.axl.core.data

/**
 * Daily scheduling tallies for one calendar day, each a bounded count.
 *
 * @property introducedToday Cards whose first review fell on the day. Drives the new card cap.
 * @property trainedToday Cards reviewed on the day. Drives the total cap.
 * @property dueReviews Trainable graduated cards due on or before the day.
 * @property dueNew Trainable new cards due on or before the day.
 * @property inSession Trainable cards mid learning, exempt from the caps.
 */
data class SchedulingCounts(
  val introducedToday: Int,
  val trainedToday: Int,
  val dueReviews: Int,
  val dueNew: Int,
  val inSession: Int,
)

/** The [SchedulingCounts] fields narrowed to one repertoire. The daily caps stay global. */
data class ScopedSchedulingCounts(val dueReviews: Int, val dueNew: Int, val inSession: Int)
