package proj.memorchess.axl.core.scheduling

import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil

/** Factory for new [CardState]s, kept out of [CardState] so that type stays clock free. */
object CardStateFactory {

  /** A new card, due immediately at [now]. */
  fun new(now: Instant = DateUtil.now()): CardState =
    CardState(
      dueDate = now,
      lastReview = null,
      firstReview = null,
      stability = 0.0,
      difficulty = 0.0,
      reps = 0,
      lapses = 0,
    )
}
