package proj.memorchess.axl.core.data

import kotlin.time.Instant

/**
 * Lightweight Room projection of the columns a [TrainingEntry] needs. It never loads edges, which
 * keeps the bounded scheduling queries cheap.
 *
 * @property lastReview `null` for a brand new card.
 * @property firstReview `null` for a never reviewed card.
 * @property stability FSRS stability in days.
 */
data class NodeCardProjection(
  val positionKey: ByteArray,
  val dueDate: Instant,
  val lastReview: Instant?,
  val firstReview: Instant?,
  val stability: Double,
  val difficulty: Double,
  val reps: Int,
  val lapses: Int,
  val phase: String,
  val step: Int,
)
