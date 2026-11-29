package proj.memorchess.axl.core.scheduling

import kotlin.time.Instant

/** A spaced repetition scheduler, which computes the next [CardState] after each review. */
interface SchedulingAlgorithm {

  /** The initial state of a new card, due at [now]. */
  fun initial(now: Instant): CardState

  /** The next [CardState] after a [grade] at [now]. A `null` [previous] means a first review. */
  fun schedule(previous: CardState?, grade: ReviewGrade, now: Instant): CardState

  /** Probability that the user recalls [card] at [now], or `null` for a never reviewed card. */
  fun retrievability(card: CardState, now: Instant): Retrievability?
}
